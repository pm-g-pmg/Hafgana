package il.hafgana.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import il.hafgana.engine.*
import java.time.Instant
import java.time.format.DateTimeFormatter

/** Decides what the user hears about. Pure functions of settings, state and time. */
object Alerts {
    enum class Kind { NEW, LIVE, CANCELLED }

    /** Home or GPS, and the watched places. */
    fun anchors(s: Settings, st: State): List<Here> = listOfNotNull(Store.here(s, st)) + s.watched.mapNotNull { id -> Places[id]?.let { Here(it.lat, it.lon) } }

    /** Close enough to any of the user's places (always true without a place or with "all Israel"). */
    fun near(e: ProtestEvent, s: Settings, st: State): Boolean {
        val a = anchors(s, st); val r = s.radiusKm
        return r == null || a.isEmpty() || e.placeId == Places.NATIONWIDE || a.any { (Ranker.distance(e, it) ?: Double.MAX_VALUE) <= r }
    }

    /** What is due now. A known event is due again once when it starts and once when it is called off. */
    fun due(s: Settings, st: State, now: Instant): Map<Kind, List<ProtestEvent>> {
        val anchors = anchors(s, st).ifEmpty { listOf(null) }
        val today = now.atZone(ISRAEL).toLocalDate()
        return st.events.filter { it.reason !in s.mutedReasons }.mapNotNull { e ->
            val wanted = anchors.any { Ranker.shouldAlert(e, it, s.radiusKm, s.minConfidence, now) }
            val status = e.status(now)
            val kind = when {
                e.id !in st.alerted -> if (wanted) Kind.NEW else null
                status == Status.LIVE -> if (wanted && e.id !in st.alertedLive) Kind.LIVE else null
                status == Status.CANCELLED -> if (e.id !in st.alertedCancelled && (e.localDate ?: today) >= today && (e.start?.plusSeconds(3 * 3600) ?: now) >= now) Kind.CANCELLED else null
                else -> null
            }
            kind?.let { it to e }
        }.groupBy({ it.first }, { it.second })
    }

    fun title(e: ProtestEvent, now: Instant, he: Boolean): String = when (e.status(now)) {
        Status.CANCELLED -> if (he) "בוטל: " else "Cancelled: "; Status.LIVE -> if (he) "עכשיו: " else "Now: "; else -> ""
    } + "${Labels.type(e, he)} · ${Labels.place(e, he)}"

    fun text(e: ProtestEvent, s: Settings, st: State, now: Instant): String {
        val he = s.hebrew
        val home = Store.here(s, st)
        // Distance from home or GPS; if a watched place is the closer one, it is named.
        val best = s.watched.mapNotNull { Places[it] }.mapNotNull { p -> Ranker.distance(e, Here(p.lat, p.lon))?.let { p to it } }.minByOrNull { it.second }
        val own = Ranker.distance(e, home)
        val km = if (best != null && (own == null || best.second < own)) Labels.km(best.second, he) + (if (he) " מ" else " from ") + (if (he) best.first.he else best.first.en) else own?.let { Labels.km(it, he) }
        return listOfNotNull(Labels.whenText(e, now, he), km, (if (he) e.reason.he else e.reason.en).takeIf { e.reason != Reason.UNKNOWN }).joinToString(" · ")
    }

