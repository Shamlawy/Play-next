package io.github.shamlawy.playnext.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import io.github.shamlawy.playnext.Store
import io.github.shamlawy.playnext.data.ArtNet
import io.github.shamlawy.playnext.data.Backup
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.data.Hours
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Practice
import io.github.shamlawy.playnext.data.Screenshots
import io.github.shamlawy.playnext.data.SteamTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Duration
import java.util.TimeZone
import io.github.shamlawy.playnext.data.ArtPass
import io.github.shamlawy.playnext.data.Facts
import io.github.shamlawy.playnext.data.Kept
import io.github.shamlawy.playnext.data.Pictures
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertFalse

/**
 * Settings › Games database's long looks (Phase 4 piece 7): missing pictures by the button and by the weekly check, kept
 * on the phone; a refresh from RAWG, a practice change; the stores or RAWG not answering ends it. No network, made-up games.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class ArtPassTest {
    private val ctx: Application = ApplicationProvider.getApplicationContext()
    private fun put(name: String, v: Any?) = Games::class.java.getDeclaredField(name).apply { isAccessible = true }.set(Games, v)
    @Suppress("UNCHECKED_CAST")
    private val state = Games::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(Games) as MutableStateFlow<Games.State>
    private var online = true
    private var asked = 0
    private val dir = java.io.File(ctx.filesDir, "kept-test")

    @Before fun setUp() {
        Store.init(ctx)
        dir.deleteRecursively()
        Kept.dir = dir
        ArtPass.forget(); Facts.forget(); ArtNet.forget()
        put("practice", emptyMap<String, JsonElement>())
        put("rawg", "k1")
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[
            {"id":"a","title":"Lantern Coast","state":"played","img":"mine"},{"id":"b","title":"Paper Tide","state":"played","artCleared":true},
            {"id":"c","title":"Whole","state":"played","img":"x","hero":"x","art":"x"}],"played":[],"duels":[]}""").jsonObject), 0)
        ArtNet.get = { url ->
            asked++
            if (!online) throw IOException("offline")
            200 to when {
                url.contains("/search/autocomplete/") -> """{"data":[{"id":7,"name":"x"}]}"""
                url.contains("/logos/game/7") -> """{"data":[{"url":"https://sg/logo","width":800,"height":200}]}"""
                url.contains("/heroes/game/7") -> """{"data":[{"url":"https://sg/hero","width":1920,"height":620}]}"""
                url.contains("/grids/game/7") -> """{"data":[{"url":"https://sg/grid","width":600,"height":900}]}"""
                url.contains("search=Lantern") -> """{"results":[{"id":9,"name":"Lantern Coast","description_raw":"A quiet coast.","metacritic":81}]}"""
                url.contains("search=Paper") -> """{"results":[{"id":10,"name":"Something Else","description_raw":"No."}]}"""
                else -> """{"results":[],"data":[]}"""
            }
        }
        ArtNet.post = { _, _ -> if (online) 200 to """{"ok":true,"found":{},"pics":[]}""" else throw IOException("offline") }
    }

    @After fun tearDown() {
        ArtPass.forget(); Facts.forget()
        Kept.dir = null
        dir.deleteRecursively()
        ArtNet.get = { url -> io.github.shamlawy.playnext.net.Net.call(okhttp3.Request.Builder().url(url).build()) { it.code to it.body.string() } }
        ArtNet.post = { url, body -> io.github.shamlawy.playnext.net.Net.call(io.github.shamlawy.playnext.net.Net.postJson(url, body)) { it.code to it.body.string() } }
        ArtNet.forget()
        put("practice", emptyMap<String, JsonElement>())
        put("rawg", "")
        state.value = Games.State.Starting
    }

    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!ok()) {
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(what, System.currentTimeMillis() < end)
            Thread.sleep(10)
        }
    }

    private fun str(id: String, k: String) = Backup.str((state.value as Games.State.Ready).lib.games.first { it.id == id }[k])

    @Test fun theButtonFillsWhatsEmptyAndKeepsIt() {
        // one you added here: its pictures go with it, not into the kept file
        Games.change(mapOf(Practice.ADDED to Json.parseToJsonElement("""[{"id":"n","title":"New One","state":"backlog","img":"x","hero":"x"}]""")))
        waitFor("the added game is in") { (state.value as Games.State.Ready).lib.games.size == 4 }
        ArtPass.start(ctx)
        assertTrue("busy at once", ArtPass.going.value != null)
        waitFor("done") { ArtPass.going.value == null }
        assertEquals("Done: filled 5 pictures across 3 games.", ArtPass.said.value)
        waitFor("on your games") { str("a", "hero") == "https://sg/hero" && str("n", "art") == "https://sg/logo" }
        assertEquals("yours stays", "mine", str("a", "img"))
        assertEquals("a logo you took out stays out", "", str("b", "art"))
        assertEquals("https://sg/grid", str("b", "img"))
        Pictures.forget()
        assertEquals("kept for the next open", setOf("a", "b"), Pictures.held().pics.keys)
    }

    @Test fun storesThatDontAnswerAreNotAnAnswer() {
        online = false
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[${(1..9).joinToString(",") { """{"id":"g$it","title":"Game $it"}""" }}],"played":[],"duels":[]}""").jsonObject), 0)
        ArtPass.start(ctx)
        waitFor("it gave up") { ArtPass.going.value == null }
        assertEquals("The picture stores stopped answering: filled 0 pictures so far. Try again later.", ArtPass.said.value)
        assertTrue("none counts as looked up", Pictures.held().tried.isEmpty())
    }

    private fun games(n: Int) = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[${(1..n).joinToString(",") { """{"id":"g$it","title":"Game $it"}""" }}],"played":[],"duels":[]}""").jsonObject), 0)

    @Test fun offlineWithAFewLeftIsNotNothingToFill() {
        online = false
        state.value = games(2)
        ArtPass.start(ctx)
        waitFor("done") { ArtPass.going.value == null }
        assertEquals("The picture stores stopped answering: filled 0 pictures so far. Try again later.", ArtPass.said.value)
        var ran: Boolean? = null
        CoroutineScope(Dispatchers.Default).launch { ran = ArtPass.week(ctx) }
        waitFor("the week's too") { ran != null }
        assertEquals(false, ran)
        assertFalse(Store.prefs.contains("art:wk:at"))
    }

    /** Android ends the weekly job (or the app) after the 12th of 14: ten were already in the file, and the card says so. */
    @Test fun whatItFoundIsKeptAlongTheWay() {
        state.value = games(14)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val get = ArtNet.get
        var twelfth = false
        ArtNet.get = { url -> if (url.contains("Game%2012") || url.contains("Game+12")) { twelfth = true; gate.await() }; get(url) }
        val job = CoroutineScope(Dispatchers.Default).launch { ArtPass.week(ctx) }
        waitFor("ten filed") { ArtPass.weekly.value?.n == 30 }
        Pictures.forget()
        assertEquals("in the file, with the look still going", 10, Pictures.held().pics.size)
        assertTrue(ArtPass.weekly.value!!.at > 0)
        waitFor("on the twelfth") { twelfth }
        job.cancel()
        waitFor("ended") { job.isCompleted }
        assertEquals("the 11th too", 11, Pictures.held().pics.size)
        assertEquals("and the card counts it", 33, ArtPass.weekly.value!!.n)
    }

    @Test fun aGameDeletedForPracticeKeepsItsPictures() {
        Pictures.add(mapOf("a" to mapOf("hero" to JsonPrimitive("https://sg/kept"))), mapOf("a" to 5L), setOf("a", "b", "c"))
        Games.change(mapOf(Practice.GONE to Practice.gone(null, "a", true)))
        waitFor("it's gone, for now") { (state.value as Games.State.Ready).lib.games.map { it.id } == listOf("b", "c") }
        ArtPass.start(ctx)
        waitFor("done") { ArtPass.going.value == null }
        Pictures.forget()
        assertEquals("back when the app reopens, pictures and all", setOf("a", "b"), Pictures.held().pics.keys)
    }

    @Test fun anotherCodeEndsTheLooks() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val get = ArtNet.get
        ArtNet.get = { url -> gate.await(); get(url) }
        ArtPass.start(ctx)
        Facts.start()
        waitFor("both on their way") { (ArtPass.going.value?.n ?: 0) > 0 && (Facts.going.value?.n ?: 0) > 0 }
        // "Use a different restore code"
        Games.forget(ctx)
        waitFor("the restore screen") { state.value is Games.State.NoCode }
        gate.complete(Unit)
        waitFor("both ended") { ArtPass.going.value == null && Facts.going.value == null }
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(ArtPass.said.value)
        assertNull(Facts.said.value)
        assertTrue(Pictures.held().pics.isEmpty())
        assertNull(Games.practiced(Practice.GAMES))
    }

    /** Cleared (or renamed) while Refresh was asking about it: the answer is about the old match. */
    @Test fun aMatchClearedMeanwhileIsNotPutBack() {
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[{"id":"w","title":"Waited For","state":"upcoming","date":"2019-01-01","rawgId":4,"rawgOk":true}],"played":[],"duels":[]}""").jsonObject), 0)
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        ArtNet.get = { gate.await(); 200 to """{"id":4,"name":"Waited For 2","released":"2019-01-01","metacritic":70}""" }
        Facts.start()
        waitFor("asking") { (Facts.going.value?.n ?: 0) > 0 }
        Facts.clear(listOf("w"))
        waitFor("cleared") { str("w", "date") == "" }
        gate.complete(Unit)
        waitFor("done") { Facts.going.value == null }
        assertEquals("0 scores, 0 dates and 0 tagged.", Facts.said.value)
        assertEquals(listOf("", "tba", "", "false"), listOf("date", "status", "rawgId", "rawgOk").map { str("w", it) })
    }

    @Test fun theWeeklyCheckSaysWhenAndHowMany() {
        var ran: Boolean? = null
        CoroutineScope(Dispatchers.Default).launch { ran = ArtPass.week(ctx) }
        waitFor("it ran") { ran != null }
        assertEquals(true, ran)
        val w = ArtPass.weekly.value!!
        assertEquals("two for one game, two for the other", 4, w.n)
        assertTrue(w.on && w.at > 0)
        assertEquals("the button says nothing about it", null, ArtPass.said.value)
        // asked today: not again, though one is still missing a place
        asked = 0
        ran = null
        CoroutineScope(Dispatchers.Default).launch { ran = ArtPass.week(ctx) }
        waitFor("again") { ran != null }
        assertEquals(0, asked)
    }

    @Test fun offlineIsNotAWeeklyCheck() {
        online = false
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[${(1..6).joinToString(",") { """{"id":"g$it","title":"Game $it"}""" }}],"played":[],"duels":[]}""").jsonObject), 0)
        var ran: Boolean? = null
        CoroutineScope(Dispatchers.Default).launch { ran = ArtPass.week(ctx) }
        waitFor("it ended") { ran != null }
        assertEquals(false, ran)
        assertFalse(Store.prefs.contains("art:wk:at"))
    }

    @Test fun aRefreshTakesOnlySureMatches() {
        Facts.start()
        waitFor("done") { Facts.going.value == null }
        assertEquals("1 score, 0 dates and 0 tagged, 1 not found, 1 left alone (RAWG's match looked wrong).", Facts.said.value)
        waitFor("on the game") { str("a", "critic") == "81" && str("a", "about") == "A quiet coast." }
        assertEquals("", str("b", "about"))
    }

    @Test fun rawgNotAnsweringEndsIt() {
        online = false
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[${(1..9).joinToString(",") { """{"id":"g$it","title":"Game $it"}""" }}],"played":[],"duels":[]}""").jsonObject), 0)
        Facts.start()
        waitFor("done") { Facts.going.value == null }
        assertEquals("RAWG stopped answering. So far: 0 scores, 0 dates and 0 tagged.", Facts.said.value)
        assertEquals("five were enough", 5, asked)
    }

    @Test fun clearingAWrongDate() {
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[{"id":"w","title":"Waited For","state":"upcoming","date":"2019-01-01","rawgId":4}],"played":[],"duels":[]}""").jsonObject), 0)
        Facts.clear(listOf("w"))
        waitFor("back to TBA") { str("w", "date") == "" && str("w", "status") == "tba" }
        assertEquals("the wrong match is forgotten", "", str("w", "rawgId"))
    }
}
