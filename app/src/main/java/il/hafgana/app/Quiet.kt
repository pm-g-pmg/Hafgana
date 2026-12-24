package il.hafgana.app

import android.icu.util.HebrewCalendar
import android.icu.util.TimeZone
import il.hafgana.engine.Here
import il.hafgana.engine.ISRAEL
import java.time.*
import java.util.Date
import kotlin.math.*

/** When alerts stay silent: Shabbat and Yom Tov as kept in Israel, and the user's own quiet hours. All in Israel time. */
object Quiet {
    private val JERUSALEM = Here(31.778, 35.235)
    private const val BEFORE = 40L
    private const val AFTER = 45L

    fun active(s: Settings, now: Instant, here: Here?): Boolean = hours(s, now) || s.shabbatQuiet && holy(now, here)

    /** [Settings.quietTo] is the first hour with sound again. Equal hours mean "off". */
    private fun hours(s: Settings, now: Instant): Boolean {
        val a = s.quietFrom ?: return false; val b = s.quietTo ?: return false
        val h = now.atZone(ISRAEL).hour
        return if (a <= b) h in a until b else h >= a || h < b
    }

    /** From 40 minutes before sunset on the eve until 45 minutes after sunset; adjoining days run into one another. */
    fun holy(now: Instant, here: Here?): Boolean {
        val today = now.atZone(ISRAEL).toLocalDate()
        // Someone abroad still gets the times of Israel, where the events are.
        val at = here?.takeIf { it.lat in 29.0..34.0 && it.lon in 34.0..36.5 } ?: JERUSALEM
        return listOf(today, today.plusDays(1)).any { d -> rest(d) && now >= sunset(d.minusDays(1), at).minusSeconds(BEFORE * 60) && now < sunset(d, at).plusSeconds(AFTER * 60) }
    }

    fun rest(d: LocalDate) = d.dayOfWeek == DayOfWeek.SATURDAY || yomTov(d)

    /** The days on which work is forbidden, by the calendar of Israel (one day each, two of Rosh HaShana). */
    fun yomTov(d: LocalDate): Boolean {
        val c = HebrewCalendar(TimeZone.getTimeZone("Asia/Jerusalem")).apply { time = Date.from(d.atTime(12, 0).atZone(ISRAEL).toInstant()) }
        val day = c.get(HebrewCalendar.DAY_OF_MONTH)
        return when (c.get(HebrewCalendar.MONTH)) {
            HebrewCalendar.TISHRI -> day in setOf(1, 2, 10, 15, 22)
            HebrewCalendar.NISAN -> day == 15 || day == 21
            HebrewCalendar.SIVAN -> day == 6
            else -> false
        }
    }

    /** NOAA solar equations, sea level, about one minute accurate at Israel's latitude. */
    fun sunset(d: LocalDate, at: Here): Instant {
        val rad = PI / 180
        val noon = d.atTime(12, 0).atOffset(ZoneOffset.UTC).toInstant()
        val t = (noon.epochSecond / 86400.0 + 2440587.5 - 2451545) / 36525
        val l = (280.46646 + t * (36000.76983 + t * 0.0003032)) % 360
        val m = 357.52911 + t * (35999.05029 - 0.0001537 * t)
        val e = 0.016708634 - t * 0.000042037
        val c = sin(m * rad) * (1.914602 - t * 0.004817) + sin(2 * m * rad) * 0.019993 + sin(3 * m * rad) * 0.000289
        val omega = 125.04 - 1934.136 * t
        val lambda = l + c - 0.00569 - 0.00478 * sin(omega * rad)
        val eps = 23.439291 - t * 0.0130042 + 0.00256 * cos(omega * rad)
        val decl = asin(sin(eps * rad) * sin(lambda * rad))
        val y = tan(eps / 2 * rad).pow(2)
        val eq = 4 / rad * (y * sin(2 * l * rad) - 2 * e * sin(m * rad) + 4 * e * y * sin(m * rad) * cos(2 * l * rad) - y * y / 2 * sin(4 * l * rad) - 1.25 * e * e * sin(2 * m * rad))
        val hour = acos(cos(90.833 * rad) / (cos(at.lat * rad) * cos(decl)) - tan(at.lat * rad) * tan(decl)) / rad
        val minutes = 720 - 4 * at.lon - eq + 4 * hour
        return d.atStartOfDay(ZoneOffset.UTC).toInstant().plusSeconds((minutes * 60).roundToLong())
    }
}
