package io.github.shamlawy.playnext.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import io.github.shamlawy.playnext.data.Add
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.OcrLine
import io.github.shamlawy.playnext.data.Sight
import io.github.shamlawy.playnext.data.Similar
import io.github.shamlawy.playnext.data.Spot
import io.github.shamlawy.playnext.data.Suggest
import io.github.shamlawy.playnext.data.Suggestion
import io.github.shamlawy.playnext.kit.Sfx
import io.github.shamlawy.playnext.kit.Sounds
import io.github.shamlawy.playnext.report.Crumbs
import io.github.shamlawy.playnext.report.Reporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray

/** RAWG's games for a name read off a picture: whether it answered, and what. */
internal suspend fun boxSearch(q: String): Pair<Boolean, JsonArray?> {
    val r = Suggest.lim(10_000) { Similar.rawg(Games.rawgKey, "games?search=" + Similar.enc(q) + "&search_precise=true&page_size=8") }
    return !r.failed to (r.v?.get("results") as? JsonArray)
}

/** One opening of the camera: [Sight] fed off the main thread, one picture at a time, and its searches. */
@Stable
internal class CameraHold(private val scope: CoroutineScope, lib: () -> Library?, private val clock: () -> Long) {
    /** The camera is only ever opened by a tap: a step Android brought back after closing the app closes itself. */
    companion object {
        var tapped = false
    }

    private val one = Dispatchers.Default.limitedParallelism(1)
    private val sight = Sight(lib) { Games.rawgKey.isNotEmpty() }
    private val from = clock()

    var look by mutableStateOf(Sight.Look(false, null))
        private set

    /** Nothing is open over the camera: a picture still on its way when something opens is dropped. */
    @Volatile var live = true
    @Volatile private var fed = clock()

    /** The game it's sure of, on its way to the preview. */
    var sure by mutableStateOf<Suggestion?>(null)
        private set

    /** No picture for a while (the camera is slow to start, or the reader keeps failing) counts as nothing read, so the search is still offered. */
    fun tick() { if (clock() - fed > 1_500) seen(emptyList()) }

    fun seen(l: List<OcrLine>) {
        fed = clock()
        scope.launch(one) {
            if (sure != null || !live) return@launch
            val v = sight.frame(l, clock())
            sight.ask()?.let { q ->
                scope.launch {
                    val (ok, r) = boxSearch(q)
                    withContext(one) { sight.answer(q, r, ok, clock()) }
                }
            }
            withContext(Dispatchers.Main) {
                if (!live) return@withContext
                look = v
                if (v.sure != null && sure == null) {
                    sure = v.sure
                    // how it went, never what was read (reports are public)
                    Reporter.report("slow", "Self-test: the camera was sure in ${(clock() - from) / 1000} s")
                }
            }
        }
    }

    /** The preview closed: looking again. */
    fun again() {
        val keep = sure == null
        sure = null
        if (!keep) look = Sight.Look(false, null)
        scope.launch(one) { sight.resume(clock(), keep) }
    }
}

private enum class Eyes { Ask, Live, Denied, Broken }

