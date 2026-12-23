package il.hafgana.engine

import java.time.Instant
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Joins reports of the same gathering. The id of the oldest entry is kept so that the user is notified once. */
object Merger {
    private fun day(e: ProtestEvent) = e.date ?: Instant.ofEpochMilli(e.lastReport).atZone(ISRAEL).toLocalDate().toString()

    fun same(a: ProtestEvent, b: ProtestEvent): Boolean {
        if (a.placeId == null || b.placeId == null) return a.sources.any { s -> b.sources.any { it.url == s.url } } && a.placeId == b.placeId
        if (a.placeId != b.placeId || day(a) != day(b)) return false
        val vague = setOf(Reason.UNKNOWN, Reason.OTHER)
        if (a.reason != b.reason && a.reason !in vague && b.reason !in vague) return false
        if (a.time != null && b.time != null && abs(ChronoUnit.MINUTES.between(LocalTime.parse(a.time), LocalTime.parse(b.time))) > 150) return false
        return true
    }

    /** [old] was seen first. */
    fun join(old: ProtestEvent, new: ProtestEvent): ProtestEvent {
        val newer = if (new.lastReport >= old.lastReport) new else old
        val older = if (newer === new) old else new
        val stated = listOf(newer, older).firstOrNull { it.legal != Legal.NOT_STATED && it.legal != Legal.USUALLY_EXEMPT }
            ?: listOf(newer, older).firstOrNull { it.legal != Legal.NOT_STATED } ?: newer
        val timed = listOf(newer, older).firstOrNull { it.time != null }
        return old.copy(
            date = timed?.date ?: newer.date ?: older.date, time = timed?.time, endTime = timed?.endTime,
            types = (old.types + new.types).distinct().sortedBy { it.ordinal },
            reason = listOf(old.reason, new.reason).firstOrNull { it != Reason.UNKNOWN } ?: Reason.UNKNOWN,
            organizers = (old.organizers + new.organizers).distinct(),
            legal = stated.legal, legalEvidence = stated.legalEvidence, roads = (old.roads + new.roads).distinct(),
            tense = if (newer.tense != Tense.UNKNOWN) newer.tense else older.tense,
            liveSeen = listOfNotNull(old.liveSeen, new.liveSeen).maxOrNull(), endedSeen = listOfNotNull(old.endedSeen, new.endedSeen).maxOrNull(),
            cancelled = newer.cancelled,
            sources = (old.sources + new.sources).distinctBy { it.outlet to it.url }.sortedByDescending { it.published }.take(30),
            firstSeen = minOf(old.firstSeen, new.firstSeen),
        )
    }

    fun merge(existing: List<ProtestEvent>, fresh: List<ProtestEvent>, now: Instant): List<ProtestEvent> {
        val out = existing.toMutableList()
        for (e in fresh) {
            // A report already stored for this place adds nothing on a later scan.
            if (out.any { o -> o.placeId == e.placeId && o.sources.any { s -> s.url == e.sources[0].url && s.outlet == e.sources[0].outlet } }) continue
            val i = out.indexOfFirst { same(it, e) }
            if (i < 0) out += e else out[i] = join(out[i], e)
        }
        val cutoff = now.toEpochMilli() - 3 * 24 * ProtestEvent.HOUR
        return out.filter { it.lastReport > cutoff || (it.start?.isAfter(now) ?: false) || (it.localDate?.let { d -> d >= now.atZone(ISRAEL).toLocalDate() } ?: false) }
    }
}

data class Here(val lat: Double, val lon: Double)
enum class Sort(val en: String, val he: String) {
    SMART("Smart", "חכם"), LIVE("Live now", "עכשיו"), NEAREST("Nearest", "קרוב אליי"), SOONEST("Soonest", "מוקדם"), NEWEST("Newest report", "דיווח אחרון"), CONFIRMED("Most confirmed", "הכי מאומת")
}

object Ranker {
    fun distance(e: ProtestEvent, here: Here?): Double? {
        val p = Places[e.placeId] ?: return null
        return here?.let { Places.distanceKm(it.lat, it.lon, p.lat, p.lon) }
    }

    fun sort(list: List<ProtestEvent>, by: Sort, here: Here?, now: Instant): List<ProtestEvent> {
        val status = compareBy<ProtestEvent> { it.status(now).ordinal }
        val near = compareBy<ProtestEvent> { distance(it, here) ?: Double.MAX_VALUE }
        val soon = compareBy<ProtestEvent> { it.start?.toEpochMilli() ?: it.localDate?.atTime(23, 59)?.atZone(ISRAEL)?.toInstant()?.toEpochMilli() ?: Long.MAX_VALUE }
        val newest = compareByDescending<ProtestEvent> { it.lastReport }
        return list.sortedWith(when (by) {
            // Live ones by distance; the rest by day, then distance, then hour.
            Sort.SMART -> status.thenBy { if (it.status(now) == Status.LIVE) "" else it.date ?: "9999" }.then(near).then(soon)
            Sort.LIVE -> status.then(newest)
            Sort.NEAREST -> compareBy<ProtestEvent> { it.status(now) >= Status.ENDED }.then(near).then(status)
            Sort.SOONEST -> compareBy<ProtestEvent> { it.status(now) >= Status.ENDED }.then(soon).then(near)
            Sort.NEWEST -> newest
            Sort.CONFIRMED -> compareBy<ProtestEvent> { it.status(now) >= Status.ENDED }.thenByDescending { it.confidence }.thenByDescending { it.outlets }
        })
    }

    /** Whether the user should be alerted. Events without a known place never pass a distance limit. */
    fun shouldAlert(e: ProtestEvent, here: Here?, radiusKm: Int?, min: Confidence, now: Instant): Boolean {
        val s = e.status(now)
        if (s != Status.LIVE && s != Status.UPCOMING) return false
        if (e.confidence < min) return false
        if (radiusKm == null || here == null) return true
        return (distance(e, here) ?: return e.placeId == Places.NATIONWIDE) <= radiusKm
    }
}
