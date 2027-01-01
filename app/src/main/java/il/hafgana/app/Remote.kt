package il.hafgana.app

import il.hafgana.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Reads the list from the server. Nothing about the user is sent with it: no place, no settings, only the version of the list held here.
 * The exceptions are [addresses], which sends the text typed into the address search (not kept or logged here), and [answer], which sends what the user says about a protest.
 */
class Remote(private val store: Store, private val clock: () -> Long = System::currentTimeMillis) {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS).build()
    private val once = Mutex()

    /** Whether the server answered with a current list, and whether that list was new. */
    enum class Answer { NEW, SAME, FAILED }

    /** [wait]: seconds the server may hold the answer back until there is something new. */
    suspend fun fetch(wait: Int = 0): Answer {
        val s = store.settings.value
        val base = address(s.server) ?: return Answer.FAILED
        val held = store.state.value.server.takeIf { it.url == base }?.rev.orEmpty()
        val (snap, age) = try {
            withContext(Dispatchers.IO) { get("$base/v1/events?rev=$held&wait=$wait", s.serverCode, wait) }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            return failed(base, when { e is HttpError && e.code == 401 -> "Wrong access code"; e is HttpError && e.code == 503 -> "Server is starting"; else -> e.message ?: e.javaClass.simpleName })
        }
        val now = clock(); val scanned = now - age * 1000
        if (age * 1000 > STALE) return failed(base, "Server has stopped checking")
        // Two answers may arrive together, one from the check and one that was waited for.
        return once.withLock {
            // The address was changed while this answer was on its way.
            if (address(store.settings.value.server) != base) return Answer.FAILED
            store.update { st -> (if (snap == null) st else st.with(snap, Instant.ofEpochMilli(now))).let { it.copy(lastScan = maxOf(scanned, if (it.server.url == base) it.lastScan else 0), server = ServerState(base, snap?.rev ?: it.server.rev, scanned, now)) } }
            if (snap == null) Answer.SAME else Answer.NEW
        }
    }
    private fun failed(base: String, why: String): Answer { store.update { it.copy(server = (if (it.server.url == base) it.server else ServerState(base)).copy(error = why)) }; return Answer.FAILED }

    /** How the roads at live protests move, or null when the server does not say. An older server has no such page. */
    suspend fun traffic(): Map<String, Traffic>? {
        val s = store.settings.value; val base = address(s.server) ?: return null
        return try {
            withContext(Dispatchers.IO) { ask("$base/v1/traffic", s.serverCode, 0) { res ->
                val o = json.parseToJsonElement(Scanner.capped(res.body!!.byteStream()).decodeToString()).jsonObject.getValue("places").jsonObject
                o.entries.take(500).mapNotNull { (k, v) -> runCatching { json.decodeFromJsonElement<Traffic>(v) }.getOrNull()?.takeIf { it.age >= 0 && it.kmh in 0..250 && it.clear in 0..250 }?.let { k to it } }.toMap()
            } }
        } catch (e: IOException) { null }
    }

    sealed interface Found {
        data class Places(val list: List<Address>) : Found
        /** The searches of today are used up. */
        data object Full : Found
        data object Failed : Found
    }
    /** Suggestions for a typed address. It travels in the body, because the addresses of requests end up in the logs of hosts. */
    suspend fun addresses(text: String): Found {
        val s = store.settings.value; val base = address(s.server) ?: return Found.Failed
        return try {
            withContext(Dispatchers.IO) { ask("$base/v1/geocode", s.serverCode, 0, text.trim().take(100).toRequestBody("text/plain; charset=utf-8".toMediaType())) { res ->
                Found.Places(json.decodeFromString<AddressList>(Scanner.capped(res.body!!.byteStream()).decodeToString()).places.filter { it.lat in 29.0..34.0 && it.lon in 34.0..36.5 && it.label.isNotBlank() }.take(8).map { it.copy(label = it.label.take(120)) })
            } }
        } catch (e: IOException) { if (e is HttpError && e.code == 429) Found.Full else Found.Failed }
    }

    /** What people at protests say, or null when the server does not tell. An older server has no such page. */
    suspend fun answers(): AnswerList? {
        val s = store.settings.value; val base = address(s.server) ?: return null
        return try {
            withContext(Dispatchers.IO) { ask("$base/v1/answers", s.serverCode, 0) { res ->
                json.decodeFromString<AnswerList>(Scanner.capped(res.body!!.byteStream()).decodeToString()).let { l -> l.copy(places = l.places.entries.take(500).filter { (_, a) -> a.there in 0..100_000 && a.over in 0..100_000 && a.age >= 0 }.associate { it.key to it.value }) }
            } }
        } catch (e: IOException) { null }
    }
    suspend fun answer(p: AnswerPost): AtProtest.Result {
        val s = store.settings.value; val base = address(s.server) ?: return AtProtest.Result.Failed
        return try {
            withContext(Dispatchers.IO) { ask("$base/v1/answer", s.serverCode, 0, json.encodeToString(p).toRequestBody("application/json".toMediaType())) { res -> AtProtest.Result.Thanks(json.decodeFromString<Answers>(Scanner.capped(res.body!!.byteStream()).decodeToString())) } }
        } catch (e: IOException) { when ((e as? HttpError)?.code) { 403 -> AtProtest.Result.NotConfirmed; 409 -> AtProtest.Result.NotLive; 429 -> AtProtest.Result.TooMany; else -> AtProtest.Result.Failed } }
    }

    private suspend fun get(url: String, key: String, wait: Int): Pair<Snapshot?, Long> = ask(url, key, wait) { res ->
        val at = res.header("X-Age")?.toLongOrNull() ?.takeIf { it >= 0 } ?: throw BadAnswer("Not a Hafgana Radar server")
        (if (res.code == 204) null else read(Scanner.capped(res.body!!.byteStream()).decodeToString())) to at
    }
    private suspend fun <T> ask(url: String, key: String, wait: Int, body: RequestBody? = null, read: (Response) -> T): T = suspendCancellableCoroutine { k ->
        val call = http.newBuilder().readTimeout(wait + 20L, TimeUnit.SECONDS).callTimeout(wait + 40L, TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url(url).header("User-Agent", "HafganaRadar").apply { if (key.isNotEmpty()) header("X-Key", key); if (body != null) post(body) }.build())
        k.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = k.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                val r = runCatching {
                    response.use { res ->
                        if (!res.isSuccessful) throw HttpError(res.code, null)
                        read(res)
                    }
                }
                r.fold({ k.resume(it) }, { k.resumeWithException(if (it is IOException) it else BadAnswer("Not a Hafgana Radar server")) })
            }
        })
    }

    companion object {
        private const val STALE = 15 * 60_000L
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

        /** Null when the text cannot be an address. Android refuses unencrypted connections, so http is only possible in tests. */
        fun address(text: String): String? {
            val t = text.trim(); if (t.isEmpty()) return null
            return (if ("://" in t) t else "https://$t").toHttpUrlOrNull()?.takeIf { it.username.isEmpty() && it.query == null }?.toString()?.trimEnd('/')
        }

        /** Events of a kind this version does not know are left out; the others are kept. */
        internal fun read(text: String): Snapshot {
            val o = json.parseToJsonElement(text).jsonObject
            val events = o.getValue("events").jsonArray.mapNotNull { runCatching { json.decodeFromJsonElement<ProtestEvent>(it) }.getOrNull() }.filter { it.sound() }.map(::tame).distinctBy { it.id }.take(State.MAX_EVENTS)
            return json.decodeFromJsonElement<Snapshot>(JsonObject(o - "events")).copy(events = events)
        }
        private fun tame(e: ProtestEvent) = e.copy(sources = e.sources.take(30).map { it.copy(outlet = it.outlet.take(60), snippet = it.snippet.take(1000), url = it.url.takeIf { u -> u.length <= 2000 && (u.startsWith("https://") || u.startsWith("http://")) }.orEmpty()) }, organizers = e.organizers.take(10).map { it.take(80) }, roads = e.roads.take(20).map { it.take(20) }, legalEvidence = e.legalEvidence?.take(300))

        /** The server's list replaces the one here; what this phone found by itself is added, and what the user was told about is not told again. */
        internal fun State.with(s: Snapshot, now: Instant): State {
            val mine = Merger.merge(own, emptyList(), now)
            val list = Merger.merge(s.events, mine, now); val ids = list.map { it.id }.toSet()
            val told = alerted + alertedLive + alertedCancelled + digest
            // The same event can have another id there, for example after the phone had been checking by itself.
            val renamed = events.filter { it.id in told && it.id !in ids }.mapNotNull { o ->
                val posts = o.sources.map { it.outlet to it.url }.toSet()
                list.firstOrNull { n -> Merger.sameArea(o, n) && n.sources.any { it.outlet to it.url in posts } }?.let { o.id to it.id }
            }.toMap()
            fun carry(x: Set<String>) = x.mapNotNull { if (it in ids) it else renamed[it] }.toSet()
            return copy(events = list, own = mine, health = s.health, alerted = carry(alerted), alertedLive = carry(alertedLive), alertedCancelled = carry(alertedCancelled), digest = carry(digest))
        }
    }
}
