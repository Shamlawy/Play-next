package io.github.shamlawy.playnext.data

import android.content.Context
import io.github.shamlawy.playnext.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Discover (`dcRun` / `dcPaint`, index.html 22495-22531; android/parity/4-map/2-discover-share-camera-db.md §2, §3, §7):
 * once a day Nexi gathers games you'd probably love by himself, from your three best-ranked games and what you're
 * playing (his own picks and Steam players'), and the Add tab deals them to swipe through. The picks stay on this phone
 * ([Kept], the owner's Q1 b), never in your backup; until the first gathering here, the backup's own are shown.
 */
object Discover {
    /** `dcRun`'s gate: 20 hours between gatherings. */
    internal const val EVERY = 20 * 3_600_000L

    /** The first look of a run waits this long after the app opened, a later one this long after you came back; the very first of all hardly waits. */
    private const val AFTER_START = 50_000L
    private const val AFTER_BACK = 20_000L
    private const val FIRST_EVER = 10_000L

    /** Nothing could be reached: not asked again sooner than this. */
    private const val RETRY = 15 * 60_000L

    /** Only part of it could: the rest is asked after this, [TRIES] times before the day counts as spent anyway. */
    private const val REST = 3_600_000L
    private const val TRIES = 3
    private const val MOST = 24

    // ---- the rules, no phone needed ----

    /** Your three best-ranked games, then what you're playing (nothing that never ends), five at most. */
    fun seeds(lib: Library, rk: Rank): List<Game> =
        (rk.ranked.take(3) + lib.games.filter { it.rawState == "playing" && !it.comp }).distinctBy { it.id }.take(5)

    /**
     * The gathering pot (`put` and what follows it): a game two of yours lead to weighs both together, one you have or
     * said "not for me" to never goes in, and the heaviest [MOST] come out, "Fits <one> and <another>" first in their why.
     */
    class Pot(private val lib: Library, private val nope: (String) -> Boolean = { Similar.nope(lib, it) }) {
        private class In(val x: Suggestion, var sc: Double, val from: MutableList<String>, var rawg: JsonObject?)

        private val all = LinkedHashMap<String, In>()

        fun put(x: Suggestion, seed: String, w: Double) {
            if (x.key.isEmpty() || nope(x.name) || Similar.have(lib, x.name) != null) return
            val was = all[x.key]
            if (was == null) {
                all[x.key] = In(x, w, mutableListOf(seed), x.rawg)
                return
            }
            was.sc += w
            if (seed !in was.from) was.from += seed
            if (was.rawg == null) was.rawg = x.rawg
        }

        fun top(): List<Suggestion> = all.values.sortedByDescending { it.sc }.take(MOST).map { i ->
            val x = i.x
            val fits = if (i.from.size > 1) "Fits " + i.from.take(2).joinToString(" and ") + (if (x.why.isNotEmpty()) " · " + x.why else "") else x.why
            Suggestion(x.name, fits, x.img, x.img2, x.meta, x.who, x.st, x.tags, x.desc, i.rawg?.let(Similar::hit), i.sc, i.from.toList())
        }
    }

    /** Nexi's picks weigh 2 and a little less each, Steam's first eight 1.4 and less. */
    internal fun nexi(place: Int) = 2 - place * .08
    internal fun steam(place: Int) = 1.4 - place * .1

    /** One pick as the web keeps it in `S.dcPool`, so switch day is a copy. */
    internal fun json(x: Suggestion): JsonObject = buildJsonObject {
        put("name", x.name); put("why", x.why); put("img", x.img); put("img2", x.img2); put("meta", x.meta)
        put("rawg", x.rawg ?: JsonNull)
        put("st", x.st); put("tags", JsonArray(x.tags.map(::JsonPrimitive))); put("desc", x.desc)
        put("who", if (x.who == Suggestion.Who.Steam) "steam" else "nexi")
        put("sc", x.sc); put("from", JsonArray(x.from.map(::JsonPrimitive)))
    }

    private fun strs(e: JsonElement?) = (e as? JsonArray).orEmpty().mapNotNull { v -> Backup.str(v).ifEmpty { null } }

    internal fun read(e: JsonElement?): List<Suggestion> = (e as? JsonArray).orEmpty().mapNotNull { v ->
        val o = v as? JsonObject ?: return@mapNotNull null
        val name = Backup.str(o["name"]).ifEmpty { return@mapNotNull null }
        Suggestion(
            name, Backup.str(o["why"]), Backup.str(o["img"]), Backup.str(o["img2"]), Backup.str(o["meta"]),
            if (Backup.str(o["who"]) == "steam") Suggestion.Who.Steam else Suggestion.Who.Nexi,
            Backup.num(o["st"], 0.0, 0.0, 1e12).toLong(), strs(o["tags"]), Backup.str(o["desc"]), o["rawg"] as? JsonObject,
            Backup.num(o["sc"], 0.0, 0.0, 1e6), strs(o["from"]),
        )
    }

    // ---- what the Add tab shows ----

    /** The picked-for-you card: what's left to decide, and the games they come from. */
    class Deal(val list: List<Suggestion>, val from: List<String>)

    /** The picks left out of [pool]: yours and "not for me" gone (`dcPaint`); null with none. */
    fun deal(lib: Library, pool: List<Suggestion>, cur: (String) -> JsonElement?): Deal? {
        val l = pool.filter { !Similar.nope(lib, it.name) && Suggest.have(lib, it, cur) == null }
        return if (l.isEmpty()) null else Deal(l, l.flatMap { it.from }.distinct().take(2))
    }

    /** "1 game", not the web's "1 games". */
    fun title(d: Deal) = if (d.list.size == 1) "1 game picked for you" else "${d.list.size} games picked for you"

    fun line(d: Deal) = (if (d.from.isEmpty()) "" else "From ${d.from.joinToString(" and ")}. ") + "Swipe right to add, left to skip."

    // ---- the day's gathering ----

    /** This phone's picks; null until it has gathered some (then the backup's own count). */
    private val pool = MutableStateFlow<List<Suggestion>?>(null)
    private val _deal = MutableStateFlow<Deal?>(null)
    val deal: StateFlow<Deal?> = _deal.asStateFlow()

    /** Gathering right now. */
    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    /** Nexi's line after a gathering with three or more new ones; taken once ([said]). */
    private val _news = MutableStateFlow<String?>(null)
    val news: StateFlow<String?> = _news.asStateFlow()
    fun said() { _news.value = null }

    /** This phone has never gathered: the Add tab says so while the first ones are on their way. */
    private val _first = MutableStateFlow(true)
    val first: StateFlow<Boolean> = _first.asStateFlow()

    private const val AT = "dc:at"
    private const val MISS = "dc:miss"
    private const val OFF = "dc:off"

    /** Settings › Extra features › Discover, kept on this phone: true = Off, null = as your backup says (`S.dcOff`). */
    private val choice = MutableStateFlow<Boolean?>(null)
    val picked: StateFlow<Boolean?> = choice.asStateFlow()
    fun off(lib: Library) = choice.value ?: Backup.truthy(lib["dcOff"])

    /** Off in tests and in CI's made-up library, as FillIns: the app turns it on. */
    @Volatile internal var on = false

    /** Something is playing over the app that a gathering shouldn't share the phone with (the opening reel). */
    @Volatile internal var hold: () -> Boolean = { false }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timer: Job? = null
    private var watch: Job? = null
    private val running = AtomicBoolean(false)
    @Volatile private var startedAt = 0L
    @Volatile private var triedAt = 0L

    private fun lib() = (Games.state.value as? Games.State.Ready)?.lib

    /** Once per process: this phone's picks and answers off the disk, then the card follows your games. */
    fun start(ctx: Context) {
        _first.value = !Store.ready() || !Store.prefs.contains(AT)
        if (Store.ready() && Store.prefs.contains(OFF)) choice.value = Store.prefs.getBoolean(OFF, false)
        scope.launch(Dispatchers.IO) {
            Kept.dir = File(ctx.filesDir, "kept")
            Kept.read(POOL)?.let { pool.compareAndSet(null, read(it["l"])) }
            // the card is worked out once the phone's own picks are in, so the backup's never show for a moment first
            follow()
            Kept.read(Kept.SIMILAR)?.let(Similar::restore)
        }
    }

    internal fun follow() {
        watch?.cancel()
        watch = scope.launch {
            // the backup's picks are read once per backup, so an open deck keeps its cards while your games change
            var was: Pair<JsonElement?, List<Suggestion>> = null to emptyList()
            combine(Games.state.map { (it as? Games.State.Ready)?.lib }.distinctUntilChanged { a, b -> a === b }, pool, Kept.rev, choice) { lib, mine, _, _ ->
                if (lib == null || off(lib)) return@combine null
                val l = mine ?: lib["dcPool"].let { e -> if (was.first != e) was = e to read(e); was.second }
                deal(lib, l, Games::practiced)
            }.collect { _deal.value = it }
        }
    }

    /** The app is in front: a look after a moment, when one is due. */
    fun onOpen(ctx: Context) {
        if (!on) return
        val app = ctx.applicationContext
        // from the first time you open it: a widget or the update check can have started the process long before
        val t = android.os.SystemClock.elapsedRealtime()
        if (startedAt == 0L) startedAt = t
        val up = t - startedAt
        val at = if (Store.ready()) Store.prefs.getLong(AT, 0) else 0
        timer?.cancel()
        timer = scope.launch {
            delay(if (at == 0L) FIRST_EVER else maxOf(AFTER_BACK, AFTER_START - up))
            // never under the opening reel: it waits until you're in
            while (hold()) delay(2_000)
            // the code may still be on its way in (a new phone)
            Games.state.first { it is Games.State.Ready }
            // apart from the timer: leaving the app stops one that hasn't begun, never one half-way
            scope.launch { run(app, false) }
        }
    }

    /** Behind another app: nothing begins there. */
    fun onHide() { timer?.cancel() }

    /** The switch. On looks right away. */
    fun pick(ctx: Context, off: Boolean) {
        choice.value = off
        if (Store.ready()) Store.prefs.edit().putBoolean(OFF, off).apply()
        if (off) _news.value = null
        else if (on) { val app = ctx.applicationContext; scope.launch { run(app, true) } }
    }

    private suspend fun run(ctx: Context, force: Boolean) {
        val cc = lib()?.let { Art.cc(it, java.util.TimeZone.getDefault().id, ctx.resources.configuration.locales[0]?.country.orEmpty()) } ?: return
        gather(force, cc, Games.rawgKey, { Games.clock() }, Games.zone())
    }

    private const val POOL = "discover"

    /** A Similar sheet open on [g] may be asking the same: its answer counts here too. */
    private suspend fun settled(g: Game) { withTimeoutOrNull(60_000) { Similar.seen.first { !Similar.finding(g) && !Similar.busy(g) } } }

    /**
     * `dcRun`: each seed's two asks one after another, the pot's best kept as the new picks. Nothing found keeps the old
     * ones. The day is only spent once everything answered (3-critic.md M9): an offline launch looks again next time, and
     * a connection lost half-way adds what it found to the old picks and asks for the rest an hour on.
     */
    internal suspend fun gather(force: Boolean, cc: String, key: String, now: () -> Long, zone: ZoneId) {
        val lib = lib() ?: return
        val t = now()
        val at = if (Store.ready()) Store.prefs.getLong(AT, 0) else 0
        // a clock set back must not hold it for good
        if (off(lib) || !force && (t - at in 0 until EVERY || t - triedAt in 0 until RETRY)) return
        if (!running.compareAndSet(false, true)) return
        triedAt = t
        _busy.value = true
        try {
            val rk = Rank(lib, t, zone)
            val from = seeds(lib, rk)
            val pot = Pot(lib)
            var answered = false
            var missed = false
            for (g in from) {
                settled(g)
                Similar.find(lib, rk, g, key, now())
                val f = Similar.found(lib, g, now())
                if (f == null || !f.whole) missed = true
                if (f != null) {
                    if (f.whole || f.l.isNotEmpty()) answered = true
                    f.l.forEachIndexed { j, p -> pot.put(Similar.card(p), g.title, nexi(j)) }
                }
                if (Reviews.stId(g) != 0L) {
                    Similar.more(lib, g, cc, now())
                    val l = Similar.cached(lib, g, now())
                    if (l == null) missed = true else {
                        answered = true
                        l.take(8).forEachIndexed { j, x -> pot.put(Similar.card(x, g), g.title, steam(j)) }
                    }
                }
            }
            // switched off or another code meanwhile: nothing is shown and nothing said
            val still = lib() ?: return
            if (!answered || off(still)) return
            if (Store.ready()) {
                val n = if (missed) Store.prefs.getInt(MISS, 0) + 1 else 0
                val again = n in 1 until TRIES
                Store.prefs.edit().putLong(AT, if (again) t - EVERY + REST else t).putInt(MISS, if (again) n else 0).apply()
            }
            _first.value = false
            val top = pot.top()
            if (top.isEmpty()) return
            val was = pool.value ?: read(lib["dcPool"])
            val old = was.map { it.key }.toSet()
            val got = top.map { it.key }.toSet()
            val l = if (missed) (top + was.filter { it.key !in got }).sortedByDescending { it.sc }.take(MOST) else top
            pool.value = l
            Kept.write(POOL) { buildJsonObject { put("t", t); put("l", JsonArray(l.map(::json))) } }
            val fresh = l.count { it.key !in old }
            if (fresh >= 3) _news.value = "I found $fresh games you'd probably love, picked from ${from.take(2).joinToString(" and ") { it.title }}. They're on the Add tab."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // an answer nobody expected: the old picks stay, tomorrow is another look
        } finally {
            running.set(false)
            _busy.value = false
        }
    }

    /** "Use a different code": the picks and answers were for the old games; the next ones are gathered anew. Your "not for me" stays. */
    internal fun drop() {
        triedAt = 0
        pool.value = null; _news.value = null; _first.value = true
        Similar.drop(); Kept.drop()
        if (Store.ready()) Store.prefs.edit().remove(AT).remove(MISS).apply()
    }

    internal fun forget() {
        timer?.cancel(); watch?.cancel()
        on = false; triedAt = 0; startedAt = 0; running.set(false); _first.value = true
        pool.value = null; _deal.value = null; _busy.value = false; _news.value = null; choice.value = null
        if (Store.ready()) Store.prefs.edit().remove(AT).remove(MISS).remove(OFF).apply()
    }

    /** This phone's picks as if just gathered (tests). */
    internal fun put(l: List<Suggestion>?) { pool.value = l }
}
