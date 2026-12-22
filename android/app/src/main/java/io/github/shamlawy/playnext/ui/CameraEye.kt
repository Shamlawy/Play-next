package io.github.shamlawy.playnext.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.hardware.display.DisplayManager
import android.net.Uri
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.common.MlKit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import io.github.shamlawy.playnext.data.OcrLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.max

/**
 * Google's on-phone reader (ML Kit, its model inside the app; the owner's answer 4a): the picture never leaves the
 * phone. Started only when the camera opens or a picture is dropped (its own start with the app is off, see the
 * manifest). Its library sends Google anonymous counts of its use, as the first screen says.
 */
internal object BoxReader {
    private var started = false

    /** Started once (twice would throw), and one at a time: the camera and a dropped picture can both be first. */
    @Synchronized
    fun open(ctx: Context): TextRecognizer {
        if (!started) { MlKit.initialize(ctx.applicationContext); started = true }
        return TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    fun lines(t: Text): List<OcrLine> = t.textBlocks.flatMap { it.lines }.mapNotNull { l ->
        val b = l.boundingBox ?: return@mapNotNull null
        OcrLine(l.text, b.left.toFloat(), b.top.toFloat(), b.width().toFloat(), b.height().toFloat())
    }

    /** A dropped picture's words, read once: shrunk to [LONG] first, and never one over [MOST] bytes. Throws when it can't be opened. */
    private val realStill: suspend (Context, Uri) -> List<OcrLine> = { ctx, u ->
        withContext(Dispatchers.IO) {
            val size = ctx.contentResolver.openAssetFileDescriptor(u, "r")?.use { it.length } ?: 0
            if (size > MOST) throw java.io.IOException("too big")
            val pic = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, u)) { d, info, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val long = max(info.size.width, info.size.height)
                if (long > LONG) d.setTargetSize(max(1, info.size.width * LONG / long), max(1, info.size.height * LONG / long))
            }
            read(ctx, pic)
        }
    }
    @Volatile internal var still = realStill
    internal fun forget() { still = realStill }

    private suspend fun read(ctx: Context, pic: Bitmap): List<OcrLine> {
        val c = open(ctx)
        try {
            return suspendCancellableCoroutine { k ->
                c.process(InputImage.fromBitmap(pic, 0))
                    .addOnSuccessListener { k.resume(lines(it)) }
                    .addOnFailureListener { k.resumeWith(Result.failure(it)) }
                    .addOnCanceledListener { k.cancel() }
            }
        } finally {
            c.close()
        }
    }

    private const val LONG = 1600
    private const val MOST = 12L * 1024 * 1024
}

/** What looks through the camera: the real one ([PhoneEye]), or a test's, which shows a drawn picture and says made-up lines. */
internal fun interface Eye {
    /**
     * The viewfinder. While [on], [seen] gets the words of about three pictures a second (on a thread of its own);
     * [ready] says once the camera runs whether it has a light, [failed] why it couldn't open.
     */
    @Composable
    fun View(modifier: Modifier, on: Boolean, light: Boolean, seen: (List<OcrLine>) -> Unit, ready: (Boolean) -> Unit, failed: (String) -> Unit)

    companion object {
        internal var of: Eye = PhoneEye
    }
}

/** CameraX: the picture on screen, and the newest one read every [EVERY_MS]. It stops by itself when the app goes to the background. */
private object PhoneEye : Eye {
    private const val EVERY_MS = 330L

    /** An error that lasts this long is shown (a camera changing hands says one for a moment). */
    private const val BAD_MS = 2_000L

    /** Pictures in a row the reader couldn't read (about 4 s) before it says so. */
    private const val BAD_READS = 12

