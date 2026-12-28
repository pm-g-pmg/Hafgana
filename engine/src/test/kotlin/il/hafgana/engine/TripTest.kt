package il.hafgana.engine

import java.time.Instant
import kotlin.test.*

class TripTest {
    private val now = Instant.parse("2026-12-28T15:00:00Z")
    private fun e(place: String?, inMinutes: Long? = null, cancelled: Boolean = false): ProtestEvent {
        val z = inMinutes?.let { now.plusSeconds(it * 60).atZone(ISRAEL) }
        return ProtestEvent("$place$inMinutes", place, z?.toLocalDate()?.toString(), z?.toLocalTime()?.toString()?.take(5), null, listOf(EventType.ROAD_BLOCK), Reason.OTHER, emptyList(), Legal.NOT_STATED, null, emptyList(),
            if (z == null) Tense.NOW else Tense.FUTURE, if (z == null) now.toEpochMilli() else null, null, cancelled, listOf(SourceRef("o", Category.NEWS, "", "", now.toEpochMilli())), now.toEpochMilli())
    }
    private fun way(from: String, to: String, vararg l: ProtestEvent) = Trip.onTheWay(l.toList(), Places[from]!!.let { Here(it.lat, it.lon) }, Places[to]!!, now).map { it.placeId }

    @Test fun findsWhatLiesBetween() {
        assertEquals(listOf("kaplan", "chords_bridge"), way("tel_aviv", "jerusalem", e("chords_bridge"), e("horev"), e("kaplan"), e("beer_sheva")))
        assertEquals(listOf("chords_bridge", "kaplan"), way("jerusalem", "tel_aviv", e("kaplan"), e("chords_bridge")), "in driving order")
        assertEquals(emptyList(), way("tel_aviv", "haifa", e("chords_bridge"), e("beer_sheva")))
    }
    @Test fun onlyNowOrSoon() = assertEquals(listOf("kaplan"), way("tel_aviv", "jerusalem", e("kaplan", 60), e("chords_bridge", 300), e(null), e(Places.NATIONWIDE), e("geha", cancelled = true)).distinct())
    @Test fun nowhereToGo() { assertEquals(listOf("kaplan"), way("kaplan", "kaplan", e("kaplan"), e("horev"))) }
}
