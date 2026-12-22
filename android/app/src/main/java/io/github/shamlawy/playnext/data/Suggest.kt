package io.github.shamlawy.playnext.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/**
 * A game suggested to you (android/parity/4-map/2-discover-share-camera-db.md §1): what Similar's cards show and the
 * preview deck opens, whoever picked it. [rawg] is RAWG's own record, looked up when it's first needed and then kept.
 * One object per card on screen, compared by identity.
 */
class Suggestion(
    val name: String, val why: String, val img: String, val img2: String, val meta: String,
    val who: Who, val st: Long = 0, val tags: List<String> = emptyList(), val desc: String = "",
    @Volatile internal var rawg: JsonObject? = null,
    /** Discover's own ([Discover]): how strongly it fits you, and the games of yours that led to it. */
    val sc: Double = 0.0, val from: List<String> = emptyList(),
) {
    enum class Who { Nexi, Steam, Share }

    /** What the preview found so far. [failed]: nothing could be reached, so the next look asks again. */
    class Info(val full: JsonObject? = null, val shots: List<String> = emptyList(), val src: String = "", val done: Boolean = false, val failed: Boolean = false)

    val info = MutableStateFlow(Info())
    internal val loading = java.util.concurrent.atomic.AtomicBoolean(false)

    val key: String by lazy { Similar.key(name) }
}

/**
 * The preview deck's lookups and what an add from it writes (`sgResolve`, `gpLoad`, `gpFacts`, `sgAdd`; index.html
 * 22290-22315, 22436-22468). An add goes through [Add]'s own form rules on a fresh form, so it never touches the Add
 * screen's half-filled one (3-critic.md M2).
 */
object Suggest {
    // ---- RAWG's record ----

    /** `sgResolve`: the record behind [it]: its own, else RAWG's closest name at .6 or more. Null: no key, or RAWG doesn't have it. Throws when RAWG can't be reached. */
    suspend fun resolve(it: Suggestion, key: String): JsonObject? {
        it.rawg?.takeIf { r -> Backup.truthy(r["id"]) }?.let { r -> return r }
        if (key.isEmpty()) return null
        val r = Similar.rawg(key, "games?search=" + Similar.enc(it.name) + "&search_precise=true&page_size=8")
        return Similar.best(r["results"] as? JsonArray, it.name)?.also { h -> it.rawg = h }
    }

    /** RAWG's platform names of a record. */
    private fun plats(o: JsonObject?): List<String> = (o?.get("platforms") as? JsonArray).orEmpty().mapNotNull { p ->
        ((p as? JsonObject)?.get("platform") as? JsonObject)?.get("name")?.let(Backup::str)?.ifEmpty { null }
    }

    internal class Got<T>(val v: T?, val failed: Boolean)

    /** The calls themselves: one left waiting past its limit ends here on its own. */
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /**
     * One lookup with its own time limit: one that never answers mustn't leave the card on "Getting…" for good (v250).
     * The call runs apart, because a blocking one can't be stopped half-way: past the limit only the wait ends.
     */
    internal suspend fun <T> lim(ms: Long, f: suspend () -> T?): Got<T> = try {
        val call = calls.async { f() }
        Got(withTimeout(ms) { call.await() }, false)
    } catch (e: TimeoutCancellationException) {
        Got(null, true)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Got(null, true)
    }

