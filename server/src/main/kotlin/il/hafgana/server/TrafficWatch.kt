package il.hafgana.server

import il.hafgana.app.*
import il.hafgana.engine.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Asks TomTom how the road moves where a protest is on or about to begin. Readings are kept in memory for a few hours only and never written to disk.
 * The key stands in the address of every request, so neither addresses nor messages of failed requests may be printed.
 */
class TrafficWatch(private val key: String, private val dailyCap: Int, private val base: String = "https://api.tomtom.com", private val clock: () -> Long = System::currentTimeMillis) {
    private class Reading(val at: Long, val flow: Flow, val kmh: Int, val clear: Int)
    /** [live]: share of the reading that was measured just now; the rest comes from past weeks. */
    private class Road(val kmh: Double, val clear: Double, val live: Double, val closed: Boolean)
    private class Refused(val code: Int) : IOException()

    private val http = OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS).build()
    @Volatile private var now: Map<String, Reading> = emptyMap()
    private val earlier = HashMap<String, List<Reading>>()
    /** When each place was last asked about, with or without a usable answer. */
    private val asked = HashMap<String, Long>()
    /** Why a place that was asked about has no reading. For the owner. */
    private val unusable = java.util.concurrent.ConcurrentHashMap<String, String>()
    val gaps: Map<String, String> get() = unusable.toSortedMap()
    private var day = -1L
    @Volatile private var pausedUntil = 0L
    /** Requests made today (UTC). */
    @Volatile var used = 0; private set
    @Volatile var problem: String? = null; private set
    @Volatile var survey: String? = null; private set
    val on get() = key.isNotEmpty()

    fun list(): Map<String, Traffic> = clock().let { t -> now.filterValues { t - it.at < STALE }.mapValues { (id, r) -> Traffic(r.flow, r.kmh, r.clear, before(id), (t - r.at) / 1000) } }
    private fun before(id: String) = synchronized(earlier) { earlier[id] }?.takeIf { it.size >= 2 }?.map { it.kmh }?.sorted()?.let { it[it.size / 2] }

    /** Reads the places that need it, those read longest ago first, and spreads the day's requests so that some are left for the evening. */
    suspend fun round(events: List<ProtestEvent>) {
        val t = clock(); newDay(t)
        if (!on || t < pausedUntil) return
        val at = Instant.ofEpochMilli(t)
        // A city is no road.
        val wanted = events.mapNotNull { e -> Places[e.placeId]?.takeIf { it.kind != "city" && it.id != Places.NATIONWIDE }?.let { p ->
            when { e.status(at) == Status.LIVE -> p to false; e.status(at) == Status.UPCOMING && e.start?.let { it.toEpochMilli() - t < AHEAD } == true -> p to true; else -> null } } }
            .groupBy({ it.first }, { it.second }).mapValues { (_, soon) -> soon.all { it } }
        synchronized(earlier) { earlier.keys.retainAll(wanted.keys.map { it.id }.toSet()) }
        now = now.filter { (id, r) -> t - r.at < STALE && wanted.keys.any { it.id == id } }
        asked.keys.retainAll(wanted.keys.map { it.id }.toSet()); unusable.keys.retainAll(asked.keys)
        val rounds = ((DAY - t % DAY) / EVERY).coerceAtLeast(1); val left = dailyCap - used
        val calls = minOf(left.toLong(), maxOf(2L, 3L * left / rounds)).toInt()
        coroutineScope {
            // By the last request and not by the last reading: a place without a measured road would come first for ever and leave no turn for the others.
            wanted.entries.sortedBy { asked[it.key.id] ?: 0 }.take(calls / 2).onEach { asked[it.key.id] = t }.chunked(4).forEach { group ->
                group.map { (p, soon) -> async(Dispatchers.IO) { if (clock() >= pausedUntil) read(p)?.let { r ->
                    synchronized(this@TrafficWatch) { now = now + (p.id to r) }
                    if (soon && r.flow != Flow.UNSURE) synchronized(earlier) { earlier[p.id] = (earlier[p.id].orEmpty() + r).takeLast(12) }
                } } }.awaitAll()
            }
        }
    }

    /** Both sides of the place are asked for, since one answer covers one direction of travel; the slower one counts. */
    private fun read(p: Place): Reading? {
        val side = 0.0004
        val why = LinkedHashSet<String>()
        val roads = listOf(side, -side).mapNotNull { d -> road(p, p.lat + d, p.lon + d) { why += it } }
        if (roads.isEmpty()) { unusable[p.id] = why.joinToString("; "); return null }
        unusable -= p.id
        roads.firstOrNull { it.closed }?.let { return Reading(clock(), Flow.CLOSED, 0, it.clear.roundToInt()) }
        val r = roads.filter { it.live >= LIVE }.minByOrNull { it.kmh / it.clear } ?: return Reading(clock(), Flow.UNSURE, 0, 0)
        val x = r.kmh / r.clear
        return Reading(clock(), if (x < 0.4) Flow.JAM else if (x < 0.7) Flow.SLOW else Flow.NORMAL, r.kmh.roundToInt(), r.clear.roundToInt())
    }

    private fun road(p: Place, lat: Double, lon: Double, why: (String) -> Unit = {}): Road? {
        synchronized(this) { if (used >= dailyCap || clock() < pausedUntil) { why("not asked: limit or pause"); return null }; used++ }
        return try {
            val text = http.newCall(Request.Builder().url("$base/traffic/services/4/flowSegmentData/absolute/12/json?key=$key&point=${"%.5f,%.5f".format(java.util.Locale.ROOT, lat, lon)}&unit=KMPH").build()).execute().use { a ->
                // 400 is the answer where there is no road nearby.
                if (a.code == 400) { why("no road known there (TomTom: ${told(a.peekBody(2_000).string())})"); return null }
                if (!a.isSuccessful) throw Refused(a.code)
                a.body!!.string()
            }
            val o = Json.parseToJsonElement(text).jsonObject.getValue("flowSegmentData").jsonObject
            fun number(n: String) = o[n]?.jsonPrimitive?.doubleOrNull
            val line = (o["coordinates"] as? JsonObject)?.get("coordinate")?.jsonArray.orEmpty().map { c -> c.jsonObject.getValue("latitude").jsonPrimitive.double to c.jsonObject.getValue("longitude").jsonPrimitive.double }
            problem = null
            // The nearest road it knows may be a different one altogether.
            if (line.isNotEmpty()) distance(p, line).let { if (it > NEAR) { why("nearest road ${it.roundToInt()} m away"); return null } }
            val clear = number("freeFlowSpeed")?.takeIf { it > 0 } ?: run { why("no speeds"); return null }
            Road(number("currentSpeed") ?: run { why("no speeds"); return null }, clear, number("confidence") ?: 0.0, o["roadClosure"]?.jsonPrimitive?.booleanOrNull == true)
        } catch (e: Refused) {
            problem = when (e.code) { 401, 403 -> "TomTom refuses the key (HTTP ${e.code})"; 429 -> "TomTom: too many requests (HTTP 429)"; else -> "TomTom: HTTP ${e.code}" }; why("request failed")
            if (e.code in setOf(401, 403, 429)) pausedUntil = clock() + if (e.code == 429) 15 * 60_000L else 60 * 60_000L
            null
        } catch (e: Exception) { problem = "TomTom: ${e.javaClass.simpleName}"; why("request failed"); null }
    }

    /** The message of an error answer, short and without the key, whatever it holds. */
    private fun told(body: String): String = (Regex("\"(?:error|message|detailedError|errorText)\"\\s*:\\s*\"([^\"]*)").find(body)?.groupValues?.get(1) ?: body).replace(key, "…").filter { it.isLetterOrDigit() || it in " .,:;_-/()=" }.take(120)

    /** TEMPORARY: does TomTom have live roads in Israel at all, in any of its services? */
    suspend fun probe() = withContext(Dispatchers.IO) {
        if (!on) return@withContext
        survey = listOf("amsterdam" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=52.41072,4.84239",
            "ayalon1" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.07450,34.79350",
            "ayalon2" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.09000,34.79900",
            "ayalon3" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.05500,34.78700",
            "road1" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=31.99000,34.89000",
            "road4geha" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.09500,34.84000",
            "road2coast" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.32000,34.86500",
            "road6" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.25000,34.98000",
            "haifa" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=32.79500,35.00000",
            "jeru_entrance" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=31.78900,35.20000",
            "beersheba" to "/traffic/services/4/flowSegmentData/absolute/12/json?point=31.25200,34.79100",
            "orbisTileTLV" to "/maps/orbis/traffic/flow/vector/tile/12/2443/1662?apiVersion=2",
            "orbisTileAMS" to "/maps/orbis/traffic/flow/vector/tile/12/2103/1346?apiVersion=2",
            "tileTLV" to "/traffic/map/4/tile/flow/absolute/12/2443/1662.pbf?a=1",
            "tileAMS" to "/traffic/map/4/tile/flow/absolute/12/2103/1346.pbf?a=1",
            "incidentsTLV" to "/traffic/services/5/incidentDetails?bbox=34.70,31.95,34.95,32.20&timeValidityFilter=present",
            "routeTLV" to "/routing/1/calculateRoute/32.05500,34.78700:32.10000,34.80200/json?traffic=true&computeTravelTimeFor=all",
            "routeAMS" to "/routing/1/calculateRoute/52.41072,4.84239:52.33800,4.87000/json?traffic=true&computeTravelTimeFor=all").joinToString(" ## ") { (n, u) ->
            synchronized(this@TrafficWatch) { used++ }
            n + " -> " + runCatching { http.newCall(Request.Builder().url("$base$u&key=$key").build()).execute().use { a -> val b = a.peekBody(3_000_000).bytes(); val t = b.decodeToString(); "${a.code} ${b.size}B " + if (a.isSuccessful) (if ("incident" in u) "incidents=" + Regex("iconCategory").findAll(t).count() else Regex("\"(currentSpeed|freeFlowSpeed|confidence|lengthInMeters|travelTimeInSeconds|trafficDelayInSeconds|noTrafficTravelTimeInSeconds|historicTrafficTravelTimeInSeconds|liveTrafficIncidentsTravelTimeInSeconds)\"\\s*:\\s*[0-9.]+").findAll(t).map { it.value.replace("\"", "") }.distinct().take(8).joinToString(",")) else told(t) } }.getOrElse { it.javaClass.simpleName } }
        println("Probe: $survey")
    }

    /** Metres from the place to the line of the road, on a flat earth. */
    private fun distance(p: Place, line: List<Pair<Double, Double>>): Double {
        val k = cos(Math.toRadians(p.lat)) * 111_320
        val pts = line.map { (lat, lon) -> (lon - p.lon) * k to (lat - p.lat) * 110_574 }
        if (pts.size == 1) return hypot(pts[0].first, pts[0].second)
        return pts.zipWithNext().minOf { (a, b) ->
            val dx = b.first - a.first; val dy = b.second - a.second; val l = dx * dx + dy * dy
            val f = if (l == 0.0) 0.0 else (-(a.first * dx + a.second * dy) / l).coerceIn(0.0, 1.0)
            hypot(a.first + f * dx, a.second + f * dy)
        }
    }

    /** One look at every junction and square of the list: how many have measurements of this moment? Answers whether TomTom is any use in Israel. */
    suspend fun survey() {
        if (!on) return
        newDay(clock())
        val all = Places.all.filter { it.kind == "junction" || it.kind == "square" }; survey = "running"
        val roads = coroutineScope { all.chunked(4).flatMap { g -> g.map { p -> async(Dispatchers.IO) { road(p, p.lat, p.lon) } }.awaitAll() } }
        val found = roads.filterNotNull()
        survey = if (found.isEmpty()) "no answers" + problem?.let { " ($it)" }.orEmpty()
            else "${found.count { it.live >= LIVE }} of ${all.size} junctions and squares have live data now; ${all.size - found.size} have none at all"
        println("Traffic survey: $survey")
    }

    private fun newDay(t: Long) = synchronized(this) { if (t / DAY != day) { day = t / DAY; used = 0 } }
    fun summary() = list().values.let { l -> "traffic: ${l.size} places, ${l.count { it.flow != Flow.UNSURE }} with live data, ${l.count { it.held }} jammed or closed" + (if (unusable.isEmpty()) "" else ", ${unusable.size} without a usable road") + "; $used requests today" + problem?.let { "; $it" }.orEmpty() }

    companion object {
        const val EVERY = 5 * 60_000L
        private const val DAY = 86_400_000L
        private const val AHEAD = 60 * 60_000L
        const val STALE = 20 * 60_000L
        private const val LIVE = 0.7
        private const val NEAR = 300.0
    }
}
