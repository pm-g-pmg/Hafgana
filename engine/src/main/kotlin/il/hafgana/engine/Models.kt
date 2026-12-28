package il.hafgana.engine

import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

val ISRAEL: ZoneId = ZoneId.of("Asia/Jerusalem")

enum class EventType(val en: String, val he: String) {
    ROAD_BLOCK("Road block", "חסימת כביש"), PRAYER("Prayer rally", "עצרת תפילה"), STRIKE("Strike", "שביתה"),
    CONVOY("Convoy", "שיירה"), MARCH("March", "תהלוכה"), VIGIL("Vigil", "משמרת מחאה"),
    RALLY("Rally", "עצרת"), DEMONSTRATION("Demonstration", "הפגנה"), CLASHES("Clashes", "עימותים"),
}

enum class Reason(val en: String, val he: String) {
    DRAFT("Draft law & arrests", "גיוס ומעצרי בני ישיבות"), HOSTAGES("Hostages", "חטופים"),
    ANTI_GOV("Against the government", "נגד הממשלה"), RIGHT("Right wing / against the courts", "מחאת ימין / נגד מערכת המשפט"),
    ARAB_CRIME("Crime in Arab society", "פשיעה בחברה הערבית"), WAR("War & security", "מלחמה וביטחון"),
    SETTLEMENT("Settlement & evictions", "התיישבות ופינויים"), LABOUR("Pay, jobs & cost of living", "שכר, עבודה ויוקר המחיה"),
    RELIGION("Religion & Shabbat", "דת ושבת"), POLICE("Police conduct", "התנהלות המשטרה"),
    OTHER("Other", "אחר"), UNKNOWN("Not stated", "לא צוין"),
}

enum class Legal(val en: String, val he: String) {
    DECLARED_ILLEGAL("Declared illegal by police", "הוכרזה בלתי חוקית"), UNLICENSED("Reported without a licence", "דווח: ללא אישור"),
    LICENSED("Reported licensed / coordinated", "דווח: באישור או בתיאום"), USUALLY_EXEMPT("Vigil: licence usually not needed", "משמרת: לרוב לא נדרש רישיון"),
    NOT_STATED("Licence not stated", "אישור: לא צוין"),
}

enum class Tense { FUTURE, NOW, PAST, UNKNOWN }
enum class Status(val en: String, val he: String) {
    LIVE("Live now", "מתקיימת עכשיו"), UPCOMING("Upcoming", "צפויה"), UNKNOWN("Time unclear", "מועד לא ברור"),
    ENDED("Ended", "הסתיימה"), CANCELLED("Cancelled", "בוטלה"),
}
enum class Confidence(val en: String, val he: String) { LOW("Single report", "דיווח יחיד"), MEDIUM("Likely", "סביר"), HIGH("Confirmed by several / official", "מאומת") }
enum class Category { NEWS, HAREDI, LOCAL, POLICE, TRAFFIC, ACTIVIST, ARAB, X }

/** One item as published by a source, before any interpretation. */
data class Post(
    val outlet: String, val category: Category, val url: String, val text: String, val published: Instant,
)

@Serializable
data class SourceRef(val outlet: String, val category: Category, val url: String, val snippet: String, val published: Long)

