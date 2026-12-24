package il.hafgana.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import il.hafgana.engine.*
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Home-screen widget: what is on or coming up near the user, and when that was last checked. */
class Widget : AppWidgetProvider() {
    override fun onUpdate(c: Context, m: AppWidgetManager, ids: IntArray) = ids.forEach { draw(c, m, it) }
    override fun onAppWidgetOptionsChanged(c: Context, m: AppWidgetManager, id: Int, o: Bundle) = draw(c, m, id)

    companion object {
        /** Call after each check and when language, place or radius change. Does nothing without a widget on the home screen. */
        fun update(c: Context) {
            val m = AppWidgetManager.getInstance(c) ?: return
            runCatching { m.getAppWidgetIds(ComponentName(c, Widget::class.java)).forEach { draw(c, m, it) } }
        }

        private fun draw(c: Context, m: AppWidgetManager, id: Int) {
            val o = m.getAppWidgetOptions(id)
            // A widget knows two heights: the lower one for landscape, the greater one for portrait.
            val font = c.resources.configuration.fontScale
            val low = rows(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT), font); val high = rows(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT), font)
            val store = Store.get(c); val now = Instant.now()
            m.updateAppWidget(id, if (low == high) views(c, store, high, now) else RemoteViews(views(c, store, low, now), views(c, store, high, now)))
        }
        /** Two lines of text need more than the usual 48 dp when the phone's font is large. */
        internal fun rows(heightDp: Int, font: Float = 1f): Int { val row = maxOf(48f, 36 * font); return if (heightDp <= 0) 3 else ((heightDp - 6 - row) / row).toInt().coerceIn(0, 8) }

        /** Events near the user's places, or all of them when no place is chosen: live first, then by day and distance. */
        fun events(s: Settings, st: State, now: Instant): List<ProtestEvent> =
            Ranker.sort(st.events.filter { it.status(now) <= Status.UPCOMING && Alerts.near(it, s, st) }, Sort.SMART, Alerts.anchors(s, st).firstOrNull(), now)

        fun views(c: Context, store: Store, rows: Int, now: Instant): RemoteViews {
            val s = store.settings.value; val st = store.state.value; val he = s.hebrew
            val list = events(s, st, now)
            val live = list.count { it.status(now) == Status.LIVE }
            val v = RemoteViews(c.packageName, R.layout.widget)
            // The language is chosen in the app, so the direction must not follow the phone.
            v.setInt(R.id.widget_root, "setLayoutDirection", if (he) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR)
            v.setTextViewText(R.id.widget_count, if (he) "$live עכשיו · ${list.size - live} צפויות" else "$live live · ${list.size - live} upcoming")
            v.setTextViewText(R.id.widget_checked, checked(st.lastScan, now, he))
            v.setContentDescription(R.id.widget_refresh, if (he) "בדוק עכשיו" else "Check now")
            v.setOnClickPendingIntent(R.id.widget_head, Notifier.open(c, null))
            // A tap on a widget may start the service from the background.
            v.setOnClickPendingIntent(R.id.widget_refresh, if (s.onboarded) PendingIntent.getForegroundService(c, 2, Intent(c, ScanService::class.java).putExtra("force", true), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT) else Notifier.open(c, null))
            v.removeAllViews(R.id.widget_rows)
            for (e in list.take(rows)) v.addView(R.id.widget_rows, RemoteViews(c.packageName, R.layout.widget_row).apply {
                val on = e.status(now) == Status.LIVE
                setImageViewResource(R.id.widget_mark, if (on) R.drawable.widget_live else R.drawable.widget_soon)
                setTextViewText(R.id.widget_title, "${Labels.type(e, he)} · ${Labels.place(e, he)}")
                val text = Alerts.text(e, s, st, now)
                // The colour alone must not carry the meaning.
                setTextViewText(R.id.widget_line, if (on && e.time != null) (if (he) "עכשיו · " else "Now · ") + text else text)
                setOnClickPendingIntent(R.id.widget_row, Notifier.open(c, e.id))
            })
            v.setViewVisibility(R.id.widget_empty, if (list.isEmpty() && rows > 0) View.VISIBLE else View.GONE)
            v.setTextViewText(R.id.widget_empty, if (st.lastScan == 0L) (if (he) "טרם נבדק" else "Not checked yet") else if (Alerts.anchors(s, st).isEmpty() || s.radiusKm == null) (if (he) "לא נמצאו כעת הפגנות" else "No demonstrations found right now") else if (he) "לא נמצאו הפגנות קרוב אליכם" else "No demonstrations found near you")
            return v
        }

        private fun checked(at: Long, now: Instant, he: Boolean): String {
            if (at == 0L) return if (he) "טרם נבדק" else "Not checked yet"
            val t = Instant.ofEpochMilli(at).atZone(ISRAEL)
            // An hour alone would make yesterday's check look current.
            return (if (he) "נבדק " else "Checked ") + t.format(DateTimeFormatter.ofPattern(if (t.toLocalDate() == now.atZone(ISRAEL).toLocalDate()) "HH:mm" else "d.M HH:mm"))
        }
    }
}
