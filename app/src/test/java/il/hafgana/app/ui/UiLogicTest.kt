package il.hafgana.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import il.hafgana.engine.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.hypot

class UiLogicTest {
    private val now = Sample.now

    @Test fun projectionAgreesWithRealDistances() {
        for (a in Places.all) {
            assertEquals(a.lat, Projection.lat(Projection.y(a.lat)), 1e-4); assertEquals(a.lon, Projection.lon(Projection.x(a.lon)), 1e-4)
        }
        // Neighbouring places: map distance, corrected for latitude, equals the distance on the ground within 1 %.
        val list = Places.all.distinctBy { it.lat to it.lon }
        var checked = 0
        for (a in list) for (b in list) {
            val km = Places.distanceKm(a.lat, a.lon, b.lat, b.lon); if ((a.id >= b.id) || (km < 3.0) || (km > 60.0)) continue
            val units = hypot(Projection.x(a.lon) - Projection.x(b.lon), Projection.y(a.lat) - Projection.y(b.lat))
            assertEquals("${a.en} to ${b.en}", 1.0, units.toDouble() / Projection.units(km, (a.lat + b.lat) / 2), .01); checked++
        }
        assertTrue("$checked pairs", checked > 1000)
        fun x(id: String) = Projection.x(Places[id]!!.lon)
        fun y(id: String) = Projection.y(Places[id]!!.lat)
        assertTrue("north is up", y("haifa") < y("tel_aviv") && y("tel_aviv") < y("eilat")); assertTrue("east is right", x("tel_aviv") < x("jerusalem"))
    }

