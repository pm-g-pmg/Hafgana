package il.hafgana.server

import il.hafgana.app.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.*
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.Instant
import kotlin.test.*

class GeocoderTest {
    private val tomtom = MockWebServer().apply { start() }
    private var now = Instant.parse("2026-12-28T12:00:00Z").toEpochMilli()
    @AfterTest fun stop() = tomtom.shutdown()
    private fun geocoder(cap: Int = 500, key: String = "secret-key") = Geocoder(key, cap, tomtom.url("/").toString().trimEnd('/')) { now }
    private val body = """{"summary":{},"results":[
        {"type":"Point Address","address":{"streetNumber":"5","streetName":"הרצל","municipality":"חיפה","countryCode":"IL","freeformAddress":"הרצל 5, חיפה"},"position":{"lat":32.8101,"lon":34.9989}},
        {"type":"Street","address":{"streetName":"הרצל","municipality":"תל אביב"},"position":{"lat":32.06,"lon":34.77}},
        {"type":"Geography","address":{"municipality":"הרצליה","freeformAddress":"הרצליה"},"position":{"lat":32.16,"lon":34.84}},
        {"type":"Street","address":{"streetName":"Elsewhere"},"position":{"lat":48.0,"lon":2.0}}, {"type":"broken"}]}"""
    private fun ok() = tomtom.enqueue(MockResponse().setBody(body))
    private fun Geocoder.list(q: String) = (find(q) as Geocoder.Answer.Found).places

    @Test fun givesStreetAndTown() {
        ok(); val l = geocoder().list("  הרצל   5 ")
        assertEquals(listOf(Address("הרצל 5, חיפה", 32.8101, 34.9989, Precision.HOUSE), Address("הרצל, תל אביב", 32.06, 34.77, Precision.STREET), Address("הרצליה", 32.16, 34.84, Precision.PLACE)), l)
        val u = tomtom.takeRequest().requestUrl!!; assertEquals("הרצל 5.json", u.pathSegments.last()); assertEquals("true", u.queryParameter("typeahead")); assertEquals("he-IL", u.queryParameter("language")); assertEquals("secret-key", u.queryParameter("key"))
        ok(); geocoder().list("a/../b?key=x"); val v = tomtom.takeRequest().requestUrl!!; assertEquals(listOf("search", "2", "search", "a/../b?key=x.json"), v.pathSegments); assertEquals("en-GB", v.queryParameter("language"))
    }
    @Test fun theSameTextIsAskedOnceAndThenForgotten() {
        ok(); ok(); val g = geocoder(); g.list("Herzl"); g.list("herzl "); assertEquals(1, tomtom.requestCount); assertEquals(1, g.remembered)
        now += Geocoder.KEEP + 1; g.forget(); assertEquals(0, g.remembered); g.list("herzl"); assertEquals(2, tomtom.requestCount); assertEquals(0, g.list("he").size); assertEquals(2, tomtom.requestCount)
    }
    @Test fun theDailyLimitHolds() {
        repeat(3) { ok() }; val g = geocoder(2); g.list("aaa"); g.list("bbb"); assertEquals(Geocoder.Answer.Full, g.find("ccc")); assertEquals(3, g.list("aaa").size, "what is remembered costs nothing"); assertEquals(2, tomtom.requestCount)
        now += 86_400_000; g.list("ccc"); assertEquals(1, g.used); assertEquals(Geocoder.Answer.Full, geocoder(0).find("aaa")); assertEquals(Geocoder.Answer.Unavailable, geocoder(key = "").find("aaa")); assertEquals(3, tomtom.requestCount)
    }
    @Test fun aKeyWithoutSearchIsNotTriedAgainAndAgain() {
        tomtom.enqueue(MockResponse().setResponseCode(403)); val g = geocoder(); assertEquals(Geocoder.Answer.Unavailable, g.find("herzl")); g.find("other"); assertEquals(1, tomtom.requestCount); assertTrue("Search API" in g.summary(), g.summary())
        now += 11 * 60_000; ok(); assertEquals(3, g.list("herzl").size); assertFalse("Search API" in g.summary())
    }
    @Test fun withoutHebrewItAsksAgainWithoutALanguage() {
        tomtom.enqueue(MockResponse().setResponseCode(400)); ok(); ok(); val g = geocoder(); assertEquals(3, g.list("הרצל").size); tomtom.takeRequest(); assertNull(tomtom.takeRequest().requestUrl!!.queryParameter("language")); g.list("חיפה"); assertNull(tomtom.takeRequest().requestUrl!!.queryParameter("language")); assertEquals(3, g.used)
    }
    @Test fun neitherTextNorKeyShowsUpAnywhere() {
        val out = ByteArrayOutputStream(); val (o, e) = System.out to System.err; val g = geocoder(); val hub = Hub(geocoder = g, traffic = TrafficWatch("secret-key", 1)); val p = hub.start(0); val seen = StringBuilder()
        System.setOut(PrintStream(out, true)); System.setErr(PrintStream(out, true))
        try {
            val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
            fun ask() = http.newCall(Request.Builder().url("http://localhost:$p/v1/geocode").post("Zamenhof 7".toRequestBody()).build()).execute().use { seen.append(it.headers).append(it.body!!.string()); it.code }
            tomtom.enqueue(MockResponse().setResponseCode(500).setBody("secret-key Zamenhof")); assertEquals(503, ask())
            tomtom.enqueue(MockResponse().setBody("secret-key Zamenhof is no json")); assertEquals(503, ask())
            tomtom.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)); tomtom.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)); assertEquals(503, ask())
            tomtom.enqueue(MockResponse().setResponseCode(403)); assertEquals(503, ask())
            http.newCall(Request.Builder().url("http://localhost:$p/traffic").build()).execute().use { seen.append(it.body!!.string()) }
        } finally { System.setOut(o); System.setErr(e); hub.stop() }
        val all = seen.toString() + out; assertTrue("address search" in all); assertFalse("secret-key" in all, all); assertFalse("Zamenhof" in all, all)
    }
}
