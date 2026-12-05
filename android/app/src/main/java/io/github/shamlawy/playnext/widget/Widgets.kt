package io.github.shamlawy.playnext.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.shamlawy.playnext.MainActivity
import io.github.shamlawy.playnext.R
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.JsDate
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Nexi
import io.github.shamlawy.playnext.data.Queue
import io.github.shamlawy.playnext.data.Rank
import io.github.shamlawy.playnext.widget.Faces.Kind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * The four home-screen widgets (Phase 3 piece 8): Play next, Countdown, Nexi and Top 3. Each is one drawn bitmap
 * ([Draw]) in a plain RemoteViews, a tap opens the app through the one link router ([Faces.link]). They read the
 * phone's own sealed copy of your games ([Games], never the network for the games themselves) and update when a new copy
 * arrives or the app changes a game ([watch]), at the day's flip (midnight; [arm]), when the clock or zone moves, and
 * when one is placed or resized. No polling: nothing runs between those moments (taste T19, battery).
 */
object Widgets {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()

    fun cls(k: Kind): Class<out AppWidgetProvider> = when (k) {
        Kind.Next -> NextWidget::class.java
        Kind.Count -> CountdownWidget::class.java
        Kind.Nexi -> NexiWidget::class.java
        Kind.Top -> Top3Widget::class.java
    }

    /** The games every widget was last drawn from and the day, so the same copy isn't drawn twice. */
    @Volatile private var drawnFrom: Any? = null
    @Volatile private var drawnDay = ""

    /**
     * From the app's start: every change of your games (a newer backup, the app's own change, the day's rebuild at
     * midnight, the restore screen) redraws the placed widgets, at most once per copy.
     */
    fun watch(app: Context) {
        scope.launch {
            Games.state
                .map { s -> (s as? Games.State.Ready)?.lib ?: s::class.java.simpleName }
                .distinctUntilChanged { a, b -> if (a is Library || b is Library) a === b else a == b }
                .collectLatest {
                    delay(600)
                    runCatching { refresh(app, force = false) }
                    runCatching { previews(app) }
                }
        }
    }

    /** One placed widget's update from the launcher (placed, resized, or the system's own update). */
    internal fun async(r: BroadcastReceiver, ctx: Context, ids: IntArray?) {
        val done = r.goAsync()
        scope.launch {
            try {
                arm(ctx.applicationContext)
                // a receiver has 10 s: whatever isn't drawn by then keeps its face until the next redraw
                withTimeoutOrNull(8_000) { refresh(ctx.applicationContext, force = true, only = ids, wait = 3_000) }
            } finally {
                done.finish()
            }
        }
    }

    /** Draw and send the placed widgets ([only] those ids when given). */
    suspend fun refresh(ctx: Context, force: Boolean, only: IntArray? = null, wait: Long = 7_000) {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        val placed = Kind.entries.associateWith { k -> runCatching { mgr.getAppWidgetIds(ComponentName(ctx, cls(k))) }.getOrNull() ?: IntArray(0) }
        if (placed.values.all { it.isEmpty() }) return
        // the copy opens in a moment at start; a widget never waits on the network
        val st = withTimeoutOrNull(wait) {
            Games.state.first { it is Games.State.Ready || it is Games.State.NoCode || (it is Games.State.Fetching && !it.checking) }
        } ?: Games.state.value
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val ready = st as? Games.State.Ready
        // a copy that hasn't opened yet (a key hiccup at a cold start) never swaps a widget's games for "set up": only
        // no restore code, or a widget being placed or resized, draws the setup face
        if (ready == null && st !is Games.State.NoCode && only == null) return
        val day = JsDate.todayLocal(now, zone)
        if (!force && ready != null && ready.lib === drawnFrom && day == drawnDay) return
        val faces = ready?.let { faces(it, now, zone) }
        lock.withLock {
            for ((k, ids) in placed) for (id in ids) {
                if (only != null && id !in only) continue
                runCatching { mgr.updateAppWidget(id, shaped(ctx, k, id, faces, mgr.getAppWidgetOptions(id))) }
            }
            if (ready != null) {
                drawnFrom = ready.lib
                drawnDay = day
            }
        }
    }

