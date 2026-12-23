package il.hafgana.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import il.hafgana.engine.*
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    private val opened = mutableStateOf<String?>(null)
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge()
        opened.value = intent.getStringExtra("event")
        setContent { Root(Store.get(this), opened) }
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); opened.value = i.getStringExtra("event") }
    override fun onStart() {
        super.onStart()
        val s = Store.get(this)
        Locator.current(this, s)
        if (s.settings.value.onboarded && s.settings.value.monitoring) ScanService.start(this)
    }
}

private val LocalHe = compositionLocalOf { false }
@Composable private fun t(en: String, he: String) = if (LocalHe.current) he else en

@Composable
fun Root(store: Store, opened: MutableState<String?>) {
    val s by store.settings.collectAsState()
    val dark = isSystemInDarkTheme()
    val colors = if (dark) darkColorScheme(primary = Color(0xFFFFB4AB), secondaryContainer = Color(0xFF5D3F3C)) else lightColorScheme(primary = Color(0xFFB3261E), secondaryContainer = Color(0xFFFFDAD6))
    MaterialTheme(colors) {
        CompositionLocalProvider(LocalHe provides s.hebrew, LocalLayoutDirection provides if (s.hebrew) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            if (!s.onboarded) Onboarding(store) else Main(store, opened)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Main(store: Store, opened: MutableState<String?>) {
    val state by store.state.collectAsState()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val event = state.events.firstOrNull { it.id == opened.value }
    val now by produceState(Instant.now()) { while (true) { delay(30_000); value = Instant.now() } }
    val scanning by store.scanning.collectAsState()
    val c = LocalContext.current
    BackHandler(event != null || tab != 0) { if (event != null) opened.value = null else tab = 0 }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (event != null) Labels.place(event, LocalHe.current) else t("Hafgana Radar", "רדאר הפגנות"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (event == null) Text(lastScan(state.lastScan, now), style = MaterialTheme.typography.bodySmall)
                    }
                },
                navigationIcon = { if (event != null) IconButton({ opened.value = null }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, t("Back", "חזרה")) } },
                actions = {
                    if (scanning) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                    else IconButton({ ScanService.start(c, true) }) { Icon(Icons.Default.Refresh, t("Check now", "בדוק עכשיו")) }
                })
        },
        bottomBar = {
            NavigationBar {
                listOf(Icons.Default.Home to t("Events", "אירועים"), Icons.Default.Info to t("Sources", "מקורות"), Icons.Default.Settings to t("Settings", "הגדרות")).forEachIndexed { i, (icon, label) ->
                    NavigationBarItem(tab == i && event == null, { opened.value = null; tab = i }, { Icon(icon, null) }, label = { Text(label) })
                }
            }
        }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when { event != null -> Detail(event, store, now); tab == 0 -> Events(store, now) { opened.value = it }; tab == 1 -> Sources(state, store.settings.collectAsState().value); else -> SettingsScreen(store) }
        }
    }
}

@Composable private fun lastScan(at: Long, now: Instant): String {
    if (at == 0L) return t("Not checked yet", "טרם נבדק")
    val m = (now.toEpochMilli() - at) / 60_000
    return if (m < 1) t("Checked just now", "נבדק עכשיו") else t("Checked $m min ago", "נבדק לפני $m דק'")
}

@Composable
private fun <T> Chips(items: List<T>, selected: (T) -> Boolean, label: (T) -> String, click: (T) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { FilterChip(selected(it), { click(it) }, { Text(label(it)) }) }
    }
}

