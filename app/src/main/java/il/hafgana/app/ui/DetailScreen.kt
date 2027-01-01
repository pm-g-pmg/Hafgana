package il.hafgana.app.ui

import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*
import java.time.Instant
import java.time.format.DateTimeFormatter

private val stamp = DateTimeFormatter.ofPattern("d.M HH:mm").withZone(ISRAEL)
private const val FIRST_REPORTS = 6

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(e: ProtestEvent, store: Store, now: Instant, back: () -> Unit) {
    val c = LocalContext.current; val he = LocalHe.current; val s by store.settings.collectAsState(); val st by store.state.collectAsState()
    val here = Store.here(s, st); val place = Places[e.placeId]; val status = e.status(now)
    fun map(p: Place) {
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(${Uri.encode(p.label(he))})"))
        // Phones without a map app show the place in the browser.
        if (runCatching { c.startActivity(geo) }.isFailure) Actions.open(c, "https://www.google.com/maps/search/?api=1&query=${p.lat},${p.lon}", he)
    }
    val road = trafficAt(e, now); val answers = LocalCrowd.current.send != null
    val reports = remember(e.sources) { e.sources.sortedByDescending { it.published } }
    var all by remember(e.id) { mutableStateOf(false) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = {
        TopAppBar({ Text(t("Event", "אירוע"), style = MaterialTheme.typography.titleMedium) },
            navigationIcon = { IconButton(back, Modifier.size(48.dp)) { Glyph(R.drawable.ic_back, t("Back", "חזרה")) } },
            actions = { IconButton({ Actions.share(c, e, he) }, Modifier.size(48.dp)) { Glyph(R.drawable.ic_share, t("Share this event", "שתף את האירוע"), 22.dp) } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background))
    }) { pad ->
        LazyColumn(Modifier.padding(pad).consumeWindowInsets(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 28.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val wide = Modifier.widthIn(max = 640.dp).fillMaxWidth()
            item("top") { Header(e, status, now, here, place, wide) }
            item("do") {
                Row(wide.height(IntrinsicSize.Min), Arrangement.spacedBy(8.dp)) {
                    if (place != null) {
                        Do(R.drawable.ic_navigate, "Waze", true, Modifier.weight(1f)) { Actions.open(c, "https://waze.com/ul?ll=${place.lat},${place.lon}", he) }
                        Do(R.drawable.ic_nav_map, t("Open map", "פתח מפה"), false, Modifier.weight(1f)) { map(place) }
                    }
                    if (status == Status.UPCOMING && e.localDate != null) Do(R.drawable.ic_calendar_add, t("Add to calendar", "הוסף ליומן"), false, Modifier.weight(1f)) { Actions.calendar(c, e, he) }
                    if (place == null) Do(R.drawable.ic_share, t("Share", "שתף"), false, Modifier.weight(1f)) { Actions.share(c, e, he) }
                }
            }
            if (place != null && place.kind != "city" && status == Status.LIVE && answers) item("answers") { AnswerPanel(e, place, store, surelyFar(s, st, e, now.toEpochMilli()), now, wide) }
            if (road != null) item("traffic") { TrafficPanel(road, now, wide) }
            item("facts") {
                val none = t("Not stated", "לא צוין")
                Panel(wide, pad = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    Fact(e.types.first().icon, t("Type", "סוג"), e.types.joinToString(", ") { it.label(he) })
                    Line(); Fact(e.reason.icon, t("Reason", "סיבה"), e.reason.label(he))
                    Line(); Fact(R.drawable.ic_people, t("By whom", "על ידי מי"), Words.who(e, he).ifEmpty { none })
                    if (e.roads.isNotEmpty()) { Line(); Fact(R.drawable.ic_road, t("Roads mentioned", "כבישים שהוזכרו"), e.roads.joinToString(", ")) }
                }
            }
            item("legal") { LegalPanel(e, wide) }
            item("trust") {
                Panel(wide, spacing = 8.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Glyph(e.confidence.icon, null, 24.dp, MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Small(t("Reliability", "אמינות")); Text(e.confidence.short(he), style = MaterialTheme.typography.titleMedium)
                            Text(when (e.confidence) {
                                Confidence.HIGH -> if (e.outlets >= 3) t("${e.outlets} independent outlets reported it.", "${e.outlets} כלי תקשורת בלתי תלויים דיווחו.") else t("Reported by the police.", "דווח על ידי המשטרה.")
                                Confidence.MEDIUM -> if (e.outlets == 2) t("Two outlets reported it.", "שני כלי תקשורת דיווחו.") else t("Reported by the organisers' side or a traffic service.", "דווח מצד המארגנים או משירות תנועה.")
                                Confidence.LOW -> if (e.sources.all { it.category == Category.X }) t("Only posts on X or in chats so far, no news outlet.", "עד כה רק פוסטים ב-X או בצ'אטים, ללא כלי תקשורת.") else t("Only one outlet reported it so far.", "עד כה דיווח על כך מקור אחד בלבד.")
                            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text(t("Labels are detected automatically. Check the original report.", "התיוג אוטומטי. בדקו בדיווח המקורי."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item("reports") { Text(t("Reports", "דיווחים") + " (${reports.size})", wide.padding(top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleLarge) }
            items(if (all) reports.size else minOf(reports.size, FIRST_REPORTS), { "r$it" }) { i -> reports[i].let { r -> Report(r, now, wide, if (Actions.isWeb(r.url)) ({ Actions.open(c, r.url, he) }) else null) } }
            if (!all && reports.size > FIRST_REPORTS) item("more") { OutlinedButton({ all = true }, Modifier.heightIn(min = 48.dp)) { Text(t("Show all ${reports.size} reports", "הצג את כל ${reports.size} הדיווחים")) } }
        }
    }
}

@Composable
private fun Header(e: ProtestEvent, status: Status, now: Instant, here: Here?, place: Place?, modifier: Modifier) {
    val he = LocalHe.current; val tone = LocalPalette.current.of(status)
    Panel(modifier, pad = PaddingValues(0.dp)) {
        if (place != null) Box {
            MapSnippet(place, e, now, here, Modifier.fillMaxWidth().height(190.dp))
            Text(t("Approximate position", "מיקום משוער"), Modifier.align(Alignment.BottomStart).padding(10.dp).clip(MaterialTheme.shapes.extraSmall).background(LocalPalette.current.land.copy(alpha = .85f)).padding(horizontal = 7.dp, vertical = 3.dp), LocalPalette.current.mapInk, style = MaterialTheme.typography.labelSmall)
        }
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Badge(status.icon, status.label(he), tone)
            Text(Labels.place(e, he), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(R.drawable.ic_calendar, null, 22.dp, MaterialTheme.colorScheme.primary)
                Column {
                    Text(Labels.whenText(e, now, he), style = MaterialTheme.typography.titleMedium)
                    Words.relative(e, now, he)?.let { Text(it.replaceFirstChar(Char::uppercase), style = MaterialTheme.typography.bodyMedium, color = tone.ink) }
                }
            }
            Ranker.distance(e, here)?.let { km ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(R.drawable.ic_place, null, 22.dp, MaterialTheme.colorScheme.primary); Text(t("${Labels.km(km, false)} from you, in a straight line", "${Labels.km(km, true)} ממך, בקו אווירי"), style = MaterialTheme.typography.bodyLarge) }
            }
        }
    }
}

@Composable
private fun Do(@DrawableRes icon: Int, label: String, main: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick, modifier.fillMaxHeight(), shape = MaterialTheme.shapes.medium, color = if (main) colors.primary else colors.secondaryContainer) {
        Column(Modifier.heightIn(min = 68.dp).padding(horizontal = 6.dp, vertical = 11.dp), Arrangement.spacedBy(5.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
            Glyph(icon, null, 22.dp); Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}

@Composable private fun Small(text: String) = Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
@Composable private fun Line() = HorizontalDivider(Modifier.padding(start = 38.dp), color = MaterialTheme.colorScheme.outlineVariant)
@Composable private fun Fact(@DrawableRes icon: Int, label: String, value: String) =
    Row(Modifier.fillMaxWidth().padding(vertical = 11.dp).semantics(true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(icon, null, 24.dp, MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) { Small(label); Text(value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium) }
    }

@Composable
private fun LegalPanel(e: ProtestEvent, modifier: Modifier) {
    val he = LocalHe.current; val tone = e.legal.tone()
    Panel(modifier, spacing = 12.dp) {
        Row(Modifier.semantics(true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(tone.tint), Alignment.Center) { Glyph(e.legal.icon, null, 26.dp, tone.ink) }
            Column(Modifier.weight(1f)) { Small(t("Legal status, as reported", "מעמד חוקי, לפי הדיווחים")); Text(e.legal.label(he), style = MaterialTheme.typography.titleMedium) }
        }
        e.legalEvidence?.let {
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainer).padding(12.dp), Arrangement.spacedBy(10.dp)) {
                Glyph(R.drawable.ic_quote, t("Quoted from a report", "ציטוט מתוך דיווח"), 18.dp, MaterialTheme.colorScheme.onSurfaceVariant)
                Text(it, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.asWritten)
            }
        }
        Text(t("In general a police licence is needed for a march, or an outdoor assembly with political speeches, of 50 people or more; a quiet vigil usually needs none. This is background, not legal advice.",
            "ככלל נדרש רישיון משטרתי לתהלוכה, או לאסיפה תחת כיפת השמיים עם נאומים מדיניים, של 50 איש ומעלה; משמרת מחאה שקטה לרוב אינה טעונה רישיון. זהו רקע כללי ולא ייעוץ משפטי."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Report(r: SourceRef, now: Instant, modifier: Modifier, open: (() -> Unit)?) {
    val he = LocalHe.current; val colors = MaterialTheme.colorScheme
    Panel(modifier, open, pad = PaddingValues(14.dp), spacing = 8.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(MaterialTheme.shapes.extraSmall).background(colors.secondaryContainer), Alignment.Center) { Glyph(if (open == null) R.drawable.ic_reason_other else r.category.icon, null, 19.dp, colors.onSecondaryContainer) }
            Column(Modifier.weight(1f)) {
                Text(r.outlet, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${if (open == null) t("From a notification on this phone", "מהתראה בטלפון הזה") else r.category.label(he)} · ${stamp.format(Instant.ofEpochMilli(r.published))} · ${Words.ago(r.published, now, he)}", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (open != null) Glyph(R.drawable.ic_external, t("Open the report", "פתח את הדיווח"), 18.dp, colors.onSurfaceVariant)
        }
        Text(r.snippet, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium.asWritten)
    }
}
