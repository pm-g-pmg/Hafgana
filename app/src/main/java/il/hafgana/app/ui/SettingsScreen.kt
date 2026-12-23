package il.hafgana.app.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*

@Composable
fun SettingsScreen(store: Store) {
    val s by store.settings.collectAsState()
    Column(Modifier.widthIn(max = 680.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp, 0.dp, 16.dp, 28.dp), Arrangement.spacedBy(12.dp)) {
        LanguageGroup(s.hebrew) { v -> store.edit { it.copy(hebrew = v) } }
        LocationGroup(store, s)
        AlertGroup(store, s)
        QuietGroup(store, s)
        CheckingGroup(store, s)
        XGroup(store, s)
        AboutGroup()
    }
}

@Composable
private fun Group(@DrawableRes icon: Int, title: String, content: @Composable ColumnScope.() -> Unit) = Panel(Modifier.fillMaxWidth(), pad = PaddingValues(16.dp, 14.dp)) {
    Row(Modifier.padding(bottom = 6.dp).semantics(true) { heading() }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) { Glyph(icon, null, 20.dp, MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    content()
}
@Composable private fun Ask(text: String, note: String? = null) = Column(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
    Text(text, style = MaterialTheme.typography.titleSmall); note?.let { Note(it) }
}
@Composable private fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

@Composable
internal fun LanguageGroup(hebrew: Boolean, set: (Boolean) -> Unit) = Group(R.drawable.ic_language, "Language · שפה") { LanguageChoice(hebrew, set) }

@Composable
internal fun LanguageChoice(hebrew: Boolean, set: (Boolean) -> Unit) = ChoiceChips(listOf(false, true), { it == hebrew }, { if (it) "עברית" else "English" }) { set(it) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocationGroup(store: Store, s: Settings) = Group(R.drawable.ic_place, t("My places", "המקומות שלי")) {
    val he = LocalHe.current; var picking by rememberSaveable { mutableStateOf(false) }
    HomeRow(store); GpsRow(store)
    Ask(t("Also alert me around", "התרע גם סביב"), t("Work, school or family. The same distance applies.", "עבודה, לימודים או משפחה. אותו מרחק חל גם כאן."))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        s.watched.mapNotNull { Places[it] }.forEach { p ->
            val says = t("Remove ${p.en}", "הסר את ${p.he}")
            InputChip(true, { store.edit { it.copy(watched = it.watched - p.id) } }, { Text(p.label(he)) }, Modifier.semantics { contentDescription = says }, trailingIcon = { Glyph(R.drawable.ic_close, null, 16.dp) })
        }
        AssistChip({ picking = true }, { Text(t("Add a place", "הוסף מקום")) }, leadingIcon = { Glyph(R.drawable.ic_plus, null, 18.dp) })
    }
    if (picking) PlacePicker(t("Alert me around", "התרע סביב"), s.watched.toSet(), true, { picking = false }) { id -> store.edit { it.copy(watched = if (id in it.watched) it.watched - id else it.watched + id) } }
}

@Composable
private fun AlertGroup(store: Store, s: Settings) = Group(R.drawable.ic_bell, t("Alerts", "התראות")) {
    val he = LocalHe.current; val c = LocalContext.current
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(c).areNotificationsEnabled()) }
    fun open() = runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, c.packageName)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> allowed = ok; if (!ok) open() }
    SwitchRow(t("Alert me about new events", "התרע על אירועים חדשים"), s.alerts) { v -> store.edit { it.copy(alerts = v) } }
    if (s.alerts && !allowed) Notice(R.drawable.ic_bell_off, t("Android is blocking this app's notifications", "אנדרואיד חוסם את ההתראות של האפליקציה"), t("Allow", "אפשר"), Modifier.padding(vertical = 6.dp)) {
        if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else open()
    }
    Ask(t("Distance", "מרחק"))
    ChoiceChips(listOf(5, 10, 25, 50, null), { it == s.radiusKm }, { it?.let { k -> if (he) "$k ק\"מ" else "$k km" } ?: if (he) "כל הארץ" else "All Israel" }) { v -> store.edit { it.copy(radiusKm = v) } }
    Ask(t("Minimum reliability", "אמינות מינימלית"), when (s.minConfidence) {
        Confidence.LOW -> t("Fastest, but some reports turn out wrong.", "הכי מהיר, אך חלק מהדיווחים מתבררים כשגויים.")
        Confidence.MEDIUM -> t("Two outlets, the organisers or a traffic service.", "שני כלי תקשורת, המארגנים או שירות תנועה.")
        Confidence.HIGH -> t("The police or at least three outlets. Slowest.", "המשטרה או לפחות שלושה כלי תקשורת. הכי איטי.")
    })
    ChoiceChips(Confidence.entries, { it == s.minConfidence }, { atLeast(it, he) }) { v -> store.edit { it.copy(minConfidence = v) } }
    Ask(t("No alerts about", "בלי התראות על"), t("These events still appear in the list.", "האירועים האלה עדיין יופיעו ברשימה."))
    ChoiceChips(Reason.entries, { it in s.mutedReasons }, { it.label(he) }, { if (it in s.mutedReasons) R.drawable.ic_bell_off else it.icon }) { r -> store.edit { it.copy(mutedReasons = if (r in it.mutedReasons) it.mutedReasons - r else it.mutedReasons + r) } }
}

