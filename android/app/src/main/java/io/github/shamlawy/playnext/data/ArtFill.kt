package io.github.shamlawy.playnext.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * The one writer of pictures nobody picked by hand (`sgdbFillOne`, index.html 4699; android/parity/4-map/3-critic.md X4):
 * the sharpest cover, backdrop and logo for a game's EMPTY places, never over one it has. A logo or a backdrop you took
 * out on purpose stays out. The quiet fill after an add uses it, and later the Settings button and the weekly pass.
 */
object ArtFill {
    /** The places [g] has no picture for and you didn't empty yourself: "cover", "hero", "art". */
    fun gaps(g: Game): Set<String> = buildSet {
        if (Backup.str(g["img"]).isEmpty()) add("cover")
        if (Backup.str(g["hero"]).isEmpty() && !Backup.truthy(g["bgOff"])) add("hero")
        if (Backup.str(g["art"]).isEmpty() && !Backup.truthy(g["artCleared"])) add("art")
    }

    /** [t]'s pictures for [g]'s empty places, as the game's own fields. */
    fun write(g: Game, t: Art.Top): Map<String, JsonElement> {
        val gaps = gaps(g)
        val out = LinkedHashMap<String, JsonElement>()
        if ("art" in gaps && t.art.isNotEmpty()) out["art"] = JsonPrimitive(t.art)
        if ("hero" in gaps && t.hero.isNotEmpty()) out["hero"] = JsonPrimitive(t.hero)
        if ("cover" in gaps && t.cover.isNotEmpty()) out["img"] = JsonPrimitive(t.cover)
        return out
    }

    /** What's asked for [g]: its Steam id and Switch 2 too, so the stores don't have to guess by name (M3). */
    fun ask(lib: Library, g: Game, cc: String): ArtNet.Ask = ArtNet.Ask(
        g.title, Reviews.stId(g), cc, Art.psCC(lib, cc),
        Rank.platList(g["platforms"]).any { SW2.containsMatchIn(it) }, "", "",
    )

    private val SW2 = Regex("switch\\s*2", RegexOption.IGNORE_CASE)

    /** The pictures found for [g] (null: none), and whether every place could be asked (a failure is asked again later). */
    class Got(val top: Art.Top?, val ok: Boolean)

    suspend fun find(lib: Library, g: Game, cc: String): Got {
        if (g.title.isEmpty() || gaps(g).isEmpty()) return Got(null, true)
        val (top, err) = ArtNet.auto(ask(lib, g, cc))
        return Got(top, top != null || err == null)
    }
}
