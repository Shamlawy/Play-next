package io.github.shamlawy.playnext.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.os.Looper
import android.view.DragEvent
import android.view.View
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.ArtNet
import io.github.shamlawy.playnext.data.Discover
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Kept
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.LinkName
import io.github.shamlawy.playnext.data.Screenshots
import io.github.shamlawy.playnext.data.Similar
import io.github.shamlawy.playnext.data.Suggest
import io.github.shamlawy.playnext.kit.Handed
import io.github.shamlawy.playnext.report.Reporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

/** A share and a drop on their way to the preview (Phase 4 piece 6): Android's real drag events, no network. Made-up games. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HandInTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = Instant.parse("2026-12-22T08:00:00Z").toEpochMilli()
    private val ready = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[{"id":"a","title":"Moonwell","state":"playing","ord":1,"date":"2026-01-01"}],"played":[],"duels":[]}""").jsonObject), now)

    @Suppress("UNCHECKED_CAST")
    private val state = Games::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(Games) as MutableStateFlow<Games.State>

    private fun key(v: String) = Games::class.java.getDeclaredField("rawg").apply { isAccessible = true }.set(Games, v)

    private val realArt = ArtNet.get
    private var nav by mutableStateOf(Nav())
    private var handed by mutableStateOf<Handed?>(null)
    private lateinit var view: View

    @Before
    fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        // a drop files its shape: nothing leaves the test
        Reporter.init(ApplicationProvider.getApplicationContext())
        Reporter.send = { true }
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        forget()
        Games.clock = { now }
        Games.zone = { ZoneId.of("UTC") }
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[]}""").jsonObject }
        Screenshots.rawgGet = { 200 to """{"results":[]}""" }
        ArtNet.get = { 200 to """{"results":[]}""" }
        Similar.rawgGet = { url ->
            val q = url.toHttpUrl().queryParameter("search")
            200 to if (q == null || "Copper" in q) (if (q != null) """{"results":[$GAME]}""" else GAME) else """{"results":[]}"""
        }
        LinkName.get = { _, _ -> "text/html" to "<title>Copper Meadow | Xbox</title>" }
        key("k")
        state.value = ready
    }

    @After
    fun tearDown() {
        forget()
        ArtNet.get = realArt
        key("")
        state.value = Games.State.Starting
        Games.clock = System::currentTimeMillis
        Games.zone = ZoneId::systemDefault
    }

    private fun forget() { HandIn.forget(); Discover.forget(); Kept.forget(); Suggest.forget(); Similar.forget(); Screenshots.forget(); LinkName.forget(); Deck.forget(); AddForm.clear(); AddForm.ask = null }

    private fun show(widths: String, start: Nav) {
        RuntimeEnvironment.setQualifiers(widths)
        nav = start
        rule.setContent {
            view = LocalView.current
            val games by Games.state.collectAsState()
            Frame(Look.of(ready.lib), Prefs.of(ready.lib), now = { now }) { Shell(nav, games, handed = handed, handedIn = { handed = null }, go = { nav = it }) }
        }
        rule.waitForIdle()
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(50)
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
        rule.waitForIdle()
    }

    private fun has(t: String) = rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun deck() = nav.overlay?.startsWith("deck:") == true

    /** Android's own drag event (its maker is hidden from apps, so it's called by its shape). */
    private fun drag(action: Int, clip: ClipData, desc: ClipDescription = clip.description): Boolean {
        val m = DragEvent::class.java.declaredMethods.filter { it.name == "obtain" }.maxBy { it.parameterCount }.apply { isAccessible = true }
        var f = 0
        val e = m.invoke(null, *m.parameterTypes.mapIndexed { i, t ->
            when (t) {
                Int::class.javaPrimitiveType -> if (i == 0) action else 0
                Float::class.javaPrimitiveType -> if (f++ < 2) 300f else 0f
                Boolean::class.javaPrimitiveType -> false
                ClipDescription::class.java -> desc
                ClipData::class.java -> clip.takeIf { action == DragEvent.ACTION_DROP }
                else -> null
            }
        }.toTypedArray()) as DragEvent
        var r = false
        rule.runOnUiThread { r = view.dispatchDragEvent(e) }
        return r
    }

    @Test fun aShareOpensItsPreviewOnAdd() {
        handed = Handed("Copper Meadow - Trailer", "https://youtu.be/x")
        show("w412dp-h915dp-xxhdpi", Nav("add"))
        waitFor("the preview opened: ${nav.stack}") { deck() }
        assertNull("taken once", handed)
        waitFor("on the game") { has("Copper Meadow") && has("Add to queue") }
        assertEquals("add", nav.tab)
    }

    @Test fun aShareWaitsForYourGames() {
        state.value = Games.State.Fetching()
        handed = Handed("Copper Meadow", "")
        show("w412dp-h915dp-xxhdpi", Nav("add"))
        rule.mainClock.advanceTimeBy(500)
        assertFalse(deck() || handed == null)
        state.value = ready
        waitFor("the preview once they're here") { deck() }
    }

    @Test fun anUnsureShareGoesToTheSearch() {
        handed = Handed("Paper Something", "")
        show("w412dp-h915dp-xxhdpi", Nav("add"))
        waitFor("its name is in Add's search") { AddForm.q == "Paper Something" && AddForm.ask == null }
        assertFalse(deck())
    }

    @Test fun anUnsureShareSaysSoWhenYouveLeftAdd() {
        handed = Handed("Paper Something", "")
        show("w412dp-h915dp-xxhdpi", Nav("home"))
        waitFor("it says so") { has("I couldn't tell which game that is") }
        assertNull("nothing waits to surprise you on Add", AddForm.ask)
        assertNull(handed)
    }

    @Test fun aShareIsKeptUntilItsGameIsFound() {
        val hold = java.util.concurrent.CountDownLatch(1)
        val real = Similar.rawgGet
        Similar.rawgGet = { u -> hold.await(); real(u) }
        handed = Handed("Copper Meadow", "")
        show("w412dp-h915dp-xxhdpi", Nav("add"))
        waitFor("it's being looked up") { HandIn.busy && has("Finding the game") }
        assertEquals("still kept", Handed("Copper Meadow", ""), handed)
        // your games changing meanwhile doesn't start it over
        state.value = ready.copy(copyAt = now + 1)
        rule.waitForIdle()
        assertTrue(HandIn.busy)
        hold.countDown()
        waitFor("its preview") { deck() && handed == null }
    }

    @Test fun yourNoteStaysUnderADroppedGame() {
        show("w859dp-h859dp-xxhdpi", Nav("home", listOf("note:a")))
        val clip = ClipData.newPlainText("", "Moonwell")
        Similar.rawgGet = { 200 to """{"results":[{"id":9,"name":"Moonwell","released":"2025-01-02"}]}""" }
        drag(DragEvent.ACTION_DRAG_STARTED, clip)
        drag(DragEvent.ACTION_DRAG_ENTERED, clip)
        drag(DragEvent.ACTION_DRAG_LOCATION, clip)
        assertTrue(drag(DragEvent.ACTION_DROP, clip))
        waitFor("the preview is over the note") { deck() && has("In your library") }
        rule.mainClock.advanceTimeBy(500)
        rule.onNode(hasText("In your library", substring = true)).performClick()
        waitFor("the preview closed") { !deck() }
        assertTrue("the note didn't: ${nav.stack}", "note:a" in nav.stack)
    }

    @Test fun aLinkDroppedOnAnyScreen() {
        show("w859dp-h859dp-xxhdpi", Nav("home"))
        val clip = ClipData.newPlainText("", "Buy now\nhttps://www.xbox.com/games/store/x/1")
        assertTrue("words and links are taken", drag(DragEvent.ACTION_DRAG_STARTED, clip))
        drag(DragEvent.ACTION_DRAG_ENTERED, clip)
        drag(DragEvent.ACTION_DRAG_LOCATION, clip)
        waitFor("the sign says so") { has("Drop to open the game") }
        rule.mainClock.advanceTimeBy(300)
        rule.onRoot().captureRoboImage("src/test/screenshots/drop-859.png")
        assertTrue(drag(DragEvent.ACTION_DROP, clip))
        drag(DragEvent.ACTION_DRAG_ENDED, clip)
        waitFor("the preview opened where you were") { deck() && nav.tab == "home" }
        waitFor("the sign is gone") { !has("Drop to open the game") && !has("Finding the game") }
    }

    /** Pictures are read since android-v64 (CameraSheetTest); anything else that has no words isn't taken. */
    @Test fun aSoundFileIsLeftAlone() {
        show("w859dp-h859dp-xxhdpi", Nav("home"))
        val clip = ClipData(ClipDescription("", arrayOf("audio/mpeg")), ClipData.Item("x"))
        drag(DragEvent.ACTION_DRAG_STARTED, clip)
        drag(DragEvent.ACTION_DRAG_LOCATION, clip)
        rule.waitForIdle()
        assertFalse(HandIn.over)
    }

    @Test fun whatsInADrop() {
        assertTrue(Drops.toPage("https://example.com/games/copper.meadow"))
        assertFalse(Drops.toPage("https://example.com/a/box.JPG?w=400") || Drops.toPage("data:image/png;base64,xx"))
        val a = Drops.handed(listOf(Drops.Item("https://example.com/q", "<p><a href=\"https://example.com/q\"><b>Copper</b> Meadow</a>", null)))!!
        assertEquals("Copper Meadow" to "https://example.com/q", a.title to a.link)
        assertEquals("https://example.com/q", Drops.handed(listOf(Drops.Item(null, null, "https://example.com/q")))!!.link)
        val b = Drops.handed(listOf(Drops.Item("Copper Meadow", "<a href='https://example.com/q?a=1&amp;b=2'>Copper <i>Meadow</i></a>", null)))!!
        assertEquals("Copper Meadow" to "Copper Meadow https://example.com/q?a=1&b=2", b.title to b.text)
        val c = Drops.handed(listOf(Drops.Item("Copper Meadow by Studio Ember", "Copper Meadow by <a href='https://example.com/ember'>Studio Ember</a>", null)))!!
        assertEquals("a link inside the words doesn't speak for them", Handed("", "Copper Meadow by Studio Ember"), c)
        assertNull(Drops.handed(listOf(Drops.Item(null, null, "content://x/1"))))
        assertEquals("words and a link (youtube)", Drops.kind(Handed("Copper Meadow", "https://www.youtube.com/watch?v=1")))
        assertEquals("a link (another site)", Drops.kind(Handed("", "https://example.com/secret")))
        assertEquals("words", Drops.kind(Handed("Copper Meadow", "")))
    }

    private companion object {
        const val GAME = """{"id":7,"name":"Copper Meadow","released":"2025-01-02","description_raw":"A slow walk home.","genres":[{"name":"Adventure"}]}"""
    }
}