private fun allowed(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Add's camera (Phase 4 piece 8, new on Android; android/parity/4-map/2-discover-share-camera-db.md §11): point it at a
 * box or a screen. Sure of the name: the game's preview opens by itself; not sure: up to three to pick from, and Search
 * instead. [live]: nothing is open over it. The picture is read on the phone and never kept or sent.
 */
@Composable
internal fun CameraSheet(
    modifier: Modifier, lib: Library, live: Boolean, clock: () -> Long,
    preview: (Suggestion) -> Unit, search: (String) -> Unit, close: () -> Unit,
) {
    val ctx = LocalContext.current
    val calm = LocalCalm.current
    val scope = rememberCoroutineScope()
    val libNow by rememberUpdatedState(lib)
    val hold = remember { CameraHold(scope, { libNow }, clock) }
    var eyes by remember { mutableStateOf(if (allowed(ctx)) Eyes.Live else Eyes.Ask) }
    var flash by remember { mutableStateOf(false) }
    var light by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        Crumbs.add(if (ok) "camera allowed" else "camera not allowed")
        eyes = if (ok) Eyes.Live else Eyes.Denied
    }
    // allowed in Android's own settings meanwhile (or taken away there)
    LifecycleResumeEffect(Unit) {
        val ok = allowed(ctx)
        if (ok && eyes == Eyes.Denied) eyes = Eyes.Live else if (!ok && eyes == Eyes.Live) eyes = Eyes.Ask
        onPauseOrDispose { light = false }
    }
    val liveNow by rememberUpdatedState(live)
    LaunchedEffect(live, eyes) {
        hold.live = live
        while (live && eyes == Eyes.Live) { delay(1_000); hold.tick() }
    }
    // the camera runs on for a moment under the preview rising over it, then stops
    var on by remember { mutableStateOf(live) }
    var had by remember { mutableStateOf(live) }
    LaunchedEffect(live) {
        if (live) {
            if (!had) hold.again()
            on = true
        } else {
            light = false
            delay(500)
            on = false
        }
        had = live
    }
    // sure: the corners close in, then the preview
    val lock = remember { Animatable(0f) }
    val sure = hold.sure
    val open by rememberUpdatedState(preview)
    LaunchedEffect(sure) {
        if (sure == null) { lock.snapTo(0f); return@LaunchedEffect }
        if (calm) lock.snapTo(1f) else lock.animateTo(1f, tween(160))
        delay(if (calm) 0 else 90)
        // something else opened meanwhile (one of the picks, a drop): the camera looks again when it closes
        if (liveNow) open(sure)
    }
    val guard = LocalSwipeGuard.current
    BoxWithConstraints(
        modifier.fillMaxSize().background(Pn.slab).ownTaps()
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(requireUnconsumed = false); guard.inScroller = true } }
            // under the preview it isn't there for TalkBack either
            .then(if (live) Modifier.semantics { paneTitle = "Camera" } else Modifier.clearAndSetSemantics {}),
    ) {
        val at = LocalRailAt.current
        val wide = maxWidth >= RAIL_FROM && at.shown
        val end = if (wide && !at.left) railRoom(maxWidth, at) else 0.dp
        val start = if (wide && at.left) railStart(maxWidth, at) else 0.dp
        if (eyes == Eyes.Live) Eye.of.View(
            Modifier.fillMaxSize(), on, light && live,
            seen = { l -> hold.seen(l) }, ready = { flash = it },
            failed = { why ->
                eyes = Eyes.Broken
                Reporter.report("error", "The camera didn't open: $why")
            },
        )
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).padding(start = start, end = end)) {
            if (eyes == Eyes.Live) {
                Aim(hold.look.hold || sure != null, sure != null, calm || !live, { lock.value })
                Picks(hold.look.strip.takeIf { sure == null }, preview) { t ->
                    Crumbs.tap("search instead", "camera")
                    search(t)
                }
            } else Words(eyes, { Crumbs.tap("turn on the camera", "camera"); ask.launch(Manifest.permission.CAMERA) }, {
                Crumbs.tap("open settings", "camera")
                runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))) }
            }) { Crumbs.tap("search instead", "camera"); search("") }
            Row(Modifier.align(Alignment.TopEnd).padding(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (eyes == Eyes.Live && flash) RoundBtn("ui:bolt", "Light", lit = light) { Crumbs.tap("light", "camera"); Sounds.play(Sfx.Tap); light = !light }
                RoundBtn("ui:close", "Close") { Crumbs.tap("close", "camera"); Sounds.play(Sfx.Back); close() }
            }
        }
    }
}

/** A round button over the picture: 44 drawn in a 48 touch box, solid enough to read on anything. */
@Composable
private fun RoundBtn(icon: String, label: String, lit: Boolean = false, tap: () -> Unit) {
    val volt = LocalLook.current.volt
    Box(
        Modifier.size(Pn.touch).semantics { contentDescription = label; if (icon == "ui:bolt") selected = lit }.clickable(role = Role.Button, onClick = tap),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(44.dp).background(if (lit) volt else Pn.void.copy(alpha = .72f), Pn.pill), contentAlignment = Alignment.Center) {
            PnIcon(icon, if (lit) Pn.void else Pn.white, 18.dp, null)
        }
    }
}

