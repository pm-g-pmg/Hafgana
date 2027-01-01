package il.hafgana.app.ui

import android.net.ConnectivityManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import il.hafgana.app.*
import il.hafgana.app.State
import il.hafgana.engine.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Draws every screen into build/shots so that a person can look at them; each also checks that the right content is there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ShotsTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val store get() = Store.get(rule.activity)
    private val opened = mutableStateOf<String?>(null)

    @Before fun reset() { store.edit { Settings(homeCity = "bnei_brak", onboarded = true) }; store.update { State() }; store.scanning.value = false; opened.value = null; connect(true) }

    private fun connect(on: Boolean) {
        val cm = rule.activity.getSystemService(ConnectivityManager::class.java)
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance(); if (on) shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
    }

    private fun show(events: List<ProtestEvent>, font: Float = 1f) {
        val health = Catalog.feeds.mapIndexed { i, f -> f.id to if (i % 9 == 4) Health(false, 0, if (i % 2 == 0) "HTTP 403" else "timeout", Sample.now.toEpochMilli()) else Health(true, 3 + i % 20, null, Sample.now.toEpochMilli()) }.toMap()
        store.update { State(events = events, lastScan = System.currentTimeMillis() - 130_000, health = health,
            scans = (1..200).filter { it !in 60..68 }.map { ScanRecord(Sample.now.toEpochMilli() - it * 5 * 60_000L, if (it == 30) 0 else 60, 3, it != 30) }) }
        start(font)
    }
    private fun start(font: Float = 1f) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, font)) { Root(store, opened) }
    }
    private fun shot(name: String) { rule.waitForIdle(); Shots.take(name) }
    private fun tab(name: String) = rule.onNode(hasText(name) and hasClickAction() and SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.Selected)).performClick()
    private fun down(text: String) = rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text, substring = true))

    private fun tour(suffix: String, he: Boolean, font: Float = 1f) {
        store.edit { it.copy(hebrew = he, watched = listOf("haifa", "jerusalem"), quietFrom = 23, quietTo = 7, mutedReasons = setOf(Reason.LABOUR), xNotifications = true, tgNotifications = true) }
        show(Sample.several, font); shot("events_$suffix")
        rule.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToIndex(9); shot("events_more_$suffix")
        opened.value = Sample.geha.id; shot("detail_live_$suffix"); down(if (he) "דיווחים (" else "Reports ("); shot("detail_reports_$suffix")
        opened.value = Sample.several[1].id; shot("detail_upcoming_$suffix"); opened.value = null
        tab(if (he) "מפה" else "Map"); shot("map_$suffix")
        tab(if (he) "מקורות" else "Sources"); shot("sources_$suffix")
        tab(if (he) "הגדרות" else "Settings"); shot("settings_1_$suffix")
        rule.onNodeWithText(if (he) "אמינות מינימלית" else "Minimum reliability").performScrollTo(); shot("settings_2_$suffix")
        rule.onNodeWithText(if (he) "באיזו תדירות" else "How often").performScrollTo(); shot("settings_3_$suffix")
        rule.onNodeWithText(if (he) "קרא התראות של X" else "Read X notifications").performScrollTo(); shot("settings_running_$suffix")
        rule.onNodeWithText(if (he) "מתקדם: מפתח X בתשלום" else "Advanced: paid X key").performScrollTo().performClick(); rule.waitForIdle()
        rule.onNodeWithText(if (he) "אודות" else "About").performScrollTo(); shot("settings_4_$suffix")
        store.edit { it.copy(onboarded = false) }; shot("onboarding_$suffix")
    }

    @Test fun light() = tour("en", false)
    @Test fun hebrew() = tour("he", true)
    @Test @Config(qualifiers = "w400dp-h860dp-night-xhdpi") fun dark() = tour("dark", false)
    @Test @Config(qualifiers = "w400dp-h860dp-night-xhdpi") fun darkHebrew() = tour("dark_he", true)
    @Test fun largeText() = tour("font15", false, 1.5f)
    @Test fun largeTextHebrew() = tour("font15_he", true, 1.5f)
    @Test @Config(qualifiers = "w320dp-h568dp-xhdpi") fun smallPhone() = tour("small", false, 1.3f)
    @Test @Config(qualifiers = "w860dp-h400dp-land-xhdpi") fun landscape() { show(Sample.several); shot("events_land"); tab("Map"); shot("map_land"); opened.value = Sample.geha.id; shot("detail_land") }

    @Test fun manyEvents() {
        show(Sample.many); shot("many_top"); down("56 places at the same time"); shot("many_group")
        rule.onNodeWithText("Show all 56 places").performClick(); shot("many_open")
        rule.onNodeWithContentDescription("Place, organiser or road").performTextInput("haifa"); shot("search")
        rule.onNodeWithText("Horev Center, Haifa").assertExists(); rule.onAllNodesWithText("Kaplan St", substring = true).assertCountEquals(0)
        rule.onNodeWithContentDescription("Place, organiser or road").performTextReplacement("zzzz"); rule.onNodeWithText("Nothing matches").assertIsDisplayed(); shot("empty_no_match")
        rule.onNodeWithText("Clear search and filters").performClick()
        tab("Map"); shot("map_many"); repeat(3) { rule.onNodeWithContentDescription("Zoom in").performClick(); rule.waitForIdle() }; shot("map_many_zoom")
        store.edit { it.copy(hebrew = true) }; shot("map_many_he")
    }

    @Test fun mapCard() {
        show(Sample.several); tab("Map")
        rule.onNode(hasContentDescription("Horev Center, Haifa", substring = true)).performClick(); rule.waitForIdle()
        rule.onNodeWithText("Horev Center, Haifa").assertIsDisplayed(); shot("map_card")
    }

    @Test fun settingsReachTheStore() {
        store.edit { it.copy(homeCity = null) }; show(Sample.several); tab("Settings")
        fun press(text: String) = rule.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        press("50 km"); press("Confirmed only"); press("Hostages"); press("Quiet on Shabbat and holidays"); press("Quiet hours every day"); press("Every 15 min"); press("Read Telegram notifications"); press("Read WhatsApp notifications")
        press("Home city"); rule.onNodeWithContentDescription("Search city").performTextInput("חיפה"); rule.onNode(hasText("Haifa") and hasClickAction()).performClick(); rule.waitForIdle()
        press("Add a place"); rule.onNode(hasText("Afula") and hasClickAction()).performClick(); rule.onNode(hasText("Acre") and hasClickAction()).performClick(); rule.onNodeWithText("Done").performClick(); rule.waitForIdle()
        val s = store.settings.value
        Assert.assertEquals(Settings(onboarded = true, homeCity = "haifa", radiusKm = 50, minConfidence = Confidence.HIGH, mutedReasons = setOf(Reason.HOSTAGES), shabbatQuiet = true, quietFrom = 23, quietTo = 7, intervalMin = 15, tgNotifications = true, waNotifications = true, watched = listOf("afula", "acre")), s)
        rule.onNodeWithContentDescription("Remove Acre").performScrollTo().performClick(); Assert.assertEquals(listOf("afula"), store.settings.value.watched)
    }

    @Test fun onlyWebSourcesCanBeOpened() {
        val e = Sample.event("haifa", liveMin = 3, sources = listOf(Sample.report("WhatsApp group", 3, Category.LOCAL).copy(url = "notification:whatsapp/1"), Sample.report("ynet", 9)))
        show(listOf(e)); opened.value = e.id; down("WhatsApp group")
        rule.onNode(hasText("WhatsApp group")).assertHasNoClickAction(); down("ynet"); rule.onNode(hasText("ynet") and hasClickAction()).assertIsDisplayed(); shot("detail_notification_source")
    }

    @Test fun filterSheet() {
        show(Sample.many); rule.onNodeWithContentDescription("Filters").performClick(); rule.waitForIdle(); shot("filters")
        rule.onNode(hasText("March") and hasClickAction()).performClick(); rule.onNode(hasText("Vigil") and hasClickAction()).performClick(); shot("filters_on")
        rule.onNodeWithText("Show 2 events").performClick(); rule.waitForIdle(); shot("filters_active")
        rule.onNodeWithContentDescription("Filters, 2 active").assertExists()
    }

    @Test fun sortMenuAndPicker() {
        show(Sample.several); rule.onNodeWithText("Sort: Smart").performClick(); rule.waitForIdle(); shot("sort_menu")
        rule.onNode(hasText("Nearest") and hasClickAction()).performClick(); rule.waitForIdle(); shot("sort_nearest")
        tab("Settings"); rule.onNodeWithText("Add a place").performScrollTo().performClick(); rule.waitForIdle(); shot("picker")
    }

    @Test fun emptyFirstScan() { store.scanning.value = true; start(); rule.onNodeWithText("First check under way").assertIsDisplayed(); shot("empty_first_scan") }
    @Test fun emptyNothingFound() { show(emptyList()); rule.onNodeWithText("No demonstrations known right now").assertIsDisplayed(); shot("empty_none"); tab("Map"); shot("empty_map") }
    @Test fun emptyUnreachable() { store.update { State(health = mapOf("a1" to Health(false, 0, "HTTP 503", 1))) }; start(); rule.onNodeWithText("No source could be reached").assertIsDisplayed(); shot("empty_unreachable") }
    @Test fun offline() {
        connect(false); start(); rule.onNodeWithText("No internet connection").assertIsDisplayed(); shot("empty_offline")
        store.update { State(events = Sample.several, lastScan = System.currentTimeMillis() - 5_000_000) }; rule.waitForIdle(); shot("offline_with_events")
    }
    @Test fun noHomeAndNotChecking() { store.edit { it.copy(homeCity = null, monitoring = false) }; show(Sample.several); rule.onNodeWithText("Automatic checking is off").assertIsDisplayed(); shot("notices") }
    @Test fun emptyDarkHebrew() { store.edit { it.copy(hebrew = true) }; store.scanning.value = true; start(1.5f); shot("empty_first_scan_he_font15") }

    private fun roads() = mapOf("geha" to RoadNow(Traffic(Flow.JAM, 12, 80, 71), System.currentTimeMillis() - 180_000), "chords_bridge" to RoadNow(Traffic(Flow.UNSURE), System.currentTimeMillis()))
    /** Google Play refuses updates without either. */
    @Test fun readyForGooglePlay() {
        Assert.assertTrue(rule.activity.applicationInfo.targetSdkVersion >= 36)
        store.edit { it.copy(hebrew = true) }; show(emptyList()); tab("הגדרות"); rule.onNodeWithText("צור קשר").performScrollTo().assertIsDisplayed(); shot("contact_he")
        store.edit { it.copy(hebrew = false) }; rule.waitForIdle(); rule.onNodeWithText("Contact us").performScrollTo().assertIsDisplayed(); rule.onNodeWithText("peretz5gutmann@gmail.com").assertIsDisplayed(); shot("contact_en")
        rule.onNodeWithText("Contact us").performClick()
        val i = shadowOf(rule.activity.application).nextStartedActivity; Assert.assertEquals(android.content.Intent.ACTION_SENDTO, i.action); Assert.assertEquals("mailto:peretz5gutmann@gmail.com", i.dataString)
    }
    @Test fun trafficAtAProtest() {
        var he by mutableStateOf(false); val now = Sample.now
        rule.setContent { HafganaTheme(he) { CompositionLocalProvider(LocalTraffic provides roads()) { DetailScreen(Sample.geha, store, now) {} } } }
        rule.onNodeWithText("Heavy traffic").assertExists(); rule.onNodeWithText("Before the protest: 71 km/h", substring = true).assertExists(); shot("traffic_en")
        he = true; rule.waitForIdle(); rule.onNodeWithText("פקק כבד").assertExists(); shot("traffic_he")
    }
    private val said = mutableListOf<Boolean>(); private var reply: AtProtest.Result = AtProtest.Result.Thanks(Answers(3, 0))
    private fun crowd(a: Answers?, on: Boolean = true) = Crowd(if (a == null) emptyMap() else mapOf("geha" to AnswersNow(a, System.currentTimeMillis() - 240_000)), if (on) ({ _, _, t -> said += t; reply }) else null)
    private fun toPanel() = rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("not confirmed", substring = true) or hasText("לא מאומת", substring = true))
    @Test fun isItStillThere() {
        var he by mutableStateOf(false); var c by mutableStateOf(crowd(null, false)); val now = Sample.now
        shadowOf(rule.activity.application).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION)
        rule.setContent { HafganaTheme(he) { CompositionLocalProvider(LocalCrowd provides c) { DetailScreen(Sample.geha, store, now) {} } } }
        rule.onNodeWithText("Still there").assertDoesNotExist()
        c = crowd(null); rule.waitForIdle(); toPanel(); rule.onNodeWithText("Is it still there?").assertExists(); shot("answers_ask_en")
        rule.onNodeWithText("Still there").performClick(); rule.waitForIdle(); Assert.assertTrue("explained first", said.isEmpty()); Shots.take("answers_explain_en"); rule.onNodeWithText("Cancel").performClick(); rule.waitForIdle(); Assert.assertTrue(said.isEmpty() && store.settings.value.answerSeed.isEmpty())
        rule.onNodeWithText("It's over").performClick(); rule.waitForIdle(); rule.onNodeWithText("Agree and answer").performClick(); rule.waitForIdle(); Assert.assertEquals(listOf(false), said); rule.onNodeWithText("Thank you!", substring = true).assertExists()
        reply = AtProtest.Result.TooFar; rule.onNodeWithText("Still there").performClick(); rule.waitForIdle(); Assert.assertEquals(listOf(false, true), said); rule.onNodeWithText("within about 1 km", substring = true).assertExists()
        c = crowd(Answers(4, 1)); rule.waitForIdle(); toPanel(); rule.onNodeWithText("Users say it's still there").assertExists(); rule.onNodeWithText("Still there: 4 · It's over: 1", substring = true).assertExists(); shot("answers_there_en")
        he = true; c = crowd(Answers(1, 3)); rule.waitForIdle(); toPanel(); rule.onNodeWithText("משתמשים: ההפגנה הסתיימה").assertExists(); shot("answers_over_he")
        store.edit { it.copy(answerSeed = "") }; rule.onNodeWithText("עדיין שם").performClick(); rule.waitForIdle(); Shots.take("answers_explain_he"); rule.onNodeWithText("ביטול").performClick()
    }
    @Test fun withoutThePermissionNothingIsSent() {
        store.edit { it.copy(answerSeed = "a") }; rule.setContent { HafganaTheme(false) { CompositionLocalProvider(LocalCrowd provides crowd(null)) { DetailScreen(Sample.geha, store, Sample.now) {} } } }
        toPanel(); rule.onNodeWithText("Still there").performClick(); rule.waitForIdle(); Assert.assertTrue(said.isEmpty())
    }
    @Test fun farAwayOnlyTheAnswersAreShown() {
        val eilat = Places["eilat"]!!; store.edit { it.copy(useGps = true) }; store.update { it.copy(gpsLat = eilat.lat, gpsLon = eilat.lon, gpsAt = Sample.now.toEpochMilli()) }; var c by mutableStateOf(crowd(null))
        rule.setContent { HafganaTheme(false) { CompositionLocalProvider(LocalCrowd provides c) { DetailScreen(Sample.geha, store, Sample.now) {} } } }
        rule.waitForIdle(); rule.onNodeWithText("Is it still there?").assertDoesNotExist(); c = crowd(Answers(2, 0)); rule.waitForIdle(); toPanel(); rule.onNodeWithText("Users say it's still there").assertExists(); rule.onNodeWithText("It's over").assertDoesNotExist()
    }
    @Test fun answersOnCards() {
        var c by mutableStateOf(crowd(Answers(2, 0))); rule.setContent { HafganaTheme(false) { CompositionLocalProvider(LocalCrowd provides c, LocalTraffic provides roads()) { EventCard(Sample.geha, Sample.now, null) {} } } }
        rule.onNodeWithText("Users say it's still there").assertExists(); shot("answers_card"); c = crowd(Answers(0, 2)); rule.waitForIdle(); rule.onNodeWithText("Users", substring = true).assertDoesNotExist()
        Assert.assertEquals("Users: unclear if still there", AnswerWords.title(Answers(0, 2), false))
    }
    @Test fun theWayToADestination() {
        var he by mutableStateOf(false); var to by mutableStateOf("jerusalem"); val b = Places["bnei_brak"]!!
        rule.setContent { HafganaTheme(he) { CompositionLocalProvider(LocalTraffic provides roads()) { TripResult(Sample.several, Settings(homeCity = "bnei_brak"), Here(b.lat, b.lon), goal(Places[to]!!, he), Sample.now, {}, {}, {}) } } }
        rule.onNodeWithText("may be on your way", substring = true).assertExists(); rule.onNodeWithText("Drive with Waze").performClick(); shot("trip_en")
        val i = shadowOf(rule.activity.application).nextStartedActivity; Assert.assertEquals("https://waze.com/ul?ll=${Places[to]!!.lat},${Places[to]!!.lon}&navigate=yes", i.dataString)
        he = true; rule.waitForIdle(); shot("trip_he"); he = false; to = "eilat"; rule.waitForIdle(); shot("trip_far")
    }
    @Test fun theDestinationIsAskedFor() {
        show(Sample.several); rule.onNodeWithText("Where are you driving?").performScrollTo().performClick(); rule.waitForIdle(); rule.onNodeWithText("Abu Ghosh").performClick(); rule.waitForIdle(); rule.onNodeWithText("To Abu Ghosh").assertExists()
    }
    @Test fun anAddressCanBeTheDestination() {
        var he by mutableStateOf(false); val asked = mutableListOf<String>(); var answer: Remote.Found = Remote.Found.Places(listOf(Address("Herzl 5, Haifa", 32.8101, 34.9989, Precision.HOUSE), Address("Herzl, Tel Aviv", 32.06, 34.77, Precision.STREET)))
        val b = Places["bnei_brak"]!!; val find: suspend (String) -> Remote.Found = { asked += it; answer }
        rule.mainClock.autoAdvance = true
        rule.setContent { HafganaTheme(he) { CompositionLocalProvider(LocalTraffic provides roads()) { TripDialog(Sample.several, Settings(homeCity = "bnei_brak"), Here(b.lat, b.lon), Sample.now, find, {}, {}, {}) } } }
        val field = rule.onNode(hasSetTextAction()); field.performTextInput("He"); rule.mainClock.advanceTimeBy(2 * PAUSE); rule.waitForIdle(); Assert.assertEquals(emptyList<String>(), asked)
        field.performTextInput("rzl 5"); rule.mainClock.advanceTimeBy(2 * PAUSE); rule.waitForIdle(); Assert.assertEquals(listOf("Herzl 5"), asked); rule.onNodeWithText("Street, without a house number").assertExists(); shot("address_en")
        rule.onNodeWithText("Herzl 5, Haifa").performClick(); rule.waitForIdle(); rule.onNodeWithText("To Herzl 5, Haifa").assertExists(); rule.onNodeWithText("Drive with Waze").performClick()
        Assert.assertEquals("https://waze.com/ul?ll=32.8101,34.9989&navigate=yes", shadowOf(rule.activity.application).nextStartedActivity.dataString)
        answer = Remote.Found.Full; he = true; rule.waitForIdle(); rule.onNodeWithContentDescription("יעד אחר").performClick(); rule.waitForIdle(); rule.onNode(hasSetTextAction()).performTextInput("הרצל 5"); rule.mainClock.advanceTimeBy(2 * PAUSE); rule.waitForIdle()
        rule.onNodeWithText("הגיע למגבלה", substring = true).assertExists(); shot("address_he")
    }
    @Test fun jamsNearbyComeFirst() {
        val l = listOf(Sample.several[3], Sample.geha); val here = Here(32.084, 34.834)
        Assert.assertEquals(Sample.geha, EventList.jamsFirst(l, Sort.SMART, Sample.now, here, 25, setOf("geha"))[0]); Assert.assertEquals(l, EventList.jamsFirst(l, Sort.NEAREST, Sample.now, here, 25, setOf("geha")))
        Assert.assertEquals(l, EventList.jamsFirst(l, Sort.SMART, Sample.now, Here(31.2, 34.8), 25, setOf("geha")))
        Assert.assertEquals("https://waze.com/ul?q=Herzl%205%26x&navigate=yes", TripLinks.search(" Herzl 5&x "))
    }
}