@Composable
private fun QuietGroup(store: Store, s: Settings) = Group(R.drawable.ic_moon, t("Quiet times", "זמני שקט")) {
    val on = s.quietFrom != null && s.quietTo != null
    Note(t("Alerts stay silent; the events wait in the list.", "ההתראות מושתקות; האירועים ממתינים ברשימה."))
    SwitchRow(t("Quiet on Shabbat", "שקט בשבת"), s.shabbatQuiet, R.drawable.ic_reason_religion, t("From before sunset on Friday until Saturday night", "מלפני השקיעה ביום שישי ועד מוצאי שבת")) { v -> store.edit { it.copy(shabbatQuiet = v) } }
    SwitchRow(t("Quiet hours every day", "שעות שקט בכל יום"), on, R.drawable.ic_bell_off, if (on) null else t("For example at night", "למשל בלילה")) { v -> store.edit { it.copy(quietFrom = if (v) 23 else null, quietTo = if (v) 7 else null) } }
    if (on) Row(Modifier.padding(start = 36.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        HourPicker(t("From", "משעה"), s.quietFrom!!) { h -> store.edit { it.copy(quietFrom = h) } }
        HourPicker(t("Until", "עד שעה"), s.quietTo!!) { h -> store.edit { it.copy(quietTo = h) } }
    }
}

@Composable
private fun RowScope.HourPicker(label: String, hour: Int, set: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.weight(1f)) {
        Surface({ open = true }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(clock(hour), style = MaterialTheme.typography.titleMedium) }
                Glyph(R.drawable.ic_chevron_down, null, 18.dp)
            }
        }
        DropdownMenu(open, { open = false }, Modifier.heightIn(max = 320.dp), shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
            for (h in 0..23) DropdownMenuItem({ Text(clock(h)) }, { set(h); open = false }, Modifier.semantics { selected = h == hour }, trailingIcon = { if (h == hour) Glyph(R.drawable.ic_check, null, 18.dp) })
        }
    }
}
private fun clock(h: Int) = "%02d:00".format(java.util.Locale.US, h)

@Composable
private fun CheckingGroup(store: Store, s: Settings) = Group(R.drawable.ic_refresh, t("Automatic checking", "בדיקה אוטומטית")) {
    val c = LocalContext.current; val he = LocalHe.current
    SwitchRow(t("Check in the background", "בדוק ברקע"), s.monitoring) { v -> store.edit { it.copy(monitoring = v) }; if (v) ScanService.start(c) else ScanService.stop(c) }
    Ask(t("How often", "באיזו תדירות"))
    ChoiceChips(listOf(5, 10, 15, 30), { it == s.intervalMin }, { if (he) "כל $it דק'" else "Every $it min" }) { v -> store.edit { it.copy(intervalMin = v) }; if (s.monitoring) ScanService.schedule(c, v) }
    Spacer(Modifier.height(6.dp)); BatteryRow()
}

