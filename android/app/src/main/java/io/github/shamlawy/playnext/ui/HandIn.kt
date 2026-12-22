package io.github.shamlawy.playnext.ui

import android.content.ClipData
import android.net.Uri
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.HandOver
import io.github.shamlawy.playnext.data.OcrLine
import io.github.shamlawy.playnext.data.StillPicture
import io.github.shamlawy.playnext.kit.Handed
import io.github.shamlawy.playnext.report.Crumbs
import io.github.shamlawy.playnext.report.Reporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Something shared or dropped into the app on its way to the preview deck (Phase 4 piece 6;
 * android/parity/4-map/2-discover-share-camera-db.md §9, §10). It lives here, not in a screen, so a fold or another tab
 * never loses a lookup half-way; the Shell takes [out] and opens it.
 */
@Stable
internal object HandIn {
    /** What came of it; [drop]: it was dropped, so you stay where you are. */
    class Out(val r: HandOver.Result, val drop: Boolean)

    /** A link or words are being dragged over the app. */
    var over by mutableStateOf(false)

    /** The game is being looked up. */
    var busy by mutableStateOf(false)
        private set
    var out by mutableStateOf<Out?>(null)
        private set

    /** What is being looked up, or waits to be shown. */
    var on: Handed? = null
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    /** Looks [h] up; a newer one replaces one still on its way. */
    fun start(h: Handed, key: String, drop: Boolean) {
        job?.cancel()
        on = h
        busy = true
        out = null
        job = scope.launch {
            val r = HandOver.find(h, key, pageFirst = drop)
            busy = false
            out = Out(r, drop)
            // what kind of thing it was and how it went, never its words (reports are public)
            val how = "${if (drop) "drop" else "share"}: ${Drops.kind(h)}, ${word(r)}"
            Crumbs.add(how)
            // how a drop from another app arrives isn't written down anywhere: each kind says so once a day, to the log only
            if (drop) Reporter.report("slow", "Self-test: a $how")
        }
    }

    /**
     * Reads a dropped picture's words on the phone and finds the game they name. [open] reads it; [done] gives back
     * Android's leave to open it, once it's read or can't be.
     */
    fun picture(key: String, open: suspend () -> List<OcrLine>, done: () -> Unit) {
        job?.cancel()
        on = null
        busy = true
        out = null
        job = scope.launch {
            val l = try {
                open()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Crumbs.add("drop: a picture that didn't open (${e.message == "too big"})")
                emptyList()
            } finally {
                done()
            }
            val r = withTimeoutOrNull(25_000) { StillPicture.find(l, (Games.state.value as? Games.State.Ready)?.lib, key.isNotEmpty(), ::boxSearch) } ?: HandOver.Result.Offline(null)
            busy = false
            out = Out(r, true)
            val how = "drop: a picture, ${word(r)}"
            Crumbs.add(how)
            Reporter.report("slow", "Self-test: a $how")
        }
    }

    fun taken() { out = null; on = null }

    private fun word(r: HandOver.Result) = when (r) {
        is HandOver.Result.Found -> "found"
        is HandOver.Result.Some -> "a few to pick from"
        is HandOver.Result.Unsure -> "not sure"
        HandOver.Result.Nameless -> "no name"
        is HandOver.Result.Offline -> "no answer"
    }

    internal fun forget() { job?.cancel(); over = false; busy = false; out = null; on = null }
}

/** Reading a drop: which ones to take and what's in them. */
internal object Drops {
    private val PICTURE = Regex("(?i)^(?:data|blob):|\\.(?:png|jpe?g|webp|gif|avif|bmp)(?:[?#].*)?$")

    /** Whether [link] leads to a page, not just to a picture's file. */
    fun toPage(link: String) = !PICTURE.containsMatchIn(link)

    /** Links, words and pictures. */
    fun takes(types: Collection<String>) = types.any { it.startsWith("text/") || it.startsWith("image/") }

