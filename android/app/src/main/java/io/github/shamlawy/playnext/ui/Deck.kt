package io.github.shamlawy.playnext.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.shamlawy.playnext.data.Art
import io.github.shamlawy.playnext.data.Backup
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Kept
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Plat
import io.github.shamlawy.playnext.data.Story
import io.github.shamlawy.playnext.data.Suggest
import io.github.shamlawy.playnext.data.Suggestion
import io.github.shamlawy.playnext.kit.Sfx
import io.github.shamlawy.playnext.kit.Sounds
import io.github.shamlawy.playnext.report.Crumbs
import io.github.shamlawy.playnext.report.Reporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.abs

/**
 * What the preview decks hold (`GP`): the list each was opened on and which one shows. The step in [Nav] is "deck:" and
 * its own number, since a game page opened over one can open another; the lists live here (a fold keeps them; after
 * Android closed the app they're gone, and the step closes itself).
 */
@Stable
internal object Deck {
    @Stable
    /** [which]: they're the games a picture could be, one of them right: adding one is the end of it, and passing one by says nothing about it. */
    class Open(val list: List<Suggestion>, start: Int, val which: Boolean = false) {
        var i by mutableIntStateOf(start.coerceIn(0, maxOf(0, list.lastIndex)))

        /** A game of it went to your Queue (the camera under it closes with it then). */
        var added = false
    }

    private val decks = LinkedHashMap<String, Open>()

    /** A deck on [l] at [i]: its step for [Nav]. Main thread only. */
    fun put(l: List<Suggestion>, i: Int, which: Boolean = false): String {
        val step = "deck:" + System.nanoTime()
        decks[step] = Open(l, i, which)
        while (decks.size > 6) decks.remove(decks.keys.first())
        return step
    }

    fun of(step: String): Open? = decks[step]

    internal fun forget() = decks.clear()

    /** Adds run here, so one still looking its game up lands even after the sheet closed. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /**
     * `sgAdd` from a card or the deck: the game goes to your Queue and fills itself in, you stay where you are. [say]
     * is the line at the foot, [done] whether you have the game now.
     */
    fun add(ctx: Context, x: Suggestion, say: (String) -> Unit, done: (Boolean) -> Unit = {}) {
        Sounds.play(Sfx.Add)
        scope.launch {
            val r = Suggest.add(x, Games.rawgKey, { (Games.state.value as? Games.State.Ready)?.lib }, { Games.clock() }, Games.zone(), Games::practiced, Games::change)
            when (r) {
                // being added already (its card, or a second swipe): nothing more to do, and the caller lets go
                null -> return@launch done(false)
                is Suggest.Result.Said -> say(r.text)
                is Suggest.Result.Have -> say(r.game.title + " is already in your library")
                is Suggest.Result.Added -> {
                    FillIns.added(ctx, r.game.id)
                    say(r.game.title + " is in the queue")
                    if (r.slip.isNotEmpty()) Reporter.report("look", "Added a different game than the one picked", at = r.slip)
                }
            }
            done(r !is Suggest.Result.Said)
        }
    }

    /** The preview's lookups run here too: stepping to a card whose fetch-ahead is still on its way finds it going on, never cut off half-way (the web's v250). */
    fun load(x: Suggestion, cc: String, pscc: String) { scope.launch { Suggest.load(x, Games.rawgKey, cc, pscc) } }

    /** `sgNope`: never suggested again on this phone. */
    fun nope(x: Suggestion, now: Long) {
        Sounds.play(Sfx.Back)
        Kept.no(x.key, now)
    }
}

// ---------------------------------------------------------------- the swipe (`sgSwipe`), a card's and the deck's

/** Where a card dragged sideways is: how far (px), how much of it still shows, how big. Read only by its layer. */
@Stable
internal class SideSwipe {
    var x by mutableFloatStateOf(0f)
    var alpha by mutableFloatStateOf(1f)
    var scale by mutableFloatStateOf(1f)

    /** On its way back or out after a swipe: no new touch and no button until it's there. */
    var flying = false

    fun rest() { x = 0f; alpha = 1f; scale = 1f; flying = false }
}

private const val SWIPE_AT = 90f
private val BACK = CubicBezierEasing(.2f, 1.3f, .4f, 1f)

/** The dragged card's own layer: it follows the finger and leans a little (never when [calm]). */
internal fun Modifier.sideSwiped(s: SideSwipe, calm: Boolean) = graphicsLayer {
    translationX = s.x
    rotationZ = if (calm) 0f else (s.x / density / 40f).coerceIn(-8f, 8f)
    alpha = s.alpha
    scaleX = s.scale
    scaleY = s.scale
}

