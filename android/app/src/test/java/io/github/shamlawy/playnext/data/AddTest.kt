package io.github.shamlawy.playnext.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

/**
 * Add's rules (android/parity/4-map/1-add.md), each as the web's fill / seatByHype / #f-save do them, on made-up games:
 * a result fills the form (dates decide state and certainty, platforms in the picker's names, the box art left empty),
 * the new game's seat by hype (a tie lands below), the game as saved, and the practice keys an add writes.
 */
class AddTest {
    private val now = Instant.parse("2026-10-27T08:00:00Z").toEpochMilli()
    private val zone = ZoneId.of("Asia/Dubai")
    private val lib = Library(Json.parseToJsonElement(LIB).jsonObject)
    private val none: (String) -> JsonElement? = { null }

    private fun hit(s: String) = Add.Hit(Json.parseToJsonElement(s).jsonObject)
    private fun g(id: String, hype: Int?, ord: Int?) = Game(JsonObject(buildMap {
        put("id", JsonPrimitive(id)); hype?.let { put("hype", JsonPrimitive(it)) }; ord?.let { put("ord", JsonPrimitive(it)) }
    }))

    @Test fun aTieLandsBelowAndEveryoneElseMovesRound() {
        val games = listOf(g("a", 9, 1), g("b", 7, 2), g("c", 5, 3), g("d", null, 4))
        val s = Add.seat(games, "n", 7.0)
        assertEquals("two games have at least 7", 3, s["n"])
        assertEquals(mapOf("a" to 1, "b" to 2, "c" to 4, "d" to 5, "n" to 3), s)
    }

    @Test fun theTopHypeGoesFirstAndTheLowestLast() {
        val games = listOf(g("a", 9, 1), g("b", 7, 2))
        assertEquals(mapOf("a" to 2, "b" to 3, "n" to 1), Add.seat(games, "n", 10.0))
        assertEquals(mapOf("a" to 1, "b" to 2, "n" to 3), Add.seat(games, "n", 0.0))
    }

    @Test fun seatKeepsTheListsOrderAndCountsPlayedGamesToo() {
        // the web sorts by ord (stable: two without one keep the list's order) and counts every game, played or not
        val games = listOf(g("x", 8, null), g("y", 8, null), g("z", 2, 1))
        val s = Add.seat(games, "n", 8.0)
        assertEquals(3, s["n"])
        assertEquals(listOf("x", "y", "n", "z"), s.entries.sortedBy { it.value }.map { it.key })
    }

    @Test fun seatOfAnEmptyLibraryIsOne() = assertEquals(mapOf("n" to 1), Add.seat(emptyList(), "n", 7.0))

    @Test fun aFutureResultIsComingAndRumoured() {
        val (d, say, form) = Add.fill(hit(FUTURE), Add.blank(), now, zone)
        assertEquals("Lantern Coast", d.typed("title", ""))
        assertEquals("upcoming", d.str("state"))
        assertEquals("rumoured", d.str("status"))
        assertEquals("2027-03-12", d.str("date"))
        assertEquals("PS5, Nintendo Switch, PC, Xbox One", d.str("platforms"))
        assertEquals("the box art waits for the real box (question 2, b)", "", d.typed("img", "x"))
        assertEquals("", d.str("img"))
        assertEquals("https://example.com/wide.jpg", d.str("bg"))
        assertEquals("hours wait for HowLongToBeat", "", d.typed("hours", "x"))
        assertEquals(JsonPrimitive(4021), d["rawgId"])
        assertEquals(88.0, d["critic"]!!.jsonPrimitive.doubleOrNull)
        assertEquals("“Lantern Coast”", say.substringAfter("Filled from ").trimEnd('.'))
        assertEquals(Add.FILLED, form)
    }

    @Test fun aPastResultIsInTheBacklogAndWarnsAboutItsYear() {
        val (d, say, _) = Add.fill(hit(PAST), Add.blank(), now, zone)
        assertEquals("backlog", d.str("state"))
        assertEquals("confirmed", d.str("status"))
        assertTrue(say, say.contains("released 2019"))
        assertTrue("no id from RAWG stays null", d["rawgId"] is JsonNull)
    }

    @Test fun aTbaResultIsTba() {
        val (d, _, _) = Add.fill(hit("""{"id":7,"name":"Far Bell","released":"","tba":true}"""), Add.blank(), now, zone)
        assertEquals("tba", d.str("status"))
        assertEquals("no date is not the future", "backlog", d.str("state"))
    }