@Composable
private fun Events(store: Store, now: Instant, open: (String) -> Unit) {
    val s by store.settings.collectAsState(); val st by store.state.collectAsState(); val he = s.hebrew
    var type by rememberSaveable { mutableStateOf<EventType?>(null) }
    var reason by rememberSaveable { mutableStateOf<Reason?>(null) }
    var legal by rememberSaveable { mutableStateOf<Legal?>(null) }
    var nearby by rememberSaveable { mutableStateOf(false) }
    var past by rememberSaveable { mutableStateOf(false) }
    var filters by rememberSaveable { mutableStateOf(false) }
    val here = Store.here(s, st)
    val current = st.events.filter { past || it.status(now) < Status.ENDED }
    val list = Ranker.sort(current.filter { e ->
        (type == null || type!! in e.types) && (reason == null || e.reason == reason) && (legal == null || e.legal == legal) &&
            (!nearby || (Ranker.distance(e, here) ?: 1e9) <= (s.radiusKm ?: 25))
    }, s.sort, here, now)
    Column {
        Chips(Sort.entries, { it == s.sort }, { if (he) it.he else it.en }) { x -> store.edit { it.copy(sort = x) } }
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(t("${list.size} events", "${list.size} אירועים"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            val n = listOf(type, reason, legal).count { it != null } + (if (nearby) 1 else 0) + if (past) 1 else 0
            TextButton({ filters = !filters }) { Text(t("Filters", "סינון") + if (n > 0) " ($n)" else "") }
        }
        if (filters) Column {
            Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(nearby, { nearby = !nearby }, { Text(t("Within ${s.radiusKm ?: 25} km", "עד ${s.radiusKm ?: 25} ק\"מ")) }, enabled = here != null)
                FilterChip(past, { past = !past }, { Text(t("Show ended", "הצג שהסתיימו")) })
            }
            Chips(EventType.entries, { it == type }, { if (he) it.he else it.en }) { type = if (type == it) null else it }
            Chips(Reason.entries, { it == reason }, { if (he) it.he else it.en }) { reason = if (reason == it) null else it }
            Chips(Legal.entries, { it == legal }, { if (he) it.he else it.en }) { legal = if (legal == it) null else it }
        }
        if (here == null) Text(t("Choose your home city in Settings to see distances.", "בחרו עיר מגורים בהגדרות כדי לראות מרחקים."), Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.bodySmall)
        if (list.isEmpty()) Text(
            when {
                st.lastScan == 0L -> t("Checking sources for the first time. If nothing appears, see the Sources tab.", "בודק מקורות לראשונה. אם לא מופיע דבר, ראו בלשונית מקורות.")
                current.isEmpty() -> t("No demonstrations found in the sources right now.", "לא נמצאו כעת הפגנות במקורות.")
                else -> t("No events match these filters.", "אין אירועים שמתאימים לסינון.")
            }, Modifier.padding(24.dp))
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { items(list, key = { it.id }) { EventCard(it, now, here) { open(it.id) } } }
    }
}

