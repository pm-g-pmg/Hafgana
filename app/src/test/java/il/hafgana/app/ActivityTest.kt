package il.hafgana.app

import android.content.Intent
import android.os.Bundle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
class ActivityTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication()
    private val store get() = Store.get(app)
    @Before fun reset() { store.edit { Settings(homeCity = "bnei_brak", onboarded = true) }; store.update { State(events = listOf(event("a"), event("b"))) } }

    private fun alert(flags: Int = 0) = Intent(app, MainActivity::class.java).putExtra("event", "a").addFlags(flags)
    /** What a rotation or a kill leaves behind when the activity was started by [i] and the user had [open] on screen. */
    private fun after(i: Intent, open: String?): String? {
        val a = Robolectric.buildActivity(MainActivity::class.java, i).create(Bundle().apply { putString("open", open) }); return Bundle().also { a.saveInstanceState(it); a.destroy() }.getString("open")
    }

    @Test fun anAlertOpensItsEventOnlyOnce() {
        val a = Robolectric.buildActivity(MainActivity::class.java, alert()).create(); val b = Bundle(); a.saveInstanceState(b); assertEquals("a", b.getString("open")); a.destroy()
        assertNull("closed before the rotation", after(alert(), null)); assertEquals("opened from the list", "b", after(Intent(app, MainActivity::class.java), "b"))
        val h = Robolectric.buildActivity(MainActivity::class.java, alert(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)).create(); val r = Bundle(); h.saveInstanceState(r); assertNull("from the recent apps, long after", r.getString("open")); h.destroy()
    }

    @Test fun aLocationThatAndroidWithholdsIsExplained() {
        rule.setContent { il.hafgana.app.ui.HafganaTheme(false) { androidx.compose.foundation.layout.Column { il.hafgana.app.ui.GpsRow(store) } } }
        val text = "Android does not let this app see your location. A home city works too."
        rule.onNodeWithText(text).assertDoesNotExist(); store.edit { it.copy(useGps = true) }; rule.waitForIdle(); rule.onNodeWithText(text).assertIsDisplayed()
        store.edit { it.copy(useGps = false) }; rule.waitForIdle(); rule.onNodeWithText(text).assertDoesNotExist()
    }
}
