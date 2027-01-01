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
    /** A server of the user's own (https) in place of [DEFAULT_SERVER]; empty = the default one. Read [server] to know which is in use. */
    val serverUrl: String = "",
    val serverKey: String = "",
    val onboarded: Boolean = false,
    /** Random, made when the user first agreed to answer "Is it still there?"; empty = not agreed. Never sent itself, see [AnswerPost.phone]. */
    val answerSeed: String = "",
) {
    /** The server in use. Only an address the user entered is saved, so people who update get the default as well. */
    val server get() = serverUrl.ifEmpty { standardServer }
    val serverCode get() = if (serverUrl.isEmpty()) "" else serverKey
    fun interval(metered: Boolean) = if (lessOnMobile && metered) maxOf(intervalMin, 15) else intervalMin
}

/** All data stays in app-private files; writes are atomic so a killed process cannot corrupt them. */
/** The app's server: it reads the sources and the traffic for everybody. It has no access code. Without an answer from it each phone checks by itself. */
const val DEFAULT_SERVER = "https://hafgana-radar.onrender.com"
/** Replaced in tests, which must never reach the real server. */
@Volatile internal var standardServer = DEFAULT_SERVER

class Store internal constructor(private val dir: File) : ScanStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val settingsFile = AtomicFile(File(dir, "settings.json"))
    /** Losing the settings would silently end monitoring, so a second copy is kept. */
    private val settingsCopy = AtomicFile(File(dir, "settings.bak.json"))
    private val stateFile = AtomicFile(File(dir, "state.json"))
    private val _settings = MutableStateFlow(read<Settings>(settingsFile) ?: read<Settings>(settingsCopy) ?: Settings())
    private val _state = MutableStateFlow((read<State>(stateFile) ?: State()).let { s -> s.copy(events = s.events.filter { it.sound() }, own = s.own.filter { it.sound() }) })
    val settings: StateFlow<Settings> = _settings
    override val state: StateFlow<State> = _state
    override val x get() = settings.value.let { XConfig(it.xToken, it.xDailyCap) }
    override val scanning = MutableStateFlow(false)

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
    @Synchronized override fun update(change: (State) -> State) {
        val next = change(_state.value).trimmed()
        if (next == _state.value) return
        _state.value = next; write(stateFile, json.encodeToString(next))
    }

    /** GPS position if chosen and known, otherwise the home city. */
    fun here(): Here? = here(settings.value, state.value)

    companion object {
        const val MAX_EVENTS = State.MAX_EVENTS
        const val MAX_SCANS = State.MAX_SCANS
        @Volatile private var instance: Store? = null
        fun get(c: Context): Store = instance ?: synchronized(this) { instance ?: Store(c.applicationContext.filesDir).also { instance = it } }
        fun here(s: Settings, st: State): Here? =
            st.gpsLat?.let { la -> st.gpsLon?.let { lo -> Here(la, lo) } }?.takeIf { s.useGps } ?: Places[s.homeCity]?.let { Here(it.lat, it.lon) }
    }
}
