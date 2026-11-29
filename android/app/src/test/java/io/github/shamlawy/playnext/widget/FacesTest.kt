package io.github.shamlawy.playnext.widget

import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Nexi
import io.github.shamlawy.playnext.data.Queue
import io.github.shamlawy.playnext.data.Rank
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** What the four widgets say (widget/Faces.kt), on made-up games, at noon in Dubai. */
class FacesTest {
    private val zone = ZoneId.of("Asia/Dubai")
    private val now = Instant.parse("2026-11-07T08:00:00Z").toEpochMilli()

    private fun faces(games: String, played: String = "[]", extra: String = ""): Faces {
        val lib = Library(Json.parseToJsonElement("""{"games":[$games],"played":$played,"duels":[]$extra}""").jsonObject)
        val rk = Rank(lib, now, zone)
        val q = Queue(lib, rk, now, zone)
        return Faces(q, Nexi(lib, rk, now, zone), now, zone)
    }

    private val three = """{"id":"a","title":"Ninefold Gate","state":"upcoming","date":"2026-11-14","hype":9},
        {"id":"b","title":"Copper Meadow","state":"upcoming","date":"2026-11-10","hype":5},
        {"id":"c","title":"Quiet Harbour","state":"backlog","date":"2025-01-01","hours":12,"hype":7}"""

    @Test fun playNextIsOnDecksFirstAndTop3StartsWithIt() {
        val f = faces(three)
        val p = f.pick!!
        assertEquals("Play this next", p.kick)
        assertEquals("Top 3's #1 is the Play next widget's game", p.g.id, f.top.first().g.id)
        assertEquals(3, f.top.size)
        assertEquals(listOf("#1", "#2", "#3"), f.top.map { it.kick })
        assertTrue("the headline is the Queue card's own", p.head.isNotEmpty())
    }

    @Test fun theCountdownIsTheNextRelease() {
        val c = faces(three).count!!
        assertEquals("Copper Meadow", c.g.title)
        assertEquals("3", c.big)
        assertEquals("days", c.unit)
        assertEquals("Out in 3 days", c.line)
    }

    @Test fun outTodayWinsAndTomorrowIsOneDay() {
        val today = faces("""{"id":"a","title":"Ninefold Gate","state":"upcoming","date":"2026-11-07"},
            {"id":"b","title":"Copper Meadow","state":"upcoming","date":"2026-11-08"}""").count!!
        assertEquals("Ninefold Gate", today.g.title)
        assertEquals("", today.big)
        assertEquals("Out today", today.line)
        val tomorrow = faces("""{"id":"b","title":"Copper Meadow","state":"upcoming","date":"2026-11-08"}""").count!!
        assertEquals("1", tomorrow.big)
        assertEquals("day", tomorrow.unit)
        assertEquals("Out tomorrow", tomorrow.line)
    }

    @Test fun nothingAheadShowsTheLatestDatedAndNothingDatedIsNull() {
        val out = faces("""{"id":"c","title":"Quiet Harbour","state":"backlog","date":"2025-01-01"}""").count!!
        assertEquals("Out now", out.line)
        assertNull(faces("""{"id":"c","title":"Quiet Harbour","state":"backlog"}""").count)
        assertNull("a played game never counts down", faces("""{"id":"a","title":"Ninefold Gate","state":"upcoming","date":"2026-11-14"}""", """[{"id":"a","real":8}]""").count)
    }

    @Test fun nexiSaysHomesLineInHisVoice() {
        val s = faces(three, extra = ""","nxPersona":"butler","userName":"Sam"""").say
        assertEquals("May I suggest ", s.before)
        assertEquals(faces(three).pick!!.g.id, s.g!!.id)
        assertEquals(" next, Sam.", s.after)
        val none = faces("").say
        assertEquals(Nexi.NO_PICK, none.before)
        assertNull(none.g)
    }

    @Test fun aReleaseDayIsAParty() {
        val s = faces("""{"id":"a","title":"Ninefold Gate","state":"upcoming","date":"2026-11-07"}""").say
        assertTrue(s.party)
        assertEquals("Ninefold Gate is OUT today! Party time!", s.before)
    }

    @Test fun eachWidgetOpensItsOwnPlace() {
        val g = faces(three).pick!!.g
        assertEquals("playnext://open?nudge=game&g=" + g.id, Faces.link(Faces.Kind.Next, g))
        assertEquals("playnext://open?nudge=release&g=" + g.id, Faces.link(Faces.Kind.Count, g))
        assertEquals("playnext://open?nudge=home", Faces.link(Faces.Kind.Nexi, null))
        assertEquals("playnext://open?nudge=queue", Faces.link(Faces.Kind.Top, null))
        assertEquals("the router opens that game's page", io.github.shamlawy.playnext.ui.Route.Game(g.id), io.github.shamlawy.playnext.Links.route(Faces.link(Faces.Kind.Next, g)))
    }
}
