package io.github.shamlawy.playnext.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The camera's rules (Phase 4 piece 8; 2-discover-share-camera-db.md §11): which words on a box are the name, which game
 * they are, and when it's sure. Made-up games; no camera and no reader.
 */
class CameraTest {
    private fun line(t: String, top: Int, h: Int, left: Int = 100, w: Int = 600) = OcrLine(t, left.toFloat(), top.toFloat(), w.toFloat(), h.toFloat())
    private fun names(vararg l: OcrLine) = BoxText.of(l.toList()).names
    private fun rawg(vararg g: String): JsonArray = JsonArray(g.map { x ->
        val (id, name, added) = x.split('|')
        Json.parseToJsonElement("""{"id":$id,"name":"$name","added":$added,"released":"2024-01-01"}""")
    })
    private fun lib(vararg t: String) = Library(Json.parseToJsonElement("""{"games":[${t.withIndex().joinToString(",") { (i, x) -> """{"id":"g$i","title":"$x","state":"backlog"}""" }}],"played":[],"duels":[]}""").jsonObject)
    private fun judge(l: List<OcrLine>, vararg g: String) = BoxMatch.judge(BoxText.of(l), Spot.rawg(rawg(*g)))

    @Test fun theBiggestWordsAreTheNameAndTheBoxsOwnWordsAreNot() {
        val n = names(line("STARFALL LANTERN", 300, 90), line("PS5", 20, 40), line("PlayStation 5", 25, 45), line("PEGI", 900, 30), line("16", 930, 40), line("Only on PlayStation", 860, 28), line("EVERYONE 10+", 940, 25), line("aaaa", 700, 80))
        assertEquals(listOf("STARFALL LANTERN"), n)
        assertTrue(names(line("RP", 0, 50), line("4K HDR", 80, 50), line("1-4 players", 160, 40), line("www.x", 0, 0)).isEmpty())
    }

    @Test fun aTitleOnTwoLinesIsOneName() {
        val n = names(line("Copper Meadow", 300, 80), line("Endless Rain", 395, 78), line("A story about home", 600, 30))
        assertEquals("Copper Meadow Endless Rain", n.first())
        assertTrue("Copper Meadow" in n)
        // a small line over a big one
        assertTrue("The Tale of Moonwell" in names(line("The Tale of", 240, 44), line("Moonwell", 295, 90)))
    }

    @Test fun aConsoleAndAnEditionAreCutOffTheName() {
        assertEquals("Copper Meadow", BoxText.clean("Copper Meadow™ – Nintendo Switch 2 Edition"))
        assertEquals("Copper Meadow", BoxText.clean("Copper Meadow™ – Nintendo Switch 2"))
        assertEquals("Copper Meadow", BoxText.clean("Copper Meadow: Digital Deluxe Edition"))
        assertEquals("Copper Meadow", BoxText.clean("Copper Meadow® PS5"))
        assertEquals("Copper Meadow 2", BoxText.clean("Copper Meadow 2 Xbox Series X|S"))
        assertEquals("a name that starts with the console's is kept whole too", listOf("Paper Kites", "Nintendo Switch Paper Kites"), names(line("Nintendo Switch Paper Kites", 0, 50)))
    }

    @Test fun theNumberBesideOrUnderTheNameBelongsToIt() {
        assertEquals("Moonwell II", names(line("Moonwell", 300, 90, w = 400), line("II", 400, 100, 250, 80)).first())
        assertEquals("Moonwell 2", names(line("Moonwell", 300, 90, w = 400), line("2", 300, 95, 520, 60)).first())
        // the rating in the corner doesn't
        val b = BoxText.of(listOf(line("Moonwell", 300, 90), line("12", 900, 60)))
        assertEquals(listOf("Moonwell"), b.names)
        assertEquals(setOf("12"), b.loose)
    }

