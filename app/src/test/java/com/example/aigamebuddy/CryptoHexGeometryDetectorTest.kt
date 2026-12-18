package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexGeometryDetectorTest {
    private fun validEvidence(
        frameId: Long = 7L,
        width: Int = 200,
        height: Int = 160
    ) = CryptoHexGeometryEvidence(
        frameId = frameId,
        frameWidth = width,
        frameHeight = height,
        viewportBounds = PixelRect(10, 5, 190, 150),
        scoreHudBounds = PixelRect(15, 10, 45, 20),
        timerHudBounds = PixelRect(150, 10, 185, 20),
        boardBounds = PixelRect(20, 30, 180, 100),
        tileSlotBounds = mapOf(
            0 to PixelRect(30, 110, 65, 140),
            1 to PixelRect(82, 110, 117, 140),
            2 to PixelRect(135, 110, 170, 140)
        ),
        forbiddenBounds = listOf(
            PixelRect(0, 0, 200, 4),
            PixelRect(0, 152, 200, 160)
        ),
        exclusionScanComplete = true,
        confidence = CryptoHexGeometryFeature.values().associateWith { 0.96f }
    )

    private fun evaluate(evidence: CryptoHexGeometryEvidence?) =
        CryptoHexGeometryDetector.evaluate(evidence, 7L, 200, 160)

    @Test fun acceptsCompleteGeometryForExactFrame() {
        val result = evaluate(validEvidence())
        assertEquals(CryptoHexGeometryStatus.VALID, result.status)
        assertTrue(result.isValid)
        assertNotNull(result.layout)
        assertEquals(setOf(0, 1, 2), result.layout?.tileSlotBounds?.keys)
    }

    @Test fun missingEvidenceIsUnknown() {
        val result = evaluate(null)
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, result.status)
        assertNull(result.layout)
    }

    @Test fun rejectsDifferentFrameId() {
        val result = evaluate(validEvidence(frameId = 8L))
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, result.status)
        assertTrue(result.reason.contains("ID"))
    }

    @Test fun rejectsDifferentFrameDimensions() {
        val result = evaluate(validEvidence(width = 201))
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, result.status)
        assertTrue(result.reason.contains("Dimensi"))
    }

    @Test fun rejectsIncompleteExclusionScan() {
        val result = evaluate(validEvidence().copy(exclusionScanComplete = false))
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, result.status)
        assertTrue(result.reason.contains("zona terlarang"))
    }

    @Test fun rejectsLowOrNonFiniteConfidence() {
        val low = validEvidence().copy(
            confidence = validEvidence().confidence +
                (CryptoHexGeometryFeature.SLOT_1 to 0.89f)
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(low).status)

        val notFinite = validEvidence().copy(
            confidence = validEvidence().confidence +
                (CryptoHexGeometryFeature.BOARD to Float.NaN)
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(notFinite).status)
    }

    @Test fun rejectsMissingOrExtraSlotIndexes() {
        val missing = validEvidence().copy(
            tileSlotBounds = validEvidence().tileSlotBounds - 2
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(missing).status)

        val extra = validEvidence().copy(
            tileSlotBounds = validEvidence().tileSlotBounds + (3 to PixelRect(175, 110, 185, 140))
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(extra).status)
    }

    @Test fun rejectsOutOfFrameBounds() {
        val result = evaluate(validEvidence().copy(
            boardBounds = PixelRect(20, 30, 205, 100)
        ))
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, result.status)
    }

    @Test fun rejectsOverlappingOrMisorderedSlots() {
        val overlapping = validEvidence().copy(
            tileSlotBounds = mapOf(
                0 to PixelRect(30, 110, 90, 140),
                1 to PixelRect(82, 110, 117, 140),
                2 to PixelRect(135, 110, 170, 140)
            )
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(overlapping).status)

        val misordered = validEvidence().copy(
            tileSlotBounds = mapOf(
                0 to PixelRect(135, 110, 170, 140),
                1 to PixelRect(82, 110, 117, 140),
                2 to PixelRect(30, 110, 65, 140)
            )
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(misordered).status)
    }

    @Test fun rejectsSlotAboveBoardAndForbiddenIntersection() {
        val aboveBoard = validEvidence().copy(
            tileSlotBounds = mapOf(
                0 to PixelRect(30, 80, 65, 95),
                1 to PixelRect(82, 80, 117, 95),
                2 to PixelRect(135, 80, 170, 95)
            )
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(aboveBoard).status)

        val forbidden = validEvidence().copy(
            forbiddenBounds = validEvidence().forbiddenBounds +
                PixelRect(25, 108, 70, 142)
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(forbidden).status)
    }

    @Test fun rejectsMissingConfidenceFields() {
        val incomplete = validEvidence().copy(
            confidence = validEvidence().confidence - CryptoHexGeometryFeature.TIMER_HUD
        )
        assertEquals(CryptoHexGeometryStatus.UNKNOWN, evaluate(incomplete).status)
    }
}
