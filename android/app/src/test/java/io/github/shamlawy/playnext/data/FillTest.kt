package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.net.Routes
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What fills in by itself after an add (Phase 4 piece 3): only empty places are written, and Steam's genres match the web's `stApply`. Made-up games. */
class FillTest {
    private fun g(o: String) = Game(Json.parseToJsonElement(o).jsonObject)
    private fun p(s: String) = JsonPrimitive(s)
    private val top = Art.Top("Lantern Coast", art = "https://a/logo", hero = "https://a/hero", cover = "https://a/box")

    @After fun clean() { SteamTags.forget() }

    @Test fun picturesOnlyGoWhereThereAreNone() {
        assertEquals(mapOf("art" to p("https://a/logo"), "hero" to p("https://a/hero"), "img" to p("https://a/box")), ArtFill.write(g("""{"id":"a","title":"x"}"""), top))
        assertEquals("yours stay", mapOf("art" to p("https://a/logo")), ArtFill.write(g("""{"id":"a","img":"mine","hero":"mine"}"""), top))
        assertEquals("a logo or a backdrop you took out stays out", mapOf("img" to p("https://a/box")), ArtFill.write(g("""{"id":"a","artCleared":true,"bgOff":true}"""), top))
        assertEquals("nothing found writes nothing", emptyMap<String, JsonElement>(), ArtFill.write(g("""{"id":"a"}"""), Art.Top("", "", "", "")))
    }

    @Test fun theStoresAreAskedWithTheSteamIdAndSwitch2() {
        val a = ArtFill.ask(Library(JsonObject(emptyMap())), g("""{"id":"a","title":"Lantern Coast","steamId":"1234","platforms":"PC, Switch 2"}"""), "ae")
        assertEquals(1234L, a.st)
        assertTrue(a.sw2)
    }

    /** Each expected pair is what index.html's own `stApply` gives (run in Node on Dec 22): genres and the tags remembered, on then off. */
    @Test fun steamGenresAsTheWebWritesThem() {
        fun arr(vararg s: String) = JsonArray(s.map(::JsonPrimitive))
        fun after(o: String, off: Boolean): Pair<String, JsonElement?> {
            val x = g(o)
            val f = SteamTags.apply(x, off)
            val n = JsonObject(LinkedHashMap(x.o).apply { for ((k, v) in f) if (v is JsonNull) remove(k) else put(k, v) })
            assertEquals("a second time changes nothing", emptyMap<String, JsonElement>(), SteamTags.apply(Game(n), off))
            return Backup.str(n["genres"]) to n["stG"]
        }
        val souls = """{"genres":"Action, RPG","stTags":["Souls-like","Action","RPG","Difficult","Dark Fantasy","Open World","Fantasy","Third Person"]}"""
        assertEquals("Souls-like, Open World, Action, RPG" to arr("Souls-like", "Open World"), after(souls, false))
        assertEquals("Action, RPG" to null, after(souls, true))
        val story = """{"genres":"Story-rich, Adventure","stTags":["Story Rich","Adventure","Point & Click","Singleplayer","Visual Novel","Interactive Fiction","Walking Simulator"]}"""
        assertEquals("Point & Click, Visual Novel, Interactive Fiction, Story-rich, Adventure" to arr("Point & Click", "Visual Novel", "Interactive Fiction"), after(story, false))
        val had = """{"genres":"Metroidvania, Souls-like, Action, Indie, Platformer, Puzzle","stTags":["Metroidvania","Exploration","Platformer","2D"],"stG":["Souls-like"]}"""
        assertEquals("Exploration, Metroidvania, Action, Indie, Platformer, Puzzle" to arr("Exploration"), after(had, false))
        assertEquals("Metroidvania, Action, Indie, Platformer, Puzzle" to null, after(had, true))
        assertEquals("Action, Racing, Sports" to arr("Action", "Racing", "Sports"), after("""{"genres":"","stTags":["Singleplayer","Action","Racing","Sports"]}""", false))
        assertEquals("Action" to arr(), after("""{"genres":"Action","stTags":["Action","Singleplayer"]}""", false))
        assertEquals("Action" to null, after("""{"genres":"JRPG, Action","stTags":[],"stG":["JRPG"]}""", false))
    }