    @Test fun aBoxNamesItsGame() {
        val v = judge(listOf(line("COPPER MEADOW", 300, 90)), "1|Copper Meadow|900", "2|Copper Meadow: Endless Rain|400", "3|Copper Meadow 2|800")
        assertEquals("rawg:1", v.sure?.id)
        assertNotNull("and it opens with RAWG's record", v.sure?.card?.rawg)
    }

    @Test fun theLongestNameOnTheBoxWins() {
        val v = judge(listOf(line("Copper Meadow", 300, 90), line("Rebirth", 400, 50)), "1|Copper Meadow|900", "2|Copper Meadow Rebirth|400")
        assertEquals("rawg:2", v.sure?.id)
        // its words are there but far apart: it asks
        val far = judge(listOf(line("Copper Meadow", 300, 90), line("Rebirth", 900, 40)), "1|Copper Meadow|900", "2|Copper Meadow Rebirth|400")
        assertNull(far.sure)
        assertEquals(setOf("rawg:1", "rawg:2"), far.picks.map { it.id }.toSet())
    }

    @Test fun aNumberStandingAloneIsNotTakenForSure() {
        val v = judge(listOf(line("Moonwell", 300, 90), line("3", 900, 60)), "1|Moonwell|900", "3|Moonwell 3|900")
        assertNull("the 3 could be a rating or the sequel's", v.sure)
        // the console's own number never counts
        assertEquals("rawg:1", judge(listOf(line("Moonwell", 300, 90), line("Nintendo Switch 2", 20, 50)), "1|Moonwell|900", "2|Moonwell 2|900").sure?.id)
    }

    @Test fun twoGamesOfOneNameAreAsked() {
        assertNull("the remake", judge(listOf(line("Moonwell 4", 300, 90)), "1|Moonwell 4|900", "2|Moonwell 4|700").sure)
        assertEquals("not RAWG's empty copy", "rawg:1", judge(listOf(line("Moonwell 4", 300, 90)), "1|Moonwell 4|900", "2|Moonwell 4|3").sure?.id)
    }

    @Test fun twoBoxesAreAsked() {
        assertNull(judge(listOf(line("Moonwell", 300, 90), line("Copper Meadow", 700, 80)), "1|Moonwell|900", "2|Copper Meadow|900").sure)
    }

    @Test fun theSmallPrintCanSayItsAnotherGame() {
        val two = arrayOf("1|Copper Meadow|900", "2|Copper Meadow Remake|400", "3|Copper Meadow Part II|300")
        assertEquals("rawg:1", judge(listOf(line("Copper Meadow", 300, 200)), *two).sure?.id)
        assertNull("the remake, in small type", judge(listOf(line("Copper Meadow", 300, 200), line("REMAKE", 520, 40)), *two).sure)
        assertNull("the second part", judge(listOf(line("Copper Meadow", 300, 200), line("Part II", 900, 40)), *two).sure)
        // the big word alone is also an unknown game's whole name
        val l = arrayOf("1|Lantern|4", "2|Lantern Forbidden Shore|9000")
        for (s in listOf(listOf(line("LANTERN", 300, 200), line("Forbidden Shore", 520, 55)), listOf(line("LANTERN", 300, 200)))) {
            val v = judge(s, *l)
            assertNull(v.sure)
            assertTrue("rawg:2" in v.picks.map { it.id })
        }
        val mine = BoxMatch.judge(BoxText.of(listOf(line("LANTERN", 300, 200))), listOf(Spot.mine(lib("Lantern Forbidden Shore").games.first())) + Spot.rawg(rawg("1|Lantern|4")))
        assertNull("the one you have goes on from it", mine.sure)
    }

