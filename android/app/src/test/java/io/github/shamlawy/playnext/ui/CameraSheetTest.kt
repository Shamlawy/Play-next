package io.github.shamlawy.playnext.ui

import android.Manifest
import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.net.Uri
import android.os.Looper
import android.view.DragEvent
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.ArtNet
import io.github.shamlawy.playnext.data.Discover
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Kept
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.OcrLine
import io.github.shamlawy.playnext.data.Screenshots
import io.github.shamlawy.playnext.data.Similar
import io.github.shamlawy.playnext.data.Suggest
import io.github.shamlawy.playnext.report.Reporter
import kotlinx.coroutines.delay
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

/**
 * Add's camera in the app (Phase 4 piece 8): the button opens it, it asks before Android does, the game it's sure of
 * opens its preview, not sure offers a few, and a dropped picture is read. The viewfinder is a drawn box saying made-up
 * lines; no camera, no reader, no network.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [36])
class CameraSheetTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = Instant.parse("2026-12-22T08:00:00Z").toEpochMilli()
    private val ready = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[{"id":"a","title":"Paper Kites","state":"playing","ord":1,"date":"2026-01-01"}],"played":[],"duels":[]}""").jsonObject), now)

    @Suppress("UNCHECKED_CAST")
    private val state = Games::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(Games) as MutableStateFlow<Games.State>

    private fun key(v: String) = Games::class.java.getDeclaredField("rawg").apply { isAccessible = true }.set(Games, v)

    private val realArt = ArtNet.get
    private val realEye = Eye.of
    private var nav by mutableStateOf(Nav())
    private lateinit var view: View

    /** What the box in front of the camera says; empty = nothing readable. */
    @Volatile private var box = listOf<OcrLine>()
    @Volatile private var running = false
    @Volatile private var broken = false
    @Volatile private var silent = false
    private var searches = java.util.concurrent.atomic.AtomicInteger()

    private fun line(t: String, top: Int, h: Int) = OcrLine(t, 100f, top.toFloat(), 600f, h.toFloat())
    private fun game(id: Int, name: String, added: Int, year: Int = 2024) = """{"id":$id,"slug":"g$id","name":"$name","released":"$year-01-01","background_image":"","added":$added,"platforms":[{"platform":{"name":"PC"}}],"genres":[{"name":"Adventure"}],"tags":[]}"""

    private val fake = object : Eye {
        @Composable
        override fun View(modifier: Modifier, on: Boolean, light: Boolean, seen: (List<OcrLine>) -> Unit, ready: (Boolean) -> Unit, failed: (String) -> Unit) {
            val say by rememberUpdatedState(seen)
            LaunchedEffect(on) {
                running = on
                if (!on) return@LaunchedEffect
                if (broken) { failed("Test"); return@LaunchedEffect }
                ready(true)
                try { while (true) { if (!silent) say(box); delay(350) } } finally { running = false }
            }
            // a drawn box on a shelf, so the words over it can be judged
            Box(modifier.background(Brush.verticalGradient(listOf(Pn.steel, Pn.volt2, Pn.steel))), contentAlignment = Alignment.TopCenter) {
                BasicText("Copper\nMeadow", Modifier.fillMaxSize().then(Modifier), style = Type.sheetTitle.copy(fontSize = 64.sp, lineHeight = 74.sp, color = Pn.white, textAlign = TextAlign.Center))
            }
        }
    }

    @Before
    fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        Reporter.init(ApplicationProvider.getApplicationContext())
        Reporter.send = { true }
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        forget()
        Eye.of = fake
        Games.zone = { ZoneId.of("UTC") }
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[]}""").jsonObject }
        Screenshots.rawgGet = { 200 to """{"results":[]}""" }
        ArtNet.get = { 200 to """{"results":[]}""" }
        Similar.rawgGet = { url ->
            val q = url.toHttpUrl().queryParameter("search")
            if (q != null) searches.incrementAndGet()
            200 to when {
                q == null -> game(1, "Copper Meadow", 900)
                q.contains("copper", true) -> """{"results":[${game(1, "Copper Meadow", 900)}]}"""
                "Moonwell" in q -> """{"results":[${game(4, "Moonwell 4", 900, 2005)},${game(5, "Moonwell 4", 700, 2023)},${game(6, "Moonwell 4: The Long Way Round", 20, 2014)}]}"""
                else -> """{"results":[]}"""
            }
        }
        key("k")
        state.value = ready
        allow(true)
    }

    @After
    fun tearDown() {
        forget()
        Eye.of = realEye
        ArtNet.get = realArt
        key("")
        state.value = Games.State.Starting
        Games.clock = System::currentTimeMillis
        Games.zone = ZoneId::systemDefault
    }

    /** No practice changes either: a game another test added would say "In your library" here (L309). */
    private fun forget() { Games::class.java.getDeclaredField("practice").apply { isAccessible = true }.set(Games, emptyMap<String, Any>()); HandIn.forget(); BoxReader.forget(); CameraHold.tapped = false; Discover.forget(); Kept.forget(); Suggest.forget(); Similar.forget(); Screenshots.forget(); Deck.forget(); AddForm.clear(); AddForm.ask = null }

    private fun allow(yes: Boolean) {
        val app = shadowOf(ApplicationProvider.getApplicationContext<Application>())
        if (yes) app.grantPermissions(Manifest.permission.CAMERA) else app.denyPermissions(Manifest.permission.CAMERA)
    }

    private fun show(start: Nav = Nav("add"), width: Int = 412) {
        RuntimeEnvironment.setQualifiers(if (width < 600) "w${width}dp-h915dp-xxhdpi" else "w${width}dp-h1000dp-xxhdpi")
        nav = start
        rule.setContent {
            view = LocalView.current
            val games by Games.state.collectAsState()
            // the camera's clock is the test's: a picture every 350 ms of it
            Frame(Look.of(ready.lib), Prefs.of(ready.lib), now = { now + rule.mainClock.currentTime }) { Shell(nav, games, go = { nav = it }) }
        }
        rule.waitForIdle()
    }

    private fun open(width: Int = 412) {
        show(width = width)
        rule.onNodeWithContentDescription("Add a game with the camera").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        assertEquals("camera", nav.overlay)
    }

    private fun words() = rule.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("any") { true }).fetchSemanticsNodes().flatMap { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Text) { emptyList() } }.map { it.text }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!ok()) {
            shadowOf(Looper.getMainLooper()).idle()
            rule.mainClock.advanceTimeBy(50)
            if (System.currentTimeMillis() >= end) throw AssertionError("$what; on screen: ${words()}")
            Thread.sleep(8)
        }
    }

    private fun has(t: String) = rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty()
    private fun deck() = nav.overlay?.startsWith("deck:") == true

    @Test fun aBoxOpensItsPreviewByItself() {
        rule.mainClock.autoAdvance = false
        box = listOf(line("COPPER MEADOW", 300, 90), line("Nintendo Switch 2", 20, 40))
        open()
        waitFor("sure: ${nav.stack}") { deck() }
        waitFor("on the game") { has("Copper Meadow") && has("Add to queue") }
        assertEquals("one search for it", 1, searches.get())
        waitFor("the camera rests under the preview") { !running }
        // closed without adding: the camera looks on, and the same box stays closed
        rule.onNodeWithContentDescription("Close").performClick()
        waitFor("back to the camera: ${nav.stack}") { nav.overlay == "camera" && running }
        rule.mainClock.advanceTimeBy(6_000)
        assertEquals("camera", nav.overlay)
    }

    @Test fun addingItClosesTheCameraToo() {
        rule.mainClock.autoAdvance = false
        box = listOf(line("COPPER MEADOW", 300, 90))
        open()
        waitFor("sure") { deck() && has("Add to queue") }
        rule.mainClock.advanceTimeBy(600)
        rule.onNodeWithText("Add to queue").performClick()
        waitFor("both closed: ${nav.stack}") { nav.stack.isEmpty() }
        assertEquals("add", nav.tab)
        assertFalse(running)
    }

    @Test fun notSureOffersAFewAndAPickOpensIt() {
        rule.mainClock.autoAdvance = false
        box = listOf(line("Moonwell 4", 300, 90))
        open()
        waitFor("offered") { has("Is it one of these?") }
        assertEquals("camera", nav.overlay)
        rule.onNodeWithText("2023", substring = true).performClick()
        waitFor("its preview") { deck() && has("Add to queue") }
        // the camera sees another box in the moment before it stops: no second preview over this one
        box = listOf(line("COPPER MEADOW", 300, 90))
        repeat(60) { rule.mainClock.advanceTimeBy(50); shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(4) }
        assertEquals(1, nav.stack.count { it.startsWith("deck:") })
        // passing a wrong one by says nothing about it
        assertTrue(has("Not this one"))
        rule.onNodeWithText("Not this one").performClick()
        waitFor("back to the camera") { nav.overlay == "camera" }
        assertFalse(Kept.nope(Similar.key("Moonwell 4")))
    }

    @Test fun theSearchTakesWhatWasRead() {
        rule.mainClock.autoAdvance = false
        box = listOf(line("Unheard Of Thing", 300, 90))
        open()
        waitFor("offered") { has("I can't tell which game that is") }
        rule.onNodeWithText("Search instead").performClick()
        waitFor("typed into Add: ${AddForm.q}") { nav.stack.isEmpty() && AddForm.q == "Unheard Of Thing" }
    }

    @Test fun itSaysWhatItDoesBeforeAndroidAsks() {
        allow(false)
        open()
        assertTrue(has("The name is read on your phone") && has("the picture is never uploaded") && has("Google's reader only counts"))
        assertTrue(has("Turn on the camera"))
        assertFalse(running)
        rule.onNodeWithText("Search instead").performClick()
        rule.mainClock.advanceTimeBy(400)
        rule.waitForIdle()
        assertTrue(nav.stack.isEmpty())
        assertNull(AddForm.ask)
    }

    @Test fun aCameraThatDoesNotOpenSaysSo() {
        broken = true
        open()
        waitFor("said") { has("The camera didn't open") }
    }

    /** Android closed the app in the background with the camera open: it never starts by itself. */
    @Test fun aStepBroughtBackNeverStartsTheCamera() {
        show(Nav("add", listOf("camera")))
        waitFor("closed") { nav.stack.isEmpty() }
        assertFalse(running)
    }

    /** …and a page that was open over it stays: only the camera's own step goes, once you're back at it. */
    @Test fun aPageOverABroughtBackCameraStays() {
        show(Nav("add", listOf("camera", "game:a")))
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
        assertEquals("game:a", nav.stack.last())
        rule.runOnUiThread { nav = nav.closeAt(1) }
        waitFor("then it closes") { nav.stack.isEmpty() }
        assertFalse(running)
    }

    /** The camera never gives a picture (or the reader can't read any): the search is still offered. */
    @Test fun noPicturesAtAllStillOffersTheSearch() {
        rule.mainClock.autoAdvance = false
        silent = true
        open()
        waitFor("offered") { has("Search instead") }
    }

    @Test fun anotherTabClosesTheCamera() {
        open(859)
        waitFor("started") { running }
        rule.onNodeWithContentDescription("Home").performClick()
        waitFor("stopped") { nav.tab == "home" && nav.stack.isEmpty() && !running }
    }

    // ---- a dropped picture ----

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

    private fun drop(l: List<OcrLine>) {
        BoxReader.still = { _, _ -> l }
        val c = ClipData("", arrayOf("image/png"), ClipData.Item(Uri.parse("content://some.browser/pic/1")))
        assertTrue("taken", drag(DragEvent.ACTION_DRAG_STARTED, c))
        drag(DragEvent.ACTION_DRAG_ENTERED, c)
        drag(DragEvent.ACTION_DRAG_LOCATION, c)
        drag(DragEvent.ACTION_DROP, c)
        drag(DragEvent.ACTION_DRAG_ENDED, c)
    }

    @Test fun aDroppedPictureOpensItsGame() {
        show(Nav("home"), 859)
        drop(listOf(line("Copper Meadow", 300, 90)))
        waitFor("its preview: ${nav.stack}") { deck() && has("Copper Meadow") }
        assertEquals("home", nav.tab)
    }

    @Test fun aDroppedPictureWithTwoOfItsNameOpensBoth() {
        show(Nav("home"), 859)
        drop(listOf(line("Moonwell 4", 300, 90)))
        waitFor("the few it could be") { deck() && has("1 of 3") && has("Not this one") }
    }

    @Test fun aDroppedPictureWithNoNameSaysSo() {
        show(Nav("home"), 859)
        drop(emptyList())
        waitFor("said") { has("I couldn't tell which game that is") }
        assertTrue(nav.stack.isEmpty())
    }

    // ---- pictures ----

    private fun shot(name: String, w: Int) = rule.onRoot().captureRoboImage("src/test/screenshots/$name-$w.png")

    private fun looking(w: Int) { rule.mainClock.autoAdvance = false; open(w); waitFor("light") { rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Light")).fetchSemanticsNodes().isNotEmpty() }; still(); shot("camera", w) }
    @Test fun looking412() = looking(412)
    @Test fun looking859() = looking(859)

    private fun picks(w: Int) { rule.mainClock.autoAdvance = false; box = listOf(line("Moonwell 4", 300, 90)); open(w); waitFor("offered") { has("Is it one of these?") }; still(); shot("camera-picks", w) }
    @Test fun picks412() = picks(412)
    @Test fun picks859() = picks(859)

    private fun asks(w: Int) { allow(false); open(w); shot("camera-ask", w) }
    @Test fun ask412() = asks(412)
    @Test fun ask859() = asks(859)

    /** The corners breathe: the picture is taken at the start of a breath. */
    private fun still() { val at = rule.mainClock.currentTime % 3_200; rule.mainClock.advanceTimeBy(3_200 - at) }
}
