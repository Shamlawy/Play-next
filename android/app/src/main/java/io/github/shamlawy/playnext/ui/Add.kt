package io.github.shamlawy.playnext.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import io.github.shamlawy.playnext.data.Add
import io.github.shamlawy.playnext.data.Art
import io.github.shamlawy.playnext.data.ArtNet
import io.github.shamlawy.playnext.data.Backup
import io.github.shamlawy.playnext.data.Edit
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.gen.Web
import io.github.shamlawy.playnext.kit.Sfx
import io.github.shamlawy.playnext.kit.Sounds
import io.github.shamlawy.playnext.report.Crumbs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.ZoneId

/**
 * Add's form and where you are in it, kept while you visit other tabs and fold or unfold (the web's page is never
 * rebuilt: it keeps what you typed); a good add starts it fresh. In memory only, like every practice change.
 */
@Stable
object AddForm {
    var d by mutableStateOf(Add.blank())
    var step by mutableIntStateOf(1)
    var q by mutableStateOf("")
    var hits by mutableStateOf<List<Add.Hit>>(emptyList())
    var qMsg by mutableStateOf("")
    var fMsg by mutableStateOf("")
    var steamMsg by mutableStateOf("")
    var steamPics by mutableStateOf<List<Art.Pic>>(emptyList())
    var steamFor by mutableStateOf("")

    /** Look's Auto-pick and Browse: what they found stays while you visit another step or tab. */
    internal val picks = ArtPicks(Add.ART_NOTE)

    /** A name to put in the search box and search at once (a share whose game wasn't sure); cleared once it's in. */
    var ask by mutableStateOf<String?>(null)

    /** Each search's number: an older answer that comes back late is dropped. */
    var asked = 0

    /** Each Steam lookup's number, the same way (a link changed and looked up again mid-answer). */
    var steamAsked = 0

    /**
     * Where the search and the Steam lookup run: their lines and results live here, not in the page, so leaving the tab
     * mid-answer never leaves "Searching…" behind (a page's own scope would be cancelled with it).
     */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** When the last add went in: a second tap on the same plus or Add counts once (M1). */
    var addedAt = 0L

    /** After a good add (`#f-save`'s reset): every box, the results, the lines and the Steam box (M4); hype back to 7 (owner Q3, b). */
    fun clear() {
        d = Add.blank()
        step = 1
        q = ""
        hits = emptyList()
        qMsg = ""
        fMsg = ""
        asked++
        clearPics()
    }

    /** The Steam box and Look's found pictures start again: they were another game's (or it's been added, M4). */
    fun clearPics() {
        steamMsg = ""
        steamPics = emptyList()
        steamFor = ""
        steamAsked++
        picks.clear()
    }
}

private val HEADS = listOf("Find the game", "Pick the look", "The details")
private val STEPS = listOf("Find", "Look", "Details")
private val STATUS = listOf("confirmed" to "confirmed", "rumoured" to "rumoured", "tba" to "tba")
private val HYPES = (1..10).map { it.toString() to it.toString() }
private val COMP = listOf("comp" to "Competitive · never ends")
private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val EASE = CubicBezierEasing(.22f, 1f, .36f, 1f)

