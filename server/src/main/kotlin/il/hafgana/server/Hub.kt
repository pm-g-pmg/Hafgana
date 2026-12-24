package il.hafgana.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import il.hafgana.app.*
import kotlinx.serialization.encodeToString
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.GZIPOutputStream
import kotlin.concurrent.withLock

/**
 * Hands the list to phones. A phone names the version it holds and waits; the answer comes the moment there is another one.
 * The phone sends no place and no identity: choosing what is near is done there.
 */
class Hub(private val key: String = "", private val maxPhones: Int = 2_000, private val perAddress: Int = 20, private val clock: () -> Long = System::currentTimeMillis) {
    private class Ready(val rev: String, val json: ByteArray, val gz: ByteArray)
    private val lock = ReentrantLock()
    private val changed = lock.newCondition()
    @Volatile private var ready: Ready? = null
    @Volatile private var scannedAt = 0L
    private val phones = AtomicInteger()
    private val addresses = ConcurrentHashMap<String, Int>()
    private var http: HttpServer? = null
    val waiting get() = phones.get()

    fun publish(s: State) {
        if (s.lastScan == 0L) return
        scannedAt = s.lastScan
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
        if (x.requestMethod != "GET" && x.requestMethod != "HEAD") return text(x, 405, "GET only")
        when (x.requestURI.path) {
            "/v1/events" -> events(x)
            "/health" -> text(x, if (fresh()) 200 else 503, if (scannedAt == 0L) "starting" else "last check ${(clock() - scannedAt) / 1000} s ago")
            "/" -> text(x, 200, "Hafgana Radar server. Enter this address in the app: Settings > Own server.")
            else -> text(x, 404, "Not found")
        }
    }
    private fun fresh() = scannedAt > 0 && clock() - scannedAt < STALE

    private fun events(x: HttpExchange) {
        if (key.isNotEmpty() && !MessageDigest.isEqual(key.encodeToByteArray(), x.requestHeaders.getFirst("X-Key").orEmpty().encodeToByteArray())) return text(x, 401, "Wrong access code")
        // The host's own proxy adds the last address; what stands before it can be made up by the caller.
        val who = x.requestHeaders.getFirst("X-Forwarded-For")?.substringAfterLast(',')?.trim() ?: x.remoteAddress.address.hostAddress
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

    companion object { const val STALE = 15 * 60_000L }
}
