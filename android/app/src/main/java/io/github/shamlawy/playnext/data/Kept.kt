package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What this phone keeps before switch day besides Customise (the owner, Dec 16, android/parity/4-map/3-critic.md §4
 * Q1 b): your "not for me" list here; the picked-for-you picks and the weekly check's pictures join it with their
 * pieces. In the app's own store, never in your backup; on switch day it joins your games.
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

    internal fun forget() {
        mem = null
        if (Store.ready()) Store.prefs.edit().remove(NO).apply()
    }

    /** Read the store again (tests: the app reopened). */
    internal fun reopen() { mem = null }
}
