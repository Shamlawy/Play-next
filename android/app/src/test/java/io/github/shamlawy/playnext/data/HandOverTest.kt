package io.github.shamlawy.playnext.data

import io.github.shamlawy.playnext.kit.Handed
import io.github.shamlawy.playnext.kit.Shared
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

/** What a share or a drop comes to: the game, a name for the search, or nothing. No network; made-up games. */
class HandOverTest {
    private val pages = HashMap<String, Pair<String, String>>()
    private val asked = ArrayList<String>()
    private val known = listOf("Copper Meadow", "Quiet Orbit", "Buy Now")

    @Before
    fun setUp() {
        Similar.forget()
        LinkName.get = { url, _ -> asked += "page"; pages.entries.firstOrNull { it.key in url }?.value ?: ("" to "") }
        Similar.rawgGet = { url ->
            val q = url.toHttpUrl().queryParameter("search").orEmpty()
            asked += q
            200 to """{"results":[${known.filter { Similar.same(it, q) >= .5 }.joinToString(",") { """{"id":7,"name":"$it","background_image":"https://media.rawg.io/b.jpg","released":"2025-01-02"}""" }}]}"""
        }
    }

    @After
    fun tearDown() { LinkName.forget(); Similar.forget() }

    private fun find(title: String, text: String, drop: Boolean = false, key: String = "k") = runBlocking { HandOver.find(Handed(title, text), key, drop) }
    private fun game(r: HandOver.Result) = (r as HandOver.Result.Found).x

    @Test fun aSharedTrailerIsItsGame() {
        val x = game(find("Copper Meadow - Official Launch Trailer | PS5 Games", "https://youtu.be/abc"))
        assertEquals("Copper Meadow", x.name)
        assertEquals("https://media.rawg.io/b.jpg", x.img)
        assertEquals("RAWG's record comes along, so an add needs no second lookup", "7", Backup.str(x.rawg?.get("id")))
        assertEquals("the page wasn't asked: the words were enough", listOf("Copper Meadow"), asked)
    }

    @Test fun aSteamLinkKeepsItsIdAndPictures() {
        val x = game(find("", "https://store.steampowered.com/app/123450/Copper_Meadow/"))
        assertEquals(123450L, x.st)
        assertTrue(x.img.endsWith("/123450/capsule_616x353.jpg"))
        assertEquals("RAWG's picture when Steam has none", "https://media.rawg.io/b.jpg", x.img2)
        // RAWG doesn't have it: Steam's own preview still opens
        val y = game(find("", "https://store.steampowered.com/app/99/Nobody_Knows_This/"))
        assertEquals("Nobody Knows This", y.name)
        assertNull(y.rawg)
    }

    @Test fun aBareLinkIsAskedWhatItsCalled() {
        pages["youtube.com/oembed"] = "application/json" to """{"title":"Quiet Orbit - Official Trailer"}"""
        assertEquals("Quiet Orbit", game(find("", "https://www.youtube.com/watch?v=abc", drop = true)).name)
        pages["appdetails?appids=777"] = "application/json" to """{"777":{"success":true,"data":{"name":"Quiet Orbit®"}}}"""
        assertEquals(777L, game(find("", "https://s.team/a/777")).st)
        pages["store.playstation.com"] = "text/html" to "<html><head><title data-x>\n Copper Meadow&trade; - PS4 &amp; PS5 Games | PlayStation (US)</title>"
        assertEquals("Copper Meadow", game(find("", "http://store.playstation.com/en-us/concept/1", drop = true)).name)
    }

    @Test fun aDroppedLinksOwnWordsComeAfterItsPage() {
        pages["example.com"] = "text/html" to "<title>Copper Meadow review</title>"
        assertEquals("the page's title, not the button's words", "Copper Meadow", game(find("Buy now", "https://example.com/r", drop = true)).name)
        // a share's title is the page's own: first
        assertEquals("Quiet Orbit", game(find("Quiet Orbit", "https://example.com/r")).name)
    }

    @Test fun theStartOfALongVideoTitle() {
        assertEquals("Quiet Orbit", game(find("Quiet Orbit (All Bosses) [4K 60]", "https://youtu.be/x")).name)
        assertEquals(listOf("Lantern - Part 2", "Lantern"), HandOver.tries("Lantern - Part 2"))
    }

    @Test fun whatItSaysWhenItCant() {
        assertEquals(HandOver.Result.Nameless, find("", "https://example.com/none"))
        assertEquals(HandOver.Result.Unsure("Some Unknown Thing"), find("Some Unknown Thing", ""))
        assertEquals("no key: Add's search says so", HandOver.Result.Unsure("Copper Meadow"), find("Copper Meadow", "", key = ""))
        assertEquals("a shared paragraph isn't a name", HandOver.Result.Nameless, find("", "word ".repeat(60)))
        Similar.rawgGet = { throw IOException("offline") }
        assertEquals(HandOver.Result.Offline("Copper Meadow"), find("Copper Meadow", ""))
        LinkName.get = { _, _ -> throw IOException("offline") }
        assertEquals(HandOver.Result.Offline(null), find("", "https://example.com/none"))
    }

    @Test fun aLongTitleStillNamesItsGame() {
        assertEquals("Quiet Orbit", game(find("Quiet Orbit review – " + "a very long line under the name ".repeat(5) + "| Some Site", "")).name)
    }

    @Test fun aSteamGameWithNoLatinLettersHasItsName() {
        pages["appdetails?appids=55"] = "application/json" to """{"55":{"success":true,"data":{"name":"静かな軌道"}}}"""
        val x = game(find("", "https://store.steampowered.com/app/55/_/"))
        assertEquals("静かな軌道", x.name)
        assertEquals(55L, x.st)
        pages.clear()
        assertEquals("never a preview without a name", HandOver.Result.Nameless, find("", "https://store.steampowered.com/app/55/_/"))
    }

    @Test fun rawgNotAnsweringIsAskedOnce() {
        Similar.rawgGet = { asked += "rawg"; throw IOException("slow") }
        assertEquals(HandOver.Result.Offline("Quiet Orbit (All Bosses)"), find("Quiet Orbit (All Bosses)", "https://example.com/r"))
        assertEquals("not its other names, nor the page after it", listOf("rawg"), asked)
    }

    @Test fun aPageThatDoesntAnswerLeavesTheWords() {
        LinkName.get = { _, _ -> throw IOException("gone") }
        assertEquals("Copper Meadow", game(find("Copper Meadow", "https://example.com/r", drop = true)).name)
    }

    @Test fun onlyPublicPagesOverHttps() {
        assertEquals("https://example.com/a?b=1", LinkName.web("http://example.com/a?b=1").toString())
        for (l in listOf("http://192.168.1.1/x", "http://router/x", "http://[::1]/x", "http://nas.local/x", "playnext://open", "")) assertNull(l, LinkName.web(l))
        assertNull("a picture has no title", runBlocking { pages["example.com"] = "image/png" to "<title>No</title>"; LinkName.find("https://example.com/a.png") })
        assertEquals(Shared("Copper Meadow"), runBlocking { pages["example.org"] = "text/html" to """<meta property="og:title" content="Copper Meadow">"""; LinkName.find("https://example.org/") })
        assertEquals("Rock & Roll’s \"One\" A", LinkName.plain("Rock &amp; Roll&rsquo;s&nbsp;&quot;One&quot; &#x41;"))
    }
}
