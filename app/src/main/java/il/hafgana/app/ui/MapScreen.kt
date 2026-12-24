package il.hafgana.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.zIndex
import il.hafgana.app.*
import il.hafgana.app.State
import il.hafgana.app.R
import il.hafgana.engine.*
import kotlinx.coroutines.CoroutineScope
import java.time.Instant
import kotlin.math.roundToInt

private val PIN = Rect(-15f, -40f, 15f, 2f)
private val BUBBLE = Rect(-26f, -26f, 26f, 26f)
/** Room for the legend above, the buttons at the right and the note below. */
private fun margins(px: Float) = Rect(36 * px, 196 * px, 76 * px, 84 * px)

/** Most urgent status of several events at one spot. */
private fun top(l: List<ProtestEvent>, now: Instant) = l.minOf { it.status(now) }

@Composable
fun MapScreen(store: Store, st: State, s: Settings, now: Instant, filters: Filters, setFilters: (Filters) -> Unit, open: (String) -> Unit) {
    val he = LocalHe.current; val radius = s.radiusKm ?: 25; val p = LocalPalette.current; val px = LocalDensity.current.density; val scope = rememberCoroutineScope()
    val here = remember(s.homeCity, s.useGps, st.gpsLat, st.gpsLon) { Store.here(s, st) }
    val anchors = remember(here, s.watched, s.homeCity) { Alerts.anchors(s, st) }
    val events = remember(st.events, filters, here, radius, now, s.sort) { Ranker.sort(st.events.filter { (filters.ended || it.status(now) < Status.ENDED) && filters.matches(it, here, radius) }, Sort.SMART, here, now) }
    val spots = remember(events) { MapMath.spots(events) { it.placeId } }
    val loose = remember(events) { events.filter { Places[it.placeId] == null } }
    var sheet by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf(listOf<String>()) }
    val selected = remember(chosen, events) { events.filter { it.id in chosen } }
    val direction = LocalLayoutDirection.current

    // Compass directions do not mirror: the map itself is always laid out left to right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
            val size = IntSize(constraints.maxWidth, constraints.maxHeight)
            val cam = rememberSaveable(saver = Camera.Saver) {
                Camera(0f, 0f, 1f).also { c ->
                    c.size = size; c.limits = size.height / 560f..45 * px
                    val points = spots.map { Offset(it.x, it.y) } + listOfNotNull(here?.let { Offset(Projection.x(it.lon), Projection.y(it.lat)) })
                    c.fit(points.ifEmpty { listOf(Offset(Projection.x(34.3), Projection.y(33.3)), Offset(Projection.x(35.7), Projection.y(29.5))) }, margins(px), 36f).let { (x, y, k) -> c.set(x, y, k) }
                }
            }
            cam.size = size; cam.limits = size.height / 560f..45 * px
            val step by remember(cam) { derivedStateOf { MapMath.step(cam.scale) } }
            val clusters = remember(spots, step) { MapMath.cluster(spots, 46 * px / step) }

            val says = t("Map of ${Words.places(spots.size, false)} with events. Swipe through the pins, or use the Events tab for a list.", "מפה של ${Words.places(spots.size, true)} עם אירועים. אפשר לעבור בין הסיכות, או להשתמש ברשימה בלשונית אירועים.")
            val covers = remember { mutableStateMapOf<Int, Rect>() }
            fun Modifier.covering(id: Int) = onPlaced { covers[id] = it.boundsInParent() }
            BaseMap(cam, Modifier.fillMaxSize().semantics { contentDescription = says }.mapGestures(cam, scope) { chosen = emptyList() }, pins = remember(clusters) { clusters.map { Obstacle(it.x, it.y, if (it.spots.size == 1) PIN else BUBBLE) } }, covers = covers.values) {
                anchors.forEach { drawHere(cam, p, it.lat, it.lon, s.radiusKm.takeIf { s.alerts }) }
            }
            // In a box of their own, so that their stacking order never lifts them above the cards.
            Box(Modifier.fillMaxSize()) { for (c in clusters) key(c.id) {
                val status = top(c.items, now); val single = c.spots.singleOrNull()
                val active = selected.isNotEmpty() && c.items.any { it.id in chosen }
                val label = if (single != null) (listOf(Labels.place(c.items[0], he), status.label(he)) + (if (c.items.size > 1) listOf(Words.events(c.items.size, he)) else listOf(Labels.whenText(c.items[0], now, he), Labels.type(c.items[0], he)))).joinToString(", ")
                    else "${Words.events(c.items.size, he)}, ${Words.places(c.spots.size, he)}, ${status.label(he)}"
                val tap = {
                    if (single != null || cam.scale >= cam.limits.endInclusive * .98f) {
                        chosen = c.items.map { it.id }
                        // Keep the pin above the card that opens at the bottom.
                        val o = cam.screen(c.x, c.y); val free = size.height * .45f
                        if (o.y > free || o.y < 90 * px || o.x < 40 * px || o.x > size.width - 40 * px) cam.glide(scope, c.x, c.y + (size.height / 2f - free * .8f) / cam.scale, cam.scale)
                    } else {
                        val (x, y, k) = cam.fit(c.spots.map { Offset(it.x, it.y) }, margins(px), .2f)
                        cam.glide(scope, x, y, maxOf(k, cam.scale * 1.5f))
                    }
                }
                if (single != null) Pin(cam, c, status, active, label, tap) else Bubble(cam, c, now, label, tap)
            } }

            CompositionLocalProvider(LocalLayoutDirection provides direction) {
                Column(Modifier.align(Alignment.TopStart).padding(12.dp).absolutePadding(right = 64.dp).covering(0), Arrangement.spacedBy(8.dp)) {
                    Legend(events, now)
                    if (loose.isNotEmpty()) Surface({ chosen = loose.map { it.id } }, shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 2.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                            Glyph(R.drawable.ic_place, null, 18.dp); Text(t("${loose.size} not on the map: no exact place", "${loose.size} לא על המפה: ללא מקום מדויק"), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                Box(Modifier.align(Alignment.TopEnd).padding(12.dp).covering(1)) { Surface(shape = MaterialTheme.shapes.medium, shadowElevation = 2.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) { FilterButton(filters.count, MaterialTheme.colorScheme.surfaceContainerLowest) { sheet = true } } }
                if (events.isEmpty()) Surface(Modifier.align(Alignment.Center).padding(32.dp), MaterialTheme.shapes.large, MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 3.dp) {
                    Column(Modifier.padding(20.dp), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
                        Text(if (filters.count > 0) t("Nothing matches your filters", "אין אירועים שמתאימים לסינון") else t("Nothing to show on the map yet", "אין עדיין מה להציג על המפה"), style = MaterialTheme.typography.titleSmall)
                        if (filters.count > 0) TextButton({ setFilters(Filters()) }) { Text(t("Clear filters", "נקה סינון")) }
                    }
                }
                if (selected.isEmpty()) {
                    DisposableEffect(Unit) { onDispose { covers -= setOf(2, 3) } }
                    Controls(cam, scope, here, spots, Modifier.align(Alignment.BottomEnd).padding(12.dp).covering(2))
                    Text(t("Simplified map. Positions are approximate.", "מפה מפושטת. המיקומים משוערים."), Modifier.align(Alignment.BottomStart).padding(12.dp).covering(3).widthIn(max = 220.dp).clip(MaterialTheme.shapes.extraSmall).background(p.land.copy(alpha = .92f)).padding(horizontal = 6.dp, vertical = 2.dp), p.mapInk, style = MaterialTheme.typography.labelSmall)
                }
                AnimatedVisibility(selected.isNotEmpty(), Modifier.align(Alignment.BottomCenter).widthIn(max = 640.dp), enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                    Picked(selected, now, here, this@BoxWithConstraints.maxHeight * .5f, { chosen = emptyList() }, open)
                }
            }
        }
    }
    if (sheet) FilterSheet(filters, here != null, radius, { f -> st.events.count { (f.ended || it.status(now) < Status.ENDED) && f.matches(it, here, radius) } }, setFilters) { sheet = false }
}

