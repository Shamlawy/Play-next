package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.kit.Handed
import io.github.shamlawy.playnext.kit.Shared
import io.github.shamlawy.playnext.kit.SharedName
import io.github.shamlawy.playnext.net.Net
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okio.Buffer

/**
 * The game in something shared or dropped into the app (`shOpen`, index.html 22546;
 * android/parity/4-map/2-discover-share-camera-db.md §9, §10): the name its address or its words give, checked against
 * RAWG at .6 or more, else the link's own page asked what it's called ([LinkName], Android's addition).
 */
object HandOver {
    sealed interface Result {
        /** The game, for the preview deck. */
        class Found(val x: Suggestion) : Result

        /** Up to three games a picture could be, the likeliest first ([StillPicture]). */
        class Some(val l: List<Suggestion>) : Result

        /** A name, but no game RAWG knows: Add's search can still find it. */
        data class Unsure(val name: String) : Result

        /** No name in it at all. */
        data object Nameless : Result

        /** RAWG (or the link's page) couldn't be reached; [name] when there was one. */
        data class Offline(val name: String?) : Result
    }

    /** A shared paragraph isn't a game's name. */
    private const val LONGEST = 120

    /** Nobody waits longer than this for a preview, however many places are asked. */
    private const val MOST_MS = 25_000L
    private val CUT = Regex("\\s+[-–—|]\\s+|\\s*[(\\[|]")

    /** The names worth asking RAWG: the whole one, then its start up to a dash, a bar or a bracket ("X - All bosses [4K]"). */
    internal fun tries(name: String): List<String> =
        listOf(name, name.split(CUT, limit = 2).first().trim()).filter { it.length in 2..LONGEST }.distinct()

    /**
     * [pageFirst]: a dropped link's words are what the page wrote on it ("Buy now"), so the page's own title goes
     * first; a share's are the page's title already. Never throws.
     */
    suspend fun find(h: Handed, key: String, pageFirst: Boolean): Result {
        // RAWG didn't answer: asking it again would only make you wait longer
        var off = false
        var pageOff = false
        var named: Shared? = null
        val asked = HashSet<String>()
        suspend fun hit(s: Shared?): Suggestion? {
            if (s == null) return null
            val names = tries(s.name)
            val first = names.firstOrNull() ?: return null
            // the first name found is the one shown when nothing matches; a Steam id found later still counts
            named = named?.let { n -> if (n.steam == 0) n.copy(steam = s.steam) else n } ?: s.copy(name = first)
            if (key.isEmpty()) return null
            for (n in names) {
                if (off || !asked.add(n)) continue
                val r = Suggest.lim(10_000) { Suggest.resolve(Suggestion(n, "", "", "", "", Suggestion.Who.Share), key)?.let { o -> Similar.pick(o, "") } }
                if (r.failed) off = true
                r.v?.let { p -> return card(p, s.steam) }
            }
            return null
        }
        // the address names it (a Steam, RAWG or eShop page): nothing beats that
        val byAddress = SharedName.address(h.all)
        suspend fun words() = hit(if (byAddress != null) SharedName.words(h.title, h.text, byAddress.steam) else SharedName.of(h.title, h.text))
        suspend fun page(): Suggestion? {
            val l = h.link ?: return null
            // Steam's address has said all its page would
            if (off || byAddress != null && byAddress.steam > 0) return null
            val r = Suggest.lim(12_000) { LinkName.find(l) }
            if (r.failed) pageOff = true
            return hit(r.v)
        }
        val x = withTimeoutOrNull(MOST_MS) { hit(byAddress) ?: if (pageFirst) page() ?: words() else words() ?: page() }
        if (x != null) return Result.Found(x)
        val n = named
        return when {
            off || pageOff -> Result.Offline(n?.name)
            n == null -> Result.Nameless
            // RAWG doesn't know it, but Steam does: its preview has Steam's pictures
            n.steam > 0 && key.isNotEmpty() -> Result.Found(Suggestion(n.name, "", capsule(n.steam), header(n.steam), "", Suggestion.Who.Share, st = n.steam.toLong()))
            else -> Result.Unsure(n.name)
        }
    }

    private const val STEAM = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/"
    private fun capsule(id: Int) = "$STEAM$id/capsule_616x353.jpg"
    private fun header(id: Int) = "$STEAM$id/header.jpg"