    @Test fun fillLeavesHypeAndColourAsTheyAre() {
        val d0 = Add.blank().set("hype", JsonPrimitive(9)).set("colour", JsonPrimitive("#123456"))
        val (d, _, _) = Add.fill(hit(FUTURE), d0, now, zone)
        assertEquals(JsonPrimitive(9), d["hype"])
        assertEquals("#123456", d.str("colour"))
    }

    // ---- the pictures while adding (piece 2) ----

    private val top = Art.Top("Lantern Coast", "https://sg/logo.png", "https://sg/hero.jpg", "https://sg/box.jpg")

    @Test fun autoPicksPicturesAreWhatTheAddSaves() {
        val d0 = Add.fill(hit(FUTURE), Add.blank(), now, zone).first
        val d = d0.setAll(Add.putTop(top, "Lantern Coast"))
        assertEquals("https://sg/box.jpg", Add.colourSrc(d))
        val o = Add.build(d, "n", now, zone)
        assertEquals("https://sg/box.jpg", o["img"]!!.jsonPrimitive.content)
        assertEquals("https://sg/hero.jpg", o["hero"]!!.jsonPrimitive.content)
        assertEquals("https://sg/logo.png", o["art"]!!.jsonPrimitive.content)
        assertNull("the form's own note isn't saved", o["picFor"])
        // a job Auto-pick has nothing for keeps what you chose
        val kept = d.setAll(Add.putTop(top.copy(art = "", hero = "", cover = "https://sg/other.jpg"), "Lantern Coast"))
        assertEquals("https://sg/logo.png", Add.pic(kept, "art"))
        assertEquals("https://sg/other.jpg", Add.pic(kept, "cover"))
    }

    @Test fun aPictureCanBeTakenOutAgain() {
        val d = Add.blank().set("img", JsonPrimitive("data:image/webp;base64,AAAA")).set("in:img", JsonPrimitive(""))
        assertEquals("an upload shows as the cover", "data:image/webp;base64,AAAA", Add.pic(d, "cover"))
        assertEquals("", Add.pic(d.setAll(Add.put("cover", "", "X")), "cover"))
        // and the fill after the add leaves the places you emptied empty, until you pick another
        val out = Add.blank().set("in:title", JsonPrimitive("X")).setAll(Add.putTop(top, "X")).setAll(Add.put("art", "", "X")).setAll(Add.put("hero", "", "X")).setAll(Add.put("cover", "", "X"))
        assertEquals(emptySet<String>(), ArtFill.gaps(Game(Add.build(out, "n", now, zone))))
        assertEquals(setOf("cover", "hero"), ArtFill.gaps(Game(Add.build(Add.blank().set("in:title", JsonPrimitive("X")).setAll(Add.put("art", "https://sg/l.png", "X")), "n", now, zone))))
        assertEquals("https://sg/l.png", Add.build(out.setAll(Add.put("art", "https://sg/l.png", "X")), "n", now, zone).let { assertNull(it["artCleared"]); it["art"]!!.jsonPrimitive.content })
        // a pick over an upload: the upload is gone with it, so emptying the link box leaves no hidden picture
        val picked = d.setAll(Add.put("cover", "https://sg/box.jpg", "X"))
        assertEquals("", Add.pic(picked.set("in:img", JsonPrimitive("")), "cover"))
    }

    @Test fun anotherResultNeverKeepsTheLastGamesPictures() {
        val d0 = Add.fill(hit(FUTURE), Add.blank(), now, zone).first.setAll(Add.putTop(top, "Lantern Coast")).setAll(Art.autoColour("https://sg/box.jpg", "#C2413A")).set("steamId", JsonPrimitive("620"))
        val other = hit("""{"id":4099,"name":"Copper Meadow","released":"2027-01-01"}""")
        assertTrue(Add.otherGame(other, d0))
        val d = Add.fill(other, d0, now, zone).first
        for (role in listOf("cover", "hero", "art")) assertEquals(role, "", Add.pic(d, role))
        assertEquals("", d.str("steamId"))
        assertEquals("the last cover's colour goes too", Add.blank().str("colour"), d.str("colour"))
        assertEquals("a colour you picked stays", "#C2413A", Add.fill(other, d0.set("colourHand", JsonPrimitive(true)), now, zone).first.str("colour"))
    }