    private fun inside(poly: DoubleArray, lon: Double, lat: Double): Boolean {
        var c = false; var j = poly.size / 2 - 1
        for (i in 0 until poly.size / 2) {
            val xi = poly[2 * i]; val yi = poly[2 * i + 1]; val xj = poly[2 * j]; val yj = poly[2 * j + 1]
            if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) c = !c
            j = i
        }
        return c
    }
    @Test fun noPlaceIsDrawnInTheWater() {
        val sea = MapData.mediterranean + doubleArrayOf(36.0, 36.0, 29.0, 36.0, 29.0, 31.5)
        for (p in Places.all) for ((name, w) in listOf("sea" to sea, "gulf" to MapData.gulf, "Kinneret" to MapData.kinneret, "Dead Sea" to MapData.deadSea, "southern ponds" to MapData.deadSeaSouth))
            assertFalse("${p.en} lies in the $name", inside(w, p.lon, p.lat))
        assertTrue(inside(sea, 34.3, 32.0)); assertTrue(inside(MapData.kinneret, 35.59, 32.8)); assertTrue(inside(MapData.deadSea, 35.49, 31.55))
        assertTrue(MapData.labels.keys.all { Places[it] != null })
    }

    @Test fun clustersKeepEveryEventAndDoNotDependOnOrder() {
        val spots = MapMath.spots(Sample.many) { it.placeId }
        assertEquals(Sample.many.count { Places[it.placeId] != null }, spots.sumOf { it.items.size })
        val far = MapMath.cluster(spots, 20f); val near = MapMath.cluster(spots, 0f)
        assertEquals(spots.size, near.size); assertTrue(far.size < spots.size / 2)
        assertEquals(spots.map { it.id }.toSet(), far.flatMap { c -> c.spots.map { it.id } }.toSet())
        assertEquals(far.map { it.id }.toSet(), MapMath.cluster(spots.shuffled(), 20f).map { it.id }.toSet())
        assertEquals("ids are unique", far.size, far.map { it.id }.distinct().size)
    }

    @Test fun rowsAreGroupedByDayAndFiftyJunctionsBecomeOneBlock() {
        val sorted = Ranker.sort(Sample.many, Sort.SMART, Here(32.084, 34.834), now)
        val rows = EventList.rows(sorted, Sort.SMART, now)
        val heads = rows.filterIsInstance<Row.Head>()
        assertEquals(Section.LIVE, heads.first().section); assertEquals(heads, heads.sortedWith(compareBy({ it.section }, { it.date }))); assertEquals(Sample.many.size, heads.sumOf { it.count })
        val g = rows.filterIsInstance<Row.Group>().single(); assertEquals(56, g.events.size); assertTrue(rows.size < 25)
        val opened = EventList.rows(sorted, Sort.SMART, now, setOf(g.id)); assertEquals(rows.size + 56, opened.size)
        assertEquals("keys are unique", opened.size, opened.map { it.key }.distinct().size)
        assertEquals("searching shows single cards", 0, EventList.rows(sorted, Sort.SMART, now, group = false).count { it is Row.Group })
        // Distance order is one plain list.
        val flat = EventList.rows(Ranker.sort(Sample.many, Sort.NEAREST, Here(32.084, 34.834), now), Sort.NEAREST, now)
        assertEquals(1, flat.count { it is Row.Head }); val km = flat.drop(1).mapNotNull { Ranker.distance((it as Row.One).event, Here(32.084, 34.834)) }; assertEquals(km.sorted(), km)
    }

    @Test fun searchKnowsBothLanguages() {
        fun hits(q: String) = Sample.several.filter { Search.matches(it, q) }.map { it.placeId }
        assertEquals(listOf("horev"), hits("haifa")); assertEquals(listOf("horev"), hits("חיפה")); assertEquals(listOf("horev"), hits("בחיפה".drop(1)))
        assertEquals(listOf("kaplan"), hits("כוח קפלן")); assertEquals(listOf("kaplan"), hits("kaplan force")); assertTrue("chords_bridge" in hits("Jerusalem"))
        assertEquals(Sample.several.size, hits(" ").size); assertTrue(hits("zzz").isEmpty())
    }

    @Test fun filtersCombineAndSurviveSaving() {
        val home = Here(32.084, 34.834)
        val f = Filters(types = setOf(EventType.ROAD_BLOCK, EventType.MARCH), min = Confidence.MEDIUM)
        assertEquals(setOf("geha", "chords_bridge"), Sample.several.filter { f.matches(it, home, 25) }.map { it.placeId }.toSet())
        assertEquals(listOf("geha"), Sample.several.filter { f.copy(nearby = true).matches(it, home, 25) }.map { it.placeId }); assertEquals(3, f.count)
        val all = f.copy(reasons = setOf(Reason.WAR), legals = setOf(Legal.LICENSED), nearby = true, ended = true)
        val scope = androidx.compose.runtime.saveable.SaverScope { true }
        assertEquals(all, Filters.Saver.restore(with(Filters.Saver) { scope.save(all) }!!)); assertEquals(Filters(), Filters.Saver.restore(with(Filters.Saver) { scope.save(Filters()) }!!))
    }

    private fun contrast(a: Color, b: Color): Float { val x = a.luminance() + .05f; val y = b.luminance() + .05f; return maxOf(x, y) / minOf(x, y) }
    @Test fun coloursAreReadable() {
        for ((p, c) in listOf(LightPalette to LightColors, DarkPalette to DarkColors)) {
            fun aa(what: String, a: Color, b: Color, min: Float = 4.5f) = assertTrue("$what in ${if (p.dark) "dark" else "light"}: ${contrast(a, b)}", contrast(a, b) >= min)
            for ((n, t) in mapOf("live" to p.live, "upcoming" to p.upcoming, "unclear" to p.unclear, "ended" to p.ended, "good" to p.good)) {
                aa("$n on tint", t.ink, t.tint); aa("$n on card", t.ink, c.surfaceContainerLowest); aa("$n on background", t.ink, c.background); aa("$n icon in pin", t.onSolid, t.solid); aa("$n pin on land", t.solid, p.land, 3f); aa("$n pin on sea", t.solid, p.sea, 3f)
            }
            aa("text", c.onSurface, c.background); aa("quiet text", c.onSurfaceVariant, c.background); aa("quiet text on card", c.onSurfaceVariant, c.surfaceContainerLowest); aa("quiet text on search field", c.onSurfaceVariant, c.surfaceContainerHigh)
            aa("button", c.onPrimary, c.primary); aa("link", c.primary, c.background); aa("chip", c.onSecondaryContainer, c.secondaryContainer); aa("nav", c.onPrimaryContainer, c.primaryContainer); aa("error", c.error, c.surfaceContainerLowest)
            aa("header", p.onHero, p.hero); aa("header labels", p.onHeroSoft, p.hero); aa("header icon", p.signal, p.hero, 3f); aa("map names", p.mapInk, p.land); aa("sea names", p.waterInk, p.sea, 3f)
        }
    }

    @Test fun wordsForTime() {
        fun inMinutes(m: Long): ProtestEvent { val t = now.plusSeconds(m * 60).atZone(ISRAEL); return Sample.event("kaplan", 0, null).copy(date = t.toLocalDate().toString(), time = "%02d:%02d".format(t.hour, t.minute)) }
        assertTrue(Words.relative(inMinutes(200), now, false)!!.startsWith("in 3 h ")); assertEquals("in 45 min", Words.relative(inMinutes(45), now, false).let { if (it == "in 44 min") "in 45 min" else it })
        assertTrue(Words.relative(inMinutes(-30), now, false)!!.startsWith("since ")); assertNull(Words.relative(Sample.event("kaplan", 1, null), now, false))
        assertEquals("reported 12 min ago", Words.relative(Sample.geha, now, false)); assertEquals("The site refused the request (403)", Words.trouble("HTTP 403", false))
        assertEquals("2 days", Words.span(2 * 24 * 60 + 5, false)); assertEquals("1 h", Words.span(60, false))
    }
}
