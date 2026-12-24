package il.hafgana.app

import android.content.Context
import android.util.AtomicFile
import il.hafgana.engine.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File

@Serializable
data class Settings(
    val hebrew: Boolean = false,
    val homeCity: String? = null,
    val useGps: Boolean = false,
    val radiusKm: Int? = 25,
    val alerts: Boolean = true,
    val minConfidence: Confidence = Confidence.LOW,
    val intervalMin: Int = 5,
    val monitoring: Boolean = true,
    /** On mobile data check every 15 minutes at most; on Wi-Fi as chosen above. */
    val lessOnMobile: Boolean = false,
    /** The user picked the language; the phone's own language no longer decides. */
    val languageChosen: Boolean = false,
    val sort: Sort = Sort.SMART,
    /** Further places to be alerted about besides home and GPS (ids from places.tsv), e.g. work or school. */
    val watched: List<String> = emptyList(),
    /** No alert sound from Friday before sunset until Saturday night; the events wait silently in the list. */
    val shabbatQuiet: Boolean = false,
    /** Hours (0-23, Israel time) between which alerts are silent; null = off. */
    val quietFrom: Int? = null,
    val quietTo: Int? = null,
    /** Reasons the user does not want to be alerted about. */
    val mutedReasons: Set<Reason> = emptySet(),
    val xNotifications: Boolean = false,
    /** Also read group and channel posts from the notifications of Telegram / WhatsApp. One-to-one chats are never read. */
    val tgNotifications: Boolean = false,
    val waNotifications: Boolean = false,
    val xToken: String = "",
    val xDailyCap: Int = 100,
    val onboarded: Boolean = false,
) {
    fun interval(metered: Boolean) = if (lessOnMobile && metered) maxOf(intervalMin, 15) else intervalMin
}

@Serializable
data class Health(val ok: Boolean, val items: Int, val error: String?, val at: Long)

/** One check, kept for a day so that the user can see whether the rhythm holds. */
@Serializable
data class ScanRecord(val at: Long, val ok: Int, val failed: Int, val online: Boolean, val ms: Long = 0)

/** What the scanner must still know after a restart. It is saved together with the events it led to, so nothing is skipped after a kill. */
@Serializable
data class ScanMemory(
    val lastDeep: Long = 0,
    val turn: Int = 0,
    /** Highest post number read per Telegram channel. */
    val cursors: Map<String, Long> = emptyMap(),
    /** Last successful read per feed. */
    val read: Map<String, Long> = emptyMap(),
    /** Hosts that asked for a pause, and until when. */
    val paused: Map<String, Long> = emptyMap(),
    /** Articles already handled, with the number of failed attempts (0 = read). */
    val articles: Map<String, Int> = emptyMap(),
)

@Serializable
data class State(
    val events: List<ProtestEvent> = emptyList(),
    /** Events the user was told about, that they started, and that they were cancelled. */
    val alerted: Set<String> = emptySet(),
    val alertedLive: Set<String> = emptySet(),
    val alertedCancelled: Set<String> = emptySet(),
    /** Events of the summary notification that may still be on screen. */
    val digest: Set<String> = emptySet(),
    /** Something was held back during quiet time and is due as one summary. */
    val held: Boolean = false,
    val health: Map<String, Health> = emptyMap(),
    val lastScan: Long = 0,
    val gpsLat: Double? = null, val gpsLon: Double? = null, val gpsAt: Long = 0,
    val xSince: String? = null, val xDay: String = "", val xCount: Int = 0,
    val memory: ScanMemory = ScanMemory(),
    val scans: List<ScanRecord> = emptyList(),
)

/** All data stays in app-private files; writes are atomic so a killed process cannot corrupt them. */
class Store internal constructor(private val dir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val settingsFile = AtomicFile(File(dir, "settings.json"))
    /** Losing the settings would silently end monitoring, so a second copy is kept. */
    private val settingsCopy = AtomicFile(File(dir, "settings.bak.json"))
    private val stateFile = AtomicFile(File(dir, "state.json"))
    private val _settings = MutableStateFlow(read<Settings>(settingsFile) ?: read<Settings>(settingsCopy) ?: Settings())
    private val _state = MutableStateFlow(read<State>(stateFile) ?: State())
    val settings: StateFlow<Settings> = _settings
    val state: StateFlow<State> = _state
    val scanning = MutableStateFlow(false)

    private inline fun <reified T> read(f: AtomicFile): T? {
        val text = runCatching { f.readFully().decodeToString() }.getOrNull() ?: return null
        runCatching { return json.decodeFromString<T>(text) }
        // One unreadable field or event (for example after going back to an older version) must not cost the rest.
        val o = runCatching { json.parseToJsonElement(text) as JsonObject }.getOrNull() ?: return null
        val events = (o["events"] as? JsonArray)?.filter { runCatching { json.decodeFromJsonElement<ProtestEvent>(it) }.isSuccess }
        val whole = if (events == null) o else JsonObject(o + ("events" to JsonArray(events)))
        return runCatching { json.decodeFromJsonElement<T>(JsonObject(whole.filter { (k, v) -> runCatching { json.decodeFromJsonElement<T>(JsonObject(mapOf(k to v))) }.isSuccess })) }.getOrNull()
    }
    private fun write(f: AtomicFile, s: String) {
        val o = try { f.startWrite() } catch (e: java.io.IOException) { return } // storage full: go on from memory
        try { o.write(s.encodeToByteArray()); f.finishWrite(o) } catch (e: java.io.IOException) { f.failWrite(o) }
    }
    /** A lock of its own: a tap on a switch must not wait until a scan has written its large file. */
    private val settingsLock = Any()
    fun edit(change: (Settings) -> Settings) = synchronized(settingsLock) {
        _settings.value = change(_settings.value)
        json.encodeToString(_settings.value).let { write(settingsFile, it); write(settingsCopy, it) }
    }
    @Synchronized fun update(change: (State) -> State) {
        val next = trim(change(_state.value))
        if (next == _state.value) return
        _state.value = next; write(stateFile, json.encodeToString(next))
    }
    private fun trim(s: State): State {
        val events = if (s.events.size <= MAX_EVENTS) s.events else java.time.Instant.now().let { now ->
            // What is over goes first, then what was reported longest ago.
            s.events.sortedWith(compareBy<ProtestEvent> { it.status(now) >= Status.ENDED }.thenByDescending { it.lastReport }).take(MAX_EVENTS)
        }
        return s.copy(events = events, scans = s.scans.takeLast(MAX_SCANS), memory = s.memory.copy(articles = s.memory.articles.entries.toList().takeLast(400).associate { it.toPair() }))
    }

    /** GPS position if chosen and known, otherwise the home city. */
    fun here(): Here? = here(settings.value, state.value)

    companion object {
        const val MAX_EVENTS = 800
        /** A day at five minutes, with room for manual checks. */
        const val MAX_SCANS = 400
        @Volatile private var instance: Store? = null
        fun get(c: Context): Store = instance ?: synchronized(this) { instance ?: Store(c.applicationContext.filesDir).also { instance = it } }
        fun here(s: Settings, st: State): Here? =
            if (s.useGps && st.gpsLat != null && st.gpsLon != null) Here(st.gpsLat, st.gpsLon) else Places[s.homeCity]?.let { Here(it.lat, it.lon) }
    }
}
