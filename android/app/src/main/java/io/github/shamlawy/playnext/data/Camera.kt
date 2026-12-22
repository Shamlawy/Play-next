package io.github.shamlawy.playnext.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One line of words the reader found: where it is and how tall, in the upright picture's own pixels. */
class OcrLine(val text: String, val left: Float, val top: Float, val width: Float, val height: Float) {
    val right get() = left + width
    val bottom get() = top + height

    companion object {
        /** Only what you see: the viewfinder ([aspect] = its width / height) shows the middle of the camera's picture ([w] x [h]). */
        fun seen(l: List<OcrLine>, w: Float, h: Float, aspect: Float): List<OcrLine> {
            if (aspect <= 0f || w <= 0f || h <= 0f) return l
            val vw = min(w, h * aspect)
            val vh = min(h, w / aspect)
            return l.filter { abs(it.left + it.width / 2 - w / 2) <= vw / 2 && abs(it.top + it.height / 2 - h / 2) <= vh / 2 }
        }
    }
}

/**
 * What a box or a screen says (Phase 4 piece 8; android/parity/4-map/2-discover-share-camera-db.md §11): the names worth
 * looking up, the biggest type first; [lead] of them hold the tallest line. [words] are all its words, the small print's
 * and its edition's too (they can say it's another game), [loose] the numbers standing alone (a rating, a price, or the
 * "2" of a name).
 */