    @Test fun anEditionWithItsOwnRecordIsAsked() {
        val l = arrayOf("1|Copper Meadow|900", "2|Copper Meadow Special Edition|60")
        val v = judge(listOf(line("Copper Meadow Special Edition", 300, 90)), *l)
        assertNull(v.sure)
        assertEquals(setOf("rawg:1", "rawg:2"), v.picks.map { it.id }.toSet())
        assertEquals("rawg:1", judge(listOf(line("Copper Meadow", 300, 90)), *l).sure?.id)
        // the console's edition says nothing about which game, and its 2 isn't the sequel's
        for (s in listOf(listOf(line("Copper Meadow – Nintendo Switch 2 Edition", 300, 90)), listOf(line("Copper Meadow", 300, 90), line("Nintendo Switch 2 Edition", 400, 40))))
            assertEquals("rawg:1", judge(s, "1|Copper Meadow|900", "2|Copper Meadow 2|800").sure?.id)
    }

    @Test fun aMisreadIsNeverSure() {
        val v = judge(listOf(line("Moonwell Z", 300, 90)), "1|Moonwell 2|900", "2|Moonwell|900")
        assertNull(v.sure)
        assertEquals("rawg:2", v.picks.first().id)
        assertTrue(judge(listOf(line("Mxxnwxll", 300, 90)), "1|Moonwell|900").picks.isEmpty())
    }

    @Test fun oneOfYoursIsOneCardWithRawgs() {
        val b = BoxText.of(listOf(line("Moonwell", 300, 90)))
        val v = BoxMatch.judge(b, listOf(Spot.mine(lib("Moonwell").games.first())) + Spot.rawg(rawg("1|Moonwell|900")))
        assertEquals("my:g0", v.sure?.id)
        assertEquals(1, v.picks.size)
    }

    // ---- when it's sure ----

    private class Run(lib: Library?, var key: Boolean = true) {
        val s = Sight({ lib }) { key }
        var t = 1_000L
        val asked = mutableListOf<String>()
        fun see(vararg l: OcrLine, answer: ((String) -> JsonArray?)? = null): Sight.Look {
            t += 350
            val r = s.frame(l.toList(), t)
            s.ask()?.let { q -> asked += q; answer?.let { a -> val x = a(q); s.answer(q, x, x != null, t) } }
            return r
        }
    }
    private val box = line("Copper Meadow", 300, 90)
    private val found: (String) -> JsonArray? = { rawg("1|Copper Meadow|900") }

    @Test fun sureAfterTheSameGameThreePicturesRunning() {
        val r = Run(lib("Paper Kites"))
        assertNull(r.see(box, answer = found).sure)
        assertTrue("nothing asked for a name seen once", r.asked.isEmpty())
        assertNull(r.see(box, answer = found).sure)
        assertEquals(listOf("Copper Meadow"), r.asked)
        assertNull(r.see(box, answer = found).sure)
        assertNull(r.see(box, answer = found).sure)
        val v = r.see(box, answer = found)
        assertEquals("Copper Meadow", v.sure?.name)
        assertEquals("asked once", 1, r.asked.size)
    }

    @Test fun theSameBoxDoesNotOpenAgainUntilItWasAway() {
        val r = Run(lib("Paper Kites"))
        while (r.see(box, answer = found).sure == null) assertTrue(r.t < 10_000)
        r.s.resume(r.t, false)
        repeat(30) { assertNull(r.see(box, answer = found).sure) }
        repeat(14) { r.see() }
        var again = false
        repeat(6) { if (r.see(box, answer = found).sure != null) again = true }
        assertTrue("shown again later: it opens again", again)
    }

