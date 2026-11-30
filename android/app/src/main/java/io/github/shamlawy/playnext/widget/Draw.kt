package io.github.shamlawy.playnext.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.TypefaceSpan
import androidx.core.content.res.ResourcesCompat
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.shamlawy.playnext.R
import io.github.shamlawy.playnext.data.Game
import io.github.shamlawy.playnext.data.Pic
import io.github.shamlawy.playnext.gen.Web
import io.github.shamlawy.playnext.ui.picUrl
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

/**
 * Each widget's face drawn to ONE bitmap (2-rail-reel-widgets.md §4 "Tech"): a launcher can't clip to a slant, load the
 * app's fonts or fetch a picture, so the strap, the slant and Poppins are drawn here exactly as the Queue cards draw
 * them (the game's colour darkened on the left, skewed -6°, white words), and the widget shows the picture. Nothing
 * moves (widgets can't, and the house rules want nothing pressed or glowing); black theme and the game's colour only.
 */
class Draw(private val ctx: Context, val w: Int, val h: Int) {
    private val d = ctx.resources.displayMetrics.density
    /** The face's own scale: a 2x2 widget at ~160 dp is 1, a bigger one grows its words a little. */
    private val k = (min(w, h) / d / 160f).coerceIn(.82f, 1.35f)
    val bmp: Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    private val c = Canvas(bmp)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private fun dp(v: Float) = v * d
    private fun sp(v: Float) = v * d * k

    // ---- the faces ----

    /** Play next: the picture full-bleed, the kicker and name over a veil, the headline on the strap. */
    suspend fun next(f: Faces.Pick) {
        val wide = w > h * 1.3f
        ground(f.g, if (wide) Pic.backdrop(f.g) ?: Pic.cover(f.g) else Pic.cover(f.g), w, h)
        veil(.3f, .95f)
        val pad = dp(14f)
        val strapH = sp(28f)
        val strapTop = h - pad - strapH
        strap(f.g, 0f, strapTop, w * if (wide) .62f else .9f, strapH, f.head, sp(13f))
        val name = text(f.g.title, Font.Bold, sp(if (wide) 20f else 17f), Web.ICE, (w - pad * 2).toInt(), 2)
        val nameTop = strapTop - dp(8f) - name.height
        draw(name, pad, nameTop)
        val kick = text(f.kick, Font.Medium, sp(11f), Web.ICE, (w - pad * 2).toInt(), 1, alpha = .78f)
        draw(kick, pad, nameTop - dp(2f) - kick.height)
    }

    /** Countdown: the next release's picture dimmed, the days big, its name and the line on the strap. */
    suspend fun count(f: Faces.Count) {
        // no initials behind a countdown: the big number is the face's one big thing
        ground(f.g, Pic.backdrop(f.g) ?: Pic.cover(f.g), w, h, initials = false)
        c.drawColor(argb(Web.VOID, .45f))
        veil(.35f, .95f)
        val pad = dp(14f)
        val out = f.big.isEmpty()
        val big = text(if (out) (if (f.line == "Out today") "Today" else "Out now") else f.big, Font.Bold, sp(if (out) 30f else 54f), Web.ICE, (w - pad * 2).toInt(), 1)
        draw(big, pad, pad - (if (out) 0f else sp(8f)))
        if (!out) {
            val unit = text(f.unit, Font.Medium, sp(14f), Web.ICE, (w * .5f).toInt(), 1, alpha = .8f)
            draw(unit, pad + big.getLineWidth(0) + dp(6f), pad - sp(8f) + big.getLineBaseline(0) - unit.getLineBaseline(0))
        }
        val strapH = sp(26f)
        val strapTop = h - pad - strapH
        strap(f.g, 0f, strapTop, w * .86f, strapH, if (out) "Go play it" else f.line, sp(12f))
        val name = text(f.g.title, Font.Semi, sp(15f), Web.ICE, (w - pad * 2).toInt(), 2)
        draw(name, pad, strapTop - dp(7f) - name.height)
    }