    /** "12 demonstrations near you tomorrow from 16:00" */
    fun digest(kind: Kind, list: List<ProtestEvent>, s: Settings, st: State, now: Instant): String {
        val he = s.hebrew; val n = list.size
        val near = if (s.radiusKm == null || anchors(s, st).isEmpty()) "" else if (he) " קרוב אליכם" else " near you"
        val head = if (he) "$n הפגנות$near" else "$n demonstrations$near"
        if (kind == Kind.CANCELLED) return if (he) "$n הפגנות$near בוטלו" else "$n demonstrations$near were cancelled"
        val live = list.count { it.status(now) == Status.LIVE }
        if (live == n) return if (he) "$head עכשיו" else "$head now"
        if (live > 0) return if (he) "$head, מהן $live עכשיו" else "$head, $live of them now"
        val today = now.atZone(ISRAEL).toLocalDate()
        val days = list.mapNotNull { it.localDate }.distinct().sorted()
        val day = days.firstOrNull()?.let { d ->
            when (d) { today -> if (he) "היום" else "today"; today.plusDays(1) -> if (he) "מחר" else "tomorrow"
                else -> if (he) "ב-" + d.format(DateTimeFormatter.ofPattern("d.M")) else "on " + d.format(DateTimeFormatter.ofPattern("d MMM", java.util.Locale.ENGLISH)) }
        } ?: return head
        val hour = list.filter { it.localDate == days[0] }.mapNotNull { it.time }.minOrNull()?.let { if (he) " מ-$it" else " from $it" } ?: ""
        return if (days.size == 1) "$head $day$hour" else if (he) "$head, הראשונה $day$hour" else "$head, the first $day$hour"
    }
}

object Notifier {
    private val hm = DateTimeFormatter.ofPattern("HH:mm").withZone(ISRAEL)
    /** Up to this many are shown one by one, more become a single summary. */
    const val SINGLE = 3
    private const val EVENT = 3
    private const val DIGEST = 4

    fun channels(c: Context) {
        val m = c.getSystemService(NotificationManager::class.java); val he = Store.get(c).settings.value.hebrew
        m.createNotificationChannel(NotificationChannel("run", if (he) "בדיקה ברקע" else "Background checking", NotificationManager.IMPORTANCE_LOW))
        m.createNotificationChannel(NotificationChannel("events", if (he) "הפגנות קרוב אליכם" else "Demonstrations near you", NotificationManager.IMPORTANCE_HIGH))
    }

