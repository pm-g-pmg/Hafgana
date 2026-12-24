package il.hafgana.app

import il.hafgana.engine.Here
import il.hafgana.engine.ISRAEL
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuietTest {
    private val jerusalem = Here(31.778, 35.235)
    private fun at(s: String) = LocalDateTime.parse(s).atZone(ISRAEL).toInstant()
    private fun holy(s: String) = Quiet.holy(at(s), null)

    @Test fun sunsetMatchesPublishedTimes() {
        for ((d, t) in listOf("2026-06-21" to "19:47", "2026-12-21" to "16:39", "2026-03-20" to "17:50", "2026-09-22" to "18:37")) {
            val s = Quiet.sunset(LocalDate.parse(d), jerusalem).atZone(ISRAEL)
            assertEquals(d, LocalDate.parse(d), s.toLocalDate())
            assertTrue("$d was ${s.toLocalTime()}, expected $t", Duration.between(LocalTime.parse(t), s.toLocalTime()).abs() <= Duration.ofMinutes(2))
        }
        assertTrue("later in the west", Quiet.sunset(LocalDate.parse("2026-06-21"), Here(32.08, 34.78)) > Quiet.sunset(LocalDate.parse("2026-06-21"), jerusalem))
    }

    @Test fun shabbatFromBeforeSunsetUntilNightfall() {
        // Friday 25.12.2026, sunset 16:41, Saturday 16:42
        assertFalse(holy("2026-12-25T15:55:00")); assertTrue(holy("2026-12-25T16:05:00")); assertTrue(holy("2026-12-26T03:00:00"))
        assertTrue(holy("2026-12-26T17:20:00")); assertFalse(holy("2026-12-26T17:35:00")); assertFalse(holy("2026-12-24T18:00:00"))
        // Summer time ends in the night to Sunday 25.10.2026; the Shabbat before still has its own hours.
        assertTrue(holy("2026-10-24T18:20:00")); assertFalse(holy("2026-10-24T18:55:00"))
        assertTrue("abroad: Israel's times", Quiet.holy(at("2026-12-26T12:00:00"), Here(69.6, 18.9)))
    }

    @Test fun yomTov() {
        val days = listOf("2024-04-23", "2024-04-29", "2024-06-12", "2026-04-02", "2026-04-08", "2026-05-22", "2026-09-12", "2026-09-13", "2026-09-21", "2026-09-26", "2026-10-03", "2027-04-22", "2027-10-02", "2027-10-03")
        for (d in days) assertTrue(d, Quiet.yomTov(LocalDate.parse(d)))
        assertEquals("eight days a year in Israel", 8, (0L..364).map { LocalDate.parse("2026-01-01").plusDays(it) }.count(Quiet::yomTov))
        assertFalse("half-holiday", Quiet.yomTov(LocalDate.parse("2026-04-05"))); assertFalse("Hanukkah", Quiet.yomTov(LocalDate.parse("2026-12-08")))
        assertTrue("Friday Yom Tov runs into Shabbat", holy("2026-05-22T19:50:00")); assertTrue(holy("2026-05-21T19:30:00"))
        assertTrue("Yom Kippur", holy("2026-09-21T12:00:00")); assertFalse(holy("2026-09-21T19:40:00"))
    }

    @Test fun quietHours() {
        fun q(from: Int?, to: Int?, t: String) = Quiet.active(Settings(quietFrom = from, quietTo = to), at("2026-12-23T$t"), null)
        assertTrue(q(22, 7, "22:00:00")); assertTrue(q(22, 7, "00:30:00")); assertTrue(q(22, 7, "06:59:00")); assertFalse(q(22, 7, "07:00:00")); assertFalse(q(22, 7, "21:59:00"))
        assertTrue(q(13, 15, "14:59:00")); assertFalse(q(13, 15, "15:00:00")); assertFalse(q(null, 7, "03:00:00")); assertFalse(q(8, 8, "08:30:00"))
        assertTrue(q(0, 6, "00:00:00")); assertTrue(q(22, 0, "23:00:00")); assertFalse(q(22, 0, "00:00:00"))
        assertFalse("off by default", Quiet.active(Settings(), at("2026-12-26T12:00:00"), null))
    }
}
