package il.hafgana.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import il.hafgana.app.ui.HafganaTheme
import il.hafgana.app.ui.Main
import il.hafgana.app.ui.Onboarding

class MainActivity : ComponentActivity() {
    private val opened = mutableStateOf<String?>(null)
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        // The launch screen is only needed until the first frame.
        window.setBackgroundDrawableResource(R.color.window)
        val store = Store.get(this)
        // A phone set to Hebrew starts in Hebrew; the choice stays visible on the first screen.
        if (b == null && !store.settings.value.onboarded && !store.settings.value.languageChosen && resources.configuration.locales[0].language in setOf("he", "iw")) store.edit { it.copy(hebrew = true) }
        // After a rotation or a kill the page that was open comes back. An old alert's intent must not open its event again, neither then nor from the recent apps.
        opened.value = if (b != null) b.getString(OPEN) else intent.getStringExtra("event").takeIf { intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0 }
        setContent { Root(store, opened) }
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putString(OPEN, opened.value) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); opened.value = i.getStringExtra("event") }
    override fun onStart() {
        super.onStart()
        val s = Store.get(this)
        Locator.current(this, s)
        if (s.settings.value.onboarded && s.settings.value.monitoring) ScanService.start(this)
    }
    private companion object { const val OPEN = "open" }
}

@Composable
fun Root(store: Store, opened: MutableState<String?>) {
    val s by store.settings.collectAsState()
    HafganaTheme(s.hebrew) { if (s.onboarded) Main(store, opened) else Onboarding(store) }
}
