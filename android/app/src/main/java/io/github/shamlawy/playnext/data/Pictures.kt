package io.github.shamlawy.playnext.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The pictures this phone found for your games by itself (Fill missing art, the weekly check: [ArtPass]), kept in one
 * small file ([Kept]) and laid over the backup's games when Games builds a copy, under everything you change yourself.
 * Only ever into a place that is still empty and that you didn't empty on purpose ([ArtFill.gaps]), so a picture picked
 * later on the web wins. Addresses only; on switch day they join your games.
 */
object Pictures {
    private const val FILE = "pictures"

    /** [pics]: `{gameId: {art?, hero?, img?}}`; [tried]: when each game was last looked up. */
    internal class Held(val pics: Map<String, JsonObject>, val tried: Map<String, Long>)

    private val none = Held(emptyMap(), emptyMap())
    @Volatile private var mem: Held? = null

    /** Goes up with another code: what a look that began before it found is for the old library's games, and refused. */
    @Volatile internal var era = 0
        private set

    /** Reads the file the first time: never on the main thread. */
    internal fun held(): Held = mem ?: synchronized(this) {
        mem ?: if (Kept.dir == null) none else (Kept.read(FILE)?.let(::parse) ?: none).also { mem = it }
    }

    private fun parse(o: JsonObject) = Held(
        (o["pics"] as? JsonObject).orEmpty().mapNotNull { (k, v) -> (v as? JsonObject)?.let { k to it } }.toMap(),
        (o["tried"] as? JsonObject).orEmpty().mapValues { Backup.num(it.value, 0.0, 0.0, 1e15).toLong() },
    )

    /** A pass's answers join the kept ones; games that are gone ([ids] = the ones you have) leave. [era]: the one the pass began in. Never on the main thread. */
    internal fun add(found: Map<String, Map<String, JsonElement>>, tried: Map<String, Long>, ids: Set<String>, era: Int = this.era) {
        if (found.isEmpty() && tried.isEmpty()) return
        synchronized(this) {
            if (era != this.era) return
            val was = held()
            val pics = LinkedHashMap(was.pics)
            for ((id, f) in found) if (f.isNotEmpty()) pics[id] = JsonObject(pics[id].orEmpty() + f)
            val h = Held(pics.filterKeys { it in ids }, (was.tried + tried).filterKeys { it in ids })
            mem = h
            Kept.write(FILE) {
                JsonObject(mapOf("pics" to JsonObject(h.pics), "tried" to JsonObject(h.tried.mapValues { JsonPrimitive(it.value) })))
            }
        }
    }

    /** The web's `S` with the kept pictures in its games' empty places; [s] itself when there's nothing to lay. */
    fun laid(s: JsonObject): JsonObject {
        val p = held().pics
        if (p.isEmpty()) return s
        var any = false
        val games = (s["games"] as? JsonArray ?: return s).map { e ->
            val o = e as? JsonObject ?: return@map e
            val f = p[Backup.str(o["id"])] ?: return@map e
            val gaps = ArtFill.gaps(Game(o))
            val put = f.filterKeys { ROLE[it] in gaps }
            if (put.isEmpty()) e else { any = true; JsonObject(o + put) }
        }
        return if (any) JsonObject(s + ("games" to JsonArray(games))) else s
    }

    private val ROLE = mapOf("img" to "cover", "hero" to "hero", "art" to "art")

    /** Another code, another library (the file itself goes with [Kept.drop]). */
    internal fun drop() = synchronized(this) { era++; mem = none }

    /** As when the app opens (tests). */
    internal fun forget() { mem = null }
}