    /** What the widgets say, from the copy the screens use (its Queue when it's still today's). */
    private fun faces(r: Games.State.Ready, now: Long, zone: ZoneId): Faces {
        val lib = r.lib
        val q = r.cards?.queue?.takeIf { it.lib === lib && it.covers(now, zone) } ?: Queue(lib, Rank(lib, now, zone), now, zone)
        return Faces(q, Nexi(lib, q.rk, now, zone), now, zone)
    }

    /**
     * One face per shape the launcher shows the widget at (portrait and landscape, folded and unfolded), so a face drawn
     * for one shape is never cropped into another; the faces share the ~2 MP budget. One listed shape: a plain face.
     */
    private suspend fun shaped(ctx: Context, k: Kind, id: Int, f: Faces?, o: Bundle?): RemoteViews {
        val sizes = shapes(o?.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java).orEmpty())
        if (sizes.size < 2) return views(ctx, k, id, f, size(ctx, o, k, sizes.firstOrNull(), CAP))
        val each = CAP / sizes.size
        return RemoteViews(sizes.associateWith { sz -> views(ctx, k, id, f, size(ctx, o, k, sz, each)) })
    }

    private const val CAP = 2_000_000f

    /** The listed shapes, near-equal ones (within 8 dp) kept once, at most 4 (the biggest). */
    internal fun shapes(all: List<SizeF>): List<SizeF> {
        val out = ArrayList<SizeF>()
        for (s in all.sortedByDescending { it.width * it.height }) {
            if (out.size == 4) break
            if (out.none { kotlin.math.abs(it.width - s.width) < 8f && kotlin.math.abs(it.height - s.height) < 8f }) out += s
        }
        return out
    }

    /** A face's size in pixels: [sz] when the launcher listed it, else its max size, capped at [cap] pixels for memory. */
    private fun size(ctx: Context, o: Bundle?, k: Kind, sz: SizeF?, cap: Float): Pair<Int, Int> {
        val d = ctx.resources.displayMetrics.density
        val wd = sz?.width ?: o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)?.toFloat()?.takeIf { it > 0 } ?: if (k == Kind.Top) 320f else 160f
        val hd = sz?.height ?: o?.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)?.toFloat()?.takeIf { it > 0 } ?: 160f
        var w = max(60f, wd) * d
        var h = max(60f, hd) * d
        // a RemoteViews bitmap counts against the launcher's memory
        if (w * h > cap) {
            val s = Math.sqrt((cap / (w * h)).toDouble()).toFloat()
            w *= s
            h *= s
        }
        return w.toInt() to h.toInt()
    }

    /** One widget's face and its taps. */
    private suspend fun views(ctx: Context, k: Kind, id: Int, f: Faces?, wh: Pair<Int, Int>): RemoteViews {
        val dr = Draw(ctx, wh.first, wh.second)
        val (said, game) = draw(dr, k, f)
        val rv = RemoteViews(ctx.packageName, if (k == Kind.Top) R.layout.widget_top else R.layout.widget_face)
        rv.setImageViewBitmap(R.id.w_face, dr.bmp)
        rv.setContentDescription(R.id.w_face, said)
        rv.setOnClickPendingIntent(R.id.w_root, open(ctx, Faces.link(k, game), id * 4))
        if (k == Kind.Top) {
            val top = f?.top.orEmpty()
            listOf(R.id.w_slot1, R.id.w_slot2, R.id.w_slot3).forEachIndexed { i, slot ->
                val g = top.getOrNull(i)?.g
                rv.setOnClickPendingIntent(slot, open(ctx, Faces.link(k, g), id * 4 + 1 + i))
                rv.setContentDescription(slot, g?.let { "Number ${i + 1}: ${it.title}" } ?: "Open the queue")
            }
        }
        return rv
    }

    /** Draws [k]'s face; what TalkBack reads for it and the game a tap opens (null: the queue or Home). */
    private suspend fun draw(dr: Draw, k: Kind, f: Faces?): Pair<String, Game?> {
        if (f == null) {
            dr.message(Faces.SETUP, "Your games show here once they've opened on this phone")
            return Faces.SETUP to null
        }
        when (k) {
            Kind.Next -> {
                val p = f.pick
                if (p != null) {
                    dr.next(p)
                    return "Play next: ${p.g.title}, ${p.head}" to p.g
                }
                dr.message("Nothing on deck yet", "Add a game in Play next")
                return "Nothing on deck yet" to null
            }
            Kind.Count -> {
                val c = f.count
                if (c != null) {
                    dr.count(c)
                    return "${c.g.title}: ${c.line}" to c.g
                }
                dr.message("Nothing dated yet", "A game with a release date counts down here")
                return "Nothing dated yet" to null
            }
            Kind.Nexi -> {
                val s = f.say
                dr.nexi(s)
                return s.before + (s.g?.title ?: "") + s.after to null
            }
            Kind.Top -> {
                val t = f.top
                if (t.isNotEmpty()) {
                    dr.top(t)
                    return "On deck: " + t.joinToString(", ") { it.g.title } to null
                }
                dr.message(Nexi.NO_PICK)
                return Nexi.NO_PICK to null
            }
        }
    }

    private fun open(ctx: Context, link: String, code: Int): PendingIntent =
        PendingIntent.getActivity(
            ctx, code,
            Intent(Intent.ACTION_VIEW, Uri.parse(link)).setClass(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    // ---- the day's flip ----

    /** The next flip (the phone's midnight, or UTC midnight for out/coming), a one-shot job that re-arms itself. */
    fun arm(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        val any = Kind.entries.any { k -> runCatching { mgr.getAppWidgetIds(ComponentName(ctx, cls(k))).isNotEmpty() }.getOrDefault(false) }
        clock(ctx, any)
        val wm = runCatching { WorkManager.getInstance(ctx) }.getOrNull() ?: return
        if (!any) {
            wm.cancelUniqueWork(WORK)
            return
        }
        val now = System.currentTimeMillis()
        val wait = Games.nextFlip(now, ZoneId.systemDefault()) - now + 20_000
        wm.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, OneTimeWorkRequestBuilder<WidgetDayWorker>().setInitialDelay(wait.coerceAtLeast(60_000), TimeUnit.MILLISECONDS).build())
    }

    private const val WORK = "widgets-day"

    /**
     * The clock receiver listens only while a widget is placed: on, a time-zone change (an emulator sets one right after
     * boot, a phone on a flight) would start the whole app with nothing to draw (Android speed's cold start found it).
     */
    private fun clock(ctx: Context, on: Boolean) = runCatching {
        val pm = ctx.packageManager
        val c = ComponentName(ctx, WidgetClockReceiver::class.java)
        val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (pm.getComponentEnabledSetting(c) != want) pm.setComponentEnabledSetting(c, want, PackageManager.DONT_KILL_APP)
    }

    // ---- the widget picker's pictures (Android 15+: your own games, once a day) ----

    private suspend fun previews(ctx: Context) {
        val st = Games.state.value as? Games.State.Ready ?: return
        val day = JsDate.todayLocal(System.currentTimeMillis(), ZoneId.systemDefault())
        if (Store.ready() && Store.prefs.getString("widgetPreviewDay", "") == day) return
        val mgr = AppWidgetManager.getInstance(ctx) ?: return
        val f = faces(st, System.currentTimeMillis(), ZoneId.systemDefault())
        val d = ctx.resources.displayMetrics.density
        for (k in Kind.entries) {
            val w = ((if (k == Kind.Top) 320 else 160) * d).toInt()
            val h = (160 * d).toInt()
            runCatching { mgr.setWidgetPreview(ComponentName(ctx, cls(k)), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, views(ctx, k, 0, f, w to min(h, w))) }
        }
        if (Store.ready()) Store.prefs.edit().putString("widgetPreviewDay", day).apply()
    }
}

/** The day flipped (or the job ran late after a sleep): redraw and arm the next one. */
class WidgetDayWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { Widgets.refresh(applicationContext, force = true) }
        Widgets.arm(applicationContext)
        return Result.success()
    }
}

/** The clock or the zone was set (by hand, or flying): "Out in N days" moves at once, and the flip is re-armed. */
class WidgetClockReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_TIMEZONE_CHANGED && intent.action != Intent.ACTION_TIME_CHANGED) return
        Widgets.async(this, ctx, null)
    }
}

/** One provider per widget; all four draw through [Widgets]. */
abstract class FaceWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) = Widgets.async(this, ctx, ids)

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, o: Bundle) = Widgets.async(this, ctx, intArrayOf(id))

    override fun onDisabled(ctx: Context) = Widgets.arm(ctx.applicationContext)
}

class NextWidget : FaceWidget()
class CountdownWidget : FaceWidget()
class NexiWidget : FaceWidget()
class Top3Widget : FaceWidget()
