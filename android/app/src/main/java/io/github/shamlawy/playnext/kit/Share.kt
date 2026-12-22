package io.github.shamlawy.playnext.kit

import androidx.compose.runtime.Immutable
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLDecoder

/**
 * Sharing out, the web app's `navigator.share` (android/parity/0-map/3-kit.md §4c): words, or a picture a screen drew
 * (the calling card, a wrapped card, your top 5), through Android's share sheet. Backing out of the sheet is fine, as
 * the web ignores its AbortError. The screens that share come with their phases.
 */
object Share {
    fun text(ctx: Context, text: String, title: String? = null) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        if (title != null) send.putExtra(Intent.EXTRA_TITLE, title)
        open(ctx, send, title)
    }

    private val unsafe = Regex("[^\\w.-]")

    /**
     * [bitmap] as a PNG named [name] in the cache, handed out through the app's FileProvider. The PNG is written on the
     * IO threads (a card-sized one takes 100 ms+, frames the 120 Hz screen would drop), the share sheet opens on Main.
     */
    suspend fun image(ctx: Context, bitmap: Bitmap, name: String, title: String? = null) {
        val f = withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // only the newest one is ever waiting to be picked up
            File(dir, name.replace(unsafe, "-").ifEmpty { "play-next.png" }).also { f ->
                f.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", f)
        val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(name, uri)
        if (title != null) send.putExtra(Intent.EXTRA_TITLE, title)
        open(ctx, send, title)
    }

    private fun open(ctx: Context, send: Intent, title: String?) {
        val chooser = Intent.createChooser(send, title)
        if (ctx !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(chooser) }
    }
}

/** A game named in something shared into the app: its name, and its Steam id when the link was a Steam page. */
data class Shared(val name: String, val steam: Int = 0)

/**
 * What was shared or dropped into the app, as it came: a title when it had one, and its words (with any link in them).
 * Cut to [MOST]: it's kept with the screen, and a game's name or a link is never longer.
 */
@Immutable
data class Handed(val title: String, val text: String) {
    /** Its first link. */
    val link: String? get() = LINK.find(all)?.value?.let(::trimmed)

    val all: String get() = listOf(title, text).filter { it.isNotEmpty() }.joinToString(" ")

    companion object {
        const val MOST = 2_000
        private val LINK = Regex("https?://\\S+", RegexOption.IGNORE_CASE)

        /** Without what the sentence put after it; a bracket of its own stays ("/wiki/X_(video_game)"). */
        private fun trimmed(l: String): String {
            var s = l
            while (s.isNotEmpty() && (s.last() in ".,\"'>" || s.last() == ')' && s.count { it == ')' } > s.count { it == '(' })) s = s.dropLast(1)
            return s
        }

        /** Null when there's nothing in it. */
        fun of(title: String?, text: String?): Handed? = Handed(title.orEmpty().trim().take(MOST), text.orEmpty().trim().take(MOST)).takeIf { it.all.isNotEmpty() }
    }
}

/**
 * `shName` (index.html 22511): the game in a shared Steam / PlayStation / Nintendo / Xbox / YouTube / RAWG link or a plain
 * name. A Steam or RAWG link names it by its address; otherwise the words, without links, store and trailer tails and
 * hashtags.
 */
object SharedName {
    private val steam = Regex("store\\.steampowered\\.com/app/(\\d+)(?:/([^/?#\\s]+))?", RegexOption.IGNORE_CASE)
    private val rawg = Regex("rawg\\.io/games/([a-z0-9-]+)", RegexOption.IGNORE_CASE)
    private val eshop = Regex("nintendo\\.com/[^\\s]*/(?:products?|store/products)/([a-z0-9-]+?)(?:-switch(?:-2)?|-\\d{3,})?/?(?:[?#\\s]|$)", RegexOption.IGNORE_CASE)
    private val link = Regex("https?://\\S+")
    private val tail = Regex("\\s*[|–—-]\\s*(PS[45](?: ?[&,/] ?PS[45])? Games?.*|PlayStation.*|Xbox.*|Nintendo.*|Steam.*|YouTube|Official.*|Launch Trailer.*|Trailer.*|Gameplay.*)$", RegexOption.IGNORE_CASE)
    private val trailer = Regex("\\b(official|launch|announce(ment)?|reveal|story|gameplay|game ?play)?\\s*trailer\\b.*$", RegexOption.IGNORE_CASE)
    private val onSteam = Regex("\\bon steam\\b", RegexOption.IGNORE_CASE)
    private val tags = Regex("[#@][\\w-]+")

    // the console a page or a video says it's for ("X for Nintendo Switch 2", "X on PS5"): its number isn't the game's
    private val console = Regex("\\s+(?:for|on) (?:the )?(?:Nintendo Switch|Switch 2|PS[45]|PlayStation ?[45]|Xbox (?:Series|One))\\b.*$", RegexOption.IGNORE_CASE)

    // a store page's own title: "Save 40% on X on Steam", "Buy X | Xbox"
    private val sale = Regex("^\\s*Save \\d+% on (?=.+ on Steam\\s*$)", RegexOption.IGNORE_CASE)
    private val buy = Regex("^\\s*Buy (?=.+\\|\\s*Xbox)", RegexOption.IGNORE_CASE)

    fun of(title: String?, text: String?, url: String? = null): Shared? {
        val all = listOfNotNull(title, text, url).filter { it.isNotEmpty() }.joinToString(" ")
        return address(all) ?: words(title, text, steam.find(all)?.groupValues?.get(1)?.toIntOrNull() ?: 0)
    }

    /** What the words alone name, whatever the link beside them says; [id]: the link's Steam id. */
    fun words(title: String?, text: String?, id: Int = 0): Shared? {
        var t = (title?.takeIf { it.isNotEmpty() } ?: text ?: "").replace(link, " ")
        t = t.replace(sale, "").replace(buy, "")
        t = t.replace(tail, "").replace(trailer, "").replace(onSteam, "").replace(console, "").replace(tags, "").replace(Regex("\\s+"), " ").trim(' ', '|', '-', '–', '—', ':')
        return if (t.isEmpty()) null else Shared(t, id)
    }

    /** The game a store's or RAWG's own address in [all] names; null when none does. */
    fun address(all: String): Shared? {
        val st = steam.find(all)
        if (st != null && st.groupValues[2].isNotEmpty()) {
            // decodeURIComponent: a "+" stays a "+" (URLDecoder would make it a space)
            val slug = runCatching { URLDecoder.decode(st.groupValues[2].replace("+", "%2B"), Charsets.UTF_8) }.getOrDefault(st.groupValues[2])
            // a game with no Latin letters in its name has "_" there: no name, so Steam itself is asked
            slug.replace('_', ' ').trim().takeIf(String::isNotEmpty)?.let { return Shared(it, st.groupValues[1].toIntOrNull() ?: 0) }
        }
        rawg.find(all)?.let { return Shared(it.groupValues[1].replace('-', ' ')) }
        return eshop.find(all)?.let { Shared(it.groupValues[1].replace('-', ' ')) }
    }
}
