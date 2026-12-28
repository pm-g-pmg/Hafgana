package il.hafgana.server

import il.hafgana.app.Address
import il.hafgana.app.Precision
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Looks up addresses at TomTom. What people type is private: it is never printed, never written to disk and never part of an error message.
 * Only the last answers stay in memory, for [KEEP], so that the same text is not paid for twice. The key stands in the address of every request.
 */
class Geocoder(private val key: String, private val dailyCap: Int, private val base: String = "https://api.tomtom.com", private val clock: () -> Long = System::currentTimeMillis) {
    sealed interface Answer {
        data class Found(val places: List<Address>) : Answer
        /** The requests of today are used up. */
        data object Full : Answer
        data object Unavailable : Answer
    }
    private class Kept(val at: Long, val places: List<Address>)
    private class Refused(val code: Int) : Exception()

    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
    private val kept = object : LinkedHashMap<String, Kept>(64, 0.75f, true) { override fun removeEldestEntry(e: Map.Entry<String, Kept>) = size > 300 }
    private var day = -1L
    private var pausedUntil = 0L
    /** Requests made today (UTC). */
    var used = 0; private set
    @Volatile private var problem: String? = null
    /** Set when TomTom does not know Hebrew as a language of answers; it then answers in its own choice. */
    @Volatile private var hebrew = true

    fun find(text: String): Answer {
        val q = text.replace(Regex("[\\s\\p{Cntrl}]+"), " ").trim().take(MAX)
        if (q.count { it.isLetterOrDigit() } < MIN) return Answer.Found(emptyList())
        val id = q.lowercase()
        synchronized(kept) { forget(); kept[id]?.let { return Answer.Found(it.places) } }
        val he = q.any { it in 'א'..'ת' }
        return try {
            val places = try { ask(q, if (!he) "en-GB" else if (hebrew) "he-IL" else null) }
                catch (e: Refused) { if (e.code == 400 && he && hebrew) { hebrew = false; ask(q, null) } else throw e }
                ?: return Answer.Full
            problem = null
            synchronized(kept) { kept[id] = Kept(clock(), places) }
            Answer.Found(places)
        } catch (e: Refused) {
            problem = when (e.code) { 401, 403 -> "TomTom refuses address search for this key (HTTP ${e.code}): switch on the Search API for the key"; 429 -> "TomTom: too many requests (HTTP 429)"; else -> "TomTom: HTTP ${e.code}" }
            if (e.code in setOf(401, 403, 429)) synchronized(this) { pausedUntil = clock() + 10 * 60_000L }
            Answer.Unavailable
        } catch (e: Paused) { Answer.Unavailable }
        catch (e: Exception) { problem = "TomTom: ${e.javaClass.simpleName}"; Answer.Unavailable }
    }

    /** Null when the day's requests are used up. */
    private fun ask(q: String, language: String?): List<Address>? {
        synchronized(this) {
            val t = clock(); if (t / DAY != day) { day = t / DAY; used = 0 }
            if (key.isEmpty() || t < pausedUntil) throw Paused()
            if (used >= dailyCap) return null
            used++
        }
        val url = "$base/search/2/search".toHttpUrl().newBuilder().addPathSegment("$q.json").addQueryParameter("key", key).addQueryParameter("typeahead", "true").addQueryParameter("limit", "6")
            .addQueryParameter("countrySet", "IL,PS").addQueryParameter("idxSet", "PAD,Addr,Str,Xstr,Geo").apply { language?.let { addQueryParameter("language", it) } }.build()
        val text = http.newCall(Request.Builder().url(url).build()).execute().use { a -> if (!a.isSuccessful) throw Refused(a.code); a.body!!.string() }
        return Json.parseToJsonElement(text).jsonObject.getValue("results").jsonArray.mapNotNull { r -> runCatching { read(r.jsonObject) }.getOrNull() }.distinctBy { it.label }
    }
    private class Paused : Exception()

    private fun read(r: JsonObject): Address? {
        val a = r.getValue("address").jsonObject; val p = r.getValue("position").jsonObject
        fun word(n: String) = a[n]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val lat = p.getValue("lat").jsonPrimitive.double; val lon = p.getValue("lon").jsonPrimitive.double
        if (lat !in 29.0..34.0 || lon !in 34.0..36.5) return null
        val street = word("streetName"); val number = word("streetNumber"); val city = word("municipality") ?: word("localName")
        val label = if (street == null) word("freeformAddress") ?: city ?: return null else listOfNotNull(listOfNotNull(street, number).joinToString(" "), city).joinToString(", ")
        return Address(label.take(120), lat, lon, if (street == null) Precision.PLACE else if (number == null) Precision.STREET else Precision.HOUSE)
    }

    /** Called with every search and every few minutes, so that old text does not stay when nobody searches. */
    fun forget() = synchronized(kept) { val t = clock(); kept.values.removeIf { t - it.at > KEEP } }
    internal val remembered get() = synchronized(kept) { kept.size }
    fun summary() = "address search: ${if (key.isEmpty()) "off" else "$used of $dailyCap requests today"}" + problem?.let { "; $it" }.orEmpty()

    companion object {
        const val MIN = 3
        const val MAX = 100
        const val KEEP = 15 * 60_000L
        private const val DAY = 86_400_000L
    }
}
