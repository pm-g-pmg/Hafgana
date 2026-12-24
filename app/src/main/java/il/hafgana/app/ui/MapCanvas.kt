package il.hafgana.app.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import il.hafgana.engine.Places
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.*

/** Which part of the map is visible. Read only while drawing or placing, so moving it never rebuilds the screen. */
@Stable
class Camera(x: Float, y: Float, scale: Float) {
    /** Map position in the middle of the view, and pixels per map unit (km). */
    var x by mutableFloatStateOf(x); private set
    var y by mutableFloatStateOf(y); private set
    var scale by mutableFloatStateOf(scale); private set
    var size by mutableStateOf(IntSize.Zero)
    var limits = 1f..400f
    private var motion: Job? = null

    fun screen(px: Float, py: Float) = Offset((px - x) * scale + size.width / 2f, (py - y) * scale + size.height / 2f)
    fun world(o: Offset) = Offset((o.x - size.width / 2f) / scale + x, (o.y - size.height / 2f) / scale + y)

    fun set(nx: Float, ny: Float, s: Float = scale) {
        scale = s.coerceIn(limits); x = nx.coerceIn(WEST, EAST); y = ny.coerceIn(NORTH, SOUTH)
    }
    fun drag(by: Offset) = set(x - by.x / scale, y - by.y / scale)
    fun zoom(factor: Float, at: Offset) {
        val s = (scale * factor).coerceIn(limits); val w = world(at)
        set(w.x - (at.x - size.width / 2f) / s, w.y - (at.y - size.height / 2f) / s, s)
    }
    fun stop() { motion?.cancel() }
    fun glide(scope: CoroutineScope, nx: Float, ny: Float, s: Float) {
        stop(); val x0 = x; val y0 = y; val s0 = scale; val s1 = s.coerceIn(limits)
        motion = scope.launch {
            animate(0f, 1f, animationSpec = tween(420, easing = FastOutSlowInEasing)) { f, _ ->
                val sc = s0 * (s1 / s0).pow(f)
                // Moving in step with the zoom keeps the target steady on screen.
                val g = if (abs(s1 - s0) < s0 * .01f) f else ((1 / s0 - 1 / sc) / (1 / s0 - 1 / s1))
                set(x0 + (nx - x0) * g, y0 + (ny - y0) * g, sc)
            }
        }
    }
    fun zoomBy(scope: CoroutineScope, factor: Float, at: Offset = Offset(size.width / 2f, size.height / 2f)) {
        val s = (scale * factor).coerceIn(limits); val w = world(at)
        glide(scope, w.x - (at.x - size.width / 2f) / s, w.y - (at.y - size.height / 2f) / s, s)
    }
    fun fling(scope: CoroutineScope, vx: Float, vy: Float) {
        stop(); var last = 0f; val v = hypot(vx, vy); if (v < 200) return
        motion = scope.launch { AnimationState(0f, v).animateDecay(exponentialDecay(1.6f)) { val d = value - last; last = value; drag(Offset(vx / v * d, vy / v * d)) } }
    }
    /** Centre and scale that show all points between the given margins (left, top, right, bottom). */
    fun fit(points: List<Offset>, margin: Rect, minSpan: Float): Triple<Float, Float, Float> {
        val l = points.minOf { it.x }; val r = points.maxOf { it.x }; val t = points.minOf { it.y }; val b = points.maxOf { it.y }
        val s = min((size.width - margin.left - margin.right).coerceAtLeast(size.width * .4f) / max(r - l, minSpan), (size.height - margin.top - margin.bottom).coerceAtLeast(size.height * .4f) / max(b - t, minSpan)).coerceIn(limits)
        return Triple((l + r) / 2 + (margin.right - margin.left) / 2 / s, (t + b) / 2 + (margin.bottom - margin.top) / 2 / s, s)
    }

    companion object {
        private val WEST = Projection.x(34.0); private val EAST = Projection.x(36.0); private val NORTH = Projection.y(33.5); private val SOUTH = Projection.y(29.4)
        val Saver = listSaver<Camera, Float>({ listOf(it.x, it.y, it.scale) }, { Camera(it[0], it[1], it[2]) })
    }
}

/** Pan with a throw, pinch zoom around the fingers, and double tap to come closer. */
fun Modifier.mapGestures(cam: Camera, scope: CoroutineScope, tap: () -> Unit) = this
    .pointerInput(cam) { detectTapGestures(onDoubleTap = { cam.zoomBy(scope, 2.2f, it) }, onTap = { tap() }) }
    .pointerInput(cam) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false); cam.stop()
            val speed = VelocityTracker(); var moved = false; var sum = Offset.Zero; var pinch = 1f; var fingers = 1
            while (true) {
                val e = awaitPointerEvent()
                if (e.changes.any { it.isConsumed }) { speed.resetTracking(); break }
                val pan = e.calculatePan(); val zoom = e.calculateZoom(); val n = e.changes.count { it.pressed }
                if (!moved) {
                    sum += pan; pinch *= zoom
                    moved = sum.getDistance() > viewConfiguration.touchSlop || abs(1 - pinch) * e.calculateCentroidSize(false) > viewConfiguration.touchSlop
                }
                if (moved) {
                    if (zoom != 1f) cam.zoom(zoom, e.calculateCentroid(false))
                    if (pan != Offset.Zero) cam.drag(pan)
                    e.changes.forEach { if (it.positionChanged()) it.consume() }
                }
                // Lifting one of two fingers must not throw the map.
                if (n != fingers) { speed.resetTracking(); fingers = n }
                if (n == 1) e.changes.first { it.pressed }.let { speed.addPosition(it.uptimeMillis, it.position) }
                if (n == 0) { if (moved) speed.calculateVelocity().let { cam.fling(scope, it.x, it.y) }; break }
            }
        }
    }

