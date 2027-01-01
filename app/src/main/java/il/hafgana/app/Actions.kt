package il.hafgana.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.widget.Toast
import il.hafgana.engine.*
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneOffset

object Actions {
    fun share(c: Context, e: ProtestEvent, he: Boolean) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title(e, he)).putExtra(Intent.EXTRA_TEXT, text(e, he))
        start(c, Intent.createChooser(send, if (he) "שיתוף" else "Share"), he)
    }

    fun calendar(c: Context, e: ProtestEvent, he: Boolean) { start(c, calendarIntent(e, he), he) }

    /** Opens a link that came from outside. Anything but a web address is refused, so a feed cannot start other apps or read files. */
    fun open(c: Context, url: String, he: Boolean): Boolean = isWeb(url) && start(c, Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE), he)

    /** Shown under Settings > About. Google Play requires contact details inside the app; it refused 2.1 for having none. Never remove. */
    const val CONTACT = "peretz5gutmann@gmail.com"
    fun contact(c: Context, he: Boolean) = start(c, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT")), he)

    /** Google Play asks for a way to report what users contributed. */
    fun wrongAnswer(c: Context, e: ProtestEvent, he: Boolean) = start(c, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$CONTACT?subject=" + Uri.encode((if (he) "תשובה שגויה: " else "Wrong answer: ") + Labels.place(e, he)))), he)

    fun isWeb(url: String): Boolean = Uri.parse(url).let { (it.scheme.equals("https", true) || it.scheme.equals("http", true)) && !it.host.isNullOrEmpty() }

    /** The newest report that has a public link. */
    fun link(e: ProtestEvent): String? = e.sources.firstOrNull { isWeb(it.url) }?.url

    fun text(e: ProtestEvent, he: Boolean, now: Instant = Instant.now()): String {
        fun line(en: String, h: String, v: String?) = v?.takeIf { it.isNotBlank() }?.let { "${if (he) h else en}: $it" }
        val status = e.status(now)
        // A shared text is read later, so the date is always written out.
        val time = listOfNotNull(e.localDate?.let { "%02d.%02d.%d".format(java.util.Locale.US, it.dayOfMonth, it.monthValue, it.year) } ?: (if (he) "תאריך לא ברור," else "date unclear,").takeIf { e.time != null }, e.time?.let { it + (e.endTime?.let { x -> "–$x" } ?: "") } ?: if (he) "שעה לא צוינה" else "time not stated").joinToString(" ")
        val p = Places[e.placeId]
        return listOfNotNull(
            title(e, he),
            line("When", "מתי", "$time (${if (he) status.he else status.en})"),
            line("Where", "איפה", Labels.place(e, he)),
            line("Roads", "כבישים", e.roads.joinToString(", ")),
            line("Reason", "סיבה", if (he) e.reason.he else e.reason.en),
            line("Legal status, as reported", "מעמד חוקי, לפי הדיווחים", if (he) e.legal.he else e.legal.en),
            line("Source", "מקור", link(e)),
            line("Map", "מפה", p?.let { "https://www.google.com/maps/search/?api=1&query=${it.lat},${it.lon}" }),
            if (he) "זוהה אוטומטית על ידי רדאר הפגנות. בדקו במקור." else "Detected automatically by Hafgana Radar. Check the source.",
        ).joinToString("\n")
    }

    private fun title(e: ProtestEvent, he: Boolean) = "${Labels.type(e, he)} · ${Labels.place(e, he)}"

    /** Opens the calendar's own "new event" screen; nothing is saved without the user, so no permission is needed. */
    fun calendarIntent(e: ProtestEvent, he: Boolean, now: Instant = Instant.now()): Intent {
        val i = Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title(e, he)).putExtra(CalendarContract.Events.DESCRIPTION, text(e, he, now))
            .putExtra(CalendarContract.Events.EVENT_LOCATION, Labels.place(e, he)).putExtra(CalendarContract.Events.AVAILABILITY, CalendarContract.Events.AVAILABILITY_FREE)
        val start = e.start
        if (start == null) {
            // Calendars expect whole days as midnight UTC.
            val d = (e.localDate ?: now.atZone(ISRAEL).toLocalDate()).atStartOfDay(ZoneOffset.UTC).toInstant()
            return i.putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, d.toEpochMilli()).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, d.plusSeconds(86_400).toEpochMilli())
        }
        val end = e.endTime?.let { x -> e.localDate!!.atTime(LocalTime.parse(x)).let { if (it <= e.localDate!!.atTime(LocalTime.parse(e.time))) it.plusDays(1) else it }.atZone(ISRAEL).toInstant() } ?: start.plusSeconds(2 * 3600)
        return i.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start.toEpochMilli()).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end.toEpochMilli())
    }

    private fun start(c: Context, i: Intent, he: Boolean): Boolean = try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: RuntimeException) {
        // No app for it, or an app that refuses outside calls.
        if (e !is ActivityNotFoundException && e !is SecurityException) throw e
        Toast.makeText(c, if (he) "לא נמצאה אפליקציה מתאימה" else "No app found for this", Toast.LENGTH_SHORT).show(); false
    }
}