class BoxText(val names: List<String>, val lead: Int, val words: Set<String>, val loose: Set<String>) {
    companion object {
        private const val MOST = 6
        private const val LONGEST = 80
        private val I = RegexOption.IGNORE_CASE

        /** The consoles: their numbers aren't the game's (L367). */
        private val console = Regex("\\b(?:nintendo switch(?: ?2)?|switch 2|nintendo (?:3ds|ds|wii u|wii)|wii u|play ?station(?: ?(?:[1-5]|vita|vr2?))?|ps ?[1-5]|xbox(?: 360| one| series(?: ?[xs]\\b(?: ?[|/&] ?[xs]\\b)?)?)?)(?![\\p{L}\\d])", I)
        private val edition = Regex("\\s*[-–—:]?\\s*\\b(?:standard|deluxe|digital deluxe|premium|ultimate|gold|complete|collector['’]?s|limited|special|launch|day (?:one|1)|game of the year|goty|(?:nintendo )?switch 2)\\s+edition\\b.*$", I)
        private val signs = Regex("[\\u2122\\u00AE\\u00A9]")
        private val space = Regex("\\s+")
        private val token = Regex("[^\\p{L}\\p{N}]+")
        private val number = Regex("^(?:\\d{1,4}|[IVX]{1,5})$")
        private const val EDGES = " .,:;|-–—_*•·\"'’‘“”/\\()[]"

        /** A line made only of these is the box's, not the game's. */
        private val NOISE = ("esrb pegi cero usk everyone teen mature rating rated pending rp ages age years up www com http https " +
            "playstation ps4 ps5 ps3 vita xbox series one nintendo switch steam pc dvd rom blu ray disc cd hd 4k hdr uhd " +
            "standard deluxe edition collector collectors ultimate premium gold limited preorder pre order day only on exclusive console " +
            "online offline play player players multiplayer co op includes included content contents official licensed product new sale " +
            "download code game games in the a of and for your or with to from requires required internet subscription sold separately enhanced optimized x s pro").split(' ').toSet()

        /** Its consoles' names and its edition cut off, no trademark signs. A console's name that starts a longer one stays as well ("Nintendo Switch Sports"). */
        internal fun clean(t: String): String =
            t.replace(signs, "").replace(edition, "").replace(console, " ").replace(space, " ").trim { it in EDGES }

        /** An edition's own words, without its console's: "X" and "X Special Edition" can be two games. */
        private fun editionWords(t: String) = edition.find(t)?.let { Similar.wordSet(it.value.replace(console, " ")) }.orEmpty()

        private fun tokens(t: String) = t.lowercase().split(token).filter(String::isNotEmpty)
        private fun letters(t: String) = t.count(Char::isLetter)

        private fun title(t: String): Boolean {
            val w = tokens(t)
            if (letters(t) < 3 || t.count(Char::isDigit) > letters(t)) return false
            if (t.filter(Char::isLetter).lowercase().toSet().size < 2) return false
            return w.any { it !in NOISE && !it.all(Char::isDigit) }
        }

        private class L(val t: String, val at: OcrLine, val num: Boolean)

        /** One above the other, less than a line and a half apart. */
        private fun under(a: OcrLine, b: OcrLine): Boolean {
            val gap = b.top - a.bottom
            val small = min(a.height, b.height)
            val shared = min(a.right, b.right) - max(a.left, b.left)
            return b.top > a.top && gap > -small * .5f && gap < small * 1.5f && shared > min(a.width, b.width) * .2f
        }

        private fun beside(a: OcrLine, b: OcrLine): Boolean {
            val shared = min(a.bottom, b.bottom) - max(a.top, b.top)
            val gap = max(a.left, b.left) - min(a.right, b.right)
            return shared > min(a.height, b.height) * .5f && gap > -min(a.width, b.width) * .5f && gap < max(a.height, b.height) * 1.5f
        }

        private fun touch(a: L, b: L) = under(a.at, b.at) || under(b.at, a.at) || beside(a.at, b.at)

        private fun ratio(a: L, b: L) = min(a.at.height, b.at.height) / max(a.at.height, b.at.height)

        /** [from] and the lines that run on from it while [ok] holds between neighbours, read top to bottom; at most four. */
        private fun chain(all: List<L>, from: L, ok: (L, L) -> Boolean): List<L> {
            val got = mutableListOf(from)
            while (got.size < 4) {
                got += all.filter { x -> x !in got && got.any { y -> touch(x, y) && ok(x, y) } }.maxByOrNull { it.at.height } ?: break
            }
            // on one row, left to right
            return got.sortedWith { a, b -> if (beside(a.at, b.at) && !under(a.at, b.at) && !under(b.at, a.at)) a.at.left.compareTo(b.at.left) else a.at.top.compareTo(b.at.top) }
        }

        private fun List<L>.text() = joinToString(" ") { it.t }

        fun of(lines: List<OcrLine>): BoxText {
            val all = lines.filter { it.height > 0f }.mapNotNull { o ->
                val t = clean(o.text)
                when {
                    number.matches(t) -> L(t, o, true)
                    title(t) -> L(t, o, false)
                    else -> null
                }
            }
            val said = all.filter { !it.num }.sortedByDescending { it.at.height }
            val tall = said.firstOrNull()?.at?.height ?: return BoxText(emptyList(), 0, emptySet(), emptySet())
            val near = all.filter { it.num || it.at.height >= tall * .3f }
            val names = LinkedHashMap<String, String>()
            val used = HashSet<L>()
            var lead = 0
            fun take(l: List<L>) {
                val t = l.text()
                if (names.size < MOST && t.length <= LONGEST && Similar.normT(t).length >= 2 && names.putIfAbsent(Similar.normT(t), t) == null) used += l
            }
            for ((i, x) in said.filter { it.at.height >= tall * .35f }.take(3).withIndex()) {
                // a title on two lines in one size, with the number under or beside it
                take(chain(near, x) { a, b -> if (a.num || b.num) ratio(a, b) >= .6f else ratio(a, b) >= .75f })
                // a small line over a big one ("The Tale of" / "Lantern")
                if (i == 0) take(chain(near, x) { a, b -> ratio(a, b) >= .45f })
                take(listOf(x))
                raw(x)?.let { r -> if (names.size < MOST) names.putIfAbsent(Similar.normT(r), r) }
                if (i == 0) lead = names.size
            }
            val loose = near.filter { it.num && it !in used }.flatMap { Similar.wordSet(it.t) }.toSet()
            return BoxText(names.values.toList(), lead, (all.flatMap { Similar.wordSet(it.t) } + lines.flatMap { editionWords(it.text) }).toSet(), loose)
        }

        /** A line that starts with a console's name and goes on: whole, in case that is the game's name. */
        private fun raw(x: L): String? {
            val t = x.at.text.replace(signs, "").replace(edition, "").replace(space, " ").trim { it in EDGES }
            val m = console.find(t) ?: return null
            return t.takeIf { m.range.first == 0 && m.range.last < t.lastIndex }
        }
    }
}