private object Shapes {
    /** Rounds the corners: straight in the middle of each stretch, curved around every point. */
    private fun path(p: DoubleArray, close: Boolean, to: Path = Path()) = to.apply {
        val n = p.size / 2
        fun x(i: Int) = Projection.x(p[2 * (i % n)])
        fun y(i: Int) = Projection.y(p[2 * (i % n) + 1])
        fun turn(i: Int) { quadraticTo(x(i), y(i), (x(i) + x(i + 1)) / 2, (y(i) + y(i + 1)) / 2) }
        if (close) { moveTo((x(0) + x(1)) / 2, (y(0) + y(1)) / 2); for (i in 1..n) turn(i); close() }
        else { moveTo(x(0), y(0)); for (i in 1 until n - 1) turn(i); lineTo(x(n - 1), y(n - 1)) }
    }
    val sea = path(MapData.mediterranean, false).apply { lineTo(Projection.x(36.0), Projection.y(36.0)); lineTo(Projection.x(29.0), Projection.y(36.0)); lineTo(Projection.x(29.0), Projection.y(31.5)); close() }
    val gulf = path(MapData.gulf, true)
    val lakes = listOf(MapData.kinneret, MapData.deadSea, MapData.deadSeaSouth).map { path(it, true) }
    val jordan = Path().also { p -> MapData.jordan.forEach { path(it, false, p) } }
    val roads = Path().also { p -> MapData.roads.forEach { r -> r.lines.forEach { path(it, false, p) } } }
}

private class Label(val text: TextLayoutResult, val halo: TextLayoutResult?, val x: Float, val y: Float, val from: Float, val dot: Boolean, val rank: Int)
/** A name that found room, and where its upper left corner goes relative to its place. */
private class Placed(val label: Label, val shift: Offset)

/** Something drawn at a map position that names must not run into; [box] is in dp around that position. */
data class Obstacle(val x: Float, val y: Float, val box: Rect)

