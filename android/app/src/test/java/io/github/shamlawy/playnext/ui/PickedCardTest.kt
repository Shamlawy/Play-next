package io.github.shamlawy.playnext.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Looper
import android.util.Base64
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.Discover
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Kept
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Screenshots
import io.github.shamlawy.playnext.data.Similar
import io.github.shamlawy.playnext.data.Suggest
import io.github.shamlawy.playnext.data.Suggestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.ZoneId
import java.util.TimeZone

/**
 * Add's picked-for-you card and Settings' Discover switch (Phase 4 piece 5): the card counts what's left, opens the
 * deck on it, loses the ones you decide and goes with the last; Off takes it away. No network. Made-up games.
 */
@OptIn(coil3.annotation.DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PickedCardTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = Instant.parse("2026-12-22T08:00:00Z").toEpochMilli()
    private val ready = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[{"id":"a","title":"Moonwell","state":"playing","ord":1},{"id":"c","title":"Pocket Comet","state":"played","ord":2}],"played":[{"id":"c","real":7,"t":"2024-02-01"}],"duels":[]}""").jsonObject), now)

    @Suppress("UNCHECKED_CAST")
    private val state = Games::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(Games) as MutableStateFlow<Games.State>

    /** A made-up picture, two colours down it. */
    private fun pic(a: Int, b: Int): String {
        val bmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 160f, 90f, a, b, Shader.TileMode.CLAMP) })
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private fun picks() = listOf(
        Suggestion("Velvet Lantern", "Fits Moonwell and Pocket Comet · Same moody maps", pic(0xFF7A3FD0.toInt(), 0xFF1B1140.toInt()), "", "2025 · Adventure", Suggestion.Who.Nexi, from = listOf("Moonwell", "Pocket Comet")),
        Suggestion("Northbound", "Steam players also like it", pic(0xFF2F8FD8.toInt(), 0xFF0C2A44.toInt()), "", "Survival", Suggestion.Who.Steam, st = 500002, from = listOf("Moonwell")),
        Suggestion("Paper Atlas", "Slow and kind", pic(0xFFE0893A.toInt(), 0xFF43210D.toInt()), "", "2024 · Puzzle", Suggestion.Who.Nexi, from = listOf("Moonwell")),
    )

    @Before
    fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext<Application>()).coroutineContext(Dispatchers.Unconfined).build())
        forget()
        Games.clock = { now }
        Games.zone = { ZoneId.of("UTC") }
        AddForm.clear()
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement("""{"ok":true,"found":{},"pics":[]}""").jsonObject }
        state.value = ready
    }

    @After
    fun tearDown() {
        forget()
        Deck.forget()
        AddForm.clear()
        state.value = Games.State.Starting
        Games.clock = System::currentTimeMillis
        Games.zone = ZoneId::systemDefault
        SingletonImageLoader.reset()
    }

    private fun forget() { Discover.forget(); Kept.forget(); Suggest.forget(); Similar.forget(); Screenshots.forget() }

    private var nav by mutableStateOf(Nav("add"))

    private fun show(widths: String, start: Nav = Nav("add")) {
        RuntimeEnvironment.setQualifiers(widths)
        nav = start
        rule.setContent {
            val games by Games.state.collectAsState()
            Frame(Look.of(ready.lib), Prefs.of(ready.lib), now = { now }) { Shell(nav, games, go = { nav = it }) }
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

    private fun card(widths: String) {
        Discover.put(picks())
        Discover.follow()
        show(widths)
        waitFor("the card is there") { has("3 games picked for you") }
        assertTrue(has("From Moonwell and Pocket Comet. Swipe right to add, left to skip."))
    }

    @Test fun theCardFolded() {
        card("w412dp-h915dp-xxhdpi")
        rule.onRoot().captureRoboImage("src/test/screenshots/picked-412.png")
        // through the deck: not for me, not for me, and the card counts down
        rule.onNodeWithText("3 games picked for you").performSemanticsAction(SemanticsActions.OnClick)
        waitFor("the deck opened on the first") { has("1 of 3 · picked for you") }
        rule.mainClock.advanceTimeBy(800)
        assertTrue(has("Fits Moonwell and Pocket Comet · Same moody maps"))
        rule.onNodeWithText("Not for me").performClick()
        waitFor("the next one") { has("2 of 3 · picked for you") }
        waitFor("one less behind it") { has("2 games picked for you") }
        rule.onNodeWithText("Not for me").performClick()
        waitFor("the last one") { has("3 of 3 · picked for you") }
        waitFor("one left") { has("1 game picked for you") }
        rule.onNodeWithText("Not for me").performClick()
        waitFor("the deck closed after the last") { nav.stack.isEmpty() }
        waitFor("and the card is gone") { !has("picked for you") }
        assertEquals("add", nav.tab)
    }

    @Test fun theCardUnfolded() {
        card("w859dp-h859dp-xxhdpi")
        rule.onRoot().captureRoboImage("src/test/screenshots/picked-859.png")
    }

    @Test fun theSwitch() {
        Discover.put(picks())
        Discover.follow()
        show("w412dp-h915dp-xxhdpi", Nav("add", listOf("settings")))
        waitFor("says what's waiting") { has("3 waiting there now.") }
        rule.onNodeWithText("Discover: games picked for you").performScrollTo()
        Discover.pick(ApplicationProvider.getApplicationContext(), true)
        waitFor("off says so, and the card on Add is gone") { has("Off: Nexi gathers nothing") && !has("3 games picked for you") }
    }
}