/** A game the camera might be looking at: one of yours ([mine]) or RAWG's. [pop]: how many RAWG players have it. */
@Immutable
class Spot internal constructor(val id: String, val name: String, val pop: Long, val mine: Boolean, make: () -> Suggestion) {
    /** One card for as long as the game is in sight: the preview keeps what it looked up. */
    val card by lazy(make)
    internal val key = Similar.key(name)

    /** How well known it is: one you have counts as a known one. */
    internal val known get() = if (mine) 1_000 else pop
    internal val words = Similar.wordSet(name)

    companion object {
        fun mine(g: Game) = Spot("my:" + g.id, g.title, 0, true) { Suggestion(g.title, "", Backup.str(g["img"]), "", "", Suggestion.Who.Share) }

        /** RAWG's results as spots; one without a name or an id is left out. */
        fun rawg(l: JsonArray?): List<Spot> = l.orEmpty().mapNotNull { x ->
            val o = x as? JsonObject ?: return@mapNotNull null
            val p = Similar.pick(o, "")?.takeIf { it.rawg != null } ?: return@mapNotNull null
            Spot("rawg:" + Backup.str(o["id"]), p.name, Backup.num(o["added"], 0.0, 0.0, 1e9).toLong(), false) {
                val c = Similar.card(p)
                Suggestion(c.name, "", c.img, "", c.meta, Suggestion.Who.Share, tags = c.tags, rawg = c.rawg)
            }
        }
    }
}

/** Which game a box's words name. */
object BoxMatch {
    /** [sure]: the one game it is, or null; [picks]: up to three it could be, the likeliest first. */
    class Verdict(val sure: Spot?, val picks: List<Spot>)

    /** This many times the players: one of the two is as good as unknown. */
    private const val FAR = 20

    private class S(val o: Spot, val s: Double, val lead: Boolean, val all: Boolean)

    /** Yours and RAWG's records of one game are one: yours. */
    private fun once(l: List<Spot>): List<Spot> {
        val mine = l.filter { it.mine }.map { it.key }.toSet()
        return l.filter { it.mine || it.key !in mine }.distinctBy { it.id }
    }

    /**
     * Sure: a name read from the box's biggest type is .9 or more the game's, and nothing else on the box says another
     * one. The longest name that's all there wins ("X" and "X: Rebirth" both match a box that says both). Not sure: two
     * games of one name (a remake; RAWG's near-empty copies don't count), a number standing alone that would make it the
     * next one in the series, a second game's name beside it, or a far better known game whose name goes on from the one
     * read (its small print may not have been read).
     */
    fun judge(b: BoxText, opts: List<Spot>): Verdict {
        val lead = b.names.take(b.lead)
        val every = once(opts).map { o ->
            val s = b.names.maxOfOrNull { Similar.same(it, o.name) } ?: 0.0
            // the whole name is somewhere on the box, and it goes on from one read there
            val all = s < .9 && o.words.isNotEmpty() && b.words.containsAll(o.words) &&
                b.names.any { n -> Similar.wordSet(n).let { w -> w.any { x -> !x.all(Char::isDigit) } && o.words.containsAll(w) } }
            S(o, if (all) max(s, .89) else s, lead.any { Similar.same(it, o.name) >= .9 }, all)
        }.sortedWith(compareByDescending<S> { it.s >= .9 }.thenByDescending { it.o.words.size.takeIf { _ -> it.s >= .9 } ?: 0 }.thenByDescending { it.s }.thenByDescending { it.o.mine }.thenByDescending { it.o.pop })
        val top = every.firstOrNull { it.s >= .9 && it.lead }
        val bigger = { x: S -> top != null && !top.o.mine && x.o.words.size > top.o.words.size && x.o.words.containsAll(top.o.words) && x.o.known >= FAR * max(1, top.o.pop) }
        val l = every.filter { it.s >= .6 || bigger(it) }
        val clash = top != null && l.any { x ->
            x !== top && when {
                bigger(x) -> true
                x.all -> !top.o.words.containsAll(x.o.words)
                x.s < .9 -> false
                x.o.words == top.o.words -> !top.o.mine && x.o.pop * FAR >= top.o.pop
                else -> !top.o.words.containsAll(x.o.words)
            }
        }
        return Verdict(top?.o?.takeIf { !clash }, l.take(3).map { it.o })
    }
}

