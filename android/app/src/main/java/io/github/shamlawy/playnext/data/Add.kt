package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.gen.Web
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Add (Phase 4 piece 1, android/parity/4-map/1-add.md §3-§7): search the games database, one result into the form
 * (`fill`), the form into a game (`#f-save`), and its seat in the Queue by hype (`seatByHype`). The form is an
 * [Edit.Draft] over a blank game, so Edit's own controls write it; typed boxes sit under "in:" keys as in Edit.
 *
 * Until switch day an added game lives in the practice copy ([Practice.ADDED]) and is gone when the app reopens.
 */
object Add {
    /** One search result (RAWG's list entry). */
    class Hit(val o: JsonObject) {
        val id: JsonElement get() = o["id"] ?: JsonNull
        val name: String get() = Backup.str(o["name"])
        val released: String get() = Backup.str(o["released"])
        val img: String get() = Backup.str(o["background_image"])
        val tba: Boolean get() = Backup.truthy(o["tba"])
        val playtime: Int get() = Backup.num(o["playtime"], 0.0, 0.0, 1e5).toInt()
        val metacritic: Int get() = Backup.num(o["metacritic"], 0.0, 0.0, 100.0).toInt()
        val genres: JsonArray get() = o["genres"] as? JsonArray ?: JsonArray(emptyList())
        val tags: JsonArray get() = o["tags"] as? JsonArray ?: JsonArray(emptyList())
        val platforms: List<String> get() = (o["platforms"] as? JsonArray).orEmpty().mapNotNull { p -> ((p as? JsonObject)?.get("platform") as? JsonObject)?.get("name")?.let(Backup::str)?.ifEmpty { null } }
    }

    /** What a search came back with: the results, or the line to say instead. */
    sealed interface Found {
        data class Hits(val hits: List<Hit>) : Found
        data class Said(val text: String) : Found
    }