    /** `gpLoad`: the full record (story, facts) and up to five screenshots, once per suggestion; one where nothing answered is asked again at the next look. Never throws. */
    suspend fun load(it: Suggestion, key: String, cc: String, pscc: String) {
        val was = it.info.value
        if (was.done && !was.failed || !it.loading.compareAndSet(false, true)) return
        try {
            if (was.failed) it.info.value = Suggestion.Info()
            val h = lim(10_000) { resolve(it, key) }
            val id = Backup.str(h.v?.get("id"))
            coroutineScope {
                val full = async { if (id.isEmpty()) Got(null, false) else lim(12_000) { Similar.rawg(key, "games/" + Similar.enc(id)) } }
                val art = async { lim(15_000) { Screenshots.stores(it.name, it.st, cc, pscc) } }
                val rs = async { if (id.isEmpty()) Got(null, false) else lim(12_000) { Similar.rawg(key, "games/" + Similar.enc(id) + "/screenshots?page_size=6") } }
                val f = full.await()
                val a = art.await()
                val (s, l) = Screenshots.pick(Art.stores(a.v), plats(f.v ?: h.v))
                var shots = l.map { p -> Screenshots.big(p.u) }
                var src = if (s.isNotEmpty()) Art.srcName(s) else ""
                val r = rs.await()
                if (shots.size < 3) {
                    val more = (r.v?.get("results") as? JsonArray).orEmpty().mapNotNull { x -> Backup.str((x as? JsonObject)?.get("image")).ifEmpty { null } }
                        .take(5 - shots.size).map { u -> u.replace("/media/screenshots/", "/media/resize/1280/-/screenshots/") }
                    if (shots.isEmpty() && more.isNotEmpty()) src = "RAWG"
                    shots = shots + more
                }
                val missed = h.failed || f.failed || a.failed || Screenshots.bad(a.v)
                it.info.value = Suggestion.Info(f.v, shots, src, done = true, failed = missed && f.v == null && shots.isEmpty())
            }
        } finally {
            it.loading.set(false)
        }
    }

    // ---- what the preview says ----

    /** The name shown: RAWG's own once the full record is in. */
    fun title(it: Suggestion, i: Suggestion.Info): String = Backup.str(i.full?.get("name")).ifEmpty { it.name }

    /** The story: RAWG's description, else Steam's line; empty while there's none ([waiting] says why). */
    fun story(it: Suggestion, i: Suggestion.Info): String = Backup.str(i.full?.get("description_raw")).trim().ifEmpty { it.desc.trim() }

    fun waiting(i: Suggestion.Info): String = when {
        i.failed -> "Couldn't load the details right now."
        i.done -> "No story turned up for this one."
        else -> "Getting screenshots and the full story…"
    }

    /** `gpFacts`: the year ("2027 · coming"), the platforms' names, Metacritic, RAWG players' hours, three genres (else the first tags). */
    class Facts(val year: String, val plats: List<String>, val mc: Int, val hours: Int, val genres: List<String>)

    fun facts(it: Suggestion, i: Suggestion.Info, now: Long): Facts {
        val o = i.full ?: it.rawg
        val rel = Backup.str(o?.get("released"))
        val coming = JsDate.utcMidnight(rel)?.let { t -> t > now } ?: false
        val genres = (o?.get("genres") as? JsonArray)?.mapNotNull { x -> Backup.str((x as? JsonObject)?.get("name")).ifEmpty { null } }
        return Facts(
            if (rel.length >= 4) rel.take(4) + (if (coming) " · coming" else "") else "",
            plats(o).map(Add::platName).distinct(),
            Backup.num(o?.get("metacritic"), 0.0, 0.0, 100.0).toInt(),
            Backup.num(o?.get("playtime"), 0.0, 0.0, 1e5).toInt(),
            (genres?.takeIf { l -> l.isNotEmpty() } ?: it.tags).take(3),
        )
    }

    // ---- the add ----

    sealed interface Result {
        /** You have it already: nothing was written. */
        data class Have(val game: Game) : Result

        /** The practice keys' new values and the game; [slip] is the shape of a match that gave another name (no names in it), else empty. */
        class Added(val edits: Map<String, JsonElement>, val game: Game, val slip: String) : Result
        data class Said(val text: String) : Result
    }

    /** `sgHave` over your games as they are now: one just added that the rebuilt copy doesn't hold yet counts, a deleted one doesn't. */
    fun have(lib: Library, name: String, cur: (String) -> JsonElement?): Game? = mine(lib, cur) { Similar.same(it.title, name) >= .9 }

    /** The same for a suggestion, also by its Steam id and RAWG's record: RAWG can know it under a longer name than Steam. */
    fun have(lib: Library, x: Suggestion, cur: (String) -> JsonElement?): Game? {
        val rawg = Backup.str(x.rawg?.get("id"))
        return mine(lib, cur) { g ->
            Similar.same(g.title, x.name) >= .9 || x.st > 0 && Backup.str(g["stId"]) == x.st.toString() || rawg.isNotEmpty() && Backup.str(g["rawgId"]) == rawg
        }
    }