    @Test fun notSureOffersUpToThreeAndTheyStay() {
        val r = Run(lib("Paper Kites"))
        val a: (String) -> JsonArray? = { rawg("1|Moonwell 4|900", "2|Moonwell 4|700", "3|Moonwell 4 Gold|50", "4|Moonwell 4 Silver|50", "5|Unlike Anything|9") }
        var v = r.see(line("Moonwell 4", 300, 90), answer = a)
        assertNull(v.strip)
        repeat(9) { v = r.see(line("Moonwell 4", 300, 90), answer = a) }
        assertNull(v.sure)
        assertEquals(listOf("rawg:1", "rawg:2"), v.strip?.picks?.take(2)?.map { it.id })
        assertEquals(3, v.strip?.picks?.size)
        assertEquals("Moonwell 4", v.strip?.typed)
        // the phone lowered to tap one: they're still there, and still after one was looked at
        repeat(20) { v = r.see() }
        assertEquals(3, v.strip?.picks?.size)
        r.s.resume(r.t, true)
        assertEquals(3, r.see().strip?.picks?.size)
    }

    @Test fun nothingReadOffersTheSearchAfterAWhile() {
        val r = Run(lib("Paper Kites"))
        assertNull(r.see().strip)
        var v = r.see()
        repeat(30) { v = r.see() }
        assertEquals(0, v.strip?.picks?.size)
        assertFalse(v.strip!!.alone)
    }

    @Test fun offlineOnlyYoursAreFound() {
        val r = Run(lib("Copper Meadow", "Paper Kites"))
        var v = r.see(box) { null }
        repeat(5) { if (v.sure == null) v = r.see(box) { null } }
        assertEquals("Copper Meadow", v.sure?.name)
        val o = Run(lib("Paper Kites"))
        repeat(12) { v = o.see(box) { null } }
        assertNull(v.sure)
        assertTrue(v.strip!!.alone)
        assertTrue("asked again only after a while: ${o.asked.size}", o.asked.size <= 1)
    }

    @Test fun oneOfYoursWaitsForWhatRawgSays() {
        val r = Run(lib("Moonwell"))
        val l = arrayOf(line("Moonwell", 300, 90), line("3", 900, 60))
        var v = r.see(*l)
        repeat(3) { v = r.see(*l); assertNull("no answer yet", v.sure) }
        r.s.answer("Moonwell", rawg("3|Moonwell 3|900"), true, r.t)
        repeat(8) { v = r.see(*l); assertNull("it could be the third one", v.sure) }
        assertEquals(setOf("my:g0", "rawg:3"), v.strip?.picks?.map { it.id }?.toSet())
    }

    @Test fun aLongerNameStillBeingLookedUpIsWaitedFor() {
        val r = Run(lib("Paper Kites"))
        repeat(3) { r.see(box, answer = found) }
        // now its second line can be read as well, and that answer takes a while
        val l = arrayOf(box, line("Rebirth", 400, 70))
        repeat(8) { assertNull("not before the answer", r.see(*l).sure) }
        val q = r.asked.last { "Rebirth" in it }
        r.s.answer(q, rawg("2|Copper Meadow Rebirth|400"), true, r.t)
        var v = r.see(*l)
        repeat(4) { if (v.sure == null) v = r.see(*l) }
        assertEquals("Copper Meadow Rebirth", v.sure?.name)
    }

    @Test fun everyBoxHasItsOwnSearches() {
        val r = Run(lib("Paper Kites"))
        val boxes = listOf("Amber Falls", "Broken Compass", "Silver Harbour", "Distant Thunder", "Endless Orchard")
        for ((i, t) in boxes.withIndex()) {
            val l = arrayOf(line(t, 300, 90), line("Quiet river " + ('a' + i).toString().repeat(3), 600, 60), line("Hidden road " + ('m' + i).toString().repeat(3), 800, 50))
            var ok = false
            // from one box straight to the next
            repeat(26) { if (r.see(*l) { q -> if (q == t) rawg("${i + 1}|$t|900") else rawg() }.sure?.name == t) { ok = true; r.s.resume(r.t, false) } }
            assertTrue("$t, asked ${r.asked}", ok)
        }
        assertTrue(r.asked.size <= Sight.MOST)
    }

