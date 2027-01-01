package il.hafgana.server

import il.hafgana.app.*
import il.hafgana.engine.*
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.mockwebserver.*
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64
import kotlin.test.*

class CrowdTest {
    private var now = System.currentTimeMillis()
    private var verdict = Gate.Verdict.REAL; private var checks = 0
    private val gate = object : Gate { override var project = 77L; override fun check(token: String, hash: String) = verdict.also { checks++ }; override fun summary() = "" }
    private val crowd = Crowd(gate) { now }
    private val live = setOf("kaplan", "geha")
    private fun id(n: Int) = AnswerPost.phone("seed$n", "kaplan", "2027-01-01")
    private fun say(n: Int, there: Boolean, place: String = "kaplan", who: String = "1.1.1.$n") = crowd.answer(AnswerPost(place, there, id(n), "t"), live, who)
    private fun at(place: String = "kaplan") = crowd.list(live).places[place]

    @Test fun eachPhoneCountsOnceAndCanChangeItsMind() {
        assertEquals(Crowd.Result.Taken(Answers(1, 0, 0)), say(1, true)); say(1, true); say(2, true); now += 60_000; say(1, false); now += 30_000
        assertEquals(Answers(1, 1, 30), at()); assertNull(at("geha"))
    }
    @Test fun itTakesThreeToSayItIsOver() {
        say(1, false); say(2, false); assertFalse(at()!!.saysOver); say(3, false); assertTrue(at()!!.saysOver); (4..6).forEach { say(it, true) }; assertFalse(at()!!.saysOver, "as many say the opposite")
    }
    @Test fun answersAreForgotten() { say(1, true); now += Crowd.KEEP - 1; assertEquals(1, at()!!.there); now += 1; assertNull(at()); assertTrue("0 at 0 places" in crowd.summary()) }
    @Test fun onlyProtestsThatAreOn() { assertEquals(Crowd.Result.NotLive, say(1, true, "azrieli")); assertEquals(0, checks); say(1, true); assertTrue(crowd.list(setOf("geha")).places.isEmpty()) }
    @Test fun whatGoogleDoesNotConfirmIsNotCounted() {
        verdict = Gate.Verdict.REFUSED; repeat(20) { assertEquals(Crowd.Result.Refused, say(it, true, who = "9.9.9.9")) }; assertNull(at())
        assertEquals(Crowd.Result.TooMany, say(1, true, who = "9.9.9.9")); assertEquals(20, checks, "no more questions to Google for this caller"); now += 3_600_000; verdict = Gate.Verdict.REAL; assertTrue(say(1, true, who = "9.9.9.9") is Crowd.Result.Taken)
        verdict = Gate.Verdict.UNKNOWN; assertEquals(Crowd.Result.Off, say(2, true)); assertEquals(1, at()!!.there)
    }
    @Test fun offWithoutKeyOrBySwitch() {
        gate.project = 0; assertEquals(AnswerList(), crowd.list(live)); assertEquals(Crowd.Result.Off, say(1, true)); gate.project = 7
        val c = Crowd(gate, false) { now }; assertFalse(c.list(live).on); assertEquals(Crowd.Result.Off, c.answer(AnswerPost("kaplan", true, id(1), "t"), live, "a")); assertEquals(0, checks)
    }
    @Test fun nonsenseIsRefused() {
        for (p in listOf(AnswerPost("kaplan", true, "x", "t"), AnswerPost("kaplan", true, id(1), ""), AnswerPost("kaplan", true, id(1), "x".repeat(Crowd.MAX_TOKEN + 1)), AnswerPost("kaplan", true, id(1).uppercase().replace('0', 'G'), "t"))) assertEquals(Crowd.Result.Bad, crowd.answer(p, live, "a"))
    }
    @Test fun answersOfTwoProtestsCannotBeConnected() { assertNotEquals(AnswerPost.phone("s", "kaplan", "2027-01-01"), AnswerPost.phone("s", "geha", "2027-01-01")); assertNotEquals(AnswerPost.phone("s", "kaplan", "2027-01-01"), AnswerPost.phone("s", "kaplan", "2027-01-02")) }

