package il.hafgana.server

import il.hafgana.app.Address
import il.hafgana.app.Precision
import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Looks up addresses and names of places at TomTom. The Geocoding API is asked first; it knows addresses and is generous (20,000 a month are free).
 * The Search API also knows malls, hospitals and stations and understands half-typed words, but only 2,500 a month are free, so it is asked only when
 * the first one has nothing that fits, see [Words.fits].
 *
 * What people type is private: it is never printed, never written to disk and never part of an error message. Only the last answers stay in memory,
 * for [KEEP], so that the same text is not paid for twice. The key stands in the address of every request.
 */
class Geocoder(private val key: String, geocodingCap: Int, searchCap: Int, private val base: String = "https://api.tomtom.com", private val clock: () -> Long = System::currentTimeMillis) {
    sealed interface Answer {
        data class Found(val places: List<Address>) : Answer
        /** The requests of today are used up. */
        data object Full : Answer
        data object Unavailable : Answer
    }
    internal class Hit(val address: Address, val words: Set<String>, val crossing: Boolean)
    private class Kept(val at: Long, val places: List<Address>, val searched: List<Hit>?)
    private class Refused(val code: Int) : Exception()

    /** One of the two services with its own daily limit, so that a problem or limit of one leaves the other working. */
    inner class Api internal constructor(internal val name: String, private val path: String, private val cap: Int, private val extra: Map<String, String>) {
        private var day = -1L
        private var pausedUntil = 0L
        /** Requests made today (UTC). */
        var used = 0; private set
        @Volatile private var problem: String? = null
        /** Cleared when TomTom does not know Hebrew as a language of answers; it then answers in its own choice. */
        @Volatile private var hebrew = true
        internal var full = false; private set

        /** Null when there is no answer; [full] then tells whether the limit of the day is the reason. */
        internal fun ask(q: String): List<Hit>? {
            val he = q.any { it in 'א'..'ת' }
            return try {
                val r = try { request(q, if (!he) "en-GB" else if (hebrew) "he-IL" else null) }
                    catch (e: Refused) { if (e.code == 400 && he && hebrew) request(q, null).also { hebrew = false } else throw e }
                if (r != null) problem = null
                r
            } catch (e: Refused) {
                problem = when (e.code) { 401, 403 -> "TomTom refuses the $name API for this key (HTTP ${e.code}): switch it on for the key"; 429 -> "TomTom: too many requests (HTTP 429)"; else -> "TomTom: HTTP ${e.code}" }
                synchronized(this) { if (e.code in setOf(401, 403)) { pausedUntil = clock() + 2 * 60_000L; used-- } else if (e.code == 429) pausedUntil = clock() + 60_000L }
                null
            } catch (e: Exception) { problem = "TomTom: ${e.javaClass.simpleName}"; null }
        }
        private fun request(q: String, language: String?): List<Hit>? {
            synchronized(this) {
                val t = clock(); if (t / DAY != day) { day = t / DAY; used = 0 }
                full = used >= cap
                if (key.isEmpty() || t < pausedUntil || full) return null
                used++
            }
            val url = "$base$path".toHttpUrl().newBuilder().addPathSegment("$q.json").addQueryParameter("key", key).addQueryParameter("countrySet", "IL,PS").apply { extra.forEach(::addQueryParameter); language?.let { addQueryParameter("language", it) } }.build()
            val text = http.newCall(Request.Builder().url(url).build()).execute().use { a -> if (!a.isSuccessful) throw Refused(a.code); a.body!!.string() }
            return Json.parseToJsonElement(text).jsonObject.getValue("results").jsonArray.mapNotNull { r -> runCatching { read(r.jsonObject) }.getOrNull() }
        }
        internal fun summary() = synchronized(this) { "$name $used of $cap" } + problem?.let { " ($it)" }.orEmpty()
    }

