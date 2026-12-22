package io.github.shamlawy.playnext.ui

import android.app.Application
import android.os.Looper
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Kept
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Practice
import io.github.shamlawy.playnext.data.Screenshots
import io.github.shamlawy.playnext.data.Similar
import io.github.shamlawy.playnext.data.SimilarTest
import io.github.shamlawy.playnext.data.Suggest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

/**
 * Phase 2 piece 4's Similar sheet on the screen: your games most like one (how alike, each opens its page), Steam
 * players' picks asked as it opens (one you have says so), the trailer, and "show them in the Queue" lighting the
 * Queue's "Like" tab. Made-up games.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SimilarSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = Instant.parse("2026-11-15T08:00:00Z").toEpochMilli()

    @Suppress("UNCHECKED_CAST")
    private val state = field("_state") as MutableStateFlow<Games.State>
    private fun field(name: String): Any? = Games::class.java.getDeclaredField(name).apply { isAccessible = true }.get(Games)
    private fun put(name: String, v: Any?) = Games::class.java.getDeclaredField(name).apply { isAccessible = true }.set(Games, v)

    private val backup = "{\"rk\":\"\"}\n" + SimilarTest.LIB.replace("{\"games\":", "{\"theme\":\"midnight\",\"duels\":[],\"games\":")
    private var asked = 0

    @Before
    fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        RuntimeEnvironment.setQualifiers("w412dp-h915dp-xxhdpi")
        // pictures decode on the test's own thread (L281): a slow machine never shoots blank tiles
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext()).coroutineContext(Dispatchers.Unconfined).build())
        Games.clock = { now }
        Games.zone = { ZoneId.of("UTC") }
        // start from no practice changes: an earlier class's leftover delete once hid a game here (56% instead of 53%)
        put("practice", emptyMap<String, Any>())
        put("day", null)
        val lib = Games::class.java.getDeclaredMethod("build", String::class.java).apply { isAccessible = true }.invoke(Games, backup) as Library
        state.value = Games::class.java.getDeclaredMethod("ready", Library::class.java, Long::class.javaPrimitiveType).apply { isAccessible = true }
            .invoke(Games, lib, now - 3_600_000L) as Games.State.Ready
        Similar.post = { asked++; SimilarTest.ANSWER }
        Kept.forget(); Suggest.forget()
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[]}""").jsonObject }
        // Nexi's picks: no RAWG key here, so the names come without pictures
        Similar.ask = { aiAsked++; """{"games":[{"name":"Velvet Lantern","why":"Same moody maps"},{"name":"Glass Road","why":"you have it"}]}""" }
    }

    private var aiAsked = 0

    @After
    fun tearDown() {
        (field("tick") as Job?)?.cancel()
        put("day", null)
        put("practice", emptyMap<String, Any>())
        put("rawg", "")
        Kept.forget(); Suggest.forget(); Screenshots.forget()
        Deck.forget()
        state.value = Games.State.Starting
        Games.clock = System::currentTimeMillis
        Games.zone = ZoneId::systemDefault
        Similar.forget()
        SingletonImageLoader.reset()
    }

    private var nav by mutableStateOf(Nav("games", listOf("similar:a")))

    private fun show(start: List<String>) {
        nav = Nav("games", start)
        rule.setContent {
            val games by Games.state.collectAsState()
            val lib = (games as Games.State.Ready).lib
            Frame(Look.of(lib), Prefs.of(lib), now = { now }) { Shell(nav, games, go = { nav = it }) }
        }
        rule.waitForIdle()
    }

    /**
     * Until [ok], 50 ms of the test's clock at a time. The clock holds still for each look: on its own a look runs every
     * animation out (about a second), so the 2.4 s line at the foot could be gone before it was ever checked (L364).
     */
    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        rule.mainClock.autoAdvance = false
        try {
            while (!ok()) {
                shadowOf(Looper.getMainLooper()).idle()
                rule.mainClock.advanceTimeBy(50)
                if (System.currentTimeMillis() >= end) throw AssertionError("$what; on screen: ${texts()}")
                Thread.sleep(20)
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.mainClock.advanceTimeBy(100)
    }

    /** Every text on screen, unmerged, for a failure's message (CI's report can't be read from a cloud chat). */
    private fun texts(): String {
        val out = mutableListOf<String>()
        fun walk(n: androidx.compose.ui.semantics.SemanticsNode) {
            n.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.forEach { out += it.text }
            n.children.forEach(::walk)
        }
        walk(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return out.joinToString(" | ")
    }

    private fun has(text: String) = rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun said(text: String) = rule.onAllNodes(hasContentDescription(text, substring = true)).fetchSemanticsNodes().isNotEmpty()

    @Test fun yourGamesLikeItThenSteamsPicks() {
        show(listOf("similar:a"))
        assertTrue(has("Like Moonwell"))
        assertTrue("how alike, in the strip; on screen: ${texts()}", has("Glass Road · 53%"))
        waitFor("Steam's picks came in") { has("Tactics of the Tide") }
        assertEquals("asked once", 1, asked)
        assertTrue(has("Steam players who like Moonwell love this · both Souls-like"))
        assertTrue("one you have says so", has("In your library ›"))
        assertTrue("the others offer their trailer", said("Trailer for Tactics of the Tide") && said("Trailer for Northbound"))
        assertTrue(has("Watch the Moonwell trailer"))
        rule.onRoot().captureRoboImage("src/test/screenshots/similar-412.png")
    }

    @Test fun nexisPicksBetweenYourGamesAndSteams() {
        show(listOf("similar:a"))
        assertTrue(has("Picked by Nexi"))
        waitFor("Nexi's picks came in") { has("Velvet Lantern") }
        assertEquals("asked once", 1, aiAsked)
        assertTrue(has("Same moody maps"))
        assertFalse("a game you have isn't picked", has("you have it"))
        assertTrue(said("Trailer for Velvet Lantern"))
    }

    @Test fun nexisPicksFailingSaySo() {
        Similar.ask = { throw io.github.shamlawy.playnext.data.Recap.HelperError("The helper said 500") }
        show(listOf("similar:a"))
        waitFor("the failure is said") { has("Couldn't find new ones right now (The helper said 500).") }
    }

    @Test fun showThemInTheQueueLightsTheLikeTab() {
        show(listOf("similar:a"))
        rule.onNodeWithText("show them in the Queue").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals("the sheet closed", emptyList<String>(), nav.stack)
        assertEquals("queue", nav.views["games"])
        rule.onNodeWithText("Like Moonwell").performScrollTo()
        // the Like tab is the lit one (on All its chip is there too, just not selected; L305: found by its description)
        assertEquals("the Like tab is lit", 1, rule.onAllNodes(hasContentDescription("Like Moonwell", substring = true) and isSelected()).fetchSemanticsNodes().size)
        assertTrue("its game", has("Glass Road"))
        assertFalse("games not like it are left out", has("Harbour Lights") || has("Tin Crown"))
    }

    @Test fun aGameInTheStripOpensItsPage() {
        show(listOf("similar:a"))
        rule.onNodeWithText("Glass Road · 53%").performClick()
        // the sheet closes, then the page opens 320 ms later
        waitFor("its page opened") { nav.stack == listOf("game:b") }
    }

    // ---- the cards' add, not for me and preview (Phase 4 piece 4) ----

    /** RAWG knows every pick by its own name, with a story. */
    private fun rawg() {
        put("rawg", "k1")
        Similar.rawgGet = { url ->
            val u = url.toHttpUrl()
            val q = u.queryParameter("search")
            200 to if (q != null) """{"results":[{"id":${q.length},"name":"$q","released":"2024-05-06","genres":[{"name":"Strategy"}]}]}"""
            else if (u.encodedPath.endsWith("/screenshots")) """{"results":[]}"""
            else """{"id":1,"name":"${names[u.pathSegments.last().toInt()]}","released":"2024-05-06","metacritic":81,"playtime":14,"genres":[{"name":"Strategy"},{"name":"Indie"}],"platforms":[{"platform":{"name":"PC"}},{"platform":{"name":"Nintendo Switch"}}],"description_raw":"$STORY"}"""
        }
    }

    private val names = listOf("Velvet Lantern", "Tactics of the Tide", "Northbound", "Moonwell").associateBy { it.length }
    private fun added() = Practice.addedIds(Games.practiced(Practice.ADDED)).size
    private fun click(label: String) = rule.onNode(hasContentDescription(label)).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)

    @Test fun aCardsPlusAddsItAndYouStay() {
        rawg()
        show(listOf("similar:a"))
        waitFor("Steam's picks came in") { said("Add Tactics of the Tide") }
        click("Add Tactics of the Tide")
        waitFor("it's in the queue") { has("Tactics of the Tide is in the queue") }
        assertEquals(1, added())
        assertEquals("the sheet is still there", listOf("similar:a"), nav.stack)
        waitFor("its card says it's yours") { !said("Add Tactics of the Tide") && !said("Trailer for Tactics of the Tide") }
    }

    @Test fun swipedLeftACardIsGoneForGoodAndRightItsAdded() {
        rawg()
        show(listOf("similar:a"))
        waitFor("Steam's picks came in") { has("Northbound") && has("Tactics of the Tide") }
        fun swipe(name: String, dir: Int) {
            // one touch a frame, as a finger does it: the card moves in between, and its drag must still count every step (L342)
            val card = rule.onNode(hasText(name) and hasClickAction()).performScrollTo()
            val x0 = card.fetchSemanticsNode().positionInRoot.x
            card.performTouchInput { down(center) }
            repeat(10) { card.performTouchInput { moveBy(androidx.compose.ui.geometry.Offset(dir * 36f, 0f)) }; rule.mainClock.advanceTimeByFrame() }
            assertEquals("the card is where the finger is", dir * 360f, card.fetchSemanticsNode().positionInRoot.x - x0, 60f)
            card.performTouchInput { up() }
            rule.mainClock.advanceTimeBy(500)
        }
        swipe("Northbound", -1)
        waitFor("gone") { !has("Northbound") }
        assertTrue(Kept.nope(Similar.key("Northbound")))
        assertEquals("a swipe never opens the preview", listOf("similar:a"), nav.stack)
        swipe("Tactics of the Tide", 1)
        waitFor("added") { has("Tactics of the Tide is in the queue") }
        assertEquals(1, added())
        assertTrue("its card is back in its place", has("Tactics of the Tide"))
    }

    /** A made-up screenshot: a sky, a hill and a light. */
    private fun shot(hue: Float): String {
        val b = android.graphics.Bitmap.createBitmap(320, 180, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(0f, 0f, 0f, 180f, android.graphics.Color.HSVToColor(floatArrayOf(hue, .7f, .35f)), android.graphics.Color.HSVToColor(floatArrayOf(hue + 40f, .5f, .9f)), android.graphics.Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 320f, 180f, p)
        p.shader = null
        p.color = android.graphics.Color.WHITE
        c.drawCircle(230f, 60f, 18f, p)
        p.color = android.graphics.Color.HSVToColor(floatArrayOf(hue, .8f, .2f))
        c.drawOval(-60f, 110f, 260f, 300f, p)
        val out = java.io.ByteArrayOutputStream()
        b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray())
    }

    private fun openDeck(widths: String, more: () -> Unit = {}) {
        rawg()
        more()
        val shots = listOf(200f, 20f, 280f).joinToString(",") { """{"s":"st","r":"shot","u":"${shot(it)}"}""" }
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[$shots]}""").jsonObject }
        RuntimeEnvironment.setQualifiers(widths)
        show(listOf("similar:a"))
        waitFor("Steam's picks came in") { has("Tactics of the Tide") }
        rule.onNode(hasText("Tactics of the Tide") and hasClickAction()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(800)
        assertEquals(listOf("similar:a", "deck"), nav.stack.map { if (it.startsWith("deck:")) "deck" else it })
        waitFor("the story landed") { has("Every ten turns") }
        rule.mainClock.advanceTimeBy(800)
    }

    @Test fun thePreviewDeckFolded() {
        openDeck("w412dp-h915dp-xxhdpi")
        assertTrue("on the card you tapped", has("2 of 3"))
        assertTrue(has("Metacritic 81") && has("~14h") && has("2024"))
        rule.onRoot().captureRoboImage("src/test/screenshots/deck-412.png")
        // looking on: the last one, then back
        click("Next")
        waitFor("Northbound") { has("3 of 3") }
        click("Previous")
        waitFor("the one before") { has("2 of 3") }
        // not for me: gone, and the next one
        rule.onNodeWithText("Not for me").performClick()
        waitFor("the next one") { has("3 of 3") }
        assertTrue(Kept.nope(Similar.key("Tactics of the Tide")))
        // the last one added: the deck closes after it, onto the sheet
        rule.onNodeWithText("Add to queue").performClick()
        waitFor("added") { has("Northbound is in the queue") }
        waitFor("the deck closed") { nav.stack == listOf("similar:a") }
        assertEquals(1, added())
    }

    @Test fun steppingOnWhileTheNextOneIsFetchedAheadStillShowsItsStory() {
        // the next one's lookup hangs until told, and can't be stopped half-way (as a real call); set before the deck opens,
        // since the fetch-ahead starts 900 ms in
        val gate = java.util.concurrent.CountDownLatch(1)
        val asked = java.util.concurrent.atomic.AtomicInteger()
        openDeck("w412dp-h915dp-xxhdpi") {
            val real = Similar.rawgGet
            Similar.rawgGet = { url -> if ("Northbound" in url) { asked.incrementAndGet(); gate.await() }; real(url) }
        }
        waitFor("fetched ahead") { asked.get() > 0 }
        click("Next")
        rule.mainClock.advanceTimeBy(400)
        assertTrue(has("3 of 3") && has("Getting screenshots"))
        gate.countDown()
        waitFor("its story landed") { has("Every ten turns") }
    }

    @Test fun thePreviewDeckUnfolded() {
        openDeck("w859dp-h859dp-xxhdpi")
        rule.onRoot().captureRoboImage("src/test/screenshots/deck-859.png")
        rule.onAllNodes(hasContentDescription("Close")).onLast().performClick()
        waitFor("closed onto the sheet") { nav.stack == listOf("similar:a") }
    }

    @Test fun oneYouHaveOpensItsPageFromTheDeck() {
        rawg()
        show(listOf("similar:a"))
        waitFor("Steam's picks came in") { has("In your library ›") }
        rule.onNode(hasText("Harbour Lights") and hasClickAction() and hasText("In your library ›").not()).performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(800)
        rule.onNode(hasText("In your library") and hasClickAction()).performClick()
        waitFor("the deck and the sheet closed, its page opened: ${nav.stack}") { nav.stack == listOf("game:e") }
    }

    private companion object {
        const val STORY = "Every ten turns the tide comes in and the map you fought for goes under. Plan the retreat before the attack, leave the slow ones on high ground, and never trust a beach. Eight captains, forty islands and one long storm between you and home, with a crew that remembers who you left behind and says so."
    }
}
