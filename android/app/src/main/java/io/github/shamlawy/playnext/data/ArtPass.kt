package io.github.shamlawy.playnext.data

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.shamlawy.playnext.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.TimeUnit

/** How far a long look through your games is: "Working… 3 of 40". [title] is the game it's on (never in a report). */
class Going(val i: Int, val n: Int, val title: String)

/**
 * Missing pictures for every game (`sgdbBulk`, index.html 4725; android/parity/4-map/2-discover-share-camera-db.md §12,
 * §14): Settings' button, and by itself once a week ([ArtWorker]; the owner, Dec 15: every game still missing a picture
 * is checked again each week). One game at a time with a short pause, only into empty places ([ArtFill]); one you
 * took out stays out (the web put it back). What it finds for the backup's games is kept on the phone
 * ([Pictures]); for a game you added here it goes with that game, a practice change. Unlike the web, [GIVE_UP] stores
 * not answering in a row end it and it says so.
 */
object ArtPass {
    private const val AT = "art:wk:at"
    private const val N = "art:wk:n"
    private const val OFF = "art:wk:off"
    private const val WORK = "art-weekly"
    private const val PAUSE_MS = 250L
    private const val GIVE_UP = 5

    /** What's found is kept this often, so Android closing the app half-way loses a few games' pictures at most. */
    private const val KEEP_EVERY = 10

    /** The weekly check leaves out a game looked up this recently (the button, or a check that ran late). */
    private const val FRESH_MS = 4 * 86_400_000L

    /** WorkManager ends a job at 10 minutes; what's left is the next week's first. */
    private const val WORK_MS = 8 * 60_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val one = Mutex()
    private var job: Job? = null

    private val _going = MutableStateFlow<Going?>(null)

    /** The button's look on its way; null when none is. */
    val going: StateFlow<Going?> = _going.asStateFlow()
    private val _said = MutableStateFlow<String?>(null)

    /** What the last one came to, until the app closes. */
    val said: StateFlow<String?> = _said.asStateFlow()

    /** The weekly check as Settings shows it: on or off, when it last ran (0: never) and what it filled. */
    data class Weekly(val on: Boolean, val at: Long, val n: Int)

    private val _weekly = MutableStateFlow<Weekly?>(null)
    val weekly: StateFlow<Weekly?> = _weekly.asStateFlow()

    internal fun readWeekly() {
        _weekly.value = Weekly(!Store.prefs.getBoolean(OFF, false), Store.prefs.getLong(AT, 0), Store.prefs.getInt(N, 0))
    }

