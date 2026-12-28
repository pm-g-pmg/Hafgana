package il.hafgana.app

import il.hafgana.engine.*
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.charset.Charset
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScannerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private var answer: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(404) }
    private lateinit var store: Store
    /** Noon, so that "tomorrow" is clear whenever the tests run. */
    private var now = java.time.LocalDate.now(ISRAEL).atTime(12, 0).atZone(ISRAEL).toInstant().toEpochMilli()
    private val asked = java.util.Collections.synchronizedList(mutableListOf<String>())

    @Before fun start() {
        store = Store(tmp.newFolder())
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { asked += request.path!!; return answer(request) } }
        server.start()
    }
    @After fun stop() { runCatching { server.shutdown() } }

    private fun scanner(vararg f: Feed, online: () -> Boolean = { true }, budget: Long = 60_000) = Scanner(store, tmp.newFolder(), f.toList(), online = online, clock = { now }, budgetMs = budget)
    private fun rss(id: String, kind: Kind = Kind.RSS, covers: List<String> = listOf(id)) = Feed(id, id, kind, Category.NEWS, server.url("/$id").toString(), covers)
    private fun tg() = Feed("ch", "Channel", Kind.TELEGRAM, Category.NEWS, server.url("/s/ch").toString(), listOf("Channel"))
    private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ISRAEL)
    private fun feed(vararg t: String) = "<rss><channel>" + t.mapIndexed { i, x -> "<item><title>$x</title><link>https://x.co.il/$i${x.hashCode()}</link><pubDate>${date(now - 300_000).format(DateTimeFormatter.RFC_1123_DATE_TIME)}</pubDate></item>" }.joinToString("") + "</channel></rss>"
    private val plan = "מחר בשעה 19:00 הפגנה נגד הממשלה בצומת קפלן"
    private fun ok(s: String) = MockResponse().setBody(s)

    // ---- Telegram ----
    private val channel = sortedMapOf<Long, String>()
    /** Behaves like t.me/s: 20 posts, the newest, or those after / before a number. */
    private fun page(r: RecordedRequest): MockResponse {
        val u = r.requestUrl!!; val after = u.queryParameter("after")?.toLong(); val before = u.queryParameter("before")?.toLong()
        val ids = channel.keys.toList().let { k -> if (after != null) k.filter { it > after }.take(20) else if (before != null) k.filter { it < before }.takeLast(20) else k.takeLast(20) }
        return ok(ids.joinToString("") { "<div class=\"tgme_widget_message\" data-post=\"ch/$it\"><div class=\"tgme_widget_message_text\">${channel[it]}</div><time datetime=\"${ZonedDateTime.ofInstant(Instant.ofEpochMilli(now - 600_000), ISRAEL).toOffsetDateTime()}\"></time></div>" })
    }
    private fun chatter(range: LongRange) = range.forEach { channel[it] = "שלום $it" }
    private fun run(s: Scanner, force: Boolean = false) = runBlocking { s.scan(force)!! }
    private fun places() = store.state.value.events.map { it.placeId }.toSet()

    @Test fun telegramLosesNothingWhenManyPostsArrive() {
        answer = ::page; chatter(1L..100); val s = scanner(tg())
        run(s); assertEquals(listOf("/s/ch"), asked.toList()); assertEquals(100L, store.state.value.memory.cursors["ch"])
        // 65 posts between two scans, the event right after the last one read
        chatter(101L..165); channel[101] = plan
        repeat(3) { asked.clear(); run(s) }
        assertEquals(setOf("kaplan"), places()); assertEquals(165L, store.state.value.memory.cursors["ch"])
        // The same when a full read is due after an hour: it goes back to the last mark.
        chatter(166L..230); channel[167] = "מחר בשעה 19:00 הפגנה נגד הממשלה בצומת כרכור"; now += 2 * ProtestEvent.HOUR; asked.clear(); run(s)
        assertTrue(asked.any { "before=" in it }); assertTrue("karkur" in places())
    }

    @Test fun telegramAsksOnlyForNewPostsInBetween() {
        answer = ::page; chatter(1L..50); val s = scanner(tg()); run(s); asked.clear(); repeat(3) { run(s) }
        assertEquals(List(3) { "/s/ch?after=50" }, asked.toList())
        assertTrue("an empty increment is no failure", store.state.value.health["ch"]!!.ok)
    }

    @Test fun telegramNoticesEditsAndLowerNumbers() {
        answer = ::page; chatter(1L..50); channel[50] = plan; val s = scanner(tg()); run(s)
        val id = store.state.value.events.single().id; assertFalse(store.state.value.events.single().cancelled)
        channel[50] = "ההפגנה מחר בשעה 19:00 בצומת קפלן בוטלה"; repeat(3) { now += 5 * 60_000; run(s) }
        store.state.value.events.single().let { assertTrue(it.cancelled); assertEquals("same event", id, it.id) }
        // Channel recreated: numbers start again.
        channel.clear(); chatter(1L..5); channel[6] = "מחר בשעה 19:00 הפגנה נגד הממשלה בצומת כרכור"; repeat(6) { now += 5 * 60_000; run(s) }
        assertEquals(6L, store.state.value.memory.cursors["ch"]); assertTrue("karkur" in places())
    }

    @Test fun telegramsShortAnswerIsRead() {
        chatter(1L..50); val json = kotlinx.serialization.json.JsonPrimitive("x")
        answer = { r -> assertEquals("XMLHttpRequest", r.getHeader("X-Requested-With")); page(r).let { ok(kotlinx.serialization.json.JsonPrimitive(it.getBody()!!.readUtf8()).toString()) } }
        val s = scanner(tg()); run(s); assertEquals(50L, store.state.value.memory.cursors["ch"]); assertTrue(json.isString)
        run(s); assertTrue("nothing new is no failure", store.state.value.health["ch"]!!.ok); assertEquals(50L, store.state.value.memory.cursors["ch"])
        channel[51] = plan; run(s); assertEquals(setOf("kaplan"), places())
        answer = { ok("\"broken") }; run(s); assertFalse(store.state.value.health["ch"]!!.ok); assertEquals(51L, store.state.value.memory.cursors["ch"])
    }

    /** What a day costs: whole pages only as often as edits matter. */
    @Test fun wholePagesAreReadOnlyWhereSomethingIsOn() {
        fun whole(hours: Int, each: () -> Unit = {}): Int { val s = scanner(tg()); run(s); asked.clear(); repeat(hours * 12) { now += 5 * 60_000; each(); run(s) }; return asked.count { it == "/s/ch" } }
        answer = ::page; chatter(1L..50); assertEquals("silent", 2, whole(7))
        var n = 50L; assertEquals("chatting", 6, whole(6) { channel[++n] = "שלום $n" })
        channel[++n] = plan; assertTrue("reports something that is coming", whole(2) in 7..8)
    }

    @Test fun searchesLookBackADayEveryFourHours() {
        answer = { ok(feed()) }; val g = Feed("g", "g", Kind.GOOGLE, Category.NEWS, server.url("/g").toString() + "?w=WINDOW", emptyList()); val s = scanner(g)
        repeat(8 * 12) { run(s); now += 5 * 60_000 }; assertEquals(2, asked.count { "1d" in it }); assertEquals(94, asked.count { "3h" in it })
        now += 3 * ProtestEvent.HOUR; asked.clear(); run(s); assertTrue("after a gap", "1d" in asked.single())
    }

    @Test fun marksAreOnlySavedTogetherWithTheEvents() {
        channel[1] = plan; val slow = rss("slow"); val go = CompletableDeferred<Unit>()
        answer = { r -> if (r.path!!.startsWith("/s/")) page(r) else { go.complete(Unit); MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) } }
        runBlocking { val j = launch(Dispatchers.Default) { scanner(tg(), slow).scan() }; go.await(); delay(300); j.cancelAndJoin() }
        assertTrue(store.state.value.memory.cursors.isEmpty()); assertFalse(store.scanning.value)
        run(scanner(tg())); assertEquals(setOf("kaplan"), places())
    }

    @Test fun aSlowHostDoesNotCostTheOthers() {
        answer = { r -> if (r.path == "/slow") MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE) else ok(feed(plan)) }
        val t = System.currentTimeMillis(); val r = run(scanner(rss("slow"), rss("good"), budget = 1500))
        assertTrue(System.currentTimeMillis() - t < 8000); assertEquals(1, r.ok); assertEquals(0, r.failed); assertEquals(setOf("kaplan"), places())
    }

    // ---- network ----
    @Test fun offlineIsNobodysFault() {
        var net = false; answer = { ok(feed(plan)) }; val s = scanner(rss("a"), online = { net })
        assertTrue(run(s).offline); assertTrue(asked.isEmpty()); assertTrue(store.state.value.health.isEmpty()); assertEquals(0L, store.state.value.lastScan)
        // Connected, but nothing answers at all.
        net = true; val dead = Feed("a", "a", Kind.RSS, Category.NEWS, "http://127.0.0.1:1/", listOf("a")); val t = scanner(dead)
        repeat(4) { assertTrue(run(t).offline) }; assertTrue(store.state.value.health.isEmpty())
        assertEquals(1, run(s).ok); assertEquals(listOf(false, false, false, false, false, true), store.state.value.scans.map { it.online })
    }

    @Test fun failingSourcesAreAskedLessOften() {
        var n = 0
        answer = { r -> if (r.path == "/bad") MockResponse().setResponseCode(500) else ok(feed(plan, "news ${n++}")) }; val s = scanner(rss("bad"), rss("good"))
        repeat(8) { run(s) }; assertEquals(8, asked.count { it == "/good" }); assertEquals(4, asked.count { it == "/bad" })
    }

    @Test fun refusalIsRememberedAfterARestart() {
        answer = { r -> if (r.path == "/g") MockResponse().setResponseCode(429) else MockResponse().setResponseCode(429).setHeader("Retry-After", "120") }
        run(scanner(rss("g", Kind.GOOGLE))); run(scanner(rss("g", Kind.GOOGLE))); assertEquals(1, asked.count { it == "/g" })
        now += 15 * 60_000; run(scanner(rss("g", Kind.GOOGLE))); assertEquals(2, asked.count { it == "/g" })
        run(scanner(rss("a"))); run(scanner(rss("a"))); assertEquals(1, asked.count { it == "/a" }); now += 121_000; run(scanner(rss("a"))); assertEquals(2, asked.count { it == "/a" })
    }

    @Test fun restartDoesNotRepeatTheHourlySweep() {
        answer = { ok(feed()) }; val list = (1..9).map { rss("g$it", Kind.GOOGLE) }.toTypedArray()
        run(scanner(*list)); assertEquals(9, asked.size); asked.clear(); run(scanner(*list)); assertEquals(3, asked.size)
        asked.clear(); now += 3 * ProtestEvent.HOUR; run(scanner(*list)); assertEquals("after a long break all at once", 9, asked.size)
        asked.clear(); now -= 24 * ProtestEvent.HOUR; run(scanner(*list)); assertEquals("clock set back", 9, asked.size)
    }

    @Test fun neverRunsTwiceAtOnce() {
        answer = { ok(feed(plan)).setBodyDelay(500, java.util.concurrent.TimeUnit.MILLISECONDS) }; val s = scanner(rss("a"))
        val r = runBlocking { listOf(async(Dispatchers.Default) { s.scan() }, async(Dispatchers.Default) { s.scan(true) }).awaitAll() }
        assertEquals(1, r.count { it == null }); assertEquals(1, asked.size)
    }

    @Test fun cacheAlwaysAsksButDownloadsOnce() {
        answer = { r -> if (r.getHeader("If-None-Match") == "\"1\"") MockResponse().setResponseCode(304) else ok(feed(plan)).setHeader("ETag", "\"1\"").setHeader("Cache-Control", "max-age=3600") }
        val s = scanner(rss("a")); run(s); assertEquals(1, run(s).ok); assertEquals("a fresh copy is still verified", 2, asked.size)
        server.takeRequest(); assertEquals("\"1\"", server.takeRequest().getHeader("If-None-Match")); assertEquals(1, store.state.value.health["a"]!!.items)
    }

    @Test fun largeAnswersAreCutOff() {
        answer = { MockResponse().setChunkedBody("x".repeat(Scanner.MAX_BYTES + 100_000), 100_000) }
        assertEquals(1, run(scanner(rss("a"))).failed); assertEquals("Too large", store.state.value.health["a"]!!.error)
        assertEquals(10, Scanner.capped(ByteArray(10).inputStream(), 10).size); assertThrows(java.io.IOException::class.java) { Scanner.capped(ByteArray(11).inputStream(), 10) }
    }

    @Test fun oldHebrewCharset() {
        val hebrew = Charset.forName("windows-1255"); val xml = "<?xml version=\"1.0\" encoding=\"windows-1255\"?>" + feed(plan)
        answer = { MockResponse().setBody(okio.Buffer().write(xml.toByteArray(hebrew))).setHeader("Content-Type", "text/xml") }
        run(scanner(rss("a"))); assertEquals(setOf("kaplan"), places())
        assertEquals("הפגנה", Scanner.decode("הפגנה".toByteArray(hebrew), hebrew)); assertEquals("הפגנה", Scanner.decode("\uFEFFהפגנה".toByteArray(), hebrew)); assertEquals("הפגנה", Scanner.decode("הפגנה".toByteArray(), null))
    }

    // ---- untrusted links ----
    @Test fun articlesOnlyFromTheirOwnSiteAndNotForEver() {
        fun item(link: String) = "<rss><channel><item><title>אלו הצמתים שבהם ייערכו מחר הפגנות</title><link>$link</link><pubDate>${date(now - 300_000).format(DateTimeFormatter.RFC_1123_DATE_TIME)}</pubDate></item></channel></rss>"
        var link = "http://10.0.0.1:9/admin"; answer = { r -> if (r.path == "/art") MockResponse().setResponseCode(500) else ok(item(link)) }
        val s = scanner(rss("a")); run(s); assertEquals(listOf("/a"), asked.toList())
        link = server.url("/art").toString(); repeat(5) { run(s) }; assertEquals("given up after three", 3, asked.count { it == "/art" })
        assertTrue(Scanner.sameSite("https://www.ynet.co.il/a", "https://m.ynet.co.il/b")); assertFalse(Scanner.sameSite("https://a.co.il/", "https://b.co.il/")); assertFalse(Scanner.sameSite("https://a.co.il/", "file:///data"))
        link = "javascript:alert(1)"; answer = { ok(item(link).replace("אלו הצמתים שבהם ייערכו מחר הפגנות", plan)) }; store.update { State() }; run(s); assertTrue(store.state.value.events.isEmpty())
    }

    @Test fun xCountsWhatWasPaidAndKeepsItsMark() {
        store.edit { it.copy(xToken = "k", xDailyCap = 100) }
        answer = { r -> if (r.path!!.startsWith("/2/")) ok("""{"data":[{"id":"12","author_id":"1","text":"$plan","created_at":"${Instant.ofEpochMilli(now - 60_000)}"}],"includes":{"users":[{"id":"1","username":"rep"}]}}""") else ok(feed()) }
        val s = Scanner(store, tmp.newFolder(), listOf(rss("a")), server.url("/").toString().removeSuffix("/"), clock = { now })
        run(s); assertEquals(1, store.state.value.xCount); assertEquals("12", store.state.value.xSince); assertEquals("https://x.com/rep/status/12", store.state.value.events.single().sources[0].url)
        run(s); assertTrue(asked.last { it.startsWith("/2/") }.contains("since_id=12")); assertEquals(2, store.state.value.xCount)
    }

    @Test fun xAsksOnlyForWhatIsWorthPaying() {
        store.edit { it.copy(xToken = "k", xDailyCap = 100) }; var n = 0
        answer = { r -> if (r.path!!.startsWith("/2/")) ok("""{"data":[${(1..r.requestUrl!!.queryParameter("max_results")!!.toInt()).joinToString(",") { """{"id":"${++n}","text":"$plan","created_at":"${Instant.ofEpochMilli(now - 60_000)}"}""" }}]}""") else ok(feed()) }
        val s = Scanner(store, tmp.newFolder(), listOf(rss("a")), server.url("/").toString().removeSuffix("/"), clock = { now })
        repeat(3) { run(s) }; assertEquals("noon: half is kept for the evening", 50, store.state.value.xCount); assertEquals("X", store.state.value.events.single().sources[0].outlet)
        assertTrue(asked.filter { it.startsWith("/2/") }.none { "author_id" in it || "expansions" in it })
        now += 5 * 3_600_000; repeat(3) { run(s) }; assertEquals(100, store.state.value.xCount)
    }

    @Test fun xQueriesFit() {
        val q = XQuery.all((1..60).map { "@account_no_$it" } + listOf("bad name", "x\") OR (a", "")); assertTrue(q.size > 2); assertTrue(q.all { it.length <= XQuery.MAX })
        assertEquals(60, q.sumOf { Regex("from:account_no_\\d+").findAll(it).count() }); assertTrue(q.none { "bad" in it || "\") OR (a" in it }); assertEquals(1, XQuery.all(emptyList()).size)
    }

    @Test fun aQuickScanLeavesGoogleAlone() {
        answer = { ok(feed(plan)) }; val s = scanner(rss("a"), rss("g", Kind.GOOGLE, emptyList())); run(s); asked.clear()
        runBlocking { s.scan(quick = true) }; assertEquals(listOf("/a"), asked.toList()); now += 2 * 3_600_000; asked.clear()
        runBlocking { s.scan(quick = true) }; assertEquals(listOf("/a"), asked.toList()); val deep = store.state.value.memory.lastDeep; run(s); assertTrue(store.state.value.memory.lastDeep > deep); assertTrue("/g" in asked)
    }

    @Test fun anXMarkThatIsTooOldIsGivenUp() {
        store.edit { it.copy(xToken = "k") }; store.update { it.copy(xSince = "12", lastScan = now - 60_000) }
        answer = { r -> if ("since_id" in r.path!!) MockResponse().setResponseCode(400) else if (r.path!!.startsWith("/2/")) ok("{}") else ok(feed()) }
        val s = Scanner(store, tmp.newFolder(), listOf(rss("a")), server.url("/").toString().removeSuffix("/"), clock = { now })
        run(s); assertFalse(store.state.value.health["x"]!!.ok); run(s); assertTrue("X works again", store.state.value.health["x"]!!.ok)
    }

    @Test fun samePostIsReadOnceAndAChangedOneAgain() {
        var text = plan; answer = { ok("<rss><channel><item><title>$text</title><link>https://x.co.il/1</link><pubDate>${date(1_800_000_000_000 - 300_000).format(DateTimeFormatter.RFC_1123_DATE_TIME)}</pubDate></item></channel></rss>") }
        now = 1_800_000_000_000; val s = scanner(rss("a")); repeat(3) { run(s) }; assertEquals(1, s.extracted.size); assertEquals(1, store.state.value.events.size)
        text = plan.replace("קפלן", "כרכור"); run(s); assertEquals(2, s.extracted.size); assertTrue("karkur" in places())
    }

    @Test fun outletNamesAndLongTextsAreTamed() {
        val p = Scanner.tame(Post("yn\u202eet\n" + "x".repeat(500), Category.NEWS, "https://a", "a".repeat(1_000_000), Instant.now()))
        assertTrue(p.outlet.startsWith("ynetx")); assertEquals(60, p.outlet.length); assertEquals(5_000, p.text.length)
        assertTrue(Catalog.sites.all { Scanner.tame(Post(it.name, it.category, "https://a", "", Instant.now())).outlet == it.name })
    }

    @Test fun aCityReportJoinedToASpotCanStillBeCorrected() {
        fun e(id: String, place: String, url: String, text: String) = event(id, place).copy(date = "2026-12-24", sources = listOf(SourceRef("Channel", Category.NEWS, url, text, 1)))
        val spot = Places["kaplan"]!!; val o = e("o", "kaplan", "https://t.me/ch/1", "old"); val n = e("n", spot.cityId!!, "https://t.me/ch/1", "new").copy(cancelled = true)
        val r = Scanner.revise(listOf(o), listOf(n)).single(); assertTrue(r.cancelled); assertEquals("o", r.id); assertEquals("the exact place stays", "kaplan", r.placeId)
        assertEquals("another place in the same post is not this event", listOf(o), Scanner.revise(listOf(o), listOf(n.copy(placeId = "haifa"))))
    }

    @Test fun quietChannelsAreAskedLessOftenButNeverForgotten() {
        answer = ::page; chatter(1L..5); val police = tg().copy(id = "p", category = Category.POLICE, url = server.url("/s/pol").toString())
        val s = scanner(tg(), police); repeat(8) { run(s) }; asked.clear(); repeat(6) { run(s) }
        assertEquals(6, asked.count { it.startsWith("/s/pol") }); assertTrue("$asked", asked.count { it.startsWith("/s/ch") } in 2..3)
        channel[6] = plan; repeat(3) { run(s) }; assertEquals("noticed within three scans", setOf("kaplan"), places())
        asked.clear(); run(s, force = true); assertEquals(1, asked.count { it.startsWith("/s/ch") })
    }
}