@Serializable
data class ProtestEvent(
    val id: String,
    val placeId: String?,
    /** ISO local date in Israel, if one could be determined. */
    val date: String?,
    /** HH:mm, only when a source stated it. */
    val time: String?,
    val endTime: String?,
    val types: List<EventType>,
    val reason: Reason,
    val organizers: List<String>,
    val legal: Legal,
    /** The words that led to [legal], so that the user can judge. */
    val legalEvidence: String?,
    val roads: List<String>,
    val tense: Tense,
    /** Last time a source described it as happening now (epoch ms). */
    val liveSeen: Long?,
    val endedSeen: Long?,
    val cancelled: Boolean,
    val sources: List<SourceRef>,
    val firstSeen: Long,
) {
    /** False for an entry that would make every screen that shows it fail, such as one from a damaged file. */
    fun sound(): Boolean = id.length in 1..100 && types.isNotEmpty() && sources.isNotEmpty() && runCatching { localDate; time?.let(LocalTime::parse); endTime?.let(LocalTime::parse) }.isSuccess
    val localDate: LocalDate? get() = date?.let(LocalDate::parse)
    val start: Instant? get() = if (date != null && time != null) localDate!!.atTime(LocalTime.parse(time)).atZone(ISRAEL).toInstant() else null
    val lastReport: Long get() = sources.maxOf { it.published }

    /** Newsrooms that report it in their own words. Chats and X only repeat what others wrote, so together they are at most one voice. */
    val outlets: Int get() = voices.coerceAtLeast(1)

    private fun countVoices(): Int {
        val groups = mutableListOf<Pair<MutableSet<String>, MutableList<Set<String>>>>()
        for (s in sources.filter { it.category != Category.X }) {
            val room = newsroom(s.outlet); val words = s.snippet.split(' ').filter { it.length > 2 }.toSet()
            // The police statement forwarded by five channels is still one statement.
            val g = groups.firstOrNull { (rooms, texts) -> room in rooms || texts.any { copied(it, words) } }
            if (g == null) groups += mutableSetOf(room) to mutableListOf(words) else { g.first += room; g.second += words }
        }
        return groups.size
    }

    val confidence: Confidence get() = when {
        voices >= 3 || sources.any { it.category == Category.POLICE } -> Confidence.HIGH
        voices == 2 || sources.any { it.category == Category.ACTIVIST || it.category == Category.TRAFFIC } -> Confidence.MEDIUM
        else -> Confidence.LOW
    }

    private val voices: Int by lazy { countVoices() }

    fun status(now: Instant): Status {
        if (cancelled) return Status.CANCELLED
        val n = now.toEpochMilli()
        val live = liveSeen
        val ended = endedSeen
        if (ended != null && ended >= (live ?: 0)) return Status.ENDED
        val s = start
        val today = now.atZone(ISRAEL).toLocalDate()
        val length = if (EventType.STRIKE in types) 12 * HOUR else 3 * HOUR
        if (s != null) {
            var end = s.toEpochMilli() + length
            endTime?.let {
                var e = localDate!!.atTime(LocalTime.parse(it)).atZone(ISRAEL).toInstant().toEpochMilli()
                if (e <= s.toEpochMilli()) e += 24 * HOUR
                end = e
            }
            if (live != null) end = maxOf(end, live + 2 * HOUR)
            return if (n < s.toEpochMilli()) Status.UPCOMING else if (n < end) Status.LIVE else Status.ENDED
        }
        if (live != null) return if (n - live < 3 * HOUR) Status.LIVE else Status.ENDED
        val d = localDate
        if (tense == Tense.PAST) return Status.ENDED
        if (d != null) return if (d < today) Status.ENDED else if (d > today || tense == Tense.FUTURE) Status.UPCOMING else Status.UNKNOWN
        return if (n - lastReport > 12 * HOUR) Status.ENDED else Status.UNKNOWN // no day known: shown, but never alerted
    }

    companion object {
        const val HOUR = 3_600_000L
        private val sameNewsroom = mapOf("ynetnews" to "ynet", "N12 reporters" to "mako N12", "Haaretz English" to "Haaretz", "Israel National News" to "Arutz Sheva", "103FM" to "Maariv", "Kaplan protest updates" to "Kaplan Force", "אם תרצו" to "Im Tirtzu")
        private fun copied(a: Set<String>, b: Set<String>): Boolean = minOf(a.size, b.size) >= 9 && a.count { it in b } >= 0.8 * minOf(a.size, b.size)
        /** A site and its own channel are one voice, not two confirmations. */
        fun newsroom(outlet: String) = outlet.removeSuffix(" Telegram").let { sameNewsroom[it] ?: it }
    }
}