    /** X5: Android can't take a typed key, it comes with the backup. */
    const val NO_KEY = "No RAWG key in your backup yet: add it in the web app's Settings, then check for a newer copy."
    const val SEARCHING = "Searching…"
    const val NONE = "Nothing found. Try a shorter title."
    const val HITS = "Tap the plus to add it straight away, or tap the game to check the details first."
    const val OFFLINE = "Couldn't reach RAWG. Check you're online."
    const val NEED_TITLE = "Search and pick a game, or type a title."
    const val GIVE_TITLE = "Give it a title first."
    const val FILLED = "Filled from RAWG. Set your hype and colour, then add."

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * `searchRawg()`: the closest 8 in RAWG's own order (no `search_precise`), one call per press. The message line's
     * words for a missing key, a refusal, nothing found, and no network.
     */
    suspend fun search(key: String, q0: String): Found {
        val q = q0.trim()
        if (key.isEmpty()) return Found.Said(NO_KEY)
        val url = "https://api.rawg.io/api/games".toHttpUrl().newBuilder().addQueryParameter("key", key).addQueryParameter("search", q).addQueryParameter("page_size", "8").build()
        val (code, body) = try {
            ArtNet.get(url.toString())
        } catch (e: IOException) {
            return Found.Said(OFFLINE)
        }
        if (code !in 200..299) return Found.Said("Search failed: " + (if (code == 401) "Key rejected — check it on rawg.io." else "RAWG said $code") + " You can still type a title and fill the form by hand.")
        val hits = ((runCatching { json.parseToJsonElement(body) }.getOrNull() as? JsonObject)?.get("results") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::Hit) }
        return if (hits.isEmpty()) Found.Said(NONE) else Found.Hits(hits)
    }

    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /**
     * A result's small line: the date with its year once ("12 Mar 2024": the web prints the year twice for a past game,
     * a plain bug), RAWG players' hours, the critic score and the first two genres.
     */
    fun smallLine(h: Hit): String {
        val d = runCatching { LocalDate.parse(h.released.take(10)) }.getOrNull()
        val sb = StringBuilder(if (d != null) "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}" else "no date")
        if (h.playtime > 0) sb.append(" · ~").append(h.playtime).append("h")
        if (h.metacritic > 0) sb.append(" · MC ").append(h.metacritic)
        val g = h.genres.mapNotNull { (it as? JsonObject)?.get("name")?.let(Backup::str)?.ifEmpty { null } }.take(2)
        if (g.isNotEmpty()) sb.append(" · ").append(g.joinToString(", "))
        return sb.toString()
    }

    private val GENRES: List<String> by lazy { Web.GENRE_GROUPS.flatMap { it.second } }

    /** `mapGenres`: RAWG's genre names as ours (`GMAP`, then our own list by letters), at most 4. */
    fun mapGenres(arr: JsonArray): String = arr.mapNotNull { x ->
        val n = ((x as? JsonObject)?.get("name")?.let(Backup::str) ?: Backup.str(x)).trim()
        val m = Web.GMAP[n.lowercase()]
        m ?: GENRES.firstOrNull { it.equals(n, ignoreCase = true) } ?: n
    }.filter { it.isNotEmpty() }.take(4).joinToString(", ")

    /** A RAWG platform name as the picker's own ("PlayStation 5" is PS5), else as RAWG wrote it. */
    fun platName(n: String): String {
        val l = n.lowercase()
        val ps = l.replaceFirst("playstation ", "ps")
        return Web.PLATS.firstOrNull { it.lowercase() == l || it.lowercase() == ps } ?: n
    }

    /** The form Add starts with (`form`): confirmed, hype 7, the first colour, coming. Every add starts from it again. */
    fun blank(): Edit.Draft = Edit.Draft(
        JsonObject(mapOf(
            "status" to JsonPrimitive("confirmed"), "hype" to JsonPrimitive(7), "colour" to JsonPrimitive(Edit.hex(Web.PALETTE[0])),
            "state" to JsonPrimitive("upcoming"), "platforms" to JsonPrimitive(""), "critic" to JsonPrimitive(0),
        )),
        null,
    )

    /** The game the form's controls read (Edit's [io.github.shamlawy.playnext.ui] parts need one): nothing in it yet. */
    val NONE_YET = Game(JsonObject(mapOf("id" to JsonPrimitive(""), "title" to JsonPrimitive(""))))

    /** The form's pictures are [h]'s own: the same result tapped again, or pictures looked up under its name. */
    private fun sameGame(h: Hit, d: Edit.Draft): Boolean {
        val rawg = d["rawgId"]?.takeIf { Backup.truthy(it) }
        return (rawg != null && rawg == h.id) || (d.str(PIC_FOR).isNotEmpty() && Art.normT(d.str(PIC_FOR)) == Art.normT(h.name))
    }

    /** The form's pictures belong to a game that isn't [h]: the one filled in before, or a title Auto-pick or Browse looked up. */
    fun otherGame(h: Hit, d: Edit.Draft): Boolean = !sameGame(h, d) && (Backup.truthy(d["rawgId"]) || d.str(PIC_FOR).isNotEmpty())

    /**
     * `fill(h)`: one result into the form, and the two message lines (the search's, the form's). The box art stays
     * empty so the real box fills it after the add; RAWG's wide screenshot is the backdrop and the preview meanwhile
     * (owner question 2, b). Hours stay empty (HowLongToBeat fills them). Hype, a colour you picked, why you want it and
     * Competitive are left as they are; pictures (and a Steam link) picked for another game go, this one's own stay.
     */
    fun fill(h: Hit, d: Edit.Draft, now: Long, zone: ZoneId): Triple<Edit.Draft, String, String> {
        val future = h.released.isNotEmpty() && (JsDate.utcMidnight(h.released)?.let { it > now } ?: false)
        val m = linkedMapOf<String, JsonElement?>(
            // "title" keeps the result's own name, so a title you change afterwards is searched by itself (Edit's rule)
            "in:title" to JsonPrimitive(h.name), "title" to JsonPrimitive(h.name),
            "bg" to JsonPrimitive(h.img),
            "about" to JsonPrimitive(""), "rawgOk" to JsonPrimitive(false),
            "date" to JsonPrimitive(h.released),
            "in:hours" to JsonPrimitive(""),
            "platforms" to JsonPrimitive(h.platforms.map(::platName).take(4).joinToString(", ")),
            "critic" to JsonPrimitive(h.metacritic),
            "rawgId" to (h.id.takeIf { Backup.truthy(it) } ?: JsonNull),
            "genres" to JsonPrimitive(Lookup.mergeTags(mapGenres(h.genres), h.tags)),
            "state" to JsonPrimitive(if (future) "upcoming" else "backlog"),
            "status" to JsonPrimitive(if (h.tba) "tba" else if (future) "rumoured" else "confirmed"),
        )
        if (!sameGame(h, d)) { m += mapOf("in:img" to JsonPrimitive(""), "img" to JsonPrimitive("")); for (mark in ArtFill.CLEARED.values) m[mark] = null }
        if (otherGame(h, d)) {
            m += mapOf("hero" to JsonPrimitive(""), "art" to JsonPrimitive(""), "steamId" to JsonPrimitive(""), "in:steam" to JsonPrimitive(""), PIC_FOR to JsonPrimitive(""))
            // the last game's art gave this colour; one you picked by hand stays
            if (!Backup.truthy(d["colourHand"])) m += mapOf("colour" to JsonPrimitive(Edit.hex(Web.PALETTE[0])), "colourOf" to JsonPrimitive(""))
        }
        val yr = runCatching { LocalDate.parse(h.released.take(10)).year }.getOrNull()
        val thisYear = Edit.today(now, zone).year
        val say = if (yr != null && yr < thisYear) {
            "Filled from “${h.name}”, released $yr. If you're waiting on a newer game with a similar name, RAWG doesn't have it yet — clear the date and certainty before you add."
        } else "Filled from “${h.name}”."
        return Triple(d.setAll(m), say, FILLED)
    }

    // ---- the pictures while adding (piece 2, 1-add §9) ----

    /** The title the pictures in the form were looked up for (the form's own note, never saved). */
    private const val PIC_FOR = "picFor"

    const val PICKED = "Picked."
    const val ART_NOTE = "Auto-pick fills the cover, backdrop and logo with the sharpest it finds. Browse and choose shows every picture with its size, so you can pick each one yourself."

    /** The form's picture for a job ("cover", "hero", "art"), "" for none: a typed cover link beats an upload, as at the add. */
    fun pic(d: Edit.Draft, role: String): String = when (role) {
        "cover" -> d.typed("img", "").trim().ifEmpty { d.str("img") }
        else -> d.str(role)
    }

    /**
     * One picture picked for [title] into the form ("" takes it out again, and the fill after the add leaves that place
     * empty: [ArtFill.CLEARED]); a cover sits in the link box, so emptying the box takes it out too.
     */
    fun put(role: String, u: String, title: String): Map<String, JsonElement?> {
        val k = if (role == "cover") "img" else role
        val pic = if (role == "cover") mapOf("in:img" to JsonPrimitive(u), "img" to JsonPrimitive("")) else mapOf(role to JsonPrimitive(u))
        return pic + mapOf(PIC_FOR to JsonPrimitive(title), ArtFill.CLEARED.getValue(k) to if (u.isEmpty()) JsonPrimitive(true) else null)
    }

    /** Auto-pick's pictures into the form: each job it filled, the others left as they are. */
    fun putTop(t: Art.Top, title: String): Map<String, JsonElement?> =
        listOf("cover" to t.cover, "hero" to t.hero, "art" to t.art).filter { it.second.isNotEmpty() }.fold(emptyMap()) { m, (role, u) -> m + put(role, u, title) }

    /** The picture the game's colour is read from while adding: the cover, else the backdrop you picked, else the search's screenshot. */
    fun colourSrc(d: Edit.Draft): String = pic(d, "cover").ifEmpty { d.str("hero") }.ifEmpty { d.str("bg") }

    /** The title the form will add (the Title box, trimmed). */
    fun title(d: Edit.Draft): String = d.typed("title", "").trim()

    /** `uid()`: 7 of [a-z0-9], never one a game already has. */
    fun uid(taken: Set<String>, rnd: Random = Random.Default): String {
        val abc = "abcdefghijklmnopqrstuvwxyz0123456789"
        while (true) {
            val id = String(CharArray(7) { abc[rnd.nextInt(abc.length)] })
            if (id !in taken) return id
        }
    }

    private fun hype(g: Game): Double = Backup.num(g["hype"], 0.0, -1e9, 1e9)
    private fun ord(g: Game): Double = Backup.num(g["ord"], 0.0, -1e15, 1e15)

    /**
     * `seatByHype`: the new game's place counts every other game with at least its hype (played and dropped too, so a
     * tie lands below), and every other game is renumbered round it in its current order. Each game's new `ord`.
     */
    fun seat(games: List<Game>, id: String, hype: Double): Map<String, Int> {
        val others = games.filter { it.id != id }
        val above = others.count { hype(it) >= hype }
        val out = LinkedHashMap<String, Int>()
        // a stable sort, like the web's (ties keep the list's order)
        others.sortedBy { ord(it) }.forEachIndexed { i, x -> out[x.id] = if (i < above) i + 1 else i + 2 }
        out[id] = above + 1
        return out
    }

    /**
     * `#f-save`'s game, every field as the backup writes it. The added date is the phone's own (the web's UTC date reads
     * "yesterday" for a 1 AM add in the UAE: a plain bug). Competitive has no hours.
     */
    fun build(d: Edit.Draft, id: String, now: Long, zone: ZoneId): JsonObject {
        val comp = Backup.truthy(d["comp"])
        val hours = d.typed("hours", "").trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val state = d.str("state").ifEmpty { "upcoming" }
        val m = linkedMapOf<String, JsonElement>(
            "id" to JsonPrimitive(id),
            "added" to JsonPrimitive(JsDate.todayLocal(now, zone)),
            "title" to JsonPrimitive(title(d)),
            "desc" to JsonPrimitive(d.typed("desc", "").trim()),
            "img" to JsonPrimitive(d.typed("img", "").trim().ifEmpty { d.str("img") }),
            "colour" to JsonPrimitive(d.str("colour").ifEmpty { Edit.hex(Web.PALETTE[0]) }),
            "colourHand" to JsonPrimitive(Backup.truthy(d["colourHand"])),
            "colourOf" to JsonPrimitive(d.str("colourOf")),
            "date" to JsonPrimitive(d.str("date")),
            "hours" to Backup.jsNumber(if (comp) 0.0 else hours),
            "status" to JsonPrimitive(d.str("status").ifEmpty { "confirmed" }),
            "hype" to (d["hype"] ?: JsonPrimitive(7)),
            "ord" to JsonPrimitive(0),
            "state" to JsonPrimitive(state),
            "platforms" to JsonPrimitive(d.str("platforms")),
            "learn" to JsonPrimitive(""), "tips" to JsonPrimitive(""),
            "critic" to Backup.jsNumber(Backup.num(d["critic"], 0.0, 0.0, 100.0)),
            "rawgId" to (d["rawgId"]?.takeIf { Backup.truthy(it) } ?: JsonNull),
            "rawgOk" to JsonPrimitive(false),
            "genres" to JsonPrimitive(d.str("genres")),
            "art" to JsonPrimitive(d.str("art")),
            "hero" to JsonPrimitive(d.str("hero")),
            "bg" to JsonPrimitive(d.str("bg")),
            "about" to JsonPrimitive(""),
            "steamId" to JsonPrimitive(d.str("steamId")),
            "mine" to JsonObject(emptyMap()),
            "comp" to JsonPrimitive(comp),
        )
        // a picture taken out of the form: the fill after the add leaves its place empty
        for ((k, mark) in ArtFill.CLEARED) if (Backup.truthy(d[mark]) && Backup.str(m[k]).isEmpty()) m[mark] = JsonPrimitive(true)
        // "Playing now" starts its clock (the v218 hook on `syncPlayed`)
        if (state == "playing") m["plAt"] = JsonPrimitive(now)
        // typed hours are yours (the web's `#f-save` capture hook), so HowLongToBeat never takes them over
        if (!comp && hours > 0) m["hrsSrc"] = JsonPrimitive("me")
        return JsonObject(m)
    }

    /** One add: the practice keys' new values (the game, its seat, a played record) and the game as added. */
    class Added(val edits: Map<String, JsonElement>, val game: Game)

    /** `#f-save.onclick` into the practice copy: [d]'s game added last, seated by hype; "Played it" gets its record. [more] can fill in fields the form doesn't have (a suggestion's Steam tags and story). */
    fun add(lib: Library, d: Edit.Draft, now: Long, zone: ZoneId, cur: (String) -> JsonElement?, rnd: Random = Random.Default, more: (JsonObject) -> JsonObject = { it }): Added? {
        if (title(d).isEmpty()) return null
        // an add the rebuilt copy doesn't hold yet (two adds in a row: [Games.change] rebuilds off Main) is seated too,
        // with its later changes, so no two games share a place
        val gone = (cur(Practice.GONE) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.content }.toSet()
        val edits = cur(Practice.GAMES) as? JsonObject
        val have = lib.games.map { it.id }.toSet()
        val pending = (cur(Practice.ADDED) as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val gid = Backup.str(o["id"])
            if (gid in have || gid in gone) null else Game(JsonObject(o + ((edits?.get(gid) as? JsonObject) ?: emptyMap())))
        }
        // and the places a pending add moved (its renumbering isn't in [lib] yet either); laying a change twice is harmless
        val all = lib.games.map { g -> (edits?.get(g.id) as? JsonObject)?.let { Game(JsonObject(g.o + it)) } ?: g } + pending
        // never an id a deleted game, a played record or an add still has: the practice copy would hide or mix them
        val taken = have + pending.map { it.id } + gone + ((cur(Practice.RECS) as? JsonObject)?.keys ?: emptySet())
        val id = uid(taken, rnd)
        val made = more(build(d, id, now, zone))
        val seats = seat(all, id, Backup.num(made["hype"], 0.0, -1e9, 1e9))
        val game = JsonObject(made + ("ord" to JsonPrimitive(seats[id] ?: 1)))
        var games = cur(Practice.GAMES)
        for (g in all) {
            val o = seats[g.id] ?: continue
            if ((g["ord"] as? JsonPrimitive)?.doubleOrNull != o.toDouble()) games = Practice.fields(games, g.id, mapOf("ord" to JsonPrimitive(o)))
        }
        val out = linkedMapOf<String, JsonElement>(Practice.ADDED to Practice.added(cur(Practice.ADDED), game))
        if (games != null && games != cur(Practice.GAMES)) out[Practice.GAMES] = games
        if (made.str("state") == "played") {
            out[Practice.RECS] = Practice.record(cur(Practice.RECS), id, JsonObject(mapOf("id" to JsonPrimitive(id), "real" to JsonPrimitive(0), "t" to JsonPrimitive(JsDate.todayLocal(now, zone)))))
        }
        return Added(out, Game(game))
    }

    private fun JsonObject.str(k: String) = Backup.str(this[k])

    // ---- the Steam box (`steamPanel` / `bindSteam`, 1-add §6) ----

    /** `steamId(value)`: a store or community page's app id, or a bare 2-8 digit number; null when it's neither. */
    fun steamId(raw: String): String? {
        val v = raw.trim()
        // at most 10 digits, so it always reads as a number (a longer one isn't a Steam app)
        Regex("store\\.steampowered\\.com/app/(\\d+)|steamcommunity\\.com/app/(\\d+)").find(v)?.let { m -> return m.groupValues[1].ifEmpty { m.groupValues[2] }.takeIf { it.length <= 10 } }
        return v.takeIf { Regex("^\\d{2,8}$").matches(it) }
    }

    const val STEAM_BAD = "That doesn't look like a Steam link. Paste the store page address."
    const val STEAM_ASK = "Checking what Steam has…"
    fun steamNone(id: String) = "Nothing found for app $id. Newer games sometimes hide their art behind an address we can't work out from the link. Open the Steam page in Chrome, long-press the image you want, copy the image address, and paste it into the cover link above."
    fun steamFound(n: Int) = "$n image${if (n == 1) "" else "s"} found. Take them all, or pick one at a time."

    /** The two places Steam keeps a game's pictures (`STEAM_HOSTS`), tried in order. */
    val STEAM_HOSTS = listOf(Web.STEAM_CDN, "https://shared.cloudflare.steamstatic.com/store_item_assets/steam/apps/")

    /** Steam's files to try when the helper found none (`bindSteam`'s guess list): the file and its label. */
    val STEAM_FILES = listOf(
        "library_600x900_2x.jpg" to "Box art", "library_600x900.jpg" to "Box art, smaller", "header.jpg" to "Header",
        "capsule_616x353.jpg" to "Capsule", "library_hero.jpg" to "Hero background", "logo.png" to "Logo — transparent",
    )

    /** A guessed Steam file as a picture (its job read off the file name). */
    fun guess(id: String, host: String, file: String, label: String): Art.Pic {
        val r = if (file.startsWith("logo")) "art" else if (file.startsWith("library_hero")) "hero" else "cover"
        return Art.Pic("st", r, "$host$id/$file", "$host$id/$file", 0, 0, label)
    }

    /** The helper's Steam pictures (`s == "st"`). */
    fun steamPics(a: JsonObject?): List<Art.Pic> = Art.stores(a).filter { it.s == "st" }

    /** "Use all of these": the box art, the hero (else a capsule or header) and the logo the tiles hold. */
    fun useAll(pics: List<Art.Pic>): Map<String, String> {
        fun has(p: Art.Pic, f: String) = p.u.substringBefore('?').substringAfterLast('/').startsWith(f)
        val out = LinkedHashMap<String, String>()
        (pics.firstOrNull { has(it, "library_600x900") } ?: pics.firstOrNull { it.r == "cover" } ?: pics.firstOrNull())?.let { out["cover"] = it.u }
        (pics.firstOrNull { has(it, "library_hero") } ?: pics.firstOrNull { has(it, "capsule") || has(it, "header") } ?: pics.firstOrNull { it.r == "hero" })?.let { out["hero"] = it.u }
        (pics.firstOrNull { has(it, "logo") } ?: pics.firstOrNull { it.r == "art" })?.let { out["art"] = it.u }
        return out
    }

    /** What a Steam pick writes into the form: the picture for its job and the game's Steam id. */
    fun steamPick(job: String, u: String, id: String): Map<String, JsonElement?> = when (job) {
        "cover" -> mapOf("in:img" to JsonPrimitive(u), "img" to JsonPrimitive(""), "steamId" to JsonPrimitive(id))
        "hero" -> mapOf("hero" to JsonPrimitive(u), "steamId" to JsonPrimitive(id))
        else -> mapOf("art" to JsonPrimitive(u), "steamId" to JsonPrimitive(id))
    }

    fun steamSaid(job: String): String = when (job) { "cover" -> "Cover set."; "hero" -> "Backdrop set."; else -> "Logo set." }
}