    private val web = Regex("^https?://", RegexOption.IGNORE_CASE)
    private val href = Regex("<a\\b[^>]*href=[\"'](https?://[^\"']+)[\"'][^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val tag = Regex("<[^>]+>")
    private val space = Regex("\\s+")
    private val address = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

    /** One thing in a drop: its words, its page code, its address. */
    class Item(val text: String?, val html: String?, val uri: String?)

    fun items(c: ClipData?): List<Item> = (0 until (c?.itemCount ?: 0)).map { i ->
        val x = c!!.getItemAt(i)
        Item(x.text?.toString(), x.htmlText, x.uri?.toString())
    }

    /** The link (an address, else in the words, else the page code's) with the words beside it as its title. */
    fun handed(l: List<Item>): Handed? {
        val words = l.firstNotNullOfOrNull { it.text?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        val linked = l.firstNotNullOfOrNull { it.html?.let(href::find) }
        val name = linked?.groupValues?.get(2)?.replace(tag, " ")?.replace(space, " ")?.trim().orEmpty()
        // words with a link somewhere inside them are about more than that link: only the words count then
        val own = words.replace(address, " ").replace(space, " ").trim()
        val a = linked.takeIf { own.isEmpty() || own.equals(name, ignoreCase = true) }
        val said = if (a == null || web.containsMatchIn(name)) "" else name
        val link = l.firstNotNullOfOrNull { it.uri?.takeIf(web::containsMatchIn) }
            ?: a?.groupValues?.get(1)?.replace("&amp;", "&")?.takeIf { Handed.of(null, words)?.link == null }
        return Handed.of(said, if (link == null || link in words) words else "$words $link")
    }

    /** The picture itself, when it's one another app lends. */
    fun picture(l: List<Item>): String? = l.firstNotNullOfOrNull { it.uri?.takeIf { u -> u.startsWith("content://") } }

    private val KNOWN = listOf("youtube", "youtu.be", "steam", "playstation", "xbox", "nintendo", "rawg", "google")

    /** The shape of it for a report: words or a link, and which big site; no words of yours, no address. */
    fun kind(h: Handed): String {
        val l = h.link ?: return "words"
        val host = l.substringAfter("//").substringBefore('/').lowercase()
        val where = KNOWN.firstOrNull { it in host } ?: "another site"
        val more = h.title.isNotEmpty() || h.text.replace(l, "").isNotBlank()
        return (if (more) "words and a link" else "a link") + " ($where)"
    }
}

/**
 * The whole app takes a link or words dragged over from another app beside it (Chrome in split screen): [take] gets
 * what was in it. Nothing is added by a drop; the preview it opens asks first.
 */
@Composable
internal fun Modifier.takesDrops(picture: (Uri, () -> Unit) -> Unit, take: (Handed?) -> Unit): Modifier {
    val takeNow by rememberUpdatedState(take)
    val pictureNow by rememberUpdatedState(picture)
    val activity = LocalActivity.current
    val target = remember(activity) {
        object : DragAndDropTarget {
            override fun onEntered(event: DragAndDropEvent) { HandIn.over = true }
            override fun onExited(event: DragAndDropEvent) { HandIn.over = false }
            override fun onEnded(event: DragAndDropEvent) { HandIn.over = false }
            override fun onDrop(event: DragAndDropEvent): Boolean {
                HandIn.over = false
                val e = event.toAndroidDragEvent()
                val l = Drops.items(e.clipData)
                Crumbs.add("dropped ${l.size}: " + event.mimeTypes().sorted().joinToString(" ").take(80))
                val h = Drops.handed(l)
                // a link says more than the picture dragged with it, unless it's only the picture's own address
                val pic = if (h?.link?.let(Drops::toPage) != true && event.mimeTypes().any { it.startsWith("image/") }) Drops.picture(l) else null
                if (pic == null) takeNow(h) else {
                    // Android's leave to open this one picture, asked for before it's read and given back after
                    val leave = runCatching { activity?.requestDragAndDropPermissions(e) }.getOrNull()
                    pictureNow(pic.toUri()) { leave?.release() }
                }
                return true
            }
        }
    }
    return dragAndDropTarget(shouldStartDragAndDrop = { e -> Drops.takes(e.mimeTypes()) }, target = target)
}

/** While something is dragged over the app: a rim in your accent and "Drop to open the game"; while its game is looked up: "Finding the game…". Never touchable. */
@Composable
internal fun BoxScope.HandInVeil(calm: Boolean) {
    val over = HandIn.over
    val busy = HandIn.busy
    val seen = remember { Animatable(0f) }
    LaunchedEffect(over) { if (calm) seen.snapTo(if (over) 1f else 0f) else seen.animateTo(if (over) 1f else 0f, tween(120)) }
    val volt = LocalLook.current.volt
    if (over || seen.value > 0f) Box(Modifier.matchParentSize().graphicsLayer { alpha = seen.value }.border(2.dp, volt))
    if (over || busy) BasicText(
        if (over) "Drop to open the game" else "Finding the game…",
        Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing).padding(top = 14.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .background(Pn.card2, Pn.pill).border(1.dp, volt.copy(alpha = .6f), Pn.pill).padding(horizontal = 18.dp, vertical = 11.dp),
        style = Type.body.copy(color = Pn.white).fixed(), maxLines = 1, softWrap = false,
    )
}
