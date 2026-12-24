package il.hafgana.app.ui

import il.hafgana.engine.Places
import kotlin.math.*

/**
 * Mercator projection scaled so that one unit is one kilometre at [LAT0] (x to the east, y to the south).
 * Mercator keeps shapes and compass directions, which is what matters when finding a junction.
 */
object Projection {
    const val LON0 = 34.95
    const val LAT0 = 31.9
    private const val R = 6371.0
    private val k = R * cos(Math.toRadians(LAT0))
    private fun merc(lat: Double) = ln(tan(PI / 4 + Math.toRadians(lat) / 2))
    private val m0 = merc(LAT0)

    fun x(lon: Double) = (k * Math.toRadians(lon - LON0)).toFloat()
    fun y(lat: Double) = (-k * (merc(lat) - m0)).toFloat()
    fun lon(x: Float) = LON0 + Math.toDegrees(x / k)
    fun lat(y: Float) = Math.toDegrees(2 * atan(exp(m0 - y / k)) - PI / 2)
    /** Map units for [km] kilometres on the ground near [lat]. */
    fun units(km: Double, lat: Double) = (km * cos(Math.toRadians(LAT0)) / cos(Math.toRadians(lat))).toFloat()
}

/** Something at a fixed position, e.g. all events at one place. */
data class Spot<T>(val id: String, val x: Float, val y: Float, val items: List<T>)

data class Cluster<T>(val spots: List<Spot<T>>) {
    val id = spots.minOf { it.id } + "/" + spots.size
    val items: List<T> = spots.flatMap { it.items }
    /** On its busiest spot, which also keeps two clusters at least the chosen distance apart. */
    val x = spots[0].x
    val y = spots[0].y
}

object MapMath {
    /** Joins spots closer than [distance] (map units) to a cluster's first spot. Same input, same result, whatever the order. */
    fun <T> cluster(spots: List<Spot<T>>, distance: Float): List<Cluster<T>> {
        val seeds = ArrayList<MutableList<Spot<T>>>()
        for (s in spots.sortedWith(compareByDescending<Spot<T>> { it.items.size }.thenBy { it.id })) {
            val near = seeds.minByOrNull { hypot(it[0].x - s.x, it[0].y - s.y) }
            if (near != null && hypot(near[0].x - s.x, near[0].y - s.y) < distance) near += s else seeds += mutableListOf(s)
        }
        return seeds.map { Cluster(it) }
    }

    /** Zoom steps at which labels and clusters are worked out again; between steps only positions move. */
    fun step(scale: Float): Float = 2f.pow(floor(ln(scale) / ln(2f) * 3f) / 3f)

    fun <T> spots(items: List<T>, place: (T) -> String?): List<Spot<T>> =
        items.groupBy(place).mapNotNull { (id, l) -> Places[id]?.let { Spot(it.id, Projection.x(it.lon), Projection.y(it.lat), l) } }
}
