package il.hafgana.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import il.hafgana.engine.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AlertTest {
    private val c: Context get() = RuntimeEnvironment.getApplication()
    private val store get() = Store.get(c)
    private val nm get() = c.getSystemService(NotificationManager::class.java)
    private fun at(s: String): Instant = LocalDateTime.parse(s).atZone(ISRAEL).toInstant()
    /** A Wednesday. */
    private val noon = at("2026-12-23T12:00:00")

    @Before fun reset() { nm.cancelAll(); store.edit { Settings(homeCity = "bnei_brak", onboarded = true, radiusKm = 25) }; store.update { State() } }

    private fun plan(id: String, date: String = "2026-12-24", time: String? = "19:00", place: String = "geha", reason: Reason = Reason.DRAFT) = event(id, place, noon, reason) { copy(date = date, time = time) }
    private fun events(vararg e: ProtestEvent) = store.update { it.copy(events = e.toList()) }
    private fun change(id: String, f: ProtestEvent.() -> ProtestEvent) = store.update { s -> s.copy(events = s.events.map { if (it.id == id) it.f() else it }) }
    private fun alert(now: Instant) = Notifier.alert(c, store, now)
    private fun shown() = nm.activeNotifications.toList()
    private fun titles() = shown().map { it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() }
    /** Notification.Builder leaves silent ones in a group whose summary alone would alert. */
    private fun loud() = shown().filter { it.notification.groupAlertBehavior != Notification.GROUP_ALERT_SUMMARY }

    @Test fun fiftyJunctionsAreOneNotification() {
        val junctions = Places.all.filter { it.kind == "junction" && Places.distanceKm(it.lat, it.lon, Places["bnei_brak"]!!.lat, Places["bnei_brak"]!!.lon) < 25 }.take(12)
        events(*junctions.mapIndexed { i, p -> plan("e$i", time = if (i == 3) "16:00" else "19:00", place = p.id) }.toTypedArray()); alert(noon)
        assertEquals(listOf("${junctions.size} demonstrations near you tomorrow from 16:00"), titles())
        assertEquals(junctions.size, store.state.value.alerted.size); alert(noon); assertEquals(1, shown().size)
        // More of them, while the first summary is still there
        store.update { it.copy(events = it.events + (1..4).map { n -> plan("n$n") }) }; alert(noon)
        assertEquals(listOf("${junctions.size + 4} demonstrations near you tomorrow from 16:00"), titles())
        // All begin: again one message.
        alert(at("2026-12-24T19:05:00")); assertEquals(1, loud().count { it.tag == "LIVE" }); assertTrue(shown().size <= 2)
    }

    @Test fun digestWording() {
        val s = store.settings.value; val st = State()
        fun d(k: Alerts.Kind, he: Boolean, vararg e: ProtestEvent, set: Settings = s) = Alerts.digest(k, e.toList(), set.copy(hebrew = he), st, noon)
        val a = plan("a"); val b = plan("b", "2026-12-23", "18:00"); val live = event("l", now = noon) { copy(liveSeen = noon.toEpochMilli()) }
        assertEquals("2 הפגנות קרוב אליכם מחר מ-19:00", d(Alerts.Kind.NEW, true, a, a)); assertEquals("2 demonstrations near you, the first today from 18:00", d(Alerts.Kind.NEW, false, a, b))
        assertEquals("2 demonstrations near you, 1 of them now", d(Alerts.Kind.NEW, false, a, live)); assertEquals("1 demonstration now", d(Alerts.Kind.LIVE, false, live, set = s.copy(radiusKm = null)))
        assertEquals("2 demonstrations near you were cancelled", d(Alerts.Kind.CANCELLED, false, a, b)); assertEquals("1 demonstration near you on 30 Dec", d(Alerts.Kind.NEW, false, plan("c", "2026-12-30", null)))
    }

    @Test fun summaryOnScreenStaysTrueOverMidnightAndGoesAtTheEnd() {
        events(*(1..5).map { plan("e$it", time = "16:00", place = listOf("geha", "kaplan", "bnei_brak", "tel_aviv", "ramat_gan")[it - 1]) }.toTypedArray()); alert(noon)
        assertEquals(listOf("5 demonstrations near you tomorrow from 16:00"), titles())
        alert(at("2026-12-24T08:00:00")); assertEquals(listOf("5 demonstrations near you today from 16:00"), titles()); assertTrue("corrected without a sound", loud().isEmpty())
        change("e1") { copy(cancelled = true) }; alert(at("2026-12-24T08:05:00")); assertTrue(titles().toString(), "4 demonstrations near you today from 16:00" in titles())
        alert(at("2026-12-24T16:05:00")); assertEquals("one summary, of what has begun", 1, shown().count { it.tag in setOf("NEW", "LIVE") }); assertTrue("4 demonstrations near you now" in titles())
        alert(at("2026-12-24T20:00:00")); assertTrue(titles().toString(), titles().none { "now" in it })
        // Dismissed summaries are not brought back.
        nm.cancelAll(); alert(at("2026-12-24T20:05:00")); assertTrue(shown().isEmpty())
    }

    @Test fun homeStillCountsWhileGpsIsUsed() {
        // The position is only renewed when the app is opened: a trip to Eilat must not silence home for the days after it.
        val eilat = Places["eilat"]!!; store.edit { it.copy(useGps = true) }; store.update { it.copy(gpsLat = eilat.lat, gpsLon = eilat.lon, gpsAt = 1) }
        events(plan("a"), plan("b", place = "eilat")); alert(noon); assertEquals(setOf("a", "b"), shown().map { it.tag }.toSet())
        assertTrue(shown().single { it.tag == "a" }.notification.extras.getCharSequence(Notification.EXTRA_TEXT)!!.contains("km from Bnei Brak"))
    }

    @Test fun yesterdaysCheckIsShownWithItsDate() {
        fun line() = Notifier.ongoing(c, store).extras.getCharSequence(Notification.EXTRA_TEXT).toString()
        store.update { it.copy(lastScan = System.currentTimeMillis() - 30 * 3_600_000L) }; assertTrue(line(), Regex("Last checked \\d+\\.\\d+ \\d\\d:\\d\\d").matches(line()))
        store.update { it.copy(lastScan = System.currentTimeMillis()) }; assertTrue(line(), Regex("Last checked \\d\\d:\\d\\d").matches(line()))
    }

    @Test fun onlyTheFirstOfARoundMakesASound() { events(plan("a"), plan("b", place = "kaplan")); alert(noon); assertEquals(2, shown().size); assertEquals(1, loud().size) }

    @Test fun startAndCancellationAreToldOnceEach() {
        events(plan("a"), plan("b", place = "kaplan")); alert(noon); nm.cancelAll()
        alert(at("2026-12-24T10:00:00")); assertEquals(0, shown().size)
        change("b") { copy(cancelled = true) }; alert(at("2026-12-24T11:00:00")); assertEquals(1, shown().size); assertTrue(titles()[0].startsWith("Cancelled: ")); nm.cancelAll()
        alert(at("2026-12-24T19:01:00")); assertEquals(1, shown().size); assertTrue(titles()[0].startsWith("Now: ")); nm.cancelAll()
        alert(at("2026-12-24T19:06:00")); assertEquals(0, shown().size)
    }

    @Test fun liveFromTheStartIsToldOnlyOnce() { events(event("l", now = noon) { copy(liveSeen = noon.toEpochMilli()) }); alert(noon); nm.cancelAll(); alert(noon.plusSeconds(300)); assertEquals(0, shown().size) }
    @Test fun unknownCancelledEventIsNoNews() { events(plan("a").copy(cancelled = true)); alert(noon); assertEquals(0, shown().size) }

    @Test fun shownNotificationIsCorrectedSilentlyAndRemovedAtTheEnd() {
        events(plan("a")); alert(noon); change("a") { copy(time = "20:00") }; alert(noon.plusSeconds(300))
        val n = shown().single(); assertTrue(n.notification.extras.getCharSequence(Notification.EXTRA_TEXT)!!.contains("20:00")); assertTrue(loud().isEmpty())
        alert(at("2026-12-25T02:00:00")); assertEquals(0, shown().size)
    }

    @Test fun equalHashesDoNotCollide() {
        val a = "Aa|x"; val b = "BB|x"; assertEquals(a.hashCode(), b.hashCode())
        events(plan(a), plan(b, place = "kaplan")); alert(noon); assertEquals(setOf(a, b), shown().map { it.tag }.toSet())
        for (n in shown()) assertEquals(n.tag, shadowOf(n.notification.contentIntent).savedIntent.getStringExtra("event"))
        assertTrue(shown().all { shadowOf(it.notification.contentIntent).flags and android.app.PendingIntent.FLAG_IMMUTABLE != 0 })
    }

    @Test fun watchedPlacesCountToo() {
        events(plan("h", place = "horev")); alert(noon); assertEquals(0, shown().size)
        store.edit { it.copy(watched = listOf("haifa")) }; alert(noon); assertEquals(1, shown().size)
        assertTrue(shown()[0].notification.extras.getCharSequence(Notification.EXTRA_TEXT)!!.contains("km from Haifa"))
        // Without a home only the watched places count.
        val s = Settings(watched = listOf("haifa"), radiusKm = 10); val st = State(events = listOf(plan("h", place = "horev"), plan("g")))
        assertEquals(listOf("h"), Alerts.due(s, st, noon)[Alerts.Kind.NEW]!!.map { it.id }); assertEquals(2, Alerts.due(s.copy(watched = emptyList()), st, noon)[Alerts.Kind.NEW]!!.size)
        assertEquals("unknown place ids are ignored", 2, Alerts.due(s.copy(watched = listOf("nowhere")), st, noon)[Alerts.Kind.NEW]!!.size)
    }

    @Test fun mutedReasons() { store.edit { it.copy(mutedReasons = setOf(Reason.DRAFT)) }; events(plan("a"), plan("b", place = "kaplan", reason = Reason.HOSTAGES)); alert(noon); assertEquals(listOf("b"), shown().map { it.tag }) }

    @Test fun shabbatIsSilentThenOneSummaryOfWhatIsStillRelevant() {
        store.edit { it.copy(shabbatQuiet = true) }
        events(plan("known", "2026-12-27")); alert(at("2026-12-25T10:00:00")); nm.cancelAll()
        store.update { it.copy(events = it.events + listOf(plan("gone", "2026-12-26", "11:00"), plan("m1", "2026-12-26", "20:00"), plan("m2", "2026-12-26", "19:30", "kaplan"))) }
        change("known") { copy(cancelled = true) }
        alert(at("2026-12-25T18:00:00")); alert(at("2026-12-26T12:00:00")); assertEquals(0, shown().size); assertTrue(store.state.value.held); assertFalse("m1" in store.state.value.alerted)
        alert(at("2026-12-26T17:40:00")); assertEquals(1, shown().size); assertEquals(listOf("3 updates from quiet time"), titles()); assertEquals(1, loud().size)
        assertEquals(setOf("m1", "m2", "known"), store.state.value.digest); assertFalse(store.state.value.held); nm.cancelAll()
        alert(at("2026-12-26T17:45:00")); assertEquals(0, shown().size)
    }

    @Test fun quietNight() {
        store.edit { it.copy(quietFrom = 22, quietTo = 7) }; events(plan("a", "2026-12-24", "08:00")); alert(at("2026-12-23T23:30:00")); assertEquals(0, shown().size)
        alert(at("2026-12-24T07:01:00")); assertEquals(listOf("a"), shown().map { it.tag }); assertEquals(1, loud().size)
    }

    @Test fun alertsOffOrBlockedMarkNothing() {
        events(plan("a")); store.edit { it.copy(alerts = false) }; alert(noon); assertTrue(store.state.value.alerted.isEmpty())
        store.edit { it.copy(alerts = true) }; shadowOf(nm).setNotificationsEnabled(false); alert(noon); assertTrue(store.state.value.alerted.isEmpty())
        shadowOf(nm).setNotificationsEnabled(true); alert(noon); assertEquals(1, shown().size)
    }

    // ---- share and calendar ----
    @Test fun shareText() {
        val e = plan("a").copy(legal = Legal.LICENSED, roads = listOf("4"), sources = listOf(SourceRef("WhatsApp group", Category.LOCAL, "notification:whatsapp/1", "s", 2), SourceRef("ynet", Category.NEWS, "https://ynet.co.il/a", "s", 1)))
        val t = Actions.text(e, false, noon)
        for (x in listOf("24.12.2026 19:00", "Geha", "Reported licensed", "https://ynet.co.il/a", "https://www.google.com/maps/search/?api=1&query=32.", "Detected automatically", "Draft law")) assertTrue("$x in\n$t", x in t)
        assertFalse("notification:" in t); assertTrue("בדקו במקור" in Actions.text(e, true, noon)); assertTrue("time not stated" in Actions.text(e.copy(time = null), false, noon))
        Actions.share(c, e, false); val i = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity; assertEquals(Intent.ACTION_CHOOSER, i.action); assertTrue(i.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    @Test fun calendar() {
        fun begin(i: Intent) = i.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0)
        fun end(i: Intent) = i.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0)
        val timed = Actions.calendarIntent(plan("a").copy(endTime = "00:30"), false, noon)
        assertEquals(Intent.ACTION_INSERT, timed.action); assertEquals(at("2026-12-24T19:00:00").toEpochMilli(), begin(timed)); assertEquals(at("2026-12-25T00:30:00").toEpochMilli(), end(timed)); assertFalse(timed.hasExtra(CalendarContract.EXTRA_EVENT_ALL_DAY))
        val day = Actions.calendarIntent(plan("a", time = null), true, noon)
        assertTrue(day.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)); assertEquals(LocalDateTime.parse("2026-12-24T00:00:00").toInstant(ZoneOffset.UTC).toEpochMilli(), begin(day))
        shadowOf(RuntimeEnvironment.getApplication()).checkActivities(true); Actions.calendar(c, plan("a"), false) // no calendar app: a message, no crash
        assertEquals("No app found for this", org.robolectric.shadows.ShadowToast.getTextOfLatestToast())
    }

    @Test fun onlyWebAddressesOpen() {
        for (u in listOf("javascript:alert(1)", "file:///data/data/il.hafgana.radar/files/settings.json", "content://x/y", "intent://x#Intent;end", "tel:123", "notification:whatsapp/1", "", "https://")) assertFalse(u, Actions.open(c, u, false))
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity); assertTrue(Actions.open(c, "https://ynet.co.il/a", false)); assertEquals("ynet.co.il", shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity.data!!.host)
    }

    /** "Tomorrow at 19:00", written at one in the night. */
    @Test fun anHourWithoutADay() {
        val e = event("u", now = noon) { copy(time = "19:00") }; events(e); alert(noon); assertTrue(shown().isEmpty()); assertEquals(Status.UNKNOWN, e.status(noon))
        assertEquals("Day unclear · 19:00", Labels.whenText(e, noon, false)); assertEquals("היום לא ברור · 19:00", Labels.whenText(e, noon, true)); assertEquals("Now", Labels.whenText(e.copy(liveSeen = noon.toEpochMilli()), noon, false))
        assertTrue("When: date unclear, 19:00 (Time unclear)" in Actions.text(e, false, noon)); assertTrue(Widget.events(store.settings.value, store.state.value, noon).isEmpty())
        assertTrue(Actions.calendarIntent(e, false, noon).getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false))
    }
}
