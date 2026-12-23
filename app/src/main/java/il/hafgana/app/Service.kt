package il.hafgana.app

import android.annotation.SuppressLint
import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.LocationManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import il.hafgana.engine.*
import kotlinx.coroutines.*
import java.time.Instant
import java.time.format.DateTimeFormatter

class App : Application() {
    val store by lazy { Store.get(this) }
    val scanner by lazy { Scanner(store, cacheDir) }
    override fun onCreate() { super.onCreate(); Notifier.channels(this) }
}

/** Woken by the alarm, by a reboot and by an app update. */
class WakeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { val s = Store.get(c).settings.value; if (s.onboarded && s.monitoring) ScanService.start(c) }
}

class ScanService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val store = Store.get(this)
        try {
            ServiceCompat.startForeground(this, 1, Notifier.ongoing(this, store), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        } catch (e: RuntimeException) { Log.w("Hafgana", "Foreground start refused", e); stopSelf(); return START_NOT_STICKY }
        if (!store.settings.value.monitoring) { stop(this); return START_NOT_STICKY }
        // Next wake-up first, so that a crash or kill during the scan cannot end the chain.
        schedule(this, store.settings.value.intervalMin)
        val lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hafgana:scan").apply { setReferenceCounted(false); acquire(120_000) }
        scope.launch {
            try {
                Locator.refresh(this@ScanService, store)
                withTimeoutOrNull(110_000) { (application as App).scanner.scan(i?.getBooleanExtra("force", false) ?: false) }
                Notifier.alert(this@ScanService, store)
                if (store.settings.value.monitoring) getSystemService(NotificationManager::class.java).notify(1, Notifier.ongoing(this@ScanService, store))
            } catch (e: CancellationException) { throw e } catch (e: Exception) { Log.e("Hafgana", "Scan failed", e) } finally { if (lock.isHeld) lock.release() }
        }
        return START_STICKY
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }

    companion object {
        private fun alarm(c: Context) = PendingIntent.getBroadcast(c, 1, Intent(c, WakeReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

        fun start(c: Context, force: Boolean = false) {
            // Android 12+ may refuse a start from the background; the alarm set earlier tries again.
            try { ContextCompat.startForegroundService(c, Intent(c, ScanService::class.java).putExtra("force", force)) }
            catch (e: IllegalStateException) { Log.w("Hafgana", "Start refused", e); schedule(c, Store.get(c).settings.value.intervalMin) }
        }
        fun stop(c: Context) { c.getSystemService(AlarmManager::class.java).cancel(alarm(c)); c.stopService(Intent(c, ScanService::class.java)) }

        @SuppressLint("MissingPermission", "ScheduleExactAlarm")
        fun schedule(c: Context, minutes: Int) {
            val am = c.getSystemService(AlarmManager::class.java)
            val at = SystemClock.elapsedRealtime() + minutes * 60_000L
            // Exact alarms need no extra permission once the app is exempt from battery optimisation.
            val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            try { if (exact) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(c)) else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(c)) }
            catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, alarm(c)) }
        }
    }
}

object Locator {
    fun allowed(c: Context) = ContextCompat.checkSelfPermission(c, android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    /** Uses the last position Android already knows. It is kept on the phone and only compared with event places. */
    @SuppressLint("MissingPermission")
    fun refresh(c: Context, store: Store) {
        if (!store.settings.value.useGps || !allowed(c)) return
        val lm = c.getSystemService(LocationManager::class.java)
        val l = lm.getProviders(true).mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time } ?: return
        store.update { it.copy(gpsLat = l.latitude, gpsLon = l.longitude) }
    }
    @SuppressLint("MissingPermission")
    fun current(c: Context, store: Store) {
        refresh(c, store)
        if (!store.settings.value.useGps || !allowed(c)) return
        val lm = c.getSystemService(LocationManager::class.java)
        val p = lm.getProviders(true).firstOrNull { it == LocationManager.NETWORK_PROVIDER } ?: lm.getProviders(true).firstOrNull { it == LocationManager.GPS_PROVIDER } ?: return
        if (Build.VERSION.SDK_INT >= 30) runCatching {
            lm.getCurrentLocation(p, null, ContextCompat.getMainExecutor(c)) { l -> if (l != null) store.update { it.copy(gpsLat = l.latitude, gpsLon = l.longitude) } }
        }
    }
}

