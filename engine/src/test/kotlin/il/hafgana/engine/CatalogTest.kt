package il.hafgana.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Guards the hand-edited tables: a slip in one line would send people to the wrong junction. */
class CatalogTest {
    private fun rows(f: String) = Places.resource(f).lineSequence().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()

    @Test fun placeRowsAreWellFormed() {
        for (r in rows("places.tsv")) {
            assertTrue(r.size in 6..7, "columns: $r")
            assertTrue(r[5] in setOf("city", "junction", "square", "site"), "kind: $r")
            assertTrue(r[2].split('|').all { it.isNotBlank() && it == it.trim() }, "names: $r")
        }
        assertEquals(emptyList(), Places.all.groupBy { it.id }.filter { it.value.size > 1 }.keys.toList(), "duplicate ids")
    }

    @Test fun noHebrewNameBelongsToTwoPlaces() {
        val twice = Places.all.flatMap { p -> p.names.map { it to p.id } }.groupBy({ it.first }, { it.second }).filter { it.value.size > 1 }
        assertTrue(twice.isEmpty(), "$twice")
    }

    @Test fun noEnglishNameBelongsToTwoPlaces() {
        val twice = Places.all.groupBy { it.en.substringBefore(" /").substringBefore(",").substringBefore(" (").lowercase() }.filter { it.value.size > 1 }
        assertTrue(twice.isEmpty(), "${twice.mapValues { e -> e.value.map { it.id } }}")
    }

    @Test fun coordinatesAreInIsraelOrTheWestBank() {
        for (p in Places.all) assertTrue(p.lat in 29.45..33.35 && p.lon in 34.20..35.90, "${p.id} ${p.lat},${p.lon}")
    }

    @Test fun partsLieNearTheirCity() {
        for (p in Places.all.filter { it.cityId != null }) {
            val city = Places[p.cityId]
            assertTrue(city != null && city.kind == "city", "${p.id}: no such city ${p.cityId}")
            assertTrue(Places.distanceKm(p.lat, p.lon, city.lat, city.lon) < 25, "${p.id} is far from ${city.id}")
        }
    }

    /** Every name must lead to its own place when read in a sentence, not to a shorter or longer namesake. */
    @Test fun everyNameFindsItsOwnPlace() {
        val wrong = Places.all.flatMap { p -> p.names.mapNotNull { n ->
            val hit = Places.find("הפגנה ב$n, הערב").map { it.place.id }
            if (p.id in hit) null else "$n -> $hit instead of ${p.id}"
        } }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test fun feedsAreWellFormed() {
        val f = rows("feeds.tsv")
        for (r in f) {
            assertEquals(if (r[0] == "TELEGRAM") 4 else 5, r.size, "columns: $r")
            if (r[0] == "TELEGRAM") assertTrue(Regex("[A-Za-z][A-Za-z0-9_]{3,31}").matches(r[2]), "handle: $r")
        }
        assertEquals(f.size, f.map { it[2].lowercase() }.distinct().size, "a feed is listed twice")
        assertEquals(listOf("Israel_Police_100"), f.filter { it[3] == "POLICE" }.map { it[2] }, "POLICE makes an event confirmed: only the police's own channel")
        assertEquals(rows("sites.tsv").size, rows("sites.tsv").map { it[0] }.distinct().size, "a site is listed twice")
    }
}
