package il.hafgana.server

import il.hafgana.app.*

/**
 * Answers of people at a protest to "Is it still there?". Only for protests on the server's own list that are on now, at a junction, square or site.
 * They are an addition: they never end a protest, never start one and never wake a phone. Everything is in memory only and forgotten after [KEEP].
 */
class Crowd(private val gate: Gate, private val enabled: Boolean = true, private val clock: () -> Long = System::currentTimeMillis) {
    sealed interface Result { data class Taken(val now: Answers) : Result; data object Bad : Result; data object NotLive : Result; data object TooMany : Result; data object Refused : Result; data object Off : Result }
    private class Said(val there: Boolean, val at: Long)
    private class Caller(val since: Long) { var all = 0; var refused = 0 }
    private val said = HashMap<String, HashMap<String, Said>>()
    private val callers = HashMap<String, Caller>()
    val on get() = enabled && gate.project > 0

    @Synchronized private fun forget() {
        val t = clock()
        said.values.forEach { m -> m.values.removeIf { t - it.at >= KEEP } }; said.values.removeIf { it.isEmpty() }
        callers.values.removeIf { t - it.since >= HOUR }
    }
    @Synchronized private fun count(place: String): Answers? = said[place]?.values?.takeIf { it.isNotEmpty() }?.let { v -> Answers(v.count { it.there }, v.count { !it.there }, ((clock() - v.maxOf { it.at }) / 1000).coerceAtLeast(0)) }

    @Synchronized fun list(live: Set<String>): AnswerList { forget(); return if (!on) AnswerList() else AnswerList(true, gate.project, said.keys.filter { it in live }.mapNotNull { p -> count(p)?.let { p to it } }.toMap()) }

    /** [who]: the internet address, only to slow down a single caller. Many phones of one mobile network share one, so the limit for real answers is wide. */
    fun answer(p: AnswerPost, live: Set<String>, who: String): Result {
        if (!on) return Result.Off
        if (!PHONE.matches(p.phone) || p.token.length !in 1..MAX_TOKEN || p.place.length > 60) return Result.Bad
        if (p.place !in live) return Result.NotLive
        val caller = synchronized(this) {
            forget(); if (callers.size >= 20_000 && who !in callers) return Result.TooMany
            callers.getOrPut(who) { Caller(clock()) }.also { if (it.all >= 300 || it.refused >= 20) return Result.TooMany; it.all++ }
        }
        when (gate.check(p.token, p.hash)) {
            Gate.Verdict.REFUSED -> { synchronized(this) { caller.refused++ }; return Result.Refused }
            Gate.Verdict.UNKNOWN -> return Result.Off
            Gate.Verdict.REAL -> {}
        }
        return synchronized(this) {
            val m = said.getOrPut(p.place) { HashMap() }
            if (m.size >= 5_000 && p.phone !in m) return Result.TooMany
            m[p.phone] = Said(p.there, clock()); Result.Taken(count(p.place)!!)
        }
    }
    @Synchronized fun summary(): String { forget(); return "user answers: ${if (!enabled) "switched off" else if (on) "on" else "off"}; ${said.values.sumOf { it.size }} at ${said.size} places in the last 45 minutes. ${gate.summary()}" }

    companion object { const val KEEP = 45 * 60_000L; const val MAX_TOKEN = 20_000; private const val HOUR = 3_600_000L; private val PHONE = Regex("[0-9a-f]{32}") }
}