/**
 * The camera's mind (`§11`): fed the words of about three pictures a second, it says when it's sure of the game (the
 * same one three pictures running, two for one of yours) and, after a while of reading without being sure, up to three
 * to pick from. It names what to search on RAWG ([ask]) and is told what came back ([answer]). Not for two threads at
 * once: its holder runs it on one.
 */
class Sight(private val lib: () -> Library?, private val key: () -> Boolean) {
    /** What the screen shows: [hold] = a name is being checked. */
    class Look(val hold: Boolean, val strip: Strip?, val sure: Suggestion? = null)

    /** Not sure: up to three games, the name read (for Add's search), whether only your own games could be matched, and whether this opening has looked up all it may. */
    @Immutable
    class Strip(val picks: List<Spot>, val typed: String, val alone: Boolean, val spent: Boolean = false)

    private val cache = HashMap<String, List<Spot>>()
    private val yours = HashMap<String, List<Spot>>()
    private var from: Library? = null
    private var last = emptySet<String>()
    private var on = ""
    private var streak = 0
    private var blank = 0
    private var since = 0L
    private var born = 0L
    private var left = SEARCHES
    private var total = MOST

    /** The words read steadily off the box in sight; a steady name with none of them is another box. */
    private val box = HashSet<String>()

    /** The strip belongs to the box before this one. */
    private var stale = false
    private var held = false
    private var busy: String? = null
    private var offUntil = 0L
    private var shown = ""
    private var shownAt = 0L
    private var strip: Strip? = null
    private var stripAt = 0L

    /** The next name to look up; null when there's nothing to ask now. Asking marks it asked. */
    private var next: String? = null
    fun ask(): String? = next?.takeIf { busy == null }?.also { busy = it; next = null; left--; total-- }

    /** RAWG's results for [q]; [l] null = it couldn't be reached. */
    fun answer(q: String, l: JsonArray?, reached: Boolean, now: Long) {
        if (busy == q) busy = null
        if (reached) cache[Similar.normT(q)] = Spot.rawg(l) else offUntil = now + 10_000
    }

    /** The preview closed: the same box isn't opened again by itself until it has been out of sight. [keep]: it was one of those offered, and the others stay. */
    fun resume(now: Long, keep: Boolean) {
        streak = 0; on = ""; last = emptySet(); since = 0L; born = now; left = SEARCHES; shownAt = now; held = false
        if (!keep) strip = null
    }

    /** Another box, or this one out of sight: its own searches, and what's offered is no longer about it. */
    private fun fresh(now: Long) {
        if (box.isEmpty()) return
        box.clear()
        left = SEARCHES
        since = now
        streak = 0
        on = ""
        stale = strip != null
    }

    private fun mine(n: String): List<Spot> {
        val l = lib() ?: return emptyList()
        if (l !== from) { yours.clear(); from = l }
        if (yours.size > 200) yours.clear()
        return yours.getOrPut(Similar.normT(n)) { l.games.filter { Similar.same(it.title, n) >= .6 }.map(Spot::mine) }
    }