    @Test fun flippingTheSwitchTouchesOnlyTheGamesWithSteamTags() {
        val lib = Library(Json.parseToJsonElement("""{"games":[{"id":"a","genres":"Souls-like, Action","stTags":["Souls-like"],"stG":["Souls-like"]},{"id":"b","genres":"RPG"}]}""").jsonObject)
        val off = SteamTags.flip(lib, true, null) as JsonObject
        assertEquals(setOf("a"), off.keys)
        assertEquals("Action", Backup.str(off["a"]!!.jsonObject["genres"]))
        assertNull("already on: nothing to write", SteamTags.flip(lib, false, null))
    }

    @Test fun oneGamesTagsFromSteam() = runBlocking {
        var body = ""
        var answer = """{"res":{"a":{"st":77,"tags":["Souls-like","Action"]}}}"""
        SteamTags.post = { b -> body = b; answer }
        val x = g("""{"id":"a","title":"Lantern Coast","steamId":"77"}""")
        val f = SteamTags.fetch(x, "ae", 5)!!
        assertEquals("""{"cc":"ae","items":[{"k":"a","t":"Lantern Coast","st":77}]}""", body)
        assertEquals(Routes.Allow, Routes.check("POST", Routes.HELPER_HOST, "/steam", body))
        assertEquals(JsonPrimitive(77L), f["stId"])
        assertEquals(JsonPrimitive(5L), f["stAt"])
        answer = """{"res":{"a":{"none":1}}}"""
        assertEquals(mapOf("stNo" to JsonPrimitive(5L)), SteamTags.fetch(x, "ae", 5))
        answer = """{"res":{"a":{"err":"Steam said 503"}}}"""
        assertNull("a failure isn't 'not on Steam'", SteamTags.fetch(x, "ae", 5))
        SteamTags.post = { throw java.io.IOException("offline") }
        assertNull(SteamTags.fetch(x, "ae", 5))
    }

    @Test fun whatItsAboutNeverOverYours() {
        fun found(sure: Boolean) = Lookup.Found.Game(JsonPrimitive(9), "Lantern Coast", 0, "", JsonArray(emptyList()), "x".repeat(2000), "", 0.0, 0, sure, "")
        val f = Lookup.about(g("""{"id":"a","title":"Lantern Coast"}"""), found(true))
        assertEquals(1500, Backup.str(f["about"]).length)
        assertEquals(JsonPrimitive(9), f["rawgId"])
        assertEquals("another game: only that it was asked", setOf("aboutTry2"), Lookup.about(g("""{"id":"a","title":"Lantern Coast"}"""), found(false)).keys)
        assertEquals(setOf("aboutTry2"), Lookup.about(g("""{"id":"a","about":"mine","rawgId":3}"""), found(true)).keys)
    }

    @Test fun theGameAsItIsNow() {
        val lib = Library(Json.parseToJsonElement("""{"games":[{"id":"a","title":"A","note":"n"}]}""").jsonObject)
        val keys = mutableMapOf<String, JsonElement>(
            Practice.ADDED to Json.parseToJsonElement("""[{"id":"b","title":"B"}]"""),
            Practice.GAMES to Json.parseToJsonElement("""{"a":{"note":null,"hype":9},"b":{"img":"x"}}"""),
        )
        val cur = { k: String -> keys[k] }
        assertEquals(setOf("id", "title", "hype"), Practice.game(lib, "a", cur)!!.o.keys)
        assertEquals("just added, not in the rebuilt copy yet", "x", Backup.str(Practice.game(lib, "b", cur)!!["img"]))
        keys[Practice.GONE] = Json.parseToJsonElement("""["b"]""")
        assertNull(Practice.game(lib, "b", cur))
        assertNull(Practice.game(lib, "zz", cur))
    }
}
