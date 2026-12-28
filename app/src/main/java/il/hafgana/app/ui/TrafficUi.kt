package il.hafgana.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import il.hafgana.app.*
import il.hafgana.app.R
import il.hafgana.engine.*
import kotlinx.coroutines.delay
import java.time.Instant

/** A reading and when it was made, by the clock of this phone. */
data class RoadNow(val t: Traffic, val at: Long)

/** Readings by place; empty without a server that has them. */
val LocalTraffic = compositionLocalOf { emptyMap<String, RoadNow>() }

private const val OLD = 20 * 60_000L

/** The reading for a protest that is on. Readings too old to call "now" are not shown. */
@Composable
fun trafficAt(e: ProtestEvent, now: Instant): RoadNow? = LocalTraffic.current[e.placeId]?.takeIf { e.status(now) == Status.LIVE && now.toEpochMilli() - it.at < OLD }

/** Asks the server only while the app is on screen, so that nothing is spent in the background. */
@Composable
fun rememberTraffic(store: Store, s: Settings): Map<String, RoadNow> {
    val owner = LocalLifecycleOwner.current; var all by remember(s.serverUrl, s.serverKey) { mutableStateOf(emptyMap<String, RoadNow>()) }
    LaunchedEffect(owner, s.serverUrl, s.serverKey) {
        if (Remote.address(s.serverUrl) == null) return@LaunchedEffect
        val remote = Remote(store)
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) { remote.traffic()?.let { m -> val at = System.currentTimeMillis(); all = m.mapValues { (_, t) -> RoadNow(t, at - t.age * 1000) } }; delay(120_000) }
        }
    }
    return all
}

internal object TrafficWords {
    fun title(f: Flow, he: Boolean) = when (f) {
        Flow.CLOSED -> if (he) "הכביש סגור" else "Road closed"; Flow.JAM -> if (he) "פקק כבד" else "Heavy traffic"
        Flow.SLOW -> if (he) "תנועה איטית" else "Slow traffic"; Flow.NORMAL -> if (he) "התנועה זורמת" else "Traffic is moving"
        Flow.UNSURE -> if (he) "אין מספיק נתונים חיים" else "Not enough live data"
    }
    fun detail(t: Traffic, he: Boolean): String? = if (t.flow == Flow.CLOSED || t.flow == Flow.UNSURE) null else
        (if (he) "${t.kmh} קמ\"ש. כשהכביש פנוי: ${t.clear} קמ\"ש." else "${t.kmh} km/h. When the road is clear: ${t.clear} km/h.") +
            (t.before?.let { b -> if (t.asBefore) (if (he) " דומה למצב לפני ההפגנה ($b קמ\"ש)." else " About the same as before the protest ($b km/h).") else if (he) " לפני ההפגנה: $b קמ\"ש." else " Before the protest: $b km/h." } ?: "")
}

@Composable private fun Flow.tone() = LocalPalette.current.let { when (this) { Flow.CLOSED, Flow.JAM -> it.live; Flow.SLOW -> it.unclear; Flow.NORMAL -> it.good; Flow.UNSURE -> it.ended } }

/** On cards: only what was measured. */
@Composable
fun TrafficBadge(e: ProtestEvent, now: Instant) {
    val f = trafficAt(e, now)?.t?.flow ?: return
    if (f != Flow.UNSURE) Badge(R.drawable.ic_road, TrafficWords.title(f, LocalHe.current), f.tone())
}

@Composable
fun TrafficPanel(r: RoadNow, now: Instant, modifier: Modifier) {
    val he = LocalHe.current; val tone = r.t.flow.tone(); val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Panel(modifier, spacing = 10.dp) {
        Row(Modifier.semantics(true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(MaterialTheme.shapes.small).background(tone.tint), Alignment.Center) { Glyph(R.drawable.ic_road, null, 26.dp, tone.ink) }
            Column(Modifier.weight(1f)) {
                Text(t("Traffic now", "התנועה עכשיו"), color = soft, style = MaterialTheme.typography.labelMedium)
                Text(TrafficWords.title(r.t.flow, he), style = MaterialTheme.typography.titleMedium)
                TrafficWords.detail(r.t, he)?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        Text((if (he) "הכביש הראשי ליד המיקום המשוער, נמדד " else "Main road near the approximate position, measured ") + Words.ago(r.at, now, he) + t(". Slow traffic can have other causes. Data: TomTom.", ". לתנועה איטית יכולות להיות סיבות אחרות. נתונים: TomTom."), color = soft, style = MaterialTheme.typography.bodySmall)
    }
}
