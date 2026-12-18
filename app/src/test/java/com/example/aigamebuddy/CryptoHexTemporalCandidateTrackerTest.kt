package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexTemporalCandidateTrackerTest {
    private fun scan(frameId: Long, movingX: Int): CryptoHexEdgeScan {
        val candidates = mutableListOf<CryptoHexEdgeCandidate>()
        // Nine fixed board-cell edges should persist at the same locations.
        for (row in 0 until 3) for (column in 0 until 3) {
            candidates += CryptoHexEdgeCandidate(
                60 + column * 24 + if (row % 2 == 1) 12 else 0,
                70 + row * 20, 10, 8, 0.92f
            )
        }
        // A moving tile edge changes position between frames.
        candidates += CryptoHexEdgeCandidate(movingX, 190, 10, 8, 0.95f)
        return CryptoHexEdgeScan(frameId, 240, 260, candidates, "synthetic temporal fixture")
    }

    @Test fun fixedBoardCandidatesPersistWhileMovingTileIsSeparated() {
        val result = CryptoHexTemporalCandidateTracker.analyze(
            listOf(scan(100L, 55), scan(101L, 105), scan(102L, 155))
        )
        assertEquals(CryptoHexTemporalStatus.VALID, result.status)
        assertEquals(listOf(100L, 101L, 102L), result.frameIds)
        assertEquals(240, result.frameWidth)
        assertEquals(260, result.frameHeight)
        assertEquals(9, result.persistentCandidates.size)
        assertEquals(1, result.movingTracks.size)
        assertTrue(result.movingTracks.single().centerDisplacement >= 90f)
    }

    @Test fun insufficientFramesRemainUnknown() {
        val result = CryptoHexTemporalCandidateTracker.analyze(
            listOf(scan(1L, 55), scan(2L, 105))
        )
        assertEquals(CryptoHexTemporalStatus.UNKNOWN, result.status)
        assertTrue(result.persistentCandidates.isEmpty())
    }

    @Test fun mismatchedBitmapDimensionsRemainUnknown() {
        val first = scan(10L, 55)
        val result = CryptoHexTemporalCandidateTracker.analyze(
            listOf(first, scan(11L, 105), scan(12L, 155).copy(width = 320))
        )
        assertEquals(CryptoHexTemporalStatus.UNKNOWN, result.status)
    }

    @Test fun duplicateFrameIdsRemainUnknown() {
        val result = CryptoHexTemporalCandidateTracker.analyze(
            listOf(scan(20L, 55), scan(20L, 105), scan(21L, 155))
        )
        assertEquals(CryptoHexTemporalStatus.UNKNOWN, result.status)
    }
}
