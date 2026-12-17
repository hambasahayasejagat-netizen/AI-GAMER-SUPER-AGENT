package com.example.aigamebuddy

enum class CalibrationUiStatus { UNCONFIGURED, VALID, REJECTED }

enum class CalibrationForbiddenZone {
    ANDROID_STATUS_BAR,
    CHROME_ADDRESS_BAR,
    AI_GAMER_INTERFACE,
    FLOATING_OVERLAY,
    AD_BANNER,
    ANDROID_BOTTOM_NAVIGATION
}

data class SlotBoundsInput(
    val slotIndex: Int,
    val boundsNorm: NormalizedRect?
)

data class CalibrationDraftState(
    val frameWidth: Int = 0,
    val frameHeight: Int = 0,
    val gameViewportNorm: NormalizedRect? = null,
    val scoreHudNorm: NormalizedRect? = null,
    val timerHudNorm: NormalizedRect? = null,
    val boardNorm: NormalizedRect? = null,
    val aggregateSlotsNorm: NormalizedRect? = null,
    val slots: List<SlotBoundsInput> = listOf(
        SlotBoundsInput(0, null),
        SlotBoundsInput(1, null),
        SlotBoundsInput(2, null)
    ),
    val forbiddenZones: Map<CalibrationForbiddenZone, NormalizedRect?> =
        CalibrationForbiddenZone.values().associateWith { null }
)

data class CalibrationValidationResult(
    val status: CalibrationUiStatus,
    val rejectionReason: String? = null
) {
    val canSave: Boolean get() = status == CalibrationUiStatus.VALID
}

object CalibrationDraftValidator {
    fun validate(
        draft: CalibrationDraftState,
        activeFrameWidth: Int?,
        activeFrameHeight: Int?
    ): CalibrationValidationResult {
        fun unconfigured(reason: String) =
            CalibrationValidationResult(CalibrationUiStatus.UNCONFIGURED, reason)
        fun rejected(reason: String) =
            CalibrationValidationResult(CalibrationUiStatus.REJECTED, reason)

        val missing = mutableListOf<String>()
        if (draft.frameWidth <= 0 || draft.frameHeight <= 0) missing += "dimensi frame draf"
        if (draft.gameViewportNorm == null) missing += "Viewport permainan"
        if (draft.scoreHudNorm == null) missing += "Area skor"
        if (draft.timerHudNorm == null) missing += "Area timer"
        if (draft.boardNorm == null) missing += "Area pencarian papan"
        if (draft.aggregateSlotsNorm == null) missing += "Area gabungan tiga slot"
        if (draft.slots.size != 3) missing += "tepat tiga definisi slot"
        else {
            if (draft.slots.any { it.boundsNorm == null }) missing += "batas satu atau lebih slot"

        }
        val zoneLabels = mapOf(
            CalibrationForbiddenZone.ANDROID_STATUS_BAR to "Status bar Android",
            CalibrationForbiddenZone.CHROME_ADDRESS_BAR to "Chrome / address bar",
            CalibrationForbiddenZone.AI_GAMER_INTERFACE to "Antarmuka AI Gamer",
            CalibrationForbiddenZone.FLOATING_OVERLAY to "Floating overlay",
            CalibrationForbiddenZone.AD_BANNER to "Banner iklan",
            CalibrationForbiddenZone.ANDROID_BOTTOM_NAVIGATION to "Navigasi bawah Android"
        )
        CalibrationForbiddenZone.values().filter { draft.forbiddenZones[it] == null }
            .forEach { missing += zoneLabels[it] ?: it.name }
        if (missing.isNotEmpty()) return unconfigured("Belum diisi: " + missing.joinToString(", "))
        if (draft.slots.size == 3 && draft.slots.map { it.slotIndex }.sorted() != listOf(0, 1, 2)) {
            return rejected("Indeks slot harus tepat 0, 1, dan 2.")
        }

        if (activeFrameWidth == null || activeFrameHeight == null ||
            activeFrameWidth <= 0 || activeFrameHeight <= 0
        ) return unconfigured("Menunggu dimensi frame tangkapan aktual.")
        if (draft.frameWidth != activeFrameWidth || draft.frameHeight != activeFrameHeight) {
            return rejected("Dimensi frame draf tidak cocok dengan frame aktual.")
        }

        val viewport = draft.gameViewportNorm!!
        val score = draft.scoreHudNorm!!
        val timer = draft.timerHudNorm!!
        val board = draft.boardNorm!!
        val aggregate = draft.aggregateSlotsNorm!!
        val slots = draft.slots.sortedBy { it.slotIndex }
        if (slots.map { it.slotIndex } != listOf(0, 1, 2)) {
            return rejected("Indeks slot harus tepat 0, 1, dan 2.")
        }
        val slotRects = slots.map { it.boundsNorm!! }
        val operational = listOf(viewport, score, timer, board, aggregate) + slotRects
        if (operational.any { !it.isValid() } ||
            draft.forbiddenZones.values.any { it == null || !it.isValid() }
        ) return rejected("Ada batas region di luar frame atau memiliki lebar/tinggi tidak valid.")

        fun contains(outer: NormalizedRect, inner: NormalizedRect) =
            inner.left >= outer.left && inner.top >= outer.top &&
                inner.right <= outer.right && inner.bottom <= outer.bottom
        fun intersects(a: NormalizedRect, b: NormalizedRect) =
            a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

        if (operational.drop(1).any { !contains(viewport, it) }) {
            return rejected("Area skor, timer, papan, atau slot berada di luar viewport permainan.")
        }
        if (slotRects.any { !contains(aggregate, it) }) {
            return rejected("Ketiga slot harus seluruhnya berada di dalam area gabungan slot.")
        }
        if (aggregate.top < board.bottom || slotRects.any { it.top < board.bottom }) {
            return rejected("Area slot harus berada di bawah papan dan tidak boleh memotong papan.")
        }
        if (!(slotRects[0].right <= slotRects[1].left &&
              slotRects[1].right <= slotRects[2].left)
        ) return rejected("Tiga slot harus terpisah dan berurutan dari kiri ke kanan.")

        val forbidden = draft.forbiddenZones.values.filterNotNull()
        if (operational.any { region -> forbidden.any { intersects(region, it) } }) {
            return rejected("Salah satu region operasional beririsan dengan zona terlarang.")
        }
        return CalibrationValidationResult(CalibrationUiStatus.VALID)
    }
}


/** In-memory diagnostic trace for the temporary calibration draft -> capture-service handoff. */
data class CalibrationRuntimeDiagnostic(
    val draftStatus: String = "PANEL_BELUM_DIBUKA",
    val reason: String = "Belum ada pemeriksaan draft.",
    val serviceApplied: Boolean = false
)

object CalibrationRuntimeDiagnostics {
    private val current = java.util.concurrent.atomic.AtomicReference(CalibrationRuntimeDiagnostic())
    fun snapshot(): CalibrationRuntimeDiagnostic = current.get()
    fun update(draftStatus: String, reason: String, serviceApplied: Boolean) {
        current.set(CalibrationRuntimeDiagnostic(draftStatus, reason, serviceApplied))
    }
}
