package il.hafgana.server

import il.hafgana.app.*
import il.hafgana.engine.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.Instant
import java.util.Collections
import kotlin.test.*

class TrafficTest {
    private val tomtom = MockWebServer()
    private val asked = Collections.synchronizedList(mutableListOf<String>())
    /** Noon UTC, so that no test crosses midnight. */
    private var now = Instant.parse("2026-12-28T12:00:00Z").toEpochMilli()
    private var reply: (Double, Double) -> MockResponse = { a, o -> road(a, o, 12, 50) }
    @BeforeTest fun start() {
        tomtom.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest): MockResponse { asked += r.path!!; val (a, o) = r.requestUrl!!.queryParameter("point")!!.split(','); return reply(a.toDouble(), o.toDouble()) } }
        tomtom.start()
    }
    @AfterTest fun stop() = tomtom.shutdown()
    private fun road(a: Double, o: Double, kmh: Int, clear: Int, live: Double = 1.0, closed: Boolean = false) = MockResponse().setBody("""{"flowSegmentData":{"frc":"FRC2","currentSpeed":$kmh,"freeFlowSpeed":$clear,"currentTravelTime":60,"freeFlowTravelTime":20,"confidence":$live,"roadClosure":$closed,"coordinates":{"coordinate":[{"latitude":${a - .001},"longitude":$o},{"latitude":${a + .001},"longitude":$o}]}}}""")
    private fun watch(cap: Int = 2000, key: String = "secret-key") = TrafficWatch(key, cap, tomtom.url("/").toString().trimEnd('/')) { now }
    private fun event(place: String, startsIn: Long? = null): ProtestEvent {
        val z = startsIn?.let { Instant.ofEpochMilli(now + it * 60_000).atZone(ISRAEL) }
        return ProtestEvent("$place-$startsIn", place, z?.toLocalDate()?.toString(), z?.toLocalTime()?.toString()?.take(5), null, listOf(EventType.ROAD_BLOCK), Reason.OTHER, emptyList(), Legal.NOT_STATED, null, emptyList(), if (z == null) Tense.NOW else Tense.FUTURE, if (z == null) now else null, null, false, listOf(SourceRef("o", Category.NEWS, "https://a/1", "x", now)), now)
    }
    private fun TrafficWatch.go(vararg e: ProtestEvent) = runBlocking { round(e.toList()) }

    @Test fun onlyLiveOrImminentProtestsAtARealSpotAreAskedAbout() {
        val w = watch(); w.go(event("geha"), event("haifa"), event("kaplan", 600), event("horev", 30))
        assertEquals(setOf("geha", "horev"), w.list().keys); assertEquals(4, w.used, "both sides of two places"); assertTrue(asked.all { "key=secret-key" in it && "unit=KMPH" in it })
        assertEquals(Traffic(Flow.JAM, 12, 50, null, 0), w.list()["geha"])
        w.go(); assertTrue(w.list().isEmpty(), "a protest that is over is no longer listed")
    }
    @Test fun theSlowerSideCountsAndTheLimitsHold() {
        fun one(a: MockResponse, b: MockResponse): Flow? { var n = 0; reply = { _, _ -> synchronized(this) { if (n++ == 0) a else b } }; return watch().also { it.go(event("geha")) }.list()["geha"]?.flow }
        val p = Places["geha"]!!; fun r(k: Int, live: Double = 1.0, closed: Boolean = false) = road(p.lat, p.lon, k, 100, live, closed)
        assertEquals(Flow.JAM, one(r(90), r(20))); assertEquals(Flow.SLOW, one(r(90), r(50))); assertEquals(Flow.NORMAL, one(r(90), r(75))); assertEquals(Flow.CLOSED, one(r(90), r(0, 0.1, true)))
        assertEquals(Flow.UNSURE, one(r(90, 0.3), r(10, 0.2)), "old measurements are never called traffic now"); assertEquals(Flow.NORMAL, one(r(90), r(10, 0.2)))
        assertNull(one(road(p.lat + .02, p.lon, 5, 50), MockResponse().setResponseCode(400)), "another road two kilometres away says nothing")
    }
    @Test fun speedBeforeTheProtestIsKept() {
        reply = { a, o -> road(a, o, 45, 50) }; val w = watch(); val e = event("geha", 30)
        w.go(e); now += 5 * 60_000; w.go(e); reply = { a, o -> road(a, o, 10, 50) }; now += 30 * 60_000; w.go(e)
        assertEquals(Traffic(Flow.JAM, 10, 50, 45, 0), w.list()["geha"]); now += TrafficWatch.STALE; assertTrue(w.list().isEmpty(), "an old reading is not handed out")
    }
    @Test fun theDailyLimitIsNeverPassed() {
        fun all() = Places.all.filter { it.kind == "junction" }.take(60).map { event(it.id) }.toTypedArray()
        val e = all(); val w = watch(50)
        repeat(100) { w.go(*e); now += 5 * 60_000 }; assertTrue(w.used in 40..50, "${w.used}"); assertEquals(w.used, asked.size)
        now += 86_400_000; w.go(event("geha")); assertEquals(2, w.used, "a new day begins at zero")
        val many = watch(); asked.clear(); many.go(*all()); assertTrue(asked.size in 20..120); val first = many.list().keys; now += 5 * 60_000; many.go(*all()); assertTrue(many.list().size > first.size || first.size == 60, "those not read yet come next")
    }
    /** 31 December 2026: three places without a measured road took every turn, and Kaplan was never asked about. */
    @Test fun placesWithoutARoadLeaveTurnsForTheOthers() {
        now = Instant.parse("2026-12-31T17:22:00Z").toEpochMilli(); val silent = listOf("pisgat_zeev", "karkur", "mashkan_bs"); val far = silent.map { Places[it]!! }
        reply = { a, o -> if (far.any { kotlin.math.abs(it.lat - a) < .001 && kotlin.math.abs(it.lon - o) < .001 }) MockResponse().setResponseCode(400) else road(a, o, 12, 50) }
        val w = watch(210); val e = (silent.map { event(it) } + event("kaplan", -22) + event("plugot", -22)).toTypedArray()
        repeat(4) { w.go(*e); now += 5 * 60_000 }
        assertEquals(setOf("kaplan", "plugot"), w.list().keys); assertEquals(silent.toSet(), w.gaps.keys); assertTrue("no road known there" in w.gaps["karkur"]!!)
        w.go(event("kaplan", -40)); assertTrue(w.gaps.isEmpty(), "what is over is forgotten")
    }
    @Test fun aRefusedKeyPausesAndIsNeverPrinted() {
        val old = System.out; val out = ByteArrayOutputStream(); System.setOut(PrintStream(out))
        try {
            reply = { _, _ -> MockResponse().setResponseCode(403) }; val w = watch(); w.go(event("geha")); val n = asked.size; now += 5 * 60_000; w.go(event("geha")); assertEquals(n, asked.size)
            assertTrue("refuses the key" in w.problem!!); reply = { a, o -> road(a, o, 12, 50) }; now += 60 * 60_000; w.go(event("geha")); assertEquals(1, w.list().size); assertNull(w.problem)
            tomtom.shutdown(); now += 5 * 60_000; w.go(event("geha")); println(w.summary()); assertNotNull(w.problem)
        } finally { System.setOut(old) }
        assertFalse("secret" in out.toString()); val off = watch(key = ""); off.go(event("geha")); assertEquals(0, off.used)
    }
    @Test fun brokenAnswersAreHarmless() { for (b in listOf("", "[]", "{}", "<html>", """{"flowSegmentData":{"currentSpeed":"x"}}""", """{"flowSegmentData":{"currentSpeed":5,"freeFlowSpeed":0}}""")) { reply = { _, _ -> MockResponse().setBody(b) }; val w = watch(); w.go(event("geha")); assertTrue(w.list().isEmpty(), b) } }
    @Test fun surveyCountsLivePlaces() {
        var n = 0; reply = { a, o -> synchronized(this) { if (n++ % 2 == 0) road(a, o, 40, 50) else road(a, o, 40, 50, 0.2) } }; val w = watch(); runBlocking { w.survey() }
        val all = Places.all.count { it.kind == "junction" || it.kind == "square" }; assertEquals(all, w.used); assertTrue(w.survey!!.startsWith("${(all + 1) / 2} of $all"), w.survey)
    }
    @Test fun phonesAndTheOwnerCanReadIt() {
        val w = watch(); w.go(event("geha")); val h = Hub("code +1", traffic = w) { now }; val p = h.start(0)
        fun get(path: String, key: String? = null) = (java.net.URI("http://localhost:$p$path").toURL().openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection).apply { key?.let { setRequestProperty("X-Key", it) } }
        try {
            assertEquals(401, get("/v1/traffic").responseCode); assertEquals(401, get("/traffic").responseCode)
            assertEquals(Flow.JAM, JSON.decodeFromString<TrafficList>(get("/v1/traffic", "code +1").inputStream.reader().readText()).places["geha"]!!.flow)
            val page = get("/traffic?code=code%20%2B1").inputStream.reader().readText(); assertTrue("12 of 50 km/h" in page && "waze.com" in page); assertFalse("secret" in page)
        } finally { h.stop() }
    }
}
