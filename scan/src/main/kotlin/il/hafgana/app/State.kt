package il.hafgana.app

import il.hafgana.engine.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
data class Health(val ok: Boolean, val items: Int, val error: String?, val at: Long)

/** One check, kept for a day so that the user can see whether the rhythm holds. */
@Serializable
data class ScanRecord(val at: Long, val ok: Int, val failed: Int, val online: Boolean, val ms: Long = 0)

/** What the scanner must still know after a restart. It is saved together with the events it led to, so nothing is skipped after a kill. */
@Serializable
data class ScanMemory(
    val lastDeep: Long = 0,
    /** When the searches last looked back a whole day. */
    val lastWide: Long = 0,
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
    /** Events found by this phone alone, in its notifications. They are added to whatever the server sends. */
    val own: List<ProtestEvent> = emptyList(),
    val server: ServerState = ServerState(),
) {
    /** Keeps the saved file small. */
    fun trimmed(now: Instant = Instant.now()): State {
        // What is over goes first, then what was reported longest ago.
        fun cut(l: List<ProtestEvent>, max: Int) = if (l.size <= max) l else l.sortedWith(compareBy<ProtestEvent> { it.status(now) >= Status.ENDED }.thenByDescending { it.lastReport }).take(max)
        return copy(events = cut(events, MAX_EVENTS), own = cut(own, 200), scans = scans.takeLast(MAX_SCANS), memory = memory.copy(articles = memory.articles.entries.toList().takeLast(400).associate { it.toPair() }))
    }

    companion object {
        const val MAX_EVENTS = 800
        /** A day at five minutes, with room for manual checks. */
        const val MAX_SCANS = 400
    }
}

/** Where the app stands with the user's own server. */
@Serializable
data class ServerState(
    /** The server these values belong to. */
    val url: String = "",
    /** Version of the list that this phone holds; empty = ask for all of it. */
    val rev: String = "",
    val scannedAt: Long = 0, val contactAt: Long = 0, val error: String? = null,
)

/** What the server sends to phones. */
@Serializable
data class Snapshot(val v: Int = 1, val rev: String = "", val scannedAt: Long = 0, val health: Map<String, Health> = emptyMap(), val events: List<ProtestEvent> = emptyList())

/** Paid search on X. [accounts] are read for every protest post; everybody else only when the post says where or when. */
class XConfig(val token: String = "", val dailyCap: Int = 100, val accounts: List<String> = emptyList())

/** What a scanner needs to keep its results. */
interface ScanStore {
    val state: StateFlow<State>
    val scanning: MutableStateFlow<Boolean>
    val x: XConfig
    fun update(change: (State) -> State)
}


