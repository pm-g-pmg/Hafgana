package il.hafgana.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import il.hafgana.app.*
import il.hafgana.app.State
import il.hafgana.app.R
import il.hafgana.engine.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun EventsScreen(store: Store, st: State, s: Settings, now: Instant, online: Boolean, filters: Filters, setFilters: (Filters) -> Unit, list: LazyListState, open: (String) -> Unit) {
    val he = LocalHe.current; val c = LocalContext.current; val scope = rememberCoroutineScope(); val radius = s.radiusKm ?: 25
    var query by rememberSaveable { mutableStateOf("") }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var trip by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(listOf<String>()) }
    val scanning by store.scanning.collectAsState()
    val here = remember(s.homeCity, s.useGps, st.gpsLat, st.gpsLon) { Store.here(s, st) }

    val current = remember(st.events, now, filters.ended) { st.events.filter { filters.ended || it.status(now) < Status.ENDED } }
    val held = LocalTraffic.current.filterValues { it.t.held }.keys
    val matching = remember(current, filters, here, radius, s.sort, now, held) { EventList.jamsFirst(Ranker.sort(current.filter { filters.matches(it, here, radius) }, s.sort, here, now), s.sort, now, here, radius, held) }
    val found = remember(matching, query) { matching.filter { Search.matches(it, query) } }
    val rows = remember(found, s.sort, now, expanded, query) { EventList.rows(found, s.sort, now, expanded.toSet(), group = query.isBlank()) }

    val refreshing = rememberPulled(scanning)
    PullToRefreshBox(refreshing.value, { refreshing.value = true; ScanService.start(c, true) }, Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.widthIn(max = 680.dp).padding(start = 16.dp, end = 16.dp, bottom = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                SearchField(query, { query = it }, Modifier.weight(1f))
                FilterButton(filters.count) { sheet = true }
            }
            LazyColumn(Modifier.widthIn(max = 680.dp).fillMaxSize(), list, PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)) {
                if (!online && st.events.isNotEmpty()) item("offline") { Notice(R.drawable.ic_offline, t("No connection. This is what was known at the last check.", "אין חיבור. מוצג מה שהיה ידוע בבדיקה האחרונה."), modifier = Modifier.padding(bottom = 10.dp)) }
                if (!s.monitoring) item("off") { Notice(R.drawable.ic_bell_off, t("Automatic checking is off", "הבדיקה האוטומטית כבויה"), t("Turn on", "הפעל"), Modifier.padding(bottom = 10.dp)) { store.edit { it.copy(monitoring = true) }; ScanService.start(c, true) } }
                val before = (if (!online && st.events.isNotEmpty()) 1 else 0) + if (!s.monitoring) 1 else 0
                if (matching.isNotEmpty() && query.isBlank()) item("summary") {
                    Summary(matching, now, here, { x -> rows.indexOfFirst { it is Row.Head && x(it) }.takeIf { it >= 0 }?.let { i -> scope.launch { list.animateScrollToItem(before + 2 + (if (here == null) 1 else 0) + (if (filters.count > 0) 1 else 0) + i) } } }, open)
                }
                if (here == null && current.isNotEmpty() && query.isBlank()) item("home") { Notice(R.drawable.ic_home, t("Choose where you live to see distances", "בחרו איפה אתם גרים כדי לראות מרחקים"), t("Choose", "בחירה"), Modifier.padding(top = 10.dp), upcomingTone()) { picking = true } }
                if (current.isNotEmpty()) item("tools") {
                    Column {
                        if (query.isBlank()) FilledTonalButton({ trip = true }, Modifier.padding(top = 10.dp).fillMaxWidth().heightIn(min = 50.dp), shape = MaterialTheme.shapes.medium) { Glyph(R.drawable.ic_navigate, null, 20.dp); Spacer(Modifier.width(8.dp)); Text(t("Where are you driving?", "לאן נוסעים?")) }
                        Tools(found.size, s.sort) { x -> store.edit { it.copy(sort = x) }; scope.launch { list.scrollToItem(0) } }
                    }
                }
                if (filters.count > 0) item("active") { ActiveFilters(filters, radius, setFilters) }
                for (r in rows) when (r) {
                    is Row.Head -> stickyHeader(r.key, "head") { SectionHead(r, s.sort, now) }
                    is Row.One -> item(r.key, "one") { Box(Modifier.padding(vertical = 5.dp)) { EventCard(r.event, now, here) { open(r.event.id) } } }
                    is Row.Group -> item(r.key, "group") { Box(Modifier.padding(top = 5.dp, bottom = if (r.open) 0.dp else 5.dp)) { GroupCard(r, now, here, { expanded = if (r.open) expanded - r.id else expanded + r.id }) { open(it.id) } } }
                    is Row.Member -> item(r.key, "member") { Box(Modifier.padding(bottom = if (r.last) 5.dp else 0.dp)) { GroupMember(r, here) { open(r.event.id) } } }
                }
                if (rows.isEmpty()) item("empty") {
                    if (current.isNotEmpty()) EmptyState(R.drawable.ic_search, t("Nothing matches", "אין תוצאות"),
                        if (query.isNotBlank()) t("No event fits “${query.trim()}”${if (filters.count > 0) " together with these filters" else ""}. You can search by place, organiser or road, in Hebrew or English.", "אין אירוע שמתאים ל„${query.trim()}”${if (filters.count > 0) " יחד עם הסינון" else ""}. אפשר לחפש לפי מקום, מארגן או כביש, בעברית או באנגלית.")
                        else t("${Words.events(current.size, false)} ${if (current.size == 1) "is" else "are"} hidden by your filters.", "הסינון מסתיר ${Words.events(current.size, true)}."),
                        action = t("Clear search and filters", "נקה חיפוש וסינון")) { query = ""; setFilters(Filters()) }
                    else NothingYet(st, s, online, scanning, now) { ScanService.start(c, true) }
                }
            }
        }
    }
    if (sheet) FilterSheet(filters, here != null, radius, { f -> st.events.count { (f.ended || it.status(now) < Status.ENDED) && f.matches(it, here, radius) } }, setFilters) { sheet = false }
    if (trip) TripDialog(st.events, s, here, now, remember(store) { Remote(store) }::addresses, { trip = false }, { trip = false; picking = true }) { trip = false; open(it) }
    if (picking) PlacePicker(t("Home city", "עיר מגורים"), setOfNotNull(s.homeCity), false, { picking = false }) { id -> store.edit { it.copy(homeCity = id) }; picking = false }
}