    @Test fun theSameResultKeepsItsPictures() {
        val d0 = Add.fill(hit(FUTURE), Add.blank(), now, zone).first.setAll(Add.putTop(top, "Lantern Coast"))
        val d = Add.fill(hit(FUTURE), d0, now, zone).first
        assertEquals("https://sg/box.jpg", Add.pic(d, "cover"))
        assertEquals("https://sg/logo.png", Add.pic(d, "art"))
        // typed and picked first, then found: its pictures are its own
        val typed = Add.blank().set("in:title", JsonPrimitive("lantern coast")).setAll(Add.putTop(top, "lantern coast"))
        assertFalse(Add.otherGame(hit(FUTURE), typed))
        assertEquals("https://sg/box.jpg", Add.pic(Add.fill(hit(FUTURE), typed, now, zone).first, "cover"))
        // another game filled in first, then this one's name typed and its pictures picked: still its own
        val retyped = Add.fill(hit("""{"id":4099,"name":"Copper Meadow"}"""), Add.blank(), now, zone).first.set("in:title", JsonPrimitive("Lantern Coast")).setAll(Add.putTop(top, "Lantern Coast"))
        assertEquals("https://sg/logo.png", Add.pic(Add.fill(hit(FUTURE), retyped, now, zone).first, "art"))
        // picked for another title typed by hand: they go
        val wrong = Add.blank().setAll(Add.putTop(top, "Lantern"))
        assertEquals("", Add.pic(Add.fill(hit(FUTURE), wrong, now, zone).first, "art"))
    }

    @Test fun theColourReadsTheCoverThenTheBackdropThenTheScreenshot() {
        val d = Add.fill(hit(FUTURE), Add.blank(), now, zone).first
        assertEquals("https://example.com/wide.jpg", Add.colourSrc(d))
        assertEquals("https://sg/h.jpg", Add.colourSrc(d.setAll(Add.put("hero", "https://sg/h.jpg", "X"))))
        assertEquals("https://sg/c.jpg", Add.colourSrc(d.setAll(Add.put("hero", "https://sg/h.jpg", "X")).setAll(Add.put("cover", "https://sg/c.jpg", "X"))))
        assertEquals("", Add.colourSrc(Add.blank()))
    }

    @Test fun platformsReadAsThePickersNames() {
        assertEquals("PS5", Add.platName("PlayStation 5"))
        assertEquals("PS4", Add.platName("playstation 4"))
        assertEquals("PC", Add.platName("PC"))
        assertEquals("as RAWG wrote it otherwise", "Nintendo Switch", Add.platName("Nintendo Switch"))
    }

    @Test fun genresMapToOursAtMostFour() {
        val a = Json.parseToJsonElement("""[{"name":"Role-playing games (RPG)"},{"name":"Massively Multiplayer"},{"name":"arcade"},{"name":"Puzzle"},{"name":"Racing"},{"name":"Sports"}]""") as JsonArray
        val out = Add.mapGenres(a).split(", ")
        assertEquals("RPG", out[0])
        assertFalse("a genre that maps to nothing is left out", out.contains(""))
        assertEquals("Action", out[1])
        assertEquals(4, out.size)
        assertEquals("", Add.mapGenres(JsonArray(emptyList())))
    }

    @Test fun theSmallLineSaysTheYearOnce() {
        assertEquals("12 Mar 2027 · ~30h · MC 88 · Action, Role-playing games (RPG)", Add.smallLine(hit(FUTURE)))
        assertEquals("no date", Add.smallLine(hit("""{"id":1,"name":"Quiet"}""")))
        assertEquals("not a date", "no date · MC 70", Add.smallLine(hit("""{"id":1,"name":"Quiet","released":"soon","metacritic":70}""")))
    }

    @Test fun uidNeverTakesAnIdAGameHas() {
        val first = Add.uid(emptySet(), Random(5))
        assertTrue(Regex("^[a-z0-9]{7}$").matches(first))
        assertNotEquals(first, Add.uid(setOf(first), Random(5)))
    }

