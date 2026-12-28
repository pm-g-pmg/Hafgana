package il.hafgana.app

import android.annotation.SuppressLint
import android.app.*
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import il.hafgana.engine.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.format.DateTimeFormatter

class App : Application() {
    val store by lazy { Store.get(this) }
    private val real by lazy { Scanner(store, cacheDir, online = { Net.online(this) }) }
    /** Replaced in tests. */
    internal var testScanner: Scanner? = null
    val scanner get() = testScanner ?: real
    val remote by lazy { Remote(store) }
    override fun onCreate() {
        super.onCreate(); Notifier.channels(this)
        // Building the table of places takes a moment; do it before a screen needs it.
        CoroutineScope(Dispatchers.Default).launch { runCatching { Places.find("") } }
        // Language, places and radius also show on the widget and in the names of the notification channels.
        CoroutineScope(SupervisorJob() + Dispatchers.Default).launch { store.settings.drop(1).collect { runCatching { Widget.update(this@App); Notifier.channels(this@App) } } }
    }

    internal companion object { const val LONGEST = 160_000L }

    /** One complete check: position, sources, alerts, widget. Null when another check is already running. */
    suspend fun check(force: Boolean): Scanner.Result? {
        Locator.refresh(this, store)
        val r = fromServer() ?: run {
            // After checking by itself the phone's list is no longer the one the server knows.
            if (store.state.value.server.rev.isNotEmpty()) store.update { it.copy(server = it.server.copy(rev = "")) }
            val limit = if (store.settings.value.serverUrl.isEmpty()) LONGEST else 100_000
            // The very first check is the longest. What is read directly comes first and is saved, so that the list fills early and a slow phone loses nothing.
            val first = store.state.value.lastScan == 0L && withTimeoutOrNull(limit) { scanner.scan(quick = true) }?.offline == false
            withTimeoutOrNull(limit) { scanner.scan(force || first) }
        }
        Notifier.alert(this, store); Widget.update(this)
        return r
    }

    /** Null when there is no server or it does not answer; the phone then asks the sources itself. */
    private suspend fun fromServer(): Scanner.Result? {
        if (store.settings.value.serverUrl.isEmpty() || !Net.online(this)) return null
        val t0 = System.currentTimeMillis()
        val a = withTimeoutOrNull(30_000) { remote.fetch() } ?: Remote.Answer.FAILED
        if (a == Remote.Answer.FAILED) return null
        val ok = store.state.value.health.values.count { it.ok }; val bad = store.state.value.health.size - ok
        store.update { s -> s.copy(scans = s.scans.filter { t0 - it.at in 0..24 * ProtestEvent.HOUR } + ScanRecord(t0, ok, bad, true, (System.currentTimeMillis() - t0).coerceAtLeast(0))) }
        return Scanner.Result(emptyList(), ok, bad)
    }
}

object Net {
    fun metered(c: Context) = c.getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered
    /** Minutes until the next check, on the connection in use now. */
    fun interval(c: Context) = Store.get(c).settings.value.interval(metered(c))

