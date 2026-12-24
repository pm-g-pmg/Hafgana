package il.hafgana.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.provider.Settings as Phone
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import il.hafgana.app.*
import il.hafgana.app.R

/** Grows by one each time the user comes back, e.g. from the phone's settings, so that permissions are read again. */
@Composable
fun rememberReturns(): Int {
    var n by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { n++ }
    return n
}

@SuppressLint("BatteryLife")
@Composable
internal fun RunningGroup(store: Store, s: Settings) = Group(R.drawable.ic_status_live, t("Is it running?", "האם זה עובד?")) {
    val c = LocalContext.current; val he = LocalHe.current; val scans = store.state.collectAsState().value.scans
    val r = remember(scans, s, rememberReturns()) { Diagnostics.report(c, store) }
    val own = Uri.parse("package:${c.packageName}")
    fun go(vararg tries: Intent) { tries.any { runCatching { c.startActivity(it) }.isSuccess } }
    val typical = r.typicalGapMin

    val good = r.rhythmHolds; val waiting = r.monitoring && typical == null; val p = LocalPalette.current
    Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        val tone = if (good) p.good else if (waiting || !r.monitoring) p.ended else p.unclear
        Glyph(if (good) R.drawable.ic_status_ended else if (waiting) R.drawable.ic_status_upcoming else R.drawable.ic_warning, null, 24.dp, tone.ink)
        Column(Modifier.weight(1f)) {
            Text(when {
                !r.monitoring -> t("No: background checking is off", "לא: הבדיקה ברקע כבויה")
                waiting -> t("Too early to tell", "מוקדם מדי לדעת")
                good -> t("Yes, about every ${Words.span(typical!!.toLong().coerceAtLeast(1), false)}", "כן, בערך כל ${Words.span(typical!!.toLong().coerceAtLeast(1), true)}")
                typical!! <= r.intervalMin + 2 -> t("Yes, but with long pauses", "כן, אך עם הפסקות ארוכות")
                else -> t("Yes, but not as often as chosen", "כן, אך לא בתדירות שנבחרה")
            }, style = MaterialTheme.typography.titleSmall)
            if (typical != null) Note(t("In the last 24 hours: ${r.scans.size} checks, ${r.successful} reached the sources. Usually ${Words.span(typical.toLong(), false)} apart, longest pause ${Words.span(r.longestGapMin!!.toLong(), false)}.",
                "ב-24 השעות האחרונות: ${r.scans.size} בדיקות, ${r.successful} מהן הגיעו למקורות. בדרך כלל כל ${Words.span(typical.toLong(), true)}, ההפסקה הארוכה ביותר ${Words.span(r.longestGapMin!!.toLong(), true)}.") +
                if (r.offline > 0) t(" Checks without a connection: ${r.offline}.", " בדיקות ללא חיבור: ${r.offline}.") else "")
        }
    }
    if (r.scans.size > 1) Timeline(r)

    Check(r.batteryExempt, t("Allowed to run in the background", "מורשה לפעול ברקע"), t("Android delays checks while the phone is idle", "אנדרואיד מעכב בדיקות כשהטלפון במנוחה")) { go(Intent(Phone.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, own), Intent(Phone.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
    // Exact timing comes with the background permission, so there is nothing separate to press.
    if (r.batteryExempt && !r.exactAlarms) Check(false, "", t("Android does not promise exact times; checks may be a few minutes late", "אנדרואיד אינו מבטיח זמנים מדויקים; בדיקות עשויות לאחר בכמה דקות"), null)
    if (s.alerts) Check(r.notificationsAllowed && r.alertChannelOn, t("Alerts can be shown", "ניתן להציג התראות"), t("Android is blocking this app's alerts", "אנדרואיד חוסם את ההתראות של האפליקציה")) { go(Intent(Phone.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Phone.EXTRA_APP_PACKAGE, c.packageName), Intent(Phone.ACTION_APPLICATION_DETAILS_SETTINGS, own)) }
    Check(r.online, t("Connected to the internet", "מחובר לאינטרנט"), t("No internet connection right now", "אין כעת חיבור לאינטרנט"), null)
    if (r.batterySaver) Check(false, "", t("Battery saver is on and can slow checks down", "חיסכון בסוללה פעיל ועלול להאט בדיקות")) { go(Intent(Phone.ACTION_BATTERY_SAVER_SETTINGS)) }
    if (r.dataSaver) Check(false, "", t("Data saver blocks checks on mobile data", "חוסך הנתונים חוסם בדיקות בגלישה סלולרית")) { go(Intent(Phone.ACTION_IGNORE_BACKGROUND_DATA_RESTRICTIONS_SETTINGS, own), Intent(Phone.ACTION_APPLICATION_DETAILS_SETTINGS, own)) }
}

@Composable
private fun Check(ok: Boolean, fine: String, problem: String, fix: (() -> Unit)?) = Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    val p = LocalPalette.current
    Glyph(if (ok) R.drawable.ic_check else R.drawable.ic_warning, null, 22.dp, if (ok) p.good.ink else p.unclear.ink)
    Text(if (ok) fine else problem, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    if (!ok && fix != null) FilledTonalButton(fix, Modifier.heightIn(min = 48.dp)) { Text(t("Fix", "תקן")) }
}

/** One mark per check over the last 24 hours; holes are pauses. The sentence above says the same in words. */
@Composable
private fun Timeline(r: HealthReport) {
    val p = LocalPalette.current; val track = MaterialTheme.colorScheme.surfaceContainerHigh; val now = remember(r) { System.currentTimeMillis() }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxWidth().height(28.dp)) {
            drawRoundRect(track, cornerRadius = CornerRadius(8.dp.toPx())); val w = 2.dp.toPx()
            for (x in r.scans) {
                val f = 1 - (now - x.at) / 86_400_000f; val at = 6.dp.toPx() + (size.width - 12.dp.toPx() - w) * if (layoutDirection == LayoutDirection.Ltr) f else 1 - f
                val h = size.height * if (x.ok > 0) .64f else .3f
                drawRoundRect(if (x.ok > 0) p.good.solid else p.unclear.solid, Offset(at, (size.height - h) / 2), Size(w, h), CornerRadius(w))
            }
        }
        Row(Modifier.padding(top = 3.dp)) { Text(t("24 hours ago", "לפני 24 שעות"), Modifier.weight(1f), MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall); Text(t("now", "עכשיו"), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall) }
    }
}
