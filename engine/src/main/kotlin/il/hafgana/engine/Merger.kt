package il.hafgana.engine

import java.time.Instant
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** Joins reports of the same gathering. The id of the oldest entry is kept so that the user is notified once. */
object Merger {
    private fun day(e: ProtestEvent) = e.date ?: Instant.ofEpochMilli(e.lastReport).atZone(ISRAEL).toLocalDate().toString()

    private val vague = setOf(Reason.UNKNOWN, Reason.OTHER, Reason.POLICE)
    /** Reporters describe one political protest in different words. */
    private val political = setOf(Reason.ANTI_GOV, Reason.RIGHT)
    private val hostages = setOf(Reason.HOSTAGES, Reason.WAR, Reason.ANTI_GOV)
    private fun compatible(a: Reason, b: Reason) = a == b || a in vague || b in vague || (a in political && b in political) || (a in hostages && b in hostages)

    /** The same place, or a city and a spot inside it. */
    private fun sameArea(a: ProtestEvent, b: ProtestEvent) = a.placeId == b.placeId || a.placeId != null && b.placeId != null && (Places[a.placeId]?.cityId == b.placeId || Places[b.placeId]?.cityId == a.placeId)
    private fun near(a: Long?, b: Long?, hours: Int) = a != null && b != null && abs(a - b) <= hours * ProtestEvent.HOUR
    /** Seen at 22:50 and again at 00:10: one night, not two events. */
    private fun continues(a: ProtestEvent, b: ProtestEvent) = near(a.liveSeen, b.liveSeen, 3) && (a.time == null || b.time == null)
    /** "Route 4 is blocked" and "Geha junction is blocked", both now and both on route 4. */
    private fun sameRoad(a: ProtestEvent, b: ProtestEvent) = (a.placeId == null) != (b.placeId == null) && a.roads.any { it in b.roads } && near(a.liveSeen, b.liveSeen, 3) && compatible(a.reason, b.reason)

    fun same(a: ProtestEvent, b: ProtestEvent): Boolean {
        if (sameRoad(a, b)) return true
        if (!sameArea(a, b) || !compatible(a.reason, b.reason)) return false
        if (a.placeId == null && (a.roads.isNotEmpty() || b.roads.isNotEmpty()) && a.roads.intersect(b.roads.toSet()).isEmpty()) return false
        if (a.date == null || b.date == null) {
            // "לקראת ההפגנה בקפלן" belongs to the dated event of the coming week.
            if (a.placeId == null) return false
            if (a.date == null && b.date == null) return day(a) == day(b)
            val (dated, loose) = if (a.date != null) a to b else b to a
            val posted = Instant.ofEpochMilli(loose.lastReport).atZone(ISRAEL).toLocalDate()
            if (loose.tense == Tense.UNKNOWN) return dated.localDate == posted
            return loose.tense == Tense.FUTURE && dated.localDate!! in posted..posted.plusDays(7)
        }
        if (day(a) != day(b)) return continues(a, b)
        return a.time == null || b.time == null || abs(ChronoUnit.MINUTES.between(LocalTime.parse(a.time), LocalTime.parse(b.time))) <= 150
    }

    /** Where a report may have gone earlier, even if the event has moved on since (so that hours no longer decide). */
    private fun known(o: ProtestEvent, e: ProtestEvent) = (o.date == e.date || o.date == null || e.date == null) && (sameArea(o, e) || (o.placeId == null || e.placeId == null) && o.roads.any { it in e.roads })

    /** [old] was seen first. */
    fun join(old: ProtestEvent, new: ProtestEvent): ProtestEvent {
        val newer = if (new.lastReport >= old.lastReport) new else old
        val older = if (newer === new) old else new
        val stated = listOf(newer, older).firstOrNull { it.legal != Legal.NOT_STATED && it.legal != Legal.USUALLY_EXEMPT }
            ?: listOf(newer, older).firstOrNull { it.legal != Legal.NOT_STATED } ?: newer
        val timed = listOf(newer, older).firstOrNull { it.time != null }
        // The more exact place wins; a night that goes on keeps the day on which it began.
        val exact = listOf(old, new).firstOrNull { it.placeId != null && Places[it.placeId]?.cityId != null }?.placeId ?: old.placeId ?: new.placeId
        val began = if (old.date != null && new.date != null && continues(old, new)) minOf(old.date, new.date) else null
        return old.copy(
            placeId = exact, date = timed?.date ?: began ?: newer.date ?: older.date, time = timed?.time, endTime = timed?.endTime,
            types = (old.types + new.types).distinct().sortedBy { it.ordinal },
            reason = listOf(old.reason, new.reason).firstOrNull { it != Reason.UNKNOWN } ?: Reason.UNKNOWN,
            organizers = (old.organizers + new.organizers).distinct(),
            legal = stated.legal, legalEvidence = stated.legalEvidence, roads = (old.roads + new.roads).distinct(),
            tense = if (newer.tense != Tense.UNKNOWN) newer.tense else older.tense,
            liveSeen = listOfNotNull(old.liveSeen, new.liveSeen).maxOrNull(), endedSeen = listOfNotNull(old.endedSeen, new.endedSeen).maxOrNull(),
            // Only a concrete new announcement revives a cancelled event; talk about it does not.
            cancelled = newer.cancelled || (older.cancelled && newer.time == null && newer.tense != Tense.NOW),
            sources = (old.sources + new.sources).distinctBy { it.outlet to it.url }.sortedByDescending { it.published }.take(30),
            firstSeen = minOf(old.firstSeen, new.firstSeen),
        )
    }

    fun merge(existing: List<ProtestEvent>, fresh: List<ProtestEvent>, now: Instant): List<ProtestEvent> {
        val out = existing.toMutableList()
        // Dated reports first, then those that can start an entry of their own, so that the order of the feeds does not matter.
        for (e in fresh.sortedBy { if (it.date != null) 0 else if (it.tense == Tense.UNKNOWN) 1 else 2 }) {
            // A report already stored for this place adds nothing on a later scan.
            if (out.any { o -> (known(o, e) || same(o, e)) && o.sources.any { s -> s.url == e.sources[0].url && s.outlet == e.sources[0].outlet } }) continue
            // "Ahead of the rally in Tel Aviv" says nothing about which of two evenings is meant.
            if (e.date == null && out.filter { it.date != null && same(it, e) }.distinctBy { it.date }.size > 1) continue
            val i = out.indexOfFirst { it.placeId == e.placeId && same(it, e) }.let { exact ->
                // A report about the whole city, or only about the road, joins a spot only if there is no doubt which one.
                if (exact >= 0) exact else out.indices.filter { same(out[it], e) }.singleOrNull() ?: -1
            }
            // An undated report stands alone only if it names a place and is not about the past; its time is shown as unclear.
            // A plan needs an hour as well ("tomorrow at 19:00", written at one in the night, when "tomorrow" can be either day).
            if (i < 0) { if (e.date == null) { if ((e.tense == Tense.UNKNOWN || e.tense == Tense.FUTURE && e.time != null) && e.placeId != null && e.placeId != Places.NATIONWIDE) out += e } else if (e.placeId != null || e.roads.isNotEmpty() || e.time != null || e.tense == Tense.FUTURE) out += e } else out[i] = join(out[i], e)
        }
        val cutoff = now.toEpochMilli() - 3 * 24 * ProtestEvent.HOUR
        return out.distinctBy { it.id }.filter { it.lastReport > cutoff || (it.start?.isAfter(now) ?: false) || (it.localDate?.let { d -> d >= now.atZone(ISRAEL).toLocalDate() } ?: false) }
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
