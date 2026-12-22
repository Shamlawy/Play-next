package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.crash.swapIn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

/**
 * What this phone keeps before switch day besides Customise (the owner, Dec 16, android/parity/4-map/3-critic.md §4
 * Q1 b): your "not for me" list, the picked-for-you picks ([Discover]) and the similar games already looked up
 * ([Similar]); the weekly check's pictures join it with their piece. In the app's own store and files, never in your
 * backup; on switch day it joins your games.
 */
object Kept {
    private const val NO = "kept:no"

    /** `sgNope`'s cap: past it the oldest goes. */
    internal const val MAX = 300

    @Volatile private var mem: LinkedHashMap<String, Long>? = null

    /** Goes up when the list changes, so the cards redraw. */
    val rev = MutableStateFlow(0)

    private fun all(): LinkedHashMap<String, Long> = mem ?: synchronized(this) {
        mem ?: LinkedHashMap<String, Long>().also { m ->
            val s = if (Store.ready()) Store.prefs.getString(NO, "").orEmpty() else ""
            (runCatching { Json.parseToJsonElement(s) }.getOrNull() as? JsonObject)?.forEach { (k, v) -> m[k] = Backup.num(v, 0.0, 0.0, 1e15).toLong() }
            mem = m
        }
    }

    /** You said "not for me" to this name ([Similar.key]) on this phone. */
    fun nope(key: String): Boolean = key in all()

    /** `sgNope`: never suggest [key] again, anywhere. */
    fun no(key: String, now: Long) {
        if (key.isEmpty()) return
        synchronized(this) {
            // a new map each time: a screen reading the old one meanwhile is never disturbed
            val m = LinkedHashMap(all())
            m.remove(key)
            m[key] = now
            while (m.size > MAX) m.remove(m.keys.first())
            mem = m
            if (Store.ready()) Store.prefs.edit().putString(NO, JsonObject(m.mapValues { JsonPrimitive(it.value) }).toString()).apply()
        }
        rev.value++
    }

    // ---- lists too big for the store: one small file each (filesDir/kept/) ----

    /** Where they are; null (nothing kept) until the app starts it, so a test only keeps files when it asks to. */
    @Volatile internal var dir: File? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** A kept file as it was last written; null when there's none, or it can't be read. Never on the main thread. */
    internal fun read(name: String): JsonObject? = synchronized(files) {
        dir?.let { d -> runCatching { Json.parseToJsonElement(File(d, "$name.json").readText()) as? JsonObject }.getOrNull() }
    }

    /** The files' own lock, never the "not for me" list's: a swipe mustn't wait for a file. */
    private val files = Any()

    /** Swapped in whole; a phone that can't write it keeps the old one. [o] is read inside the lock, so of two writes the later one has both. Never on the main thread. */
    internal fun write(name: String, o: () -> JsonObject): Unit = synchronized(files) {
        val d = dir ?: return
        val tmp = File(d, "$name.new")
        runCatching {
            d.mkdirs()
            tmp.writeText(o().toString())
            swapIn(tmp, File(d, "$name.json"))
        }.onFailure { tmp.delete() }
    }

    /** What [Similar] found, kept in the background. */
    internal fun answers(now: () -> JsonObject) {
        if (dir != null) scope.launch { write(SIMILAR, now) }
    }

    /** Another code, another library: the kept files were the old one's. */
    internal fun drop() {
        if (dir != null) scope.launch { synchronized(files) { dir?.listFiles()?.forEach { it.delete() } } }
    }

    internal const val SIMILAR = "similar"

    internal fun forget() {
        dir = null
        mem = null
        if (Store.ready()) Store.prefs.edit().remove(NO).apply()
    }

    /** Read the store again (tests: the app reopened). */
    internal fun reopen() { mem = null }
}