/**
 * Sideways past 90 dp and let go: the card leaves that way and [go] says 1 (right, add) or -1 (left, not for me); less,
 * it goes back ([calm]: both at once). The first 12 dp decide: mostly up or down is the page's scroll. Watched in the
 * first pass, so once it's a swipe the sheet doesn't scroll and nothing under the finger is tapped (the Queue rows' own
 * rule, `swipeDelete`). The way moved is added up step by step: the finger is measured on the card, which moves with it
 * (L342).
 */
internal fun Modifier.sideSwipe(s: SideSwipe, on: () -> Boolean, calm: Boolean, guard: SwipeGuard, scope: CoroutineScope, go: (Int) -> Unit) = pointerInput(s, calm) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (s.flying || !on()) return@awaitEachGesture
        var way = Offset.Zero
        var sliding = false
        var dir = 0
        try {
            while (true) {
                val e = awaitPointerEvent(PointerEventPass.Initial)
                if (e.changes.count { it.pressed } > 1) break
                val c = e.changes.firstOrNull { it.id == down.id } ?: break
                way += c.positionChangeIgnoreConsumed()
                if (!c.pressed) {
                    if (sliding) {
                        c.consume()
                        if (abs(s.x) >= SWIPE_AT.dp.toPx()) dir = if (s.x > 0) 1 else -1
                    }
                    break
                }
                if (!sliding) {
                    if (c.isConsumed || abs(way.y) > 10.dp.toPx() && abs(way.y) > abs(way.x)) break
                    if (abs(way.x) < 12.dp.toPx()) continue
                    sliding = true
                    guard.inScroller = true
                }
                s.x = way.x
                c.consume()
            }
        } finally {
            if (sliding) {
                if (calm) {
                    if (dir == 0) s.rest() else go(dir)
                } else {
                    s.flying = true
                    val from = s.x
                    val out = size.width * 1.2f * dir
                    scope.launch {
                        if (dir == 0) {
                            animate(from, 0f, animationSpec = tween(260, easing = BACK)) { v, _ -> s.x = v }
                            s.rest()
                        } else {
                            animate(0f, 1f, animationSpec = tween(240, easing = FastOutLinearInEasing)) { v, _ ->
                                s.x = from + (out - from) * v
                                s.alpha = 1f - v
                            }
                            s.flying = false
                            go(dir)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- the deck (`gpOpen`, `gpPaint`, `gpDecide`, `gpStep`)

/**
 * The preview deck (index.html 22381-22493; android/parity/4-map/2-discover-share-camera-db.md §4): one suggestion at a
 * time with big store screenshots, why it was picked, its facts and its story; swipe right (or Add to queue) puts it in
 * your Queue, left (or Not for me) never suggests it again, and ‹ › only look (the web's arrow keys are left out: no keyboard here). A bottom sheet folded, in the middle
 * unfolded; back, the cross, a tap round it or a pull down closes it. The story opens on a tap on the words (T60).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreviewDeck(o: Deck.Open, lib: Library, now: () -> Long, close: () -> Unit, say: (String) -> Unit, openGame: (String) -> Unit) {
    val calm = LocalCalm.current
    val ctx = LocalContext.current
    val volt = LocalLook.current.volt
    val rail = LocalRailAt.current
    val guard = LocalSwipeGuard.current
    val scope = rememberCoroutineScope()
    val i = o.i
    val x = o.list[i]
    val info by x.info.collectAsState()
    val adding by Suggest.busy.collectAsState()
    val wait = x.key in adding
    val have = remember(lib, x, info, wait) { Suggest.have(lib, x, Games::practiced) }
    val card = remember(o) { SideSwipe() }
    // 1 = below the screen, 0 = up
    val rise = remember(o) { Animatable(if (calm) 0f else 1f) }
    val shutNow by rememberUpdatedState(close)
    val hands = remember(o) { Hands() }
    LaunchedEffect(o) { rise.animateTo(0f, tween(420, easing = Ease.enter)) }
    val cc = shopCC(lib)
    LaunchedEffect(x) {
        Deck.load(x, cc, Art.psCC(lib, cc))
    }
    LaunchedEffect(x) {
        // the next one is warmed while you look at this one
        val nx = o.list.getOrNull(i + 1) ?: return@LaunchedEffect
        delay(900)
        Deck.load(nx, cc, Art.psCC(lib, cc))
    }
    val shut: () -> Unit = {
        if (!hands.closing) {
            hands.closing = true
            scope.launch {
                if (!calm) rise.animateTo(1f, tween(240, easing = FastOutLinearInEasing))
                shutNow()
            }
        }
    }
    val step = { d: Int, decided: Boolean ->
        val k = o.i + d
        hands.move?.cancel()
        card.rest()
        if (k in o.list.indices) {
            o.i = k
            if (!calm) hands.move = scope.launch {
                val px = if (decided) 0f else d * 30f * ctx.resources.displayMetrics.density
                animate(0f, 1f, animationSpec = tween(260, easing = LinearOutSlowInEasing)) { v, _ ->
                    card.alpha = if (decided) v else .4f + .6f * v
                    card.scale = if (decided) .97f + .03f * v else 1f
                    card.x = px * (1f - v)
                }
                card.rest()
            }
        }
    }
    // decided: the next one, or on the last the card as it is now and the way out a moment later
    val next = { done: Boolean ->
        if (!done && o.i < o.list.lastIndex) step(1, true) else {
            card.rest()
            hands.last = true
            scope.launch { delay(700); shut() }
        }
    }
    // looking on works while one is still being added; not while a card is flying out, nor once the last is decided
    val look = { d: Int -> if (!card.flying && !hands.closing && !hands.last) step(d, false) }
    val decide by rememberUpdatedState { dir: Int ->
        val it = o.list[o.i]
        when {
            // decided, or its add is still on its way: a swipe left now would add it and hide it too
            card.flying -> Unit
            hands.last || it.key in Suggest.busy.value -> card.rest()
            Suggest.have(lib, it, Games::practiced) != null -> if (o.i < o.list.lastIndex) step(1, false) else card.rest()
            dir < 0 && o.which -> { Crumbs.tap("not this one", "game preview"); next(false) }
            dir < 0 -> {
                Crumbs.tap("not for me", "game preview")
                Deck.nope(it, now())
                next(false)
            }
            else -> {
                Crumbs.tap("add", "game preview")
                // still looking it up: the card comes back and its button says so
                val back = scope.launch { delay(200); if (o.list.getOrNull(o.i) === it) card.rest() }
                Deck.add(ctx, it, say) { ok ->
                    back.cancel()
                    if (ok) o.added = true
                    // you may have looked on meanwhile: then the card on screen stays as it is
                    if (o.list.getOrNull(o.i) === it) { if (ok) next(o.which) else card.rest() }
                }
            }
        }
    }
    BackHandler { shut() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val mid = maxWidth >= 760.dp
        val wide = maxWidth >= RAIL_FROM
        // clear of the rail on both sides, so it stays in the middle
        val most = if (wide && rail.shown) minOf(620.dp, maxWidth - (RAIL_OUT + 8.dp) * 2) else 620.dp
        val tall = maxHeight * .92f
        val hpx = constraints.maxHeight.toFloat()
        val pull = rememberPull(shut, hpx)
        val shape = if (mid) RoundedCornerShape(24.dp) else RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - rise.value }.background(Pn.slab.copy(alpha = .66f)).scrimTap(shut))
        Box(
            Modifier.align(if (mid) Alignment.Center else Alignment.BottomCenter).widthIn(max = most).fillMaxWidth().heightIn(max = tall)
                .graphicsLayer { translationY = pull.offset + rise.value * hpx }
                .sideSwiped(card, calm)
                .clip(shape).background(Pn.pan, shape)
                .ownTaps()
                .semantics { paneTitle = "Game preview" }
                .nestedScroll(pull.connection),
        ) {
            val scroll = rememberScrollState()
            // another game: from its top
            LaunchedEffect(x) { scroll.scrollTo(0) }
            Column(
                // a sheet at the foot ends above the taskbar; in the middle there's nothing under it
                Modifier.verticalScroll(scroll).then(if (mid) Modifier else Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = overNavBar(LocalBottomRoom.current))).padding(bottom = 18.dp),
            ) {
                Shots(x, info)
                Column(
                    Modifier.fillMaxWidth().sideSwipe(card, { !hands.last && !hands.closing && hands.move?.isActive != true }, calm, guard, scope) { d -> decide(d) }
                        .padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 4.dp),
                ) {
                    if (o.list.size > 1) Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Round("ui:back", "Previous", i > 0) { Crumbs.tap("previous", "game preview"); Sounds.play(Sfx.Tap); look(-1) }
                        BasicText("${i + 1} of ${o.list.size}" + (if (x.from.isNotEmpty()) " · picked for you" else ""), style = DyType.small.copy(fontWeight = FontWeight.Normal))
                        Round("ui:back", "Next", i < o.list.lastIndex, turn = 180f) { Crumbs.tap("next", "game preview"); Sounds.play(Sfx.Tap); look(1) }
                    }
                    BasicText(
                        Suggest.title(x, info),
                        style = Type.title(mid).copy(fontSize = if (mid) 26.sp else 22.sp, lineHeight = if (mid) 30.sp else 26.sp, color = Pn.white),
                        modifier = Modifier.semantics { heading() },
                    )
                    if (x.why.isNotEmpty()) {
                        val nexi = remember(lib) { Story.nexi(lib) }
                        BasicText(
                            buildAnnotatedString {
                                // Steam's line starts with its own name already ("Steam players who like…"), unless it fits two of yours ("Fits…")
                                val own = x.who == Suggestion.Who.Steam && x.why.startsWith("Steam")
                                val who = if (own) "Steam" else if (x.who == Suggestion.Who.Steam) "Steam:" else "$nexi:"
                                withStyle(SpanStyle(color = volt, fontWeight = FontWeight.SemiBold)) { append(who) }
                                append(if (own) x.why.removePrefix("Steam") else " " + x.why)
                            },
                            style = DyType.q.copy(fontSize = 13.5.sp, lineHeight = 19.sp, color = Pn.ice),
                            modifier = Modifier.padding(top = 8.dp).fillMaxWidth().background(volt.copy(alpha = .12f), RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                    Facts(x, info, lib, now())
                    val story = Suggest.story(x, info)
                    // the room of four lines from the start, so the sheet doesn't jump when the story lands
                    Box(Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 84.dp)) {
                        if (story.isNotEmpty()) OpenText(story, DyType.q.copy(fontSize = 14.sp, lineHeight = 21.sp, color = Pn.ice), true, TextMove.ABOUT)
                        else BasicText(Suggest.waiting(info), style = DyType.q)
                    }
                    Acts(have, wait, if (o.which) "Not this one" else "Not for me", { have?.let { g -> Crumbs.tap("in your library", "game preview"); openGame(g.id) } }, { decide(1) }, {
                        Crumbs.tap("trailer", "game preview"); Sounds.play(Sfx.Tap); openTrailer(ctx, x.name)
                    }) { decide(-1) }
                    if (have == null) BasicText(
                        if (o.which) "Swipe right to add it, left if it's another one" else "Swipe right to add, left if it's not for you",
                        style = DyType.small.copy(fontSize = 11.5.sp, fontWeight = FontWeight.Normal, textAlign = TextAlign.Center),
                        modifier = Modifier.padding(top = 10.dp).fillMaxWidth(),
                    )
                }
            }
            // over the pictures, and it stays there while the story scrolls
            Box(
                Modifier.align(Alignment.TopEnd).padding(8.dp).size(Pn.touch).clickable(role = Role.Button) { Crumbs.tap("close", "game preview"); shut() }.semantics { contentDescription = "Close" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(40.dp).background(Pn.void.copy(alpha = .72f), Pn.pill), contentAlignment = Alignment.Center) { PnIcon("ui:close", Pn.white, 16.dp, null) }
            }
        }
    }
}

/** What the deck is in the middle of; read by taps and gestures only, never drawn. */
private class Hands {
    var closing = false

    /** The last one is decided: the way out is a moment away. */
    var last = false

    /** The step to another card, still easing in. */
    var move: Job? = null
}

/** The screenshots (`.gp-shots`): one at a time, 16:9, swiped sideways on their own, with dots and where they're from; the card's own picture until they land. */
@Composable
private fun Shots(x: Suggestion, info: Suggestion.Info) {
    val own = listOf(x.img, x.img2).filter { it.isNotEmpty() }
    val l = info.shots.ifEmpty { own.take(1) }
    val guard = LocalSwipeGuard.current
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Pn.void)) {
        if (l.isEmpty()) return@Box
        // a new list starts at its first picture
        val at = remember(x, info.shots) { l }
        val pager = androidx.compose.runtime.key(at) { rememberPagerState { at.size } }
        HorizontalPager(
            pager,
            // a sideways touch here is the pictures' own, never a tab swipe
            Modifier.fillMaxSize().clearAndSetSemantics { }.pointerInput(Unit) {
                awaitEachGesture { awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial); guard.inScroller = true }
            },
            beyondViewportPageCount = 1,
        ) { p ->
            val u = at.getOrNull(p) ?: return@HorizontalPager
            var src by remember(u) { mutableStateOf(u) }
            var gone by remember(u) { mutableStateOf(false) }
            if (!gone) AsyncImage(
                model = src, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { if (src == x.img && x.img2.isNotEmpty()) src = x.img2 else gone = true },
            )
        }
        if (at.size > 1) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(at.size) { n ->
                Box(Modifier.size(6.dp).graphicsLayer { val on = pager.currentPage == n; alpha = if (on) 1f else .45f; val z = if (on) 1.35f else 1f; scaleX = z; scaleY = z }.background(Pn.white, Pn.pill))
            }
        }
        if (info.src.isNotEmpty()) BasicText(
            "${info.src} screenshots", style = DyType.small.copy(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, color = Pn.ice).fixed(),
            maxLines = 1, softWrap = false,
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp).background(Pn.void.copy(alpha = .72f), Pn.pill).padding(horizontal = 9.dp, vertical = 4.dp),
        )
    }
}

