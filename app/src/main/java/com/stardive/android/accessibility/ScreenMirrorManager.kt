package com.stardive.android.accessibility

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.DisplayMetrics
import android.view.WindowManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Continuous live screen mirroring powered by [MediaProjection] + [VirtualDisplay] + [ImageReader].
 *
 * Instead of requesting slow per-action screenshots (400-1200ms + Android rate limits),
 * this mirrors the display directly at compact resolution on a background thread and keeps
 * the latest JPEG frame warm in memory for instant (<1ms) retrieval by the voice agent.
 */
class ScreenMirrorManager(private val context: Context) {

    data class MirrorFrame(
        val jpeg: ByteArray,
        val width: Int,
        val height: Int,
        val capturedAtMs: Long,
        val signature: Long,
    )

    private val appContext = context.applicationContext
    private val projectionManager =
        appContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

    private val _isMirroring = MutableStateFlow(false)
    val isMirroring: StateFlow<Boolean> = _isMirroring.asStateFlow()

    private val _frameCount = MutableStateFlow(0L)
    val frameCount: StateFlow<Long> = _frameCount.asStateFlow()

    private val latestFrameRef = AtomicReference<MirrorFrame?>(null)

    @Volatile
    private var lastEncodeAtMs: Long = 0L

    @Volatile
    private var lastSignature: Long = 0L

    private var mirrorThread: HandlerThread? = null
    private var mirrorHandler: Handler? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var jpegQuality: Int = 55
    private var maxDimension: Int = 640
    private var minEncodeIntervalMs: Long = 160L
    private var reusableOut = ByteArrayOutputStream(48 * 1024)

