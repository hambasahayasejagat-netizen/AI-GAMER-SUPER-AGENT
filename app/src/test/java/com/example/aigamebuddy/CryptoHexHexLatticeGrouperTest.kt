package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexHexLatticeGrouperTest {
    private fun sampleScan(includeThreeSlots: Boolean = true): CryptoHexEdgeScan {
        val candidates = mutableListOf<CryptoHexEdgeCandidate>()
        // Three staggered rows of flat-top hexagonal cells form a connected lattice.
        for (row in 0 until 3) {
            for (column in 0 until 3) {
                candidates += CryptoHexEdgeCandidate(
                    centerX = 55 + column * 30 + if (row % 2 == 1) 15 else 0,
                    centerY = 70 + row * 16,
                    radiusX = 10,
                    radiusY = 8,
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
        val scan = sampleScan().copy(
            candidates = sampleScan().candidates + CryptoHexEdgeCandidate(500, 500, 10, 8, 1f)
        )
        val result = CryptoHexHexLatticeGrouper.group(scan)
        assertEquals(42L, result.frameId)
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
    }
}