@Composable
private fun XGroup(store: Store, s: Settings) = Group(R.drawable.ic_reason_other, "X / Twitter") {
    val c = LocalContext.current; val st by store.state.collectAsState(); var advanced by rememberSaveable { mutableStateOf(false) }
    fun allow() { runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
    Note(t("Free: if the X app is on this phone, Hafgana Radar can read its notifications. In X, follow accounts that report protests and turn on the bell for each. Only X notifications are looked at, and nothing leaves the phone.",
        "בחינם: אם אפליקציית X מותקנת בטלפון, רדאר הפגנות יכול לקרוא את ההתראות שלה. ב-X, עקבו אחרי חשבונות שמדווחים על הפגנות והפעילו את הפעמון לכל אחד. נבדקות רק התראות של X, ודבר לא יוצא מהטלפון."))
    SwitchRow(t("Read X notifications", "קרא התראות של X"), s.xNotifications) { v -> store.edit { it.copy(xNotifications = v) }; if (v && !XListener.allowed(c)) allow() }
    if (s.xNotifications && !XListener.allowed(c)) Notice(R.drawable.ic_warning, t("Android still has to allow this. If the switch there is greyed out: phone Settings › Apps › Hafgana Radar › ⋮ › Allow restricted settings.",
        "אנדרואיד עדיין צריך לאשר זאת. אם המתג שם אפור: הגדרות הטלפון › אפליקציות › Hafgana Radar › ⋮ › אפשר הגדרות מוגבלות."), t("Open", "פתח"), Modifier.padding(vertical = 6.dp)) { allow() }
    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).clickable(role = Role.Button) { advanced = !advanced }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(t("Advanced: paid X key", "מתקדם: מפתח X בתשלום"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Glyph(R.drawable.ic_chevron_down, if (advanced) t("Hide", "הסתר") else t("Show", "הצג"), 20.dp, MaterialTheme.colorScheme.primary, if (advanced) Modifier.rotate(180f) else Modifier)
    }
    AnimatedVisibility(advanced) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Note(t("Optional, paid: X charges for reading posts (about \$0.005 each in 2026; check X's price page). Enter your own API bearer token to include X. Used today: ${st.xCount} of ${s.xDailyCap}.",
                "רשות, בתשלום: X גובה תשלום על קריאת פוסטים (כ-0.005\$ לפוסט ב-2026; בדקו במחירון של X). הזינו מפתח API משלכם כדי לכלול את X. נוצלו היום: ${st.xCount} מתוך ${s.xDailyCap}."))
            var token by remember { mutableStateOf(s.xToken) }
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Bearer token") }, singleLine = true, shape = MaterialTheme.shapes.small, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
            Button({ store.edit { it.copy(xToken = token.trim()) } }, Modifier.heightIn(min = 48.dp), enabled = token.trim() != s.xToken) { Text(t("Save key", "שמור מפתח")) }
            Ask(t("Most posts per day", "מקסימום פוסטים ביום")); ChoiceChips(listOf(50, 100, 300, 1000), { it == s.xDailyCap }, { "$it" }) { v -> store.edit { it.copy(xDailyCap = v) } }
        }
    }
}

@Composable
private fun AboutGroup() = Group(R.drawable.ic_info, t("About", "אודות")) {
    val c = LocalContext.current; val version = remember { runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty() }
    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Logo(56.dp); Column { Text(t("Hafgana Radar", "רדאר הפגנות"), style = MaterialTheme.typography.titleMedium); Note(t("Version $version", "גרסה $version")) }
    }
    Note(t("The app reports what public sources say, for people of every opinion, and takes no side. Labels are detected automatically and can be wrong. It has no account and no tracking; your places and location stay on this phone.",
        "האפליקציה מביאה את מה שמקורות גלויים מפרסמים, לאנשים מכל הדעות, ואינה נוקטת עמדה. התיוג אוטומטי ועלול לטעות. אין חשבון ואין מעקב; המקומות והמיקום שלכם נשארים בטלפון הזה."))
}
