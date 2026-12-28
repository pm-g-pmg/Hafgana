package il.hafgana.engine

import java.time.Instant
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Protests that may be on the way. The route itself is not known here, so everything beside the straight line counts:
 * better one too many than a blocked road left out.
 */
object Trip {
    private const val SOON = 2 * ProtestEvent.HOUR

    /** Live ones and those starting within two hours, in the order in which a driver would meet them. */
    fun onTheWay(events: List<ProtestEvent>, from: Here, to: Place, now: Instant): List<ProtestEvent> {
        val kx = 111.32 * cos(Math.toRadians((from.lat + to.lat) / 2)); val ky = 110.574
        val dx = (to.lon - from.lon) * kx; val dy = (to.lat - from.lat) * ky; val length = hypot(dx, dy)
        val beside = (length * 0.12).coerceIn(2.0, 7.0)
        return events.mapNotNull { e ->
            val p = Places[e.placeId]?.takeIf { it.id != Places.NATIONWIDE } ?: return@mapNotNull null
            val due = when (e.status(now)) { Status.LIVE -> true; Status.UPCOMING -> e.start?.let { it.toEpochMilli() - now.toEpochMilli() <= SOON } == true; else -> false }
            if (!due) return@mapNotNull null
            val x = (p.lon - from.lon) * kx; val y = (p.lat - from.lat) * ky
            val along = if (length == 0.0) 0.0 else ((x * dx + y * dy) / (length * length)).coerceIn(0.0, 1.0)
            if (hypot(x - along * dx, y - along * dy) <= beside) e to along else null
        }.sortedBy { it.second }.map { it.first }
    }
}
