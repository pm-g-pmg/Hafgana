package il.hafgana.app

import il.hafgana.app.Remote.Companion.with
import il.hafgana.engine.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemoteTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private lateinit var store: Store
    private val now = System.currentTimeMillis()
    private val json = Json { encodeDefaults = true }
    @Before fun start() { server.start(); store = Store(tmp.newFolder()); use() }
    @After fun stop() { runCatching { server.shutdown() } }
    private fun use() = store.edit { it.copy(serverUrl = server.url("/").toString(), serverKey = "s") }
    private fun event(id: String, place: String = "kaplan", post: String = "https://t.me/a/$id") = ProtestEvent(id, place, Instant.ofEpochMilli(now).atZone(ISRAEL).toLocalDate().plusDays(1).toString(), "19:00", null, listOf(EventType.DEMONSTRATION), Reason.ANTI_GOV,
        emptyList(), Legal.NOT_STATED, null, emptyList(), Tense.FUTURE, null, null, false, listOf(SourceRef("Channel", Category.NEWS, post, "text", now)), now)
    private fun list(rev: String, vararg e: ProtestEvent) = MockResponse().setHeader("X-Age", "10").setBody(json.encodeToString(Snapshot(1, rev, now, mapOf("a" to Health(true, 1, null, now)), e.toList())))
    private fun fetch() = runBlocking { Remote(store).fetch() }
    private val state get() = store.state.value

    @Test fun takesTheListAndAsksOnlyForChanges() {
        server.enqueue(list("r1", event("e"))); assertEquals(Remote.Answer.NEW, fetch()); assertEquals("e", state.events.single().id); assertEquals("r1", state.server.rev); assertTrue(now - state.lastScan in 0..12_000)
        server.enqueue(MockResponse().setResponseCode(204).setHeader("X-Age", "0")); assertEquals(Remote.Answer.SAME, fetch()); assertEquals("e", state.events.single().id)
        assertEquals("/v1/events?rev=&wait=0", server.takeRequest().path); val r = server.takeRequest(); assertEquals("/v1/events?rev=r1&wait=0", r.path); assertEquals("s", r.getHeader("X-Key"))
    }

    @Test fun nothingAboutTheUserIsSent() {
        store.edit { it.copy(homeCity = "bnei_brak", watched = listOf("haifa"), useGps = true) }; store.update { it.copy(gpsLat = 32.0871, gpsLon = 34.8332) }
        server.enqueue(list("r")); fetch(); val r = server.takeRequest(); val all = r.requestLine + r.headers + r.body.readUtf8()
        for (x in listOf("bnei", "haifa", "32.08", "34.83")) assertFalse(x, x in all)
    }

    @Test fun trafficIsReadAndNeverInTheWay() = runBlocking {
        val r = Remote(store)
        server.enqueue(MockResponse().setBody("""{"places":{"geha":{"flow":"JAM","kmh":12,"clear":50,"before":45,"age":60,"new":1},"x":{"flow":"JAM","kmh":-4},"y":7,"z":{"flow":"FLYING"}}}"""))
        val t = r.traffic()!!; assertEquals(Traffic(Flow.JAM, 12, 50, 45, 60), t["geha"]); assertFalse("x" in t || "y" in t); assertEquals(Flow.UNSURE, t["z"]!!.flow)
        val q = server.takeRequest(); assertEquals("/v1/traffic", q.path); assertEquals("s", q.getHeader("X-Key"))
        for (a in listOf(MockResponse().setResponseCode(404), MockResponse().setResponseCode(401), MockResponse().setBody("<html>"), MockResponse().setBody("[]"), MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))) { server.enqueue(a); assertNull(r.traffic()) }
        assertNull(state.server.error); store.edit { it.copy(serverUrl = "") }; assertNull(r.traffic())
    }

    @Test fun everybodyUsesTheStandardServerUnlessTheyChoseAnother() {
        assertEquals("https://hafgana-radar.onrender.com", DEFAULT_SERVER); assertEquals(DEFAULT_SERVER, Remote.address(DEFAULT_SERVER)); assertEquals("no test may reach it", "", standardServer)
        // Saved by 2.2, which had no standard server.
        val dir = tmp.newFolder(); java.io.File(dir, "settings.json").writeText("""{"homeCity":"haifa","serverUrl":"","serverKey":"","onboarded":true}""")
        standardServer = server.url("/").toString()
        try {
            val old = Store(dir); server.enqueue(list("r1", event("e"))); assertEquals(Remote.Answer.NEW, runBlocking { Remote(old).fetch() }); assertEquals("haifa", old.settings.value.homeCity)
            assertNull("no code is sent to it", server.takeRequest().getHeader("X-Key"))
            old.edit { it.copy(serverUrl = "https://radar.example.org", serverKey = "k") }; assertEquals("https://radar.example.org", old.settings.value.server); assertEquals("k", old.settings.value.serverCode)
            old.edit { it.copy(serverUrl = "") }; assertEquals(standardServer, old.settings.value.server); assertEquals("", old.settings.value.serverCode)
        } finally { standardServer = "" }
    }

    @Test fun addressesAreAskedForAndNotKept() {
        fun find(q: String) = runBlocking { Remote(store).addresses(q) }
        val before = store.settings.value to store.state.value
        server.enqueue(MockResponse().setBody("""{"places":[{"label":"Herzl 5, Haifa","lat":32.81,"lon":34.99,"precision":"HOUSE"},{"label":"Paris","lat":48.0,"lon":2.0}]}"""))
        assertEquals(Remote.Found.Places(listOf(Address("Herzl 5, Haifa", 32.81, 34.99, Precision.HOUSE))), find(" הרצל 5 "))
        val r = server.takeRequest(); assertEquals("POST", r.method); assertEquals("/v1/geocode", r.path); assertEquals("הרצל 5", r.body.readUtf8()); assertEquals("s", r.getHeader("X-Key"))
        server.enqueue(MockResponse().setResponseCode(429)); assertEquals(Remote.Found.Full, find("abc")); for (c in listOf(404, 503)) { server.enqueue(MockResponse().setResponseCode(c)); assertEquals(Remote.Found.Failed, find("abc")) }
        server.enqueue(MockResponse().setBody("<html>")); assertEquals(Remote.Found.Failed, find("abc")); assertEquals("nothing is saved", before, store.settings.value to store.state.value)
        store.edit { it.copy(serverUrl = "") }; assertEquals(Remote.Found.Failed, find("abc"))
    }

    @Test fun failuresKeepTheList() {
        server.enqueue(list("r1", event("e"))); fetch()
        for ((a, why) in listOf(MockResponse().setResponseCode(401) to "Wrong access code", MockResponse().setResponseCode(503) to "Server is starting", MockResponse().setBody("<html>hello") to "Not a Hafgana Radar server",
            MockResponse().setHeader("X-Age", "10").setBody("{}") to "Not a Hafgana Radar server", MockResponse().setResponseCode(204).setHeader("X-Age", "1000") to "Server has stopped checking")) {
            server.enqueue(a); assertEquals(Remote.Answer.FAILED, fetch()); assertEquals(why, state.server.error); assertEquals("e", state.events.single().id)
        }
        server.enqueue(MockResponse().setResponseCode(204).setHeader("X-Age", "0")); fetch(); assertNull(state.server.error)
    }

    @Test fun anotherServerIsAskedForEverything() {
        server.enqueue(list("r1", event("e"))); fetch(); server.takeRequest(); store.edit { it.copy(serverUrl = server.url("/x").toString()) }
        server.enqueue(list("r9", event("f", "haifa"))); fetch(); assertEquals("/x/v1/events?rev=&wait=0", server.takeRequest().path); assertEquals(listOf("f"), state.events.map { it.id })
    }

    @Test fun oneBadEventDoesNotCostTheOthers() {
        val bad = json.encodeToString(event("b")).replace("DEMONSTRATION", "FLASH_MOB"); val evil = event("c", "haifa", "javascript:alert(1)"); val dateless = event("d").copy(date = "yesterday")
        val body = """{"v":2,"rev":"r","new":1,"events":[$bad,${json.encodeToString(event("a"))},${json.encodeToString(evil)},${json.encodeToString(dateless)},7]}"""
        server.enqueue(MockResponse().setHeader("X-Age", "0").setBody(body)); assertEquals(Remote.Answer.NEW, fetch())
        assertEquals(setOf("a", "c"), state.events.map { it.id }.toSet()); assertEquals("", state.events.first { it.id == "c" }.sources[0].url)
    }

    @Test fun anEventIsNotAnnouncedTwiceWhenTheServerCallsItOtherwise() {
        val before = State(events = listOf(event("mine", post = "https://t.me/a/1"), event("same", "haifa")), alerted = setOf("mine", "same", "gone"), alertedLive = setOf("mine"))
        val s = before.with(Snapshot(events = listOf(event("theirs", post = "https://t.me/a/1"), event("same", "haifa"), event("other", "karkur", "https://t.me/a/1"))), Instant.ofEpochMilli(now))
        assertEquals(setOf("theirs", "same"), s.alerted); assertEquals(setOf("theirs"), s.alertedLive)
    }

    @Test fun whatThisPhoneFoundItselfStays() {
        val s = Scanner(store, tmp.newFolder(), emptyList())
        s.ingest(listOf(Post("X: rep", Category.X, "https://x.com/search?q=1", "מפגינים חוסמים כעת את צומת קפלן בתל אביב", Instant.ofEpochMilli(now)))); assertEquals(1, state.own.size)
        server.enqueue(list("r1", event("h", "haifa"))); fetch(); assertEquals(setOf("kaplan", "haifa"), state.events.map { it.placeId }.toSet())
        server.enqueue(list("r2")); fetch(); assertEquals("the server's own event is gone, ours is not", setOf("kaplan"), state.events.map { it.placeId }.toSet())
    }

    @Test fun addresses() {
        assertEquals("https://a.onrender.com", Remote.address(" a.onrender.com/ ")); assertEquals("https://a.b/c", Remote.address("https://a.b/c/")); for (x in listOf("", "  ", "https://", "a b", "https://u:p@a.b", "ftp://a.b")) assertNull(x, Remote.address(x))
    }

    /** Against a server that is really running: HAFGANA_SERVER=http://localhost:8080 */
    @Test fun realServer() {
        val url = System.getenv("HAFGANA_SERVER"); Assume.assumeTrue(url != null); store.edit { it.copy(serverUrl = url!!, serverKey = System.getenv("HAFGANA_KEY").orEmpty()) }
        assertEquals(state.server.error, Remote.Answer.NEW, fetch()); println("REAL ${state.events.size} events, ${state.health.size} feeds"); assertTrue(state.events.size > 20); assertEquals(Remote.Answer.SAME, fetch())
    }
}
