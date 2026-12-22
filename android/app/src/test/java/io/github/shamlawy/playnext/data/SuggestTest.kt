package io.github.shamlawy.playnext.data

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.shamlawy.playnext.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant
import java.time.ZoneId

/**
 * What a suggestion's card and preview look up and what an add from one writes ([Suggest], [Kept]; `sgResolve`,
 * `gpLoad`, `gpFacts`, `sgAdd`, `sgNope`): only a real match is added, once however often it's tapped, seated at hype 7,
 * with its why, Steam's tags and its story. RAWG and the stores answer here. Made-up games.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class SuggestTest {
    private val now = Instant.parse("2026-11-15T08:00:00Z").toEpochMilli()
    private val utc = ZoneId.of("UTC")
    private val lib = Library(Json.parseToJsonElement(SimilarTest.LIB).jsonObject)
    private var kept: Map<String, JsonElement> = emptyMap()
    private val cur: (String) -> JsonElement? = { kept[it] }
    private val asked = mutableListOf<String>()

    private val tide = """{"id":31,"name":"Tactics of the Tide","released":"2024-05-06","background_image":"https://media.rawg.io/media/games/31.jpg",
        "metacritic":81,"playtime":14,"genres":[{"name":"Strategy"},{"name":"Indie"}],"platforms":[{"platform":{"name":"PC"}},{"platform":{"name":"Nintendo Switch"}}]"""

    @Before fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        clean()
        rawg { path -> when (path) {
            "/api/games" -> """{"results":[{"id":30,"name":"Tactics"},$tide}]}"""
            "/api/games/31" -> """$tide,"description_raw":" A tide that turns every ten turns. "}"""
            else -> """{"results":[]}"""
        } }
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[]}""").jsonObject }
    }

    @After fun clean() {
        Suggest.forget(); Kept.forget(); Similar.forget(); Screenshots.forget()
        kept = emptyMap()
    }

    private fun rawg(f: (String) -> String) {
        Similar.rawgGet = { url -> val u = url.toHttpUrl(); asked += u.encodedPath; 200 to f(u.encodedPath) }
    }

    private fun steam(name: String = "Tactics of the Tide") = Suggestion(
        name, "Steam players who like Moonwell love this · both Souls-like", "https://s/c.jpg", "https://s/h.jpg", "Souls-like, Strategy",
        Suggestion.Who.Steam, st = 500001, tags = listOf("Souls-like", "Strategy", "Singleplayer"), desc = "Steam's line.",
    )

    private suspend fun add(it: Suggestion, key: String = "k1") =
        Suggest.add(it, key, { lib }, { now }, utc, cur) { e -> kept = kept + e }

    // ---- what it looks up ----

    @Test fun onlyACloseNameIsTheGame() = runBlocking {
        assertEquals("31", Backup.str(Suggest.resolve(steam(), "k1")!!["id"]))
        assertNull("nothing on RAWG is close", Suggest.resolve(steam("Paper Atlas"), "k1"))
        assertNull("no key: not asked", Suggest.resolve(steam(), ""))
        val n = asked.size
        val x = steam()
        Suggest.resolve(x, "k1"); Suggest.resolve(x, "k1")
        assertEquals("looked up once per card", n + 1, asked.size)
    }

    @Test fun thePreviewsStoryFactsAndShots() = runBlocking {
        val x = steam()
        assertEquals("Steam's line until RAWG's is in", "Steam's line.", Suggest.story(x, x.info.value))
        assertEquals("its tags until its genres are", listOf("Souls-like", "Strategy", "Singleplayer"), Suggest.facts(x, x.info.value, now).genres)
        Screenshots.stores = { t, st, _, _ ->
            assertEquals("Tactics of the Tide", t); assertEquals(500001L, st)
            Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[${(1..4).joinToString(",") { """{"s":"st","r":"shot","u":"https://shared.steamstatic.com/a/ss_a$it.jpg"}""" }}]}""").jsonObject
        }
        Suggest.load(x, "k1", "ae", "ae")
        val i = x.info.value
        assertTrue(i.done && !i.failed)
        assertEquals("A tide that turns every ten turns.", Suggest.story(x, i))
        val f = Suggest.facts(x, i, now)
        assertEquals("2024", f.year); assertEquals(81, f.mc); assertEquals(14, f.hours); assertEquals(listOf("Strategy", "Indie"), f.genres)
        assertEquals(listOf("PC", "Nintendo Switch"), f.plats)
        assertEquals("Steam", i.src)
        assertEquals("the big copies", "https://shared.steamstatic.com/a/ss_a1.1920x1080.jpg", i.shots.first())
        assertEquals("a game that's out later says so", "2027 · coming", Suggest.facts(x, Suggestion.Info(full = Json.parseToJsonElement("""{"released":"2027-02-01"}""").jsonObject), now).year)
        val n = asked.size
        Suggest.load(x, "k1", "ae", "ae")
        assertEquals("loaded once", n, asked.size)
    }

    @Test fun fewStoreShotsAreFilledFromRawg() = runBlocking {
        rawg { p -> if (p.endsWith("/screenshots")) """{"results":[{"image":"https://media.rawg.io/media/screenshots/1.jpg"},{"image":"https://media.rawg.io/media/screenshots/2.jpg"}]}""" else if (p == "/api/games") """{"results":[$tide}]}""" else "$tide}" }
        val x = steam()
        Suggest.load(x, "k1", "ae", "ae")
        assertEquals(listOf(1, 2).map { "https://media.rawg.io/media/resize/1280/-/screenshots/$it.jpg" }, x.info.value.shots)
        assertEquals("RAWG", x.info.value.src)
    }

    @Test fun nothingReachedSaysSoAndIsAskedAgain() = runBlocking {
        Similar.rawgGet = { throw IOException("offline") }
        Screenshots.stores = { _, _, _, _ -> throw IOException("offline") }
        val x = steam()
        Suggest.load(x, "k1", "ae", "ae")
        assertTrue(x.info.value.failed)
        assertEquals("Couldn't load the details right now.", Suggest.waiting(x.info.value))
        rawg { p -> if (p == "/api/games") """{"results":[$tide}]}""" else "$tide}" }
        Suggest.load(x, "k1", "ae", "ae")
        assertFalse("the next look asks again", x.info.value.failed)
        assertEquals("Tactics of the Tide", Suggest.title(x, x.info.value))
    }

    // ---- the add ----

    @Test fun anAddIsSeatedAtSevenWithItsWhyTagsAndStory() = runBlocking {
        val x = steam()
        Suggest.load(x, "k1", "ae", "ae")
        val r = add(x) as Suggest.Result.Added
        assertEquals("", r.slip)
        val g = r.game
        assertEquals("Tactics of the Tide", g.title)
        assertEquals("7", Backup.str(g["hype"]))
        assertEquals("Steam fans: both Souls-like", Backup.str(g["desc"]))
        assertEquals("500001", Backup.str(g["stId"]))
        assertEquals(listOf("Souls-like", "Strategy", "Singleplayer"), (g["stTags"] as JsonArray).map(Backup::str))
        assertEquals("A tide that turns every ten turns.", Backup.str(g["about"]))
        assertTrue("Steam's genres lead", Similar.tags(g).contains("g:souls-like"))
        assertEquals("only practice keys", emptySet<String>(), r.edits.keys.filter { !it.startsWith("pn:") }.toSet())
        assertEquals(listOf(g.id), Practice.addedIds(kept[Practice.ADDED]))
    }

    @Test fun aSecondTapOrSwipeNeverAddsASecondCopy() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        Similar.rawgGet = { gate.await(); 200 to """{"results":[$tide}]}""" }
        val a = async { add(steam()) }
        yield()
        assertEquals("its card says it's adding", setOf(steam().key), Suggest.busy.value)
        assertNull("a second one while the first looks it up does nothing", add(steam()))
        gate.complete(Unit)
        assertTrue(a.await() is Suggest.Result.Added)
        assertTrue("and later it's yours already", add(steam()) is Suggest.Result.Have)
        assertEquals(1, Practice.addedIds(kept[Practice.ADDED]).size)
        assertEquals(emptySet<String>(), Suggest.busy.value)
        // deleted again (practice): it can come back
        kept = kept + (Practice.GONE to Practice.gone(kept[Practice.GONE], Practice.addedIds(kept[Practice.ADDED]).first(), true))
        assertTrue(add(steam()) is Suggest.Result.Added)
    }

    @Test fun oneYouHaveIsNeverAdded() = runBlocking {
        assertEquals("b", (add(steam("Glass Road")) as Suggest.Result.Have).game.id)
        // RAWG knows the pick under a name you have
        rawg { """{"results":[{"id":5,"name":"Harbour Lights"}]}""" }
        assertEquals("e", (add(steam("Harbour Lights Remix")) as Suggest.Result.Have).game.id)
        assertTrue(kept.isEmpty())
    }

    @Test fun oneRawgKnowsUnderALongerNameIsYoursAfterTheAdd() = runBlocking {
        rawg { """{"results":[{"id":77,"name":"Northbound: Complete Edition"}]}""" }
        assertTrue(add(steam("Northbound")) is Suggest.Result.Added)
        // another list's card for the same game: by Steam's id
        assertEquals("Northbound: Complete Edition", Suggest.have(lib, steam("Northbound"), cur)?.title)
        assertNull("the name alone isn't close enough", Suggest.have(lib, "Northbound", cur))
        assertEquals(1, Practice.addedIds(kept[Practice.ADDED]).size)
    }

    @Test fun whyItCouldntBeAdded() = runBlocking {
        assertEquals(Add.NO_KEY, (add(steam(), "") as Suggest.Result.Said).text)
        assertEquals("Couldn't find Paper Atlas on RAWG", (add(steam("Paper Atlas")) as Suggest.Result.Said).text)
        Similar.rawgGet = { throw IOException("offline") }
        assertEquals(Add.OFFLINE, (add(steam()) as Suggest.Result.Said).text)
        assertEquals("the card can be tapped again", emptySet<String>(), Suggest.busy.value)
        assertTrue(kept.isEmpty())
    }

    @Test fun aDifferentGameThanThePickedOneIsReportedWithoutNames() {
        fun hit(s: String) = Add.Hit(Json.parseToJsonElement(s).jsonObject)
        assertEquals("", Suggest.slip("Star Rift 3", hit("""{"name":"Star Rift III","released":"2020-01-01"}""")))
        val s = Suggest.slip("Star Rift", hit("""{"name":"Star Rift 3","released":"2020-01-01"}"""))
        assertEquals("names 30% alike, numbers differ, from 2020", s)
    }

    @Test fun steamsGenresStayOffWhenSwitchedOff() {
        val made = JsonObject(mapOf("id" to JsonPrimitive("n"), "genres" to JsonPrimitive("Strategy")))
        assertEquals("Strategy", Backup.str(Suggest.extras(made, steam(), true, now)["genres"]))
        assertFalse(Suggest.extras(made, steam(), false, now)["genres"] == made["genres"])
    }

    // ---- not for me ----

    @Test fun notForMeStaysOnThisPhoneAndKeepsTheNewest300() {
        assertFalse(Similar.nope(lib, "Northbound"))
        Kept.no(Similar.key("Northbound"), now)
        assertTrue(Similar.nope(lib, "Northbound"))
        Kept.reopen()
        assertTrue("after the app reopened too", Similar.nope(lib, "northbound"))
        Kept.no(Similar.key("\u6708\u306e\u4e95\u6238"), now)
        assertTrue("a name with no Latin letters too", Similar.nope(lib, "\u6708\u306e\u4e95\u6238"))
        for (n in 1..300) Kept.no("k$n", now + n)
        Kept.reopen()
        assertFalse("past 300 the oldest goes", Kept.nope(Similar.key("Northbound")))
        assertTrue(Kept.nope("k1") && Kept.nope("k300"))
    }
}
