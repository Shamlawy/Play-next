package io.github.shamlawy.playnext

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import io.github.shamlawy.playnext.crash.CrashGuard
import io.github.shamlawy.playnext.crash.SafeModeActivity
import io.github.shamlawy.playnext.data.Discover
import io.github.shamlawy.playnext.data.Games
import io.github.shamlawy.playnext.ui.FillIns
import io.github.shamlawy.playnext.report.FrameGate
import io.github.shamlawy.playnext.ui.PlayNextRoot
import io.github.shamlawy.playnext.ui.Reel
import io.github.shamlawy.playnext.ui.Route
import io.github.shamlawy.playnext.update.Updater
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** A link that opened the app (a shortcut, the 120 Hz test's link) or something shared into it: the screen takes it, then clears it. */
    private var link by mutableStateOf<Route?>(null)
    private var gate: FrameGate? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // the splash is black with a still icon; it waits for this phone's copy of your games (a moment, never the
        // network, at most 1.5 s) so the first screen isn't a flash of "opening" (G7)
        val t0 = SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition { Games.state.value is Games.State.Starting && SystemClock.uptimeMillis() - t0 < 1500 }
        if (CrashGuard.counter.safeMode) {
            super.onCreate(savedInstanceState)
            startActivity(Intent(this, SafeModeActivity::class.java))
            finish()
            return
        }
        // after safe mode's "Try again" the process is the same one, and nothing has started your games yet
        PlayNextApp.start(application)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        // a launch link counts once: unfolding, turning or coming back after Android let the app go recreates it with
        // the same intent, and reading it again would jump back to where the link pointed
        if (savedInstanceState == null) link = Links.of(intent)
        // a cold launch plays the opening reel (once a run of the app: never on a return, a fold or a turn)
        // (not when a link, a shortcut or something shared opened it: the screen you asked for comes straight away)
        // (nor on CI's emulators with the made-up backup: the speed runs and the release walk tap the tabs straight away)
        if (savedInstanceState == null && link == null && !io.github.shamlawy.playnext.data.Demo.on(this)) Reel.arm()
        // the last back (on your tab) is the app's own, added first so every screen's back goes before it: Android then
        // has no back of its own to preview, so the app doesn't shrink under the finger as it leaves (#309: nothing
        // shrinks; the plan's "shrinking preview off"). It leaves the way Android's own back would, to the background.
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }
        setContent { PlayNextRoot(link) { link = null } }
        gate = FrameGate.track(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        Links.of(intent)?.let { link = it }
    }

    override fun onStart() {
        super.onStart()
        // at start and on coming back: an update waiting for Android's tap asks for it now (once per version), else the
        // check after 10+ min, in the background: never blocks a screen (critic §3.7)
        lifecycleScope.launch { Updater.onOpen(applicationContext) }
        // your games: a newer backup since the last look (over a minute ago)?
        Games.onOpen(applicationContext)
        // a game you added while there was no signal: what couldn't be reached is asked again
        FillIns.again(applicationContext)
        // Nexi's daily look for games you'd love, a moment from now when one is due
        Discover.onOpen(applicationContext)
    }

    override fun onStop() {
        Discover.onHide()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        gate?.on(true)
        CrashGuard.onScreen(true)
    }

    override fun onPause() {
        gate?.on(false)
        CrashGuard.onScreen(false)
        super.onPause()
    }
}
