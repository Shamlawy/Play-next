package io.github.shamlawy.playnext.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.shamlawy.playnext.Store
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId

/**
 * Nexi's daily gathering ([Discover], `dcRun` / `dcPaint`): whose games it starts from, how the picks are weighed and
 * put together, when it looks again, what's kept on the phone and what the card says. The helper and RAWG answer here.
 * Made-up games.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class DiscoverTest {
    private val t0 = Instant.parse("2026-12-22T08:00:00Z").toEpochMilli()
    private var now = t0
    private val utc = ZoneId.of("UTC")
    private val lib = lib()

    private fun lib(extra: String = "") = Library(Json.parseToJsonElement(LIB.replace("{\"games\":", "{$extra\"games\":")).jsonObject)

    @Suppress("UNCHECKED_CAST")
    private val state = Games::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(Games) as MutableStateFlow<Games.State>
    private lateinit var dir: File

    /** What was asked, "ai <title>" and "steam <id>". */
    private val asked = mutableListOf<String>()

    @Before fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        forget()
        dir = Files.createTempDirectory("kept").toFile()
        Kept.dir = dir
        state.value = Games.State.Ready(lib, t0)
        Similar.ask = { b ->
            val title = Backup.str(Json.parseToJsonElement(b).jsonObject["title"])
            asked += "ai $title"
            when (title) {
                "Moonwell" -> """{"games":[{"name":"Velvet Lantern","why":"Same moody maps"},{"name":"Paper Atlas","why":"Slow and kind"},{"name":"Glass Road","why":"you have it"}]}"""
                "Pocket Comet" -> """{"games":[{"name":"Paper Atlas","why":"Puzzles too"}]}"""
                else -> """{"games":[]}"""
            }
        }
        Similar.post = { b ->
            val id = Backup.str(Json.parseToJsonElement(b).jsonObject["more"])
            asked += "steam $id"
            """{"ok":true,"more":{"games":[{"id":500001,"name":"Velvet Lantern","tags":["Souls-like"],"desc":"A lamp."},{"id":500002,"name":"Northbound","tags":["Survival"],"desc":"Snow."}]}}"""
        }
        Similar.rawgGet = { url ->
            val q = url.toHttpUrl().queryParameter("search")
            200 to """{"results":[{"id":${q.hashCode() and 0xffff},"name":"$q","released":"2025-03-04","background_image":"https://media.rawg.io/media/games/$q.jpg","slug":"x","ratings":[1,2,3],
                "genres":[{"id":1,"name":"Adventure"}],"tags":[{"name":"Atmospheric","language":"eng"},{"name":"Атмосфера","language":"rus"}],"platforms":[{"platform":{"id":4,"name":"PC"}}]}]}"""
        }
    }

    @After fun tearDown() {
        forget()
        state.value = Games.State.Starting
        dir.deleteRecursively()
    }

    private fun forget() { Discover.forget(); Kept.forget(); Similar.forget(); Suggest.forget() }

    private fun gather(force: Boolean = false) = runBlocking { Discover.gather(force, "ae", "k1", { now }, utc) }
    private fun picks(): List<Suggestion> = Discover.read(Kept.read("discover")?.get("l"))

    private fun pick(name: String, why: String = "why", rawg: JsonObject? = null) = Suggestion(name, why, "", "", "", Suggestion.Who.Nexi, rawg = rawg)

    // ---- the rules ----

    @Test fun itStartsFromYourBestThenWhatYouPlay() {
        // ranked: c; playing: a and p, never the competitive one, nor a game twice
        assertEquals(listOf("c", "a", "p"), Discover.seeds(lib, Rank(lib, t0, utc)).map { it.id })
    }

    @Test fun aGameTwoOfYoursLeadToWeighsBoth() {
        val pot = Discover.Pot(lib)
        pot.put(pick("Velvet Lantern", "Same moody maps"), "Moonwell", Discover.nexi(0))
        pot.put(pick("Paper Atlas", "Slow and kind"), "Moonwell", Discover.nexi(1))
        val rec = Json.parseToJsonElement("""{"id":9,"name":"Paper Atlas"}""").jsonObject
        pot.put(pick("PAPER ATLAS", "Puzzles too", rec), "Pocket Comet", Discover.steam(0))
        pot.put(pick("Paper Atlas"), "Pocket Comet", Discover.steam(7))
        pot.put(pick("Glass Road"), "Moonwell", 9.0)
        val l = pot.top()
        assertEquals("the heavier one first; a game you have never goes in", listOf("Paper Atlas", "Velvet Lantern"), l.map { it.name })
        assertEquals(1.92 + 1.4 + .7, l[0].sc, 1e-9)
        assertEquals("Fits Moonwell and Pocket Comet · Slow and kind", l[0].why)
        assertEquals("each of your games once", listOf("Moonwell", "Pocket Comet"), l[0].from)
        assertEquals("RAWG's record is taken from whoever had it", "9", Backup.str(l[0].rawg!!["id"]))
        assertEquals("one of yours: its own why", "Same moody maps", l[1].why)
    }

    @Test fun notForMeNeverGoesInAndTwentyFourAtMost() {
        val pot = Discover.Pot(lib, nope = { it == "Game 3" })
        for (n in 0 until 40) pot.put(pick("Game $n"), "Moonwell", 1.0 + n)
        val l = pot.top()
        assertEquals(24, l.size)
        assertEquals("Game 39", l.first().name)
        assertTrue(Discover.Pot(lib("\"simNo\":{\"velvetlantern\":1},")).also { it.put(pick("Velvet Lantern"), "Moonwell", 1.0) }.top().isEmpty())
    }

    @Test fun theCardsWords() {
        val two = Discover.deal(lib, listOf(pick("Velvet Lantern"), pick("Glass Road"), pick("Northbound"))) { null }!!
        assertEquals("yours is left out", "2 games picked for you", Discover.title(two))
        assertEquals("Swipe right to add, left to skip.", Discover.line(two))
        val one = Discover.deal(lib, listOf(Suggestion("Northbound", "", "", "", "", Suggestion.Who.Steam, from = listOf("Moonwell", "Pocket Comet", "Tin Crown")))) { null }!!
        assertEquals("1 game picked for you", Discover.title(one))
        assertEquals("From Moonwell and Pocket Comet. Swipe right to add, left to skip.", Discover.line(one))
        assertNull("all decided: no card", Discover.deal(lib, listOf(pick("Glass Road"))) { null })
    }

    @Test fun aPickIsKeptWholeAsTheWebKeepsIt() {
        val x = Suggestion("Northbound", "Fits a and b · c", "https://i", "https://h", "Survival", Suggestion.Who.Steam, 500002, listOf("Survival"), "Snow.",
            Json.parseToJsonElement("""{"id":3}""").jsonObject, 2.1, listOf("Moonwell", "Pocket Comet"))
        val o = Discover.json(x)
        assertEquals("steam", Backup.str(o["who"]))
        val y = Discover.read(JsonArray(listOf(o, JsonObject(emptyMap())))).single()
        assertEquals(Discover.json(x), Discover.json(y))
        assertEquals(x.who, y.who)
    }

    // ---- the gathering ----

    @Test fun aDaysGathering() {
        gather()
        assertEquals("one after another, Steam only for a game on Steam", listOf("ai Pocket Comet", "ai Moonwell", "steam 7001", "ai Paper Boats"), asked)
        val l = picks()
        assertEquals(listOf("Paper Atlas", "Velvet Lantern", "Northbound"), l.map { it.name })
        assertEquals(2 + 1.92, l[0].sc, 1e-9)
        assertEquals("Nexi's and Steam's for the same game add up", 2 + 1.4, l[1].sc, 1e-9)
        assertEquals("one seed, though two asks named it", "Same moody maps", l[1].why)
        val r = l[0].rawg!!
        assertEquals("only what an add reads is kept", setOf("id", "name", "released", "background_image", "genres", "tags", "platforms"), r.keys)
        assertEquals("English tags", 1, (r["tags"] as JsonArray).size)
        assertEquals("I found 3 games you'd probably love, picked from Pocket Comet and Moonwell. They're on the Add tab.", Discover.news.value)
        assertFalse(Discover.busy.value)

        // later the same day: not again
        now = t0 + 19 * 3_600_000L
        gather()
        assertEquals(4, asked.size)
        // the next day the kept answers do: only the one that came back empty is asked again
        now = t0 + 21 * 3_600_000L
        Discover.said()
        gather()
        assertEquals("ai Paper Boats", asked.drop(4).single())
        assertNull("nothing new, nothing said", Discover.news.value)
    }

    @Test fun theAnswersOutliveTheApp() {
        gather()
        val end = System.currentTimeMillis() + 5_000
        while ((Kept.read(Kept.SIMILAR)?.get("sim") as? JsonObject)?.size != 2 || (Kept.read(Kept.SIMILAR)?.get("st") as? JsonObject)?.size != 1) {
            assertTrue("written in the background", System.currentTimeMillis() < end); Thread.sleep(20)
        }
        val kept = Kept.read(Kept.SIMILAR)!!
        val (ask, post, get) = Triple(Similar.ask, Similar.post, Similar.rawgGet)
        Similar.forget()
        Similar.ask = ask; Similar.post = post; Similar.rawgGet = get
        Similar.restore(kept)
        asked.clear()
        val a = lib.games.first { it.id == "a" }
        assertEquals(listOf("Velvet Lantern", "Paper Atlas"), Similar.found(lib, a, now)!!.l.map { it.name })
        assertEquals("Same moody maps", Similar.found(lib, a, now)!!.l[0].why)
        assertEquals(listOf(500001L, 500002L), Similar.cached(lib, a, now)!!.map { it.id })
        gather(force = true)
        assertEquals("only the empty one", listOf("ai Paper Boats"), asked)
        assertNull("30 days on it's asked anew", Similar.found(lib, a, now + 31 * JsDate.DAY))
        assertNull("Steam's after 14", Similar.cached(lib, a, now + 15 * JsDate.DAY))
    }

    @Test fun offlineSpendsNothing() {
        val (ask, post, get) = Triple(Similar.ask, Similar.post, Similar.rawgGet)
        Similar.ask = { asked += "ai"; throw IOException("no network") }
        Similar.post = { asked += "steam"; throw IOException("no network") }
        Similar.rawgGet = { throw IOException("no network") }
        gather()
        assertEquals(0L, Store.prefs.getLong("dc:at", 0))
        assertTrue(picks().isEmpty())
        val n = asked.size
        now += 60_000
        gather()
        assertEquals("not again within a quarter of an hour", n, asked.size)
        Similar.ask = ask; Similar.post = post; Similar.rawgGet = get
        now += 20 * 60_000
        gather()
        assertEquals("back online: the day's look after all", 3, picks().size)
        assertEquals(now, Store.prefs.getLong("dc:at", 0))
    }

    @Test fun aConnectionLostHalfWayKeepsTheOldPicksAndAsksForTheRestAnHourOn() {
        gather()
        // the next day: your best game's picks come, then the signal goes
        Similar.forget()
        val names = """{"games":[{"name":"Tin Harbour","why":"New"},{"name":"Quiet Orchard","why":"New too"}]}"""
        Similar.ask = { b -> if ("\"title\":\"Pocket Comet\"" in b) names else throw IOException("gone") }
        Similar.post = { throw IOException("gone") }
        Similar.rawgGet = { url -> val q = url.toHttpUrl().queryParameter("search"); if (q == "Tin Harbour") 200 to """{"results":[{"id":77,"name":"$q"}]}""" else throw IOException("gone") }
        now += 21 * 3_600_000L
        gather()
        assertEquals("the old ones stay beside what came", setOf("Paper Atlas", "Velvet Lantern", "Northbound", "Tin Harbour"), picks().map { it.name }.toSet())
        val c = lib.games.first { it.id == "c" }
        assertFalse("half an answer isn't whole", Similar.found(lib, c, now)!!.whole)
        assertNull("nor kept for a month", Similar.found(lib, c, now + 11 * 60_000L))
        assertEquals("nothing of it is written", 0, (Similar.saved()["sim"] as JsonObject).size)
        fun due() = Store.prefs.getLong("dc:at", 0) + 20 * 3_600_000L
        assertEquals("the rest an hour on", now + 3_600_000L, due())
        repeat(2) { now += 61 * 60_000L; gather() }
        assertEquals("three times, then the day counts", now + 20 * 3_600_000L, due())
    }

    @Test fun anotherCodeStartsAnew() {
        gather()
        Discover.drop()
        val end = System.currentTimeMillis() + 5_000
        while (Kept.read("discover") != null) { assertTrue(System.currentTimeMillis() < end); Thread.sleep(10) }
        assertEquals(0L, Store.prefs.getLong("dc:at", 0))
        assertTrue(Discover.first.value)
        asked.clear()
        gather()
        assertEquals("asked for the new games", 4, asked.size)
    }

    @Test fun nothingFoundKeepsTheOldPicks() {
        gather()
        Similar.forget()
        Similar.ask = { """{"games":[]}""" }
        Similar.post = { """{"more":{"games":[]}}""" }
        now += 21 * 3_600_000L
        gather()
        assertEquals(3, picks().size)
    }

    @Test fun switchedOffNothingIsAsked() {
        Discover.pick(ApplicationProvider.getApplicationContext(), true)
        gather(force = true)
        assertTrue(asked.isEmpty())
        Discover.forget()
        assertTrue("until you choose, as the backup says", Discover.off(lib("\"dcOff\":true,")))
        assertFalse(Discover.off(lib))
    }

    // ---- the card follows your games ----

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(10) }
    }

    @Test fun theBackupsPicksUntilThisPhoneHasItsOwn() {
        val web = """"dcPool":[{"name":"Tin Harbour","why":"w","img":"https://i","meta":"","rawg":null,"st":0,"tags":[],"who":"nexi","sc":2,"from":["Moonwell"]}],"""
        state.value = Games.State.Ready(lib(web), t0)
        Discover.follow()
        waitFor("the web's own pick") { Discover.deal.value?.list?.map { it.name } == listOf("Tin Harbour") }
        val card = Discover.deal.value!!.list[0]
        state.value = Games.State.Ready(lib(web), t0 + 1)
        waitFor("the same card when your games are rebuilt") { Discover.deal.value?.list?.single() === card }
        gather()
        waitFor("this phone's own") { Discover.deal.value?.list?.size == 3 }
        Kept.no(Similar.key("Northbound"), now)
        waitFor("not for me: one less") { Discover.deal.value?.list?.map { it.name } == listOf("Paper Atlas", "Velvet Lantern") }
        assertNotNull(Discover.deal.value)
        Discover.pick(ApplicationProvider.getApplicationContext(), true)
        waitFor("off: no card") { Discover.deal.value == null }
    }

    private companion object {
        const val LIB = """{"games":[
            {"id":"a","title":"Moonwell","state":"playing","genres":["Metroidvania"],"stId":7001,"stTags":["Souls-like"]},
            {"id":"b","title":"Glass Road","state":"backlog"},
            {"id":"c","title":"Pocket Comet","state":"played","genres":["Puzzle"]},
            {"id":"k","title":"Arena Nine","state":"playing","comp":true},
            {"id":"p","title":"Paper Boats","state":"playing"}
        ],"played":[{"id":"c","real":7,"t":"2024-02-01"}],"duels":[]}"""
    }
}