    /** Nexi: his seated face (no blink: a widget can't move) and his line, the game's name lit in the accent. */
    fun nexi(s: Faces.Say) {
        card()
        val pad = dp(14f)
        val wide = w > h * 1.5f
        val face = min(sp(52f), h * .42f)
        faceAt(pad + face * .14f, if (wide) (h - face) / 2 else pad + face * .1f, face, s.party)
        val tx = if (wide) pad + face * 1.45f else pad
        val ty = if (wide) pad else pad + face * 1.32f
        val tw = (w - tx - pad).toInt()
        val room = h - ty - pad
        val sb = SpannableStringBuilder(s.before)
        if (s.g != null) {
            val a = sb.length
            sb.append(s.g.title)
            sb.setSpan(ForegroundColorSpan(Web.VOLT.toInt()), a, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(TypefaceSpan(Font.Bold.face(ctx)), a, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        sb.append(s.after)
        val small = if (s.small.isNotEmpty()) text(s.small, Font.Regular, sp(11f), Web.MUTE, tw, 2) else null
        val lines = max(1, ((room - (small?.height?.plus(dp(4f)) ?: 0f)) / (sp(15f) * 1.3f)).toInt()).coerceAtMost(5)
        val say = text(sb, Font.Semi, sp(15f), Web.ICE, tw, lines)
        // wide, his words sit level with his face
        val block = say.height + (small?.height?.plus(dp(4f)) ?: 0f)
        val y = if (wide) max(pad, (h - block) / 2) else ty
        draw(say, tx, y)
        small?.let { draw(it, tx, y + say.height + dp(4f)) }
    }

    /** Top 3: On deck's three covers side by side, each with its spot on a slanted strap and its name under it. */
    suspend fun top(list: List<Faces.Pick>) {
        card()
        val pad = dp(14f)
        val head = text("On deck", Font.Semi, sp(13f), Web.ICE, (w - pad * 2).toInt(), 1)
        draw(head, pad, pad - dp(2f))
        val top = pad + head.height + dp(8f)
        val gap = dp(10f)
        val colW = (w - pad * 2 - gap * 2) / 3f
        val words = sp(11f) * 1.3f * 2 + sp(10f) * 1.3f + dp(6f)
        val coverH = min(colW * 4f / 3f, h - top - pad - words).coerceAtLeast(dp(40f))
        val coverW = min(colW, coverH * .75f)
        list.take(3).forEachIndexed { i, f ->
            val x = pad + i * (colW + gap)
            val r = RectF(x, top, x + coverW, top + coverH)
            c.save()
            c.clipPath(Path().apply { addRoundRect(r, dp(10f), dp(10f), Path.Direction.CW) })
            ground(f.g, Pic.cover(f.g), coverW.toInt(), coverH.toInt(), r.left, r.top)
            c.restore()
            strap(f.g, x, top + coverH - sp(20f) - dp(6f), min(coverW * .62f, sp(46f)), sp(20f), "${i + 1}", sp(12f), bold = true)
            val name = text(f.g.title, Font.Semi, sp(11f), Web.ICE, colW.toInt(), 2)
            draw(name, x, top + coverH + dp(5f))
            draw(text(f.head, Font.Regular, sp(10f), Web.MUTE, colW.toInt(), 1), x, top + coverH + dp(5f) + name.height)
        }
    }

    /** A plain message: the app's chevron mark and a line (no games yet, or nothing to show). */
    fun message(line: String, small: String = "") {
        card()
        val pad = dp(14f)
        val m = min(sp(40f), h * .34f)
        mark(pad, pad, m)
        val tw = (w - pad * 2).toInt()
        val sm = if (small.isNotEmpty()) text(small, Font.Regular, sp(11f), Web.MUTE, tw, 2) else null
        val big = text(line, Font.Semi, sp(15f), Web.ICE, tw, 3)
        val y = h - pad - (sm?.height?.plus(dp(3f)) ?: 0f) - big.height
        draw(big, pad, max(y, pad + m + dp(8f)))
        sm?.let { draw(it, pad, h - pad - it.height) }
    }

    // ---- parts ----

    /** The near-black card with a soft glow of the accent from the top right (the app's background, still). */
    private fun card() {
        c.drawColor(Web.VOID.toInt())
        p.shader = RadialGradient(w * .85f, 0f, max(w, h) * .9f, argb(Web.VOLT2, .32f), 0, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
    }

    /** A picture filling its box (`object-fit: cover`), or the drawn cover a game without one gets. */
    private suspend fun ground(g: Game, pic: Pic, bw: Int, bh: Int, x: Float = 0f, y: Float = 0f, initials: Boolean = true) {
        val b = (pic as? Pic.Url)?.let { load(it.url, bw, bh) }
        if (b == null) return drawn(g, RectF(x, y, x + bw, y + bh), initials)
        val s = max(bw / b.width.toFloat(), bh / b.height.toFloat())
        val sw = bw / s
        val sh = bh / s
        val src = Rect(((b.width - sw) / 2).toInt(), ((b.height - sh) / 2).toInt(), ((b.width + sw) / 2).toInt(), ((b.height + sh) / 2).toInt())
        c.drawBitmap(b, src, RectF(x, y, x + bw, y + bh), p)
    }

    /** The drawn cover (`placeholder`): the game's colour into the dark, two bands and its initials. */
    private fun drawn(g: Game, r: RectF, initials: Boolean = true) {
        p.shader = LinearGradient(r.left, r.top, r.right, r.bottom, g.colour.toInt(), mix(g.colour, Web.QK_DEEP, .25f), Shader.TileMode.CLAMP)
        c.drawRect(r, p)
        p.shader = null
        if (!initials) return
        val ini = g.title.split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase(Locale.ROOT)
        val t = text(ini, Font.Bold, min(r.width(), r.height()) * .34f, Web.ICE, r.width().toInt(), 1, alpha = .9f, centre = true)
        // full-bleed behind a face's words: the initials sit high, clear of the name and the strap
        val full = r.width() >= w - 1 && r.height() >= h - 1
        draw(t, r.left, r.top + (if (full) r.height() * .3f - t.height / 2 else (r.height() - t.height) / 2))
    }

    /** Dark up from the foot behind the words ([from] to [to] of the height, to [a] black). */
    private fun veil(from: Float, a: Float) {
        p.shader = LinearGradient(0f, h * from, 0f, h.toFloat(), intArrayOf(argb(Web.VOID, 0f), argb(Web.VOID, a * .55f), argb(Web.VOID, a)), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        p.shader = null
    }

    /** The strap (`.qk-strap`): skewed -6° from its left middle, the game's colour darkened on the left, [word] in white. */
    private fun strap(g: Game, x: Float, y: Float, sw: Float, sh: Float, word: String, size: Float, bold: Boolean = false) {
        val r = sh * .28f
        val path = Path().apply {
            addRoundRect(RectF(0f, 0f, sw, sh), floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f), Path.Direction.CW)
            transform(Matrix().apply { setSkew(0f, tan(Math.toRadians(-6.0)).toFloat()) })
            offset(x, y)
        }
        val deep = Web.QK_DEEP
        p.shader = LinearGradient(x, 0f, x + sw, 0f, intArrayOf(mix(g.colour, deep, .55f), mix(g.colour, deep, .76f), g.colour.toInt()), floatArrayOf(0f, .55f, 1f), Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null
        val padL = if (x == 0f) dp(14f) else dp(7f)
        val t = text(word, if (bold) Font.Bold else Font.Semi, size, 0xFFFFFFFFL, (sw - padL - dp(8f)).toInt(), 1)
        // the words sit on the strap's slant at their own left end
        val skewAt = tan(Math.toRadians(-6.0)).toFloat() * padL
        draw(t, x + padL, y + skewAt + (sh - t.height) / 2)
    }

    /** Nexi's face as he sits in the rail (`Face`, seated, still): glow, ring, core, cheeks, eyes and smile. */
    private fun faceAt(x: Float, y: Float, s: Float, party: Boolean) {
        val cx = x + s / 2
        val cy = y + s / 2
        val r = s / 2
        p.shader = RadialGradient(cx, cy, r * 1.25f, intArrayOf(argb(Web.VOLT, .4f), argb(Web.VOLT, 0f)), floatArrayOf(.5f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.25f, p)
        val aura = if (party) intArrayOf(Web.NX_PARTY_0.toInt(), Web.NX_PARTY_1.toInt(), Web.NX_PARTY_2.toInt(), Web.NX_PARTY_3.toInt(), Web.NX_PARTY_0.toInt())
        else intArrayOf(Web.VOLT2.toInt(), Web.NX_AURA_A.toInt(), Web.NX_AURA_B.toInt(), Web.NX_AURA_G2.toInt(), Web.VOLT2.toInt())
        p.shader = SweepGradient(cx, cy, aura, null).apply { setLocalMatrix(Matrix().apply { setRotate(if (party) -90f else 110f, cx, cy) }) }
        c.drawCircle(cx, cy, r * 1.12f, p)
        p.shader = null
        p.color = Web.VOID.toInt()
        c.drawCircle(cx, cy, r, p)
        val fr = r - s * 3f / 62f
        val fc = cx - fr + 2 * fr * .34f
        val fy = cy - fr + 2 * fr * .28f
        p.shader = RadialGradient(fc, fy, fr * 1.6f, intArrayOf(Web.NX_FACE.toInt(), Web.NX_FACE_FAR.toInt()), floatArrayOf(0f, .72f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, fr, p)
        p.shader = null
        val u = fr * 2 / 56f
        val left = cx - fr
        val top = cy - fr
        p.color = Web.NX_CHEEK.toInt()
        c.drawOval(RectF(left + 56 * u * .14f, top + 56 * u * .58f, left + 56 * u * .14f + 9 * u, top + 56 * u * .58f + 5 * u), p)
        c.drawOval(RectF(left + 56 * u * .86f - 9 * u, top + 56 * u * .58f, left + 56 * u * .86f, top + 56 * u * .58f + 5 * u), p)
        for (right in listOf(false, true)) {
            val ex = if (right) left + 56 * u * .73f - 11 * u else left + 56 * u * .27f
            val ey = top + 56 * u * .32f
            val eye = RectF(ex, ey, ex + 11 * u, ey + 15 * u)
            p.shader = RadialGradient(eye.centerX(), eye.centerY(), 12 * u, intArrayOf(argb(Web.NX_GLOW, .55f), argb(Web.NX_GLOW, 0f)), floatArrayOf(.45f, 1f), Shader.TileMode.CLAMP)
            c.drawOval(RectF(eye.left - 4.5f * u, eye.top - 4.5f * u, eye.right + 4.5f * u, eye.bottom + 4.5f * u), p)
            p.shader = null
            p.color = Web.NX_EYE.toInt()
            c.drawOval(eye, p)
        }
        p.color = Web.NX_MOUTH.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f * u
        p.strokeCap = Paint.Cap.ROUND
        val mt = top + 56 * u * .62f
        c.drawArc(RectF(cx - 7 * u + 1.25f * u, mt - 7 * u + 1.25f * u, cx + 7 * u - 1.25f * u, mt + 7 * u - 1.25f * u), 0f, 180f, false, p)
        p.style = Paint.Style.FILL
    }

    /** The app's mark: a blue rounded square with two white chevrons. */
    private fun mark(x: Float, y: Float, s: Float) {
        p.shader = LinearGradient(x, y, x + s, y + s, Web.VOLT.toInt(), Web.VOLT2.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(RectF(x, y, x + s, y + s), s * .26f, s * .26f, p)
        p.shader = null
        p.color = 0xFFFFFFFF.toInt()
        p.style = Paint.Style.STROKE
        p.strokeWidth = s * .11f
        p.strokeCap = Paint.Cap.ROUND
        p.strokeJoin = Paint.Join.ROUND
        for (dx in listOf(.3f, .5f)) {
            val path = Path().apply { moveTo(x + s * dx, y + s * .3f); lineTo(x + s * (dx + .2f), y + s * .5f); lineTo(x + s * dx, y + s * .7f) }
            c.drawPath(path, p)
        }
        p.style = Paint.Style.FILL
    }

    // ---- words ----

    enum class Font(private val res: Int) {
        Regular(R.font.poppins_400), Medium(R.font.poppins_500), Semi(R.font.poppins_600), Bold(R.font.poppins_700);

        fun face(ctx: Context): Typeface = cache.getOrPut(this) { runCatching { ResourcesCompat.getFont(ctx, res) }.getOrNull() ?: Typeface.DEFAULT }

        companion object {
            private val cache = java.util.concurrent.ConcurrentHashMap<Font, Typeface>()
        }
    }

    /** Words in Poppins, wrapped to [width] and cut with "…" after [lines] (balanced headlines aren't needed this small). */
    private fun text(s: CharSequence, f: Font, size: Float, colour: Long, width: Int, lines: Int, alpha: Float = 1f, centre: Boolean = false): StaticLayout {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = f.face(ctx)
            textSize = size
            color = argb(colour, alpha)
        }
        return StaticLayout.Builder.obtain(s, 0, s.length, tp, max(1, width))
            .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END)
            .setAlignment(if (centre) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false).setLineSpacing(0f, 1.08f).build()
    }

    private fun draw(l: StaticLayout, x: Float, y: Float) {
        c.save()
        c.translate(x, y)
        l.draw(c)
        c.restore()
    }

    // ---- pictures ----

    /** A picture through the app's own loader (its disk cache first, the same address the app shows), never hardware. */
    private suspend fun load(url: String, bw: Int, bh: Int): Bitmap? = withTimeoutOrNull(4_000) {
        runCatching {
            val req = ImageRequest.Builder(ctx).data(picUrl(url)).size(max(1, bw), max(1, bh)).allowHardware(false).build()
            (SingletonImageLoader.get(ctx).execute(req) as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
    }

    companion object {
        /** [c] (0xAARRGGBB) at [a] of its own alpha. */
        fun argb(c: Long, a: Float): Int = (((c ushr 24 and 0xFF) * a).toInt().coerceIn(0, 255) shl 24) or (c and 0xFFFFFF).toInt()

        /** `mixA(a, b, t)` for opaque colours: [t] of [a], the rest [b]. */
        fun mix(a: Long, b: Long, t: Float): Int {
            fun ch(sh: Int) = ((a ushr sh and 0xFF) * t + (b ushr sh and 0xFF) * (1 - t)).toInt().coerceIn(0, 255)
            return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
        }
    }
}
