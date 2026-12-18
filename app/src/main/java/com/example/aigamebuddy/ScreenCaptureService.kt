package com.example.aigamebuddy

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.IBinder
import android.os.SystemClock
import android.util.Base64
import androidx.core.app.ServiceCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Tasks
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class ScreenCaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val ACTION_STOP = "com.example.aigamebuddy.STOP_CAPTURE"
        const val EXTRA_PASSIVE_OBSERVATION = "extra_passive_observation"
        private const val CHANNEL_ID = "screen_capture_channel"
        private const val NOTIFICATION_ID = 1001
        private const val OCR_INTERVAL_MS = 1_500L
        private const val PREVIEW_FRAME_INTERVAL_MS = 750L
        // Passive geometry extraction is CPU-heavy; cap it to one sampled frame per second.
        private const val PASSIVE_ANALYSIS_INTERVAL_MS = 1_000L
        private const val MAX_CAPTURE_FRAME_PIXELS = 4_194_304L
        private val previewFrameLock = Any()
        private var latestPreviewFrame: Bitmap? = null
        private val latestFrame = AtomicReference<String?>(null)
        private val latestOcr = AtomicReference<CryptoHexOcrSnapshot?>(null)
        private val latestPassiveObservation = AtomicReference<CryptoHexPassiveObservationSnapshot?>(null)
        private val latestFrameId = AtomicLong(0L)
        private val frameRegions = AtomicReference<CryptoHexFrameRegions?>(null)
        private val running = AtomicBoolean(false)
        @Volatile private var passiveMode = false
        fun getLatestFrameBase64(): String? = latestFrame.get()
        fun hasLatestFrameData(): Boolean = if (passiveMode) {
            latestPassiveObservation.get()?.frameId?.let { it > 0L } == true
        } else {
            latestFrame.get() != null
        }
        /**
         * Returns an owned copy. Callers may crop/recycle it without racing the
         * capture worker, which retains and replaces its own immutable snapshot.
         */
        fun getLatestFrameBitmapCopy(): Bitmap? = synchronized(previewFrameLock) {
            val frame = latestPreviewFrame
            if (frame == null || frame.isRecycled || frame.width <= 0 || frame.height <= 0) {
                null
            } else {
                frame.copy(Bitmap.Config.ARGB_8888, false)
            }
        }
        fun getLatestOcrSnapshot(): CryptoHexOcrSnapshot? = latestOcr.get()
        fun getLatestPassiveObservation(): CryptoHexPassiveObservationSnapshot? = latestPassiveObservation.get()
        fun isPassiveObservationMode(): Boolean = passiveMode
        fun getLatestFrameId(): Long = latestFrameId.get()
        fun hasCryptoHexFrameRegions(): Boolean = frameRegions.get() != null
        fun setCryptoHexFrameRegions(regions: CryptoHexFrameRegions?) {
            if (passiveMode) {
                frameRegions.set(null)
                return
            }
            // Keep the same object while values are unchanged so an in-flight OCR
            // callback is not rejected merely because the UI refreshes its draft.
            frameRegions.updateAndGet { current -> if (current == regions) current else regions }
        }
        fun isRunning(): Boolean = running.get()
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var textRecognizer: TextRecognizer? = null
    private val ocrInFlight = AtomicBoolean(false)
    private val captureCancelled = AtomicBoolean(true)
    private val ocrGeneration = AtomicLong(0L)
    private val ocrCycleGuard = CryptoHexOcrCycleGuard()
    private var lastOcrAtMs = 0L
    private var lastPreviewFrameAtMs = 0L
    private var lastPassiveAnalysisAtMs = 0L
    // Reused only by the serialized capture worker; never handed to async OCR/UI.
    private var captureBitmap: Bitmap? = null
    private val passiveObserver = CryptoHexPassiveFrameObserver()

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            releaseCapture(stopProjection = false, removeNotification = true)
            passiveMode = false
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseCapture()
            passiveMode = false
            stopSelf()
            return START_NOT_STICKY
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData = readResultData(intent)
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        passiveMode = intent?.getBooleanExtra(EXTRA_PASSIVE_OBSERVATION, false) ?: false
        try {
            createNotificationChannel()
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this, NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            if (passiveMode) GameControlService.instance?.disableSelf()
            startCapture(resultCode, resultData)
        } catch (_: Exception) {
            releaseCapture()
            passiveMode = false
            stopSelf()
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun readResultData(intent: Intent?): Intent? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
    }

    private fun startCapture(resultCode: Int, resultData: Intent) {
        releaseCapture(removeNotification = false)
        captureCancelled.set(false)
        val metrics = resources.displayMetrics
        val width = (metrics.widthPixels / 2).coerceAtLeast(360)
        val height = (metrics.heightPixels / 2).coerceAtLeast(640)
        // Enforce the pixel budget for every capture mode before ImageReader allocates buffers.
        if (width.toLong() * height.toLong() > MAX_CAPTURE_FRAME_PIXELS) {
            passiveObserver.reset()
            releaseCapture()
            stopSelf()
            return
        }
        // Restore only a previously validated calibration matching this exact capture size.
        frameRegions.set(if (passiveMode) null else CryptoHexCalibrationStore.load(applicationContext, width, height))
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val activeProjection = manager.getMediaProjection(resultCode, resultData)
        projection = activeProjection
        activeProjection.registerCallback(projectionCallback, Handler(mainLooper))

        textRecognizer = if (passiveMode) null else TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        val thread = HandlerThread("AIGameFrameReader", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        workerThread = thread
        workerHandler = Handler(thread.looper)

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        reader.setOnImageAvailableListener({ source ->
            if (captureCancelled.get()) return@setOnImageAvailableListener
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                if (captureCancelled.get()) return@setOnImageAvailableListener
                // Count source frames, but cap expensive passive geometry analysis.
                // The finally block still closes every skipped Image object.
                val now = SystemClock.elapsedRealtime()
                val frameId = latestFrameId.incrementAndGet()
                if (passiveMode && now - lastPassiveAnalysisAtMs < PASSIVE_ANALYSIS_INTERVAL_MS) {
                    return@setOnImageAvailableListener
                }
                if (passiveMode) lastPassiveAnalysisAtMs = now

                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val paddedWidth = (plane.rowStride / pixelStride).coerceAtLeast(width)
                if (paddedWidth.toLong() * height.toLong() > MAX_CAPTURE_FRAME_PIXELS) {
                    latestPassiveObservation.set(
                        passiveObserver.observePixels(frameId, width, height, IntArray(0))
                    )
                    return@setOnImageAvailableListener
                }
                val bitmap = captureBitmap?.takeIf {
                    !it.isRecycled && it.width == paddedWidth && it.height == height
                } ?: Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888).also {
                    captureBitmap = it
                }
                bitmap.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)

                if (passiveMode) {
                    latestPassiveObservation.set(passiveObserver.observe(frameId, cropped))
                    cropped.recycle()
                } else {
                    val jpeg = ByteArrayOutputStream().use { output ->
                        cropped.compress(Bitmap.CompressFormat.JPEG, 55, output)
                        output.toByteArray()
                    }
                    latestFrame.set(Base64.encodeToString(jpeg, Base64.NO_WRAP))
                    if (now - lastPreviewFrameAtMs >= PREVIEW_FRAME_INTERVAL_MS) {
                        val snapshot = cropped.copy(Bitmap.Config.ARGB_8888, false)
                        if (snapshot != null) {
                            synchronized(previewFrameLock) {
                                val previous = latestPreviewFrame
                                latestPreviewFrame = snapshot
                                if (previous != null && !previous.isRecycled) previous.recycle()
                            }
                            lastPreviewFrameAtMs = now
                        }
                    }
                    val recognizer = textRecognizer
                val regions = frameRegions.get()
                val regionsValid = regions?.isValidFor(cropped.width, cropped.height) == true
                if (recognizer != null && regions != null &&
                    regionsValid &&
                    now - lastOcrAtMs >= OCR_INTERVAL_MS &&
                    ocrInFlight.compareAndSet(false, true)
                ) {
                    lastOcrAtMs = now
                    val request = ocrCycleGuard.begin(frameId)
                    val requestGeneration = ocrGeneration.get()
                    latestOcr.set(CryptoHexOcrParser.processing(frameId, request.requestId, now))
                    val scoreCrop = regions.scoreCrop(cropped)
                    val timerCrop = regions.timerCrop(cropped)
                    if (scoreCrop == null || timerCrop == null) {
                        scoreCrop?.recycle()
                        timerCrop?.recycle()
                        cropped.recycle()
                        if (ocrCycleGuard.finish(request)) {
                            latestOcr.set(CryptoHexOcrParser.failed(frameId, request.requestId, now, IllegalStateException("HUD crop unavailable")))
                            ocrInFlight.set(false)
                        }
                    } else {
                        try {
                            val scoreTask = recognizer.process(InputImage.fromBitmap(scoreCrop, 0))
                            val timerTask = recognizer.process(InputImage.fromBitmap(timerCrop, 0))
                            Tasks.whenAllComplete(scoreTask, timerTask).addOnCompleteListener {
                                try {
                                    if (!captureCancelled.get() && ocrGeneration.get() == requestGeneration &&
                                        ocrCycleGuard.isCurrent(request) && frameRegions.get() === regions) {
                                        try {
                                            if (scoreTask.isSuccessful && timerTask.isSuccessful) {
                                                val hudText = "Score ${scoreTask.result.text} Timer ${timerTask.result.text}"
                                                val status = if (hudText.isBlank() || scoreTask.result.text.isBlank() || timerTask.result.text.isBlank())
                                                    CryptoHexOcrStatus.EMPTY else CryptoHexOcrStatus.SUCCESS
                                                latestOcr.set(
                                                    CryptoHexOcrParser.parse(
                                                        hudText,
                                                        capturedAtMs = now,
                                                        gameHudValidated = true,
                                                        frameId = frameId,
                                                        requestId = request.requestId,
                                                        status = status
                                                    )
                                                )
                                            } else {
                                                latestOcr.set(CryptoHexOcrParser.failed(frameId, request.requestId, now,
                                                    IllegalStateException("ML Kit OCR task failed")))
                                            }
                                        } catch (error: Exception) {
                                            latestOcr.set(CryptoHexOcrParser.failed(frameId, request.requestId, now, error))
                                        }
                                    }
                                } finally {
                                    if (!scoreCrop.isRecycled) scoreCrop.recycle()
                                    if (!timerCrop.isRecycled) timerCrop.recycle()
                                    if (!cropped.isRecycled) cropped.recycle()
                                    if (ocrCycleGuard.finish(request)) ocrInFlight.set(false)
                                }
                            }
                        } catch (error: Exception) {
                            if (!scoreCrop.isRecycled) scoreCrop.recycle()
                            if (!timerCrop.isRecycled) timerCrop.recycle()
                            if (!cropped.isRecycled) cropped.recycle()
                            if (ocrCycleGuard.finish(request)) {
                                latestOcr.set(CryptoHexOcrParser.failed(frameId, request.requestId, now, error))
                                ocrInFlight.set(false)
                            }
                        }
                    }
                } else {
                    // Without an explicit device calibration, never OCR the full screen.
                    cropped.recycle()
                    if (!regionsValid) latestOcr.set(CryptoHexOcrParser.waitingForCalibration(frameId, now))
                    }
                }
            } catch (_: Exception) {
                // Lewati frame yang gagal diproses.
            } finally {
                image.close()
            }
        }, workerHandler)

        virtualDisplay = activeProjection.createVirtualDisplay(
            "AIGamerScreen", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, workerHandler
        )
        running.set(true)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "AI Gamer Screen Capture", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder.setContentTitle("AI Gamer Agent aktif")
            .setContentText(if (passiveMode) "Observasi pasif baca-saja sedang berjalan" else "Pengamatan layar dan OCR offline sedang berjalan")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .build()
    }

    private fun releaseCapture(
        stopProjection: Boolean = true,
        removeNotification: Boolean = true
    ) {
        // Emergency cancellation is the first operation: callbacks stop accepting work immediately.
        captureCancelled.set(true)
        ocrGeneration.incrementAndGet()
        running.set(false)
        latestFrame.set(null)
        latestOcr.set(null)
        latestPassiveObservation.set(null)
        passiveObserver.reset()
        frameRegions.set(null)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        val captureWorker = workerHandler
        captureWorker?.post {
            captureBitmap?.let { if (!it.isRecycled) it.recycle() }
            captureBitmap = null
        }
        workerThread?.quitSafely()
        workerThread = null
        workerHandler = null
        textRecognizer?.close()
        textRecognizer = null
        ocrCycleGuard.cancelCycle()
        ocrInFlight.set(false)
        lastOcrAtMs = 0L
        lastPreviewFrameAtMs = 0L
        synchronized(previewFrameLock) {
            latestPreviewFrame?.let { if (!it.isRecycled) it.recycle() }
            latestPreviewFrame = null
        }
        val oldProjection = projection
        projection = null
        if (stopProjection) oldProjection?.stop()
        if (removeNotification) stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        releaseCapture()
        passiveMode = false
        super.onDestroy()
    }

}