@Composable private fun upcomingTone() = LocalPalette.current.upcoming

/** True from the user's pull until that check ends; background checks do not open the indicator. */
@Composable private fun rememberPulled(scanning: Boolean): MutableState<Boolean> {
    val pulled = remember { mutableStateOf(false) }; val busy by rememberUpdatedState(scanning)
    LaunchedEffect(pulled.value) { if (pulled.value) { delay(1500); while (busy) delay(200); pulled.value = false } }
    return pulled
}

/** The reasons for an empty list are very different for the user, so each is told apart. */
@Composable
internal fun NothingYet(st: State, s: Settings, online: Boolean, scanning: Boolean, now: Instant, retry: () -> Unit) {
    val again = t("Try again", "נסה שוב"); val he = LocalHe.current
    when {
        st.lastScan > 0 -> EmptyState(R.drawable.ic_check, t("No demonstrations known right now", "לא ידוע כעת על הפגנות"),
            t("Nothing current or planned was found in the sources. ${lastCheck(st.lastScan, now, he)}.", "לא נמצא במקורות אירוע שמתקיים או מתוכנן. ${lastCheck(st.lastScan, now, he)}.") +
                if (s.monitoring) t(" The next check comes by itself.", " הבדיקה הבאה תתבצע מעצמה.") else "", sweeping = scanning, action = t("Check now", "בדוק עכשיו").takeIf { !scanning }, onClick = retry)
        scanning -> EmptyState(R.drawable.ic_megaphone, t("First check under way", "הבדיקה הראשונה בעיצומה"),
            t("Asking ${Catalog.sourceCount} websites and channels. This can take up to two minutes; later checks are quicker.", "פונים אל ${Catalog.sourceCount} אתרים וערוצים. זה עשוי לקחת עד שתי דקות; הבדיקות הבאות מהירות יותר."), sweeping = true)
        !s.monitoring -> EmptyState(R.drawable.ic_bell_off, t("Not checked yet", "טרם נבדק"), t("Automatic checking is off, so nothing has been looked up.", "הבדיקה האוטומטית כבויה, ולכן עדיין לא נבדק דבר."), action = t("Check now", "בדוק עכשיו"), onClick = retry)
        !online -> EmptyState(R.drawable.ic_offline, t("No internet connection", "אין חיבור לאינטרנט"), t("The first check needs a connection. It starts by itself once the phone is online again.", "לבדיקה הראשונה נדרש חיבור. היא תתחיל מעצמה כשהטלפון יחזור לרשת."), action = again, onClick = retry)
        st.health.isNotEmpty() -> EmptyState(R.drawable.ic_warning, t("No source could be reached", "אף מקור לא היה זמין"), t("The phone seems online, but none of the sites answered. The Sources tab shows the details.", "נראה שהטלפון מחובר, אך אף אתר לא ענה. הפרטים בלשונית מקורות."), action = again, onClick = retry)
        else -> EmptyState(R.drawable.ic_megaphone, t("Ready for the first check", "מוכן לבדיקה הראשונה"), t("It starts by itself in a moment.", "היא תתחיל מעצמה בעוד רגע."), action = t("Check now", "בדוק עכשיו"), onClick = retry)
    }
}