    @Test fun buildWritesTheGameAsTheWebSavesIt() {
        val d = Add.fill(hit(FUTURE), Add.blank(), now, zone).first.set("in:title", JsonPrimitive("  Lantern Coast  "))
        val o = Add.build(d, "n1", now, zone)
        assertEquals("Lantern Coast", o["title"]!!.jsonPrimitive.content)
        assertEquals("upcoming", o["state"]!!.jsonPrimitive.content)
        assertEquals(JsonPrimitive(7), o["hype"])
        assertEquals("no hours typed", 0.0, o["hours"]!!.jsonPrimitive.doubleOrNull)
        assertNull("only Playing now starts the clock", o["plAt"])
    }

    @Test fun addedIsThePhonesOwnDay() {
        // 21:30 UTC is already the next day in the UAE (the web's UTC date reads "yesterday")
        val late = Instant.parse("2026-10-27T21:30:00Z").toEpochMilli()
        assertEquals("2026-10-28", Add.build(Add.blank().set("in:title", JsonPrimitive("X")), "n", late, zone)["added"]!!.jsonPrimitive.content)
    }

    @Test fun competitiveHasNoHoursAndPlayingStartsTheClock() {
        val d = Add.blank().set("in:title", JsonPrimitive("X")).set("in:hours", JsonPrimitive("40")).set("comp", JsonPrimitive(true)).set("state", JsonPrimitive("playing"))
        val o = Add.build(d, "n", now, zone)
        assertEquals(0.0, o["hours"]!!.jsonPrimitive.doubleOrNull)
        assertEquals(JsonPrimitive(now), o["plAt"])
        val o2 = Add.build(d.set("comp", JsonPrimitive(false)), "n", now, zone)
        assertEquals(40.0, o2["hours"]!!.jsonPrimitive.doubleOrNull)
    }

    @Test fun noTitleAddsNothing() {
        assertNull(Add.add(lib, Add.blank(), now, zone, none))
        assertNull(Add.add(lib, Add.blank().set("in:title", JsonPrimitive("   ")), now, zone, none))
    }

    @Test fun anAddWritesTheGameAndOnlyTheSeatsThatMoved() {
        val d = Add.blank().set("in:title", JsonPrimitive("New One")).set("hype", JsonPrimitive(8))
        val a = Add.add(lib, d, now, zone, none, Random(1))!!
        val added = a.edits[Practice.ADDED] as JsonArray
        assertEquals(1, added.size)
        assertEquals("New One", a.game.title)
        // a (hype 9, ord 1) stays first; b (hype 8, a tie) stays second; the new game is third; c moves to 4
        assertEquals(3.0, a.game.o["ord"]!!.jsonPrimitive.doubleOrNull)
        val moved = a.edits[Practice.GAMES] as JsonObject
        assertEquals(setOf("c"), moved.keys)
        assertEquals(JsonPrimitive(4), (moved["c"] as JsonObject)["ord"])
        assertNull("not played: no record", a.edits[Practice.RECS])
    }

    @Test fun aPlayedAddGetsItsRecordAndASecondAddGoesLast() {
        val first = Add.add(lib, Add.blank().set("in:title", JsonPrimitive("One")), now, zone, none, Random(1))!!
        val cur: (String) -> JsonElement? = { first.edits[it] }
        val d = Add.blank().set("in:title", JsonPrimitive("Two")).set("state", JsonPrimitive("played"))
        val second = Add.add(lib, d, now, zone, cur, Random(2))!!
        val added = second.edits[Practice.ADDED] as JsonArray
        assertEquals(listOf("One", "Two"), added.map { (it as JsonObject)["title"]!!.jsonPrimitive.content })
        val rec = (second.edits[Practice.RECS] as JsonObject)[second.game.id] as JsonObject
        assertEquals("2026-10-27", rec["t"]!!.jsonPrimitive.content)
        assertEquals(0.0, rec["real"]!!.jsonPrimitive.doubleOrNull)
    }

    @Test fun laidPutsAnAddedGameLastWithLaterChangesOnIt() {
        val a = Add.add(lib, Add.blank().set("in:title", JsonPrimitive("New One")), now, zone, none, Random(1))!!
        val id = a.game.id
        val s0 = JsonObject(lib.state + a.edits)
        val laid = Practice.laid(JsonObject(s0 + (Practice.GAMES to Practice.fields(s0[Practice.GAMES], id, mapOf("hype" to JsonPrimitive(3))))))
        val games = (laid["games"] as JsonArray).map { it as JsonObject }
        assertEquals(id, games.last()["id"]!!.jsonPrimitive.content)
        assertEquals("an edit applies to an added game", JsonPrimitive(3), games.last()["hype"])
        assertNull("the practice key itself is gone", laid[Practice.ADDED])
        assertTrue((laid[Practice.CHANGED] as JsonArray).contains(JsonPrimitive(id)))
        val gone = Practice.laid(JsonObject(s0 + (Practice.GONE to Practice.gone(null, id, true))))
        assertFalse("a delete takes an added game away", (gone["games"] as JsonArray).any { (it as JsonObject)["id"]!!.jsonPrimitive.content == id })
    }

