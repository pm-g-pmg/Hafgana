package il.hafgana.engine

import java.io.File
import java.time.Instant
import java.time.LocalTime
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Measures the engine against hand-labelled posts (engine/src/test/resources/eval.tsv, format described there).
 * HAFGANA_EVAL_FULL can name a local file of the same format with the complete posts; HAFGANA_EVAL_OUT a report to write.
 */
class EvalTest {
    private class Want(val ids: Set<String?>, val date: String?, val time: Set<String>?, val optional: Boolean)
    private class Item(val n: String, val split: String, val post: Post, val status: String, val wants: List<Want>, val open: Boolean, val type: String, val reason: Set<String>?, val legal: Set<String>, val roads: Set<String>)
    private class Score(var hit: Int = 0, var all: Int = 0) {
        fun add(ok: Boolean) { all++; if (ok) hit++ }
        val rate get() = if (all == 0) 1.0 else hit.toDouble() / all
        override fun toString() = "${(rate * 1000).roundToInt() / 10.0}% ($hit/$all)"
    }

    private fun load(f: String): List<Item> = f.lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { l ->
        val c = l.split('\t')
        val date = c.getOrElse(7) { "?" }; val time = c.getOrElse(8) { "?" }
        val places = c.getOrElse(6) { "-" }.split(',')
        val wants = places.filter { it != "..." }.map { p ->
            val m = Regex("^(~?)([^@]*?)(?:/(20\\d\\d-\\d\\d-\\d\\d))?(?:@(\\d\\d:\\d\\d))?$").matchEntire(p)!!.groupValues
            // "?name" is a place by name: it is only expected once the gazetteer knows it.
            val ids = m[2].split('/').map { a -> if (a == "-") null else if (a.startsWith("?")) Places.find("ב" + a.drop(1)).maxByOrNull { it.range.count() }?.place?.id else a }.toSet()
            Want(ids, m[3].ifEmpty { date }.takeIf { it != "?" }, m[4].ifEmpty { time }.takeIf { it != "?" }?.split('/')?.toSet(), m[1].isNotEmpty())
        }
        Item(c[0], c[1], Post(c[2], Category.valueOf(c[3]), "https://e.x/${c[0]}", c[12].replace("⏎", "\n"), Instant.parse(c[4])), c[5], wants, "..." in places,
            c[9], c[10].takeIf { it != "?" }?.split('/')?.toSet(), c[11].split('/').map { if (it == "-") "NOT_STATED" else it }.toSet(), c.getOrElse(13) { "" }.split(',').filter { it.isNotBlank() }.toSet())
    }.toList()

    private val codes = mapOf('D' to EventType.DEMONSTRATION, 'B' to EventType.ROAD_BLOCK, 'M' to EventType.MARCH, 'R' to EventType.RALLY, 'V' to EventType.VIGIL,
        'P' to EventType.PRAYER, 'S' to EventType.STRIKE, 'K' to EventType.CONVOY, 'X' to EventType.CLASHES)

    private class Result(val s: Map<String, Score>, val errors: List<String>)

