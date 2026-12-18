package com.example.aigamebuddy

/**
 * Controls recognizer initialization for capture sessions.
 * Passive metadata collection is OCR-off unless an explicit separate flag opts in.
 */
internal object PassiveCaptureOcrPolicy {
    fun shouldInitializeRecognizer(passiveMode: Boolean, passiveOcrEnabled: Boolean): Boolean =
        !passiveMode || passiveOcrEnabled
}