    @Test fun steamLinksAndBareIds() {
        assertEquals("1245620", Add.steamId("https://store.steampowered.com/app/1245620/Some_Game/"))
        assertEquals("620", Add.steamId(" https://steamcommunity.com/app/620 "))
        assertEquals("4000", Add.steamId("4000"))
        assertNull(Add.steamId("7"))
        assertNull(Add.steamId("https://example.com/app/123"))
        assertNull("a link id too long to be a number isn't one", Add.steamId("https://store.steampowered.com/app/123456789012345678901/"))
    }

    @Test fun typedHoursAreYours() {
        val d = Add.blank().set("in:title", JsonPrimitive("X")).set("in:hours", JsonPrimitive("25"))
        assertEquals(JsonPrimitive("me"), Add.build(d, "n", now, zone)["hrsSrc"])
        assertNull("none typed", Add.build(d.set("in:hours", JsonPrimitive("")), "n", now, zone)["hrsSrc"])
        assertNull("competitive keeps none", Add.build(d.set("comp", JsonPrimitive(true)), "n", now, zone)["hrsSrc"])
        assertNull("not a number", Add.build(d.set("in:hours", JsonPrimitive("-3")), "n", now, zone)["hrsSrc"])
    }

    @Test fun twoAddsBeforeTheCopyIsRebuiltNeverShareAPlace() {
        val first = Add.add(lib, Add.blank().set("in:title", JsonPrimitive("One")).set("hype", JsonPrimitive(8)), now, zone, none, Random(1))!!
        val cur: (String) -> JsonElement? = { first.edits[it] }
        // the same seed would draw the same id: the pending add's id is taken
        val second = Add.add(lib, Add.blank().set("in:title", JsonPrimitive("Two")).set("hype", JsonPrimitive(8)), now, zone, cur, Random(1))!!
        assertNotEquals(first.game.id, second.game.id)
        val laid = Library(Practice.laid(JsonObject(lib.state + second.edits)))
        val ords = laid.games.associate { it.id to it["ord"]!!.jsonPrimitive.doubleOrNull!!.toInt() }
        assertEquals("every place once: $ords", ords.size, ords.values.toSet().size)
        assertEquals("a tie lands below the first add", ords.getValue(first.game.id) + 1, ords.getValue(second.game.id))
    }

    @Test fun aDeletedGamesIdIsNeverReused() {
        val taken = Add.uid(emptySet(), Random(3))
        val cur: (String) -> JsonElement? = { if (it == Practice.GONE) JsonArray(listOf(JsonPrimitive(taken))) else null }
        val a = Add.add(lib, Add.blank().set("in:title", JsonPrimitive("X")), now, zone, cur, Random(3))!!
        assertNotEquals(taken, a.game.id)
    }
}

private val LIB = """
    {"games":[
       {"id":"a","title":"Starfall Lantern","state":"backlog","hype":9,"ord":1},
       {"id":"b","title":"Copper Meadow","state":"played","hype":8,"ord":2},
       {"id":"c","title":"Quiet Harbour","state":"upcoming","hype":5,"ord":3}
     ],"played":[],"duels":[]}
""".trimIndent()

private val FUTURE = """
    {"id":4021,"name":"Lantern Coast","released":"2027-03-12","background_image":"https://example.com/wide.jpg","playtime":30,"metacritic":88,
     "genres":[{"name":"Action"},{"name":"Role-playing games (RPG)"}],"tags":[],
     "platforms":[{"platform":{"name":"PlayStation 5"}},{"platform":{"name":"Nintendo Switch"}},{"platform":{"name":"PC"}},{"platform":{"name":"Xbox One"}},{"platform":{"name":"iOS"}}]}
""".trimIndent()

private val PAST = """{"id":0,"name":"Old Lantern","released":"2019-06-01","platforms":[]}"""
