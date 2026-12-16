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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var projectionManager: MediaProjectionManager
    private var onVoiceCommand: ((String) -> Unit)? = null

    private val projectionLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK && result.data != null) {
                val captureIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, result.data)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(captureIntent)
                else startService(captureIntent)
                Toast.makeText(this, "Izin tangkap layar diberikan.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Izin tangkap layar dibatalkan.", Toast.LENGTH_SHORT).show()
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

                LaunchedEffect(Unit) {
                    while (true) {
                        delay(750)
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
                        Text("Pengamatan layar: ${if (ScreenCaptureService.isRunning()) "Aktif" else "Nonaktif"}")
                        Text("Kontrol sentuh: ${if (GameControlService.instance != null) "Terhubung" else "Belum terhubung"}")
                        Text(
                            "Autopilot: " + if (autoPlay) "AKTIF" else
                                if (GameControlService.AI_DECISION_ENGINE_READY) "NONAKTIF" else "DIKUNCI — engine AI belum terhubung"
                        )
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
                                    appendLine("Frame tersedia: ${frame != null}")
                                    appendLine("Ukuran frame terakhir (Base64 chars): ${frame?.length ?: 0}")
                                    val ocr = ScreenCaptureService.getLatestOcrSnapshot()
                                    appendLine("OCR offline tersedia: ${ocr != null}")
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

                        CalibrationDraftPanel()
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
 * UI-only calibration draft. It deliberately has no persistence, frame-region
 * setter, or gesture/control connection until live-frame previews and the
 * complete validator are implemented and tested.
 */
@Composable
private fun CalibrationDraftPanel() {
    Text("Panel Kalibrasi Crypto Hex", style = MaterialTheme.typography.titleLarge)
    Text(
        "RANCANGAN — belum ada koordinat tersimpan. Semua batas harus diisi dari frame perangkat aktual.",
        style = MaterialTheme.typography.bodySmall
    )
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Status: BELUM DIKALIBRASI", style = MaterialTheme.typography.titleMedium)
            Text("Belum ada frame dan geometri lengkap yang tervalidasi.")
            Text("Jika validasi gagal, status akan menjadi DITOLAK disertai alasan spesifik.")
        }
    }

    Text("Batas region (koordinat ternormalisasi 0–1)", style = MaterialTheme.typography.titleMedium)
    CalibrationBoundsDraft("Viewport permainan")
    CalibrationBoundsDraft("Area skor")
    CalibrationBoundsDraft("Area timer")
    CalibrationBoundsDraft("Area pencarian papan")
    CalibrationBoundsDraft("Area gabungan tiga slot")
    CalibrationBoundsDraft("Slot tile kiri")
    CalibrationBoundsDraft("Slot tile tengah")
    CalibrationBoundsDraft("Slot tile kanan")

    Text("Zona terlarang — setiap batas wajib dipetakan", style = MaterialTheme.typography.titleMedium)
    CalibrationBoundsDraft("Status bar Android")
    CalibrationBoundsDraft("Chrome / address bar")
    CalibrationBoundsDraft("Antarmuka AI Gamer")
    CalibrationBoundsDraft("Floating overlay")
    CalibrationBoundsDraft("Banner iklan (mis. BC.GAME)")
    CalibrationBoundsDraft("Navigasi bawah Android")

    Text("Pratinjau crop dari frame terbaru", style = MaterialTheme.typography.titleMedium)
    CalibrationCropPlaceholder("Skor")
    CalibrationCropPlaceholder("Timer")
    CalibrationCropPlaceholder("Slot kiri")
    CalibrationCropPlaceholder("Slot tengah")
    CalibrationCropPlaceholder("Slot kanan")

    Text(
        "Pratinjau aktual belum tersedia: layanan tangkap layar belum mengekspos bitmap frame terbaru ke UI. " +
            "Tidak ada gambar contoh atau koordinat screenshot referensi yang digunakan sebagai pengganti.",
        style = MaterialTheme.typography.bodySmall
    )
    OutlinedButton(
        onClick = { /* Intentionally disconnected in this design-only stage. */ },
        enabled = false,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Simpan kalibrasi — belum tersedia")
    }
    Text(
        "Penyimpanan melalui setCryptoHexFrameRegions belum dihubungkan. Autopilot dan eksekusi gesture/drag tetap terpisah serta terkunci.",
        style = MaterialTheme.typography.bodySmall
    )
}

@Composable
private fun CalibrationBoundsDraft(title: String) {
    var left by remember(title) { mutableStateOf("") }
    var top by remember(title) { mutableStateOf("") }
    var right by remember(title) { mutableStateOf("") }
    var bottom by remember(title) { mutableStateOf("") }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = left, onValueChange = { left = it }, label = { Text("Kiri") },
                    modifier = Modifier.weight(1f), singleLine = true
                )
                OutlinedTextField(
                    value = top, onValueChange = { top = it }, label = { Text("Atas") },
                    modifier = Modifier.weight(1f), singleLine = true
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = right, onValueChange = { right = it }, label = { Text("Kanan") },
                    modifier = Modifier.weight(1f), singleLine = true
                )
                OutlinedTextField(
                    value = bottom, onValueChange = { bottom = it }, label = { Text("Bawah") },
                    modifier = Modifier.weight(1f), singleLine = true
                )
            }
        }
    }
}

@Composable
private fun CalibrationCropPlaceholder(label: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.titleSmall)
            Box(
                Modifier.fillMaxWidth().height(64.dp),
                contentAlignment = androidx.compose.ui.Alignment.Center
            ) {
                Text("Menunggu frame aktual dan batas valid")
            }
        }
    }
}