@Composable
private fun Summary(events: List<ProtestEvent>, now: Instant, here: Here?, jump: ((Row.Head) -> Boolean) -> Unit, open: (String) -> Unit) {
    val he = LocalHe.current; val p = LocalPalette.current
    val counts = remember(events, now) { events.groupingBy { EventList.section(it, now).first }.eachCount() }
    val next = remember(events, now, here) {
        val live = events.filter { it.status(now) == Status.LIVE }
        if (here != null) live.minByOrNull { Ranker.distance(it, here) ?: 1e9 } ?: Ranker.sort(events.filter { it.status(now) == Status.UPCOMING && Ranker.distance(it, here) != null }, Sort.SMART, here, now).firstOrNull()
        else null
    }
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(p.hero).drawBehind {
        val at = Offset(if (layoutDirection == LayoutDirection.Ltr) size.width * .92f else size.width * .08f, size.height * .12f)
        for (i in 1..5) drawCircle(p.heroLine, i * 38.dp.toPx(), at, .9f - i * .13f, Stroke(1.5.dp.toPx()))
    }) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp).height(IntrinsicSize.Min)) {
            Count(counts[Section.LIVE] ?: 0, t("Live now", "עכשיו"), R.drawable.ic_status_live, Modifier.weight(1f)) { jump { it.section == Section.LIVE } }
            Count(counts[Section.TODAY] ?: 0, t("Later today", "בהמשך היום"), R.drawable.ic_status_upcoming, Modifier.weight(1f)) { jump { it.section == Section.TODAY } }
            Count((counts[Section.DATED] ?: 0) + (counts[Section.NO_DATE] ?: 0), t("Coming days", "בימים הבאים"), R.drawable.ic_calendar, Modifier.weight(1f)) { jump { it.section == Section.DATED || it.section == Section.NO_DATE } }
        }
        next?.let { e ->
            HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = p.heroLine)
            Row(Modifier.fillMaxWidth().clickable { open(e.id) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                Glyph(if (e.status(now) == Status.LIVE) R.drawable.ic_status_live else R.drawable.ic_navigate, null, 20.dp, p.signal)
                Column(Modifier.weight(1f)) {
                    Text(if (e.status(now) == Status.LIVE) t("Nearest live event", "האירוע הפעיל הקרוב") else t("Next near you", "הבא בקרבתך") + " · " + Labels.whenText(e, now, he), color = p.onHeroSoft, style = MaterialTheme.typography.labelMedium)
                    Text(Labels.place(e, he) + (Ranker.distance(e, here)?.let { " · " + Labels.km(it, he) } ?: ""), color = p.onHero, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Glyph(R.drawable.ic_chevron, null, 18.dp, p.onHeroSoft)
            }
        }
    }
}

@Composable
private fun Count(n: Int, label: String, @DrawableRes icon: Int, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    Column(modifier.fillMaxHeight().clip(MaterialTheme.shapes.medium).clickable(n > 0, onClickLabel = t("Go to these events", "מעבר לאירועים אלה"), onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("$n", color = if (n == 0) p.onHeroSoft else p.onHero, style = MaterialTheme.typography.displaySmall)
            Glyph(icon, null, 20.dp, if (n == 0) p.onHeroSoft else p.signal)
        }
        Text(label, color = p.onHeroSoft, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun SearchField(query: String, change: (String) -> Unit, modifier: Modifier = Modifier, hint: String = t("Place, organiser or road", "מקום, מארגן או כביש")) {
    val colors = MaterialTheme.colorScheme; val focus = LocalFocusManager.current
    BasicTextField(query, change, modifier.semantics { contentDescription = hint }, singleLine = true, cursorBrush = SolidColor(colors.primary),
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface, textDirection = TextDirection.Content),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() })) { field ->
        Row(Modifier.heightIn(min = 50.dp).clip(MaterialTheme.shapes.medium).background(colors.surfaceContainerHigh).padding(start = 14.dp, end = 2.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_search, null, 20.dp, colors.onSurfaceVariant)
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text(hint, Modifier.clearAndSetSemantics {}, colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                field()
            }
            if (query.isNotEmpty()) IconButton({ change("") }, Modifier.size(48.dp)) { Glyph(R.drawable.ic_close, t("Clear search", "נקה חיפוש"), 18.dp) } else Spacer(Modifier.width(8.dp))
        }
    }
}

