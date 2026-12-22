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
import android.util.Log
import androidx.core.app.ServiceCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class ScreenCaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val ACTION_STOP = "com.example.aigamebuddy.STOP_CAPTURE"
        const val EXTRA_PASSIVE_OBSERVATION = "extra_passive_observation"
        const val EXTRA_PASSIVE_OCR_ENABLED = "extra_passive_ocr_enabled"
        private const val CHANNEL_ID = "screen_capture_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "AIGameCapture"
        private const val OCR_INTERVAL_MS = 1_500L
        private const val PASSIVE_OCR_INTERVAL_MS = 1_500L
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
        private val captureDiagnostics = CryptoHexCaptureDiagnostics()
        private val running = AtomicBoolean(false)
        @Volatile private var passiveMode = false
        @Volatile private var passiveOcrEnabled = false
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
        internal fun getCaptureDiagnosticsSnapshot(): CryptoHexCaptureDiagnostics.Snapshot = captureDiagnostics.snapshot()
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

    private var sessionStartedAtEpochMs: Long = 0L
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var textRecognizer: TextRecognizer? = null
    @Volatile private var ocrExecutor: ExecutorService? = null
    private val ocrInFlight = AtomicBoolean(false)
    private val captureCancelled = AtomicBoolean(true)
    private val ocrGeneration = AtomicLong(0L)
    private val ocrCycleGuard = CryptoHexOcrCycleGuard()
    private val ocrPublicationLock = Any()
    private var lastOcrAtMs = 0L
    private var lastPreviewFrameAtMs = 0L
    private val passiveFramePolicy = CryptoHexCaptureFramePolicy(PASSIVE_ANALYSIS_INTERVAL_MS, MAX_CAPTURE_FRAME_PIXELS)
    // Each capture session owns a distinct worker-only bitmap slot.
    private class CaptureBitmapSlot(var bitmap: Bitmap? = null)
    private var captureBitmapSlot: CaptureBitmapSlot? = null
    private val passiveObserver = CryptoHexPassiveFrameObserver()
    private var captureResources = CaptureResourceRegistry { name, error ->
        Log.w(TAG, "Capture resource release failed: $name", error)
    }

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            releaseCapture(stopProjection = false, removeNotification = true)
            passiveMode = false
            passiveOcrEnabled = false
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            releaseCapture(queueFinalDiagnostics = true)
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
        passiveOcrEnabled = !passiveMode || (intent?.getBooleanExtra(EXTRA_PASSIVE_OCR_ENABLED, false) ?: false)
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
        releaseCapture(removeNotification = false, emitFinalDiagnostics = false)
        captureResources = CaptureResourceRegistry { name, error ->
            captureDiagnostics.onResourceReleaseFailure()
            Log.w(TAG, "Capture resource release failed: $name", error)
        }
        captureDiagnostics.reset()
        sessionStartedAtEpochMs = System.currentTimeMillis()
        passiveFramePolicy.reset()
        if (passiveMode) Log.i(TAG, "passive_capture_start mode=${if (passiveOcrEnabled) "read_only_ocr_enabled" else "metadata_only_ocr_off"}")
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

        // Metadata-only passive sessions default to OCR OFF. OCR is initialized only
        // when a separate explicit intent flag enables the already-approved fixture OCR.
        val initializeOcr = PassiveCaptureOcrPolicy.shouldInitializeRecognizer(passiveMode, passiveOcrEnabled)
        textRecognizer = if (initializeOcr) {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        } else null
        ocrExecutor = if (initializeOcr) Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "AIGameOcrWorker").apply { priority = Thread.NORM_PRIORITY }
        } else null

        val captureSlot = CaptureBitmapSlot()
        val thread = HandlerThread("AIGameFrameReader", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }
        val handler = Handler(thread.looper)
        workerThread = thread
        workerHandler = handler
        captureBitmapSlot = captureSlot
        captureResources.register("capture-worker") {
            handler.post {
                captureSlot.bitmap?.let { if (!it.isRecycled) it.recycle() }
                captureSlot.bitmap = null
            }
            thread.quitSafely()
            if (workerThread === thread) workerThread = null
            if (workerHandler === handler) workerHandler = null
            if (captureBitmapSlot === captureSlot) captureBitmapSlot = null
        }

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        captureResources.register("image-reader") {
            reader.setOnImageAvailableListener(null, null)
            reader.close()
            if (imageReader === reader) imageReader = null
        }
        reader.setOnImageAvailableListener({ source ->
            if (captureCancelled.get()) return@setOnImageAvailableListener
            val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
            var pendingCrop: Bitmap? = null
            try {
                if (passiveMode) captureDiagnostics.onFrameAcquired()
                if (captureCancelled.get()) return@setOnImageAvailableListener
                // Count source frames, but cap expensive passive geometry analysis.
                // The finally block still closes every skipped Image object.
                val now = SystemClock.elapsedRealtime()
                val frameId = latestFrameId.incrementAndGet()
                if (passiveMode && !passiveFramePolicy.shouldAnalyze(now)) {
                    captureDiagnostics.onFrameDropped()
                    return@setOnImageAvailableListener
                }

                val plane = image.planes[0]
                val pixelStride = plane.pixelStride
                val paddedWidth = (plane.rowStride / pixelStride).coerceAtLeast(width)
                if (!passiveFramePolicy.isWithinPixelBudget(paddedWidth, height)) {
                    if (passiveMode) captureDiagnostics.onFrameDropped()
                    latestPassiveObservation.set(
                        passiveObserver.observePixels(frameId, width, height, IntArray(0))
                    )
                    return@setOnImageAvailableListener
                }
                val bitmap = captureSlot.bitmap?.takeIf {
                    !it.isRecycled && it.width == paddedWidth && it.height == height
                } ?: run {
                    captureSlot.bitmap?.let { if (!it.isRecycled) it.recycle() }
                    Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888).also {
                        captureSlot.bitmap = it
                    }
                }
                bitmap.copyPixelsFromBuffer(plane.buffer)
                val cropped = Bitmap.createBitmap(bitmap, 0, 0, width, height)
                pendingCrop = cropped

                if (passiveMode) {
                    val orientation = when (resources.configuration.orientation) {
                        android.content.res.Configuration.ORIENTATION_PORTRAIT -> "portrait"
                        android.content.res.Configuration.ORIENTATION_LANDSCAPE -> "landscape"
                        else -> "undefined"
                    }
                    captureDiagnostics.onObservedFrame(frameId, cropped.width, cropped.height, orientation)
                    val analysisStartedAt = SystemClock.elapsedRealtime()
                    latestPassiveObservation.set(passiveObserver.observe(frameId, cropped))
                    val runtime = Runtime.getRuntime()
                    captureDiagnostics.onFrameAnalyzed(
                        SystemClock.elapsedRealtime() - analysisStartedAt,
                        runtime.totalMemory() - runtime.freeMemory(),
                        runtime.totalMemory()
                    )
                    try {
                        captureDiagnostics.onRuntimeMemorySample(CryptoHexRuntimeMemoryDiagnostics.sample())
                    } catch (error: Exception) {
                        captureDiagnostics.onPassiveException()
                        Log.w(TAG, "passive_memory_sample_failed", error)
                    }
                    val recognizer = textRecognizer
                    if (passiveOcrEnabled && recognizer != null &&
                        CryptoHexApprovedHudRoi.isValidFor(cropped.width, cropped.height) &&
                        now - lastOcrAtMs >= PASSIVE_OCR_INTERVAL_MS &&
                        ocrInFlight.compareAndSet(false, true)
                    ) {
                        lastOcrAtMs = now
                        enqueueOcrFrame(
                            cropped, frameId, now, null, recognizer,
                            approvedPassiveRoi = CryptoHexApprovedHudRoi
                        )
                        pendingCrop = null
                    } else {
                        // Dimension mismatch is fail-closed: no scaling and no OCR.
                        if (passiveOcrEnabled && recognizer != null &&
                            !CryptoHexApprovedHudRoi.isValidFor(cropped.width, cropped.height)
                        ) {
                            publishOcrIfCurrent(
                                ocrGeneration.get(),
                                CryptoHexOcrParser.waitingForCalibration(frameId, now)
                            )
                        }
                        cropped.recycle()
                        pendingCrop = null
                    }
                } else {
                    val frameBitmap = cropped
                    val jpeg = ByteArrayOutputStream().use { output ->
                        frameBitmap.compress(Bitmap.CompressFormat.JPEG, 55, output)
                        output.toByteArray()
                    }
                    latestFrame.set(Base64.encodeToString(jpeg, Base64.NO_WRAP))
                    if (now - lastPreviewFrameAtMs >= PREVIEW_FRAME_INTERVAL_MS) {
                        val snapshot = frameBitmap.copy(Bitmap.Config.ARGB_8888, false)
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
                    val regionsValid = regions?.isValidFor(frameBitmap.width, frameBitmap.height) == true
                    if (recognizer != null && regions != null && regionsValid &&
                        now - lastOcrAtMs >= OCR_INTERVAL_MS &&
                        ocrInFlight.compareAndSet(false, true)
                    ) {
                        lastOcrAtMs = now
                        enqueueOcrFrame(frameBitmap, frameId, now, regions, recognizer)
                        pendingCrop = null
                    } else {
                        // Without an explicit device calibration, never OCR the full screen.
                        frameBitmap.recycle()
                        pendingCrop = null
                        if (!regionsValid) publishOcrIfCurrent(
                            ocrGeneration.get(),
                            CryptoHexOcrParser.waitingForCalibration(frameId, now)
                        )
                    }
                }
            } catch (error: Exception) {
                if (passiveMode) {
                    captureDiagnostics.onFrameDropped()
                    captureDiagnostics.onPassiveException()
                    Log.w(TAG, "passive_frame_processing_failed frameId=${latestFrameId.get()}", error)
                }
                pendingCrop?.let { if (!it.isRecycled) it.recycle() }
                // Lewati frame yang gagal diproses.
            } finally {
                image.close()
            }
        }, handler)

        val display = activeProjection.createVirtualDisplay(
            "AIGamerScreen", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, handler
        )
        virtualDisplay = display
        captureResources.register("virtual-display") {
            display.release()
            if (virtualDisplay === display) virtualDisplay = null
        }
        running.set(true)
    }


    /**
     * Transfers ownership of the frame bitmap to the OCR dispatcher. The bitmap
     * and both crops remain alive until ML Kit's asynchronous tasks complete.
     * STOP invalidates publication through the generation token, but never
     * recycles memory still potentially read by ML Kit.
     */
    private fun publishOcrIfCurrent(
        generation: Long,
        snapshot: CryptoHexOcrSnapshot,
        request: CryptoHexOcrRequest? = null
    ) {
        synchronized(ocrPublicationLock) {
            if (!captureCancelled.get() && ocrGeneration.get() == generation &&
                (request == null || ocrCycleGuard.isCurrent(request))
            ) {
                latestOcr.set(snapshot)
            } else {
                captureDiagnostics.onCallbackSuppressedAfterStop()
                Log.i(TAG, "ocr_callback_suppressed_after_stop generation=$generation")
            }
        }
    }

    private fun enqueueOcrFrame(
        cropped: Bitmap,
        frameId: Long,
        capturedAtMs: Long,
        regions: CryptoHexFrameRegions?,
        recognizer: TextRecognizer,
        approvedPassiveRoi: CryptoHexApprovedHudRoi? = null
    ) {
        val request = ocrCycleGuard.begin(frameId)
        val requestGeneration = ocrGeneration.get()
        publishOcrIfCurrent(
            requestGeneration,
            CryptoHexOcrParser.processing(frameId, request.requestId, capturedAtMs),
            request
        )
        val executor = ocrExecutor
        if (executor == null || captureCancelled.get()) {
            if (!cropped.isRecycled) cropped.recycle()
            ocrCycleGuard.finish(request)
            ocrInFlight.set(false)
            return
        }
        try {
            executor.execute {
                var scoreCrop: Bitmap? = null
                var timerCrop: Bitmap? = null
                val resourceLease = OcrResourceLease {
                    scoreCrop?.let { if (!it.isRecycled) it.recycle() }
                    timerCrop?.let { if (!it.isRecycled) it.recycle() }
                    if (!cropped.isRecycled) cropped.recycle()
                    finishOcrRequest(request, requestGeneration, recognizer, executor)
                }
                fun observeTaskCompletion(task: Task<*>) {
                    try {
                        task.addOnCompleteListener(executor) { resourceLease.taskFinished() }
                    } catch (_: Exception) {
                        // Fallback listener avoids leaking the lease if executor listener registration fails.
                        task.addOnCompleteListener { resourceLease.taskFinished() }
                    }
                }
                try {
                    if (captureCancelled.get() || ocrGeneration.get() != requestGeneration) {
                        resourceLease.closeWhenIdle()
                        return@execute
                    }
                    val roiAllowed = if (approvedPassiveRoi != null) {
                        passiveMode && approvedPassiveRoi.isValidFor(cropped.width, cropped.height)
                    } else {
                        regions != null && !passiveMode && regions.isValidFor(cropped.width, cropped.height)
                    }
                    if (!roiAllowed) {
                        resourceLease.closeWhenIdle()
                        return@execute
                    }
                    scoreCrop = if (approvedPassiveRoi != null) {
                        approvedPassiveRoi.scoreCrop(cropped)
                    } else {
                        regions?.scoreCrop(cropped)
                    }
                    timerCrop = if (approvedPassiveRoi != null) {
                        approvedPassiveRoi.timerCrop(cropped)
                    } else {
                        regions?.timerCrop(cropped)
                    }
                    if (scoreCrop == null || timerCrop == null) {
                        val failure = IllegalStateException("HUD crop unavailable")
                        if (ocrCycleGuard.isCurrent(request)) {
                            publishOcrIfCurrent(
                                requestGeneration,
                                CryptoHexOcrParser.failed(frameId, request.requestId, capturedAtMs, failure),
                                request
                            )
                        }
                        resourceLease.closeWhenIdle()
                        return@execute
                    }

                    resourceLease.taskStarted()
                    val scoreInput = InputImage.fromBitmap(scoreCrop!!, 0)
                    val scoreTask = try {
                        captureDiagnostics.onOcrInvocation()
                        recognizer.process(scoreInput)
                    } catch (error: Exception) {
                        resourceLease.taskFinished()
                        throw error
                    }
                    observeTaskCompletion(scoreTask)

                    resourceLease.taskStarted()
                    val timerInput = InputImage.fromBitmap(timerCrop!!, 0)
                    val timerTask = try {
                        captureDiagnostics.onOcrInvocation()
                        recognizer.process(timerInput)
                    } catch (error: Exception) {
                        resourceLease.taskFinished()
                        throw error
                    }
                    observeTaskCompletion(timerTask)

                    Tasks.whenAllComplete(scoreTask, timerTask).addOnCompleteListener(executor) {
                        try {
                            if (!captureCancelled.get() &&
                                ocrGeneration.get() == requestGeneration &&
                                ocrCycleGuard.isCurrent(request) &&
                                (if (approvedPassiveRoi != null) {
                                    passiveMode && approvedPassiveRoi.isValidFor(
                                        CryptoHexApprovedHudRoi.FRAME_WIDTH,
                                        CryptoHexApprovedHudRoi.FRAME_HEIGHT
                                    )
                                } else {
                                    !passiveMode && frameRegions.get() === regions
                                })
                            ) {
                                if (scoreTask.isSuccessful && timerTask.isSuccessful) {
                                    val scoreText = scoreTask.result.text
                                    val timerText = timerTask.result.text
                                    val hudText = "Score $scoreText Timer $timerText"
                                    val status = if (hudText.isBlank() || scoreText.isBlank() || timerText.isBlank())
                                        CryptoHexOcrStatus.EMPTY else CryptoHexOcrStatus.SUCCESS
                                    publishOcrIfCurrent(
                                        requestGeneration,
                                        CryptoHexOcrParser.parse(
                                            hudText, capturedAtMs = capturedAtMs,
                                            gameHudValidated = true, frameId = frameId,
                                            requestId = request.requestId, status = status
                                        ),
                                        request
                                    )
                                } else {
                                    publishOcrIfCurrent(
                                        requestGeneration,
                                        CryptoHexOcrParser.failed(
                                            frameId, request.requestId, capturedAtMs,
                                            IllegalStateException("ML Kit OCR task failed")
                                        ),
                                        request
                                    )
                                }
                            }
                        } catch (error: Exception) {
                            if (!captureCancelled.get() && ocrGeneration.get() == requestGeneration &&
                                ocrCycleGuard.isCurrent(request)
                            ) {
                                publishOcrIfCurrent(
                                    requestGeneration,
                                    CryptoHexOcrParser.failed(frameId, request.requestId, capturedAtMs, error),
                                    request
                                )
                            }
                        } finally {
                            // Resource lease releases only after both ML Kit completion listeners run.
                            resourceLease.closeWhenIdle()
                        }
                    }
                } catch (error: Exception) {
                    if (!captureCancelled.get() && ocrGeneration.get() == requestGeneration) {
                        publishOcrIfCurrent(
                            requestGeneration,
                            CryptoHexOcrParser.failed(frameId, request.requestId, capturedAtMs, error),
                            request
                        )
                    }
                    // If the first OCR task was already submitted, its completion listener
                    // retains the crops until it is safe to recycle them.
                    resourceLease.closeWhenIdle()
                }
            }
        } catch (error: Exception) {
            if (!cropped.isRecycled) cropped.recycle()
            if (!captureCancelled.get() && ocrGeneration.get() == requestGeneration &&
                ocrCycleGuard.isCurrent(request)
            ) {
                publishOcrIfCurrent(
                    requestGeneration,
                    CryptoHexOcrParser.failed(frameId, request.requestId, capturedAtMs, error),
                    request
                )
            }
            if (ocrCycleGuard.finish(request)) ocrInFlight.set(false)
            executor.shutdown()
        }
    }

    private fun finishOcrRequest(
        request: CryptoHexOcrRequest,
        requestGeneration: Long,
        recognizer: TextRecognizer,
        executor: ExecutorService
    ) {
        ocrCycleGuard.finish(request)
        ocrInFlight.set(false)
        if (captureCancelled.get() || ocrGeneration.get() != requestGeneration) {
            try { recognizer.close() } catch (_: Exception) { }
            executor.shutdown()
            if (textRecognizer === recognizer) textRecognizer = null
            if (ocrExecutor === executor) ocrExecutor = null
        }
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
        removeNotification: Boolean = true,
        emitFinalDiagnostics: Boolean = true,
        queueFinalDiagnostics: Boolean = false
    ) {
        // Preserve session type before teardown resets service state.
        val wasPassiveMode = passiveMode
        synchronized(ocrPublicationLock) {
            captureCancelled.set(true)
            ocrGeneration.incrementAndGet()
            ocrCycleGuard.cancelCycle()
            latestOcr.set(null)
        }
        running.set(false)
        latestFrame.set(null)
        latestPassiveObservation.set(null)
        passiveObserver.reset()
        frameRegions.set(null)
        captureResources.releaseAll()
        if (!ocrInFlight.get()) {
            textRecognizer?.close()
            textRecognizer = null
            ocrExecutor?.shutdown()
            ocrExecutor = null
        }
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
        if (wasPassiveMode && emitFinalDiagnostics) {
            val stats = captureDiagnostics.snapshot()
            Log.i(TAG, "passive_capture_final acquired=${stats.framesAcquired} analyzed=${stats.framesAnalyzed} " +
                "dropped=${stats.framesDropped} dropRatio=${stats.dropRatio} " +
                "lastLatencyMs=${stats.lastAnalysisLatencyMs} maxLatencyMs=${stats.maxAnalysisLatencyMs} " +
                "heapUsedBytes=${stats.sampledHeapUsedBytes} peakHeapUsedBytes=${stats.peakSampledHeapUsedBytes} " +
                "heapCommittedBytes=${stats.sampledHeapCommittedBytes} " +
                "nativeHeapAllocatedBytes=${stats.nativeHeapAllocatedBytes} " +
                "peakNativeHeapAllocatedBytes=${stats.peakNativeHeapAllocatedBytes} " +
                "nativeHeapSizeBytes=${stats.nativeHeapSizeBytes} nativeHeapFreeBytes=${stats.nativeHeapFreeBytes} " +
                "nativePssKb=${stats.nativePssKb} graphicsPssKb=${stats.graphicsPssKb ?: "unavailable"} " +
                "lastFrameId=${stats.lastFrameId} lastFrameWidth=${stats.lastFrameWidth} " +
                "lastFrameHeight=${stats.lastFrameHeight} orientation=${stats.lastFrameOrientation} " +
                "ocrInvocationCount=${stats.ocrInvocationCount} " +
                "callbacksSuppressedAfterStop=${stats.callbacksSuppressedAfterStop} " +
                "passiveExceptionCount=${stats.passiveExceptionCount} " +
                "resourceReleaseFailureCount=${stats.resourceReleaseFailureCount} " +
                "ocrMode=${if (passiveOcrEnabled) "enabled" else "off"}")
            if (queueFinalDiagnostics) {
                try {
                val appInfo = packageManager.getPackageInfo(packageName, 0)
                val payload = GitHubDiagnosticPayload(
                    appVersion = appInfo.versionName ?: "unknown",
                    buildId = appInfo.versionCode.toString(),
                    startedAtEpochMs = sessionStartedAtEpochMs.coerceAtLeast(0L),
                    stoppedAtEpochMs = System.currentTimeMillis(),
                    passiveMode = true,
                    ocrInvocationCount = stats.ocrInvocationCount,
                    framesAcquired = stats.framesAcquired,
                    framesAnalyzed = stats.framesAnalyzed,
                    framesDropped = stats.framesDropped,
                    dropRatio = stats.dropRatio,
                    lastFrameId = stats.lastFrameId,
                    lastFrameWidth = stats.lastFrameWidth,
                    lastFrameHeight = stats.lastFrameHeight,
                    lastFrameOrientation = stats.lastFrameOrientation,
                    lastAnalysisLatencyMs = stats.lastAnalysisLatencyMs,
                    maxAnalysisLatencyMs = stats.maxAnalysisLatencyMs,
                    totalAnalysisLatencyMs = stats.totalAnalysisLatencyMs,
                    heapUsedBytes = stats.sampledHeapUsedBytes,
                    peakHeapUsedBytes = stats.peakSampledHeapUsedBytes,
                    heapCommittedBytes = stats.sampledHeapCommittedBytes,
                    nativeHeapAllocatedBytes = stats.nativeHeapAllocatedBytes,
                    nativeHeapSizeBytes = stats.nativeHeapSizeBytes,
                    nativeHeapFreeBytes = stats.nativeHeapFreeBytes,
                    nativePssKb = stats.nativePssKb,
                    graphicsPssKb = stats.graphicsPssKb,
                    callbacksSuppressedAfterStop = stats.callbacksSuppressedAfterStop,
                    passiveExceptionCount = stats.passiveExceptionCount,
                    resourceReleaseFailureCount = stats.resourceReleaseFailureCount,
                    stopCompleted = true
                )
                if (GitHubDiagnosticQueue(applicationContext).enqueue(payload)) {
                    Log.i(TAG, "passive_diagnostic_queued session=${payload.sessionId}")
                }
                } catch (error: Exception) {
                    Log.w(TAG, "passive_diagnostic_queue_failed type=${error.javaClass.simpleName}")
                }
            }
        }
    }

    override fun onDestroy() {
        releaseCapture()
        passiveMode = false
        super.onDestroy()
    }

}