    fun online(c: Context): Boolean {
        val m = c.getSystemService(ConnectivityManager::class.java)
        // Also null while Doze blocks this app, which is not the fault of any source.
        return m.getNetworkCapabilities(m.activeNetwork ?: return false)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
}

/** Woken by the alarm, by a reboot, by an app update and when the clock or time zone changes. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val s = Store.get(c).settings.value
        if (i.action == Intent.ACTION_TIME_CHANGED || i.action == Intent.ACTION_TIMEZONE_CHANGED) Widget.update(c)
        if (s.onboarded && s.monitoring) ScanService.start(c)
    }
}

class ScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun onBind(i: Intent?): IBinder? = null

    /** Set after a check that found no connection; the check is repeated as soon as there is one. */
    @Volatile private var waiting = false
    private var retry: Job? = null
    private val network = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) || c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) back() }
        override fun onBlockedStatusChanged(n: Network, blocked: Boolean) { if (!blocked) back() }
    }
    @Synchronized private fun back() {
        if (!waiting || retry?.isActive == true) return
        // At most one such repeat a minute: signal changes arrive here too.
        val pause = if (lastRepeat == 0L) 0 else lastRepeat + 60_000 - SystemClock.elapsedRealtime()
        retry = scope.launch { delay(pause); if (waiting) { lastRepeat = SystemClock.elapsedRealtime(); check(false) } }
    }
    private var lastRepeat = 0L

    override fun onCreate() {
        super.onCreate(); live = this
        // Android ends the app if a service that was asked for is stopped before it has shown its notification, for example by a quick on and off.
        runCatching { foreground() }
        runCatching { getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(network) }
        val store = Store.get(this)
        // A line held open to the user's server, so that news arrives at once instead of at the next check.
        scope.launch { store.settings.map { listOf(it.serverUrl, it.serverKey, "${it.monitoring}", "${it.lessOnMobile}") }.distinctUntilChanged().collectLatest { if (it[0].isNotEmpty() && store.settings.value.monitoring) listen(application as App) } }
    }

    private fun foreground() = ServiceCompat.startForeground(this, 1, Notifier.ongoing(this, Store.get(this)), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val store = Store.get(this)
        // Next wake-up first, so that neither a refused start nor a kill during the scan can end the chain.
        if (store.settings.value.monitoring) { schedule(this, Net.interval(this)); ScanJob.guard(this) }
        try {
            foreground()
        } catch (e: RuntimeException) { Log.w(TAG, "Foreground start refused", e); if (store.settings.value.monitoring) ScanJob.now(this); stopSelf(); return START_NOT_STICKY }
        // After a kill Android restarts the service with a null intent.
        val force = i?.getBooleanExtra("force", false) ?: false
        if (!store.settings.value.monitoring && !force) { stop(this); return START_NOT_STICKY }
        check(force)
        return if (store.settings.value.monitoring) START_STICKY else START_NOT_STICKY
    }

    /** While the phone is awake the service also keeps the time itself: without the battery exemption Android may deliver alarms many minutes late. */
    private var ticker: Job? = null
    @Synchronized private fun tick(passed: Long) {
        ticker?.cancel()
        ticker = scope.launch {
            delay((Net.interval(this@ScanService) * 60_000L - passed + 5_000).coerceAtLeast(10_000))
            if (Store.get(this@ScanService).settings.value.monitoring) { schedule(this@ScanService, Net.interval(this@ScanService)); check(false) }
        }
    }

    /** Runs one check. Opening the app again and again does not repeat it within two minutes. */
    private fun check(force: Boolean) {
        val app = application as App; val store = app.store
        val since = SystemClock.elapsedRealtime() - lastCheck
        if (!force && !waiting && lastCheck != 0L && since < RECENT) {
            schedule(this, Net.interval(this), since); tick(since); return
        }
        lastCheck = SystemClock.elapsedRealtime(); tick(0)
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hafgana:scan").apply { setReferenceCounted(false); acquire((if (store.state.value.lastScan == 0L) 2 else 1) * App.LONGEST + 20_000) }
        scope.launch {
            try {
                val r = app.check(force)
                val first = !waiting
                if (r != null) waiting = r.offline
                if (store.settings.value.monitoring) getSystemService(NotificationManager::class.java).notify(1, Notifier.ongoing(this@ScanService, store, r?.offline == true))
                // "Check now" while background checking is off: one check, then rest. If another one is running, that one ends the service.
                else if (!store.scanning.value) stopSelf()
                // The connection may have come back while the check was failing.
                if (waiting && first && Net.online(this@ScanService)) back()
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e(TAG, "Scan failed: ${e.javaClass.simpleName}") } finally { if (lock.isHeld) lock.release() }
        }
    }

    private suspend fun listen(app: App) {
        val store = app.store; var wait = 240; var failed = 0
        while (true) {
            if (!Net.online(this) || store.settings.value.lessOnMobile && Net.metered(this)) { delay(60_000); continue }
            val t = SystemClock.elapsedRealtime()
            val a = app.remote.fetch(wait)
            if (a == Remote.Answer.FAILED) {
                // Some hosts cut a silent connection after about 100 seconds; ask for shorter waits there.
                if (SystemClock.elapsedRealtime() - t > 50_000 && wait > 85) { wait = 85; continue }
                delay(minOf(300_000L, 15_000L shl minOf(failed++, 5))); continue
            }
            failed = 0
            if (a == Remote.Answer.NEW) {
                val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hafgana:news").apply { setReferenceCounted(false); acquire(30_000) }
                try {
                    Locator.refresh(this, store); Notifier.alert(this, store); Widget.update(this)
                    getSystemService(NotificationManager::class.java).notify(1, Notifier.ongoing(this, store))
                } catch (e: RuntimeException) { Log.e(TAG, "News: ${e.javaClass.simpleName}") } finally { if (lock.isHeld) lock.release() }
            }
            // A server that answers at once although it was asked to wait must not be asked in a tight loop.
            if (SystemClock.elapsedRealtime() - t < 3_000) delay(3_000)
        }
    }

    override fun onDestroy() {
        if (live === this) live = null
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(network) }
        scope.cancel(); super.onDestroy()
    }

    companion object {
        private const val TAG = "Hafgana"
        private const val RECENT = 120_000L
        @Volatile private var live: ScanService? = null
        @Volatile internal var lastCheck = 0L
        private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 1, Intent(c, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        /** False when Android refused the start; a job then does the check without the service. */
        fun start(c: Context, force: Boolean = false): Boolean {
            // A service that is already running needs no permission to go on, so Android 12+ cannot refuse it.
            live?.let { s ->
                if (Store.get(c).settings.value.monitoring) { schedule(c, Net.interval(c)); s.check(force); return true }
            }
            return try { ContextCompat.startForegroundService(c, Intent(c, ScanService::class.java).putExtra("force", force)); true }
            catch (e: RuntimeException) { // IllegalStateException (12+: not allowed from the background) or SecurityException
                Log.w(TAG, "Start refused", e)
                if (Store.get(c).settings.value.monitoring) { schedule(c, Net.interval(c)); ScanJob.guard(c); ScanJob.now(c) }
                false
            }
        }
        fun stop(c: Context) {
            c.getSystemService(AlarmManager::class.java).cancel(alarm(c)); ScanJob.cancel(c)
            // Without a running service a start may still be on its way; it ends itself when it finds checking switched off.
            live?.stopSelf()
        }

        @SuppressLint("MissingPermission", "ScheduleExactAlarm")
        fun schedule(c: Context, minutes: Int, passedMs: Long = 0) {
            val am = c.getSystemService(AlarmManager::class.java)
            // Counted from boot, so a change of clock or time zone does not move it.
            val at = SystemClock.elapsedRealtime() + (minutes.coerceAtLeast(1) * 60_000L - passedMs).coerceAtLeast(10_000)
            // Exact alarms need no extra permission once the app is exempt from battery optimisation.
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            try { if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(c)) else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(c)) }
            catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(c)) }
        }
    }
}

