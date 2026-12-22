package io.github.shamlawy.playnext.ui

import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.Add
import io.github.shamlawy.playnext.data.ArtNet
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Library
import kotlinx.coroutines.Dispatchers
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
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
import java.time.Instant
import java.util.TimeZone
import java.util.concurrent.CountDownLatch

/**
 * Add's Look step with Edit's Auto-pick and Browse (Phase 4 piece 2): the pictures go into the form and show in their
 * three places, a cross takes one out, another step keeps what Browse found, and an answer that lands after the form
 * started again never fills it. No network: [ArtNet]'s two calls answer here. Made-up games.
 */
@OptIn(coil3.annotation.DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class AddLookTest {
    @get:Rule
    val rule = createComposeRule()

    private val now = Instant.parse("2026-10-27T08:00:00Z").toEpochMilli()
    private val ready = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[{"id":"a","title":"Starfall Lantern","state":"backlog","ord":1}],"played":[],"duels":[]}""").jsonObject), now)

    @Before
    fun setUp() {
        Store.init(ApplicationProvider.getApplicationContext())
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        RuntimeEnvironment.setQualifiers("w412dp-h915dp-xxhdpi")
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ApplicationProvider.getApplicationContext<Application>()).coroutineContext(Dispatchers.Unconfined).build())
        ArtNet.forget()
        ArtNet.get = { url ->
            200 to when {
                url.contains("/search/autocomplete/") -> """{"data":[{"id":7,"name":"Lantern Coast"}]}"""
                url.contains("/logos/game/7") -> """{"data":[{"url":"https://sg/logo","thumb":"$PX","width":800,"height":200}]}"""
                url.contains("/heroes/game/7") -> """{"data":[{"url":"https://sg/hero","thumb":"$PX","width":1920,"height":620}]}"""
                else -> """{"data":[]}"""
            }
        }
        ArtNet.post = { _, _ -> 200 to """{"ok":true,"found":{},"pics":[{"s":"ps","r":"cover","u":"https://ps/box","th":"$PX","w":600,"h":900,"k":"Portrait"}]}""" }
        AddForm.clear()
        AddForm.d = AddForm.d.set("in:title", JsonPrimitive("Lantern Coast"))
        AddForm.step = 2
    }

    @After
    fun tearDown() {
        AddForm.clear()
        ArtNet.get = { url -> io.github.shamlawy.playnext.net.Net.call(okhttp3.Request.Builder().url(url).build()) { it.code to it.body.string() } }
        ArtNet.post = { url, body -> io.github.shamlawy.playnext.net.Net.call(io.github.shamlawy.playnext.net.Net.postJson(url, body)) { it.code to it.body.string() } }
        ArtNet.forget()
        SingletonImageLoader.reset()
    }

    private fun show() {
        rule.setContent { Frame(Look.of(ready.lib), Prefs.of(ready.lib), now = { now }) { Shell(Nav("add"), ready, go = {}) } }
        rule.waitForIdle()
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(20)
        }
        rule.waitForIdle()
    }

    private fun says(t: String) = rule.onAllNodes(hasText(t)).fetchSemanticsNodes().isNotEmpty()
    private fun pics() = listOf("cover", "hero", "art").map { Add.pic(AddForm.d, it).substringAfterLast('/') }

    @Test fun autoPickFillsTheFormAndACrossTakesOneOut() {
        show()
        rule.onNodeWithText("No logo yet").assertExists()
        rule.onNodeWithText("Auto-pick all").performScrollTo().performClick()
        waitFor("auto-pick answered") { says("Matched “Lantern Coast” and filled 3 of 3.") }
        assertEquals(listOf("box", "hero", "logo"), pics())
        rule.onNodeWithText("No logo yet").assertDoesNotExist()
        rule.onNodeWithContentDescription("Take the logo out").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("box", "hero", ""), pics())
        rule.onNodeWithText("No logo yet").assertExists()
    }

    @Test fun browseMarksEachPickAndStaysThroughAnotherStep() {
        show()
        rule.onNodeWithText("Browse and choose").performScrollTo().performClick()
        waitFor("browse answered") { says("All 3") }
        rule.onNodeWithContentDescription("SteamGridDB · Hero · 1920×620").performScrollTo().performClick()
        rule.onNodeWithContentDescription("PlayStation · Portrait · 600×900").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("box", "hero", ""), pics())
        rule.onNodeWithText("Picked.").assertExists()
        // each job's own pick stays marked, not only the last tap
        rule.onNodeWithContentDescription("SteamGridDB · Hero · 1920×620").assertIsSelected()
        rule.onNodeWithContentDescription("PlayStation · Portrait · 600×900").assertIsSelected()
        rule.onNodeWithText("Next").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Back").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("All 3").assertExists()
    }

    @Test fun aLogoPickedLastIsKeptWithTheOthers() {
        show()
        rule.onNodeWithText("Browse and choose").performScrollTo().performClick()
        waitFor("browse answered") { says("All 3") }
        rule.onNodeWithContentDescription("SteamGridDB · Hero · 1920×620").performScrollTo().performClick()
        // a tile in a sideways row doesn't scroll the page by itself (L331): the next thing under the rows does
        rule.onNodeWithText("Upload a picture").performScrollTo()
        rule.onNodeWithContentDescription("SteamGridDB · Logo · 800×200").performClick()
        rule.waitForIdle()
        assertEquals(listOf("", "hero", "logo"), pics())
    }

    @Test fun aTitleYouChangeIsSearchedWithoutTheOldGamesNumbers() {
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val get = ArtNet.get
        ArtNet.get = { u -> asked += u; get(u) }
        val field = Games::class.java.getDeclaredField("rawg").apply { isAccessible = true }
        field.set(Games, "k")
        try {
            val hit = Add.Hit(Json.parseToJsonElement("""{"id":4021,"name":"Lantern Coast"}""").jsonObject)
            AddForm.d = Add.fill(hit, Add.blank(), now, java.time.ZoneId.of("UTC")).first
            show()
            rule.onNodeWithText("Browse and choose").performScrollTo().performClick()
            waitFor("browse answered") { says("All 3") }
            assertTrue("its own screenshots: $asked", asked.any { it.contains("games/4021/screenshots") })
            asked.clear()
            rule.runOnUiThread { AddForm.d = AddForm.d.set("in:title", JsonPrimitive("Copper Meadow")) }
            rule.waitForIdle()
            rule.onNodeWithText("Browse and choose").performClick()
            waitFor("asked again") { says("All 3") && asked.isNotEmpty() }
            assertTrue("the new title is looked up: $asked", asked.any { it.contains("search=Copper") })
            assertTrue("never the old game's: $asked", asked.none { it.contains("games/4021/") })
        } finally {
            field.set(Games, "")
        }
    }

    @Test fun anAnswerForTheLastGameNeverFillsTheNext() {
        val gate = CountDownLatch(1)
        val post = ArtNet.post
        ArtNet.post = { u, b -> kotlinx.coroutines.withContext(Dispatchers.IO) { gate.await() }; post(u, b) }
        show()
        rule.onNodeWithText("Auto-pick all").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("Picking…", AddForm.picks.line)
        rule.runOnUiThread { AddForm.clear() }
        gate.countDown()
        val end = System.currentTimeMillis() + 600
        while (System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        assertEquals(listOf("", "", ""), pics())
        assertEquals(Add.ART_NOTE, AddForm.picks.line)
    }
}

private const val PX = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="