/** Land, water, main roads and town names, all from data inside the app. */
@Composable
fun BaseMap(cam: Camera, modifier: Modifier = Modifier, he: Boolean = LocalHe.current, pins: List<Obstacle> = emptyList(), covers: Collection<Rect> = emptyList(), over: DrawScope.() -> Unit = {}) {
    val p = LocalPalette.current; val measure = rememberTextMeasurer(cacheSize = 0); val unit = LocalDensity.current; val px = unit.density
    val labels = remember(he, p, unit) {
        fun style(size: Int, w: FontWeight, c: Color) = TextStyle(fontFamily = Rubik, fontSize = size.sp, fontWeight = w, color = c)
        fun make(s: String, st: TextStyle, halo: Boolean) = measure.measure(s, st) to if (halo) measure.measure(s, st.copy(color = p.land, drawStyle = Stroke(with(unit) { 3.sp.toPx() }, join = StrokeJoin.Round))) else null
        var n = 0
        MapData.labels.map { (id, from) ->
            val c = Places[id]!!; val big = from == 0f
            val (a, b) = make(c.label(he), style(if (big) 14 else 12, if (big) FontWeight.SemiBold else FontWeight.Medium, p.mapInk), true)
            Label(a, b, Projection.x(c.lon), Projection.y(c.lat), from, true, n++)
        } + listOf(Triple(if (he) "הים התיכון" else "Mediterranean Sea", 34.2 to 32.25, 0f), Triple(if (he) "ים המלח" else "Dead Sea", 35.49 to 31.55, 3f), Triple(if (he) "כינרת" else "Kinneret", 35.59 to 32.8, 5f)).map { (s, at, from) ->
            val (a, _) = make(s, style(12, FontWeight.Medium, p.waterInk).copy(fontStyle = FontStyle.Italic), false)
            Label(a, null, Projection.x(at.first), Projection.y(at.second), from, false, n++)
        }
    }
    val numbers = remember(p, unit) {
        val st = TextStyle(fontFamily = Rubik, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = p.mapInk)
        MapData.roads.flatMap { r -> r.lines.maxBy { it.size }.let { l -> listOf(l.size / 2 / 4, l.size / 2 * 7 / 10).distinct().map { i -> Triple(measure.measure(r.number, st), Projection.x((l[2 * i] + l[2 * i + 2]) / 2), Projection.y((l[2 * i + 1] + l[2 * i + 3]) / 2)) } } }
    }
    // Which names fit without covering each other changes only with the zoom step, never while panning.
    val step by remember(cam) { derivedStateOf { MapMath.step(cam.scale) } }
    val chosen = remember(labels, step, pins) {
        val taken = ArrayList<Rect>()
        pins.forEach { taken += it.box.translate(it.x * step / px, it.y * step / px).let { b -> Rect(b.left * px, b.top * px, b.right * px, b.bottom * px) } }
        labels.filter { step / px >= it.from }.sortedBy { it.rank }.mapNotNull { l ->
            val w = l.text.size.width.toFloat(); val h = l.text.size.height.toFloat(); val gap = 5 * px
            // Below the dot if possible, otherwise above or beside it, otherwise clear of a round pin.
            val tries = if (!l.dot) listOf(Offset(-w / 2, -h / 2)) else listOf(Offset(-w / 2, gap), Offset(-w / 2, -h - gap), Offset(2 * gap, -h / 2), Offset(-w - 2 * gap, -h / 2), Offset(-w / 2, 6 * gap), Offset(6 * gap, -h / 2), Offset(-w - 6 * gap, -h / 2))
            tries.firstNotNullOfOrNull { o ->
                val r = Rect(Offset(l.x * step, l.y * step) + o, Size(w, h)).inflate(2 * px)
                if (taken.any { it.overlaps(r) }) null else { taken += r; Placed(l, o) }
            }
        }
    }
    Canvas(modifier.onSizeChanged { cam.size = it }) {
        drawRect(p.land)
        val k = cam.scale; val zoom = k / density
        withTransform({ translate(size.width / 2 - cam.x * k, size.height / 2 - cam.y * k); scale(k, k, Offset.Zero) }) {
            fun line(width: Float) = Stroke(width * density / k, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(Shapes.roads, p.road, style = line(when { zoom < 2.5f -> 1.2f; zoom < 8f -> 2f; zoom < 25f -> 3.2f; else -> 5f }))
            drawPath(Shapes.jordan, p.shore, style = line(1.2f))
            for (w in listOf(Shapes.sea, Shapes.gulf) + Shapes.lakes) { drawPath(w, p.sea); drawPath(w, p.shore, style = line(1.4f)) }
        }
        val area = Rect(Offset.Zero, size).inflate(80f)
        if (zoom >= 5f) for ((n, x, y) in numbers) {
            val o = cam.screen(x, y); if (!area.contains(o)) continue
            val w = n.size.width + 8 * density; val h = n.size.height + 2 * density
            drawRoundRect(p.land, Offset(o.x - w / 2, o.y - h / 2), Size(w, h), CornerRadius(4 * density))
            drawRoundRect(p.road, Offset(o.x - w / 2, o.y - h / 2), Size(w, h), CornerRadius(4 * density), Stroke(1.2f * density))
            drawText(n, topLeft = Offset(o.x - n.size.width / 2f, o.y - n.size.height / 2f), alpha = .8f)
        }
        for (c in chosen) {
            val l = c.label
            val o = cam.screen(l.x, l.y); if (!area.contains(o)) continue
            if (l.dot) { drawCircle(p.land, 4 * density, o); drawCircle(p.mapInk, 2.6f * density, o) }
            val at = o + c.shift
            // A name half under a card or a button reads worse than none; it is back as soon as the map moves.
            val r = Rect(at, Size(l.text.size.width.toFloat(), l.text.size.height.toFloat())); if (covers.any { it.overlaps(r) }) continue
            l.halo?.let { drawText(it, topLeft = at) }; drawText(l.text, topLeft = at)
        }
        over()
    }
}



/** Where the user is or lives, with the alert distance as a circle. */
fun DrawScope.drawHere(cam: Camera, p: Palette, lat: Double, lon: Double, radiusKm: Int?) {
    val x = Projection.x(lon); val y = Projection.y(lat); val o = cam.screen(x, y); val ink = if (p.dark) p.signal else p.hero
    radiusKm?.let {
        val r = Projection.units(it.toDouble(), lat) * cam.scale
        drawCircle(ink, r, o, alpha = .06f)
        drawCircle(ink, r, o, alpha = .55f, style = Stroke(1.5f * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6 * density, 5 * density))))
    }
    drawCircle(p.land, 10 * density, o); drawCircle(ink, 7.5f * density, o); drawCircle(p.land, 2.6f * density, o)
}

/** Teardrop whose tip is exactly on the place. [tip] is in pixels. */
fun DrawScope.drawPin(tip: Offset, r: Float, fill: Color, edge: Color) {
    val c = Offset(tip.x, tip.y - r * 1.62f)
    val shape = Path().apply {
        moveTo(tip.x, tip.y)
        cubicTo(tip.x - r * .35f, tip.y - r * .55f, tip.x - r, tip.y - r * .9f, c.x - r, c.y)
        arcTo(Rect(c, r), 180f, 180f, false)
        cubicTo(tip.x + r, tip.y - r * .9f, tip.x + r * .35f, tip.y - r * .55f, tip.x, tip.y); close()
    }
    drawPath(shape, edge, style = Stroke(r * .26f, join = StrokeJoin.Round)); drawPath(shape, fill)
}
