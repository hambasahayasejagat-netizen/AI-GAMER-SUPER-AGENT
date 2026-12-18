package com.example.aigamebuddy

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

object ExperienceMemory {
    data class Entry(val state: String, val action: String, val outcome: String)
    private val entries = CopyOnWriteArrayList<Entry>()

    fun record(state: String, action: String, outcome: String) {
        entries.add(Entry(state, action, outcome))
        while (entries.size > 60) entries.removeAt(0)
    }

    fun recentSummary(): String = entries.takeLast(12).joinToString("\n") {
        "[${it.state}] -> ${it.action} | ${it.outcome}"
    }.ifBlank { "Belum ada pengalaman aksi." }
}

class GameControlService : AccessibilityService() {
    companion object {
        // Keep gameplay automation locked until a real vision/decision engine is integrated.
        const val AI_DECISION_ENGINE_READY = false
        private const val GESTURE_EXECUTION_ENABLED = false

        @Volatile var instance: GameControlService? = null
            private set
    }

    private val autopilot = AtomicBoolean(false)

    @Volatile private var currentGoal =
        "Amati permainan dan tunggu instruksi strategi dari pengguna."

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (ScreenCaptureService.isPassiveObservationMode()) {
            stopAutoPlay()
            disableSelf()
            return
        }
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = stopAutoPlay()

    fun setAutoPlay(enabled: Boolean, goal: String? = null) {
        if (!goal.isNullOrBlank()) currentGoal = goal
        if (enabled && ScreenCaptureService.isPassiveObservationMode()) {
            autopilot.set(false)
            ExperienceMemory.record("validasi", "AKSI DITOLAK", "Mode observasi pasif hanya-baca sedang aktif.")
            return
        }
        if (enabled && !AI_DECISION_ENGINE_READY) {
            autopilot.set(false)
            ExperienceMemory.record(
                "validasi",
                "AUTOPILOT DIKUNCI",
                "Engine AI penglihatan dan pengambilan keputusan belum terhubung."
            )
            return
        }
        if (enabled && !ScreenCaptureService.isRunning()) {
            autopilot.set(false)
            ExperienceMemory.record("validasi", "AKTIVASI DITOLAK", "Pengamatan layar belum aktif.")
            return
        }
        autopilot.set(enabled)
        ExperienceMemory.record(
            "kontrol",
            if (enabled) "AUTOPILOT ARMED" else "AUTOPILOT OFF",
            if (enabled) "Tujuan: $currentGoal." else "Aksi otomatis dihentikan."
        )
    }

    fun stopAutoPlay() {
        autopilot.set(false)
        ExperienceMemory.record("kontrol", "STOP", "Autopilot dinonaktifkan.")
    }

    fun isAutoPlayEnabled(): Boolean = autopilot.get()

    fun tapAt(x: Float, y: Float, durationMs: Long = 80L): Boolean {
        if (!GESTURE_EXECUTION_ENABLED) return false
        if (!autopilot.get()) return false
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(1L, 1000L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    fun swipe(
        startX: Float, startY: Float, endX: Float, endY: Float,
        durationMs: Long = 220L
    ): Boolean {
        if (!GESTURE_EXECUTION_ENABLED) return false
        if (!autopilot.get()) return false
        val path = Path().apply { moveTo(startX, startY); lineTo(endX, endY) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceIn(50L, 2000L)))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    override fun onDestroy() {
        stopAutoPlay()
        if (instance === this) instance = null
        super.onDestroy()
    }
}
