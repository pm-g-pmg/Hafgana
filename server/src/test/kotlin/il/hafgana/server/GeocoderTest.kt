package il.hafgana.server

import il.hafgana.app.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.*
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.time.Instant
import java.util.Collections
import kotlin.test.*

class GeocoderTest {
    private val asked = Collections.synchronizedList(mutableListOf<RecordedRequest>())
    private var geo: () -> MockResponse = { ok() }
    private var search: () -> MockResponse = { ok() }
    private val tomtom = MockWebServer().apply { dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { asked += request; return if ("/geocode/" in request.path!!) geo() else search() } }; start() }
    private var now = Instant.parse("2026-12-28T12:00:00Z").toEpochMilli()
    @AfterTest fun stop() = tomtom.shutdown()
    private fun geocoder(cap: Int = 600, searches: Int = 80, key: String = "secret-key") = Geocoder(key, cap, searches, tomtom.url("/").toString().trimEnd('/')) { now }
    private fun ok(vararg r: String) = MockResponse().setBody("""{"summary":{},"results":[${r.joinToString()}]}""")
    private fun fail(code: Int) = MockResponse().setResponseCode(code)
    private fun house(street: String, n: String, city: String, lat: Double = 32.07) = """{"type":"Point Address","address":{"streetNumber":"$n","streetName":"$street","municipality":"$city"},"position":{"lat":$lat,"lon":34.79}}"""
    private fun street(name: String, city: String, lat: Double = 32.06, type: String = "Street") = """{"type":"$type","address":{"streetName":"$name","municipality":"$city"},"position":{"lat":$lat,"lon":34.77}}"""
    private fun town(name: String) = """{"type":"Geography","address":{"municipality":"$name","freeformAddress":"$name"},"position":{"lat":32.16,"lon":34.84}}"""
    private fun poi(name: String, street: String, n: String, city: String, lat: Double = 32.0745) = """{"type":"POI","poi":{"name":"$name"},"address":{"streetNumber":"$n","streetName":"$street","municipality":"$city"},"position":{"lat":$lat,"lon":34.7921}}"""
    private fun Geocoder.labels(q: String) = (find(q) as Geocoder.Answer.Found).places.map { it.label }
    private val counts get() = asked.count { "/geocode/" in it.path!! } to asked.count { "/search/2/search/" in it.path!! }

    @Test fun anAddressNeedsOnlyGeocoding() {
        geo = { ok(house("דרך מנחם בגין", "132", "תל אביב יפו"), street("דרך מנחם בגין", "תל אביב יפו"), """{"type":"Street","address":{"streetName":"Elsewhere"},"position":{"lat":48.0,"lon":2.0}}""", """{"type":"broken"}""") }
        val g = geocoder(); assertEquals(Geocoder.Answer.Found(listOf(Address("דרך מנחם בגין 132, תל אביב יפו", 32.07, 34.79, Precision.HOUSE), Address("דרך מנחם בגין, תל אביב יפו", 32.06, 34.77, Precision.STREET))), g.find("  דרך מנחם   בגין 132 תל אביב "))
        assertEquals(1 to 0, counts); val u = asked[0].requestUrl!!; assertEquals("דרך מנחם בגין 132 תל אביב.json", u.pathSegments.last()); assertEquals("he-IL", u.queryParameter("language")); assertEquals("secret-key", u.queryParameter("key")); assertNull(u.queryParameter("typeahead"), "refused by TomTom since 2024")
        g.find("a/../b?key=x"); assertEquals(listOf("search", "2", "geocode", "a/../b?key=x.json"), asked[1].requestUrl!!.pathSegments); assertEquals("en-GB", asked[1].requestUrl!!.queryParameter("language"))
    }
    @Test fun thePlaceNameNeedsSearch() {
        geo = { ok(street("עזריאלי", "חולון"), house("הרצל", "1", "חיפה", 32.8)) }; search = { ok(poi("קניון עזריאלי", "דרך מנחם בגין", "132", "תל אביב יפו")) }
        val g = geocoder(); assertEquals(listOf("קניון עזריאלי, דרך מנחם בגין 132, תל אביב יפו", "עזריאלי, חולון"), g.labels("קניון עזריאלי"), "what has nothing in common is left out")
        assertEquals(Precision.HOUSE, (g.find("קניון עזריאלי") as Geocoder.Answer.Found).places[0].precision); assertEquals(1 to 1, counts, "the second time is remembered")
        val u = asked[1].requestUrl!!; assertEquals("true", u.queryParameter("typeahead")); assertTrue("POI" in u.queryParameter("idxSet")!!)
    }
    @Test fun typingOnReusesWhatSearchFound() {
        geo = { ok() }; search = { ok(poi("קניון עזריאלי", "דרך מנחם בגין", "132", "תל אביב יפו"), poi("קניון עזריאלי", "המלך פייסל", "1", "עכו", 32.93)) }
        val g = geocoder(); for (q in listOf("קני", "קניון", "קניון עזר", "קניון עזרי", "קניון עזריאלי")) g.find(q)
        assertEquals(1, g.search.used); assertEquals(listOf("קניון עזריאלי, המלך פייסל 1, עכו"), g.labels("קניון עזריאלי עכו")); assertEquals(1, g.search.used); g.labels("קניון עזריאלי חולון"); assertEquals(2, g.search.used, "another town is another question")
    }
    @Test fun whichAnswersCount() {
        fun spent(q: String, vararg r: String): Int { geo = { ok(*r) }; search = { ok() }; return geocoder().also { it.find(q) }.search.used }
        for ((q, r) in listOf("Herzl 12 Rishon Lezion" to house("Herzl Street", "12", "Rishon Letsiyon"), "דיזנגוף 50 תל אב" to house("רחוב דיזנגוף", "50", "תל אביב יפו"), "Dizengof 50" to house("Dizengoff Street", "50", "Tel Aviv-Yafo"), "Jaffa Street Jerusalem" to street("Jaffa Street", "West Jerusalem"),
            "ז'בוטינסקי 10 בני ברק" to house("רחוב ז׳בוטינסקי", "10", "בני ברק"), "הרצל בחיפה" to street("רחוב הרצל", "חיפה"), "הרצליה" to town("הרצליה"), "דיזנ" to street("רחוב דיזנגוף", "תל אביב יפו"), "רחוב השוק 5 תל אביב" to house("רחוב השוק", "5", "תל אביב יפו"))) assertEquals(0, spent(q, r), q)
        for ((q, r) in listOf("Azrieli Mall Tel Aviv" to street("Azrieli Street", "Tel Aviv-Yafo"), "ichilov tel aviv" to town("Tel Aviv-Yafo"), "איכילוב" to street("רחוב איילון", "חולון"), "קניון עזריאלי 132" to house("רחוב עזריאלי", "132", "חולון"))) assertEquals(1, spent(q, r), q)
        assertEquals(0, spent("קניון"), "the bare word says nothing yet"); assertEquals(0, spent("132 5"))
    }
    @Test fun addressesGoOnWhenSearchIsUsedUp() {
        geo = { ok(street("עזריאלי", "חולון")) }; search = { ok(poi("קניון עזריאלי", "דרך מנחם בגין", "132", "תל אביב יפו")) }; val g = geocoder(searches = 1)
        g.labels("קניון איילון"); assertEquals(listOf("עזריאלי, חולון"), g.labels("קניון עזריאלי")); geo = { ok() }; assertEquals(emptyList(), g.labels("קניון רננים")); assertEquals(1, g.search.used)
        geo = { ok(house("רחוב הרצל", "5", "חיפה")) }; assertEquals(listOf("רחוב הרצל 5, חיפה"), g.labels("הרצל 5 חיפה"))
        now += 86_400_000; geo = { ok() }; assertEquals(1, g.labels("קניון עזריאלי").size)
    }
    @Test fun theDailyLimitsHold() {
        geo = { ok(street("Aaa", "Haifa")) }; val g = geocoder(2, 1); g.labels("aaa"); g.labels("aaa haifa"); assertEquals(Geocoder.Answer.Full, g.find("aaa h").let { g.find("bbb") }); assertEquals(2 to 1, counts); assertEquals(1, g.labels("aaa").size, "what is remembered costs nothing")
        now += 86_400_000; g.labels("aaa"); assertEquals(1, g.geocoding.used); assertEquals(Geocoder.Answer.Full, geocoder(0, 0).find("aaaa")); assertEquals(Geocoder.Answer.Unavailable, geocoder(key = "").find("aaaa")); assertEquals(3 to 1, counts)
    }
    @Test fun theSameTextIsForgottenInTime() {
        geo = { ok(street("Herzl", "Haifa")) }; val g = geocoder(); g.labels("Herzl"); g.labels("herzl "); assertEquals(1, asked.size); assertEquals(1, g.remembered)
        now += Geocoder.KEEP + 1; g.forget(); assertEquals(0, g.remembered); g.labels("herzl"); assertEquals(2, asked.size); assertEquals(0, g.labels("he").size); assertEquals(2, asked.size)
    }
    @Test fun oneRefusedServiceLeavesTheOther() {
        geo = { fail(403) }; search = { ok(house("Herzl Street", "5", "Haifa")) }; val g = geocoder(); assertEquals(listOf("Herzl Street 5, Haifa"), g.labels("herzl 5 haifa")); assertTrue("refuses the Geocoding API" in g.summary(), g.summary()); g.find("herzl 6 haifa"); assertEquals(1 to 2, counts, "a refusal is not tried again at once")
        now += 121_000; geo = { ok(house("Herzl Street", "5", "Haifa")) }; g.labels("herzl 5 haifa"); assertEquals(2 to 2, counts, "nothing of the time of the failure is kept"); assertFalse("refuses" in g.summary())
        search = { fail(403) }; geo = { ok() }; val h = geocoder(); assertEquals(emptyList(), h.labels("Azrieli mall")); assertTrue("refuses the Search API" in h.summary()); geo = { fail(500) }; assertEquals(Geocoder.Answer.Unavailable, h.find("Other mall"))
    }
    @Test fun withoutHebrewItAsksAgainWithoutALanguage() {
        geo = { if (asked.last().requestUrl!!.queryParameter("language") != null) fail(400) else ok(street("הרצל", "חיפה")) }; val g = geocoder(); assertEquals(1, g.labels("הרצל").size); g.labels("הרצל חיפה"); assertEquals(3, g.geocoding.used); assertEquals(0, g.search.used)
    }
    @Test fun neitherTextNorKeyShowsUpAnywhere() {
        val out = ByteArrayOutputStream(); val (o, e) = System.out to System.err; val g = geocoder(); val hub = Hub(geocoder = g, traffic = TrafficWatch("secret-key", 1)); val p = hub.start(0); val seen = StringBuilder()
        System.setOut(PrintStream(out, true)); System.setErr(PrintStream(out, true))
        try {
            val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
            for (r in listOf(fail(500).setBody("secret-key Zamenhof"), MockResponse().setBody("secret-key Zamenhof is no json"), MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST), fail(403))) {
                geo = { r.clone() }; search = { r.clone() }
                http.newCall(Request.Builder().url("http://localhost:$p/v1/geocode").post("Zamenhof 7".toRequestBody()).build()).execute().use { seen.append(it.headers).append(it.body!!.string()); assertEquals(503, it.code) }
                http.newCall(Request.Builder().url("http://localhost:$p/traffic").build()).execute().use { seen.append(it.body!!.string()) }
            }
        } finally { System.setOut(o); System.setErr(e); hub.stop() }
        val all = seen.toString() + out; assertTrue("refuses the Search API" in all); assertFalse("secret-key" in all, all); assertFalse("Zamenhof" in all, all)
    }
}
