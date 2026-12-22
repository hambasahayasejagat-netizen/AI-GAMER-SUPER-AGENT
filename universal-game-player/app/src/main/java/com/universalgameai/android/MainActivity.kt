package com.universalgameai.android

import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.Locale

class MainActivity : ComponentActivity() {
    private var speechEngine: TextToSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechEngine = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) speechEngine?.language = Locale("id", "ID")
        }
        setContent {
            var command by remember { mutableStateOf("") }
            var message by remember { mutableStateOf("Siap menerima instruksi suara.") }
            val voiceInput = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult()
            ) { result ->
                val spoken = result.data
                    ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                    ?.firstOrNull()
                if (!spoken.isNullOrBlank()) {
                    command = spoken
                    message = "Instruksi diterima. Belum ada aksi game yang dijalankan."
                    speechEngine?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "status")
                } else {
                    message = "Input suara tidak menghasilkan teks."
                }
            }

            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("AI Universal Game Player", style = MaterialTheme.typography.headlineSmall)
                        Text("Fondasi awal: antarmuka suara. Pengamatan layar dan kontrol game belum diaktifkan.")
                        TextField(
                            value = command,
                            onValueChange = { command = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Instruksi game") }
                        )
                        Button(onClick = {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Ucapkan instruksi game")
                            }
                            runCatching { voiceInput.launch(intent) }
                                .onFailure { message = "Layanan pengenalan suara tidak tersedia." }
                        }) { Text("Bicara") }
                        Button(onClick = {
                            message = if (command.isBlank()) "Belum ada instruksi." else
                                "Instruksi tersimpan di layar. Eksekusi game masih dinonaktifkan."
                            speechEngine?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "status")
                        }) { Text("Bacakan status") }
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        speechEngine?.stop()
        speechEngine?.shutdown()
        speechEngine = null
        super.onDestroy()
    }
}
