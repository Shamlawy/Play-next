package io.github.shamlawy.playnext.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.shamlawy.playnext.data.Discover
import io.github.shamlawy.playnext.data.Library
import io.github.shamlawy.playnext.data.Story
import io.github.shamlawy.playnext.data.Suggestion
import io.github.shamlawy.playnext.kit.Sfx
import io.github.shamlawy.playnext.kit.Sounds
import io.github.shamlawy.playnext.report.Crumbs

/**
 * Add's picked-for-you card (`dcPaint`, `.dc-card`; android/parity/4-map/2-discover-share-camera-db.md §3): above the
 * search, three of the pictures as a small hand of cards, how many Nexi gathered and which of your games they come
 * from. A tap opens the preview deck on them. While he gathers the first ones it says so; with none it isn't there.
 */
@Composable
internal fun PickedForYou(lib: Library) {
    val deal by Discover.deal.collectAsState()
    val busy by Discover.busy.collectAsState()
    val first by Discover.first.collectAsState()
    val acts = LocalEditActs.current
    val volt = LocalLook.current.volt
    val d = deal
    if (d == null && !(busy && first)) return
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.padding(bottom = 6.dp).fillMaxWidth().clip(shape)
            .background(Pn.card)
            // `linear-gradient(120deg, …)`: the accent from the top left, gone by 70%
            .background(Brush.linearGradient(0f to volt.copy(alpha = .16f), .7f to volt.copy(alpha = 0f), start = Offset.Zero, end = Offset.Infinite))
            .border(1.dp, volt.copy(alpha = .4f), shape)
            .then(
                if (d == null) Modifier
                else Modifier.clickable(role = Role.Button, onClickLabel = "Swipe through them") {
                    Crumbs.tap("picked for you", "add")
                    Sounds.play(Sfx.Open)
                    acts?.preview?.invoke(d.list, 0)
                },
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Fan(d?.list.orEmpty().take(3))
        Column(Modifier.weight(1f)) {
            val nexi = remember(lib) { Story.nexi(lib) }
            BasicText(
                if (d != null) Discover.title(d) else "$nexi is picking games for you",
                style = Type.head.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, color = Pn.white),
            )
            BasicText(
                if (d != null) Discover.line(d) else "From your favourites and what you're playing. The first time takes about a minute.",
                style = DyType.small.copy(fontSize = 12.5.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        if (d != null) PnIcon("ui:go", volt, 18.dp, null)
    }
}

private val LEAN = listOf(-10f, -2f, 8f)

/** `.dc-fan`: up to three pictures 40 by 56, each 17 along and leaning its own way, the last on top. A broken one keeps its place as a dark card. */
@Composable
private fun Fan(l: List<Suggestion>) {
    Box(Modifier.size(width = 78.dp, height = 60.dp).clearAndSetSemantics { }) {
        for (n in LEAN.indices) {
            val x = l.getOrNull(n)
            // fewer than three picks: that many cards; still looking: three empty ones
            if (x == null && l.isNotEmpty()) continue
            Box(
                Modifier.offset(x = (2 + 17 * n).dp, y = 2.dp).size(width = 40.dp, height = 56.dp)
                    .graphicsLayer { rotationZ = LEAN[n]; shadowElevation = 6.dp.toPx(); shape = RoundedCornerShape(8.dp); clip = true }
                    .background(Pn.pan).border(1.dp, Pn.line2, RoundedCornerShape(8.dp)),
            ) { if (x != null) FanPic(x) }
        }
    }
}

@Composable
private fun FanPic(x: Suggestion) {
    var src by remember(x) { mutableStateOf(x.img.ifEmpty { x.img2 }) }
    if (src.isNotEmpty()) AsyncImage(
        model = src, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        onError = { src = if (src != x.img2) x.img2 else "" },
    )
}