/**
 * Safety net. Every 15 minutes, also after a reboot, Android checks that the chain of alarms still runs; and where the service may
 * not be started from the background, the check itself is done here.
 */
class ScanJob : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val running = java.util.concurrent.ConcurrentHashMap<Int, Job>()
    override fun onStartJob(p: JobParameters): Boolean {
        val s = Store.get(this).settings.value
        if (!s.onboarded || !s.monitoring) { cancel(this); return false }
        val since = SystemClock.elapsedRealtime() - ScanService.lastCheck
        if (p.jobId == GUARD && ScanService.lastCheck != 0L && since < Net.interval(this) * 90_000L) return false
        // If Android refuses the start, that call asks for the other job.
        if (p.jobId == GUARD) { ScanService.start(this); return false }
        ScanService.lastCheck = SystemClock.elapsedRealtime()
        running[p.jobId] = scope.launch {
            try { (application as App).check(false) } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e("Hafgana", "Scan failed: ${e.javaClass.simpleName}") }
            jobFinished(p, false)
        }
        return true
    }
    override fun onStopJob(p: JobParameters): Boolean { running.remove(p.jobId)?.cancel(); return false }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        const val GUARD = 10
        const val NOW = 11
        /**
         * No network is demanded: Android counts a connection only once Google's test address has answered, which filtered internet may never let through.
         * The check itself notices when there is no connection.
         */
        private fun job(c: Context, id: Int) = JobInfo.Builder(id, ComponentName(c, ScanJob::class.java))
        fun guard(c: Context) { val j = c.getSystemService(JobScheduler::class.java); if (j.getPendingJob(GUARD).let { it == null || it.requiredNetwork() }) runCatching { j.schedule(job(c, GUARD).setPeriodic(15 * 60_000L).setPersisted(true).build()) } }
        /** Jobs of version 2.1 and older. */
        @Suppress("DEPRECATION") private fun JobInfo.requiredNetwork() = networkType != JobInfo.NETWORK_TYPE_NONE
        fun now(c: Context) { runCatching { c.getSystemService(JobScheduler::class.java).schedule(job(c, NOW).apply { if (Build.VERSION.SDK_INT >= 31) setExpedited(true) }.build()) } }
        fun cancel(c: Context) = c.getSystemService(JobScheduler::class.java).run { cancel(GUARD); cancel(NOW) }
    }
}

