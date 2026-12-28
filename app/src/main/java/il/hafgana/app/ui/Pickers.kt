package il.hafgana.app.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*

/** Search for a city by its Hebrew or English name; [many] keeps the list open so that several can be ticked. */
@Composable
fun PlacePicker(title: String, chosen: Set<String>, many: Boolean, close: () -> Unit, pick: (String) -> Unit) =
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = true)) { PlaceList(title, chosen, many, close, pick = pick) }

@Composable
internal fun PlaceList(title: String, chosen: Set<String>, many: Boolean, close: () -> Unit, all: List<Place> = Places.cities, hint: String = t("Search city", "חיפוש עיר"), other: ((String) -> Unit)? = null, more: (@Composable (String) -> Unit)? = null, pick: (String) -> Unit) {
    val he = LocalHe.current; var q by rememberSaveable { mutableStateOf("") }
    val first = remember { chosen }
    val list = remember(q, he) {
        val w = Text.normalize(q)
        // What is already chosen stays at the top so that it can be removed without searching.
        all.filter { w.isEmpty() || it.en.contains(w, true) || it.names.any { n -> n.contains(w) } }.sortedWith(compareBy({ it.id !in first }, { it.label(he) }))
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp).heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close, Modifier.size(48.dp)) { Glyph(if (many) R.drawable.ic_back else R.drawable.ic_close, t("Close", "סגור")) }
                Text(title, Modifier.weight(1f).padding(start = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                if (many) TextButton(close, Modifier.heightIn(min = 48.dp)) { Text(t("Done", "סיום")) }
            }
            SearchField(q, { q = it }, Modifier.padding(horizontal = 16.dp).fillMaxWidth(), hint)
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(list, { it.id }) { p ->
                    val on = p.id in chosen
                    Row(Modifier.fillMaxWidth().clickable(role = if (many) Role.Checkbox else Role.RadioButton) { pick(p.id) }.semantics { selected = on }.heightIn(min = 56.dp).padding(horizontal = 20.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_place, null, 20.dp, if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.weight(1f)) { Text(p.label(he), style = MaterialTheme.typography.bodyLarge); Text(p.label(!he), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        if (on) Glyph(R.drawable.ic_check, null, 22.dp, MaterialTheme.colorScheme.primary)
                    }
                }
                if (more != null) item("more") { more(q) }
                if (other != null && q.isNotBlank()) item("other") {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(6.dp)) {
                        OutlinedButton({ other(q) }, Modifier.heightIn(min = 48.dp)) { Glyph(R.drawable.ic_navigate, null, 18.dp); Spacer(Modifier.width(8.dp)); Text(t("Search “${q.trim()}” in Waze", "חיפוש „${q.trim()}” ב-Waze")) }
                        Text(t("If your address is not listed. The way is then not checked for protests; choose the nearest city for that.", "אם הכתובת אינה ברשימה. במקרה זה הדרך אינה נבדקת; לבדיקה בחרו את העיר הקרובה."), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (list.isEmpty() && other == null) item { Text(t("No city by that name. Try the nearest larger one.", "לא נמצאה עיר בשם הזה. נסו את העיר הגדולה הקרובה."), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
fun HomeRow(store: Store) {
    val s by store.settings.collectAsState(); var open by rememberSaveable { mutableStateOf(false) }; val he = LocalHe.current
    LinkRow(R.drawable.ic_home, t("Home city", "עיר מגורים"), Places[s.homeCity]?.label(he) ?: t("Not chosen yet", "טרם נבחרה")) { open = true }
    if (open) PlacePicker(t("Home city", "עיר מגורים"), setOfNotNull(s.homeCity), false, { open = false }) { id -> store.edit { it.copy(homeCity = id) }; open = false }
}

@Composable
fun GpsRow(store: Store) {
    val c = LocalContext.current; val s by store.settings.collectAsState()
    var refused by rememberSaveable { mutableStateOf(false) }; val allowed = remember(rememberReturns(), refused) { Locator.allowed(c) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> refused = r.values.none { it }; if (!refused) { store.edit { it.copy(useGps = true) }; Locator.current(c, store) } }
    SwitchRow(t("Use my current location", "השתמש במיקום הנוכחי"), s.useGps, R.drawable.ic_gps, t("Taken when you open the app. It stays on this phone.", "מתעדכן כשפותחים את האפליקציה. נשאר בטלפון הזה בלבד.")) { on ->
        if (!on) store.edit { it.copy(useGps = false) } else if (Locator.allowed(c)) { store.edit { it.copy(useGps = true) }; Locator.current(c, store) }
        else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }
    // After two refusals Android no longer asks, and the switch alone would seem dead.
    if (!allowed && (refused || s.useGps)) Notice(R.drawable.ic_warning, t("Android does not let this app see your location. A home city works too.", "אנדרואיד אינו מאפשר לאפליקציה לראות את המיקום. אפשר גם לבחור עיר מגורים."), t("Settings", "הגדרות"), Modifier.padding(vertical = 6.dp)) {
        runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}"))) }
    }
}

@SuppressLint("BatteryLife")
@Composable
fun BatteryRow() {
    val c = LocalContext.current; var tick by remember { mutableIntStateOf(0) }
    val exempt = remember(tick, rememberReturns()) { c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    if (exempt) Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_status_ended, null, 22.dp, LocalPalette.current.good.ink); Text(t("Allowed to run in the background", "מורשה לפעול ברקע"), style = MaterialTheme.typography.bodyLarge)
    } else LinkRow(R.drawable.ic_battery, t("Allow background checking", "אפשר בדיקה ברקע"), t("Without this, Android delays the checks when the phone is idle.", "בלי זה אנדרואיד מעכב את הבדיקות כשהטלפון במנוחה.")) {
        runCatching { ask.launch(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))) }
    }
}