    /** The address makes each event's intent distinct; extras alone are not compared by Android. */
    fun open(c: Context, id: String?): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).setData(Uri.fromParts("hafgana", id ?: "list", null)).putExtra("event", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun ongoing(c: Context, store: Store, offline: Boolean = false): Notification {
        val he = store.settings.value.hebrew; val st = store.state.value; val now = Instant.now()
        val live = st.events.count { it.status(now) == Status.LIVE }; val soon = st.events.count { it.status(now) == Status.UPCOMING }
        val last = if (st.lastScan == 0L) "–" else hm.format(Instant.ofEpochMilli(st.lastScan))
        return NotificationCompat.Builder(c, "run").setSmallIcon(R.drawable.ic_megaphone).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setShowWhen(false)
            .setContentTitle(if (he) "$live פעילות · $soon צפויות" else "$live live · $soon upcoming")
            .setContentText((if (offline) (if (he) "אין חיבור לאינטרנט · " else "No internet · ") else "") + if (he) "בדיקה אחרונה $last" else "Last checked $last").setContentIntent(open(c, null)).build()
    }

    private fun base(c: Context, title: String, text: String, loud: Boolean) = NotificationCompat.Builder(c, "events").setSmallIcon(R.drawable.ic_megaphone).setColor(c.getColor(R.color.brand))
        .setAutoCancel(true).setContentTitle(title).setContentText(text).setCategory(NotificationCompat.CATEGORY_EVENT).setSilent(!loud)

    /** Serialised: the service, the job and the notification listener may all arrive here at once. */
    @Synchronized fun alert(c: Context, store: Store, now: Instant = Instant.now()) {
        val s = store.settings.value; val st = store.state.value; val he = s.hebrew
        val m = c.getSystemService(NotificationManager::class.java)
        if (!m.areNotificationsEnabled()) return
        val due = if (s.alerts) Alerts.due(s, st, now) else emptyMap()
        val quiet = Quiet.active(s, now, Store.here(s, st))
        refresh(c, m, s, st, now, if (quiet) emptySet() else due.values.flatten().map { it.id }.toSet())
        if (!s.alerts) return
        if (quiet) { if (due.isNotEmpty() && !st.held) store.update { it.copy(held = true) }; return }
        if (due.isEmpty()) { if (st.held) store.update { it.copy(held = false) }; return }

        // Only the first notification of a round makes a sound.
        var loud = true
        val here = Store.here(s, st)
        val shown = m.activeNotifications.filter { it.id == DIGEST }.map { it.tag }.toSet()
        var digest = if (Alerts.Kind.NEW.name in shown) st.digest else emptySet()
        fun summary(kind: Alerts.Kind, list: List<ProtestEvent>, title: String) {
            val lines = Ranker.sort(list, Sort.SMART, here, now).map { "${Alerts.title(it, now, he)} · ${Labels.whenText(it, now, he)}" }
            val style = NotificationCompat.InboxStyle().also { b -> lines.take(6).forEach { b.addLine(it) }; if (lines.size > 6) b.setSummaryText(if (he) "ועוד ${lines.size - 6}" else "+${lines.size - 6} more") }
            m.notify(kind.name, DIGEST, base(c, title, lines.first(), loud).setStyle(style).setNumber(list.size).setContentIntent(open(c, null)).build()); loud = false
        }
        val all = due.values.flatten()
        if (st.held && all.size > 1) {
            summary(Alerts.Kind.NEW, all, if (due.keys == setOf(Alerts.Kind.NEW)) Alerts.digest(Alerts.Kind.NEW, all, s, st, now) else if (he) "${all.size} עדכונים מזמן השקט" else "${all.size} updates from quiet time")
            digest = all.map { it.id }.toSet()
        } else for (kind in Alerts.Kind.entries) {
            val list = due[kind] ?: continue
            if (list.size <= SINGLE) for (e in Ranker.sort(list, Sort.SMART, here, now)) { post(c, m, e, s, st, now, loud); loud = false }
            else {
                // A summary still on the screen is extended rather than replaced.
                val before = if (kind == Alerts.Kind.NEW) st.events.filter { it.id in digest && it.id !in list.map { x -> x.id } && it.status(now) <= Status.UPCOMING } else emptyList()
                val whole = list + before
                summary(kind, whole, Alerts.digest(kind, whole, s, st, now))
                if (kind == Alerts.Kind.NEW) digest = whole.map { it.id }.toSet()
            }
        }
        store.update { x ->
            val ids = x.events.map { it.id }.toSet()
            x.copy(alerted = (x.alerted + all.map { it.id }).intersect(ids), alertedLive = (x.alertedLive + all.filter { it.status(now) == Status.LIVE }.map { it.id }).intersect(ids),
                alertedCancelled = (x.alertedCancelled + due[Alerts.Kind.CANCELLED].orEmpty().map { it.id }).intersect(ids), digest = digest.intersect(ids), held = false)
        }
    }

    private fun post(c: Context, m: NotificationManager, e: ProtestEvent, s: Settings, st: State, now: Instant, loud: Boolean) {
        // The id itself is the tag, so two events can never replace one another.
        m.notify(e.id, EVENT, base(c, Alerts.title(e, now, s.hebrew), Alerts.text(e, s, st, now), loud).setContentIntent(open(c, e.id)).build())
    }

    /** Keeps what is on screen true, without a sound: new details are filled in, ended events are taken away. */
    private fun refresh(c: Context, m: NotificationManager, s: Settings, st: State, now: Instant, due: Set<String>) {
        for (n in m.activeNotifications) {
            if (n.id != EVENT || n.tag in due) continue
            val e = st.events.firstOrNull { it.id == n.tag }
            if (e == null || e.status(now) == Status.ENDED) { m.cancel(n.tag, EVENT); continue }
            val x = n.notification.extras
            if (x.getCharSequence(Notification.EXTRA_TITLE)?.toString() != Alerts.title(e, now, s.hebrew) || x.getCharSequence(Notification.EXTRA_TEXT)?.toString() != Alerts.text(e, s, st, now)) post(c, m, e, s, st, now, false)
        }
    }
}
