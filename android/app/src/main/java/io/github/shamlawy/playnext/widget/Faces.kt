package io.github.shamlawy.playnext.widget

import io.github.shamlawy.playnext.data.Backup
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.JsDate
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Nexi
import io.github.shamlawy.playnext.data.Queue
import io.github.shamlawy.playnext.data.Rank
import io.github.shamlawy.playnext.data.localMidnight
import java.time.ZoneId

/**
 * What the four home-screen widgets say (Phase 3 piece 8, android/parity/3-map/2-rail-reel-widgets.md §4, 3-critic.md
 * (a), M1, X3), worked out from your games off Main. Pure: the clock and the zone are passed in, so JVM tests check it.
 * Every widget is read-only until switch day: a tap only opens the app (a `playnext://open` link, [link]).
 *
 * - Play next: On deck's #1 (`rk.onDeck(1)[0]`, the Home pick's "Play this next") and its Queue headline (`qkStat`).
 * - Countdown: Home's Next out rule (a game out today first, else the first one still to come, else the latest dated).
 * - Nexi: Home's line in his voice (`nxHomeLine`) with `deckWhy` under it; a release day's party line wins.
 * - Top 3: On deck's three (`Queue.deck("all", 3)`, so #1 is Play next's game; no tier badges: those are played games).
 */
class Faces(private val q: Queue, private val nx: Nexi, private val now: Long, private val zone: ZoneId) {
    private val lib: Library = q.lib
    private val rk: Rank = q.rk
    private val today = JsDate.todayLocal(now, zone)

    /** Play next: the game, its kicker and its headline ("Ready to play", "Out in 3 days", "4 h left"). */
    data class Pick(val g: Game, val kick: String, val head: String)

    val pick: Pick? by lazy { q.deck("all", 1).firstOrNull()?.let { Pick(it, "Play this next", q.stat(it).head) } }

    /** Countdown: the game, the big number ("" when it's out), what it counts ("days", "day") and the line under it. */
    data class Count(val g: Game, val big: String, val unit: String, val line: String)

    /** Home's Next out pool (`dated`): games you're still to play with a date, soonest first. */
    private val dated: List<Game> by lazy {
        lib.games.filter { it.date.isNotEmpty() && !rk.isPlayed(it) && !rk.isDropped(it) && JsDate.utcMidnight(it.date) != null }
            .sortedBy { JsDate.utcMidnight(it.date) ?: Long.MAX_VALUE }
    }

    val count: Count? by lazy {
        dated.firstOrNull { it.date == today }?.let { return@lazy Count(it, "", "", "Out today") }
        val fut = dated.firstOrNull { g -> JsDate.localMidnight(g.date, zone)?.let { it > now } == true }
        if (fut != null) {
            val n = Math.ceil((JsDate.localMidnight(fut.date, zone)!! - now) / JsDate.DAY.toDouble()).toInt().coerceAtLeast(1)
            return@lazy Count(fut, "$n", if (n == 1) "day" else "days", if (n == 1) "Out tomorrow" else "Out in $n days")
        }
        dated.lastOrNull()?.let { Count(it, "", "", "Out now") }
    }

    /** Nexi: his line (the game's name in it) and the small line under it; [party] = a release day's ring. */
    data class Say(val before: String, val g: Game?, val after: String, val small: String, val party: Boolean)

    val say: Say by lazy {
        nx.partyLine?.let { return@lazy Say(it, null, "", "Release day", true) }
        val p = pick?.g ?: return@lazy Say(Nexi.NO_PICK, null, "", "", false)
        val v = Nexi.homeLine(Nexi.persona(lib), Backup.str(lib["userName"]).trim())
        Say(v.before, p, v.after, q.deckWhy(p), false)
    }

    /** Top 3: On deck's three, with each one's Queue headline. */
    val top: List<Pick> by lazy { q.deck("all", 3).mapIndexed { i, g -> Pick(g, "#${i + 1}", q.stat(g).head) } }

    companion object {
        /** The link each widget (or a game on it) opens: its page, the Queue, or Home. */
        fun link(kind: Kind, g: Game?): String = when {
            g == null -> if (kind == Kind.Top) "playnext://open?nudge=queue" else "playnext://open?nudge=home"
            kind == Kind.Count -> "playnext://open?nudge=release&g=" + enc(g.id)
            else -> "playnext://open?nudge=game&g=" + enc(g.id)
        }

        private fun enc(s: String) = java.net.URLEncoder.encode(s, Charsets.UTF_8)

        /** Before your games have opened on this phone once (no code, or no copy yet). */
        const val SETUP = "Open Play next to set up"
    }

    enum class Kind { Next, Count, Nexi, Top }
}