/**
 * The Add tab in its New look (`#p-add.anew`, android/parity/4-map/1-add.md §1-§8): three steps (Find, Look, Details)
 * under a bar of three pills you can tap, the heading, Back and Next (Add to queue on the last), one message line, and
 * the preview card: under the steps folded, beside them unfolded. [added] takes the new game to the Queue.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddPage(ready: Games.State.Ready, wide: Boolean, added: (Game) -> Unit) {
    val f = AddForm
    val lib = ready.lib
    val now = LocalNow.current
    val calm = LocalCalm.current
    val zone = remember { ZoneId.systemDefault() }
    val scope = rememberCoroutineScope()
    val keys = LocalSoftwareKeyboardController.current
    val titleAt = remember { BringIntoViewRequester() }
    val c = Ctx(lib, Add.NONE_YET, null, f.d, { f.d = it }, { f.fMsg = it ?: "" }) { f.d }

    val ctx = LocalContext.current
    val add = add@{
        val t = now()
        if (t - f.addedAt < 800) return@add
        val a = Add.add(lib, f.d, t, zone, Games::practiced)
        if (a == null) {
            f.fMsg = Add.GIVE_TITLE
            f.step = 1
            return@add
        }
        f.addedAt = t
        Crumbs.tap("add", "add")
        Games.change(a.edits)
        FillIns.added(ctx, a.game.id)
        Sounds.play(Sfx.Add)
        // "Played it": the PLAYED stamp, as the web's `syncPlayed` shows it
        if (a.game.rawState == "played") Moment.finished(a.game)
        f.clear()
        added(a.game)
    }
    val search = {
        val q = f.q.trim()
        if (q.isNotEmpty()) {
            keys?.hide()
            f.qMsg = if (Games.rawgKey.isEmpty()) Add.NO_KEY else Add.SEARCHING
            f.hits = emptyList()
            val n = ++f.asked
            if (Games.rawgKey.isNotEmpty()) f.scope.launch {
                val r = Add.search(Games.rawgKey, q)
                if (n == f.asked) when (r) {
                    is Add.Found.Hits -> { f.hits = r.hits; f.qMsg = Add.HITS }
                    is Add.Found.Said -> f.qMsg = r.text
                }
            }
        }
    }
    val fill = { h: Add.Hit ->
        val (nd, qs, fs) = Add.fill(h, f.d, now(), zone)
        if (Add.otherGame(h, f.d)) f.clearPics()
        f.d = nd
        f.qMsg = qs
        f.fMsg = fs
    }
    // something shared whose game wasn't sure: its name in the search box, searched at once
    val ask = f.ask
    LaunchedEffect(ask) {
        if (ask != null) {
            f.ask = null
            f.step = 1
            f.q = ask
            search()
        }
    }
    // a Steam link typed alone is kept as the game's Steam id once it reads as one (1-add Q7)
    val steamTyped = f.d.typed("steam", "")
    LaunchedEffect(steamTyped) {
        val id = Add.steamId(steamTyped) ?: return@LaunchedEffect
        if (f.d.str("steamId") != id) f.d = f.d.set("steamId", JsonPrimitive(id))
    }

    // the colour follows the picture by itself until you pick one (Edit's colour job, before the add)
    val colSrc = Add.colourSrc(f.d)
    val byHand = Backup.truthy(f.d["colourHand"])
    LaunchedEffect(colSrc, byHand) {
        if (byHand || colSrc.isEmpty() || f.d.str("colourOf") == Art.colKey(colSrc)) return@LaunchedEffect
        // a link still being typed
        delay(400)
        val col = EditPics.colour(ctx, colSrc) ?: return@LaunchedEffect
        if (Add.colourSrc(f.d) == colSrc && !Backup.truthy(f.d["colourHand"])) f.d = f.d.setAll(Art.autoColour(colSrc, col))
    }

    val steps = @Composable {
        Column(Modifier.fillMaxWidth()) {
            StepBar(f.step) { f.step = it }
            BasicText(HEADS[f.step - 1], style = Type.sheetTitle.copy(fontSize = 24.sp, lineHeight = 29.sp), modifier = Modifier.padding(bottom = 12.dp))
            val enter = remember(f.step) { Animatable(if (calm) 1f else 0f) }
            LaunchedEffect(f.step) { if (!calm) enter.animateTo(1f, tween(450, easing = EASE)) }
            Column(
                Modifier.fillMaxWidth().graphicsLayer { alpha = enter.value; translationX = (1 - enter.value) * 24.dp.toPx() },
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (f.step) {
                    1 -> {
                        PickedForYou(lib)
                        Label("Search the games database")
                        val acts = LocalEditActs.current
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SearchBar(f.q, { f.q = it }, search, Modifier.weight(1f))
                            // point the camera at its box instead (piece 8): as tall as the bar
                            Box(
                                Modifier.size(60.dp).semantics { contentDescription = "Add a game with the camera" }.clickable(role = Role.Button) { keys?.hide(); acts?.camera() }
                                    .background(Pn.card, Pn.pill).border(1.dp, Pn.line2, Pn.pill),
                                contentAlignment = Alignment.Center,
                            ) { PnIcon("ui:camera", LocalLook.current.volt, 24.dp, null) }
                        }
                        if (f.qMsg.isNotEmpty()) Note(f.qMsg)
                        if (f.hits.isNotEmpty()) Hits(f.hits, pick = { h ->
                            Sounds.play(Sfx.Tap)
                            fill(h)
                            scope.launch { titleAt.bringIntoView() }
                        }) { h ->
                            // a second tap on a plus mustn't fill the form that add just cleared (M1)
                            if (now() - f.addedAt >= 800) {
                                Crumbs.tap("add plus", "add")
                                fill(h)
                                add()
                            }
                        }
                        Field(c, "title", "Title", "", hint = "Persona 6", modifier = Modifier.bringIntoViewRequester(titleAt))
                        Field(c, "desc", "Why you want it — one line", "", hint = "Turn-based, long, social links")
                    }
                    2 -> LookStep(c)
                    else -> DetailsStep(c, now, zone)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (f.step > 1) EBtn("Back", Kind.Plain) { Sounds.play(Sfx.Tap); f.step-- }
                EBtn(if (f.step == 3) "Add to queue" else "Next", Kind.Go, Modifier.weight(1f)) {
                    if (f.step == 1 && Add.title(f.d).isEmpty()) {
                        f.fMsg = Add.NEED_TITLE
                    } else if (f.step < 3) {
                        Sounds.play(Sfx.Tap)
                        f.fMsg = ""
                        f.step++
                    } else {
                        f.fMsg = ""
                        add()
                    }
                }
            }
            if (f.fMsg.isNotEmpty()) BasicText(f.fMsg, style = Type.note, modifier = Modifier.padding(top = 8.dp))
        }
    }
    if (wide) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
            val side = maxOf(260.dp, maxWidth * .42f)
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.weight(1f)) { steps() }
                Preview(f.d, calm, Modifier.width(side))
            }
        }
    } else {
        Column(Modifier.fillMaxWidth().padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            steps()
            Preview(f.d, calm, Modifier.fillMaxWidth())
        }
    }
}

/** The three-pill bar (`#aw-steps`): done ones half lit, this one lit; a tap goes straight to that step. */
@Composable
private fun StepBar(step: Int, go: (Int) -> Unit) {
    val volt = LocalLook.current.volt
    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (i in 1..3) {
            val on = i == step
            Column(
                Modifier.weight(1f).heightIn(min = Pn.touch).clickable(role = Role.Tab) { if (!on) { Sounds.play(Sfx.Tap); go(i) } }.semantics { selected = on },
                verticalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterVertically),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(5.dp)
                        .then(if (on) Modifier.shadow(7.dp, Pn.pill, ambientColor = Color.Transparent, spotColor = volt) else Modifier)
                        .background(if (on) volt else if (i < step) volt.copy(alpha = .5f) else Pn.card2, Pn.pill),
                )
                BasicText("$i · ${STEPS[i - 1]}", style = Type.label.copy(fontSize = 11.5.sp, color = if (on) Pn.ice else Pn.mute), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** The search bar (`.aq`): a pill with the box and Search inside it; Enter searches too. */
@Composable
private fun SearchBar(q: String, set: (String) -> Unit, go: () -> Unit, modifier: Modifier = Modifier) {
    val volt = LocalLook.current.volt
    var focus by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth()
            .then(if (focus) Modifier.border(3.dp, volt.copy(alpha = .16f), Pn.pill) else Modifier)
            .background(Pn.card, Pn.pill).border(1.dp, if (focus) volt.copy(alpha = .7f) else Pn.line2, Pn.pill)
            .padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (q.isEmpty()) BasicText("Persona, Fire Emblem, Yu-Gi-Oh…", style = Type.body.copy(color = Pn.mute), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = q, onValueChange = set, singleLine = true,
                textStyle = Type.body.copy(color = Pn.ice),
                cursorBrush = SolidColor(volt),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { go() }),
                modifier = Modifier.fillMaxWidth().onFocusChanged { focus = it.isFocused }.semantics { contentDescription = "Search the games database" },
            )
        }
        EBtn("Search", Kind.Go) { go() }
    }
}