    private val http = OkHttpClient.Builder().connectTimeout(6, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()
    private val kept = object : LinkedHashMap<String, Kept>(64, 0.75f, true) { override fun removeEldestEntry(e: Map.Entry<String, Kept>) = size > 300 }
    /** It has no mode for half-typed words: TomTom withdrew "typeahead" there and refuses requests that use it. */
    val geocoding = Api("Geocoding", "/search/2/geocode", geocodingCap, mapOf("limit" to "10"))
    val search = Api("Search", "/search/2/search", searchCap, mapOf("typeahead" to "true", "limit" to "8", "idxSet" to "POI,PAD,Addr,Str,Geo"))

    fun find(text: String): Answer {
        val q = text.replace(Regex("[\\s\\p{Cntrl}]+"), " ").trim().take(MAX)
        if (q.count { it.isLetterOrDigit() } < MIN) return Answer.Found(emptyList())
        val id = q.lowercase(); val words = Words(q)
        synchronized(kept) { forget(); kept[id]?.let { return Answer.Found(it.places) } }

        val addresses = geocoding.ask(q); val noAddresses = geocoding.full
        val good = addresses.orEmpty().filter(words::fits)
        if (good.isNotEmpty()) return keep(id, good, null)

        val places = if (words.worthSearching) earlier(id, words) ?: search.ask(q) else emptyList()
        // Whatever shares a word with the text is better than nothing, below what Search found.
        val rest = addresses.orEmpty().filter(words::shares)
        if (addresses == null && places.isNullOrEmpty()) return if (noAddresses || places == null && search.full) Answer.Full else Answer.Unavailable
        // After a passing failure the next try should ask again; a limit that is reached stays so.
        if (addresses == null && !noAddresses || places == null && !search.full) return Answer.Found(tidy(places.orEmpty() + rest))
        return keep(id, places.orEmpty() + rest, places)
    }

    private fun keep(id: String, hits: List<Hit>, searched: List<Hit>?): Answer {
        val l = tidy(hits); synchronized(kept) { kept[id] = Kept(clock(), l, searched) }
        return Answer.Found(l)
    }
    /** What Search said to the beginning of the same text, as long as it still fits: typing on costs nothing. */
    private fun earlier(id: String, words: Words): List<Hit>? = synchronized(kept) {
        kept.entries.filter { (k, v) -> v.searched != null && id.startsWith(k) }.sortedByDescending { it.key.length }.firstNotNullOfOrNull { e -> e.value.searched!!.filter(words::contains).ifEmpty { null } }
    }
    /** Crossings last; the same name or the same spot only once. */
    private fun tidy(l: List<Hit>) = l.sortedBy { it.crossing }.map { it.address }.distinctBy { it.label }.distinctBy { Math.round(it.lat * 10_000) to Math.round(it.lon * 10_000) }.take(6)

    private fun read(r: JsonObject): Hit? {
        val a = r.getValue("address").jsonObject; val p = r.getValue("position").jsonObject
        fun word(n: String) = a[n]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val lat = p.getValue("lat").jsonPrimitive.double; val lon = p.getValue("lon").jsonPrimitive.double
        if (lat !in 29.0..34.0 || lon !in 34.0..36.5) return null
        val street = word("streetName"); val number = word("streetNumber"); val city = word("municipality") ?: word("localName")
        val name = r["poi"]?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val way = street?.let { listOfNotNull(it, number).joinToString(" ") }
        val label = if (name == null && way == null) word("freeformAddress") ?: city ?: return null else listOfNotNull(name, way, city).distinct().joinToString(", ")
        // The app knows no kind of its own for a mall or a station; like a house it is an exact spot.
        val precision = if (name != null || number != null && street != null) Precision.HOUSE else if (street != null) Precision.STREET else Precision.PLACE
        return Hit(Address(label.take(120), lat, lon, precision), Words.split(listOfNotNull(label, word("freeformAddress"), word("municipalitySubdivision"), word("localName")).joinToString(" ")).toSet(), r["type"]?.jsonPrimitive?.contentOrNull == "Cross Street")
    }

    /** Called with every search and every few minutes, so that old text does not stay when nobody searches. */
    fun forget() = synchronized(kept) { val t = clock(); kept.values.removeIf { t - it.at > KEEP } }
    internal val remembered get() = synchronized(kept) { kept.size }
    fun summary() = if (key.isEmpty()) "address search: off" else "address search, requests today: ${geocoding.summary()}, ${search.summary()}"

    companion object {
        const val MIN = 3
        const val MAX = 100
        const val KEEP = 15 * 60_000L
        private const val DAY = 86_400_000L
    }
}

/** The words of a typed text, to judge whether an answer is what was meant: Geocoding always finds some street, also for the name of a mall. */
internal class Words(q: String) {
    private val all = split(q)
    private val number = all.any { it[0].isDigit() }
    private val names = all.filter { !it[0].isDigit() && it !in STREET }
    /** The name of a place and no address: "Azrieli mall", but neither "Mall road" nor "Hospital 5". */
    private val place = !number && all.none { it in STREET } && names.any { it in PLACE }
    val worthSearching = names.sumOf { if (it in PLACE) 0 else it.length } >= 3 && names.sumOf { it.length } >= 4

    /** An address that is what was typed. One word in three may differ, because towns are spelled in many ways, but not the first and none like "mall". */
    fun fits(h: Geocoder.Hit): Boolean {
        if (place || names.isEmpty()) return false
        val missing = names.filterNot { known(it, h) }
        return missing.isEmpty() || h.address.precision != Precision.PLACE && names[0] !in missing && missing.none { it in PLACE } && missing.size * 3 <= names.size
    }
    fun contains(h: Geocoder.Hit) = names.isNotEmpty() && all.all { known(it, h) || it in STREET }
    fun shares(h: Geocoder.Hit) = names.any { it !in PLACE && known(it, h) }

    private fun known(w: String, h: Geocoder.Hit) = h.words.any { x ->
        if (w[0].isDigit()) return@any x == w
        // The last word may still be unfinished.
        val o = if (w == all.last() && w.length >= 2 && x.length > w.length) x.take(w.length) else x
        o == w || x == w || like(w, x) || w.length >= 5 && like(w, o) || w.length >= 4 && w[0] in "הבלו" && x == w.drop(1)
    }
    private fun like(a: String, b: String): Boolean { val n = minOf(a.length, b.length); return n >= 4 && distance(a, b) <= if (n >= 7) 2 else 1 }
    private fun distance(a: String, b: String): Int {
        var row = IntArray(b.length + 1) { it }
        for (i in a.indices) { val next = IntArray(b.length + 1); next[0] = i + 1; for (j in b.indices) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (a[i] == b[j]) 0 else 1); row = next }
        return row[b.length]
    }

    companion object {
        fun split(s: String) = s.lowercase().replace(Regex("[\\u0591-\\u05c7'\"`´’‘“”׳״]"), "").split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        private val STREET = "רחוב רח שדרות שד דרך סמטת כיכר ככר street st road rd boulevard blvd avenue ave square israel ישראל".split(' ').toSet()
        private val PLACE = ("קניון מול מתחם מרכז חולים תחנת תחנה רכבת אוניברסיטת אוניברסיטה האוניברסיטה מכללת מכללה אצטדיון איצטדיון היכל תיאטרון מוזיאון שוק מלון פארק מגדל מגדלי טרמינל נתבג תעופה מסעדת " +
            "mall center centre hospital station university college stadium arena theater theatre museum market hotel park tower towers terminal airport").split(' ').toSet()
    }
}