/** ‹ or ›: a round button, dimmed at the list's end. */
@Composable
private fun Round(icon: String, label: String, on: Boolean, turn: Float = 0f, tap: () -> Unit) {
    Box(
        Modifier.size(Pn.touch).semantics { contentDescription = label; if (!on) disabled() }.then(if (on) Modifier.clickable(role = Role.Button, onClick = tap) else Modifier).graphicsLayer { alpha = if (on) 1f else .3f },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp).background(Pn.card, Pn.pill).border(1.dp, Pn.line2, Pn.pill), contentAlignment = Alignment.Center) {
            PnIcon(icon, Pn.ice, 18.dp, null, Modifier.graphicsLayer { rotationZ = turn })
        }
    }
}

/** `gpFacts`: the year, the platforms (your logos or names), Metacritic in green, about how long, the genres. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(x: Suggestion, info: Suggestion.Info, lib: Library, now: Long) {
    val f = remember(x, info) { Suggest.facts(x, info, now) }
    val chips = remember(f) { Plat.chips(JsonPrimitive(f.plats.take(6).joinToString(", "))) }
    // the row's place is there from the start (the full record may still be on its way)
    FlowRow(Modifier.padding(top = 12.dp).fillMaxWidth().heightIn(min = 32.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (f.year.isNotEmpty()) Fact(f.year)
        if (Backup.truthy(lib["platText"])) { if (f.plats.isNotEmpty()) Fact(f.plats.take(4).joinToString(" · ")) } else if (chips.isNotEmpty()) PlatPill(chips)
        if (f.mc > 0) Fact("Metacritic ${f.mc}", MINT)
        if (f.hours > 0) Fact("~${f.hours}h")
        for (g in f.genres) Fact(g)
    }
}

@Composable
private fun Fact(text: String, ink: Color? = null) {
    BasicText(
        text, style = Type.body.copy(fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = if (ink != null) FontWeight.SemiBold else FontWeight.Medium, color = ink ?: Pn.ice).fixed(), maxLines = 1,
        modifier = Modifier.sizeIn(minHeight = 32.dp).background(Pn.card, Pn.pill).border(1.dp, ink?.copy(alpha = .5f) ?: Pn.line, Pn.pill).padding(horizontal = 11.dp, vertical = 8.dp),
    )
}

/** The buttons: Add to queue (or In your library ›), Trailer, Not for me; the first on its own line when they don't fit side by side. */
@Composable
private fun Acts(have: Game?, busy: Boolean, no: String, open: () -> Unit, add: () -> Unit, trailer: () -> Unit, nope: () -> Unit) {
    BoxWithConstraints(Modifier.padding(top = 14.dp).fillMaxWidth()) {
        val one = have != null || maxWidth >= ONE_ROW
        val main = @Composable { m: Modifier ->
            if (have != null) EBtn("In your library", Kind.Go, m, icon = "ui:go", onClick = open)
            else EBtn(if (busy) "Adding…" else "Add to queue", Kind.Go, m, enabled = !busy, icon = "ui:plus", onClick = add)
        }
        val rest = @Composable { m: Modifier ->
            EBtn("Trailer", Kind.Plain, m, icon = "ui:play", onClick = trailer)
            if (have == null) EBtn(no, Kind.Plain, m, enabled = !busy, onClick = nope)
        }
        if (one) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            main(Modifier.weight(1.4f))
            rest(Modifier.weight(1f))
        } else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            main(Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { rest(Modifier.weight(1f)) }
        }
    }
}

/** Three buttons side by side need this much (folded, the first gets its own line). */
private val ONE_ROW: Dp = 440.dp

/** Metacritic's chip and a card's Add mark. */
internal val MINT = Color(0xFF3FD9A4) // rgba(63,217,164,1), `.gp-facts span.mc` and `.sgc-st.y`
