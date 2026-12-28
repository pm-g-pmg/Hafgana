package il.hafgana.app

import il.hafgana.engine.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant

internal fun event(id: String, place: String? = "geha", now: Instant = Instant.now(), reason: Reason = Reason.DRAFT, build: ProtestEvent.() -> ProtestEvent = { this }): ProtestEvent = ProtestEvent(
    id, place, null, null, null, listOf(EventType.DEMONSTRATION), reason, emptyList(), Legal.NOT_STATED, null, emptyList(), Tense.FUTURE, null, null, false,
    listOf(SourceRef("ynet", Category.NEWS, "https://ynet.co.il/$id", "text", now.toEpochMilli())), now.toEpochMilli()).build()

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StoreTest {
    @Test fun aDamagedEventIsLeftOut() {
        val d = tmp.newFolder(); val good = event("good", "kaplan")
        Store(d).update { it.copy(events = listOf(good, event("bad", "kaplan").copy(date = "2026-02-31"), event("none", "kaplan").copy(sources = emptyList())), own = emptyList()) }
        assertEquals(listOf("good"), Store(d).state.value.events.map { it.id })
    }

    @get:Rule val tmp = TemporaryFolder()
    private val dir get() = tmp.root

    @Test fun survivesRestart() {
        Store(dir).apply { edit { it.copy(homeCity = "bnei_brak", waNotifications = true) }; update { it.copy(events = listOf(event("a")), memory = ScanMemory(turn = 4, cursors = mapOf("c" to 9L))) } }
        val s = Store(dir)
        assertEquals("bnei_brak", s.settings.value.homeCity); assertEquals("a", s.state.value.events.single().id); assertEquals(9L, s.state.value.memory.cursors["c"])
        assertFalse("private sources are off by default", Settings().run { tgNotifications || waNotifications || xNotifications })
    }

    @Test fun killedWhileWriting() {
        Store(dir).update { it.copy(events = listOf(event("a"))) }
        // AtomicFile writes to a side file first; a kill leaves it half done.
        File(dir, "state.json.new").writeText("{\"events\":[{\"id\":")
        assertEquals(1, Store(dir).state.value.events.size)
    }

    @Test fun oneBadFieldOrEventCostsOnlyItself() {
        Store(dir).update { it.copy(events = listOf(event("a"), event("b")), xDay = "2026-12-23", xCount = 77) }
        val f = File(dir, "state.json")
        f.writeText(f.readText().replaceFirst("\"DEMONSTRATION\"", "\"PARADE\"").replace("\"health\":{}", "\"health\":5"))
        val s = Store(dir).state.value
        assertEquals(listOf("b"), s.events.map { it.id }); assertEquals("the paid quota is not forgotten", 77, s.xCount)
    }

    @Test fun settingsComeBackFromTheSecondCopy() {
        Store(dir).edit { it.copy(onboarded = true, homeCity = "haifa") }
        File(dir, "settings.json").writeText("\u0000\u0000\u0000")
        assertTrue(Store(dir).settings.value.onboarded); assertEquals("haifa", Store(dir).settings.value.homeCity)
        File(dir, "settings.bak.json").delete(); assertEquals(Settings(), Store(dir).settings.value)
    }

    @Test fun staysSmall() {
        val s = Store(dir); val now = Instant.now()
        s.update { st -> st.copy(events = (1..2000).map { event("e$it", now = now.plusSeconds(it.toLong())) }, scans = (1..900).map { ScanRecord(it.toLong(), 1, 0, true) }, memory = ScanMemory(articles = (1..900).associate { "u$it" to 0 })) }
        assertEquals(Store.MAX_EVENTS, s.state.value.events.size); assertTrue("the newest stay", s.state.value.events.any { it.id == "e2000" })
        assertEquals(Store.MAX_SCANS, s.state.value.scans.size); assertEquals(400, s.state.value.memory.articles.size); assertTrue("u900" in s.state.value.memory.articles)
    }

    @Test fun readsFilesOfTheEarlierVersion() {
        File(dir, "settings.json").writeText("""{"hebrew":true,"homeCity":"haifa","onboarded":true}"""); File(dir, "state.json").writeText("""{"alerted":["x"],"lastScan":5}""")
        val s = Store(dir); assertTrue(s.settings.value.hebrew && s.settings.value.onboarded); assertEquals(5L, s.state.value.lastScan); assertEquals(ScanMemory(), s.state.value.memory)
    }

    @Test fun upgradeKeepsEventsAndDoesNotAlertAgain() {
        val now = Instant.now(); val day = now.atZone(ISRAEL).toLocalDate().plusDays(1)
        // Exactly the fields of version 1.0.
        File(dir, "settings.json").writeText("""{"hebrew":false,"homeCity":"bnei_brak","useGps":false,"radiusKm":null,"alerts":true,"minConfidence":"MEDIUM","intervalMin":10,"monitoring":true,"sort":"NEAREST","xToken":"k","xDailyCap":50,"onboarded":true}""")
        File(dir, "state.json").writeText("""{"events":[{"id":"geha|1","placeId":"geha","date":"$day","time":"19:00","endTime":null,"types":["ROAD_BLOCK"],"reason":"DRAFT","organizers":[],"legal":"NOT_STATED","legalEvidence":null,"roads":["4"],"tense":"FUTURE","liveSeen":null,"endedSeen":null,"cancelled":false,"sources":[{"outlet":"ynet","category":"POLICE","url":"https://ynet.co.il/1","snippet":"s","published":${now.toEpochMilli()}}],"firstSeen":${now.toEpochMilli()}}],"alerted":["geha|1"],"health":{"ynet":{"ok":true,"items":3,"error":null,"at":5}},"lastScan":7,"gpsLat":null,"gpsLon":null,"xSince":"12","xDay":"2026-12-23","xCount":4}""")
        val s = Store(dir); val x = s.settings.value
        assertEquals(Settings(homeCity = "bnei_brak", radiusKm = null, minConfidence = Confidence.MEDIUM, intervalMin = 10, sort = Sort.NEAREST, xToken = "k", xDailyCap = 50, onboarded = true), x)
        assertEquals("geha|1", s.state.value.events.single().id); assertEquals(4, s.state.value.xCount); assertTrue(Alerts.due(x, s.state.value, now).isEmpty())
    }

    @Test fun aSwitchDoesNotWaitForAScanBeingSaved() {
        val s = Store(dir); val inside = java.util.concurrent.CountDownLatch(1); val go = java.util.concurrent.CountDownLatch(1); val done = java.util.concurrent.CountDownLatch(1)
        val a = Thread { s.update { inside.countDown(); go.await(); it.copy(lastScan = 9) } }.apply { start() }; inside.await()
        Thread { s.edit { it.copy(hebrew = true) }; done.countDown() }.start()
        try { assertTrue(done.await(5, java.util.concurrent.TimeUnit.SECONDS)) } finally { go.countDown(); a.join() }
        assertTrue(s.settings.value.hebrew); assertEquals(9L, Store(dir).state.value.lastScan)
    }

    @Test fun fullListKeepsWhatIsStillAhead() {
        val now = System.currentTimeMillis(); val src = { h: Long -> listOf(il.hafgana.engine.SourceRef("a", il.hafgana.engine.Category.NEWS, "https://a/$h", "t", now - h * 3_600_000)) }
        fun e(id: String, days: Long, h: Long) = il.hafgana.engine.ProtestEvent(id, "geha", java.time.LocalDate.now(il.hafgana.engine.ISRAEL).plusDays(days).toString(), null, null, listOf(il.hafgana.engine.EventType.DEMONSTRATION), il.hafgana.engine.Reason.UNKNOWN, emptyList(), il.hafgana.engine.Legal.NOT_STATED, null, emptyList(), il.hafgana.engine.Tense.FUTURE, null, null, false, src(h), now)
        val s = Store(java.nio.file.Files.createTempDirectory("s").toFile())
        s.update { State(events = List(Store.MAX_EVENTS) { e("over$it", -2, 1) } + e("ahead", 5, 60)) }
        assertEquals(Store.MAX_EVENTS, s.state.value.events.size); assertTrue(s.state.value.events.any { it.id == "ahead" })
    }

    @Test fun mobileDataSlowsOnlyWhenChosen() {
        assertEquals(5, Settings().interval(true)); assertEquals(15, Settings(lessOnMobile = true).interval(true)); assertEquals(5, Settings(lessOnMobile = true).interval(false)); assertEquals(30, Settings(lessOnMobile = true, intervalMin = 30).interval(true))
    }
}