@Composable
fun FilterButton(count: Int, idle: Color = MaterialTheme.colorScheme.surfaceContainerHigh, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme; val says = if (count > 0) t("Filters, $count active", "סינון, $count פעילים") else t("Filters", "סינון")
    Surface(onClick, Modifier.height(50.dp).semantics { contentDescription = says }, shape = MaterialTheme.shapes.medium, color = if (count > 0) colors.primary else idle) {
        Row(Modifier.widthIn(min = 50.dp).padding(horizontal = 13.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
            Glyph(R.drawable.ic_filter, null, 22.dp)
            if (count > 0) Text("$count", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleSmall)
        }
    }
}

@Composable
private fun Tools(n: Int, sort: Sort, pick: (Sort) -> Unit) {
    val he = LocalHe.current; var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Words.events(n, he), Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
        Box {
            TextButton({ open = true }, Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 8.dp)) {
                Glyph(R.drawable.ic_sort, null, 18.dp); Spacer(Modifier.width(6.dp)); Text(t("Sort: ", "מיון: ") + sort.label(he)); Glyph(R.drawable.ic_chevron_down, null, 16.dp, modifier = Modifier.padding(start = 4.dp))
            }
            DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.medium, containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Sort.entries.forEach { x ->
                    DropdownMenuItem({ Column(Modifier.padding(vertical = 6.dp)) { Text(x.label(he), style = MaterialTheme.typography.titleSmall); Text(explain(x), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) } },
                        { open = false; pick(x) }, Modifier.semantics { selected = x == sort }, trailingIcon = { if (x == sort) Glyph(R.drawable.ic_check, null, 20.dp, MaterialTheme.colorScheme.primary) })
                }
            }
        }
    }
}

@Composable private fun explain(x: Sort) = when (x) {
    Sort.SMART -> t("Live first, then by day, nearest on top", "קודם מה שקורה עכשיו, ואז לפי יום וקרבה")
    Sort.LIVE -> t("Live first, latest report on top", "קודם מה שקורה עכשיו, הדיווח האחרון למעלה")
    Sort.NEAREST -> t("By distance only", "לפי מרחק בלבד")
    Sort.SOONEST -> t("By starting time", "לפי שעת ההתחלה")
    Sort.NEWEST -> t("By time of the last report", "לפי שעת הדיווח האחרון")
    Sort.CONFIRMED -> t("By number of independent outlets", "לפי מספר המקורות הבלתי תלויים")
}

@Composable
private fun SectionHead(h: Row.Head, sort: Sort, now: Instant) {
    val he = LocalHe.current; val p = LocalPalette.current
    val (icon, tone) = when (h.section) {
        Section.LIVE -> Status.LIVE.icon to p.live; Section.UNCLEAR -> Status.UNKNOWN.icon to p.unclear; Section.ENDED -> Status.ENDED.icon to p.ended
        Section.FLAT -> R.drawable.ic_sort to p.ended; else -> R.drawable.ic_calendar to p.upcoming
    }
    val title = when (h.section) {
        Section.LIVE -> t("Live now", "מתקיימות עכשיו"); Section.TODAY -> t("Today", "היום"); Section.DATED -> Words.day(h.date!!, now, he); Section.NO_DATE -> t("Upcoming, day not stated", "צפויות, ללא תאריך")
        Section.UNCLEAR -> t("Time unclear", "מועד לא ברור"); Section.ENDED -> t("Ended or cancelled", "הסתיימו או בוטלו"); Section.FLAT -> sort.label(he)
    }
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(top = 10.dp, bottom = 5.dp).semantics(true) { heading() }, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Glyph(icon, null, 20.dp, tone.ink)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        Text("${h.count}", Modifier.clip(MaterialTheme.shapes.extraSmall).background(tone.tint).padding(horizontal = 9.dp, vertical = 2.dp), tone.ink, style = MaterialTheme.typography.labelLarge)
    }
}
