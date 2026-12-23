package il.hafgana.app

import android.content.Context
import android.util.AtomicFile
import il.hafgana.engine.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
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
    val xToken: String = "",
    val xDailyCap: Int = 100,
    val onboarded: Boolean = false,
)

@Serializable
data class Health(val ok: Boolean, val items: Int, val error: String?, val at: Long)

@Serializable
data class State(
    val events: List<ProtestEvent> = emptyList(),
    val alerted: Set<String> = emptySet(),
    val health: Map<String, Health> = emptyMap(),
    val lastScan: Long = 0,
    val gpsLat: Double? = null, val gpsLon: Double? = null,
    val xSince: String? = null, val xDay: String = "", val xCount: Int = 0,
)

/** All data stays in app-private files; writes are atomic so a killed process cannot corrupt them. */
class Store private constructor(dir: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
    private val settingsFile = AtomicFile(File(dir, "settings.json"))
    private val stateFile = AtomicFile(File(dir, "state.json"))
    private val _settings = MutableStateFlow(read<Settings>(settingsFile) ?: Settings())
    private val _state = MutableStateFlow(read<State>(stateFile) ?: State())
    val settings: StateFlow<Settings> = _settings
    val state: StateFlow<State> = _state
    val scanning = MutableStateFlow(false)

    private inline fun <reified T> read(f: AtomicFile): T? = runCatching { json.decodeFromString<T>(f.readFully().decodeToString()) }.getOrNull()
    private fun write(f: AtomicFile, s: String) {
        val o = f.startWrite()
        try { o.write(s.encodeToByteArray()); f.finishWrite(o) } catch (e: java.io.IOException) { f.failWrite(o) }
    }
    @Synchronized fun edit(change: (Settings) -> Settings) { _settings.value = change(_settings.value); write(settingsFile, json.encodeToString(_settings.value)) }
    @Synchronized fun update(change: (State) -> State) { _state.value = change(_state.value); write(stateFile, json.encodeToString(_state.value)) }

    /** GPS position if chosen and known, otherwise the home city. */
    fun here(): Here? = here(settings.value, state.value)

    companion object {
        @Volatile private var instance: Store? = null
        fun get(c: Context): Store = instance ?: synchronized(this) { instance ?: Store(c.applicationContext.filesDir).also { instance = it } }
        fun here(s: Settings, st: State): Here? =
            if (s.useGps && st.gpsLat != null && st.gpsLon != null) Here(st.gpsLat, st.gpsLon) else Places[s.homeCity]?.let { Here(it.lat, it.lon) }
    }
}