object Notifier {
    private val hm = DateTimeFormatter.ofPattern("HH:mm").withZone(ISRAEL)
    fun channels(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel("run", "Background checking", NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel("events", "Demonstrations near you", NotificationManager.IMPORTANCE_HIGH))
    }
    private fun open(c: Context, id: String?) = PendingIntent.getActivity(c, id.hashCode(), Intent(c, MainActivity::class.java).putExtra("event", id).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun ongoing(c: Context, store: Store): Notification {
        val he = store.settings.value.hebrew; val st = store.state.value; val now = Instant.now()
        val live = st.events.count { it.status(now) == Status.LIVE }; val soon = st.events.count { it.status(now) == Status.UPCOMING }
        val last = if (st.lastScan == 0L) "–" else hm.format(Instant.ofEpochMilli(st.lastScan))
        return NotificationCompat.Builder(c, "run").setSmallIcon(R.drawable.ic_megaphone).setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
            .setContentTitle(if (he) "$live פעילות · $soon צפויות" else "$live live · $soon upcoming")
            .setContentText(if (he) "בדיקה אחרונה $last" else "Last checked $last").setContentIntent(open(c, null)).build()
    }

    fun alert(c: Context, store: Store) {
        val s = store.settings.value; val st = store.state.value; val now = Instant.now(); val here = store.here()
        val m = c.getSystemService(NotificationManager::class.java)
        if (!s.alerts || !m.areNotificationsEnabled()) return
        val due = st.events.filter { it.id !in st.alerted && Ranker.shouldAlert(it, here, s.radiusKm, s.minConfidence, now) }
        if (due.isEmpty()) return
        val shown = Ranker.sort(due, Sort.SMART, here, now)
        for (e in shown.take(5)) {
            val km = Ranker.distance(e, here)?.let { " · " + Labels.km(it, s.hebrew) } ?: ""
            m.notify(e.id.hashCode(), NotificationCompat.Builder(c, "events").setSmallIcon(R.drawable.ic_megaphone).setColor(c.getColor(R.color.brand)).setAutoCancel(true)
                .setContentTitle("${Labels.type(e, s.hebrew)} · ${Labels.place(e, s.hebrew)}")
                .setContentText("${Labels.whenText(e, now, s.hebrew)}$km · ${if (s.hebrew) e.reason.he else e.reason.en}")
                .setCategory(NotificationCompat.CATEGORY_EVENT).setContentIntent(open(c, e.id)).build())
        }
        if (shown.size > 5) m.notify(2, NotificationCompat.Builder(c, "events").setSmallIcon(R.drawable.ic_megaphone).setAutoCancel(true)
            .setContentTitle(if (s.hebrew) "ועוד ${shown.size - 5} אירועים" else "${shown.size - 5} more events").setContentIntent(open(c, null)).build())
        store.update { it.copy(alerted = (it.alerted + due.map { e -> e.id }).filter { id -> it.events.any { e -> e.id == id } }.toSet()) }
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
            null -> ""; today -> if (he) "היום" else "Today"; today.plusDays(1) -> if (he) "מחר" else "Tomorrow"
            else -> d.format(DateTimeFormatter.ofPattern("EEE d.M", if (he) java.util.Locale("he") else java.util.Locale.ENGLISH))
        }
        val hours = e.time?.let { it + (e.endTime?.let { x -> "–$x" } ?: "") } ?: if (he) "שעה לא צוינה" else "time not stated"
        return if (st == Status.LIVE && e.time == null) (if (he) "עכשיו" else "Now") else listOf(day, hours).filter { it.isNotEmpty() }.joinToString(" · ")
    }
}
