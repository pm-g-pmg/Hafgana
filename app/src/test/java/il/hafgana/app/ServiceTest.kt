package il.hafgana.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import il.hafgana.engine.*
import okhttp3.mockwebserver.*
import org.junit.*
import org.junit.Assert.*
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServiceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = RuntimeEnvironment.getApplication() as App
    private val store get() = Store.get(app)
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val jobs get() = app.getSystemService(JobScheduler::class.java)
    private val server = MockWebServer()
    private var net = true

    @Before fun reset() {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = MockResponse().setBody("<rss><channel></channel></rss>") }; server.start()
        store.edit { Settings(homeCity = "bnei_brak", onboarded = true) }; store.update { State() }; ScanService.lastCheck = 0
        SystemClock.setCurrentTimeMillis(System.currentTimeMillis())
        // An empty search result is a normal answer.
        app.testScanner = Scanner(store, tmp.newFolder(), listOf(Feed("g", "g", Kind.GOOGLE, Category.NEWS, server.url("/g").toString(), listOf("g"))), online = { net })
    }
    @After fun stop() { live?.destroy(); runCatching { server.shutdown() } }
    private var live: org.robolectric.android.controller.ServiceController<ScanService>? = null
    private fun service(i: Intent? = Intent()): ScanService { val s = live ?: Robolectric.buildService(ScanService::class.java).create().also { live = it }; s.get().onStartCommand(i, 0, 1); return s.get() }
    private fun until(what: String, ok: () -> Boolean) { val end = System.nanoTime() + 10_000_000_000; while (!ok()) { if (System.nanoTime() > end) fail(what); Thread.sleep(20); shadowOf(android.os.Looper.getMainLooper()).idle() } }
    private fun scans() = store.state.value.scans.size

    @Test fun alarmIsSetBeforeTheScanAndTheServiceStays() {
        val s = Robolectric.buildService(ScanService::class.java).create().also { live = it }.get()
        assertEquals(android.app.Service.START_STICKY, s.onStartCommand(null, 0, 1)) // null: restarted by Android after a kill
        val a = alarms.peekNextScheduledAlarm()!!; assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, a.type)
        assertEquals(5 * 60_000.0, (a.triggerAtTime - SystemClock.elapsedRealtime()).toDouble(), 2000.0); assertTrue(a.isAllowWhileIdle)
        assertNotNull(jobs.getPendingJob(ScanJob.GUARD)); assertTrue(jobs.getPendingJob(ScanJob.GUARD)!!.isPersisted)
        until("scan") { scans() == 1 && !store.scanning.value }; until("wake lock released") { ShadowPowerManager.getLatestWakeLock()?.isHeld == false }
        assertFalse(shadowOf(s).isStoppedBySelf); assertEquals("specialUse", android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, s.foregroundServiceType)
    }

    private fun connected() { val cm = app.getSystemService(ConnectivityManager::class.java); shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) }) }
    private fun phonesServer(answer: (Int) -> MockResponse): MockWebServer { var n = 0; return MockWebServer().apply { dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest) = if ("wait=0" in request.path!!) MockResponse().setResponseCode(204).setHeader("X-Age", "0") else answer(n++) }; start() } }

    @Test fun newsFromTheServerArrivesWithoutACheck() {
        val e = """{"id":"n","placeId":"bnei_brak","date":null,"time":null,"endTime":null,"types":["ROAD_BLOCK"],"reason":"DRAFT","organizers":[],"legal":"NOT_STATED","legalEvidence":null,"roads":[],"tense":"NOW","liveSeen":${System.currentTimeMillis()},"endedSeen":null,"cancelled":false,"sources":[{"outlet":"A","category":"NEWS","url":"https://a.b/1","snippet":"x","published":${System.currentTimeMillis()}}],"firstSeen":1}"""
        val s = phonesServer { if (it == 0) MockResponse().setHeader("X-Age", "0").setBody("""{"rev":"1","events":[$e]}""") else MockResponse().setHeadersDelay(30, java.util.concurrent.TimeUnit.SECONDS) }
        val before = server.requestCount; connected()
        try {
            store.edit { it.copy(serverUrl = s.url("/").toString()) }; shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS); service()
            until("news") { store.state.value.events.any { it.id == "n" } }; until("alert") { "n" in store.state.value.alerted }
            assertEquals("the phone leaves the sources to the server", before, server.requestCount)
        } finally { live?.destroy(); live = null; runCatching { s.shutdown() } }
    }

    @Test fun withoutAnAnswerFromTheServerThePhoneChecksItself() {
        val s = MockWebServer().apply { start() }; val url = s.url("/").toString(); s.shutdown(); connected()
        store.edit { it.copy(serverUrl = url) }; service(); until("own check") { scans() == 1 && server.requestCount > 0 }; assertNotNull(store.state.value.server.error)
    }

    @Test fun aRunningServiceIsUsedDirectly() {
        service(); until("scan") { scans() == 1 && !store.scanning.value }; while (shadowOf(app).nextStartedService != null) { /* clear */ }
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5)); assertTrue(ScanService.start(app)); until("second") { scans() == 2 }
        assertNull("no new start that Android 12+ could refuse", shadowOf(app).nextStartedService)
    }

    @Test fun openingTheAppRepeatedlyDoesNotScanAgain() {
        service(); until("scan") { scans() == 1 && !store.scanning.value }; ShadowSystemClock.advanceBy(Duration.ofSeconds(60)); service(); Thread.sleep(300); assertEquals(1, scans())
        assertEquals("the rhythm is kept", 4 * 60_000.0, (alarms.peekNextScheduledAlarm()!!.triggerAtTime - SystemClock.elapsedRealtime()).toDouble(), 2000.0)
        service(Intent().putExtra("force", true)); until("check now") { scans() == 2 }
    }

    @Test fun checkNowWorksWhileMonitoringIsOff() {
        store.edit { it.copy(monitoring = false) }; val s = service(Intent().putExtra("force", true)); until("scan") { scans() == 1 }; until("ends") { shadowOf(s).isStoppedBySelf }
        assertNull(alarms.peekNextScheduledAlarm())
    }

    @Test fun theFirstCheckSavesWhatIsReadDirectlyFirst() {
        val seen = java.util.Collections.synchronizedList(mutableListOf<Pair<String, Long>>())
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { seen += request.path!! to store.state.value.lastScan; return MockResponse().setBody("<rss><channel><item><title>שלום</title><link>https://a.b/1</link><pubDate>${java.time.ZonedDateTime.now().format(java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)}</pubDate></item></channel></rss>") } }
        app.testScanner = Scanner(store, tmp.newFolder(), listOf(Feed("g", "g", Kind.GOOGLE, Category.NEWS, server.url("/g").toString(), listOf("g")), Feed("r", "r", Kind.RSS, Category.NEWS, server.url("/r").toString(), listOf("r"))))
        service(); until("scan") { scans() == 1 && !store.scanning.value }
        assertEquals("/r", seen[0].first); assertTrue("saved before the searches", seen.first { it.first == "/g" }.second > 0)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(5)); seen.clear(); service(); until("second") { scans() == 2 && !store.scanning.value }; assertEquals("later checks run once", 1, seen.count { it.first == "/r" })
    }

    @Test fun switchedOffBeforeTheServiceIsUp() {
        // The start is still on its way when checking is switched off: Android must see the notification before the service ends.
        assertTrue(ScanService.start(app)); store.edit { it.copy(monitoring = false) }; ScanService.stop(app)
        assertNull("not taken back from outside", shadowOf(app).nextStoppedService)
        val s = Robolectric.buildService(ScanService::class.java).create().also { live = it }.get(); assertNotNull(shadowOf(s).lastForegroundNotification)
        s.onStartCommand(Intent(), 0, 1); assertTrue(shadowOf(s).isStoppedBySelf); assertNull(alarms.peekNextScheduledAlarm()); assertEquals(0, scans())
    }

    @Test fun offlineIsRetriedAsSoonAsTheNetworkIsBack() {
        net = false; service(); until("offline") { scans() == 1 && !store.scanning.value }; assertEquals(0L, store.state.value.lastScan); Thread.sleep(200)
        val cm = app.getSystemService(ConnectivityManager::class.java); net = true
        val caps = ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) }
        shadowOf(cm).networkCallbacks.toList().forEach { it.onCapabilitiesChanged(cm.activeNetwork!!, caps) }
        until("rescan") { store.state.value.lastScan > 0 }; assertEquals(1, store.state.value.scans.count { it.online })
        Thread.sleep(200); shadowOf(cm).networkCallbacks.toList().forEach { it.onCapabilitiesChanged(cm.activeNetwork!!, caps) }; Thread.sleep(300); assertEquals("not for every change of signal", 1, store.state.value.scans.count { it.online })
        live!!.destroy(); live = null; assertTrue(shadowOf(cm).networkCallbacks.isEmpty())
    }

    @Test fun bootUpdateAndClock() {
        for (a in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            assertTrue(a, app.packageManager.queryBroadcastReceivers(Intent(a), 0).any { it.activityInfo.name == WakeReceiver::class.java.name })
            WakeReceiver().onReceive(app, Intent(a)); assertEquals(ScanService::class.java.name, shadowOf(app).nextStartedService.component!!.className)
        }
        store.edit { it.copy(onboarded = false) }; WakeReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED)); assertNull(shadowOf(app).nextStartedService)
        store.edit { it.copy(onboarded = true, monitoring = false) }; WakeReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED)); assertNull(shadowOf(app).nextStartedService)
    }

    @Test fun refusedStartFallsBackToAJob() {
        val refusing = object : android.content.ContextWrapper(app) { override fun startForegroundService(i: Intent?): ComponentName = throw android.app.ForegroundServiceStartNotAllowedException("background") }
        assertFalse(ScanService.start(refusing)); assertNotNull(alarms.peekNextScheduledAlarm()); assertNotNull(jobs.getPendingJob(ScanJob.GUARD)); assertTrue(jobs.getPendingJob(ScanJob.NOW)!!.isExpedited)
        ScanService.stop(app); assertNull(alarms.peekNextScheduledAlarm()); assertTrue(jobs.allPendingJobs.isEmpty())
    }

    @Test @Suppress("DEPRECATION") fun jobsDoNotWaitForGooglesConnectionTest() {
        jobs.schedule(android.app.job.JobInfo.Builder(ScanJob.GUARD, ComponentName(app, ScanJob::class.java)).setRequiredNetworkType(android.app.job.JobInfo.NETWORK_TYPE_ANY).setPeriodic(15 * 60_000L).build())
        ScanJob.guard(app); ScanJob.now(app)
        for (id in listOf(ScanJob.GUARD, ScanJob.NOW)) assertEquals("also after an update", android.app.job.JobInfo.NETWORK_TYPE_NONE, jobs.getPendingJob(id)!!.networkType)
    }

    /** JobParameters has no public constructor. */
    private fun params(id: Int): android.app.job.JobParameters {
        val p = org.robolectric.shadow.api.Shadow.newInstanceOf(android.app.job.JobParameters::class.java)
        android.app.job.JobParameters::class.java.getDeclaredField("jobId").apply { isAccessible = true }.setInt(p, id); return p
    }

    @Test fun theJobScansByItself() {
        val j = Robolectric.buildService(ScanJob::class.java).create().get(); val p = params(ScanJob.NOW)
        assertTrue(j.onStartJob(p)); until("scan") { scans() == 1 && !store.scanning.value }
        ScanService.lastCheck = SystemClock.elapsedRealtime(); assertFalse("healthy chain: nothing to do", j.onStartJob(params(ScanJob.GUARD))); assertNull(shadowOf(app).nextStartedService)
        ShadowSystemClock.advanceBy(Duration.ofMinutes(20)); assertFalse(j.onStartJob(params(ScanJob.GUARD))); assertNotNull("broken chain: started again", shadowOf(app).nextStartedService)
    }

    // ---- diagnostics ----
    @Test fun report() {
        val now = System.currentTimeMillis(); val min = 60_000L
        fun log(vararg ago: Int) = store.update { s -> s.copy(scans = ago.sortedDescending().map { ScanRecord(now - it * min, 10, 0, true) }) }
        log(2, 7, 12, 17); shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true)
        Diagnostics.report(app, store, now).let { assertEquals(5, it.typicalGapMin); assertEquals(5, it.longestGapMin); assertEquals(0, it.lateGaps); assertTrue(it.rhythmHolds && it.batteryExempt && it.notificationsAllowed && it.alertChannelOn); assertEquals(4, it.successful) }
        log(2, 7, 70, 75, 80, 26 * 60); Diagnostics.report(app, store, now).let { assertEquals(63, it.longestGapMin); assertEquals(1, it.lateGaps); assertFalse(it.rhythmHolds); assertEquals("a day only", 5, it.scans.size) }
        log(40, 45, 50); assertEquals("silent since", 40, Diagnostics.report(app, store, now).longestGapMin)
        store.update { it.copy(scans = emptyList()) }; Diagnostics.report(app, store, now).let { assertNull(it.typicalGapMin); assertFalse(it.rhythmHolds) }
    }

    // ---- widget ----
    private fun render(rows: Int): ViewGroup = Widget.views(app, store, rows, Instant.now()).apply(app, FrameLayout(app)) as ViewGroup
    private fun texts(v: View): List<String> = if (v.visibility != View.VISIBLE) emptyList() else if (v is TextView) listOf(v.text.toString()) else if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else emptyList()

    private fun widgetEvents() { val now = Instant.now(); store.update { it.copy(lastScan = now.toEpochMilli(), events = listOf(event("up", "kaplan", now) { copy(date = now.atZone(ISRAEL).toLocalDate().plusDays(1).toString(), time = "19:00") }, event("live", "geha", now) { copy(liveSeen = now.toEpochMilli()) }, event("far", "horev", now) { copy(liveSeen = now.toEpochMilli()) })) } }

    @Test @Config(sdk = [26, 34]) fun widgetShowsWhatIsNear() {
        widgetEvents(); val v = render(5); val t = texts(v)
        assertEquals("1 live · 1 upcoming", t[0]); assertTrue(t[1].startsWith("Checked ")); assertTrue(t[2].contains("Geha")); assertFalse(t.any { "Horev" in it }); assertEquals(View.LAYOUT_DIRECTION_LTR, v.layoutDirection)
        v.findViewById<ViewGroup>(R.id.widget_rows).getChildAt(0).performClick(); shadowOf(app).nextStartedActivity.let { assertEquals("live", it.getStringExtra("event")); assertEquals(MainActivity::class.java.name, it.component!!.className) }
        v.findViewById<View>(R.id.widget_refresh).performClick(); shadowOf(app).nextStartedService.let { assertTrue(it.getBooleanExtra("force", false)) }
        assertEquals(3, texts(render(0)).size + 1); store.edit { it.copy(hebrew = true) }; render(5).let { assertEquals(View.LAYOUT_DIRECTION_RTL, it.layoutDirection); assertEquals("1 עכשיו · 1 צפויות", texts(it)[0]) }
        store.update { State(lastScan = 5) }; assertTrue(texts(render(3)).last().contains("לא נמצאו"))
    }

    @Test fun widgetFollowsTheScan() {
        val m = AppWidgetManager.getInstance(app); val id = shadowOf(m).createWidget(Widget::class.java, R.layout.widget)
        widgetEvents(); Widget.update(app); assertTrue(texts(shadowOf(m).getViewFor(id)).any { "Geha" in it }); assertEquals(3, Widget.rows(0)); assertEquals(0, Widget.rows(56)); assertEquals(2, Widget.rows(160)); assertEquals("large font", 1, Widget.rows(160, 2f))
    }

    @Test @Config(qualifiers = "night") fun widgetHasADarkForm() = assertEquals(0xFF172224.toInt(), app.getColor(R.color.widget_bg))

    // ---- what other apps can reach ----
    @Test fun exposure() {
        val f = android.content.pm.PackageManager.GET_ACTIVITIES or android.content.pm.PackageManager.GET_SERVICES or android.content.pm.PackageManager.GET_RECEIVERS or android.content.pm.PackageManager.GET_PROVIDERS
        val p = app.packageManager.getPackageInfo(app.packageName, f)
        val all = mutableListOf<android.content.pm.ComponentInfo>().apply { p.activities?.let { addAll(it) }; p.services?.let { addAll(it) }; p.receivers?.let { addAll(it) }; p.providers?.let { addAll(it) } }
        val open = all.filter { it.exported && it.name.startsWith("il.hafgana") }.map { it.name.substringAfterLast('.') }
        assertEquals(setOf("MainActivity", "XListener"), open.toSet()); assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", p.services!!.first { it.name.endsWith("XListener") }.permission)
        val i = app.applicationInfo; assertEquals(0, i.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP); assertEquals(0, i.flags and android.content.pm.ApplicationInfo.FLAG_USES_CLEARTEXT_TRAFFIC)
    }
}
