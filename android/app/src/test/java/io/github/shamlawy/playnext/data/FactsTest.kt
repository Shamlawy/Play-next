package io.github.shamlawy.playnext.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

/** What Refresh writes and leaves alone, the dates that can't be right, and the pictures kept on the phone. Made-up games. */
class FactsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val today = LocalDate.parse("2026-12-22")

    @After fun tearDown() { Kept.dir = null; Pictures.forget() }

    private fun o(s: String) = Json.parseToJsonElement(s).jsonObject
    private fun g(s: String) = Game(o(s))
    private fun found(g: Game, s: String) = Lookup.read(o(s), g, today) as Lookup.Found.Game

    @Test fun anotherNumberIsAnotherGame() {
        val mine = g("""{"id":"a","title":"Lantern Coast","state":"played"}""")
        val f = found(mine, """{"id":9,"name":"Lantern Coast 3","released":"2024-02-02","metacritic":80}""")
        assertTrue("the web's letter pairs call it the same game", f.sure)
        assertFalse("its number says otherwise", Facts.sure(mine, f))
        val told = g("""{"id":"a","title":"Lantern Coast","state":"played","rawgOk":true,"rawgId":9}""")
        assertTrue("you said it is", Facts.sure(told, found(told, """{"id":9,"name":"Lantern Coast 3"}""")))
        val was = Facts.asked(g("""{"id":"a","title":"Lantern Coast","state":"played","rawgOk":true}"""))
        assertFalse("you said it about a match that's gone (cleared on the web)", Facts.sure(was, found(was, """{"id":9,"name":"Lantern Coast 3"}""")))
        assertTrue(Facts.sure(mine, found(mine, """{"id":8,"name":"Lantern Coast"}""")))
    }

    @Test fun whatARefreshChanges() {
        val t = Facts.Tally()
        val mine = g("""{"id":"a","title":"Lantern Coast","state":"played","genres":"Action","critic":70,"date":"2024-01-01","about":"Mine","rawgId":8}""")
        val m = Facts.write(mine, found(mine, """{"id":8,"name":"Lantern Coast","metacritic":84,"released":"2024-02-02","background_image":"https://r/b.jpg","description_raw":"Theirs","tags":[{"name":"RPG","language":"eng"}]}"""), t)
        assertEquals(setOf("genres", "bg", "critic", "date"), m.keys)
        assertEquals("Action, RPG", Backup.str(m["genres"]))
        assertEquals("1 score, 1 date and 1 tagged.", Facts.line(t))
        val again = Facts.Tally()
        assertTrue("a second time changes nothing", Facts.write(Game(kotlinx.serialization.json.JsonObject(mine.o + m)), found(mine, """{"id":8,"name":"Lantern Coast","metacritic":84,"released":"2024-02-02","tags":[{"name":"RPG","language":"eng"}]}"""), again).isEmpty())
        assertEquals("0 scores, 0 dates and 0 tagged.", Facts.line(again))
        assertEquals("RAWG stopped answering. So far: 2 scores, 0 dates and 0 tagged, 1 not found, 3 left alone (RAWG's match looked wrong).", Facts.line(Facts.Tally(scores = 2, missing = 1, unsure = 3, stopped = true)))
    }

    @Test fun aDateMakesATbaGameConfirmed() {
        fun st(s: String) = Backup.str(g(s).let { Facts.write(it, found(it, """{"id":8,"name":"Lantern Coast","released":"2027-02-02"}"""), Facts.Tally()) }["status"])
        assertEquals("confirmed", st("""{"id":"a","title":"Lantern Coast","state":"upcoming","status":"tba"}"""))
        assertEquals("a date the web's Refresh left at tba", "confirmed", st("""{"id":"a","title":"Lantern Coast","state":"upcoming","status":"tba","date":"2027-02-02"}"""))
        assertEquals("a rumour stays one", "", st("""{"id":"a","title":"Lantern Coast","state":"upcoming","status":"rumoured"}"""))
    }

    @Test fun aGameWithNoGenresGetsRawgsOwn() {
        val bare = g("""{"id":"a","title":"Lantern Coast","state":"played"}""")
        assertEquals("Action", Backup.str(Facts.write(bare, found(bare, """{"id":8,"name":"Lantern Coast","genres":[{"name":"Action"}]}"""), Facts.Tally())["genres"]))
    }

    @Test fun datesThatCantBeRight() {
        val lib = Library(o("""{"games":[
            {"id":"past","title":"A","date":"2019-03-01","state":"upcoming"},{"id":"none","title":"B","date":"2020-01-01"},
            {"id":"today","title":"C","date":"2026-12-22","state":"upcoming"},{"id":"next","title":"D","date":"2027-01-01","state":"upcoming"},
            {"id":"played","title":"E","date":"2019-03-01","state":"played"},{"id":"tba","title":"F","date":"","state":"upcoming"},{"id":"odd","title":"G","date":"soon","state":"upcoming"}]}"""))
        assertEquals(listOf("past", "none"), Facts.suspects(lib, today).map { it.id })
    }

    @Test fun keptPicturesGoOnlyIntoEmptyPlaces() {
        val s = o("""{"games":[{"id":"a","title":"A","art":"mine"},{"id":"b","title":"B","artCleared":true,"bgOff":true},{"id":"c","title":"C"}]}""")
        assertSame("nothing kept: the very same copy", s, Pictures.laid(s))
        Kept.dir = tmp.root
        val url = { u: String -> kotlinx.serialization.json.JsonPrimitive(u) }
        val all = mapOf("art" to url("l"), "hero" to url("h"), "img" to url("c"))
        Pictures.add(mapOf("a" to all, "b" to all, "gone" to all), mapOf("a" to 5L, "c" to 6L, "gone" to 7L), setOf("a", "b", "c"))
        // the app reopens: read back from the file
        Pictures.forget()
        assertEquals(mapOf("a" to 5L, "c" to 6L), Pictures.held().tried)
        assertEquals("a game that's gone takes its pictures along", setOf("a", "b"), Pictures.held().pics.keys)
        val l = Library(Pictures.laid(s)).games.associateBy { it.id }
        assertEquals(listOf("mine", "h", "c"), listOf("art", "hero", "img").map { Backup.str(l["a"]!![it]) })
        assertEquals("a logo and a backdrop taken out stay out", listOf("", "", "c"), listOf("art", "hero", "img").map { Backup.str(l["b"]!![it]) })
        assertNull(l["c"]!!["art"])
        // another code meanwhile: a look that began before it writes nothing
        val era = Pictures.era
        Pictures.drop()
        Pictures.add(mapOf("a" to all), mapOf("a" to 5L), setOf("a"), era)
        assertTrue(Pictures.held().pics.isEmpty() && Pictures.held().tried.isEmpty())
    }

    @Test fun whoIsLookedUp() {
        val lib = Library(o("""{"games":[{"id":"full","title":"A","art":"x","hero":"x","img":"x"},{"id":"old","title":"B"},{"id":"new","title":"C"},{"id":"never","title":"D"},{"id":"off","title":"E","img":"x","artCleared":true,"bgOff":true},{"id":"noname","title":""}]}"""))
        val day = 86_400_000L
        val now = 100 * day
        val tried = mapOf("old" to now - 9 * day, "new" to now - day)
        assertEquals("the button: all of them, in your order", listOf("old", "new", "never"), ArtPass.list(lib, tried, false, now).map { it.id })
        assertEquals("the week's: never asked first, none asked days ago", listOf("never", "old"), ArtPass.list(lib, tried, true, now).map { it.id })
        assertEquals("Done: filled 1 picture across 1 game.", ArtPass.line(ArtPass.Out(1, 1, 0, false)))
        assertEquals("Nothing to fill: every game has its pictures.", ArtPass.line(ArtPass.Out(0, 0, 0, false)))
        assertEquals("The picture stores stopped answering: filled 2 pictures so far. Try again later.", ArtPass.line(ArtPass.Out(2, 3, 5, true)))
        assertEquals("Done: filled 4 pictures across 2 games. No answer for 1 more: try again later.", ArtPass.line(ArtPass.Out(4, 2, 1, false)))
    }
}