    fun start(
        resultCode: Int,
        data: Intent,
        turboMode: Boolean = true,
    ): Boolean {
        stop()
        maxDimension = if (turboMode) 640 else 960
        jpegQuality = if (turboMode) 52 else 70
        minEncodeIntervalMs = if (turboMode) 150L else 220L

        val thread = HandlerThread("stardive-mirror").apply { start() }
        val handler = Handler(thread.looper)
        mirrorThread = thread
        mirrorHandler = handler

        val projection = try {
            projectionManager.getMediaProjection(resultCode, data)
        } catch (_: Exception) {
            cleanupResources()
            return false
        } ?: run {
            cleanupResources()
            return false
        }
        mediaProjection = projection

        // Mandatory on Android 14+ before createVirtualDisplay()
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stop()
            }
        }, handler)

        val (screenW, screenH, densityDpi) = displayMetrics()
        val (mirrorW, mirrorH) = computeMirrorSize(screenW, screenH, maxDimension)

        val reader = ImageReader.newInstance(mirrorW, mirrorH, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ ir ->
            processNextImage(ir)
        }, handler)

        val display = try {
            projection.createVirtualDisplay(
                "stardive-live-mirror",
                mirrorW,
                mirrorH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler,
            )
        } catch (_: Exception) {
            cleanupResources()
            return false
        }

        virtualDisplay = display
        _isMirroring.value = true
        return true
    }

    /** Returns the most recently mirrored frame in <1ms without triggering any screenshot capture. */
    fun latestFrame(): MirrorFrame? = latestFrameRef.get()

    /** True if live mirroring is active and a fresh frame exists. */
    fun hasLiveFrame(maxAgeMs: Long = 10_000L): Boolean {
        if (!_isMirroring.value) return false
        val frame = latestFrameRef.get() ?: return false
        return System.currentTimeMillis() - frame.capturedAtMs <= maxAgeMs
    }

    fun stop() {
        if (!_isMirroring.value && mediaProjection == null && mirrorThread == null) return
        _isMirroring.value = false
        cleanupResources()
    }

    private fun processNextImage(reader: ImageReader) {
        val image: Image = try {
            reader.acquireLatestImage() ?: return
        } catch (_: Exception) {
            return
        }
        try {
            val now = System.currentTimeMillis()
            // Throttle JPEG encoding so live mirroring stays silky smooth and low-CPU
            if (now - lastEncodeAtMs < minEncodeIntervalMs && latestFrameRef.get() != null) {
                return
            }
            val plane = image.planes.firstOrNull() ?: return
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val width = image.width
            val height = image.height
            if (width <= 0 || height <= 0 || pixelStride <= 0) return

            val signature = computeFastSignature(buffer, rowStride, pixelStride, width, height)
            // Skip re-encoding completely when screen pixels haven't changed
            if (signature == lastSignature && latestFrameRef.get() != null) {
                return
            }
            lastSignature = signature
            lastEncodeAtMs = now
            buffer.rewind()

            val rowPadding = rowStride - pixelStride * width
            val bitmapWidth = width + (rowPadding / pixelStride)
            val fullBitmap = Bitmap.createBitmap(bitmapWidth, height, Bitmap.Config.ARGB_8888)
            fullBitmap.copyPixelsFromBuffer(buffer)

            val croppedBitmap = if (bitmapWidth != width) {
                Bitmap.createBitmap(fullBitmap, 0, 0, width, height).also {
                    fullBitmap.recycle()
                }
            } else {
                fullBitmap
            }

            reusableOut.reset()
            croppedBitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, reusableOut)
            val jpegBytes = reusableOut.toByteArray()
            croppedBitmap.recycle()

            latestFrameRef.set(
                MirrorFrame(
                    jpeg = jpegBytes,
                    width = width,
                    height = height,
                    capturedAtMs = now,
                    signature = signature,
                )
            )
            _frameCount.value = _frameCount.value + 1L
        } catch (_: Throwable) {
            // Keep mirror alive if a single frame glitches during rotation/unlock
        } finally {
            runCatching { image.close() }
        }
    }

    private fun displayMetrics(): Triple<Int, Int, Int> {
        val wm = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = appContext.resources.displayMetrics.densityDpi
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            Triple(bounds.width(), bounds.height(), density)
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            Triple(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private fun cleanupResources() {
        val vd = virtualDisplay
        virtualDisplay = null
        runCatching { vd?.release() }

        val ir = imageReader
        imageReader = null
        runCatching { ir?.setOnImageAvailableListener(null, null) }
        runCatching { ir?.close() }

        val mp = mediaProjection
        mediaProjection = null
        runCatching { mp?.stop() }

        val thread = mirrorThread
        mirrorThread = null
        mirrorHandler = null
        runCatching { thread?.quitSafely() }

        latestFrameRef.set(null)
        lastSignature = 0L
        lastEncodeAtMs = 0L
    }

    companion object {
        /**
         * Computes even-pixel dimensions preserving aspect ratio so MediaProjection / codecs stay happy.
         */
        fun computeMirrorSize(screenWidth: Int, screenHeight: Int, maxDimension: Int): Pair<Int, Int> {
            val safeW = max(1, screenWidth)
            val safeH = max(1, screenHeight)
            val longest = max(safeW, safeH)
            val scale = if (longest > maxDimension) maxDimension.toDouble() / longest.toDouble() else 1.0
            val w = ((safeW * scale).roundToInt().coerceAtLeast(2) / 2) * 2
            val h = ((safeH * scale).roundToInt().coerceAtLeast(2) / 2) * 2
            return Pair(w, h)
        }

        /**
         * Lightweight 64-bit hash sampling an 8x8 grid of pixels directly from the RGBA buffer
         * to skip encoding identical frames without allocating memory.
         */
        private fun computeFastSignature(
            buffer: java.nio.ByteBuffer,
            rowStride: Int,
            pixelStride: Int,
            width: Int,
            height: Int,
        ): Long {
            var hash = -0x340d631b7bdddcdbL
            val capacity = buffer.capacity()
            val stepX = max(1, width / 8)
            val stepY = max(1, height / 8)
            var y = stepY / 2
            while (y < height) {
                var x = stepX / 2
                while (x < width) {
                    val idx = y * rowStride + x * pixelStride
                    if (idx + 3 < capacity) {
                        val b0 = buffer.get(idx).toLong() and 0xFFL
                        val b1 = buffer.get(idx + 1).toLong() and 0xFFL
                        val b2 = buffer.get(idx + 2).toLong() and 0xFFL
                        hash = (hash xor (b0 or (b1 shl 8) or (b2 shl 16))) * 0x100000001b3L
                    }
                    x += stepX
                }
                y += stepY
            }
            return hash
        }
    }
}
