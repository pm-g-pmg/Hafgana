package il.hafgana.app

import android.app.NotificationManager
import android.app.AlarmManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Build
import android.os.PowerManager
import il.hafgana.engine.ProtestEvent.Companion.HOUR

/** Whether the promised rhythm really holds on this phone. Computed on the phone from its own log, never sent anywhere. */
data class HealthReport(
    val intervalMin: Int,
    /** Newest first, last 24 hours. */
    val scans: List<ScanRecord>,
    /** Checks that reached at least one source. */
    val successful: Int,
    val offline: Int,
    /** Usual and longest distance between two checks in minutes; null with fewer than two checks. The time since the last check counts. */
    val typicalGapMin: Int?, val longestGapMin: Int?,
    /** Gaps of more than twice the chosen interval. */
    val lateGaps: Int,
    val monitoring: Boolean, val batteryExempt: Boolean, val exactAlarms: Boolean,
    val notificationsAllowed: Boolean, val alertChannelOn: Boolean,
    val online: Boolean, val batterySaver: Boolean, val dataSaver: Boolean,
) {
    /** True when checks run about as often as chosen. Phones switched off for a while show as late gaps too. */
    val rhythmHolds: Boolean get() = monitoring && typicalGapMin != null && typicalGapMin <= intervalMin + 2 && lateGaps == 0
}

object Diagnostics {
    fun report(c: Context, store: Store = Store.get(c), now: Long = System.currentTimeMillis()): HealthReport {
        val s = store.settings.value
        val scans = store.state.value.scans.filter { now - it.at in 0..24 * HOUR }.sortedByDescending { it.at }
        val gaps = if (scans.size < 2) emptyList() else scans.zipWithNext { a, b -> a.at - b.at }
        val open = scans.firstOrNull()?.let { now - it.at } ?: 0
        val nm = c.getSystemService(NotificationManager::class.java)
        val pm = c.getSystemService(PowerManager::class.java)
        fun min(ms: Long) = ((ms + 30_000) / 60_000).toInt()
        return HealthReport(
            s.interval(Net.metered(c)), scans, scans.count { it.ok > 0 }, scans.count { !it.online },
            gaps.sorted().getOrNull(gaps.size / 2)?.let(::min), if (gaps.isEmpty()) null else min(maxOf(gaps.max(), open)),
            (gaps + open).count { it > 2 * s.interval(s.lessOnMobile) * 60_000L },
            s.monitoring, pm.isIgnoringBatteryOptimizations(c.packageName), Build.VERSION.SDK_INT < 31 || c.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
            nm.areNotificationsEnabled(), nm.getNotificationChannel("events")?.importance != NotificationManager.IMPORTANCE_NONE,
            Net.online(c), pm.isPowerSaveMode,
            c.getSystemService(ConnectivityManager::class.java).restrictBackgroundStatus == ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED,
        )
    }
}
