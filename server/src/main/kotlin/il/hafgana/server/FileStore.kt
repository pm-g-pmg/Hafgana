package il.hafgana.server

import il.hafgana.app.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }

/** Keeps the state in one file, replaced in one step, so that a restart goes on where the last one ended. */
class FileStore(dir: File, override val x: XConfig) : ScanStore {
    private val file = File(dir.apply { mkdirs() }, "state.json")
    override val state = MutableStateFlow(runCatching { JSON.decodeFromString<State>(file.readText()) }.getOrElse { State() })
    override val scanning = MutableStateFlow(false)
    @Volatile private var saved = state.value

    @Synchronized override fun update(change: (State) -> State) { state.value = change(state.value).trimmed() }

    /** Called after each scan. A full or read-only disk must not stop the service. */
    @Synchronized fun save(): Boolean {
        val s = state.value
        if (s == saved) return true
        return try {
            val t = File(file.path + ".new"); t.writeText(JSON.encodeToString(s))
            Files.move(t.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            saved = s; true
        } catch (e: IOException) { false }
    }
}
