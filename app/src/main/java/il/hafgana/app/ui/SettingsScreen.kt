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
import androidx.compose.ui.text.input.KeyboardType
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
        ServerGroup(store, s)
        RunningGroup(store, s)
        PhoneGroup(store, s)
        AboutGroup()
    }
}

@Composable
internal fun Group(@DrawableRes icon: Int, title: String, content: @Composable ColumnScope.() -> Unit) = Panel(Modifier.fillMaxWidth(), pad = PaddingValues(16.dp, 14.dp)) {
    Row(Modifier.padding(bottom = 6.dp).semantics(true) { heading() }, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(MaterialTheme.shapes.extraSmall).background(MaterialTheme.colorScheme.primaryContainer), Alignment.Center) { Glyph(icon, null, 20.dp, MaterialTheme.colorScheme.onPrimaryContainer) }
        Text(title, style = MaterialTheme.typography.titleMedium)
    }
    content()
}
@Composable private fun Ask(text: String, note: String? = null) = Column(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
    Text(text, style = MaterialTheme.typography.titleSmall); note?.let { Note(it) }
}
@Composable internal fun Note(text: String, modifier: Modifier = Modifier) = Text(text, modifier, MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)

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
    var allowed by remember(rememberReturns()) { mutableStateOf(NotificationManagerCompat.from(c).areNotificationsEnabled()) }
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
    Ask(t("No alerts about", "בלי התראות על"), t("Affects alerts only; these events stay in the list and on the map.", "משפיע רק על התראות; האירועים נשארים ברשימה ובמפה."))
    ChoiceChips(Reason.entries, { it in s.mutedReasons }, { it.label(he) }, { if (it in s.mutedReasons) R.drawable.ic_bell_off else it.icon }) { r -> store.edit { it.copy(mutedReasons = if (r in it.mutedReasons) it.mutedReasons - r else it.mutedReasons + r) } }
}

