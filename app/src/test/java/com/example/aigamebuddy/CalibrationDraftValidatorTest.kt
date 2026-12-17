package com.example.aigamebuddy

import org.junit.Assert.*
import org.junit.Test

class CalibrationDraftValidatorTest {
    private fun validDraft() = CalibrationDraftState(
        frameWidth = 200,
        frameHeight = 100,
        gameViewportNorm = NormalizedRect(0.05f, 0.10f, 0.95f, 0.90f),
        scoreHudNorm = NormalizedRect(0.10f, 0.15f, 0.22f, 0.22f),
        timerHudNorm = NormalizedRect(0.78f, 0.15f, 0.90f, 0.22f),
        boardNorm = NormalizedRect(0.18f, 0.28f, 0.82f, 0.52f),
        aggregateSlotsNorm = NormalizedRect(0.10f, 0.60f, 0.90f, 0.88f),
        slots = listOf(
            SlotBoundsInput(0, NormalizedRect(0.16f, 0.68f, 0.32f, 0.82f)),
            SlotBoundsInput(1, NormalizedRect(0.42f, 0.68f, 0.58f, 0.82f)),
            SlotBoundsInput(2, NormalizedRect(0.68f, 0.68f, 0.84f, 0.82f))
        ),
        forbiddenZones = mapOf(
            CalibrationForbiddenZone.ANDROID_STATUS_BAR to NormalizedRect(0f, 0f, 1f, 0.04f),
            CalibrationForbiddenZone.CHROME_ADDRESS_BAR to NormalizedRect(0f, 0.05f, 1f, 0.09f),
            CalibrationForbiddenZone.AI_GAMER_INTERFACE to NormalizedRect(0f, 0.20f, 0.03f, 0.45f),
            CalibrationForbiddenZone.FLOATING_OVERLAY to NormalizedRect(0.97f, 0.20f, 1f, 0.45f),
            CalibrationForbiddenZone.AD_BANNER to NormalizedRect(0.05f, 0.92f, 0.95f, 0.96f),
            CalibrationForbiddenZone.ANDROID_BOTTOM_NAVIGATION to NormalizedRect(0f, 0.97f, 1f, 1f)
        )
    )

    @Test fun emptyDraftRemainsUnconfiguredAndCannotSave() {
        val result = CalibrationDraftValidator.validate(CalibrationDraftState(), 200, 100)
        assertEquals(CalibrationUiStatus.UNCONFIGURED, result.status)
        assertFalse(result.canSave)
        assertTrue(result.rejectionReason!!.contains("Viewport permainan"))
        assertTrue(result.rejectionReason!!.contains("Status bar Android"))
    }

    @Test fun completeCompatibleDraftIsValid() {
        val result = CalibrationDraftValidator.validate(validDraft(), 200, 100)
        assertEquals(CalibrationUiStatus.VALID, result.status)
        assertTrue(result.canSave)
        assertNull(result.rejectionReason)
    }

    @Test fun rejectsFrameDimensionMismatch() {
        val result = CalibrationDraftValidator.validate(validDraft(), 201, 100)
        assertEquals(CalibrationUiStatus.REJECTED, result.status)
        assertFalse(result.canSave)
        assertTrue(result.rejectionReason!!.contains("Dimensi frame"))
    }

    @Test fun rejectsOutOfRangeOrDegenerateRegion() {
        val invalid = validDraft().copy(
            scoreHudNorm = NormalizedRect(-0.1f, 0.15f, 0.22f, 0.22f)
        )
        val result = CalibrationDraftValidator.validate(invalid, 200, 100)
        assertEquals(CalibrationUiStatus.REJECTED, result.status)
        assertFalse(result.canSave)
        assertNotNull(result.rejectionReason)
    }

    @Test fun rejectsOverlappingOrUnorderedSlots() {
        val invalid = validDraft().copy(
            slots = listOf(
                SlotBoundsInput(0, NormalizedRect(0.16f, 0.68f, 0.48f, 0.82f)),
                SlotBoundsInput(1, NormalizedRect(0.42f, 0.68f, 0.58f, 0.82f)),
                SlotBoundsInput(2, NormalizedRect(0.68f, 0.68f, 0.84f, 0.82f))
            )
        )
        val result = CalibrationDraftValidator.validate(invalid, 200, 100)
        assertEquals(CalibrationUiStatus.REJECTED, result.status)
        assertFalse(result.canSave)
        assertTrue(result.rejectionReason!!.contains("slot"))
    }

    @Test fun rejectsOperationalRegionIntersectingForbiddenZone() {
        val invalidZones = validDraft().forbiddenZones.toMutableMap().apply {
            this[CalibrationForbiddenZone.AD_BANNER] =
                NormalizedRect(0.15f, 0.67f, 0.33f, 0.83f)
        }
        val result = CalibrationDraftValidator.validate(
            validDraft().copy(forbiddenZones = invalidZones), 200, 100
        )
        assertEquals(CalibrationUiStatus.REJECTED, result.status)
        assertFalse(result.canSave)
        assertTrue(result.rejectionReason!!.contains("zona terlarang"))
    }

    @Test fun missingForbiddenZoneKeepsDraftUnconfigured() {
        val incomplete = validDraft().copy(
            forbiddenZones = validDraft().forbiddenZones - CalibrationForbiddenZone.FLOATING_OVERLAY
        )
        val result = CalibrationDraftValidator.validate(incomplete, 200, 100)
        assertEquals(CalibrationUiStatus.UNCONFIGURED, result.status)
        assertFalse(result.canSave)
        assertTrue(result.rejectionReason!!.contains("Floating overlay"))
    }

    @Test fun rejectsIncorrectSlotIndices() {
        val invalid = validDraft().copy(
            slots = listOf(
                SlotBoundsInput(0, NormalizedRect(0.16f, 0.68f, 0.32f, 0.82f)),
                SlotBoundsInput(0, NormalizedRect(0.42f, 0.68f, 0.58f, 0.82f)),
                SlotBoundsInput(2, NormalizedRect(0.68f, 0.68f, 0.84f, 0.82f))
            )
        )
        val result = CalibrationDraftValidator.validate(invalid, 200, 100)
        assertEquals(CalibrationUiStatus.REJECTED, result.status)
        assertFalse(result.canSave)
    }
}
