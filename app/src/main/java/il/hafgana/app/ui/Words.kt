package il.hafgana.app.ui

import il.hafgana.engine.*
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

fun EventType.label(he: Boolean) = if (he) this.he else en
fun Reason.label(he: Boolean) = if (he) this.he else en
fun Legal.label(he: Boolean) = if (he) this.he else en
fun Status.label(he: Boolean) = if (he) this.he else en
fun Sort.label(he: Boolean) = if (he) this.he else en
fun Place.label(he: Boolean) = if (he) this.he else en

/** Short enough for a chip; the event page explains what it rests on. */
fun Confidence.short(he: Boolean) = when (this) {
    Confidence.LOW -> if (he) "דיווח יחיד" else "Single report"
    Confidence.MEDIUM -> if (he) "סביר" else "Likely"
    Confidence.HIGH -> if (he) "מאומת" else "Confirmed"
}

internal object Words {
    /** Organisers are stored as "English / Hebrew" where both are known. */
    fun who(e: ProtestEvent, he: Boolean) = e.organizers.joinToString(", ") { it.split(" / ").let { p -> if (he) p.last() else p.first() } }

    fun types(e: ProtestEvent, he: Boolean) = e.types.take(2).joinToString(" + ") { it.label(he) }

    fun span(minutes: Long, he: Boolean): String {
        val h = minutes / 60; val m = minutes % 60
        return when {
            minutes < 60 -> if (he) "$minutes דק'" else "$minutes min"
            h >= 48 -> if (he) "${h / 24} ימים" else "${h / 24} days"
            m == 0L || h >= 10 -> if (he) "$h שע'" else "$h h"
            else -> if (he) "$h:${"%02d".format(Locale.US, m)} שע'" else "$h h $m min"
        }
    }

    /** "in 3 h 20 min", "since 18:40", or when it was last reported. Null when nothing exact is known. */
    fun relative(e: ProtestEvent, now: Instant, he: Boolean): String? {
        val s = e.start
        return when (e.status(now)) {
            // From a day ahead the date says it better.
            Status.UPCOMING -> s?.takeIf { it.toEpochMilli() - now.toEpochMilli() < 24 * ProtestEvent.HOUR }?.let { (it.toEpochMilli() - now.toEpochMilli() + 59_999) / 60_000 }?.let { if (he) "בעוד ${span(it, true)}" else "in ${span(it, false)}" }
            Status.LIVE -> if (s != null && !s.isAfter(now)) (if (he) "מאז ${e.time}" else "since ${e.time}")
                else e.liveSeen?.let { ago(it, now, he) }?.let { if (he) "דווח $it" else "reported $it" }
            else -> null
        }
    }

    /** As [relative], for the narrow first line of a card, where "live now" already stands. */
    fun short(e: ProtestEvent, now: Instant, he: Boolean): String? =
        if (e.status(now) == Status.LIVE && (e.start == null || e.start!!.isAfter(now))) e.liveSeen?.let { ago(it, now, he) } else relative(e, now, he)

    fun ago(at: Long, now: Instant, he: Boolean): String {
        val m = abs(now.toEpochMilli() - at) / 60_000
        return if (m < 1) (if (he) "עכשיו" else "just now") else if (he) "לפני ${span(m, true)}" else "${span(m, false)} ago"
    }

    fun day(d: LocalDate, now: Instant, he: Boolean): String = when (d) {
        now.atZone(ISRAEL).toLocalDate() -> if (he) "היום" else "Today"
        now.atZone(ISRAEL).toLocalDate().plusDays(1) -> if (he) "מחר" else "Tomorrow"
        else -> d.format(DateTimeFormatter.ofPattern(if (he) "EEEE, d בMMMM" else "EEEE d MMMM", if (he) Locale("he") else Locale.ENGLISH))
    }

    fun events(n: Int, he: Boolean) = if (he) (if (n == 1) "אירוע אחד" else "$n אירועים") else if (n == 1) "1 event" else "$n events"
    fun places(n: Int, he: Boolean) = if (he) (if (n == 1) "מקום אחד" else "$n מקומות") else if (n == 1) "1 place" else "$n places"
    fun reports(n: Int, he: Boolean) = if (he) (if (n == 1) "דיווח אחד" else "$n דיווחים") else if (n == 1) "1 report" else "$n reports"
    fun outlets(n: Int, he: Boolean) = if (he) (if (n == 1) "כלי תקשורת אחד" else "$n כלי תקשורת") else if (n == 1) "1 outlet" else "$n outlets"

    /** Turns technical failure texts into something a reader can act on. */
    fun trouble(error: String?, he: Boolean): String {
        val x = error.orEmpty()
        fun p(en: String, h: String) = if (he) h else en
        return when {
            x.startsWith("HTTP 4") -> p("The site refused the request (${x.removePrefix("HTTP ")})", "האתר סירב לבקשה (${x.removePrefix("HTTP ")})")
            x.startsWith("HTTP 5") -> p("The site has a problem (${x.removePrefix("HTTP ")})", "תקלה באתר (${x.removePrefix("HTTP ")})")
            x == "Wrong access code" -> p("Wrong access code", "קוד גישה שגוי")
            x == "Server is starting" -> p("The server is still starting", "השרת עדיין עולה")
            x == "Server has stopped checking" -> p("The server answers but has stopped checking the sources", "השרת עונה, אך הפסיק לבדוק את המקורות")
            x == "Not a Hafgana Radar server" -> p("There is no Hafgana Radar server at this address", "אין שרת של רדאר הפגנות בכתובת זו")
            x == "No readable posts" -> p("Loaded, but held no readable posts", "נטען, אך ללא פוסטים קריאים")
            x.contains("timeout", true) || x.contains("timed out", true) -> p("No answer in time", "לא התקבלה תשובה בזמן")
            x.contains("resolve host", true) || x.contains("Failed to connect", true) || x.contains("ENETUNREACH") -> p("No connection to the site", "אין חיבור לאתר")
            x.startsWith("X rejected") -> p(x, "X דחתה את המפתח"); x == "No X credit left" -> p(x, "נגמר האשראי ב-X"); x == "X rate limit" -> p(x, "חריגה ממגבלת הקצב של X")
            x.isEmpty() -> p("Did not work", "לא הצליח")
            else -> p("Did not work: $x", "לא הצליח: $x")
        }
    }
}

fun Category.label(he: Boolean) = when (this) {
    Category.NEWS -> if (he) "חדשות" else "News"; Category.HAREDI -> if (he) "תקשורת חרדית" else "Haredi media"; Category.LOCAL -> if (he) "מקומון" else "Local news"
    Category.POLICE -> if (he) "משטרה" else "Police"; Category.TRAFFIC -> if (he) "תנועה" else "Traffic"; Category.ACTIVIST -> if (he) "ארגון" else "Activist group"
    Category.ARAB -> if (he) "תקשורת ערבית" else "Arab media"; Category.X -> "X"
}