    @Composable
    override fun View(modifier: Modifier, on: Boolean, light: Boolean, seen: (List<OcrLine>) -> Unit, ready: (Boolean) -> Unit, failed: (String) -> Unit) {
        val ctx = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val view = LocalView.current
        val turn = LocalConfiguration.current
        val seenNow by rememberUpdatedState(seen)
        val readyNow by rememberUpdatedState(ready)
        val failedNow by rememberUpdatedState(failed)
        var request by remember { mutableStateOf<SurfaceRequest?>(null) }
        var camera by remember { mutableStateOf<Camera?>(null) }
        val bad = remember { MutableStateFlow<String?>(null) }
        val reads = remember { Reads({ seenNow(it) }) { bad.value = "reader" } }
        val preview = remember { Preview.Builder().build() }
        val analysis = remember {
            ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
        }
        DisposableEffect(Unit) { onDispose { analysis.clearAnalyzer(); reads.close() } }
        // held another way round (or folded): the words are read upright again. Upside down changes no Configuration,
        // only the display says so
        DisposableEffect(turn) {
            val dm = ctx.getSystemService(DisplayManager::class.java)
            val upright = {
                view.display?.rotation?.let { r ->
                    preview.targetRotation = r
                    analysis.targetRotation = r
                }
            }
            val l = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(id: Int) = Unit
                override fun onDisplayRemoved(id: Int) = Unit
                override fun onDisplayChanged(id: Int) { upright() }
            }
            upright()
            dm.registerDisplayListener(l, null)
            onDispose { dm.unregisterDisplayListener(l) }
        }
        LaunchedEffect(on, owner) {
            if (!on) return@LaunchedEffect
            var p: ProcessCameraProvider? = null
            var c: Camera? = null
            // opening doesn't throw when another app has the camera or it's switched off: its state says so
            val state = Observer<CameraState> { s -> bad.value = s.error?.let { "state ${it.code}" } }
            bad.value = null
            try {
                p = ProcessCameraProvider.awaitInstance(ctx)
                reads.start(ctx)
                preview.setSurfaceProvider { request = it }
                analysis.setAnalyzer(reads.thread, reads)
                c = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                camera = c
                readyNow(c.cameraInfo.hasFlashUnit())
                c.cameraInfo.cameraState.observeForever(state)
                bad.collectLatest { why ->
                    if (why == null) return@collectLatest
                    delay(BAD_MS)
                    // in the background it's closed anyway
                    if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) failedNow(why)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failedNow(e.javaClass.simpleName)
            } finally {
                camera = null
                c?.cameraInfo?.cameraState?.removeObserver(state)
                p?.unbind(preview, analysis)
            }
        }
        LaunchedEffect(camera, light) { camera?.takeIf { it.cameraInfo.hasFlashUnit() }?.cameraControl?.enableTorch(light) }
        // a tap focuses where you tap and two fingers zoom (a box high on a shelf)
        request?.let { r ->
            CameraXViewfinder(
                r, modifier.onSizeChanged { reads.aspect = if (it.height > 0) it.width.toFloat() / it.height else 0f },
                isTapToFocusEnabled = true, isPinchToZoomEnabled = true,
            )
        }
    }

    /** Reads the newest picture, one at a time, no more often than [EVERY_MS]. */
    private class Reads(val out: (List<OcrLine>) -> Unit, val broken: () -> Unit) : ImageAnalysis.Analyzer {
        val thread = Executors.newSingleThreadExecutor()
        @Volatile var aspect = 0f
        @Volatile private var reader: TextRecognizer? = null
        @Volatile private var shut = false
        private var last = 0L
        @Volatile private var misses = 0

        suspend fun start(ctx: Context) = withContext(Dispatchers.Default) {
            misses = 0
            if (reader == null && !shut) reader = BoxReader.open(ctx)
            // closed while it was starting
            if (shut) reader?.close()
        }

        private fun missed() { if (++misses == BAD_READS && !shut) broken() }

        @OptIn(ExperimentalGetImage::class)
        override fun analyze(image: ImageProxy) {
            val now = android.os.SystemClock.elapsedRealtime()
            val pic = image.image
            val r = reader
            if (r == null || pic == null || shut || now - last < EVERY_MS) return image.close()
            last = now
            val deg = image.imageInfo.rotationDegrees
            val w = if (deg % 180 == 0) image.width else image.height
            val h = if (deg % 180 == 0) image.height else image.width
            try {
                r.process(InputImage.fromMediaImage(pic, deg))
                    .addOnSuccessListener(direct) { t -> misses = 0; if (!shut) out(OcrLine.seen(BoxReader.lines(t), w.toFloat(), h.toFloat(), aspect)) }
                    .addOnFailureListener(direct) { missed() }
                    .addOnCompleteListener(direct) { image.close() }
            } catch (_: Exception) {
                // the reader closed between two pictures
                image.close()
                missed()
            }
        }

        fun close() {
            shut = true
            reader?.close()
            thread.shutdown()
        }

        private companion object {
            /** The reader's answer is handled where it lands: closing a picture must work after [thread] has ended. */
            val direct = java.util.concurrent.Executor { it.run() }
        }
    }
}
