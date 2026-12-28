package il.hafgana.app.ui

import androidx.compose.runtime.saveable.listSaver
import il.hafgana.app.Labels
import il.hafgana.engine.*
import java.time.Instant
import java.time.LocalDate

/** What the user narrowed the list to. An empty set means "any". */
data class Filters(
    val types: Set<EventType> = emptySet(), val reasons: Set<Reason> = emptySet(), val legals: Set<Legal> = emptySet(),
    val min: Confidence = Confidence.LOW, val nearby: Boolean = false, val ended: Boolean = false,
) {
    val count get() = types.size + reasons.size + legals.size + (if (min != Confidence.LOW) 1 else 0) + (if (nearby) 1 else 0) + if (ended) 1 else 0

    fun matches(e: ProtestEvent, here: Here?, radiusKm: Int) =
        (types.isEmpty() || e.types.any { it in types }) && (reasons.isEmpty() || e.reason in reasons) && (legals.isEmpty() || e.legal in legals) &&
            e.confidence >= min && (!nearby || here == null || (Ranker.distance(e, here) ?: Double.MAX_VALUE) <= radiusKm)

    companion object {
        val Saver = listSaver<Filters, String>(
            save = { f -> listOf(f.types.joinToString(","), f.reasons.joinToString(","), f.legals.joinToString(","), f.min.name, "${f.nearby}", "${f.ended}") },
            restore = { l ->
                fun names(i: Int) = l[i].split(",").filter { it.isNotEmpty() }
                Filters(names(0).map(EventType::valueOf).toSet(), names(1).map(Reason::valueOf).toSet(), names(2).map(Legal::valueOf).toSet(), Confidence.valueOf(l[3]), l[4].toBoolean(), l[5].toBoolean())
            })
    }
}

internal object Search {
    private fun words(s: String) = Text.normalize(s).lowercase().split(' ', ',', '/', '-').filter { it.isNotEmpty() }

    /** Every typed word has to begin a word of the place, its city, the organiser, a road, the type or the reason; both languages count. */
    fun matches(e: ProtestEvent, query: String): Boolean {
        val asked = words(query); if (asked.isEmpty()) return true
        val p = Places[e.placeId]; val city = Places[p?.cityId]
        val hay = words((listOfNotNull(p, city).flatMap { it.names + it.en } + e.organizers + e.roads + e.types.flatMap { listOf(it.en, it.he) } + listOf(e.reason.en, e.reason.he, Labels.place(e, false), Labels.place(e, true))).joinToString(" "))
        return asked.all { a -> hay.any { it.startsWith(a) || (it.length > 2 && it.drop(1).startsWith(a) && it[0] in "בלמהוכש") } }
    }
}

enum class Section { LIVE, TODAY, DATED, NO_DATE, UNCLEAR, ENDED, FLAT }

/** One line of the lazily built list. */
sealed interface Row {
    val key: String
    data class Head(val section: Section, val date: LocalDate?, val count: Int) : Row { override val key get() = "h-$section-$date" }
    data class One(val event: ProtestEvent) : Row { override val key get() = event.id }
    /** Many places, same hour, same cause: shown as one block so that a list of 50 junctions stays readable. */
    data class Group(val id: String, val events: List<ProtestEvent>, val open: Boolean) : Row { override val key get() = "g-$id" }
    data class Member(val group: String, val event: ProtestEvent, val last: Boolean) : Row { override val key get() = "m-${event.id}" }
}

object EventList {
    const val GROUP_FROM = 5
    const val PREVIEW = 3
    private val sectioned = setOf(Sort.SMART, Sort.LIVE, Sort.SOONEST)

    fun section(e: ProtestEvent, now: Instant): Pair<Section, LocalDate?> {
        val today = now.atZone(ISRAEL).toLocalDate(); val d = e.localDate
        return when (e.status(now)) {
            Status.LIVE -> Section.LIVE to null
            Status.UPCOMING -> if (d == null) Section.NO_DATE to null else if (d <= today) Section.TODAY to null else Section.DATED to d
            Status.UNKNOWN -> Section.UNCLEAR to null
            Status.ENDED, Status.CANCELLED -> Section.ENDED to null
        }
    }

    /** In the smart order, live events within the chosen distance where the road was measured as jammed or closed come first. */
    fun jamsFirst(sorted: List<ProtestEvent>, sort: Sort, now: Instant, here: Here?, radiusKm: Int, held: Set<String>): List<ProtestEvent> {
        if (sort != Sort.SMART || held.isEmpty()) return sorted
        val (first, rest) = sorted.partition { it.placeId in held && it.status(now) == Status.LIVE && (Ranker.distance(it, here) ?: 0.0) <= radiusKm }
        return first + rest
    }

    private fun groupKey(e: ProtestEvent, now: Instant) = "${e.status(now)}|${e.date}|${e.time}|${e.reason}|${e.types.first()}"

    /** [sorted] is already in the chosen order, which is kept inside every section and group. */
    fun rows(sorted: List<ProtestEvent>, sort: Sort, now: Instant, open: Set<String> = emptySet(), group: Boolean = true): List<Row> {
        if (sorted.isEmpty()) return emptyList()
        if (sort !in sectioned) return listOf(Row.Head(Section.FLAT, null, sorted.size)) + sorted.map { Row.One(it) }
        val out = ArrayList<Row>(sorted.size + 8)
        for ((s, list) in sorted.groupBy { section(it, now) }.toList().sortedWith(compareBy({ it.first.first }, { it.first.second }))) {
            out += Row.Head(s.first, s.second, list.size)
            val groups = list.groupBy { groupKey(it, now) }; val done = HashSet<String>()
            for (e in list) {
                val k = groupKey(e, now); val g = groups.getValue(k)
                if (!group || g.size < GROUP_FROM) out += Row.One(e)
                else if (done.add(k)) {
                    out += Row.Group(k, g, k in open)
                    if (k in open) g.forEachIndexed { i, x -> out += Row.Member(k, x, i == g.lastIndex) }
                }
            }
        }
        return out
    }
}