private fun Modifier.at(cam: Camera, c: Cluster<*>, w: Dp, h: Dp, up: Float) =
    offset { val o = cam.screen(c.x, c.y); IntOffset((o.x - w.toPx() / 2).roundToInt(), (o.y - h.toPx() * up).roundToInt()) }.size(w, h)

@Composable
private fun Pin(cam: Camera, c: Cluster<ProtestEvent>, status: Status, active: Boolean, label: String, tap: () -> Unit) {
    val p = LocalPalette.current; val tone = p.of(status); val r = if (active) 19.dp else 15.dp
    Box(Modifier.zIndex(if (active) 9f else 5f - status.ordinal).at(cam, c, 48.dp, 56.dp, 1f).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = tap).semantics { contentDescription = label; selected = active }, Alignment.BottomCenter) {
        Canvas(Modifier.fillMaxSize()) { drawPin(Offset(size.width / 2, size.height), r.toPx(), tone.solid, if (active) p.mapInk else p.land) }
        Box(Modifier.padding(bottom = r * .62f).size(r * 2), Alignment.Center) { Glyph(c.items[0].types.first().icon, null, r * 1.25f, tone.onSolid) }
        if (c.items.size > 1) Text("${c.items.size}", Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(50)).background(p.mapInk).padding(horizontal = 5.dp), p.land, style = MaterialTheme.typography.labelSmall)
    }
}

