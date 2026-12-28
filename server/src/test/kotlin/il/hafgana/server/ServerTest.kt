package il.hafgana.server

import il.hafgana.app.*
import il.hafgana.engine.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.nio.file.Files
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ServerTest {
    private var now = System.currentTimeMillis()
    private val http = OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).proxy(java.net.Proxy.NO_PROXY).build()
    private val pool = Executors.newCachedThreadPool()
    private val hubs = mutableListOf<Hub>()
    @AfterTest fun stop() { hubs.forEach { it.stop() }; pool.shutdownNow() }
    private fun hub(key: String = "", max: Int = 100, each: Int = 100, traffic: TrafficWatch? = null) = Hub(key, max, each, traffic) { now }.also { hubs += it }.let { it to it.start(0) }
    private fun get(port: Int, path: String, vararg h: Pair<String, String>): Response = http.newCall(Request.Builder().url("http://localhost:$port$path").apply { h.forEach { header(it.first, it.second) } }.build()).execute()
    private fun state(vararg ids: String, items: Int = 1, ok: Boolean = true) = State(lastScan = now, health = mapOf("f" to Health(ok, items, null, now)), events = ids.map {
        ProtestEvent(it, "haifa", null, null, null, listOf(EventType.MARCH), Reason.OTHER, emptyList(), Legal.NOT_STATED, null, emptyList(), Tense.NOW, now, null, false, listOf(SourceRef("o", Category.NEWS, "https://a/$it", "הפגנה", now)), now) })

    @Test fun servesTheListAndThenOnlyChanges() {
        val (h, p) = hub(); assertEquals(503, get(p, "/v1/events?wait=5").code); assertEquals(503, get(p, "/health").code); h.publish(State()); assertEquals(503, get(p, "/v1/events").code)
        h.publish(state("a")); val r = get(p, "/v1/events"); val s = JSON.decodeFromString<Snapshot>(r.body!!.string()); assertEquals("a", s.events.single().id); assertEquals("הפגנה", s.events[0].sources[0].snippet); assertEquals("0", r.header("X-Age"))
        val plain = get(p, "/v1/events", "Accept-Encoding" to "identity"); assertNull(plain.header("Content-Encoding")); assertEquals(s, JSON.decodeFromString<Snapshot>(plain.body!!.string()))
        assertEquals(204, get(p, "/v1/events?rev=${s.rev}").code); h.publish(state("a", items = 7)); assertEquals(204, get(p, "/v1/events?rev=${s.rev}").code, "another number of posts is no news")
        h.publish(state("a", ok = false)); assertEquals(200, get(p, "/v1/events?rev=${s.rev}").code); assertEquals(200, get(p, "/health").code); now += Hub.STALE + 1; assertEquals(503, get(p, "/health").code); assertEquals("900", get(p, "/v1/events").header("X-Age"))
    }

    @Test fun newsWakesEveryWaitingPhoneAtOnce() {
        val (h, p) = hub(max = 300, each = 300); h.publish(state("a")); val rev = JSON.decodeFromString<Snapshot>(get(p, "/v1/events").body!!.string()).rev
        http.dispatcher.maxRequests = 300
        val all = (1..200).map { pool.submit<Pair<Int, Long>> { get(p, "/v1/events?rev=$rev&wait=15").use { it.body!!.bytes(); it.code to System.nanoTime() } } }
        val end = System.nanoTime() + 10_000_000_000; while (h.waiting < 200) { check(System.nanoTime() < end) { "only ${h.waiting} waiting" }; Thread.sleep(20) }
        val t = System.nanoTime(); h.publish(state("a", "b")); val r = all.map { it.get(10, TimeUnit.SECONDS) }
        assertTrue(r.all { it.first == 200 }); assertTrue(r.maxOf { it.second - t } < 3_000_000_000, "slowest ${r.maxOf { it.second - t } / 1_000_000} ms"); Thread.sleep(100); assertEquals(0, h.waiting)
    }

    @Test fun manyPhonesOfOneMobileNetworkAreServed() {
        val h = Hub().also { hubs += it }; val p = h.start(0); h.publish(state("a")); val rev = JSON.decodeFromString<Snapshot>(get(p, "/v1/events").body!!.string()).rev
        http.dispatcher.maxRequests = 300
        val all = (1..200).map { pool.submit<Int> { get(p, "/v1/events?rev=$rev&wait=10", "X-Forwarded-For" to "5.5.5.5").use { it.code } } }
        val end = System.nanoTime() + 9_000_000_000; while (h.waiting < 200 && System.nanoTime() < end) Thread.sleep(20)
        assertEquals(200, h.waiting); h.publish(state("a", "b")); assertTrue(all.all { it.get(10, TimeUnit.SECONDS) == 200 })
    }

    @Test fun addressesAreAskedForInTheBodyOnly() {
        val p = Hub("geheim").also { hubs += it }.start(0)
        fun post(text: String, vararg h: Pair<String, String>) = http.newCall(Request.Builder().url("http://localhost:$p/v1/geocode").post(text.toRequestBody()).apply { h.forEach { header(it.first, it.second) } }.build()).execute().use { it.code }
        assertEquals(405, get(p, "/v1/geocode?q=herzl", "X-Key" to "geheim").code, "hosts log addresses of requests"); assertEquals(401, post("herzl")); assertEquals(413, post("x".repeat(1001), "X-Key" to "geheim")); assertEquals(503, post("herzl", "X-Key" to "geheim"), "no key for TomTom")
    }

    @Test fun aWaitEndsWithNothingNew() { val (h, p) = hub(); h.publish(state("a")); val rev = JSON.decodeFromString<Snapshot>(get(p, "/v1/events").body!!.string()).rev; val t = System.nanoTime(); assertEquals(204, get(p, "/v1/events?rev=$rev&wait=1").code); assertTrue(System.nanoTime() - t > 900_000_000) }

    @Test fun codeLimitsAndMethods() {
        val (h, p) = hub("geheim"); h.publish(state("a")); assertEquals(401, get(p, "/v1/events").code); assertEquals(401, get(p, "/v1/events", "X-Key" to "falsch").code); assertEquals(200, get(p, "/v1/events", "X-Key" to "geheim").code); assertEquals(200, get(p, "/health").code)
        assertEquals(404, get(p, "/../state.json").code); assertEquals(405, http.newCall(Request.Builder().url("http://localhost:$p/v1/events").delete().build()).execute().code)
        val (g, q) = hub(each = 1); g.publish(state("a")); val rev = JSON.decodeFromString<Snapshot>(get(q, "/v1/events").body!!.string()).rev
        val first = pool.submit<Int> { get(q, "/v1/events?rev=$rev&wait=2", "X-Forwarded-For" to "1.1.1.1, 2.2.2.2").code }; while (g.waiting < 1) Thread.sleep(10)
        assertEquals(429, get(q, "/v1/events", "X-Forwarded-For" to "9.9.9.9, 2.2.2.2").code); assertEquals(200, get(q, "/v1/events", "X-Forwarded-For" to "2.2.2.2, 3.3.3.3").code); assertEquals(204, first.get())
        assertEquals(200, get(q, "/v1/events", "X-Forwarded-For" to "2.2.2.2").code, "a finished connection is no longer counted")
    }

    @Test fun theStateSurvivesARestart() {
        val d = Files.createTempDirectory("hafgana").toFile(); val s = FileStore(d, XConfig()); s.update { state("a").copy(xCount = 42, xDay = "2026-12-24") }; assertTrue(s.save())
        val again = FileStore(d, XConfig()).state.value; assertEquals("a", again.events.single().id); assertEquals(42, again.xCount)
        d.resolve("state.json").writeText("{broken"); assertEquals(0, FileStore(d, XConfig()).state.value.events.size); d.deleteRecursively()
    }
}