    /** At start: the weekly check is set up, or taken down when you switched it off. */
    fun schedule(ctx: Context) {
        readWeekly()
        val wm = WorkManager.getInstance(ctx)
        if (_weekly.value?.on != true) { wm.cancelUniqueWork(WORK); return }
        // the last two days of each week, so Android can pick a quiet moment with a network and a battery that isn't low
        val req = PeriodicWorkRequestBuilder<ArtWorker>(7, TimeUnit.DAYS, 2, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun weekly(ctx: Context, on: Boolean) {
        Store.prefs.edit().putBoolean(OFF, !on).apply()
        schedule(ctx)
    }

    /** The games to look up: every one with an empty place; the weekly check starts with the ones it asked longest ago. */
    internal fun list(lib: Library, tried: Map<String, Long>, weekly: Boolean, now: Long): List<Game> {
        val l = lib.games.filter { it.title.isNotEmpty() && ArtFill.gaps(it).isNotEmpty() }
        return if (!weekly) l else l.filter { now - (tried[it.id] ?: 0) >= FRESH_MS }.sortedBy { tried[it.id] ?: 0 }
    }

    /** [pics] filled over [games] looked up; [missed]: games the stores didn't answer for; [stopped]: they stopped answering, or never did. */
    internal class Out(val pics: Int, val games: Int, val missed: Int, val stopped: Boolean)

    private fun lib(): Library? = (Games.state.value as? Games.State.Ready)?.lib
    private fun game(id: String): Game? = lib()?.let { Practice.game(it, id, Games::practiced) }

    /** Settings' button. Goes on when you leave Settings. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        if (_going.value != null) return
        _said.value = null
        _going.value = Going(0, 0, "")
        job = scope.launch {
            try {
                val o = run(app, weekly = false, until = Long.MAX_VALUE)
                ensureActive()
                _said.value = if (o == null) "It's already looking, by itself. Try again in a few minutes." else line(o)
            } finally {
                _going.value = null
            }
        }
    }

    internal fun line(o: Out): String {
        val filled = "filled ${o.pics} picture" + (if (o.pics == 1) "" else "s")
        return when {
            o.stopped -> "The picture stores stopped answering: $filled so far. Try again later."
            o.games == 0 -> "Nothing to fill: every game has its pictures."
            else -> "Done: $filled across ${o.games} game" + (if (o.games == 1) "." else "s.") + (if (o.missed > 0) " No answer for ${o.missed} more: try again later." else "")
        }
    }

    /** One look through your games until [until] (the clock's time); null when another is on its way or your games aren't here. */
    internal suspend fun run(ctx: Context, weekly: Boolean, until: Long): Out? {
        if (!one.tryLock()) return null
        try {
            val era = Pictures.era
            val lib = lib() ?: return null
            val cc = Art.cc(lib, java.util.TimeZone.getDefault().id, ctx.resources.configuration.locales[0]?.country.orEmpty())
            val l = list(lib, Pictures.held().tried, weekly, Games.clock())
            val found = LinkedHashMap<String, Map<String, JsonElement>>()
            val tried = HashMap<String, Long>()
            // not answered: in all, and in a row
            var misses = 0
            var row = 0
            try {
                for ((i, g) in l.withIndex()) {
                    if (Games.clock() >= until || Pictures.era != era) break
                    if (i > 0) delay(PAUSE_MS)
                    if (!weekly) _going.value = Going(i + 1, l.size, g.title)
                    // deleted, or filled by hand since the list was made
                    val now = game(g.id)?.takeIf { ArtFill.gaps(it).isNotEmpty() } ?: continue
                    val got = try {
                        ArtFill.find(lib, now, cc)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        ArtFill.Got(null, false)
                    }
                    if (!got.ok) { misses++; if (++row >= GIVE_UP) break else continue }
                    row = 0
                    tried[g.id] = Games.clock()
                    got.top?.let { t -> ArtFill.write(now, t).takeIf { it.isNotEmpty() }?.let { found[g.id] = it } }
                    if (tried.size % KEEP_EVERY == 0) {
                        file(found, tried, era)
                        if (weekly) stamp(found.values.sumOf { it.size }, era)
                    }
                }
            } finally {
                // stopped half-way (Android ends the job): what was found so far stays, and shows
                withContext(NonCancellable) { keep(found, tried, era) }
                if (weekly && tried.isNotEmpty()) stamp(found.values.sumOf { it.size }, era)
            }
            if (Pictures.era != era) return null
            return Out(found.values.sumOf { it.size }, tried.size, misses, row >= GIVE_UP || (misses > 0 && tried.isEmpty()))
        } finally {
            one.unlock()
        }
    }

    /** What was found so far into the phone's file; a game you added here isn't in it ([keep] puts its own on it). */
    private suspend fun file(found: Map<String, Map<String, JsonElement>>, tried: Map<String, Long>, era: Int) {
        // the backup's own games: one you only deleted for practice is back when the app reopens, with its pictures
        val from = lib()?.let { it.from as? JsonObject ?: it.base } ?: return
        val ids = (from["games"] as? JsonArray).orEmpty().mapNotNullTo(HashSet()) { e -> (e as? JsonObject)?.let { Backup.str(it["id"]) } }
        val mine = Practice.addedIds(Games.practiced(Practice.ADDED)).toSet()
        withContext(Dispatchers.IO) { Pictures.add(found - mine, tried - mine, ids, era) }
    }

    /** All of it, once at the end: filed, on the games you added here, and your games rebuilt with it. */
    private suspend fun keep(found: Map<String, Map<String, JsonElement>>, tried: Map<String, Long>, era: Int) {
        file(found, tried, era)
        if (Pictures.era != era) return
        val mine = Practice.addedIds(Games.practiced(Practice.ADDED)).toSet()
        // on Main like every practice change, so two never write over each other
        if (found.isNotEmpty()) withContext(Dispatchers.Main) {
            var cur = Games.practiced(Practice.GAMES)
            for ((id, f) in found) if (id in mine) {
                val gaps = game(id)?.let(ArtFill::gaps) ?: continue
                val put = f.filterKeys { (if (it == "img") "cover" else it) in gaps }
                if (put.isNotEmpty()) cur = Practice.fields(cur, id, put)
            }
            if (cur != null && cur != Games.practiced(Practice.GAMES)) Games.change(mapOf(Practice.GAMES to cur)) else Games.redo()
        }
    }

    /** The weekly check itself; true when it ran. */
    internal suspend fun week(ctx: Context): Boolean {
        // the app's own start opens this phone's copy; one that can't open now waits for next time
        val st = withTimeoutOrNull(60_000) { Games.state.first { it is Games.State.Ready || it is Games.State.NoCode } }
        if (st !is Games.State.Ready) return false
        val era = Pictures.era
        val o = run(ctx, weekly = true, until = Games.clock() + WORK_MS) ?: return false
        // nothing answered at all: it didn't really check
        if (o.stopped && o.games == 0) return false
        // [run] said so as it went, unless no game was due
        if (o.games == 0) stamp(0, era)
        return true
    }

    /** "Last check": now, [n] pictures so far. */
    private fun stamp(n: Int, era: Int): Unit = synchronized(this) {
        if (Pictures.era != era) return
        Store.prefs.edit().putLong(AT, Games.clock()).putInt(N, n).apply()
        readWeekly()
    }

    /** Another code, another library: a look on its way ends, and nothing more of it is kept. */
    internal fun drop() = synchronized(this) {
        Pictures.drop()
        job?.cancel()
        _said.value = null
        Store.prefs.edit().remove(AT).remove(N).apply()
        readWeekly()
    }

    internal fun forget() { job?.cancel(); _going.value = null; _said.value = null; _weekly.value = null; Pictures.forget() }
}

/** Once a week, in the background: [ArtPass.week]. Whatever comes of it is no failure: next week asks again. */
class ArtWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (!Demo.on(applicationContext)) try {
            ArtPass.week(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            io.github.shamlawy.playnext.report.Crumbs.add("weekly pictures: ${e.javaClass.simpleName}")
        }
        return Result.success()
    }
}