/** Several places close together: the count, with a ring showing the share of each status. */
@Composable
private fun Bubble(cam: Camera, c: Cluster<ProtestEvent>, now: Instant, label: String, tap: () -> Unit) {
    val p = LocalPalette.current; val n = c.items.size; val d = if (n < 10) 42.dp else if (n < 30) 48.dp else 54.dp
    val shares = remember(c, now, p) { c.items.groupingBy { it.status(now) }.eachCount().toSortedMap().map { (s, k) -> p.of(s).solid to k * 360f / n } }
    val ground = MaterialTheme.colorScheme.surfaceContainerLowest
    Box(Modifier.zIndex(4f - top(c.items, now).ordinal).at(cam, c, maxOf(d, 48.dp), maxOf(d, 48.dp), .5f).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = tap).semantics { contentDescription = label }, Alignment.Center) {
        Canvas(Modifier.size(d)) {
            val w = 5.dp.toPx(); drawCircle(p.land, size.minDimension / 2); drawCircle(ground, size.minDimension / 2 - 1.5.dp.toPx())
            var a = -90f; val gap = if (shares.size > 1) 8f else 0f; val i = w / 2 + 1.5.dp.toPx()
            for ((color, sweep) in shares) { drawArc(color, a + gap / 2, (sweep - gap).coerceAtLeast(4f), false, Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), style = Stroke(w)); a += sweep }
        }
        Text("$n", Modifier.clearAndSetSemantics {}, MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun Legend(events: List<ProtestEvent>, now: Instant) {
    val counts = remember(events, now) { events.groupingBy { it.status(now) }.eachCount().toSortedMap() }; val he = LocalHe.current; val p = LocalPalette.current
    if (counts.isNotEmpty()) Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 2.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        @OptIn(ExperimentalLayoutApi::class)
        FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp), Arrangement.spacedBy(4.dp)) {
            counts.forEach { (s, n) -> Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) { Glyph(s.icon, null, 16.dp, p.of(s).ink); Text("$n ${s.label(he)}", style = MaterialTheme.typography.labelMedium) } }
        }
    }
}