@Composable
private fun QuietGroup(store: Store, s: Settings) = Group(R.drawable.ic_moon, t("Quiet times", "זמני שקט")) {
    val on = s.quietFrom != null && s.quietTo != null
    Note(t("Alerts stay silent; the events wait in the list.", "ההתראות מושתקות; האירועים ממתינים ברשימה."))
    SwitchRow(t("Quiet on Shabbat and holidays", "שקט בשבת ובחג"), s.shabbatQuiet, R.drawable.ic_reason_religion, t("From before sunset until nightfall the next day, also on Yom Tov", "מלפני השקיעה ועד צאת השבת או החג")) { v -> store.edit { it.copy(shabbatQuiet = v) } }
    SwitchRow(t("Quiet hours every day", "שעות שקט בכל יום"), on, R.drawable.ic_bell_off, if (on) null else t("For example at night", "למשל בלילה")) { v -> store.edit { it.copy(quietFrom = if (v) 23 else null, quietTo = if (v) 7 else null) } }
    if (on) Row(Modifier.padding(start = 36.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        HourPicker(t("From", "משעה"), s.quietFrom!!) { h -> store.edit { it.copy(quietFrom = h) } }
        HourPicker(t("Until", "עד שעה"), s.quietTo!!) { h -> store.edit { it.copy(quietTo = h) } }
    }
    if (on) Note(if (s.quietFrom == s.quietTo) t("Both hours are the same, so quiet hours are off.", "שתי השעות זהות, ולכן שעות השקט כבויות.") else t("Silent from ${clock(s.quietFrom!!)}; sound returns at ${clock(s.quietTo!!)}, Israel time.", "שקט מ-${clock(s.quietFrom!!)}; הצליל חוזר ב-${clock(s.quietTo!!)}, שעון ישראל."), Modifier.padding(start = 36.dp, top = 6.dp))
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
    ChoiceChips(listOf(5, 10, 15, 30), { it == s.intervalMin }, { if (he) "כל $it דק'" else "Every $it min" }) { v -> store.edit { it.copy(intervalMin = v) }; if (s.monitoring) ScanService.schedule(c, Net.interval(c)) }
    SwitchRow(t("Use less mobile data", "חסוך בנתונים סלולריים"), s.lessOnMobile, note = t("Without Wi-Fi, check every 15 minutes at most. Checking every 5 minutes can use tens of MB a day.", "ללא Wi-Fi, הבדיקה תיעשה לכל היותר כל 15 דקות. בדיקה כל 5 דקות עלולה לצרוך עשרות מגה-בייט ביום.")) { v -> store.edit { it.copy(lessOnMobile = v) }; if (s.monitoring) ScanService.schedule(c, Net.interval(c)) }
}

@Composable
internal fun ServerGroup(store: Store, s: Settings) = Group(R.drawable.ic_megaphone, t("Server", "שרת")) {
    val c = LocalContext.current; val he = LocalHe.current; val st by store.state.collectAsState(); val sv = st.server
    Note(t("The server of Hafgana Radar reads the sources every minute and sends news to this phone at once, which saves battery and data. Your places and location are not sent to it, only what you type in the address search. If it does not answer, this phone checks by itself. You can use a server of your own instead.",
        "השרת של רדאר הפגנות קורא את המקורות בכל דקה ושולח חדשות לטלפון מיד, וכך נחסכים סוללה ונתונים. המקומות והמיקום שלך אינם נשלחים אליו, אלא רק מה שמוקלד בחיפוש הכתובות. אם אינו עונה, הטלפון בודק בעצמו. אפשר להשתמש במקומו בשרת משלך."))
    val used = Remote.address(s.server)
    if (used != null) Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val good = sv.url == used && sv.contactAt > 0 && sv.error == null; val waiting = sv.url != used || sv.contactAt == 0L && sv.error == null
        Glyph(if (good) R.drawable.ic_status_ended else if (waiting) R.drawable.ic_status_upcoming else R.drawable.ic_warning, null, 22.dp, LocalPalette.current.let { if (good) it.good.ink else if (waiting) it.ended.ink else it.unclear.ink })
        Column(Modifier.weight(1f)) {
            Text(if (good) t("Connected", "מחובר") else if (waiting) t("Connecting…", "מתחבר…") else t("Not connected; this phone checks by itself", "לא מחובר; הטלפון בודק בעצמו"), style = MaterialTheme.typography.titleSmall)
            Note(if (sv.error != null && !waiting) Words.trouble(sv.error, he) else used.substringAfter("://"))
        }
    }
    var url by remember(s.serverUrl) { mutableStateOf(s.serverUrl) }; var key by remember(s.serverKey) { mutableStateOf(s.serverKey) }
    val address = Remote.address(url)?.takeIf { it.startsWith("https://") }; val bad = url.isNotBlank() && address == null
    OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth().padding(top = 4.dp), label = { Text(t("Address of your own server (optional)", "כתובת של שרת משלך (רשות)")) }, placeholder = { Text("https://") }, singleLine = true, isError = bad, shape = MaterialTheme.shapes.small,
        supportingText = if (bad) ({ Text(t("This is not a valid https address", "זו אינה כתובת https תקינה")) }) else null, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri))
    OutlinedTextField(key, { key = it }, Modifier.fillMaxWidth().padding(top = 8.dp), label = { Text(t("Access code, if you set one", "קוד גישה, אם הוגדר")) }, singleLine = true, shape = MaterialTheme.shapes.small, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password))
    Row(Modifier.padding(top = 8.dp), Arrangement.spacedBy(10.dp)) {
        Button({ store.edit { it.copy(serverUrl = address!!, serverKey = key.trim()) }; ScanService.start(c, true) }, Modifier.heightIn(min = 48.dp), enabled = address != null && (address != s.serverUrl || key.trim() != s.serverKey)) { Text(t("Connect", "התחבר")) }
        if (s.serverUrl.isNotEmpty()) OutlinedButton({ store.edit { it.copy(serverUrl = "", serverKey = "") }; ScanService.start(c, true) }, Modifier.heightIn(min = 48.dp)) { Text(t("Use the standard server", "חזרה לשרת הרגיל")) }
    }
}

