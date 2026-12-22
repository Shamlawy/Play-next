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

/**
 * What fills in by itself after an add (Phase 4 piece 3), on the app's own clock: every step lands, what you changed
 * meanwhile stays yours, no signal leaves the steps for when the app comes back, and a deleted game is left alone.
 * No network: every way out answers here. Made-up games.
 */
@OptIn(coil3.annotation.DelicateCoilApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class FillInsTest {
    private val ctx: Application = ApplicationProvider.getApplicationContext()
    private fun field(name: String): Any? = Games::class.java.getDeclaredField(name).apply { isAccessible = true }.get(Games)
    private fun put(name: String, v: Any?) = Games::class.java.getDeclaredField(name).apply { isAccessible = true }.set(Games, v)
    @Suppress("UNCHECKED_CAST")
    private val state = field("_state") as MutableStateFlow<Games.State>
    private val rawgWas = field("rawg")
    private var online = true

    private fun answer(s: String): String = if (online) s else throw IOException("offline")

    @Before fun setUp() {
        Store.init(ctx)
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(ctx).coroutineContext(Dispatchers.Unconfined).build())
        put("practice", emptyMap<String, JsonElement>())
        put("rawg", "k1")
        state.value = Games.State.Ready(Library(Json.parseToJsonElement("""{"games":[],"played":[],"duels":[]}""").jsonObject), 0)
        ArtNet.forget()
        ArtNet.get = { url ->
            200 to answer(when {
                url.contains("/search/autocomplete/") -> """{"data":[{"id":7,"name":"Lantern Coast"}]}"""
                url.contains("/logos/game/7") -> """{"data":[{"url":"https://sg/logo","width":800,"height":200}]}"""
                url.contains("/heroes/game/7") -> """{"data":[{"url":"https://sg/hero","width":1920,"height":620}]}"""
                url.contains("/grids/game/7") -> """{"data":[{"url":"$PX","width":600,"height":900}]}"""
                url.contains("api.rawg.io") && url.contains("search=") -> """{"results":[{"id":9,"name":"Lantern Coast","description_raw":"A quiet coast."}]}"""
                else -> """{"data":[]}"""
            })
        }
        ArtNet.post = { _, _ -> 200 to answer("""{"ok":true,"found":{},"pics":[]}""") }
        Hours.post = { answer("""{"src":"hltb","res":{"n1":{"id":5,"n":"Lantern Coast","m":12,"x":20,"c":31,"cnt":80}}}""") }
        Screenshots.stores = { _, _, _, _ -> Json.parseToJsonElement(if (online) """{"found":{},"pics":[{"s":"st","r":"shot","u":"https://st/1.jpg","w":1920,"h":1080}]}""" else """{"err":"offline"}""").jsonObject }
        Screenshots.rawgGet = { 200 to answer("{}") }
        Screenshots.retryWait = 0
        SteamTags.post = { answer("""{"res":{"n1":{"st":77,"tags":["Souls-like","Action"]}}}""") }
        FillIns.forget()
        FillIns.on = true
    }

    @After fun tearDown() {
        FillIns.forget()
        ArtNet.get = { url -> io.github.shamlawy.playnext.net.Net.call(okhttp3.Request.Builder().url(url).build()) { it.code to it.body.string() } }
        ArtNet.post = { url, body -> io.github.shamlawy.playnext.net.Net.call(io.github.shamlawy.playnext.net.Net.postJson(url, body)) { it.code to it.body.string() } }
        ArtNet.forget(); Hours.forget(); Screenshots.forget(); SteamTags.forget()
        SingletonImageLoader.reset()
        put("practice", emptyMap<String, JsonElement>())
        put("rawg", rawgWas)
        state.value = Games.State.Starting
    }

    private fun game(): Game? = Practice.game((state.value as Games.State.Ready).lib, "n1", Games::practiced)
    private fun str(k: String) = Backup.str(game()?.get(k))

    private fun add(fields: String = "") {
        Games.change(mapOf(Practice.ADDED to Json.parseToJsonElement("""[{"id":"n1","title":"Lantern Coast","genres":"Action","colour":"#4DA3FF","state":"backlog"$fields}]""")))
        FillIns.added(ctx, "n1")
    }

    /** The app's clock [s] seconds on; the colour is read off Main, so it's waited for in real time too. */
    private fun pass(s: Long, until: () -> Boolean = { true }) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(s))
        val end = System.currentTimeMillis() + 5_000
        while (!until() && System.currentTimeMillis() < end) { Thread.sleep(20); shadowOf(Looper.getMainLooper()).idle() }
    }

    @Test fun aGameAddedByNameFillsInByItself() {
        add()
        pass(7) { FillIns.todo("n1").isEmpty() }
        assertEquals(emptySet<FillIns.Step>(), FillIns.todo("n1"))
        assertEquals(PX, str("img"))
        assertEquals("https://sg/hero", str("hero"))
        assertEquals("https://sg/logo", str("art"))
        assertTrue("its colour comes from its box art", str("colourOf").isNotEmpty())
        assertEquals("A quiet coast.", str("about"))
        assertEquals("9", str("rawgId"))
        assertEquals("12", str("hours"))
        assertEquals("hltb", str("hrsSrc"))
        assertEquals(1, Screenshots.of(game()!!)!!.size)
        assertEquals("Souls-like, Action", str("genres"))
    }

    @Test fun whatYouChangedMeanwhileStaysYours() {
        add(""","colourHand":true""")
        practiceFill("n1")(mapOf("hours" to JsonPrimitive(40), "hrsSrc" to JsonPrimitive("me"), "about" to JsonPrimitive("mine"), "hero" to JsonPrimitive("mine")))
        pass(7) { FillIns.todo("n1").isEmpty() }
        assertEquals("40", str("hours"))
        assertEquals("mine", str("about"))
        assertEquals("#4DA3FF", str("colour"))
        assertEquals("https://sg/logo", str("art"))
    }

    @Test fun noSignalIsAskedAgainWhenYouComeBack() {
        online = false
        add()
        pass(9) { Screenshots.err["n1"] != null }
        assertEquals("nothing is lost, nothing is marked as looked for", FillIns.Step.entries.toSet(), FillIns.todo("n1"))
        assertEquals("", str("aboutTry2"))
        assertEquals("", str("stNo"))
        online = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(2))
        FillIns.again(ctx)
        pass(9) { FillIns.todo("n1").isEmpty() }
        assertEquals("A quiet coast.", str("about"))
        assertEquals("12", str("hours"))
        assertEquals("Souls-like, Action", str("genres"))
    }

    @Test fun aGameDeletedMeanwhileIsLeftAlone() {
        add()
        Games.change(mapOf(Practice.GONE to Practice.gone(null, "n1", true)))
        val was = Games.practiced(Practice.GAMES)
        pass(7) { FillIns.todo("n1").isEmpty() }
        assertEquals(was, Games.practiced(Practice.GAMES))
        assertNull(game())
    }

    @Test fun genresFromSteamOffAsksNothingThenOnGetsThem() {
        Games.change(mapOf("stGenOff" to JsonPrimitive(true)))
        val end = System.currentTimeMillis() + 5_000
        while (!SteamTags.off((state.value as Games.State.Ready).lib) && System.currentTimeMillis() < end) Thread.sleep(10)
        add()
        pass(7) { FillIns.todo("n1").isEmpty() }
        assertEquals("Action", str("genres"))
        Games.change(mapOf("stGenOff" to JsonPrimitive(false)))
        val end2 = System.currentTimeMillis() + 5_000
        while (SteamTags.off((state.value as Games.State.Ready).lib) && System.currentTimeMillis() < end2) Thread.sleep(10)
        FillIns.steam(ctx)
        pass(7) { FillIns.todo("n1").isEmpty() }
        assertEquals("Souls-like, Action", str("genres"))
    }

    private companion object {
        /** A plain red picture, so a colour can be read from it. */
        const val PX = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAADAAAABACAIAAADTQmMRAAAATUlEQVR4nO3OQQ0AIAwAscmZfykowgXHo0kFdM7uVyYfCAkJCdUDISEhoXogJCQkVA+EhISE6oGQkJBQPRASEhKqB0JCQkL1QEhI6LELjVeYxIlrDsEAAAAASUVORK5CYII="
    }
}
