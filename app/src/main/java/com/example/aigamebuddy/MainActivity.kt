package com.example.aigamebuddy

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private lateinit var projectionManager: MediaProjectionManager
    private var onVoiceCommand: ((String) -> Unit)? = null
    private var passiveObservationRequested = false

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val captureIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
                    putExtra(ScreenCaptureService.EXTRA_PASSIVE_OBSERVATION, passiveObservationRequested)
                    // Evidence-only passive capture is metadata-only; OCR must remain disabled.
                    putExtra(ScreenCaptureService.EXTRA_PASSIVE_OCR_ENABLED, false)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(captureIntent)
                else startService(captureIntent)
                Toast.makeText(this, if (passiveObservationRequested) "Observasi pasif baca-saja aktif." else "Izin tangkap layar diberikan.", Toast.LENGTH_SHORT).show()
                passiveObservationRequested = false
            } else {
                Toast.makeText(this, "Izin tangkap layar dibatalkan.", Toast.LENGTH_SHORT).show()
                passiveObservationRequested = false
            }
        }

    private val speechLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val spoken = result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                if (!spoken.isNullOrBlank()) onVoiceCommand?.invoke(spoken)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        projectionManager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        setContent {
            MaterialTheme {
                var command by remember { mutableStateOf("Amati permainan dan sarankan strategi terbaik.") }
                var autoPlay by remember { mutableStateOf(false) }
                var refresh by remember { mutableIntStateOf(0) }
                var calibrationPanelOpen by remember { mutableStateOf(false) }
                var githubToken by remember { mutableStateOf("") }
                val diagnosticQueue = remember { GitHubDiagnosticQueue(this@MainActivity) }
                var uploaderEnabled by remember { mutableStateOf(diagnosticQueue.isEnabled()) }
                var uploaderConfigured by remember { mutableStateOf(runCatching { !GitHubTokenStore(this@MainActivity).read().isNullOrBlank() }.getOrDefault(false)) }
                val rollerCoinInstallStatus = remember(refresh) {
                    RollerCoinCompatibility.detectInstallStatus(this@MainActivity.packageManager)
                }

                LaunchedEffect(Unit) {
                    while (true) {
                        delay(1500)
                        refresh++
                    }
                }

                onVoiceCommand = { spoken ->
                    command = spoken
                    handleCommand(spoken) { autoPlay = it }
                    refresh++
                }

                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("AI Gamer Agent", style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "RollerCoin Android: " + when (rollerCoinInstallStatus) {
                                RollerCoinCompatibility.InstallStatus.INSTALLED -> "TERPASANG"
                                RollerCoinCompatibility.InstallStatus.NOT_INSTALLED -> "BELUM TERPASANG"
                                RollerCoinCompatibility.InstallStatus.UNKNOWN -> "TIDAK DIKETAHUI"
                            }
                        )
                        Text("Pengamatan layar: ${if (ScreenCaptureService.isRunning()) "Aktif" else "Nonaktif"}")
                        Text("Kontrol sentuh: ${if (GameControlService.instance != null) "Terhubung" else "Belum terhubung"}")
                        Text(
                            "Autopilot: " + if (autoPlay) "AKTIF" else
                                if (GameControlService.AI_DECISION_ENGINE_READY) "NONAKTIF" else "DIKUNCI — engine AI belum terhubung"
                        )
                        Text("Mode observasi: ${if (ScreenCaptureService.isPassiveObservationMode()) "PASIF BACA-SAJA" else "NORMAL"}")
                        Text("Hasil geometri pasif: ${ScreenCaptureService.getLatestPassiveObservation()?.status ?: "BELUM ADA"}")
                        Text("Penyegaran status: $refresh")

                        if (GameControlService.instance == null) {
                            OutlinedButton(
                                onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Buka Pengaturan Aksesibilitas") }
                        }

                        Button(
                            onClick = {
                                projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Aktifkan Pengamatan Layar") }

                        OutlinedButton(
                            onClick = {
                                GameControlService.instance?.stopAutoPlay()
                                passiveObservationRequested = true
                                projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Mulai Observasi Pasif (Baca-Saja)") }

                        Text("Mode pasif metadata-only: OCR, kalibrasi tersimpan, ekspor frame, sentuhan, dan gesture dinonaktifkan. Nonaktifkan Aksesibilitas AI Gamer di pengaturan Android sebelum mulai.")

                        Text("Pengiriman laporan diagnostik GitHub", style = MaterialTheme.typography.titleMedium)
                        Text("Opsional dan NONAKTIF secara default. Saat diaktifkan, hanya laporan angka diagnostik dari sesi observasi pasif yang selesai dikirim sebagai GitHub Issue. Tidak mengirim gambar, teks OCR, perintah, atau memori sesi.")
                        Text("PERHATIAN PRIVASI: repository GitHub ini bersifat PUBLIK. Issue diagnostik yang diunggah dapat dilihat siapa saja. Aktifkan hanya jika Anda menyetujui publikasi angka diagnostik yang telah disaring.")
                        OutlinedTextField(
                            value = githubToken,
                            onValueChange = { githubToken = it },
                            label = { Text("Fine-grained GitHub token") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("Buat token khusus repo AI-GAMER-SUPER-AGENT dengan Issues: Read and write. Metadata: Read diberikan otomatis. Jangan gunakan token dengan akses ke repo lain.")
                        OutlinedButton(
                            enabled = githubToken.isNotBlank(),
                            onClick = {
                                try {
                                    GitHubTokenStore(this@MainActivity).save(githubToken)
                                    diagnosticQueue.reschedulePending()
                                    githubToken = ""
                                    uploaderConfigured = true
                                    Toast.makeText(this@MainActivity, "Token terenkripsi tersimpan di Android Keystore.", Toast.LENGTH_LONG).show()
                                } catch (error: Exception) {
                                    Toast.makeText(this@MainActivity, "Token tidak disimpan: penyimpanan aman tidak tersedia atau format token tidak valid.", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Simpan Token dengan Aman") }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("Izinkan upload otomatis")
                                Text(if (uploaderEnabled) "AKTIF — hanya sesi pasif selesai" else "NONAKTIF")
                            }
                            Switch(
                                checked = uploaderEnabled,
                                enabled = uploaderConfigured,
                                onCheckedChange = { enabled ->
                                    diagnosticQueue.setEnabled(enabled)
                                    uploaderEnabled = enabled
                                }
                            )
                        }
                        Text("Antrean laporan menunggu jaringan Wi-Fi/internet tersedia. Menonaktifkan upload membatalkan pekerjaan antrean; laporan yang belum terkirim tetap tersimpan lokal.")
                        OutlinedButton(
                            enabled = uploaderConfigured || uploaderEnabled,
                            onClick = {
                                try {
                                    diagnosticQueue.setEnabled(false)
                                    GitHubTokenStore(this@MainActivity).clear()
                                    uploaderEnabled = false
                                    uploaderConfigured = false
                                    githubToken = ""
                                    Toast.makeText(this@MainActivity, "Upload dinonaktifkan dan token dihapus.", Toast.LENGTH_SHORT).show()
                                } catch (error: Exception) {
                                    Toast.makeText(this@MainActivity, "Token tidak dapat dihapus dengan aman.", Toast.LENGTH_LONG).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Nonaktifkan dan Hapus Token") }
                        Text("Antrean lokal: ${diagnosticQueue.pendingCount()} laporan belum terkirim.")

                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it },
                            label = { Text("Perintah / tujuan bermain") },
                            modifier = Modifier.fillMaxWidth()
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { launchSpeech() },
                                modifier = Modifier.weight(1f)
                            ) { Text("Perintah Suara") }

                            Button(
                                enabled = autoPlay || GameControlService.AI_DECISION_ENGINE_READY,
                                onClick = {
                                    if (autoPlay) {
                                        GameControlService.instance?.stopAutoPlay()
                                        autoPlay = false
                                    } else {
                                        val service = GameControlService.instance
                                        if (service == null || !ScreenCaptureService.isRunning()) {
                                            Toast.makeText(this@MainActivity, "Aktifkan aksesibilitas dan pengamatan layar terlebih dahulu.", Toast.LENGTH_LONG).show()
                                        } else {
                                            service.setAutoPlay(true, command)
                                            autoPlay = service.isAutoPlayEnabled()
                                        }
                                    }
                                    refresh++
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    if (autoPlay) "Hentikan AI" else
                                        if (GameControlService.AI_DECISION_ENGINE_READY) "Ambil Alih" else "AI Belum Siap"
                                )
                            }
                        }

                        Button(
                            onClick = {
                                handleCommand(command) { autoPlay = it }
                                refresh++
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Kirim Perintah") }

                        OutlinedButton(
                            onClick = {
                                GameControlService.instance?.stopAutoPlay()
                                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                                autoPlay = false
                                refresh++
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("STOP DARURAT") }

                        OutlinedButton(
                            onClick = {
                                val frame = ScreenCaptureService.getLatestFrameBase64()
                                val report = buildString {
                                    appendLine("AI GAMER AGENT - LAPORAN DIAGNOSTIK")
                                    appendLine("Waktu: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(java.util.Date())}")
                                    appendLine("Pengamatan layar berjalan: ${ScreenCaptureService.isRunning()}")
                                    appendLine("Frame tersedia: ${ScreenCaptureService.hasLatestFrameData()}")
                                    appendLine("Frame ID tangkapan terbaru: ${ScreenCaptureService.getLatestFrameId()}")
                                    appendLine("Kalibrasi sementara aktif: ${ScreenCaptureService.hasCryptoHexFrameRegions()}")
                                    val calibrationDiagnostic = CalibrationRuntimeDiagnostics.snapshot()
                                    appendLine("Status draft kalibrasi: ${calibrationDiagnostic.draftStatus}")
                                    appendLine("Alasan / detail kalibrasi: ${calibrationDiagnostic.reason}")
                                    appendLine("Region diterapkan ke layanan: ${calibrationDiagnostic.serviceApplied}")
                                    appendLine("Ukuran frame terakhir (Base64 chars): ${frame?.length ?: 0}" + if (ScreenCaptureService.isPassiveObservationMode()) " (ekspor gambar dinonaktifkan pada mode pasif)" else "")
                                    appendLine("")
                                    appendLine("=== BUKTI DIAGNOSTIK CAPTURE PASIF ===")
                                    val captureStats = ScreenCaptureService.getCaptureDiagnosticsSnapshot()
                                    appendLine("Frames acquired: ${captureStats.framesAcquired}")
                                    appendLine("Frames analyzed: ${captureStats.framesAnalyzed}")
                                    appendLine("Frames dropped: ${captureStats.framesDropped}")
                                    appendLine("Frame drop ratio: ${captureStats.dropRatio}")
                                    appendLine("Last analyzed frame ID: ${captureStats.lastFrameId}")
                                    appendLine("Delivered frame width: ${captureStats.lastFrameWidth}")
                                    appendLine("Delivered frame height: ${captureStats.lastFrameHeight}")
                                    appendLine("Delivered frame orientation: ${captureStats.lastFrameOrientation}")
                                    appendLine("OCR invocation count: ${captureStats.ocrInvocationCount}")
                                    appendLine("Last analysis latency (ms): ${captureStats.lastAnalysisLatencyMs}")
                                    appendLine("Max analysis latency (ms): ${captureStats.maxAnalysisLatencyMs}")
                                    appendLine("Total analysis latency (ms): ${captureStats.totalAnalysisLatencyMs}")
                                    appendLine("JVM heap used bytes: ${captureStats.sampledHeapUsedBytes}")
                                    appendLine("JVM heap peak bytes: ${captureStats.peakSampledHeapUsedBytes}")
                                    appendLine("JVM heap committed bytes: ${captureStats.sampledHeapCommittedBytes}")
                                    appendLine("Native heap allocated bytes: ${captureStats.nativeHeapAllocatedBytes}")
                                    appendLine("Native heap peak allocated bytes: ${captureStats.peakNativeHeapAllocatedBytes}")
                                    appendLine("Native heap size bytes: ${captureStats.nativeHeapSizeBytes}")
                                    appendLine("Native heap free bytes: ${captureStats.nativeHeapFreeBytes}")
                                    appendLine("Native PSS (KB): ${captureStats.nativePssKb}")
                                    appendLine("Graphics PSS (KB): ${captureStats.graphicsPssKb?.toString() ?: "UNAVAILABLE"}")
                                    appendLine("Callbacks suppressed after STOP: ${captureStats.callbacksSuppressedAfterStop}")
                                    appendLine("Passive exceptions: ${captureStats.passiveExceptionCount}")
                                    appendLine("Resource release failures: ${captureStats.resourceReleaseFailureCount}")
                                    appendLine("Catatan: nilai di atas adalah snapshot penghitung aplikasi; cocokkan dengan baris Logcat passive_capture_final.")
                                    val ocr = ScreenCaptureService.getLatestOcrSnapshot()
                                    appendLine("OCR snapshot tersedia: " + (ocr != null).toString())
                                    appendLine("Catatan: sesi passive metadata-only dikonfigurasi OCR-OFF.")
                                    appendLine("Status OCR: ${ocr?.status ?: "BELUM ADA SNAPSHOT"}")
                                    appendLine("Frame ID OCR: ${ocr?.frameId ?: "?"}")
                                    appendLine("Selisih frame tangkapan/OCR: ${ocr?.let { (ScreenCaptureService.getLatestFrameId() - it.frameId).coerceAtLeast(0L) } ?: "?"}")
                                    appendLine("Request ID OCR: ${ocr?.requestId ?: "?"}")
                                    appendLine("Usia snapshot OCR (ms): ${ocr?.let { (android.os.SystemClock.elapsedRealtime() - it.updatedAtElapsedRealtimeMs).coerceAtLeast(0L) } ?: "?"}")
                                    appendLine("Error OCR: ${ocr?.errorMessage ?: "-"}")
                                    appendLine("Tipe layar OCR: ${ocr?.screenDetection?.screenType ?: "BELUM TERBACA"}")
                                    appendLine("Timer OCR (detik): ${ocr?.screenDetection?.timerSeconds ?: "?"}")
                                    appendLine("Skor OCR: ${ocr?.screenDetection?.score ?: "?"}")
                                    appendLine("Teks OCR: ${ocr?.text?.take(500) ?: "Belum ada hasil"}")
                                    appendLine("Accessibility terhubung: ${GameControlService.instance != null}")
                                    appendLine("Autopilot aktif: ${GameControlService.instance?.isAutoPlayEnabled() == true}")
                                    appendLine("Perintah terakhir: $command")
                                    appendLine("Memori sesi:")
                                    appendLine(ExperienceMemory.recentSummary())
                                    appendLine("Catatan: laporan ini tidak menyertakan gambar layar atau API key.")
                                }
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Laporan Diagnostik AI Gamer")
                                    putExtra(Intent.EXTRA_TEXT, report)
                                }
                                startActivity(Intent.createChooser(shareIntent, "Kirim laporan ke ChatGPT"))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Kirim Laporan Pengujian") }

                        Text("Memori sesi: ${ExperienceMemory.recentSummary()}")

                        OutlinedButton(
                            onClick = { calibrationPanelOpen = !calibrationPanelOpen },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (calibrationPanelOpen) "Tutup Panel Kalibrasi" else "Buka Panel Kalibrasi")
                        }

                        if (calibrationPanelOpen) {
                            CalibrationDraftPanel()
                        }
                    }
                }
            }
        }
    }

    private fun launchSpeech() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.forLanguageTag("id-ID"))
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Ucapkan perintah permainan")
        }
        try {
            speechLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Pengenalan suara tidak tersedia.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun handleCommand(text: String, setAutoPlay: (Boolean) -> Unit) {
        val service = GameControlService.instance
        val normalized = text.lowercase(Locale.ROOT)
        when {
            listOf("berhenti", "stop", "hentikan", "ambil kembali").any { normalized.contains(it) } -> {
                service?.stopAutoPlay()
                setAutoPlay(false)
            }
            listOf("ambil alih", "gantikan", "mainkan").any { normalized.contains(it) } -> {
                if (service == null || !ScreenCaptureService.isRunning()) {
                    Toast.makeText(this, "Aktifkan aksesibilitas dan pengamatan layar terlebih dahulu.", Toast.LENGTH_LONG).show()
                    setAutoPlay(false)
                } else {
                    service.setAutoPlay(true, text)
                    setAutoPlay(service.isAutoPlayEnabled())
                }
            }
            else -> {
                service?.setAutoPlay(service.isAutoPlayEnabled(), text)
                Toast.makeText(this, "Instruksi disimpan.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}


/**
 * Temporary in-memory calibration only. Validated regions are supplied to the
 * capture service for HUD OCR and cleared when this panel leaves composition.
 * No persistence or gesture/control connection is provided.
 */
@Composable
private fun CalibrationDraftPanel() {
    val bounds = remember { androidx.compose.runtime.mutableStateMapOf<String, String>() }
    var preview by remember { mutableStateOf(FiveCropPreviewState()) }
    var frameAvailable by remember { mutableStateOf(false) }
    var validationStatus by remember { mutableStateOf("BELUM DIKALIBRASI") }
    var validationReason by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            ScreenCaptureService.setCryptoHexFrameRegions(null)
            CalibrationRuntimeDiagnostics.update(
                "PANEL_DITUTUP",
                "Panel keluar dari komposisi; region sementara dibersihkan.",
                ScreenCaptureService.hasCryptoHexFrameRegions()
            )
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            val frame = ScreenCaptureService.getLatestFrameBitmapCopy()
            frameAvailable = frame != null
            if (frame == null) {
                preview = FiveCropPreviewState()
                validationStatus = "MENUNGGU FRAME"
                validationReason = "Belum ada frame aktual dari MediaProjection."
                ScreenCaptureService.setCryptoHexFrameRegions(null)
                CalibrationRuntimeDiagnostics.update(
                    "MENUNGGU_FRAME", validationReason!!,
                    ScreenCaptureService.hasCryptoHexFrameRegions()
                )
            } else {
                val values = bounds.toMap()
                val width = frame.width
                val height = frame.height
                fun rect(title: String): NormalizedRect? {
                    fun value(edge: String) = values["${title}.${edge}"]?.trim()?.toFloatOrNull()
                    val l=value("left"); val t=value("top"); val r=value("right"); val b=value("bottom")
                    return if (l != null && t != null && r != null && b != null) NormalizedRect(l,t,r,b) else null
                }
                val zoneTitles = mapOf(
                    CalibrationForbiddenZone.ANDROID_STATUS_BAR to "Status bar Android",
                    CalibrationForbiddenZone.CHROME_ADDRESS_BAR to "Chrome / address bar",
                    CalibrationForbiddenZone.AI_GAMER_INTERFACE to "Antarmuka AI Gamer",
                    CalibrationForbiddenZone.FLOATING_OVERLAY to "Floating overlay",
                    CalibrationForbiddenZone.AD_BANNER to "Banner iklan (mis. BC.GAME)",
                    CalibrationForbiddenZone.ANDROID_BOTTOM_NAVIGATION to "Navigasi bawah Android"
                )
                val draft = CalibrationDraftState(
                    frameWidth=width, frameHeight=height,
                    gameViewportNorm=rect("Viewport permainan"),
                    scoreHudNorm=rect("Area skor"), timerHudNorm=rect("Area timer"),
                    boardNorm=rect("Area pencarian papan"),
                    aggregateSlotsNorm=rect("Area gabungan tiga slot"),
                    slots=listOf(
                        SlotBoundsInput(0,rect("Slot tile kiri")),
                        SlotBoundsInput(1,rect("Slot tile tengah")),
                        SlotBoundsInput(2,rect("Slot tile kanan"))
                    ),
                    forbiddenZones=zoneTitles.mapValues { (_, title) -> rect(title) }
                )
                val validation=CalibrationDraftValidator.validate(draft,width,height)
                validationStatus=when(validation.status) {
                    CalibrationUiStatus.UNCONFIGURED -> "BELUM LENGKAP"
                    CalibrationUiStatus.VALID -> "VALID — PREVIEW SAJA"
                    CalibrationUiStatus.REJECTED -> "DITOLAK"
                }
                validationReason=validation.rejectionReason
                val regions=if(validation.canSave) CryptoHexFrameRegions(
                    gameViewport=draft.gameViewportNorm!!, scoreHud=draft.scoreHudNorm!!,
                    timerHud=draft.timerHudNorm!!, boardSearch=draft.boardNorm!!,
                    bottomSlotsSearch=draft.aggregateSlotsNorm!!,
                    leftTileSlot=draft.slots[0].boundsNorm!!,
                    middleTileSlot=draft.slots[1].boundsNorm!!,
                    rightTileSlot=draft.slots[2].boundsNorm!!,
                    forbiddenZones=draft.forbiddenZones.values.filterNotNull().toList(),
                    calibrationId="preview-only", calibratedFrameWidth=width, calibratedFrameHeight=height
                ) else null
                // Feed only a fully validated, frame-size-matched draft to OCR.
                // The service preserves equal instances to avoid invalidating in-flight OCR.
                ScreenCaptureService.setCryptoHexFrameRegions(regions)
                val serviceApplied = ScreenCaptureService.hasCryptoHexFrameRegions()
                val handoffReason = when {
                    !validation.canSave -> validation.rejectionReason ?: "Draft belum lengkap atau ditolak."
                    serviceApplied -> "Draft valid dan region sementara terdeteksi pada ScreenCaptureService."
                    else -> "Draft valid, tetapi pemeriksaan balik layanan tidak menemukan region."
                }
                CalibrationRuntimeDiagnostics.update(
                    validation.status.name,
                    handoffReason,
                    serviceApplied
                )

                val next=withContext(Dispatchers.Default) {
                    try {
                        val crops=CryptoHexCropPreviewFactory.create(frame,regions)
                        if(crops==null) FiveCropPreviewState(hasLiveFrame=true, slotCrops=listOf(null,null,null))
                        else try {
                            FiveCropPreviewState(
                                hasLiveFrame=true,
                                scoreCrop=crops.score.toComposeImageBitmap(),
                                timerCrop=crops.timer.toComposeImageBitmap(),
                                slotCrops=crops.slots.map { it.toComposeImageBitmap() }
                            )
                        } finally { crops.recycle() }
                    } finally { if(!frame.isRecycled) frame.recycle() }
                }
                // Compose receives independent immutable pixel copies, not recyclable Android Bitmaps.
                preview=next
            }
            delay(750)
        }
    }

    Text("Panel Kalibrasi Crypto Hex",style=MaterialTheme.typography.titleLarge)
    Text("Kalibrasi sementara hanya di memori. Preview dan OCR memakai frame MediaProjection aktual; tidak ada koordinat bawaan atau screenshot referensi.",style=MaterialTheme.typography.bodySmall)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("Status draft: $validationStatus",style=MaterialTheme.typography.titleMedium)
            Text("Status layanan: ${if (ScreenCaptureService.hasCryptoHexFrameRegions()) "REGION AKTIF" else "BELUM AKTIF"}")
            Text(when {
                !frameAvailable -> "Frame aktual belum tersedia. Aktifkan pengamatan layar."
                preview.scoreCrop!=null -> "Lima crop dibuat dari satu snapshot frame yang sama."
                else -> "Frame aktual tersedia; lima crop menunggu semua batas region valid."
            })
            validationReason?.let { Text("Detail: $it",color=MaterialTheme.colorScheme.error) }
            if (validationStatus == "VALID — PREVIEW SAJA" && !ScreenCaptureService.hasCryptoHexFrameRegions()) {
                Text("Pemeriksaan balik layanan gagal menemukan region.",color=MaterialTheme.colorScheme.error)
            }
        }
    }
    Text("Batas region (koordinat ternormalisasi 0–1)",style=MaterialTheme.typography.titleMedium)
    CalibrationBoundsDraft("Viewport permainan",bounds)
    CalibrationBoundsDraft("Area skor",bounds)
    CalibrationBoundsDraft("Area timer",bounds)
    CalibrationBoundsDraft("Area pencarian papan",bounds)
    CalibrationBoundsDraft("Area gabungan tiga slot",bounds)
    CalibrationBoundsDraft("Slot tile kiri",bounds)
    CalibrationBoundsDraft("Slot tile tengah",bounds)
    CalibrationBoundsDraft("Slot tile kanan",bounds)
    Text("Zona terlarang — setiap batas wajib dipetakan",style=MaterialTheme.typography.titleMedium)
    CalibrationBoundsDraft("Status bar Android",bounds)
    CalibrationBoundsDraft("Chrome / address bar",bounds)
    CalibrationBoundsDraft("Antarmuka AI Gamer",bounds)
    CalibrationBoundsDraft("Floating overlay",bounds)
    CalibrationBoundsDraft("Banner iklan (mis. BC.GAME)",bounds)
    CalibrationBoundsDraft("Navigasi bawah Android",bounds)
    FiveCropPreviewSection(preview)
    OutlinedButton(onClick={ /* Preview-only stage. */ },enabled=false,modifier=Modifier.fillMaxWidth()) {
        Text("Simpan kalibrasi — belum tersedia")
    }
    Text("Kalibrasi valid hanya aktif selama panel terbuka. Tidak ada penyimpanan permanen atau gesture/drag; Autopilot tetap terkunci.",style=MaterialTheme.typography.bodySmall)
}

private data class FiveCropPreviewState(
    val hasLiveFrame:Boolean=false,
    val scoreCrop:ImageBitmap?=null,
    val timerCrop:ImageBitmap?=null,
    val slotCrops: List<ImageBitmap?> = listOf(null, null, null)
)

private fun android.graphics.Bitmap.toComposeImageBitmap(): ImageBitmap {
    require(!isRecycled && width > 0 && height > 0)
    // Give Compose a distinct backing Bitmap. The temporary crop can then be recycled safely.
    val composeOwnedCopy = copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        ?: error("Unable to copy crop bitmap for Compose preview")
    return composeOwnedCopy.asImageBitmap()
}

@Composable
private fun FiveCropPreviewSection(state:FiveCropPreviewState) {
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(if(state.hasLiveFrame) "Pratinjau Crop Frame Aktual" else "Pratinjau Crop (Menunggu Frame Aktual / Placeholder)",style=MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            CropSlotCard("HUD Skor",state.scoreCrop,64.dp,Modifier.weight(1f))
            CropSlotCard("HUD Timer",state.timerCrop,64.dp,Modifier.weight(1f))
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            for(i in 0..2) CropSlotCard("Slot ${i+1}",state.slotCrops.getOrNull(i),76.dp,Modifier.weight(1f))
        }
    }
}

@Composable
private fun CropSlotCard(title:String,bitmap:ImageBitmap?,height:androidx.compose.ui.unit.Dp,modifier:Modifier=Modifier) {
    Column(modifier,verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Text(title,style=MaterialTheme.typography.labelMedium)
        Card(Modifier.fillMaxWidth().height(height)) {
            Box(Modifier.fillMaxSize(),contentAlignment=androidx.compose.ui.Alignment.Center) {
                if(bitmap!=null) Image(bitmap=bitmap,contentDescription=title,contentScale=ContentScale.Fit,modifier=Modifier.fillMaxSize())
                else Text("Placeholder",style=MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun CalibrationBoundsDraft(title:String,values:androidx.compose.runtime.snapshots.SnapshotStateMap<String,String>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(title,style=MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value=values["${title}.left"]?:"",onValueChange={values["${title}.left"]=it},label={Text("Kiri")},modifier=Modifier.weight(1f),singleLine=true)
                OutlinedTextField(value=values["${title}.top"]?:"",onValueChange={values["${title}.top"]=it},label={Text("Atas")},modifier=Modifier.weight(1f),singleLine=true)
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value=values["${title}.right"]?:"",onValueChange={values["${title}.right"]=it},label={Text("Kanan")},modifier=Modifier.weight(1f),singleLine=true)
                OutlinedTextField(value=values["${title}.bottom"]?:"",onValueChange={values["${title}.bottom"]=it},label={Text("Bawah")},modifier=Modifier.weight(1f),singleLine=true)
            }
        }
    }
}