    /** `sgFromRawg(h, {st, who: "share", why: "", img})`: Steam's capsule when the link was Steam's, else RAWG's picture. */
    private fun card(p: Similar.Pick, st: Int): Suggestion {
        val c = Similar.card(p)
        return Suggestion(c.name, "", if (st > 0) capsule(st) else c.img, if (st > 0) c.img.ifEmpty { header(st) } else "", c.meta, Suggestion.Who.Share, st = st.toLong(), tags = c.tags, rawg = c.rawg)
    }
}

/**
 * What a bare link is called (Android's addition; the web can't read other sites): YouTube's and Steam's own small
 * answers, else the page's title. One GET, the first 64 KB, nothing kept. The title goes through [SharedName], which
 * cuts the store's and the trailer's words.
 */
object LinkName {
    private const val HEAD = 64L * 1024
    private const val STEAM_MOST = 512L * 1024
    private val steamId = Regex("^/(?:app|a|agecheck/app)/(\\d+)")
    private val title = Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val og = Regex("<meta[^>]+property=[\"']og:title[\"'][^>]*content=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private val entity = Regex("&(#x[0-9a-f]+|#\\d+|\\w+);", RegexOption.IGNORE_CASE)
    private val named = mapOf("amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ", "trade" to "", "reg" to "", "copy" to "", "ndash" to "–", "mdash" to "—", "rsquo" to "’", "lsquo" to "‘")
    private val ip = Regex("^[\\d.]+$")

    /** The first [most] bytes of a page and its type; empty for a refusal. A test hands in its own. */
    private val realGet: suspend (String, Long) -> Pair<String, String> = { url, most ->
        // some stores turn away a client that names no browser
        Net.call(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 16) Mobile").header("Accept-Language", "en").build()) { r ->
            if (!r.isSuccessful) "" to ""
            else {
                val type = r.body.contentType()
                val b = Buffer()
                val src = r.body.source()
                while (b.size < most) if (src.read(b, most - b.size) < 0) break
                type?.let { "${it.type}/${it.subtype}" }.orEmpty() to b.readString(type?.charset() ?: Charsets.UTF_8)
            }
        }
    }
    @Volatile internal var get = realGet

    /** A public web address, always over https; null for anything else (a name on your own network, a bare number). */
    internal fun web(link: String): HttpUrl? {
        val u = link.trim().toHttpUrlOrNull() ?: return null
        if ('.' !in u.host || ':' in u.host || ip.matches(u.host) || u.host.endsWith(".local")) return null
        return if (u.isHttps) u else u.newBuilder().scheme("https").port(443).build()
    }

    private fun on(u: HttpUrl, vararg hosts: String) = hosts.any { u.host == it || u.host.endsWith(".$it") }

    /** The game's name (and Steam id) behind [link]; null when its page doesn't say. Throws when it can't be reached. */
    suspend fun find(link: String): Shared? {
        val u = web(link) ?: return null
        if (on(u, "youtube.com", "youtu.be")) {
            val ask = "https://www.youtube.com/oembed".toHttpUrl().newBuilder().addQueryParameter("url", u.toString()).addQueryParameter("format", "json").build()
            return SharedName.of(text(get(ask.toString(), HEAD).second, "title"), null)
        }
        if (on(u, "store.steampowered.com", "s.team")) {
            val id = steamId.find(u.encodedPath)?.groupValues?.get(1)?.toIntOrNull()
            if (id != null) {
                val o = json(get("https://store.steampowered.com/api/appdetails?appids=$id&filters=basic", STEAM_MOST).second)
                val name = ((o?.get("$id") as? JsonObject)?.get("data") as? JsonObject)?.get("name")?.let(Backup::str).orEmpty()
                return if (name.isEmpty()) null else Shared(plain(name), id)
            }
        }
        val (type, body) = get(u.toString(), HEAD)
        if (!type.startsWith("text/html") && !type.startsWith("application/xhtml")) return null
        val t = (title.find(body) ?: og.find(body))?.groupValues?.get(1) ?: return null
        return SharedName.of(plain(t), null)
    }

    private fun json(s: String) = runCatching { Json.parseToJsonElement(s) as? JsonObject }.getOrNull()
    private fun text(s: String, k: String) = json(s)?.get(k)?.let(Backup::str)

    /** HTML's codes as letters, and no trademark signs. */
    internal fun plain(t: String): String = t.replace(entity) { m ->
        val c = m.groupValues[1].lowercase()
        val code = if (c.startsWith("#x")) c.drop(2).toIntOrNull(16) else if (c.startsWith("#")) c.drop(1).toIntOrNull() else null
        if (code != null) (if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else "") else named[c] ?: m.value
    }.replace(Regex("[\\u2122\\u00AE\\u00A9]"), "").replace(Regex("\\s+"), " ").trim()

    internal fun forget() { get = realGet }
}