@Composable private fun statusColor(s: Status) = when (s) { Status.LIVE -> Color(0xFFB3261E); Status.UPCOMING -> Color(0xFF1B5E9B); else -> Color(0xFF5F6368) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventCard(e: ProtestEvent, now: Instant, here: Here?, open: () -> Unit) {
    val he = LocalHe.current; val s = e.status(now)
    Card(Modifier.fillMaxWidth().clickable(onClick = open)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = statusColor(s), shape = MaterialTheme.shapes.small) { Text(if (he) s.he else s.en, Modifier.padding(8.dp, 2.dp), Color.White, style = MaterialTheme.typography.labelMedium) }
                Text(Labels.whenText(e, now, he), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Ranker.distance(e, here)?.let { Text(Labels.km(it, he), style = MaterialTheme.typography.labelLarge) }
            }
            Text(Labels.place(e, he), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(listOfNotNull(e.types.take(2).joinToString(" + ") { if (he) it.he else it.en }, (if (he) e.reason.he else e.reason.en).takeIf { e.reason != Reason.UNKNOWN },
                e.roads.takeIf { it.isNotEmpty() }?.let { (if (he) "כביש " else "Road ") + it.joinToString(", ") }).joinToString(" · "))
            if (e.organizers.isNotEmpty()) Text(t("By: ", "מארגנים: ") + who(e, he), style = MaterialTheme.typography.bodyMedium)
            Text("${if (he) e.legal.he else e.legal.en} · ${if (he) e.confidence.he else e.confidence.en}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
private fun who(e: ProtestEvent, he: Boolean) = e.organizers.joinToString(", ") { it.split(" / ").let { p -> if (he) p.last() else p.first() } }

@Composable private fun Fact(label: String, value: String, note: String? = null) = Column(Modifier.padding(vertical = 6.dp)) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary); Text(value)
    note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun Detail(e: ProtestEvent, store: Store, now: Instant) {
    val c = LocalContext.current; val he = LocalHe.current; val fmt = DateTimeFormatter.ofPattern("d.M HH:mm").withZone(ISRAEL)
    fun go(u: String) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } }
    val none = t("Not stated", "לא צוין")
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
        Fact(t("When", "מתי"), "${e.status(now).let { if (he) it.he else it.en }} · ${Labels.whenText(e, now, he)}")
        Fact(t("Where", "איפה"), Labels.place(e, he) + (Ranker.distance(e, store.here())?.let { " · " + Labels.km(it, he) } ?: ""))
        Places[e.placeId]?.let { p ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ go("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(${Uri.encode(if (he) p.he else p.en)})") }) { Text(t("Open map", "פתח מפה")) }
                OutlinedButton({ go("https://waze.com/ul?ll=${p.lat},${p.lon}") }) { Text("Waze") }
            }
        }
        Fact(t("Type", "סוג"), e.types.joinToString(", ") { if (he) it.he else it.en })
        Fact(t("Reason", "סיבה"), if (he) e.reason.he else e.reason.en)
        Fact(t("By whom", "על ידי מי"), who(e, he).ifEmpty { none })
        if (e.roads.isNotEmpty()) Fact(t("Roads mentioned", "כבישים שהוזכרו"), e.roads.joinToString(", "))
        Fact(t("Legal status, as reported", "מעמד חוקי, לפי הדיווחים"), if (he) e.legal.he else e.legal.en, e.legalEvidence?.let { "\"$it\"" })
        Text(t("In general a police licence is needed for a march, or an outdoor assembly with political speeches, of 50 people or more; a quiet vigil usually needs none. This is background, not legal advice.",
            "ככלל נדרש רישיון משטרתי לתהלוכה, או לאסיפה תחת כיפת השמיים עם נאומים מדיניים, של 50 איש ומעלה; משמרת מחאה שקטה לרוב אינה טעונה רישיון. זהו רקע כללי ולא ייעוץ משפטי."), style = MaterialTheme.typography.bodySmall)
        Fact(t("Reliability", "אמינות"), if (he) e.confidence.he else e.confidence.en, t("Labels are detected automatically. Check the original report.", "התיוג אוטומטי. בדקו בדיווח המקורי."))
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(t("Reports", "דיווחים") + " (${e.sources.size})", style = MaterialTheme.typography.titleMedium)
        e.sources.forEach { s ->
            Column(Modifier.fillMaxWidth().clickable { go(s.url) }.padding(vertical = 10.dp)) {
                Text("${s.outlet} · ${fmt.format(Instant.ofEpochMilli(s.published))}", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                Text(s.snippet, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Sources(st: State, s: Settings) {
    val ok = Catalog.feeds.filter { st.health[it.id]?.ok == true }.flatMap { it.covers }.distinct().size
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(t("$ok of ${Catalog.sourceCount} websites and channels were reachable in the last check", "$ok מתוך ${Catalog.sourceCount} אתרים וערוצים היו זמינים בבדיקה האחרונה"), style = MaterialTheme.typography.titleMedium)
            Text(t("Every check searches all outlets through Google News and reads Telegram channels and some sites directly. Each site is also searched by itself every 15 minutes.", "בכל בדיקה נסרקים כל כלי התקשורת דרך Google News, וערוצי טלגרם וחלק מהאתרים ישירות. כל אתר נסרק גם בנפרד כל 15 דקות."), style = MaterialTheme.typography.bodySmall)
        }
        item { SourceRow("X / Twitter", st.health["x"], if (s.xNotifications && XListener.allowed(LocalContext.current)) t("On, through this phone's X notifications", "פעיל, דרך התראות X בטלפון") else t("Off. Turn it on in Settings, free.", "כבוי. ניתן להפעיל בהגדרות, בחינם."), null) }
        items(Catalog.feeds, key = { it.id }) { SourceRow(it.name, st.health[it.id], t("Not checked yet", "טרם נבדק"), it.covers.takeIf { c -> c.size > 1 }?.joinToString(", ")) }
    }
}
@Composable private fun SourceRow(name: String, h: Health?, missing: String, covers: String?) = Column {
    Text(name, fontWeight = FontWeight.Medium)
    Text(if (h == null) missing else if (h.ok) (h.error ?: t("Working · ${h.items} items", "תקין · ${h.items} פריטים")) else t("Failed: ${h.error}", "נכשל: ${h.error}"),
        color = if (h != null && !h.ok) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
    covers?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

@Composable private fun Toggle(label: String, on: Boolean, change: (Boolean) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Text(label, Modifier.weight(1f)); Switch(on, change)
}

@Composable
private fun CityPicker(store: Store) {
    val s by store.settings.collectAsState(); var open by remember { mutableStateOf(false) }; var q by remember { mutableStateOf("") }
    fun name(p: Place) = if (s.hebrew) p.he else p.en
    OutlinedButton({ q = ""; open = true }) { Text(t("Home city: ", "עיר מגורים: ") + (Places[s.homeCity]?.let(::name) ?: t("choose", "בחרו"))) }
    if (open) AlertDialog({ open = false }, confirmButton = { TextButton({ open = false }) { Text(t("Close", "סגור")) } }, title = { OutlinedTextField(q, { q = it }, label = { Text(t("Search city", "חיפוש עיר")) }, singleLine = true) }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(Places.cities.filter { q.isBlank() || it.en.contains(q.trim(), true) || it.names.any { n -> n.contains(q.trim()) } }) { p ->
                Text("${p.en} · ${p.he}", Modifier.fillMaxWidth().clickable { store.edit { it.copy(homeCity = p.id) }; open = false }.padding(vertical = 12.dp))
            }
        }
    })
}

@Composable
private fun GpsToggle(store: Store) {
    val c = LocalContext.current; val s by store.settings.collectAsState()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r -> if (r.values.any { it }) { store.edit { it.copy(useGps = true) }; Locator.current(c, store) } }
    Toggle(t("Use my current location", "השתמש במיקום הנוכחי"), s.useGps) { on ->
        if (!on) store.edit { it.copy(useGps = false) } else if (Locator.allowed(c)) { store.edit { it.copy(useGps = true) }; Locator.current(c, store) }
        else ask.launch(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION))
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun BatteryButton() {
    val c = LocalContext.current; var tick by remember { mutableIntStateOf(0) }
    val exempt = remember(tick) { c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { tick++ }
    if (exempt) Text(t("✓ Allowed to run in the background", "✓ מורשה לפעול ברקע"))
    else {
        Text(t("Without this, Android delays the checks when the phone is idle.", "בלי זה אנדרואיד מעכב את הבדיקות כשהטלפון במנוחה."), style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ runCatching { ask.launch(Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${c.packageName}"))) } }) { Text(t("Allow background checking", "אפשר בדיקה ברקע")) }
    }
}

@Composable
private fun Onboarding(store: Store) {
    val c = LocalContext.current; val s by store.settings.collectAsState()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { store.edit { it.copy(onboarded = true) }; ScanService.start(c, true) }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row { TextButton({ store.edit { it.copy(hebrew = !it.hebrew) } }) { Text(if (s.hebrew) "English" else "עברית") } }
            Text(t("Hafgana Radar", "רדאר הפגנות"), style = MaterialTheme.typography.headlineMedium)
            Text(t("Checks more than 100 Israeli websites and channels every 5 minutes and tells you when and where there is a hafgana near you.", "בודק יותר מ-100 אתרים וערוצים כל 5 דקות ומודיע מתי ואיפה יש הפגנה קרוב אליכם."))
            Text(t("Where do you live?", "איפה אתם גרים?"), style = MaterialTheme.typography.titleMedium)
            CityPicker(store); GpsToggle(store)
            Text(t("Your location stays on this phone.", "המיקום נשאר בטלפון הזה בלבד."), style = MaterialTheme.typography.bodySmall)
            BatteryButton()
            Button({ if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else { store.edit { it.copy(onboarded = true) }; ScanService.start(c, true) } }, Modifier.fillMaxWidth()) { Text(t("Start", "התחל")) }
        }
    }
}

@Composable
private fun SettingsScreen(store: Store) {
    val c = LocalContext.current; val s by store.settings.collectAsState(); val st by store.state.collectAsState()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun head(x: String) = Text(x, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium)
        Toggle("עברית / Hebrew", s.hebrew) { v -> store.edit { it.copy(hebrew = v) } }
        head(t("My location", "המיקום שלי")); CityPicker(store); GpsToggle(store)
        head(t("Alerts", "התראות"))
        Toggle(t("Alert me about new events", "התרע על אירועים חדשים"), s.alerts) { v -> store.edit { it.copy(alerts = v) } }
        Text(t("Distance", "מרחק")); Chips(listOf(5, 10, 25, 50, null), { it == s.radiusKm }, { it?.let { k -> Labels.km(k.toDouble(), s.hebrew).replace(".0", "") } ?: if (s.hebrew) "כל הארץ" else "All Israel" }) { v -> store.edit { it.copy(radiusKm = v) } }
        Text(t("Minimum reliability", "אמינות מינימלית")); Chips(Confidence.entries, { it == s.minConfidence }, { if (s.hebrew) it.he else it.en }) { v -> store.edit { it.copy(minConfidence = v) } }
        head(t("Background checking", "בדיקה ברקע"))
        Toggle(t("Check in the background", "בדוק ברקע"), s.monitoring) { v -> store.edit { it.copy(monitoring = v) }; if (v) ScanService.start(c) else ScanService.stop(c) }
        Chips(listOf(5, 10, 15, 30), { it == s.intervalMin }, { if (s.hebrew) "כל $it דק'" else "Every $it min" }) { v -> store.edit { it.copy(intervalMin = v) }; if (s.monitoring) ScanService.schedule(c, v) }
        BatteryButton()
        head("X / Twitter")
        Text(t("Free: if the X app is on this phone, Hafgana Radar can read its notifications. In X, follow accounts that report protests and turn on the bell for each. Only X notifications are looked at, and nothing leaves the phone.",
            "בחינם: אם אפליקציית X מותקנת בטלפון, רדאר הפגנות יכול לקרוא את ההתראות שלה. ב-X, עקבו אחרי חשבונות שמדווחים על הפגנות והפעילו את הפעמון לכל אחד. נבדקות רק התראות של X, ודבר לא יוצא מהטלפון."), style = MaterialTheme.typography.bodySmall)
        Toggle(t("Read X notifications", "קרא התראות של X"), s.xNotifications) { v -> store.edit { it.copy(xNotifications = v) }; if (v && !XListener.allowed(c)) runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) } }
        if (s.xNotifications && !XListener.allowed(c)) Text(t("Android still has to allow this. If the switch there is greyed out: phone Settings › Apps › Hafgana Radar › ⋮ › Allow restricted settings.",
            "אנדרואיד עדיין צריך לאשר זאת. אם המתג שם אפור: הגדרות הטלפון › אפליקציות › Hafgana Radar › ⋮ › אפשר הגדרות מוגבלות."), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        Text(t("Optional, paid: X charges for reading posts (about \$0.005 each in 2026; check X's price page). Enter your own API bearer token to include X. Used today: ${st.xCount} of ${s.xDailyCap}.",
            "רשות, בתשלום: X גובה תשלום על קריאת פוסטים (כ-0.005\$ לפוסט ב-2026; בדקו במחירון של X). הזינו מפתח API משלכם כדי לכלול את X. נוצלו היום: ${st.xCount} מתוך ${s.xDailyCap}."), style = MaterialTheme.typography.bodySmall)
        var token by remember { mutableStateOf(s.xToken) }
        OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Bearer token") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        Button({ store.edit { it.copy(xToken = token.trim()) } }, enabled = token.trim() != s.xToken) { Text(t("Save key", "שמור מפתח")) }
        Text(t("Most posts per day", "מקסימום פוסטים ביום")); Chips(listOf(50, 100, 300, 1000), { it == s.xDailyCap }, { "$it" }) { v -> store.edit { it.copy(xDailyCap = v) } }
    }
}
