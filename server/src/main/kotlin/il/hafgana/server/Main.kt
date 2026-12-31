package il.hafgana.server

import il.hafgana.app.Scanner
import il.hafgana.app.XConfig
import il.hafgana.engine.Catalog
import il.hafgana.engine.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.time.Instant

/** Settings come from environment variables; see server/README.md. */
fun main() {
    // Someone who opens a connection and sends nothing is cut off.
    System.setProperty("sun.net.httpserver.maxReqTime", "20")
    val env = System.getenv()
    fun number(name: String, default: Int, range: IntRange) = (env[name]?.trim()?.toIntOrNull() ?: default).coerceIn(range)
    val data = File(env["DATA_DIR"] ?: "data")
    val x = XConfig(env["X_TOKEN"].orEmpty().trim(), number("X_DAILY_CAP", 300, 0..50_000), env["X_ACCOUNTS"].orEmpty().split(',', ' ').filter { it.isNotBlank() })
    val store = FileStore(data, x)
    // 600 a day stays below 20,000 a month, the free allowance of TomTom's Traffic Flow.
    val traffic = TrafficWatch(env["TOMTOM_KEY"].orEmpty().trim(), number("TOMTOM_DAILY_CAP", 600, 0..200_000))
    // Free at TomTom: 20,000 Geocoding and 2,500 Search requests a month; see server/README.md.
    val geocoder = Geocoder(env["TOMTOM_KEY"].orEmpty().trim(), number("GEOCODING_DAILY_CAP", 600, 0..200_000), number("SEARCH_DAILY_CAP", 80, 0..200_000))
    val hub = Hub(env["ACCESS_KEY"].orEmpty().trim(), traffic = traffic, geocoder = geocoder)
    hub.publish(store.state.value)
    val port = hub.start(number("PORT", 8080, 1..65_535))
    val quick = number("SCAN_SECONDS", 60, 30..900) * 1000L; val full = maxOf(quick, number("FULL_SECONDS", 300, 300..3600) * 1000L)
    val scanner = Scanner(store, File(data, "cache"), budgetMs = 240_000, callSeconds = 75)
    println("Listening on port $port; ${Catalog.sourceCount} sources; X ${if (x.token.isEmpty()) "off" else "on, at most ${x.dailyCap} posts a day"}; traffic ${if (traffic.on) "on" else "off"}")
    runBlocking {
        // Beside the checks, so that neither ever waits for the other.
        if (traffic.on) launch(Dispatchers.IO) {
            if (env["TRAFFIC_SURVEY"]?.trim() == "1") traffic.survey()
            traffic.probe()
            // The first list needs a moment.
            while (store.state.value.lastScan == 0L) delay(2_000)
            while (true) {
                try { withTimeoutOrNull(TrafficWatch.EVERY) { traffic.round(store.state.value.events) }; println("${Instant.now()} ${traffic.summary()}" + traffic.gaps.entries.joinToString("") { (id, why) -> " | $id: $why" }) }
                catch (e: CancellationException) { throw e } catch (e: Exception) { println("Traffic failed: ${e.javaClass.simpleName}") }
                delay(TrafficWatch.EVERY)
            }
        }
        var lastFull = 0L
        while (true) {
            val t = System.nanoTime(); val wide = lastFull == 0L || (t - lastFull) / 1_000_000 >= full - 1000
            if (wide) lastFull = t
            // One bad round must not end the service.
            try {
                val r = withTimeoutOrNull(600_000) { scanner.scan(quick = !wide) }
                hub.publish(store.state.value); geocoder.forget()
                val now = Instant.now(); val live = store.state.value.events.count { it.status(now) == Status.LIVE }; val soon = store.state.value.events.count { it.status(now) == Status.UPCOMING }
                if (wide || r == null || r.failed > 0 || r.offline) println("$now ${if (wide) "full" else "quick"}: ${r?.let { if (it.offline) "no connection" else "${it.ok} ok, ${it.failed} failed" } ?: "too slow"}; $live live, $soon upcoming; ${hub.waiting} phones; X ${store.state.value.xCount}")
                if (!store.save()) println("Could not write to $data")
            } catch (e: Exception) { println("Scan failed: ${e.javaClass.simpleName}: ${e.message}") }
            delay((quick - (System.nanoTime() - t) / 1_000_000).coerceAtLeast(5_000))
        }
    }
}
