package il.hafgana.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import il.hafgana.app.*
import il.hafgana.app.State
import il.hafgana.app.R
import il.hafgana.engine.*
import java.time.Instant

private val searches = mapOf("demonstrations" to "הפגנות", "road blocks" to "חסימות כבישים", "marches and vigils" to "תהלוכות ומשמרות מחאה", "draft protests" to "מחאות גיוס", "strikes" to "שביתות", "English" to "אנגלית")

@Composable
fun SourcesScreen(st: State, s: Settings, now: Instant, settings: () -> Unit) {
    val he = LocalHe.current; val c = LocalContext.current
    val ok = remember(st.health) { Catalog.feeds.filter { st.health[it.id]?.ok == true }.flatMap { it.covers }.distinct().size }
    val groups = remember(st.health) {
        val bad = Catalog.feeds.filter { st.health[it.id]?.ok == false }; val rest = Catalog.feeds - bad.toSet()
        listOf(bad, rest.filter { it.kind == Kind.TELEGRAM }, rest.filter { it.kind != Kind.TELEGRAM && it.kind != Kind.GOOGLE }, rest.filter { it.kind == Kind.GOOGLE })
    }
    val titles = listOf(t("Not answering", "לא עונים"), t("Telegram channels", "ערוצי טלגרם"), t("Websites read directly", "אתרים שנקראים ישירות"), t("Searches through Google News", "חיפושים דרך Google News"))
    val icons = listOf(R.drawable.ic_warning, R.drawable.ic_reason_other, R.drawable.ic_newspaper, R.drawable.ic_search)
    var open by rememberSaveable { mutableStateOf(listOf(0)) }

    LazyColumn(Modifier.widthIn(max = 680.dp).fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp)) {
        item("sum") {
            Panel(Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Gauge(ok, Catalog.sourceCount)
                    Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                        Text(t("$ok of ${Catalog.sourceCount} websites and channels covered", "$ok מתוך ${Catalog.sourceCount} אתרים וערוצים מכוסים"), style = MaterialTheme.typography.titleMedium)
                        Text(lastCheck(st.lastScan, now, he), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(if (s.serverUrl.isNotEmpty() && st.server.error == null && st.server.contactAt > 0) t("Your server reads the direct sources about every minute and searches Google News every few minutes.", "השרת שלך קורא את המקורות הישירים בערך בכל דקה, ומחפש ב-Google News כל כמה דקות.") else t("Every check searches all outlets through Google News and reads Telegram channels and some sites directly; quiet channels a little less often, to save data. The sites are also searched in small groups, each about every ${3 * s.intervalMin} minutes.", "בכל בדיקה נסרקים כל כלי התקשורת דרך Google News, וערוצי טלגרם וחלק מהאתרים ישירות; ערוצים שקטים מעט פחות, כדי לחסוך בנתונים. האתרים נסרקים גם בקבוצות קטנות, כל קבוצה בערך כל ${3 * s.intervalMin} דקות."),
                    Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item("x") {
            val allowed = remember(rememberReturns()) { XListener.allowed(c) }
            val apps = listOfNotNull("X".takeIf { s.xNotifications }, t("Telegram", "טלגרם").takeIf { s.tgNotifications }, "WhatsApp".takeIf { s.waNotifications }); val on = allowed && apps.isNotEmpty()
            Panel(Modifier.fillMaxWidth().padding(top = 12.dp), settings, pad = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(if (on) R.drawable.ic_status_ended else R.drawable.ic_bell_off, null, 22.dp, if (on) LocalPalette.current.good.ink else MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(t("X, Telegram and WhatsApp on this phone", "X, טלגרם ו-WhatsApp בטלפון הזה"), style = MaterialTheme.typography.titleSmall)
                        Text(if (on) t("Reads notifications of: ", "קורא התראות של: ") + apps.joinToString(", ") else if (apps.isNotEmpty()) t("Waiting for Android's permission, see Settings", "ממתין לאישור של אנדרואיד, ראו הגדרות") else t("Off. Turn it on in Settings, free.", "כבוי. ניתן להפעיל בהגדרות, בחינם."), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        st.health["x"]?.let { h -> Text(t("Paid X key: ", "מפתח X בתשלום: ") + if (h.ok) h.error ?: t("working, ${h.items} posts", "תקין, ${h.items} פוסטים") else Words.trouble(h.error, he), style = MaterialTheme.typography.bodySmall, color = if (h.ok) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error) }
                    }
                    Glyph(R.drawable.ic_chevron, null, 18.dp, MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        groups.forEachIndexed { i, feeds -> if (feeds.isNotEmpty()) group(i, titles[i], icons[i], feeds, st, i in open) { open = if (i in open) open - i else open + i } }
    }
}

private val upper = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
private val lower = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)

private fun LazyListScope.group(i: Int, title: String, @DrawableRes icon: Int, feeds: List<Feed>, st: State, open: Boolean, toggle: () -> Unit) {
    item("g$i") {
        val trouble = i == 0; val p = LocalPalette.current
        Surface(toggle, Modifier.fillMaxWidth().padding(top = 12.dp).semantics { heading() }, shape = if (open) upper else MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
            Row(Modifier.heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                Glyph(icon, null, 22.dp, if (trouble) p.unclear.ink else MaterialTheme.colorScheme.primary)
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text("${feeds.size}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Glyph(R.drawable.ic_chevron_down, if (open) t("Hide", "הסתר") else t("Show", "הצג"), 20.dp, MaterialTheme.colorScheme.onSurfaceVariant, if (open) Modifier.rotate(180f) else Modifier)
            }
        }
    }
    if (open) itemsIndexed(feeds, { _, f -> f.id }) { n, f ->
        Surface(Modifier.fillMaxWidth(), if (n == feeds.lastIndex) lower else androidx.compose.ui.graphics.RectangleShape, MaterialTheme.colorScheme.surfaceContainerLowest) {
            Column { HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant); FeedRow(f, st.health[f.id]) }
        }
    }
}

@Composable
private fun FeedRow(f: Feed, h: Health?) {
    val he = LocalHe.current; val p = LocalPalette.current
    val name = if (f.kind != Kind.GOOGLE) f.name else if (f.covers.isNotEmpty()) f.covers.joinToString(", ") else f.name.substringAfter(": ").let { x -> if (he) "כל כלי התקשורת: " + (searches[x] ?: x) else "All outlets: $x" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), Arrangement.spacedBy(14.dp)) {
        Glyph(if (h == null) R.drawable.ic_status_upcoming else if (h.ok) R.drawable.ic_status_ended else R.drawable.ic_warning, null, 20.dp, if (h == null) p.ended.ink else if (h.ok) p.good.ink else p.unclear.ink)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyMedium)
            Text(if (h == null) t("Not checked yet", "טרם נבדק") else if (h.ok) h.error ?: t("Working · ${h.items} items", "תקין · ${h.items} פריטים") else Words.trouble(h.error, he),
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Gauge(ok: Int, of: Int) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest; val ink = MaterialTheme.colorScheme.primary; val share = if (of == 0) 0f else ok.toFloat() / of
    Box(Modifier.size(72.dp).clearAndSetSemantics {}, Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 7.dp.toPx(); val at = Offset(w / 2, w / 2); val s = Size(size.width - w, size.height - w)
            drawArc(track, 0f, 360f, false, at, s, style = Stroke(w)); if (share > 0) drawArc(ink, -90f, 360 * share, false, at, s, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text("${(share * 100).toInt()}%", style = MaterialTheme.typography.titleSmall)
    }
}