    fun frame(lines: List<OcrLine>, now: Long): Look {
        if (born == 0L) born = now
        val b = BoxText.of(lines)
        if (b.names.isEmpty()) {
            if (++blank >= 3) { fresh(now); since = 0L; streak = 0; on = ""; last = emptySet(); held = false }
            return idle(now)
        }
        blank = 0
        if (since == 0L) since = now
        val keys = b.names.map(Similar::normT)
        val steady = keys.toSet().intersect(last)
        last = keys.toSet()
        val said = b.names.filter { Similar.normT(it) in steady }.flatMap { Similar.wordSet(it) }
        if (said.isNotEmpty() && box.isNotEmpty() && said.none { it in box }) fresh(now)
        box += said
        val v = BoxMatch.judge(b, b.names.flatMap { mine(it) } + keys.flatMap { cache[it].orEmpty() })
        val can = key() && left > 0 && total > 0 && now >= offUntil
        val asking = busy?.let(Similar::normT)
        val longer = { n: String, s: Spot -> Similar.wordSet(n).let { w -> w.size > s.words.size && w.containsAll(s.words) } }
        // a name not asked yet that holds still; once one is found only a longer one can still change it
        next = if (!can) null else b.names.firstOrNull { n ->
            val k = Similar.normT(n)
            k in steady && k !in cache && k != asking && (v.sure == null || v.sure.mine || longer(n, v.sure))
        }
        v.sure?.let { s ->
            if (s.key == shown) {
                shownAt = now
                since = 0L
                held = false
                return Look(false, strip)
            }
            // a longer name on the box is still being looked up: it may be that game instead
            val more = b.names.any { n -> val k = Similar.normT(n); longer(n, s) && k !in cache && (k == asking || can && k in steady) }
            // one of yours waits for RAWG's answer: the box can be a newer game of nearly the same name
            val asked = !s.mine || !can || b.names.take(b.lead).any { Similar.normT(it) in cache && Similar.same(it, s.name) >= .9 }
            if (s.key == on) streak++ else { on = s.key; streak = 1 }
            if (asked && !more && streak >= (if (s.mine) 2 else 3)) {
                shown = s.key
                shownAt = now
                strip = null
                held = false
                return Look(false, null, s.card)
            }
            return look(true)
        }
        streak = 0
        on = ""
        if (now - shownAt > AWAY_MS) shown = ""
        if (now - since >= UNSURE_MS) offer(Strip(v.picks.filter { it.key != shown }, b.names.first(), alone(now), total <= 0), now)
        return look(true)
    }

    /** "Hold still" while a name is being checked, not once there's something to pick. */
    private fun look(hold: Boolean): Look {
        held = hold && strip == null
        return Look(held, strip)
    }

    /** Nothing to read: what was offered stays (you lower the phone to tap it); after a while the search is offered. */
    private fun idle(now: Long): Look {
        if (now - shownAt > AWAY_MS) shown = ""
        if (strip == null && now - born >= LOST_MS) offer(Strip(emptyList(), "", alone(now)), now)
        // a picture or two without words don't take the line back
        return look(held)
    }

    /** RAWG can't be asked: only your own games match. */
    private fun alone(now: Long) = !key() || now < offUntil

    /** The cards don't change under your finger: other games only after a moment, and never fewer for the same box. Another box's take their place once it has been read a while. */
    private fun offer(s: Strip, now: Long) {
        val was = strip
        val ids = s.picks.map { it.id }
        if (was != null && !stale) {
            val had = was.picks.map { it.id }
            if (ids.isEmpty() && had.isNotEmpty() || ids.isNotEmpty() && had.containsAll(ids)) return
            if (had.isNotEmpty() && now - stripAt < 1_500) return
        }
        strip = s
        stripAt = now
        stale = false
    }

    companion object {
        /** RAWG searches for one box, and for one opening of the camera (its monthly count is shared with the rest of the app). */
        const val SEARCHES = 8
        const val MOST = 60
        const val UNSURE_MS = 2_500L
        const val LOST_MS = 9_000L
        private const val AWAY_MS = 4_000L
    }
}

/** A still picture dropped into the app, read once with the same rules. */
object StillPicture {
    /** [search]: RAWG's results for a name, null when it couldn't be reached. */
    suspend fun find(lines: List<OcrLine>, lib: Library?, key: Boolean, search: suspend (String) -> Pair<Boolean, JsonArray?>): HandOver.Result {
        val b = BoxText.of(lines)
        if (b.names.isEmpty()) return HandOver.Result.Nameless
        val opts = lib?.games.orEmpty().filter { g -> b.names.any { Similar.same(g.title, it) >= .6 } }.map(Spot::mine).toMutableList()
        var off = false
        for (n in b.names) {
            if (!key || off) break
            val sure = BoxMatch.judge(b, opts).sure
            if (sure != null && !sure.mine && !(Similar.wordSet(n).size > sure.words.size && Similar.wordSet(n).containsAll(sure.words))) continue
            val (reached, l) = search(n)
            if (reached) opts += Spot.rawg(l) else off = true
        }
        val v = BoxMatch.judge(b, opts)
        return when {
            v.sure != null -> HandOver.Result.Found(v.sure.card)
            v.picks.isNotEmpty() -> HandOver.Result.Some(v.picks.map { it.card })
            off -> HandOver.Result.Offline(b.names.first())
            else -> HandOver.Result.Unsure(b.names.first())
        }
    }
}