    @Test fun throughTheServer() {
        val h = Hub("geheim", crowd = crowd) { now }; val p = h.start(0); val http = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).build()
        fun event(place: String, ended: Long? = null) = ProtestEvent(place, place, null, null, null, listOf(EventType.MARCH), Reason.OTHER, emptyList(), Legal.NOT_STATED, null, emptyList(), Tense.NOW, now - 1000, ended, false, listOf(SourceRef("o", Category.NEWS, "https://a/", "x", now)), now)
        fun post(body: String, key: String = "geheim") = http.newCall(Request.Builder().url("http://localhost:$p/v1/answer").header("X-Key", key).post(body.toRequestBody()).build()).execute().use { it.code to it.body!!.string() }
        fun get(path: String) = http.newCall(Request.Builder().url("http://localhost:$p$path").header("X-Key", "geheim").build()).execute().use { it.code to it.body!!.string() }
        fun body(place: String) = JSON.encodeToString(AnswerPost(place, true, id(1), "t"))
        try {
            assertEquals(409, post(body("kaplan")).first); h.publish(State(lastScan = now, events = listOf(event("kaplan"), event("haifa"), event("geha", now))))
            val before = JSON.decodeFromString<Snapshot>(get("/v1/events").second).rev
            assertEquals(200 to Answers(1, 0, 0), post(body("kaplan")).let { it.first to JSON.decodeFromString<Answers>(it.second) }); assertEquals(409, post(body("haifa")).first, "a city is no place to stand next to"); assertEquals(409, post(body("geha")).first, "ended")
            assertEquals(401, post(body("kaplan"), "falsch").first); assertEquals(400, post("{}").first); assertEquals(400, post("[").first); assertEquals(413, post("x".repeat(Crowd.MAX_TOKEN + 1001)).first); assertEquals(405, get("/v1/answer").first)
            assertEquals(AnswerList(true, 77, mapOf("kaplan" to Answers(1, 0, 0))), JSON.decodeFromString<AnswerList>(get("/v1/answers").second)); assertEquals(before, JSON.decodeFromString<Snapshot>(get("/v1/events").second).rev, "answers change no event")
            verdict = Gate.Verdict.REFUSED; assertEquals(403, post(body("kaplan")).first); assertEquals(401, get("/answers").first); assertEquals(200, get("/answers?code=geheim").first)
        } finally { h.stop() }
    }

    // ---- Google's side ----
    private val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val secret = Base64.getEncoder().encodeToString(pair.private.encoded)
    private val account = buildJsonObject { put("type", "service_account"); put("client_email", "a@b.iam"); put("private_key", "-----BEGIN PRIVATE KEY-----\n${secret.chunked(64).joinToString("\n")}\n-----END PRIVATE KEY-----\n") }.toString()
    private val hash = AnswerPost.hash("kaplan", true, id(1))
    private fun payload(app: String = "il.hafgana.radar", h: String = hash, at: Long = now, play: String = "PLAY_RECOGNIZED", device: String? = "MEETS_DEVICE_INTEGRITY") =
        """{"tokenPayloadExternal":{"requestDetails":{"requestPackageName":"$app","requestHash":"$h","timestampMillis":"$at"},"appIntegrity":{"appRecognitionVerdict":"$play"},"deviceIntegrity":{${device?.let { "\"deviceRecognitionVerdict\":[\"$it\"]" } ?: ""}}}}"""
    private fun google(run: (MockWebServer, Integrity, (MockResponse) -> Unit) -> Unit) {
        val web = MockWebServer(); var next = MockResponse().setResponseCode(400).setBody("""{"error":{"status":"INVALID_ARGUMENT"}}""")
        web.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = if (request.path == "/token") login(request) else next }
        web.start(); val u = web.url("").toString().trimEnd('/')
        try { run(web, Integrity(account, "77", 5, base = u, login = u) { now }) { next = it } } finally { web.shutdown() }
    }
    private var loginCode = 200; private var logins = 0
    private fun login(r: RecordedRequest): MockResponse {
        logins++; val jwt = java.net.URLDecoder.decode(r.body.readUtf8(), "UTF-8").substringAfter("assertion=").split('.')
        assertTrue(Signature.getInstance("SHA256withRSA").run { initVerify(pair.public); update("${jwt[0]}.${jwt[1]}".encodeToByteArray()); verify(Base64.getUrlDecoder().decode(jwt[2])) })
        val c = Json.parseToJsonElement(Base64.getUrlDecoder().decode(jwt[1]).decodeToString()).jsonObject; assertEquals("https://www.googleapis.com/auth/playintegrity", c["scope"]!!.jsonPrimitive.content); assertEquals("a@b.iam", c["iss"]!!.jsonPrimitive.content)
        return if (loginCode == 200) MockResponse().setBody("""{"access_token":"ticket","expires_in":3599}""") else MockResponse().setResponseCode(loginCode).setBody("""{"error":"invalid_grant"}""")
    }
    @Test fun onlyTheRealAppPasses() = google { web, g, next ->
        assertEquals(0, g.project); assertEquals(Gate.Verdict.UNKNOWN, g.check("t", hash)); g.trial(); assertEquals(77, g.project)
        next(MockResponse().setBody(payload())); assertEquals(Gate.Verdict.REAL, g.check("proof", hash)); assertEquals(1, logins, "one login serves for an hour")
        web.takeRequest(); web.takeRequest(); val q = web.takeRequest(); assertEquals("/v1/il.hafgana.radar:decodeIntegrityToken", q.path); assertEquals("Bearer ticket", q.getHeader("Authorization")); assertEquals("""{"integrity_token":"proof"}""", q.body.readUtf8())
    }
    @Test fun everyOtherProofIsRefused() {
        for (b in listOf(payload(app = "x.y"), payload(h = AnswerPost.hash("kaplan", false, id(1))), payload(at = now - 11 * 60_000), payload(play = "UNRECOGNIZED_VERSION"), payload(play = "UNEVALUATED", device = null), payload(device = null), payload(device = "MEETS_BASIC_INTEGRITY"), "{}", "[]"))
            google { _, g, next -> g.trial(); next(MockResponse().setBody(b)); assertEquals(Gate.Verdict.REFUSED, g.check("t", hash), b) }
        google { _, g, _ -> g.trial(); repeat(5) { assertEquals(Gate.Verdict.REFUSED, g.check("t", hash)) }; assertEquals(Gate.Verdict.UNKNOWN, g.check("t", hash), "limit of the day"); assertTrue("5 refused: invalid proof" in g.summary()); now += 86_400_000; assertEquals(Gate.Verdict.REFUSED, g.check("t", hash)) }
    }
    @Test fun aSetupThatDoesNotWorkKeepsItOffAndSaysWhy() {
        google { _, g, next -> next(MockResponse().setResponseCode(403).setBody("""{"error":{"status":"PERMISSION_DENIED","message":"secret 123"}}""")); g.trial(); assertEquals(0, g.project); assertTrue("HTTP 403 PERMISSION_DENIED" in g.summary()); assertFalse("123" in g.summary()) }
        loginCode = 400; google { _, g, _ -> g.trial(); assertEquals(0, g.project); assertTrue("does not accept the service account" in g.summary()) }
        loginCode = 200; google { _, g, next -> g.trial(); next(MockResponse().setResponseCode(503)); assertEquals(Gate.Verdict.UNKNOWN, g.check("t", hash)); assertEquals(77, g.project, "a passing fault does not hide the question"); next(MockResponse().setResponseCode(403)); g.check("t", hash); assertEquals(0, g.project) }
        for ((a, n) in listOf("" to "", "{}" to "7", "no json" to "7", account to "my-project", account to "")) { val g = Integrity(a, n); assertFalse(g.configured); g.trial(); assertEquals(0, g.project); assertFalse(secret.take(20) in g.summary()) }
    }
}