object Locator {
    fun allowed(c: Context) = ContextCompat.checkSelfPermission(c, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    /** An older position never replaces a newer one. */
    private fun keep(store: Store, l: android.location.Location) = store.update { if (l.time < it.gpsAt && it.gpsAt <= System.currentTimeMillis()) it else it.copy(gpsLat = l.latitude, gpsLon = l.longitude, gpsAt = l.time) }
    /** Uses the last position Android already knows. It is kept on the phone and only compared with event places. */
    @SuppressLint("MissingPermission")
    fun refresh(c: Context, store: Store) {
        if (!store.settings.value.useGps || !allowed(c)) return
        val lm = c.getSystemService(LocationManager::class.java)
        keep(store, lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return)
    }
    /** A new position rewrites the whole state file, which must not happen on the main thread. */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
    fun current(c: Context, store: Store) { val app = c.applicationContext; worker.execute { runCatching { ask(app, store) } } }
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun ask(c: Context, store: Store) {
        refresh(c, store)
        if (!store.settings.value.useGps || !allowed(c)) return
        val lm = c.getSystemService(LocationManager::class.java)
        val p = lm.getProviders(true).firstOrNull { it == LocationManager.NETWORK_PROVIDER } ?: lm.getProviders(true).firstOrNull { it == LocationManager.GPS_PROVIDER } ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 30) lm.getCurrentLocation(p, null, worker) { l -> if (l != null) keep(store, l) }
            else lm.requestSingleUpdate(p, object : android.location.LocationListener {
                override fun onLocationChanged(l: android.location.Location) { worker.execute { keep(store, l) } }
                @Deprecated("Needed below Android 10") override fun onStatusChanged(p: String?, s: Int, b: android.os.Bundle?) {}
                override fun onProviderEnabled(p: String) {}
                override fun onProviderDisabled(p: String) {}
            }, android.os.Looper.getMainLooper())
        }
    }
}

object Labels {
    fun type(e: ProtestEvent, he: Boolean) = e.types.first().let { if (he) it.he else it.en }
    fun place(e: ProtestEvent, he: Boolean): String = Places[e.placeId]?.let { if (he) it.he else it.en }
        ?: if (e.placeId == Places.NATIONWIDE) (if (he) "ברחבי הארץ" else "Across Israel") else if (e.roads.isNotEmpty()) (if (he) "כביש " else "Road ") + e.roads.joinToString(", ") else if (he) "מיקום לא צוין" else "Place not stated"
    fun km(d: Double, he: Boolean) = (if (d < 10) "%.1f".format(java.util.Locale.US, d) else d.toInt().toString()) + if (he) " ק\"מ" else " km"
    fun whenText(e: ProtestEvent, now: Instant, he: Boolean): String {
        val st = e.status(now); val today = now.atZone(ISRAEL).toLocalDate(); val d = e.localDate
        val day = when (d) {
            // "Tomorrow at 19:00", written in the small hours: the hour is known, the day is not.
            null -> if (e.time != null) (if (he) "היום לא ברור" else "Day unclear") else ""; today -> if (he) "היום" else "Today"; today.plusDays(1) -> if (he) "מחר" else "Tomorrow"
            else -> d.format(DateTimeFormatter.ofPattern("EEE d.M", if (he) java.util.Locale("he") else java.util.Locale.ENGLISH))
        }
        val hours = e.time?.let { it + (e.endTime?.let { x -> "–$x" } ?: "") } ?: if (he) "שעה לא צוינה" else "time not stated"
        return if (st == Status.LIVE && (e.time == null || d == null)) (if (he) "עכשיו" else "Now") else listOf(day, hours).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