    private fun mine(lib: Library, cur: (String) -> JsonElement?, same: (Game) -> Boolean): Game? {
        val gone = (cur(Practice.GONE) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
        return lib.games.firstOrNull { it.id !in gone && same(it) }
            ?: Practice.addedIds(cur(Practice.ADDED)).filter { it !in gone }.firstNotNullOfOrNull { id -> Practice.game(lib, id, cur)?.takeIf(same) }
    }

    /** The add's own fields over the form's: the why as its line, Steam's id and tags (its genres first, unless switched off), the story. */
    internal fun extras(made: JsonObject, it: Suggestion, steamOff: Boolean, now: Long): JsonObject {
        val m = LinkedHashMap<String, JsonElement>(made)
        if (it.why.isNotEmpty()) m["desc"] = JsonPrimitive(it.why.replace(Regex("^Steam players who like .* love this · "), "Steam fans: ").take(90))
        if (it.st > 0) {
            m["stId"] = JsonPrimitive(it.st)
            m["stTags"] = JsonArray(it.tags.take(15).map(::JsonPrimitive))
            m["stAt"] = JsonPrimitive(now)
            m += SteamTags.apply(Game(JsonObject(m)), steamOff)
        }
        val about = Backup.str(it.info.value.full?.get("description_raw")).trim()
        if (about.isNotEmpty()) m["about"] = JsonPrimitive(about.take(1200))
        return JsonObject(m)
    }

    private val adding = ConcurrentHashMap.newKeySet<String>()

    /** The suggestions being added right now ([Suggestion.key]): their Add waits, so a second tap never makes a second copy (M1). */
    val busy = MutableStateFlow<Set<String>>(emptySet())

    /**
     * `sgAdd`: RAWG's record for [it] becomes a game in your Queue, seated at hype 7 (the owner, Dec 16: 3b). Null when
     * it's being added already. [lib] is read again after the lookup, so what changed meanwhile counts; [write] keeps
     * the result before anything else can add, so two quick swipes never take one place.
     */
    suspend fun add(it: Suggestion, key: String, lib: () -> Library?, now: () -> Long, zone: ZoneId, cur: (String) -> JsonElement?, write: (Map<String, JsonElement>) -> Unit): Result? {
        if (!adding.add(it.key)) return null
        busy.value = adding.toSet()
        try {
            val l0 = lib() ?: return Result.Said(NO_GAMES)
            have(l0, it, cur)?.let { g -> return Result.Have(g) }
            if (key.isEmpty()) return Result.Said(Add.NO_KEY)
            val got = lim(10_000) { resolve(it, key) }
            val h = got.v ?: return Result.Said(if (got.failed) Add.OFFLINE else "Couldn't find ${it.name} on RAWG")
            val l = lib() ?: return Result.Said(NO_GAMES)
            val hit = Add.Hit(h)
            // RAWG's own name can be one you have under it ("X" picked, "X: Complete" in both): no second copy
            (have(l, it, cur) ?: have(l, hit.name, cur))?.let { g -> return Result.Have(g) }
            val t = now()
            val d = Add.fill(hit, Add.blank(), t, zone).first
            val a = Add.add(l, d, t, zone, cur) { made -> extras(made, it, SteamTags.off(l), t) } ?: return Result.Said("Couldn't find ${it.name} on RAWG")
            write(a.edits)
            return Result.Added(a.edits, a.game, slip(it.name, hit))
        } finally {
            adding.remove(it.key)
            busy.value = adding.toSet()
        }
    }

    const val NO_GAMES = "Open your games first."

    /** Nexi learns (v236): RAWG gave a game with another name or number than the one picked; how alike and its year, never the names (the repo is public). */
    internal fun slip(picked: String, h: Add.Hit): String {
        val s = Similar.same(h.name, picked)
        val nums = Similar.simNums(h.name) != Similar.simNums(picked)
        if (s >= .9 && !nums) return ""
        return "names ${Math.round(s * 100)}% alike" + (if (nums) ", numbers differ" else "") + (h.released.take(4).let { y -> if (y.isEmpty()) ", no year" else ", from $y" })
    }

    internal fun forget() { adding.clear(); busy.value = emptySet() }
}
