package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexHexLatticeGrouperTest {
    private fun sampleScan(
        includeThreeSlots: Boolean = true,
        perspective: Boolean = false
    ): CryptoHexEdgeScan {
        val candidates = mutableListOf<CryptoHexEdgeCandidate>()
        // A flat-top honeycomb lattice. The perspective variant gradually
        // reduces cell size and spacing toward the far side of the board.
        for (row in 0 until 3) {
            val radiusX = if (perspective) listOf(10, 9, 8)[row] else 10
            val radiusY = if (perspective) listOf(8, 7, 6)[row] else 8
            val horizontalStep = if (perspective) listOf(15, 14, 12)[row] else 15
            val verticalOffset = if (perspective) listOf(0, 15, 28)[row] else row * 16
            val stagger = if (row % 2 == 1) horizontalStep / 2 else 0
            for (column in 0 until 3) {
                candidates += CryptoHexEdgeCandidate(
                    centerX = 55 + column * horizontalStep + stagger,
                    centerY = 70 + verticalOffset,
                    radiusX = radiusX,
                    radiusY = radiusY,
                    edgeSupport = 0.91f
                )
            }
        }
        if (includeThreeSlots) {
            listOf(65, 110, 155).forEach { x ->
                candidates += CryptoHexEdgeCandidate(x, 180, 10, 8, 0.95f)
            }
        }
        return CryptoHexEdgeScan(42L, 220, 240, candidates, "fixture")
    }

    @Test fun groupsConnectedBoardAndExactlyThreeAlignedSlots() {
        val result = CryptoHexHexLatticeGrouper.group(sampleScan())
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
        assertEquals(42L, result.frameId)
        assertEquals(9, result.boardCellCandidates.size)
        assertEquals(setOf(0, 1, 2), result.slotBounds.keys)
        assertTrue(result.slotBounds[0]!!.right < result.slotBounds[1]!!.left)
        assertTrue(result.slotBounds[1]!!.right < result.slotBounds[2]!!.left)
    }

    @Test fun groupsBoardUnderGradualPerspectiveSizeChange() {
        val result = CryptoHexHexLatticeGrouper.group(sampleScan(perspective = true))
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
        assertEquals(9, result.boardCellCandidates.size)
        assertEquals(setOf(0, 1, 2), result.slotBounds.keys)
    }

    @Test fun missingSlotCandidatesRemainUnknown() {
        val result = CryptoHexHexLatticeGrouper.group(sampleScan(includeThreeSlots = false))
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertTrue(result.slotBounds.isEmpty())
    }

    @Test fun unrelatedSparseEdgesCannotBecomeBoard() {
        val sparse = CryptoHexEdgeScan(
            43L, 220, 240,
            listOf(
                CryptoHexEdgeCandidate(40, 50, 10, 8, 0.95f),
                CryptoHexEdgeCandidate(90, 50, 10, 8, 0.95f),
                CryptoHexEdgeCandidate(140, 50, 10, 8, 0.95f),
                CryptoHexEdgeCandidate(40, 180, 10, 8, 0.95f)
            ),
            "sparse"
        )
        assertEquals(CryptoHexLatticeStatus.UNKNOWN,
            CryptoHexHexLatticeGrouper.group(sparse).status)
    }

    @Test fun invalidCandidatesAreDiscardedAndFrameIdentityPreserved() {
        val base = sampleScan()
        val scan = base.copy(
            candidates = base.candidates + CryptoHexEdgeCandidate(500, 500, 10, 8, 1f)
        )
        val result = CryptoHexHexLatticeGrouper.group(scan)
        assertEquals(42L, result.frameId)
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
        assertEquals(9, result.boardCellCandidates.size)
    }
    @Test fun temporalGroupingExcludesMovingTileAndPreservesLatestFrameId() {
        val scans = listOf(
            sampleScan().copy(frameId = 51L, candidates = sampleScan().candidates +
                CryptoHexEdgeCandidate(30, 210, 10, 8, 0.95f)),
            sampleScan().copy(frameId = 52L, candidates = sampleScan().candidates +
                CryptoHexEdgeCandidate(70, 210, 10, 8, 0.95f)),
            sampleScan().copy(frameId = 53L, candidates = sampleScan().candidates +
                CryptoHexEdgeCandidate(110, 210, 10, 8, 0.95f))
        )
        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(scans)
        assertEquals(CryptoHexTemporalStatus.VALID, result.temporal.status)
        assertEquals(1, result.temporal.movingTracks.size)
        assertEquals(CryptoHexLatticeStatus.VALID, result.lattice.status)
        assertEquals(53L, result.lattice.frameId)
        assertEquals(9, result.lattice.boardCellCandidates.size)
        assertEquals(setOf(0, 1, 2), result.lattice.slotBounds.keys)
    }


    @Test fun duplicateTrayHypothesesCollapseIntoThreeSpatialObjects() {
        val base = sampleScan()
        val scan = base.copy(candidates = base.candidates + listOf(
            CryptoHexEdgeCandidate(67, 181, 10, 8, 0.92f),
            CryptoHexEdgeCandidate(108, 179, 10, 8, 0.93f),
            CryptoHexEdgeCandidate(157, 181, 10, 8, 0.94f)
        ))
        val result = CryptoHexHexLatticeGrouper.group(scan)
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
        assertEquals(setOf(0, 1, 2), result.slotBounds.keys)
        assertTrue(result.slotBounds[0]!!.right < result.slotBounds[1]!!.left)
        assertTrue(result.slotBounds[1]!!.right < result.slotBounds[2]!!.left)
    }

    @Test fun fourTrayObjectsAreAmbiguousAndRemainUnknown() {
        val base = sampleScan()
        val scan = base.copy(candidates = base.candidates +
            CryptoHexEdgeCandidate(200, 180, 10, 8, 0.95f))
        val result = CryptoHexHexLatticeGrouper.group(scan)
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertTrue(result.slotBounds.isEmpty())
    }

}
