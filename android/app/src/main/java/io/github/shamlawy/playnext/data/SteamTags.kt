package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.gen.Web
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Genres from Steam (`stGenres` / `stApply` / `stSync`, index.html 20109-20160): the tags Steam's players vote on
 * (Souls-like, Metroidvania, JRPG…) go first in a game's genres, and the ones added are remembered in `g.stG`, so
 * turning the switch off takes exactly those away again.
 */
object SteamTags {
    private val GENERIC: Set<String> by lazy { Web.ST_GENERIC.toSet() }
    private val BROAD: Set<String> by lazy { Web.ST_BROAD.toSet() }

    /** Settings › Games database › Genres from Steam (`S.stGenOff`, true = off). */
    fun off(lib: Library): Boolean = (lib["stGenOff"] as? JsonPrimitive)?.content == "true"

    private fun strs(e: JsonElement?): List<String> = (e as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    /** `stGenres`: up to three of the specific tags, then broad ones from the first six until there are four. */
    fun genres(tags: List<String>): List<String> {
        val t = tags.take(12)
        val out = t.filter { it.lowercase() !in GENERIC }.take(3).toMutableList()
        for (x in t.take(6)) {
            if (out.size >= 4) break
            if (x.lowercase() in BROAD && x !in out) out += x
        }
        return out
    }

    private fun nk(t: String) = t.lowercase().replace(Regex("[^a-z0-9]+"), "")

    /** `stApply(g)`: the fields that change (`genres`, `stG`) with the switch [off] or on; empty when nothing does. */
    fun apply(g: Game, off: Boolean, tags: List<String> = strs(g["stTags"])): Map<String, JsonElement> {
        val was = strs(g["stG"])
        val all = Rank.platList(g["genres"])
        val base = all.filter { it !in was }
        if (off || tags.isEmpty()) return if (was.isEmpty()) emptyMap() else mapOf("genres" to JsonPrimitive(base.joinToString(", ")), "stG" to JsonNull)
        // "Story Rich" (Steam) and "Story-rich" (RAWG) are one genre
        val add = genres(tags).filter { x -> base.none { nk(it) == nk(x) } }
        val out = LinkedHashMap<String, JsonElement>()
        val next = (add + base).take(6)
        if (next != all) out["genres"] = JsonPrimitive(next.joinToString(", "))
        if (add != was || g["stG"] == null) out["stG"] = JsonArray(add.map(::JsonPrimitive))
        return out
    }

    /** The switch flipped: every game's changed genres into the practice copy ([cur] = the practice games now). */
    fun flip(lib: Library, off: Boolean, cur: JsonElement?): JsonElement? {
        var out = cur
        for (g in lib.games) apply(g, off).takeIf { it.isNotEmpty() }?.let { out = Practice.fields(out, g.id, it) }
        return out
    }

    private val realPost: suspend (String) -> String = { body ->
        io.github.shamlawy.playnext.net.Net.call(io.github.shamlawy.playnext.net.Net.postJson(io.github.shamlawy.playnext.net.Net.helper("/steam"), body)) { r ->
            if (!r.isSuccessful) throw Recap.HelperError("HTTP ${r.code}")
            r.body.string()
        }
    }
    @Volatile internal var post = realPost
    internal fun forget() { post = realPost }

    /**
     * One game's tags from Steam (`stSync`'s call for it alone): `stId`, `stTags` (15), `stAt`; `stNo` when Steam doesn't
     * have it. Null when Steam or the helper couldn't answer: asked again later. [apply] is left to the caller, on the
     * game as it is by then.
     */
    suspend fun fetch(g: Game, cc: String, now: Long): Map<String, JsonElement>? {
        val item = JsonObject(mapOf("k" to JsonPrimitive(g.id), "t" to JsonPrimitive(g.title), "st" to JsonPrimitive(Reviews.stId(g))))
        val r = try {
            val j = Json.parseToJsonElement(post(JsonObject(mapOf("cc" to JsonPrimitive(cc), "items" to JsonArray(listOf(item)))).toString())) as? JsonObject
            (j?.get("res") as? JsonObject)?.get(g.id) as? JsonObject
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: return null
        if (Backup.truthy(r["none"])) return mapOf("stNo" to JsonPrimitive(now))
        val st = Backup.num(r["st"], 0.0, 0.0, 1e12).toLong()
        if (Backup.truthy(r["err"]) || st <= 0) return null
        return linkedMapOf("stId" to JsonPrimitive(st), "stTags" to JsonArray(strs(r["tags"]).take(15).map(::JsonPrimitive)), "stAt" to JsonPrimitive(now), "stNo" to JsonNull)
    }
}
