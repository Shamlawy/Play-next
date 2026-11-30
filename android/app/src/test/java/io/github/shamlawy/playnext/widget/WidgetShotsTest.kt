package io.github.shamlawy.playnext.widget

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Nexi
import io.github.shamlawy.playnext.data.Queue
import io.github.shamlawy.playnext.data.Rank
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.ZoneId

/**
 * The four widgets' faces as the launcher shows them (widget/Draw.kt), one sheet: Play next 2x2 and 4x2, Countdown,
 * Nexi 2x2 and 4x2, Top 3 and the setup face. Made-up games without pictures, so every cover is the drawn one.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w412dp-h915dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetShotsTest {
    private val zone = ZoneId.of("Asia/Dubai")
    private val now = Instant.parse("2026-11-07T08:00:00Z").toEpochMilli()

    @Test fun theFaces() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val lib = Library(
            Json.parseToJsonElement(
                """{"userName":"Sam","duels":[],"played":[],"games":[
                {"id":"a","title":"Ninefold Gate: The Long Night","state":"upcoming","date":"2026-11-14","hype":9,"colour":"#7B3FE4","genres":["RPG"]},
                {"id":"b","title":"Copper Meadow","state":"upcoming","date":"2026-11-10","hype":5,"colour":"#E4A13F"},
                {"id":"c","title":"Quiet Harbour","state":"backlog","date":"2025-01-01","hours":12,"hype":7,"colour":"#2F9E8F","genres":["RPG","Adventure"]}]}""",
            ).jsonObject,
        )
        val rk = Rank(lib, now, zone)
        val q = Queue(lib, rk, now, zone)
        val f = Faces(q, Nexi(lib, rk, now, zone), now, zone)
        val d = ctx.resources.displayMetrics.density
        fun px(dp: Int) = (dp * d).toInt()
        val faces = listOf(
            Draw(ctx, px(160), px(160)).also { it.next(f.pick!!) },
            Draw(ctx, px(160), px(160)).also { it.count(f.count!!) },
            Draw(ctx, px(160), px(160)).also { it.nexi(f.say) },
            Draw(ctx, px(160), px(160)).also { it.message(Faces.SETUP, "Your games show here once they've opened on this phone") },
            Draw(ctx, px(330), px(160)).also { it.next(f.pick!!) },
            Draw(ctx, px(330), px(160)).also { it.top(f.top) },
            Draw(ctx, px(330), px(160)).also { it.nexi(f.say) },
        )
        // four small faces on the first row, then the three wide ones, two to a row
        val at = listOf(12 to 12, 184 to 12, 356 to 12, 528 to 12, 12 to 184, 354 to 184, 12 to 356)
        val sheet = Bitmap.createBitmap(px(700), px(528), Bitmap.Config.ARGB_8888)
        val c = Canvas(sheet)
        c.drawColor(0xFF3A3F4A.toInt()) // a launcher's wallpaper-ish grey, so the faces' edges show
        faces.forEachIndexed { i, dr -> c.drawBitmap(dr.bmp, px(at[i].first).toFloat(), px(at[i].second).toFloat(), null) }
        sheet.captureRoboImage("src/test/screenshots/widgets-412.png")
    }
}
