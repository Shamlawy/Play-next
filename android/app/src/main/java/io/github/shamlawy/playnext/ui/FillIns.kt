package io.github.shamlawy.playnext.ui

import android.content.Context
import io.github.shamlawy.playnext.data.Art
import io.github.shamlawy.playnext.data.ArtFill
import io.github.shamlawy.playnext.data.ArtNet
import io.github.shamlawy.playnext.data.Backup
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Hours
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Lookup
import io.github.shamlawy.playnext.data.Practice
import io.github.shamlawy.playnext.data.Screenshots
import io.github.shamlawy.playnext.data.SteamTags
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What fills in by itself after you add a game (Phase 4 piece 3, android/parity/4-map/1-add.md §10): its pictures at
 * once and its colour from them, what it's about, HowLongToBeat's hours, screenshots and Steam's genre tags. Each step
 * stands alone, only ever fills what's empty, and reads the game as it is when its answer lands, so nothing you typed,
 * picked or changed meanwhile is touched. A step that couldn't reach its place is asked again when you come back to the
 * app ([again]), [TRIES] times in all.
 *
 * The web's sweeps over older games (descriptions, colours, Steam tags once a day) wait for switch day: what they find
 * can't be kept in the practice copy. Everything here runs on Main (the calls themselves don't), so two answers never
 * write over each other.
 */
object FillIns {
    enum class Step(val at: Long) { Art(0), About(1_500), Hours(2_500), Shots(3_000), Steam(6_000) }

    private const val TRIES = 3

    /** Off in tests and in CI's made-up library: the app turns it on. */
    @Volatile internal var on = false

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    /** Each added game's steps still to do, and how often each was tried. */
    private val left = LinkedHashMap<String, MutableMap<Step, Int>>()
    private val running = HashMap<String, Job>()

    fun added(ctx: Context, id: String) {
        if (!on) return
        left[id] = Step.entries.associateWithTo(LinkedHashMap()) { 0 }
        go(ctx.applicationContext, id)
    }

    /** The app came back: what couldn't be reached is asked again. */
    fun again(ctx: Context) {
        if (on) for (id in left.keys.toList()) go(ctx.applicationContext, id)
    }

    /** Genres from Steam switched on: the games added while it was off get their tags now. */
    fun steam(ctx: Context) {
        val lib = lib() ?: return
        if (on) for (id in Practice.addedIds(Games.practiced(Practice.ADDED))) {
            val g = Practice.game(lib, id, Games::practiced) ?: continue
            if (g["stTags"] != null || Backup.truthy(g["stNo"]) || running[id]?.isActive == true) continue
            left.getOrPut(id) { LinkedHashMap() }[Step.Steam] = 0
            go(ctx.applicationContext, id)
        }
    }

    private fun go(ctx: Context, id: String) {
        if (running[id]?.isActive == true) return
        val steps = left[id] ?: return
        running[id] = scope.launch {
            for (s in steps.keys.toList()) launch {
                delay(s.at)
                val done = try {
                    run(ctx, id, s)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    false
                }
                val n = (steps[s] ?: 0) + 1
                if (done || n >= TRIES) steps.remove(s) else steps[s] = n
                if (steps.isEmpty()) left.remove(id)
            }
        }
    }

    private fun lib(): Library? = (Games.state.value as? Games.State.Ready)?.lib

    /** The game as it is now, changes the rebuilt copy doesn't hold yet included; null once it's deleted. */
    private fun game(id: String): Game? = lib()?.let { Practice.game(it, id, Games::practiced) }

    private fun write(id: String, f: Map<String, JsonElement>) {
        if (f.isNotEmpty() && game(id) != null) practiceFill(id)(f)
    }

    /** One step; true when there's nothing more to ask. */
    private suspend fun run(ctx: Context, id: String, s: Step): Boolean {
        val lib = lib() ?: return false
        val g = game(id) ?: return true
        return when (s) {
            Step.Art -> {
                val got = ArtFill.find(lib, g, cc(ctx, lib))
                got.top?.let { t -> game(id)?.let { write(id, ArtFill.write(it, t)) } }
                colour(ctx, id) && got.ok
            }
            Step.About -> {
                if (Games.rawgKey.isEmpty() || Backup.str(g["about"]).isNotEmpty() || Backup.truthy(g["aboutTry2"])) return true
                val r = ArtNet.pull(Games.rawgKey, g) as? Lookup.Found.Game ?: return false
                game(id)?.let { write(id, Lookup.about(it, r)) }
                true
            }
            Step.Hours -> {
                if (Hours.off(lib) || g.comp || Hours.has(g)) return true
                // hours you typed in the meantime stay yours
                Hours.fetch(lib, g, { Games.clock() }, force = true) { f -> if (game(id)?.let(Hours::auto) == true) write(id, f) }
                Hours.of(g)?.err?.isEmpty() == true
            }
            Step.Shots -> {
                Screenshots.fetch(lib, g, Games.rawgKey, cc(ctx, lib), { Games.clock() })
                Screenshots.err[id] == null
            }
            Step.Steam -> {
                if (SteamTags.off(lib) || g.comp) return true
                val f = SteamTags.fetch(g, cc(ctx, lib), Games.clock()) ?: return false
                game(id)?.let { write(id, f + SteamTags.apply(Game(JsonObject(it.o + f)), SteamTags.off(lib() ?: lib))) }
                true
            }
        }
    }

    /** `colJob` for one game: its colour read from its picture (the cover, else the backdrop) unless you picked one; false = couldn't read it. */
    private suspend fun colour(ctx: Context, id: String): Boolean {
        fun src(g: Game) = listOf("img", "hero", "bg").map { Backup.str(g[it]) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        val g = game(id) ?: return true
        val src = src(g)
        if (src.isEmpty() || !Art.colourAuto(g.o) || Backup.str(g["colourOf"]) == Art.colKey(src)) return true
        val c = EditPics.colour(ctx, src) ?: return false
        val now = game(id) ?: return true
        if (src(now) == src && Art.colourAuto(now.o)) write(id, mapOf("colour" to JsonPrimitive(c), "colourOf" to JsonPrimitive(Art.colKey(src))))
        return true
    }

    private fun cc(ctx: Context, lib: Library) = Art.cc(lib, java.util.TimeZone.getDefault().id, ctx.resources.configuration.locales[0]?.country.orEmpty())

    internal fun forget() {
        running.values.forEach { it.cancel() }
        running.clear(); left.clear(); on = false
    }

    /** What's still to do for a game (tests). */
    internal fun todo(id: String): Set<Step> = left[id]?.keys?.toSet() ?: emptySet()
}
