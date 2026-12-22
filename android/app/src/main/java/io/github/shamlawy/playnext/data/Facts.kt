package io.github.shamlawy.playnext.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Settings › Games database's Refresh scores, dates and tags (`#s-refresh`, index.html 7127) and Dates that look wrong
 * (`suspectDates`, 8588): what RAWG says about each of your games, only where it's surely that game. Practice changes:
 * they reset when the app reopens. Stricter than the web on numbers: "X" never takes "X 3"'s date and score
 * ([Similar.same]), and [GIVE_UP] refusals in a row end it instead of counting every game as not found.
 */
object Facts {
    private const val GIVE_UP = 5
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var job: Job? = null
    private val _going = MutableStateFlow<Going?>(null)

    /** The look on its way; null when none is. */
    val going: StateFlow<Going?> = _going.asStateFlow()
    private val _said = MutableStateFlow<String?>(null)
    val said: StateFlow<String?> = _said.asStateFlow()

    /** RAWG's game is surely [g]: the web's own rule, and the numbers agree too unless you confirmed the match yourself. */
    fun sure(g: Game, f: Lookup.Found.Game): Boolean = f.sure && (Backup.truthy(asked(g)["rawgOk"]) || Similar.same(g.title, f.name) >= .9)

    /** [g] as RAWG is asked about it: "yes, that's the game" ("rawgOk") only counts for the match you said it about, so not once its id is gone (the web's Clear forgets one and keeps the other). */
    internal fun asked(g: Game): Game = if (Backup.truthy(g["rawgOk"]) && !Backup.truthy(g["rawgId"])) Game(JsonObject(g.o - "rawgOk")) else g

    class Tally(var scores: Int = 0, var dates: Int = 0, var tagged: Int = 0, var missing: Int = 0, var unsure: Int = 0, var stopped: Boolean = false)

    /** What changes on [g] (counted in [t]): its RAWG id, new tags, a backdrop and description it has none of, the critic score, the release date. */
    fun write(g: Game, f: Lookup.Found.Game, t: Tally): Map<String, JsonElement> {
        val out = LinkedHashMap<String, JsonElement>()
        if (Backup.truthy(f.id) && g["rawgId"] != f.id) out["rawgId"] = f.id
        val genres = Backup.str(g["genres"])
        val merged = Lookup.mergeTags(genres.ifEmpty { f.genres }, f.tags)
        if (merged.isNotEmpty() && merged != genres) { out["genres"] = JsonPrimitive(merged); t.tagged++ }
        if (f.bg.isNotEmpty() && Backup.str(g["bg"]).isEmpty()) out["bg"] = JsonPrimitive(f.bg)
        if (f.about.isNotEmpty() && Backup.str(g["about"]).isEmpty()) out["about"] = JsonPrimitive(f.about.take(1500))
        if (f.critic > 0 && f.critic != Backup.num(g["critic"], 0.0, 0.0, 100.0).toInt()) { out["critic"] = JsonPrimitive(f.critic); t.scores++ }
        if (f.released.isNotEmpty() && f.released != g.date) { out["date"] = JsonPrimitive(f.released); t.dates++ }
        // a date makes it confirmed, as in Edit (the web's Refresh left "tba", and the strip and the story skipped it)
        if (f.released.isNotEmpty() && Backup.str(g["status"]) == "tba") out["status"] = JsonPrimitive("confirmed")
        return out
    }

    fun line(t: Tally): String {
        fun s(n: Int, w: String) = "$n $w" + (if (n == 1) "" else "s")
        return (if (t.stopped) "RAWG stopped answering. So far: " else "") + s(t.scores, "score") + ", " + s(t.dates, "date") + " and ${t.tagged} tagged" +
            (if (t.missing > 0) ", ${t.missing} not found" else "") + (if (t.unsure > 0) ", ${t.unsure} left alone (RAWG's match looked wrong)" else "") + "."
    }

    private fun lib(): Library? = (Games.state.value as? Games.State.Ready)?.lib

    fun start() {
        val lib = lib() ?: return
        val key = Games.rawgKey
        if (_going.value != null) return
        if (key.isEmpty()) { _said.value = Add.NO_KEY; return }
        _said.value = null
        _going.value = Going(0, 0, "")
        job = scope.launch {
            val t = Tally()
            val got = LinkedHashMap<String, Pair<Game, Lookup.Found.Game>>()
            try {
                var refused = 0
                for ((i, g0) in lib.games.withIndex()) {
                    val g = asked(g0)
                    _going.value = Going(i + 1, lib.games.size, g.title)
                    if (g.title.isEmpty()) continue
                    when (val r = ArtNet.pull(key, g)) {
                        is Lookup.Found.Err -> if (r.text == ArtNet.NO_MATCH) { t.missing++; refused = 0 } else if (++refused >= GIVE_UP) { t.stopped = true; break } else t.missing++
                        is Lookup.Found.Game -> { refused = 0; if (sure(g, r)) got[g.id] = g to r else t.unsure++ }
                    }
                }
                // the ones it gave up on weren't missing: it couldn't ask
                if (t.stopped) t.missing = maxOf(0, t.missing - (GIVE_UP - 1))
                // all at once, on Main like every practice change, onto each game as it is now
                withContext(Dispatchers.Main) {
                    put(got, t)
                    _said.value = line(t)
                }
            } finally {
                _going.value = null
            }
        }
    }

    private fun put(got: Map<String, Pair<Game, Lookup.Found.Game>>, t: Tally) {
        val lib = lib() ?: return
        var cur = Games.practiced(Practice.GAMES)
        for ((id, a) in got) {
            val (was, f) = a
            val g = Practice.game(lib, id, Games::practiced) ?: continue
            // renamed, or its match cleared or changed, since it was asked: this answer is about another game
            if (g.title != was.title || Backup.str(g["rawgId"]) != Backup.str(was["rawgId"])) continue
            val m = write(g, f, t)
            if (m.isNotEmpty()) cur = Practice.fields(cur, id, m)
        }
        if (cur != null && cur != Games.practiced(Practice.GAMES)) Games.change(mapOf(Practice.GAMES to cur))
    }

    // ---- Dates that look wrong ----

    /** Games you're waiting for whose date has already passed ([today] itself is fine): usually an older game in the series, matched by mistake. */
    fun suspects(lib: Library, today: LocalDate): List<Game> = lib.games.filter { g ->
        (Backup.str(g["state"]).ifEmpty { "upcoming" }) == "upcoming" &&
            JsDate.utcMidnight(g.date)?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() < today } == true
    }

    /** `clearBadDate`: back to TBA, and the wrong match forgotten, a "yes, that's the game" said about it too. On Main. */
    fun clear(ids: List<String>) {
        var cur = Games.practiced(Practice.GAMES)
        for (id in ids) cur = Practice.fields(cur, id, mapOf("date" to JsonPrimitive(""), "status" to JsonPrimitive("tba"), "rawgId" to JsonNull, "rawgOk" to JsonPrimitive(false)))
        if (cur != null) Games.change(mapOf(Practice.GAMES to cur))
    }

    /** Another code, another library: a look on its way ends with nothing written. */
    internal fun drop() { job?.cancel(); _said.value = null }

    internal fun forget() { job?.cancel(); _going.value = null; _said.value = null }
}
