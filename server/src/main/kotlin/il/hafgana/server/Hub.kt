package il.hafgana.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import il.hafgana.app.*
import il.hafgana.engine.Places
import il.hafgana.engine.ProtestEvent
import il.hafgana.engine.Status
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.withLock

/**
 * Hands the list to phones. A phone names the version it holds and waits; the answer comes the moment there is another one.
 * The phone sends no place and no identity: choosing what is near is done there. The exception is an answer to "Is it still there?", see [Crowd].
 * Mobile networks put many customers behind one address, so the limit per address only stops a single caller from taking every connection.
 */
class Hub(private val key: String = "", private val maxPhones: Int = 2_000, private val perAddress: Int = 500, private val traffic: TrafficWatch? = null, private val geocoder: Geocoder? = null, private val crowd: Crowd? = null, private val clock: () -> Long = System::currentTimeMillis) {
    private class Ready(val rev: String, val json: ByteArray, val gz: ByteArray)
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    @Volatile private var ready: Ready? = null
    @Volatile private var scannedAt = 0L
    @Volatile private var events = emptyList<ProtestEvent>()
    private val phones = AtomicInteger()
    private val addresses = ConcurrentHashMap<String, Int>()
    private var http: HttpServer? = null
    val waiting get() = phones.get()

    fun publish(s: State) {
        if (s.lastScan == 0L) return
        scannedAt = s.lastScan; events = s.events
        val health = s.health
        // The number of posts per source changes all the time and is no reason to wake a phone.
        val rev = hash(JSON.encodeToString(s.events) + health.filterValues { !it.ok }.keys.sorted())
        if (rev == ready?.rev) return
        val json = JSON.encodeToString(Snapshot(1, rev, s.lastScan, health, s.events)).encodeToByteArray()
        val next = Ready(rev, json, ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(json) } }.toByteArray())
        lock.withLock { ready = next; changed.signalAll() }
    }

    fun start(port: Int): Int {
        val h = HttpServer.create(InetSocketAddress(port), 256)
        h.executor = Executors.newVirtualThreadPerTaskExecutor()
        h.createContext("/") { x -> try { handle(x) } catch (e: java.io.IOException) { /* the phone went away */ } finally { x.close() } }
        h.start(); http = h
        return h.address.port
    }
    fun stop() { http?.stop(0) }

    private fun handle(x: HttpExchange) {
        x.responseHeaders["Cache-Control"] = "no-store"
        if (x.requestURI.path == "/v1/geocode") return geocode(x)
        if (x.requestURI.path == "/v1/answer") return answer(x)
        if (x.requestMethod != "GET" && x.requestMethod != "HEAD") return text(x, 405, "GET only")
        when (x.requestURI.path) {
            "/v1/events" -> events(x)
            "/v1/traffic" -> if (!allowed(x.requestHeaders.getFirst("X-Key"))) text(x, 401, "Wrong access code") else { x.responseHeaders["Content-Type"] = "application/json; charset=utf-8"; send(x, 200, JSON.encodeToString(TrafficList(traffic?.list().orEmpty())).encodeToByteArray()) }
            "/v1/answers" -> if (!allowed(x.requestHeaders.getFirst("X-Key"))) text(x, 401, "Wrong access code") else json(x, JSON.encodeToString(crowd?.list(live()) ?: AnswerList()))
            "/answers" -> if (!allowed(code(x))) text(x, 401, CODE) else text(x, 200, crowd?.summary() ?: "user answers: off")
            "/traffic" -> page(x)
            "/health" -> text(x, if (fresh()) 200 else 503, if (scannedAt == 0L) "starting" else "last check ${(clock() - scannedAt) / 1000} s ago")
            "/" -> text(x, 200, "Hafgana Radar server. Enter this address in the app: Settings > Server.")
            else -> text(x, 404, "Not found")
        }
    }
    private fun fresh() = scannedAt > 0 && clock() - scannedAt < STALE

    private fun allowed(code: String?) = key.isEmpty() || MessageDigest.isEqual(key.encodeToByteArray(), code.orEmpty().encodeToByteArray())

    /** The text comes in the body, not in the address, because hosts and proxies keep the addresses of requests in their logs. */
    private fun geocode(x: HttpExchange) {
        if (x.requestMethod != "POST") return text(x, 405, "POST only")
        if (!allowed(x.requestHeaders.getFirst("X-Key"))) return text(x, 401, "Wrong access code")
        val body = x.requestBody.readNBytes(1001)
        if (body.size > 1000) return text(x, 413, "Too long")
        when (val a = geocoder?.find(body.decodeToString()) ?: Geocoder.Answer.Unavailable) {
            is Geocoder.Answer.Found -> { x.responseHeaders["Content-Type"] = "application/json; charset=utf-8"; send(x, 200, JSON.encodeToString(AddressList(a.places)).encodeToByteArray()) }
            Geocoder.Answer.Full -> text(x, 429, "Address search is used up for today")
            Geocoder.Answer.Unavailable -> text(x, 503, "Address search is not available")
        }
    }

    /** Where a protest is on that people can stand next to. A whole city is no such place. */
    private fun live(): Set<String> { val now = Instant.ofEpochMilli(clock()); return events.filter { it.status(now) == Status.LIVE }.mapNotNull { e -> Places[e.placeId]?.takeIf { it.kind != "city" }?.id }.toSet() }

    private fun answer(x: HttpExchange) {
        if (x.requestMethod != "POST") return text(x, 405, "POST only")
        if (!allowed(x.requestHeaders.getFirst("X-Key"))) return text(x, 401, "Wrong access code")
        val body = x.requestBody.readNBytes(Crowd.MAX_TOKEN + 1001); if (body.size > Crowd.MAX_TOKEN + 1000) return text(x, 413, "Too long")
        val p = runCatching { JSON.decodeFromString<AnswerPost>(body.decodeToString()) }.getOrNull() ?: return text(x, 400, "Not an answer")
        when (val r = crowd?.answer(p, live(), who(x)) ?: Crowd.Result.Off) {
            is Crowd.Result.Taken -> json(x, JSON.encodeToString(r.now))
            Crowd.Result.Bad -> text(x, 400, "Not an answer")
            Crowd.Result.NotLive -> text(x, 409, "No live protest there")
            Crowd.Result.TooMany -> text(x, 429, "Too many answers")
            Crowd.Result.Refused -> text(x, 403, "Not confirmed by Google Play")
            Crowd.Result.Off -> text(x, 503, "Answers are not available")
        }
    }
    private fun json(x: HttpExchange, s: String) { x.responseHeaders["Content-Type"] = "application/json; charset=utf-8"; send(x, 200, s.encodeToByteArray()) }
    private fun code(x: HttpExchange) = x.requestURI.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("code=") }?.let { runCatching { java.net.URLDecoder.decode(it.drop(5), "UTF-8") }.getOrNull() }
    /** The host's own proxy adds the last address; what stands before it can be made up by the caller. */
    private fun who(x: HttpExchange): String = x.requestHeaders.getFirst("X-Forwarded-For")?.substringAfterLast(',')?.trim() ?: x.remoteAddress.address.hostAddress

    /** For the owner: what TomTom says at every protest, with a link to Waze at the same spot to compare by eye. */
    private fun page(x: HttpExchange) {
        if (!allowed(code(x))) return text(x, 401, CODE)
        val t = traffic?.takeIf { it.on } ?: return text(x, 200, "Traffic is off: TOMTOM_KEY is not set")
        val rows = t.list().entries.joinToString("") { (id, r) -> val p = Places[id]!!
            "<tr><td>${p.en}</td><td>${r.flow}</td><td>${if (r.flow == Flow.UNSURE || r.flow == Flow.CLOSED) "" else "${r.kmh} of ${r.clear} km/h"}</td><td>${r.age / 60} min ago</td><td><a href=\"https://www.waze.com/live-map/directions?latlng=${p.lat}%2C${p.lon}\" rel=\"noreferrer\">Waze</a></td></tr>" }
        x.responseHeaders["Content-Type"] = "text/html; charset=utf-8"
        send(x, 200, ("<!doctype html><meta name=viewport content=\"width=device-width\"><title>Traffic</title><style>body{font:16px sans-serif;margin:20px}td{padding:6px 12px 6px 0}</style><h1>Traffic at live protests</h1><p>${t.summary()}</p>" + (geocoder?.let { "<p>${it.summary()}</p>" } ?: "") +
            (t.survey?.let { "<p>Survey: $it</p>" } ?: "") + (if (rows.isEmpty()) (if (t.gaps.isEmpty()) "<p>No live protest at a known junction or square right now.</p>" else "<p>There are live protests, but TomTom has no usable reading for them.</p>") else "<table>$rows</table>") +
            t.gaps.entries.joinToString("") { (id, why) -> "<p>${Places[id]!!.en}: $why</p>" } + "<p>Data: TomTom</p>").encodeToByteArray())
    }

    private fun events(x: HttpExchange) {
        if (!allowed(x.requestHeaders.getFirst("X-Key"))) return text(x, 401, "Wrong access code")
        val who = who(x)
        val mine = addresses.merge(who, 1, Int::plus)!!
        try {
            if (phones.incrementAndGet() > maxPhones || mine > perAddress) { x.responseHeaders["Retry-After"] = "60"; return text(x, 429, "Too many connections") }
            val q = x.requestURI.query.orEmpty().split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val rev = q["rev"].orEmpty(); val wait = (q["wait"]?.toLongOrNull() ?: 0).coerceIn(0, 300)
            var left = TimeUnit.SECONDS.toNanos(wait)
            // While nothing has been read yet the phone is told so at once and helps itself.
            if (ready != null) lock.withLock { while (ready!!.rev == rev && left > 0) left = changed.awaitNanos(left) }
            val r = ready ?: return text(x, 503, "Still starting")
            // An age, because the clock of the phone may be wrong.
            x.responseHeaders["X-Age"] = ((clock() - scannedAt) / 1000).coerceAtLeast(0).toString()
            if (r.rev == rev) return x.sendResponseHeaders(204, -1)
            val gz = x.requestHeaders.getFirst("Accept-Encoding").orEmpty().contains("gzip")
            x.responseHeaders["Content-Type"] = "application/json; charset=utf-8"; if (gz) x.responseHeaders["Content-Encoding"] = "gzip"
            send(x, 200, if (gz) r.gz else r.json)
        } finally { phones.decrementAndGet(); addresses.compute(who) { _, n -> if (n == null || n <= 1) null else n - 1 } }
    }
    private fun text(x: HttpExchange, code: Int, s: String) { x.responseHeaders["Content-Type"] = "text/plain; charset=utf-8"; send(x, code, (s + "\n").encodeToByteArray()) }
    private fun send(x: HttpExchange, code: Int, b: ByteArray) { if (x.requestMethod == "HEAD") x.sendResponseHeaders(code, -1) else { x.sendResponseHeaders(code, b.size.toLong()); x.responseBody.use { it.write(b) } } }
    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.encodeToByteArray()).take(12).joinToString("") { "%02x".format(it) }

    companion object { const val STALE = 15 * 60_000L; private const val CODE = "Add ?code= and your access code to the address" }
}