@Composable
private fun Controls(cam: Camera, scope: CoroutineScope, here: Here?, spots: List<Spot<ProtestEvent>>, modifier: Modifier) {
    @Composable fun Key(@DrawableRes icon: Int, says: String, click: () -> Unit) = IconButton(click, Modifier.size(48.dp)) { Glyph(icon, says, 22.dp) }
    val px = LocalDensity.current.density
    Column(modifier, Arrangement.spacedBy(10.dp)) {
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 2.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column {
                if (here != null) Key(R.drawable.ic_gps, t("Show my area", "הצג את האזור שלי")) { cam.glide(scope, Projection.x(here.lon), Projection.y(here.lat), cam.size.width / 50f) }
                Key(R.drawable.ic_nav_map, t("Show all events", "הצג את כל האירועים")) {
                    val all = spots.map { Offset(it.x, it.y) }.ifEmpty { listOf(Offset(Projection.x(34.3), Projection.y(33.3)), Offset(Projection.x(35.7), Projection.y(29.5))) }
                    cam.fit(all, margins(px), 36f).let { (x, y, k) -> cam.glide(scope, x, y, k) }
                }
            }
        }
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 2.dp, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
            Column { Key(R.drawable.ic_plus, t("Zoom in", "התקרב")) { cam.zoomBy(scope, 2f) }; Key(R.drawable.ic_minus, t("Zoom out", "התרחק")) { cam.zoomBy(scope, .5f) } }
        }
    }
}

@Composable
private fun Picked(events: List<ProtestEvent>, now: Instant, here: Here?, max: Dp, close: () -> Unit, open: (String) -> Unit) {
    // Keeps the last content while the card slides out.
    val last = remember { mutableStateOf(events) }.apply { if (events.isNotEmpty()) value = events }; val list = last.value; val he = LocalHe.current
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), MaterialTheme.colorScheme.background, shadowElevation = 12.dp) {
        Column {
            Row(Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(list.mapNotNull { it.placeId }.distinct().singleOrNull()?.let { Labels.place(list[0], he) }?.takeIf { list.size > 1 } ?: Words.events(list.size, he), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton(close, Modifier.size(48.dp)) { Glyph(R.drawable.ic_close, t("Close", "סגור"), 20.dp) }
            }
            LazyColumn(Modifier.heightIn(max = max), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, { it.id }) { EventCard(it, now, here) { open(it.id) } }
            }
        }
    }
}

/** The surroundings of one place, for the event page. */
@Composable
fun MapSnippet(place: Place, e: ProtestEvent, now: Instant, here: Here?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current; val px = LocalDensity.current.density; val tone = p.of(e.status(now)); val x = Projection.x(place.lon); val y = Projection.y(place.lat)
    val cam = remember(place, px) { Camera(x, y - 1.4f, 9f * px).apply { limits = 1f..1000f; set(x, y - 1.4f, 9f * px) } }
    val says = t("Map around ${place.en}, approximate position", "מפת האזור של ${place.he}, מיקום משוער")
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(modifier.clipToBounds().semantics { contentDescription = says }) {
            BaseMap(cam, Modifier.fillMaxSize(), pins = remember(place) { listOf(Obstacle(x, y, Rect(-18f, -48f, 18f, 2f))) }) {
                here?.let { drawHere(cam, p, it.lat, it.lon, null) }
                val o = cam.screen(x, y)
                drawCircle(tone.solid, 26 * density, o, alpha = .16f); drawPin(o, 18 * density, tone.solid, p.land)
            }
            Box(Modifier.align(Alignment.TopStart).offset { val o = cam.screen(x, y); IntOffset((o.x - 18 * density).roundToInt(), (o.y - 18 * 2.62f * density).roundToInt()) }.size(36.dp), Alignment.Center) { Glyph(e.types.first().icon, null, 22.dp, tone.onSolid) }
        }
    }
}
