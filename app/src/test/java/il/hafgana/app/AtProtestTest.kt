package il.hafgana.app

import android.location.Location
import il.hafgana.engine.*
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AtProtestTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer(); private lateinit var store: Store
    private val kaplan = Places["kaplan"]!!; private val day = LocalDate.of(2027, 1, 1)
    private var here: Location? = spot(0.004); private var proofs = mutableListOf<String>(); private var proof: String? = "proof"
    private fun spot(off: Double, acc: Float = 20f) = Location("gps").apply { latitude = kaplan.lat + off; longitude = kaplan.lon; accuracy = acc; time = System.currentTimeMillis() }
    @Before fun start() { server.start(); store = Store(tmp.newFolder()); store.edit { it.copy(serverUrl = server.url("/").toString(), serverKey = "s") } }
    @After fun stop() { runCatching { server.shutdown() } }
    private fun answer(there: Boolean = true, d: LocalDate = day) = runBlocking { AtProtest(store, position = { here }, proof = { p, h -> assertEquals(77L, p); proofs += h; proof }).answer(77, kaplan, there, d) }

    @Test fun sendsTheNameOfThePlaceAndNoPosition() {
        server.enqueue(MockResponse().setBody("""{"there":2,"over":1,"age":0}""")); assertEquals(AtProtest.Result.Thanks(Answers(2, 1, 0)), answer())
        val q = server.takeRequest(); assertEquals("/v1/answer", q.path); assertEquals("POST", q.method); assertEquals("s", q.getHeader("X-Key")); val body = q.body.readUtf8(); val o = Json.parseToJsonElement(body).jsonObject
        assertEquals(setOf("place", "there", "phone", "token"), o.keys); assertEquals("kaplan", o["place"]!!.jsonPrimitive.content); assertFalse("32." in body || "34." in body)
        val phone = o["phone"]!!.jsonPrimitive.content; assertFalse(store.settings.value.answerSeed in body); assertEquals(AnswerPost.hash("kaplan", true, phone), proofs.single())
        server.enqueue(MockResponse().setBody("{}")); answer(false); assertEquals("the same phone counts once", phone, Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["phone"]!!.jsonPrimitive.content)
        server.enqueue(MockResponse().setBody("{}")); answer(d = day.plusDays(1)); assertNotEquals("another protest, another number", phone, Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject["phone"]!!.jsonPrimitive.content)
    }
    @Test fun nothingIsSentFromElsewhere() {
        here = spot(0.02); assertEquals(AtProtest.Result.TooFar, answer()); here = spot(0.02, 5_000f); assertEquals("a vague position does not widen the circle", AtProtest.Result.TooFar, answer())
        here = null; assertEquals(AtProtest.Result.NoPosition, answer()); here = spot(0.0).apply { isMock = true }; assertEquals(AtProtest.Result.NoPosition, answer())
        here = spot(0.0); proof = null; assertEquals(AtProtest.Result.NotConfirmed, answer()); assertEquals(0, server.requestCount); assertEquals(1, proofs.size)
    }
    @Test fun refusalsAreExplained() {
        for ((code, r) in listOf(403 to AtProtest.Result.NotConfirmed, 409 to AtProtest.Result.NotLive, 429 to AtProtest.Result.TooMany, 503 to AtProtest.Result.Failed, 404 to AtProtest.Result.Failed)) { server.enqueue(MockResponse().setResponseCode(code)); assertEquals(r, answer()) }
        server.enqueue(MockResponse().setBody("<html>")); assertEquals(AtProtest.Result.Failed, answer()); store.edit { it.copy(serverUrl = "") }
    }
    @Test fun readsWhatOthersSaid() = runBlocking {
        val r = Remote(store); server.enqueue(MockResponse().setBody("""{"on":true,"project":77,"new":1,"places":{"kaplan":{"there":3,"over":1,"age":60},"x":{"there":-1}}}"""))
        assertEquals(AnswerList(true, 77, mapOf("kaplan" to Answers(3, 1, 60))), r.answers()); assertEquals("/v1/answers", server.takeRequest().path)
        server.enqueue(MockResponse().setResponseCode(404)); assertNull("an older server", r.answers()); server.enqueue(MockResponse().setBody("[]")); assertNull(r.answers())
    }
    @Test fun onlyAnExactPositionOfNowIsUsed() = runBlocking {
        val app = RuntimeEnvironment.getApplication(); val lm = app.getSystemService(android.location.LocationManager::class.java); assertNull("not allowed", AtProtest.fix(app))
        shadowOf(app).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION); shadowOf(lm).setProviderEnabled("gps", true)
        shadowOf(lm).setLastKnownLocation("gps", spot(0.0)); assertEquals(20f, AtProtest.fix(app)!!.accuracy)
    }
    @Test fun agreeingKeepsOneNumber() { assertEquals("", store.settings.value.answerSeed); AtProtest.agree(store); val a = store.settings.value.answerSeed; assertEquals(32, a.length); AtProtest.agree(store); assertEquals(a, store.settings.value.answerSeed) }
}
