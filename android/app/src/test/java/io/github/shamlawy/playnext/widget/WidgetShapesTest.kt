package io.github.shamlawy.playnext.widget

import android.app.Application
import android.util.SizeF
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Phase 3's check (A2): a widget gets a face per shape the launcher shows it at, so none is cropped into another. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36])
class WidgetShapesTest {
    @Test fun eachShapeOnceBiggestFirstAtMostFour() {
        val got = Widgets.shapes(
            listOf(SizeF(180f, 200f), SizeF(260f, 120f), SizeF(183f, 204f), SizeF(100f, 100f), SizeF(300f, 300f), SizeF(90f, 60f)),
        )
        assertEquals(listOf(SizeF(300f, 300f), SizeF(183f, 204f), SizeF(260f, 120f), SizeF(100f, 100f)), got)
    }

    @Test fun noListedShapeGivesNone() {
        assertEquals(emptyList<SizeF>(), Widgets.shapes(emptyList()))
    }
}