/** Four corners and the line under them. [found]: in your colour. [still]: they hold still. [lock]: 0 looking, 1 found. */
@Composable
private fun BoxScope.Aim(hold: Boolean, found: Boolean, still: Boolean, lock: () -> Float) {
    val volt = LocalLook.current.volt
    Column(Modifier.align(Alignment.TopCenter).padding(top = 84.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val breath = if (still) null else rememberInfiniteTransition(label = "aim").animateFloat(1f, 1.03f, infiniteRepeatable(tween(1_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), "aim")
        val line = remember { Path() }
        Canvas(
            Modifier.widthIn(max = 460.dp).fillMaxWidth().height(248.dp).graphicsLayer {
                val z = (breath?.value ?: 1f) - lock() * .06f
                scaleX = z
                scaleY = z
            },
        ) {
            val a = 34.dp.toPx()
            val r = 14.dp.toPx()
            val w = 4.dp.toPx()
            val b = Size(size.width - w, size.height - w)
            line.reset()
            for (sx in listOf(0f, 1f)) for (sy in listOf(0f, 1f)) {
                val c = Offset(w / 2 + b.width * sx, w / 2 + b.height * sy)
                val dx = if (sx == 0f) 1f else -1f
                val dy = if (sy == 0f) 1f else -1f
                line.moveTo(c.x, c.y + a * dy)
                line.lineTo(c.x, c.y + r * dy)
                line.quadraticTo(c.x, c.y, c.x + r * dx, c.y)
                line.lineTo(c.x + a * dx, c.y)
            }
            drawPath(line, if (found) volt else Pn.white, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        BasicText(
            if (hold) "Hold still…" else "Point it at the name on the box",
            Modifier.padding(top = 16.dp).background(Pn.void.copy(alpha = .72f), Pn.pill).padding(horizontal = 16.dp, vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = Type.body.copy(color = Pn.white).fixed(), maxLines = 1, softWrap = false,
        )
    }
}

/** Not sure: up to three games to pick from, and the way to Add's search. */
@Composable
private fun BoxScope.Picks(s: Sight.Strip?, open: (Suggestion) -> Unit, search: (String) -> Unit) {
    if (s == null) return
    Column(
        Modifier.align(Alignment.BottomCenter).padding(12.dp).widthIn(max = 560.dp).fillMaxWidth()
            .background(Pn.pan, Pn.r).border(1.dp, Pn.line2, Pn.r).ownTaps().padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BasicText(
            when (s.picks.size) { 0 -> "I can't tell which game that is"; 1 -> "Is it this one?"; else -> "Is it one of these?" },
            style = Type.name.copy(fontSize = 16.sp, lineHeight = 21.sp, color = Pn.white),
            modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite },
        )
        if (s.alone) BasicText(if (Games.rawgKey.isEmpty()) Add.NO_KEY else "Offline: only games already in your library can be matched.", style = Type.note)
        else if (s.spent) BasicText("That's as many games as it looks up in one go. Close the camera and open it again for more.", style = Type.note)
        for (p in s.picks) Pick(p) { Crumbs.tap("a pick", "camera"); Sounds.play(Sfx.Open); open(p.card) }
        EBtn("Search instead", if (s.picks.isEmpty()) Kind.Go else Kind.Plain, Modifier.fillMaxWidth(), icon = "ui:search") { Sounds.play(Sfx.Tap); search(s.typed) }
    }
}

@Composable
private fun Pick(p: Spot, tap: () -> Unit) {
    val c = p.card
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Pn.card).border(1.dp, Pn.line, shape).clickable(role = Role.Button, onClick = tap).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(width = 84.dp, height = 52.dp).clip(RoundedCornerShape(10.dp)).background(Pn.card2)) {
            if (c.img.isNotEmpty()) AsyncImage(model = picUrl(c.img), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f)) {
            BasicText(p.name, style = Type.name.copy(fontSize = 14.5.sp, lineHeight = 19.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            val small = if (p.mine) "In your library" else c.meta
            if (small.isNotEmpty()) BasicText(small, style = Type.note.copy(fontSize = 12.sp, lineHeight = 16.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        PnIcon("ui:back", Pn.mute, 16.dp, null, Modifier.graphicsLayer { rotationZ = 180f })
    }
}

/** Before the camera runs: what it does (the first time, before Android asks), not allowed, or it couldn't open. */
@Composable
private fun BoxScope.Words(e: Eyes, turnOn: () -> Unit, settings: () -> Unit, search: () -> Unit) {
    Column(Modifier.align(Alignment.Center).widthIn(max = 420.dp).padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PnIcon("ui:camera", LocalLook.current.volt, 56.dp, null)
        BasicText(
            when (e) { Eyes.Denied -> "The camera is off for this app"; Eyes.Broken -> "The camera didn't open"; else -> "Add a game with the camera" },
            Modifier.padding(top = 16.dp).semantics { heading() },
            style = Type.sheetTitle.copy(fontSize = 22.sp, lineHeight = 28.sp, textAlign = TextAlign.Center),
        )
        BasicText(
            when (e) {
                Eyes.Denied -> "Allow the camera in Settings to read game names."
                Eyes.Broken -> "Another app may be using it. Close it and try again, or search for the game."
                else -> "Point it at a game's box or a screen. The name is read on your phone and searched on RAWG; the picture is never uploaded. Google's reader only counts how often it's used."
            },
            Modifier.padding(top = 8.dp, bottom = 20.dp),
            style = Type.body.copy(color = Pn.ice, textAlign = TextAlign.Center),
        )
        when (e) {
            Eyes.Denied -> EBtn("Open Settings", Kind.Go, Modifier.fillMaxWidth()) { settings() }
            Eyes.Broken -> Unit
            else -> EBtn("Turn on the camera", Kind.Go, Modifier.fillMaxWidth()) { turnOn() }
        }
        EBtn("Search instead", if (e == Eyes.Broken) Kind.Go else Kind.Plain, Modifier.padding(top = 10.dp).fillMaxWidth(), icon = "ui:search") { search() }
    }
}
