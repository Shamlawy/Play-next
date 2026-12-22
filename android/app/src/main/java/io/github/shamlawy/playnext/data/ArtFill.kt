package io.github.shamlawy.playnext.data

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

/**
 * The one writer of pictures nobody picked by hand (`sgdbFillOne`, index.html 4699; android/parity/4-map/3-critic.md X4):
 * the sharpest cover, backdrop and logo for a game's EMPTY places, never over one it has. A picture you took
 * out on purpose stays out ([CLEARED], written by Edit's Save and by Add). The quiet fill after an add uses it, and the
 * Settings button and the weekly pass ([ArtPass]).
 */
object ArtFill {
    /**
     * "You took this one out", by the picture's field. Android's own marks: the web only notes it in its open Edit and
     * forgets it at Save, so a picture taken out there can't be told from one that never was. Its No backdrop is `bgOff`.
     */
    val CLEARED = mapOf("img" to "imgCleared", "hero" to "heroCleared", "art" to "artCleared")

    /** The places [g] has no picture for and you didn't empty yourself: "cover", "hero", "art". */
    fun gaps(g: Game): Set<String> = buildSet {
        fun open(k: String) = Backup.str(g[k]).isEmpty() && !Backup.truthy(g[CLEARED.getValue(k)])
        if (open("img")) add("cover")
        if (open("hero") && !Backup.truthy(g["bgOff"])) add("hero")
        if (open("art")) add("art")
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