/** The results as picture cards, two to a row at both of your widths (three only from 900, M6). */
@Composable
private fun Hits(hits: List<Add.Hit>, pick: (Add.Hit) -> Unit, add: (Add.Hit) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 0.dp, bottom = 6.dp)) {
        val cols = if (maxWidth >= 900.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            for (row in hits.chunked(cols)) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    for (h in row) HitCard(h, Modifier.weight(1f).fillMaxHeight(), { pick(h) }) { add(h) }
                    repeat(cols - row.size) { Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** One result (`.hit`): RAWG's picture on top (it keeps its place if it fails), the name, the small line, the plus. */
@Composable
private fun HitCard(h: Add.Hit, modifier: Modifier, pick: () -> Unit, add: () -> Unit) {
    val volt = LocalLook.current.volt
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.clip(shape).background(Pn.card).border(1.dp, Pn.line, shape).clickable(role = Role.Button, onClick = pick).semantics { contentDescription = h.name }) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 10f).background(Pn.card2)) {
                if (h.img.isNotEmpty()) AsyncImage(model = picUrl(h.img), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.padding(start = 11.dp, end = 11.dp, top = 9.dp, bottom = 11.dp)) {
                BasicText(h.name, style = Type.name.copy(fontSize = 13.5.sp, lineHeight = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                BasicText(Add.smallLine(h), style = Type.note.copy(fontSize = 11.sp, lineHeight = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            }
        }
        // the plus: 34 round in your accent at 8 from the corner, in a 48 touch box
        Box(
            Modifier.align(Alignment.TopEnd).padding(1.dp).size(Pn.touch).clickable(role = Role.Button, onClick = add).semantics { contentDescription = "Add ${h.name} now" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(34.dp).shadow(10.dp, CircleShape, ambientColor = Color.Transparent, spotColor = Color(Web.ADD_PLUS_SHADE)).background(volt, CircleShape),
                contentAlignment = Alignment.Center,
            ) { PnIcon("ui:plus", Pn.void, 20.dp, null) }
        }
    }
}

/**
 * Step 2 (`.astep[data-s=2]`): the three pictures so far, Edit's Auto-pick and Browse (new on Add, Phase 4 piece 2), the
 * cover's link, an upload, the colours.
 */
@Composable
private fun LookStep(c: Ctx) {
    val f = AddForm
    Slots(f.d) { role -> f.d = f.d.setAll(Add.put(role, "", Add.title(f.d))) }
    ArtGroup(c, f.picks, f.scope, adding = true)
    Field(c, "img", "Cover image URL", "", hint = "Filled in by search, or paste your own")
    Label("Or upload a file — better offline, and I can read its colour")
    UploadBtn("Upload a picture", EditPics.coverW(Backup.str(c.lib["coverQ"])), 80, true, reading = { f.fMsg = "Reading…" }, failed = { f.fMsg = it }) { up ->
        // an upload empties the link box (a typed link beats an upload at the add)
        val m = linkedMapOf<String, kotlinx.serialization.json.JsonElement?>("img" to JsonPrimitive(up.data), "in:img" to JsonPrimitive(""))
        if (up.colour != null) m += mapOf("colour" to JsonPrimitive(up.colour), "colourHand" to JsonPrimitive(false), "colourOf" to JsonPrimitive(Art.colKey(up.data)))
        f.d = f.d.setAll(m)
        f.fMsg = "Image ready — ${up.w}px wide, ${up.kb} KB" + (if (up.colour != null) ", colour taken from the art." else "")
    }
    Label("Colour")
    // the "from the art" swatch reads the picture the form has (the web's Add has none; Edit's does)
    Swatches(c, from = Add::colourSrc)
}

/** The outline of a place with nothing in it yet (the empty preview's). */
private fun Modifier.dashed(round: androidx.compose.ui.unit.Dp): Modifier = drawBehind {
    val r = round.toPx()
    drawRoundRect(Pn.line2, cornerRadius = CornerRadius(r, r), style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
}

private val SLOTS = listOf("cover" to "Cover", "hero" to "Backdrop", "art" to "Logo")

/**
 * The pictures the game will be added with, one place each, so what Auto-pick chose shows before the add; the cross takes
 * one out. A search's screenshot stands in the backdrop's place until you pick one (it has no cross: it's only a stand-in).
 */
@Composable
private fun Slots(d: Edit.Draft, out: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((role, name) in SLOTS) {
            val own = Add.pic(d, role)
            val u = own.ifEmpty { if (role == "hero") d.str("bg") else "" }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(84.dp)
                        .then(if (u.isEmpty()) Modifier.dashed(12.dp) else Modifier.clip(shape).background(Pn.card).border(1.dp, Pn.line2, shape)),
                ) {
                    if (u.isNotEmpty()) AsyncImage(
                        model = picUrl(u), contentDescription = null, contentScale = if (role == "hero") ContentScale.Crop else ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(if (role == "hero") 0.dp else 6.dp),
                    )
                    if (own.isNotEmpty()) Box(
                        Modifier.align(Alignment.TopEnd).size(Pn.touch).clickable(role = Role.Button) { Sounds.play(Sfx.Tap); out(role) }
                            .semantics { contentDescription = "Take the ${name.lowercase()} out" },
                        contentAlignment = Alignment.TopEnd,
                    ) {
                        Box(Modifier.padding(5.dp).size(24.dp).background(Pn.void.copy(alpha = .82f), CircleShape), contentAlignment = Alignment.Center) { PnIcon("ui:close", Pn.ice, 12.dp, null) }
                    }
                }
                BasicText(if (u.isEmpty()) "No ${name.lowercase()} yet" else name, style = Type.note.copy(fontSize = 11.5.sp, lineHeight = 15.sp), maxLines = 1, softWrap = false)
            }
        }
    }
}

/** Step 3 (`.astep[data-s=3]`): the date, hours, Competitive, how sure, where it is, platforms, genres, Steam, hype. */
@Composable
private fun DetailsStep(c: Ctx, now: () -> Long, zone: ZoneId) {
    val f = AddForm
    val d = f.d
    Label("Release date")
    // Add keeps the web's raw values: no certainty follows the date here (1-add trap 10)
    DatePick(d.str("date"), Edit.today(now(), zone).toEpochDay()) { v -> f.d = f.d.set("date", JsonPrimitive(v)) }
    val comp = Backup.truthy(d["comp"])
    Field(c, "hours", "Hours to beat", "", hint = "80", number = true, enabled = !comp)
    Toggles(COMP, { comp }, icon = { "qb:comp" }) {
        Sounds.play(Sfx.Tap)
        f.d = if (comp) f.d.set("comp", JsonPrimitive(false)) else f.d.setAll(mapOf("comp" to JsonPrimitive(true), "in:hours" to JsonPrimitive("")))
    }
    Label("How sure is that date?")
    Chips(STATUS, d.str("status").ifEmpty { "confirmed" }) { f.d = f.d.set("status", JsonPrimitive(it)) }
    Label("Where is it?")
    Chips(Web.STATES, d.str("state").ifEmpty { "upcoming" }) { f.d = f.d.set("state", JsonPrimitive(it)) }
    Label("Platforms")
    PlatGroup(c)
    GenreGroup(c)
    SteamBox(c)
    Label("Hype — what you expect to score it out of 10")
    val h = Backup.num(d["hype"], 7.0, 0.0, 10.0).toInt()
    Chips(HYPES, h.toString()) { f.d = f.d.set("hype", JsonPrimitive(it.toInt())) }
}

/**
 * The Steam box (`steamPanel("f")`): a store link or app id, Find art on Steam (the helper's Steam pictures, else
 * Steam's usual files tried one by one), then Use all of these or a job per picture.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SteamBox(c: Ctx) {
    val f = AddForm
    val ctx = LocalContext.current
    Field(c, "steam", "Steam link or app ID", "", hint = "https://store.steampowered.com/app/1687950/")
    EBtn("Find art on Steam", Kind.Plain) {
        val id = Add.steamId(f.d.typed("steam", ""))
        val app = id?.toLongOrNull()
        if (id == null || app == null) {
            f.steamMsg = Add.STEAM_BAD
            return@EBtn
        }
        f.steamMsg = Add.STEAM_ASK
        f.steamPics = emptyList()
        val n = ++f.steamAsked
        val lib = c.lib
        f.scope.launch {
            val cc = Art.cc(lib, java.util.TimeZone.getDefault().id, java.util.Locale.getDefault().country)
            var pics = Add.steamPics(ArtNet.stores("Steam app $id", app, cc, Art.psCC(lib, cc), false, listOf("st")))
            if (pics.isEmpty() && n == f.steamAsked) pics = steamGuess(ctx.applicationContext, id)
            // an older lookup's answer (the link changed, or the game was added meanwhile) is dropped
            if (n != f.steamAsked) return@launch
            f.steamFor = id
            f.steamPics = pics
            f.steamMsg = if (pics.isEmpty()) Add.steamNone(id) else Add.steamFound(pics.size)
            if (pics.isNotEmpty()) f.d = f.d.set("steamId", JsonPrimitive(id))
        }
    }
    if (f.steamMsg.isNotEmpty()) Note(f.steamMsg)
    val pics = f.steamPics
    if (pics.isEmpty()) return
    EBtn("Use all of these", Kind.Go) {
        val all = Add.useAll(pics)
        f.d = f.d.setAll(all.entries.fold(emptyMap()) { m, (job, u) -> m + Add.steamPick(job, u, f.steamFor) })
        f.steamMsg = "Cover, backdrop and logo set."
        Sounds.play(Sfx.Add)
    }
    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
        items(pics, key = { it.u }) { p ->
            Column(Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(10.dp)).background(Pn.card)) {
                    AsyncImage(model = picUrl(p.th), contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
                BasicText(p.k + (if (p.w > 0) " · ${p.w}×${p.h} ${Art.tier(p.w, p.h)}".trimEnd() else ""), style = Type.note.copy(fontSize = 11.sp, lineHeight = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((job, label) in listOf("cover" to "Cover", "art" to "Logo", "hero" to "Backdrop")) {
                        Box(
                            Modifier.sizeIn(minHeight = 40.dp).background(Pn.card, Pn.pill).border(1.dp, Pn.line2, Pn.pill)
                                .clickable(role = Role.Button) {
                                    Sounds.play(Sfx.Nudge)
                                    f.d = f.d.setAll(Add.steamPick(job, p.u, f.steamFor))
                                    f.steamMsg = Add.steamSaid(job)
                                }.padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) { BasicText(label, style = Type.label.copy(color = Pn.ice), maxLines = 1, softWrap = false) }
                    }
                }
            }
        }
    }
}

/** Steam's usual files for [id], each on the first of the two hosts that has it (its real size from the picture). */
private suspend fun steamGuess(ctx: android.content.Context, id: String): List<Art.Pic> = coroutineScope {
    val loader = SingletonImageLoader.get(ctx)
    Add.STEAM_FILES.map { (file, label) ->
        async {
            for (host in Add.STEAM_HOSTS) {
                val p = Add.guess(id, host, file, label)
                // only its size is wanted: a 4K hero isn't kept decoded in memory (the tiles load their own thumbnail)
                val r = loader.execute(ImageRequest.Builder(ctx).data(p.u).memoryCachePolicy(CachePolicy.DISABLED).build())
                if (r is SuccessResult) return@async p.copy(w = r.image.width, h = r.image.height)
            }
            null
        }
    }.awaitAll().filterNotNull()
}

/**
 * The preview (`#aw-prev`): the picture you'll add (the cover link, else the upload, else the backdrop you picked, else the search's screenshot)
 * filling a 16:11 card that fades to near-black at its foot, the title and why you want it over it, and the date. With
 * nothing yet, a dashed card says where it'll show. A picture that won't load leaves the card's own ground (M7).
 */
@Composable
private fun Preview(d: Edit.Draft, calm: Boolean, modifier: Modifier) {
    val title = Add.title(d)
    val year = Edit.today(LocalNow.current(), ZoneId.systemDefault()).year
    // the cover, else the backdrop you picked, else the search's screenshot
    val pic = Add.colourSrc(d)
    val shape = RoundedCornerShape(26.dp)
    Box(
        modifier.aspectRatio(16f / 11f).shadow(24.dp, shape, ambientColor = Color.Transparent, spotColor = Pn.shade).clip(shape).background(Pn.card)
            .semantics { contentDescription = "Game preview" },
    ) {
        if (title.isEmpty() && pic.isEmpty()) {
            Column(
                Modifier.fillMaxSize().dashed(26.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PnIcon("ui:pad", Pn.mute, 34.dp, null)
                BasicText("Your game will show up here", style = Type.note)
            }
            return@Box
        }
        if (pic.isNotEmpty()) {
            var shown by remember(pic) { mutableStateOf(false) }
            val a by animateFloatAsState(if (shown || calm) 1f else 0f, if (calm) tween(0) else tween(400), label = "prev")
            AsyncImage(
                model = picUrl(pic), contentDescription = null, contentScale = ContentScale.Crop,
                onSuccess = { shown = true },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = a },
            )
        }
        val foot = Color(Web.ADD_FOOT)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to foot.copy(alpha = 0f), 1f to foot)))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 20.dp)) {
            BasicText(
                title.ifEmpty { "Untitled" },
                style = Type.sheetTitle.copy(fontSize = 24.sp, lineHeight = 28.sp, color = Pn.white, shadow = Shadow(Pn.shade.copy(alpha = .6f), blurRadius = 14f)),
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp),
            )
            val why = d.typed("desc", "").trim().ifEmpty { "Add a one-line reason you want it." }
            val date = d.str("date")
            BasicText(
                why + (if (date.isNotEmpty()) "\n\nOut " + shortDay(date, year) else ""),
                style = Type.note.copy(fontSize = 13.sp, lineHeight = 19.sp, color = Pn.white.copy(alpha = .86f)),
                maxLines = 5, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** `shortDate`: "13 Sep", with a two-digit year when it isn't this one ("13 Sep 26"). */
private fun shortDay(s: String, thisYear: Int): String {
    val d = runCatching { LocalDate.parse(s.take(10)) }.getOrNull() ?: return s
    val y = if (d.year != thisYear) " " + (d.year % 100).toString().padStart(2, '0') else ""
    return "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}$y"
}
