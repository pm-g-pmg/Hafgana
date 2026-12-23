package il.hafgana.app

import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Canvas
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
import java.io.File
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

    private fun scan() {
        val at = ZonedDateTime.now(ISRAEL).minusMinutes(5).format(DateTimeFormatter.RFC_1123_DATE_TIME)
        fun item(t: String, n: Int) = "<item><title>$t</title><link>https://x/$n</link><pubDate>$at</pubDate></item>"
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(r: RecordedRequest) = when (r.path) {
                "/a" -> MockResponse().setBody("<rss><channel>" + item("כביש 4 חסום כעת במחלף גהה: מפגינים חרדים חוסמים את הכביש במחאה על מעצר עריק, ההפגנה הוכרזה בלתי חוקית", 1) +
                    item("כוח קפלן: מחר בשעה 19:00 הפגנה נגד הממשלה בצומת קפלן, באישור המשטרה", 2) + item("מחר ב-20:00 הפגנה בחיפה, מרכז חורב, להשבת החטופים", 3) + "</channel></rss>")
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

    private fun shot(name: String) {
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888); v.draw(Canvas(b))
        File("build/shots").apply { mkdirs() }.resolve("$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun screens() {
        scan()
        val opened = mutableStateOf<String?>(null)
        rule.setContent { Root(store, opened) }
        rule.onNodeWithText("Geha interchange (Rd 4)").assertIsDisplayed(); rule.onAllNodesWithText("Live now").assertCountEquals(2) // sort chip and card badge
        shot("events_en")
        rule.onNodeWithText("Geha interchange (Rd 4)").performClick(); rule.onNodeWithText("Declared illegal by police").assertExists(); shot("detail_en")
        opened.value = null; store.edit { it.copy(hebrew = true) }; shot("events_he")
        rule.onNodeWithText("מקורות").performClick(); shot("sources_he"); store.edit { it.copy(hebrew = false) }
        rule.onNodeWithText("Settings").performClick(); shot("settings_en")
        store.edit { it.copy(onboarded = false) }; shot("onboarding_en"); rule.onNodeWithText("Start").assertExists()
    }
}
