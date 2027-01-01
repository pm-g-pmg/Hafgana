package il.hafgana.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import il.hafgana.app.Labels
import il.hafgana.app.R
import il.hafgana.engine.*
import java.time.Instant

/** What kind of event and at what hour: the two things the eye looks for first. */
@Composable
fun TypeTile(e: ProtestEvent, now: Instant, modifier: Modifier = Modifier) {
    val tone = LocalPalette.current.of(e.status(now))
    Column(modifier.widthIn(min = 64.dp).clip(MaterialTheme.shapes.medium).background(tone.tint).padding(horizontal = 8.dp, vertical = 11.dp), Arrangement.spacedBy(5.dp), Alignment.CenterHorizontally) {
        Glyph(e.types.first().icon, null, 28.dp, tone.ink)
        e.time?.let { Text(it, color = tone.ink, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) }
    }
}

/** First line of a card. Upcoming events show the day; for all others the status itself comes first. */
@Composable
fun WhenLine(e: ProtestEvent, now: Instant, modifier: Modifier = Modifier) {
    val he = LocalHe.current; val s = e.status(now); val tone = LocalPalette.current.of(s)
    val d = e.localDate
    val text = if (s == Status.UPCOMING) listOfNotNull(d?.let { Labels.whenText(e, now, he).substringBefore(" · ") } ?: s.label(he),
        if (e.time == null) t("time not stated", "שעה לא צוינה") else Words.relative(e, now, he)).joinToString(" · ")
        else if (s == Status.UNKNOWN && d == null && e.time != null) Labels.whenText(e, now, he)
        else listOfNotNull(s.label(he), Words.short(e, now, he) ?: d?.takeIf { s != Status.LIVE }?.let { Labels.whenText(e, now, he) }).joinToString(" · ")
    Row(modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        Glyph(s.icon, null, 16.dp, tone.ink)
        Text(text, color = tone.ink, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EventCard(e: ProtestEvent, now: Instant, here: Here?, open: () -> Unit) {
    val he = LocalHe.current
    Panel(Modifier.fillMaxWidth(), open, pad = PaddingValues(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TypeTile(e, now)
            Column(Modifier.weight(1f).padding(top = 1.dp), Arrangement.spacedBy(4.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WhenLine(e, now, Modifier.weight(1f))
                    Ranker.distance(e, here)?.let { Text(Labels.km(it, he), style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
                }
                Text(Labels.place(e, he), style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(Words.types(e, he), e.reason.label(he).takeIf { e.reason != Reason.UNKNOWN }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                if (e.organizers.isNotEmpty()) Meta(R.drawable.ic_people, Words.who(e, he), Modifier.padding(top = 2.dp))
                FlowRow(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp), Arrangement.spacedBy(6.dp)) {
                    TrafficBadge(e, now)
                    AnswerBadge(e, now)
                    if (e.legal != Legal.NOT_STATED) Badge(e.legal.icon, e.legal.label(he), e.legal.tone())
                    if (e.roads.isNotEmpty()) Meta(R.drawable.ic_road, (if (he) "כביש " else "Road ") + e.roads.joinToString(", "), Modifier.padding(vertical = 3.dp))
                    Meta(e.confidence.icon, e.confidence.short(he), Modifier.padding(vertical = 3.dp))
                }
            }
        }
    }
}

/** One place inside a group; the hour, cause and type are in the group's header. */
@Composable
fun PlaceRow(e: ProtestEvent, here: Here?, open: () -> Unit) {
    val he = LocalHe.current
    Row(Modifier.fillMaxWidth().clickable(onClick = open).heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_place, null, 18.dp, MaterialTheme.colorScheme.onSurfaceVariant)
        Text(Labels.place(e, he), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        if (e.legal != Legal.NOT_STATED) Glyph(e.legal.icon, e.legal.label(he), 18.dp, e.legal.tone().ink)
        Ranker.distance(e, here)?.let { Text(Labels.km(it, he), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false) }
    }
}

private val top = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
private val bottom = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)

@Composable private fun Slab(shape: Shape, content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape, MaterialTheme.colorScheme.surfaceContainerLowest) { Column(content = content) }

@Composable
fun GroupCard(g: Row.Group, now: Instant, here: Here?, toggle: () -> Unit, open: (ProtestEvent) -> Unit) {
    val he = LocalHe.current; val e = g.events.first(); val n = g.events.size
    Slab(if (g.open) top else MaterialTheme.shapes.large) {
        Row(Modifier.padding(12.dp), Arrangement.spacedBy(14.dp)) {
            TypeTile(e, now)
            Column(Modifier.weight(1f).padding(top = 1.dp), Arrangement.spacedBy(4.dp)) {
                WhenLine(e, now)
                Text(t("$n places at the same time", "$n מקומות באותה שעה").let { if (e.time == null) Words.places(n, he) else it }, style = MaterialTheme.typography.titleMedium)
                Text(listOfNotNull(Words.types(e, he), e.reason.label(he).takeIf { e.reason != Reason.UNKNOWN }).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                val by = g.events.map { Words.who(it, he) }.distinct().singleOrNull()?.takeIf { it.isNotEmpty() }
                by?.let { Meta(R.drawable.ic_people, it, Modifier.padding(top = 2.dp)) }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        if (!g.open) g.events.take(EventList.PREVIEW).forEach { PlaceRow(it, here) { open(it) } }
        if (!g.open) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.outlineVariant)
        TextButton(toggle, Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = MaterialTheme.shapes.small) {
            Text(if (g.open) t("Show fewer", "הצג פחות") else t("Show all $n places", "הצג את כל $n המקומות"), textAlign = TextAlign.Center)
            Spacer(Modifier.width(6.dp)); Glyph(R.drawable.ic_chevron_down, null, 18.dp, modifier = if (g.open) Modifier.rotate(180f) else Modifier)
        }
    }
}

@Composable fun GroupMember(m: Row.Member, here: Here?, open: () -> Unit) = Slab(if (m.last) bottom else androidx.compose.ui.graphics.RectangleShape) {
    PlaceRow(m.event, here, open); if (m.last) Spacer(Modifier.height(6.dp))
}

