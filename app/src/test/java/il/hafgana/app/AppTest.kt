package il.hafgana.app

import android.app.NotificationManager
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import il.hafgana.engine.*
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val server = MockWebServer()
    private val ctx get() = rule.activity
    private val store get() = Store.get(ctx)

    @Before fun reset() { store.edit { Settings(homeCity = "bnei_brak", onboarded = true, radiusKm = 25) }; store.update { State() } }
    @After fun stop() { runCatching { server.shutdown() } }

    /** With the date, because "tomorrow" alone is unclear in the small hours, when the tests may run too. */
    private val tomorrow get() = ZonedDateTime.now(ISRAEL).plusDays(1).let { "מחר (${it.dayOfMonth}.${it.monthValue})" }

    private fun scan() {
        val at = ZonedDateTime.now(ISRAEL).minusMinutes(5).format(DateTimeFormatter.RFC_1123_DATE_TIME)
        fun item(t: String, n: Int) = "<item><title>$t</title><link>https://x/$n</link><pubDate>$at</pubDate></item>"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest) = when (r.path) {
                "/a" -> MockResponse().setBody("<rss><channel>" + item("כביש 4 חסום כעת במחלף גהה: מפגינים חרדים חוסמים את הכביש במחאה על מעצר עריק, ההפגנה הוכרזה בלתי חוקית", 1) +
                    item("כוח קפלן: $tomorrow בשעה 19:00 הפגנה נגד הממשלה בצומת קפלן, באישור המשטרה", 2) + item("$tomorrow ב-20:00 הפגנה בחיפה, מרכז חורב, להשבת החטופים", 3) + "</channel></rss>")
                else -> MockResponse().setResponseCode(403)
            }
        }
        server.start()
        fun feed(id: String) = Feed(id, "Test $id", Kind.RSS, Category.NEWS, server.url("/$id").toString(), listOf(id))
        val r = runBlocking { Scanner(store, ctx.cacheDir, listOf(feed("a"), feed("b"))).scan() }!!
        assertEquals(1, r.ok); assertEquals(1, r.failed)
    }

    @Test fun scanStoresEventsAndAlertsOnlyNearby() {
        scan()
        assertEquals(setOf("geha", "kaplan", "horev"), store.state.value.events.map { it.placeId }.toSet())
        assertEquals("HTTP 403", store.state.value.health["b"]!!.error); assertTrue(store.state.value.lastScan > 0)
        Notifier.alert(ctx, store)
        val nm = shadowOf(ctx.getSystemService(NotificationManager::class.java))
        assertEquals("Haifa is outside 25 km", 2, nm.size())
        assertEquals(2, store.state.value.alerted.size)
        ctx.getSystemService(NotificationManager::class.java).cancelAll(); Notifier.alert(ctx, store)
        assertEquals("never twice", 0, nm.size())
    }

    @Test fun leavesGoogleAloneAfterRefusal() {
        server.dispatcher = object : Dispatcher() { override fun dispatch(r: RecordedRequest) = MockResponse().setResponseCode(429) }
        server.start()
        val list = (1..20).map { Feed("g$it", "G$it", Kind.GOOGLE, Category.NEWS, server.url("/$it").toString(), listOf("s$it")) }
        val s = Scanner(store, ctx.cacheDir, list)
        runBlocking { s.scan() }
        val first = server.requestCount
        assertTrue("at most the four already under way: $first", first in 1..4)
        runBlocking { s.scan(force = true) }
        assertEquals(first, server.requestCount)
        assertEquals("a failed scan is not shown as a check", 0L, store.state.value.lastScan)
    }

    @Test fun readsArticleListsAndXNotifications() {
        val at = ZonedDateTime.now(ISRAEL).minusMinutes(5).format(DateTimeFormatter.RFC_1123_DATE_TIME)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest) = MockResponse().setBody(if (r.path == "/f") "<rss><channel><item><title>אלו הצמתים שבהם ייערכו מחר הפגנות</title><link>${server.url("/art")}</link><pubDate>$at</pubDate></item></channel></rss>"
                else "<p>$tomorrow בשעה 19:00 יתקיימו הפגנות נגד הממשלה בצומת כרכור, בצומת רעננה ובצומת פולג.</p>")
        }
        server.start()
        val s = Scanner(store, ctx.cacheDir, listOf(Feed("f", "Site", Kind.RSS, Category.NEWS, server.url("/f").toString(), listOf("Site"))))
        runBlocking { s.scan(); s.scan() }
        assertEquals(setOf("karkur", "raanana_j", "poleg"), store.state.value.events.mapNotNull { it.placeId }.toSet())
        assertTrue(store.state.value.events.filter { it.placeId != null }.all { it.time == "19:00" })
        assertEquals("the article is opened once", 1, (1..server.requestCount).map { server.takeRequest().path }.count { it == "/art" })

        val n = androidx.core.app.NotificationCompat.Builder(ctx, "run").setContentTitle("Reporter").setContentText("מפגינים חוסמים כעת את כביש 1 בכניסה לירושלים").build()
        s.ingest(listOf(XListener.post(n, System.currentTimeMillis())!!))
        val x = store.state.value.events.single { it.placeId == "chords_bridge" }
        assertEquals(Status.LIVE, x.status(java.time.Instant.now())); assertEquals("X: Reporter", x.sources[0].outlet)
    }

    private fun shot(name: String) { rule.waitForIdle(); il.hafgana.app.ui.Shots.take(name) }

    @Test fun screens() {
        scan()
        val opened = mutableStateOf<String?>(null)
        rule.setContent { Root(store, opened) }
        val geha = store.state.value.events.single { it.placeId == "geha" }.id
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Demonstration · Hostages"))
        rule.onNodeWithText("Horev Center, Haifa").assertIsDisplayed()
        rule.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        rule.onAllNodesWithText("Live now").assertCountEquals(2) // summary tile and section heading
        // Named in the summary as the nearest live event, and again on its own card.
        rule.onNode(hasText("Nearest live event") and hasText("Geha interchange (Rd 4)", substring = true)).assertIsDisplayed()
        rule.onNode(hasText("Geha interchange (Rd 4)")).assertIsDisplayed()
        shot("flow_events_en")
        rule.onNode(hasText("Geha interchange (Rd 4)")).performClick(); assertEquals(geha, opened.value)
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Declared illegal by police")); rule.onNodeWithText("Declared illegal by police").assertIsDisplayed(); shot("flow_detail_en")
        opened.value = null; store.edit { it.copy(hebrew = true) }; shot("flow_events_he")
        rule.onNodeWithText("מקורות").performClick(); shot("flow_sources_he"); store.edit { it.copy(hebrew = false) }
        rule.onNodeWithText("Settings").performClick(); rule.onNodeWithText("Read X notifications").performScrollTo(); shot("flow_settings_en")
        store.edit { it.copy(onboarded = false) }; shot("flow_onboarding_en"); rule.onNodeWithText("Start").assertExists()
    }

    @Test fun ownServerIsEnteredAndLeft() {
        store.edit { it.copy(monitoring = false) }
        rule.setContent { val s by store.settings.collectAsState(); il.hafgana.app.ui.HafganaTheme(s.hebrew) { androidx.compose.foundation.layout.Column { il.hafgana.app.ui.ServerGroup(store, s) } } }
        val field = rule.onNode(hasSetTextAction() and hasText("Address of your own server (optional)"))
        field.performTextInput("http://plain.example"); rule.onNodeWithText("This is not a valid https address").assertExists(); rule.onNodeWithText("Connect").assertIsNotEnabled()
        field.performTextReplacement("radar.example.org/"); rule.onNode(hasSetTextAction() and hasText("Access code", substring = true)).performTextInput(" abc "); rule.onNodeWithText("Connect").performClick()
        assertEquals("https://radar.example.org", store.settings.value.serverUrl); assertEquals("abc", store.settings.value.serverKey)
        store.update { it.copy(server = ServerState("https://radar.example.org", "r", 1, 1)) }; rule.onNodeWithText("Connected").assertExists(); shot("server_en")
        store.update { it.copy(server = it.server.copy(error = "Wrong access code")) }; store.edit { it.copy(hebrew = true) }; rule.onNodeWithText("קוד גישה שגוי").assertExists(); shot("server_he")
        store.edit { it.copy(hebrew = false) }; rule.onNodeWithText("Use the standard server").performClick(); assertEquals("", store.settings.value.serverUrl)
    }
}