    private fun run(items: List<Item>): Result {
        val s = linkedMapOf<String, Score>(); val err = mutableListOf<String>()
        fun score(k: String, ok: Boolean, i: Item, why: () -> String) { s.getOrPut(k) { Score() }.add(ok); if (!ok) err += "$k #${i.n} [${i.status}] ${why()} :: ${i.post.text.replace('\n', '⏎').take(230)}" }
        for (i in items) {
            val now = i.post.published.plusSeconds(60)
            val all = Merger.merge(emptyList(), Extractor.extract(i.post), now)
            val alerts = all.filter { it.status(now) == Status.LIVE || it.status(now) == Status.UPCOMING }
            val known = i.wants.flatMap { it.ids }.toSet()
            val none = i.status == "X" || i.status == "P" || i.status == "C"
            if (none) score("quiet when nothing is on (no visible event)", all.none { it.status(now) < Status.ENDED }, i) { "${all.map { it.placeId to it.status(now) }}" }
            if (i.status != "K" && alerts.isNotEmpty()) score("alert precision, posts", !none, i) { "${alerts.map { it.placeId }}" }
            if (!none && i.status != "K") score("alert recall, posts", alerts.isNotEmpty(), i) { "${all.map { it.placeId to it.status(now) }}" }
            for (e in alerts) if (i.status != "K" || e.placeId != null) if (!i.open || e.placeId in known)
                score("alert precision, events with place", !none && (e.placeId in known || e.placeId == null), i) { "${e.placeId}" }
            if (none) continue
            for (w in i.wants) {
                val e = (if (i.status == "K") all else alerts).filter { it.placeId in w.ids }.let { l -> l.firstOrNull { it.date == w.date } ?: l.firstOrNull() }
                if (!w.optional && i.status != "K") score("place recall", e != null, i) { "${w.ids} got ${all.map { it.placeId to it.status(now) }}" }
                if (e == null) continue
                if (w.date != null) score("date", w.date == "-" && e.date == null || e.date == w.date || (e.date == null && i.status == "K"), i) { "${e.placeId} ${e.date} want ${w.date}" }
                if (w.time != null) {
                    score("time", (e.time ?: "-") in w.time, i) { "${e.placeId} ${e.time} want ${w.time}" }
                    if (e.time != null) score("stated hour is right (none invented)", e.time in w.time, i) { "${e.placeId} ${e.time} want ${w.time}" }
                }
                if (i.type != "?") {
                    val must = i.type.filter { it.isUpperCase() }.map { codes[it]!! }; val may = i.type.map { codes[it.uppercaseChar()]!! } + EventType.DEMONSTRATION
                    score("type", e.types.containsAll(must) && may.containsAll(e.types), i) { "${e.placeId} ${e.types} want ${i.type}" }
                }
                if (i.reason != null) score("reason", e.reason.name in i.reason, i) { "${e.placeId} ${e.reason} want ${i.reason}" }
                if (i.reason != null && e.reason != Reason.UNKNOWN) score("stated reason is right", e.reason.name in i.reason, i) { "${e.placeId} ${e.reason} want ${i.reason}" }
                score("legal", (if (e.legal == Legal.USUALLY_EXEMPT) "NOT_STATED" else e.legal.name) in i.legal, i) { "${e.placeId} ${e.legal} (${e.legalEvidence}) want ${i.legal}" }
                if (i.roads.isNotEmpty()) score("roads", e.roads.containsAll(i.roads), i) { "${e.roads} want ${i.roads}" }
                if (i.status == "L" || i.status == "U") score("live or upcoming", (e.status(now) == Status.LIVE) == (i.status == "L"), i) { "${e.placeId} ${e.status(now)}" }
            }
        }
        return Result(s, err)
    }

    @Test fun labelled() {
        val full = System.getenv("HAFGANA_EVAL_FULL")
        val items = load(if (full != null) File(full).readText() else Places.resource("eval.tsv"))
        val report = StringBuilder()
        val splits = listOf("dev", "held").associateWith { k -> run(items.filter { it.split == k }) }
        for ((k, r) in splits) { report.appendLine("== $k, ${items.count { it.split == k }} posts"); r.s.forEach { (n, v) -> report.appendLine("  ${n.padEnd(46)} $v") } }
        println(report)
        System.getenv("HAFGANA_EVAL_OUT")?.let { File(it).writeText(report.toString() + splits["dev"]!!.errors.joinToString("\n") + if (System.getenv("HAFGANA_EVAL_SHOW_HELD") != null) "\n---- held\n" + splits["held"]!!.errors.joinToString("\n") else "") }
        if (full != null) return
        // Slightly below what was measured; false alarms have the tightest limits.
        val floor = mapOf(
            "alert precision, posts" to 0.98, "alert precision, events with place" to 0.90, "quiet when nothing is on (no visible event)" to 0.97, "live or upcoming" to 0.97,
            "stated hour is right (none invented)" to 1.0, "legal" to 1.0, "alert recall, posts" to 0.82, "place recall" to 0.70, "date" to 0.97, "time" to 0.97, "type" to 0.93, "reason" to 0.88,
            "stated reason is right" to 0.97, "roads" to 1.0,
        )
        for ((k, r) in splits) for ((n, min) in floor) assertTrue(r.s.getValue(n).rate >= min, "$k: $n fell to ${r.s[n]}, needs $min\n" + r.errors.filter { it.startsWith(n) }.joinToString("\n"))
    }

    /** Reading the same posts again must change nothing, and must stay cheap enough for a phone. */
    @Test fun readingTwiceChangesNothing() {
        val posts = load(Places.resource("eval.tsv")).filter { it.post.published >= Instant.parse("2026-12-20T00:00:00Z") }.map { it.post }
        val now = Instant.parse("2026-12-23T22:00:00Z"); val start = System.nanoTime()
        val events = posts.flatMap(Extractor::extract)
        val once = Merger.merge(emptyList(), events, now)
        assertTrue((System.nanoTime() - start) / 1_000_000 < 5_000)
        assertEquals(once, Merger.merge(once, events, now))
    }
}