    @Test fun oneOpeningHasALimitAndSaysSo() {
        val r = Run(lib("Paper Kites"))
        var v = r.see()
        fun word(i: Int) = "Q" + ('a' + i % 26) + ('a' + i / 26) + "zu" + ('a' + i % 26)
        repeat(400) { i -> v = r.see(line(word(i / 2), 300, 90)) { rawg() } }
        assertEquals(Sight.MOST, r.asked.size)
        repeat(12) { v = r.see(line("Paper Lantern", 300, 90)) { rawg() } }
        assertTrue(v.strip!!.spent)
    }

    @Test fun anotherBoxTakesTheOldOnesPicksAway() {
        val r = Run(lib("Paper Kites"))
        val a: (String) -> JsonArray? = { q -> if ("Moonwell" in q) rawg("1|Moonwell 4|900", "2|Moonwell 4|700") else rawg() }
        var v = r.see(line("Moonwell 4", 300, 90), answer = a)
        repeat(9) { v = r.see(line("Moonwell 4", 300, 90), answer = a) }
        assertEquals(2, v.strip?.picks?.size)
        repeat(3) { v = r.see(line("Unheard Of", 300, 90), answer = a) }
        assertEquals("not under your finger", 2, v.strip?.picks?.size)
        repeat(9) { v = r.see(line("Unheard Of", 300, 90), answer = a) }
        assertEquals(0, v.strip?.picks?.size)
        assertEquals("Unheard Of", v.strip?.typed)
    }

    @Test fun holdStillDoesNotFlicker() {
        val r = Run(lib("Paper Kites"))
        r.see(box)
        assertTrue(r.see(box).hold)
        assertTrue("one picture without words", r.see().hold)
        assertTrue(r.see(box).hold)
        repeat(3) { r.see() }
        assertFalse(r.see().hold)
        // nor is it asked for while there's something to pick
        var v = r.see(box) { rawg() }
        repeat(12) { v = r.see(box) { rawg() } }
        assertNotNull(v.strip)
        assertFalse(v.hold)
    }

    @Test fun theSearchesHaveALimit() {
        val r = Run(lib("Paper Kites"))
        repeat(80) { i -> r.see(line("Word number" + ('a' + i / 2 % 26) + ('a' + i / 52), 300, 90)) { rawg() } }
        assertEquals(Sight.SEARCHES, r.asked.size)
    }

    @Test fun onlyWhatTheViewfinderShowsIsRead() {
        val l = listOf(line("Edge", 300, 50, 0, 100), line("Middle", 300, 50, 600, 100))
        assertEquals(listOf("Middle"), OcrLine.seen(l, 1280f, 720f, .5f).map { it.text })
        assertEquals(2, OcrLine.seen(l, 1280f, 720f, 0f).size)
    }

    // ---- a dropped picture ----

    private fun still(lib: Library, l: List<OcrLine>, key: Boolean = true, a: (String) -> JsonArray?) = runBlocking { StillPicture.find(l, lib, key) { q -> a(q).let { (it != null) to it } } }

    @Test fun aDroppedPictureIsReadOnceWithTheSameRules() {
        assertEquals("Copper Meadow", (still(lib("Paper Kites"), listOf(box), a = found) as HandOver.Result.Found).x.name)
        assertEquals(2, (still(lib("Paper Kites"), listOf(line("Moonwell 4", 300, 90))) { rawg("1|Moonwell 4|900", "2|Moonwell 4|700") } as HandOver.Result.Some).l.size)
        assertEquals(HandOver.Result.Nameless, still(lib("Paper Kites"), listOf(line("12", 0, 50)), a = found))
        assertEquals(HandOver.Result.Offline("Copper Meadow"), still(lib("Paper Kites"), listOf(box)) { null })
        assertEquals(HandOver.Result.Unsure("Copper Meadow"), still(lib("Paper Kites"), listOf(box)) { rawg() })
        assertTrue("yours, with no key", still(lib("Copper Meadow"), listOf(box), key = false) { error("not asked") } is HandOver.Result.Found)
    }
}