@Composable
private fun PhoneGroup(store: Store, s: Settings) = Group(R.drawable.ic_reason_other, t("X, Telegram and WhatsApp", "X, טלגרם ו-WhatsApp")) {
    val c = LocalContext.current; val st by store.state.collectAsState(); var advanced by rememberSaveable { mutableStateOf(false) }
    val allowed = remember(rememberReturns()) { XListener.allowed(c) }
    fun allow() { runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
    fun set(on: Boolean, change: (Settings) -> Settings) { store.edit(change); if (on && !XListener.allowed(c)) allow() }
    Note(t("Free extra sources: Hafgana Radar can find protest reports in the notifications of these apps on this phone. Everything is off until you switch it on, and nothing that is read leaves the phone.",
        "מקורות נוספים בחינם: רדאר הפגנות יכול למצוא דיווחים על הפגנות בהתראות של האפליקציות האלה בטלפון. הכול כבוי עד שתפעילו, ודבר ממה שנקרא לא יוצא מהטלפון."))
    SwitchRow(t("Read X notifications", "קרא התראות של X"), s.xNotifications, note = t("In X, follow accounts that report protests and turn on the bell for each. Messages that X marks as private are ignored, and only recognised protest reports are kept.", "ב-X, עקבו אחרי חשבונות שמדווחים על הפגנות והפעילו את הפעמון לכל אחד. הודעות ש-X מסמן כפרטיות אינן נקראות, ורק דיווחים שזוהו כהפגנה נשמרים.")) { v -> set(v) { it.copy(xNotifications = v) } }
    SwitchRow(t("Read Telegram notifications", "קרא התראות של טלגרם"), s.tgNotifications, note = t("Groups and channels only. One-to-one and secret chats are ignored.", "קבוצות וערוצים בלבד. שיחות אישיות וסודיות אינן נקראות.")) { v -> set(v) { it.copy(tgNotifications = v) } }
    SwitchRow(t("Read WhatsApp notifications", "קרא התראות של WhatsApp"), s.waNotifications, note = t("Only messages that Android marks as group messages, so some groups may be missed. One-to-one chats are ignored.", "רק הודעות שאנדרואיד מסמן כהודעות קבוצה, ולכן ייתכן שקבוצות מסוימות יוחמצו. שיחות אישיות אינן נקראות.")) { v -> set(v) { it.copy(waNotifications = v) } }
    val on = listOfNotNull("X".takeIf { s.xNotifications }, t("Telegram groups and channels", "קבוצות וערוצים בטלגרם").takeIf { s.tgNotifications }, t("WhatsApp groups", "קבוצות WhatsApp").takeIf { s.waNotifications })
    if (on.isNotEmpty() && !allowed) Notice(R.drawable.ic_warning, t("Android still has to allow this. If the switch there is greyed out: phone Settings › Apps › Hafgana Radar › ⋮ › Allow restricted settings.",
        "אנדרואיד עדיין צריך לאשר זאת. אם המתג שם אפור: הגדרות הטלפון › אפליקציות › Hafgana Radar › ⋮ › אפשר הגדרות מוגבלות."), t("Open phone settings", "פתח את הגדרות הטלפון"), Modifier.padding(vertical = 6.dp)) { allow() }
    Note(if (on.isEmpty()) t("Now read: nothing.", "כעת לא נקראות התראות.") else if (allowed) t("Now read: ", "נקרא כעת: ") + on.joinToString(", ") + "." else t("Waiting for Android's permission: ", "ממתין לאישור של אנדרואיד: ") + on.joinToString(", ") + ".", Modifier.padding(vertical = 4.dp))
    Note(t("Android's permission covers the notifications of all apps, but this app only looks at the ones switched on here. Text that is not a protest report is forgotten at once; phone numbers, links and names of groups or senders in messenger chats are not kept.",
        "האישור של אנדרואיד חל על התראות מכל האפליקציות, אך כאן נבדקות רק אלה שהופעלו. טקסט שאינו דיווח על הפגנה נשכח מיד; מספרי טלפון, קישורים ושמות של קבוצות או שולחים בצ'אטים אינם נשמרים."))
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
    val c = LocalContext.current; val he = LocalHe.current; val version = remember { runCatching { c.packageManager.getPackageInfo(c.packageName, 0).versionName }.getOrNull().orEmpty() }
    Row(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Logo(56.dp); Column { Text(t("Hafgana Radar", "רדאר הפגנות"), style = MaterialTheme.typography.titleMedium); Note(t("Version $version", "גרסה $version")) }
    }
    Note(t("The app reports what public sources say, for people of every opinion, and takes no side. Labels are detected automatically and can be wrong. It has no account and no tracking; your places and location stay on this phone. Only if you answer \"Is it still there?\" does the server learn the name of that place.",
        "האפליקציה מביאה את מה שמקורות גלויים מפרסמים, לאנשים מכל הדעות, ואינה נוקטת עמדה. התיוג אוטומטי ועלול לטעות. אין חשבון ואין מעקב; המקומות והמיקום שלכם נשארים בטלפון הזה. רק אם תענו על \"ההפגנה עדיין שם?\" יקבל השרת את שם המקום."))
    // Required by Google Play, see Actions.CONTACT.
    LinkRow(R.drawable.ic_mail, t("Contact us", "צור קשר"), Actions.CONTACT) { Actions.contact(c, he) }
}
