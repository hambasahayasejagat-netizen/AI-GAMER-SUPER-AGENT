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
        val board = sampleScan(includeThreeSlots = false).candidates
        val slots = listOf(65, 110, 155).map { x ->
            CryptoHexEdgeCandidate(x, 180, 16, 12, 0.95f)
        }
        fun temporalScan(frameId: Long, movingX: Int) = CryptoHexEdgeScan(
            frameId = frameId,
            width = 220,
            height = 240,
            candidates = board + slots + CryptoHexEdgeCandidate(movingX, 210, 10, 8, 0.95f),
            reason = "temporal surface fixture",
            boardSurfaceBounds = PixelRect(30, 40, 190, 150)
        )
        val scans = listOf(
            temporalScan(51L, 30),
            temporalScan(52L, 70),
            temporalScan(53L, 110)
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

    private fun surfaceScan(
        frameId: Long,
        candidates: List<CryptoHexEdgeCandidate>
    ): CryptoHexEdgeScan = CryptoHexEdgeScan(
        frameId = frameId,
        width = 240,
        height = 260,
        candidates = candidates,
        reason = "surface-aware regression fixture",
        boardSurfaceBounds = PixelRect(20, 40, 220, 145)
    )

    private fun surfaceBoardCandidates(): List<CryptoHexEdgeCandidate> =
        sampleScan(includeThreeSlots = false).candidates

    private fun trayCandidates(count: Int = 3): List<CryptoHexEdgeCandidate> =
        (0 until count).map { index ->
            CryptoHexEdgeCandidate(55 + index * 45, 185, 16, 12, 0.95f)
        }

    @Test fun latestFrameTrayCandidatesDoNotNeedToPersistAcrossAllFrames() {
        val board = surfaceBoardCandidates()
        val frames = listOf(
            surfaceScan(71L, board),
            surfaceScan(72L, board),
            surfaceScan(73L, board + trayCandidates())
        )

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)

        assertEquals(CryptoHexTemporalStatus.VALID, result.temporal.status)
        assertEquals(CryptoHexLatticeStatus.VALID, result.lattice.status)
        assertEquals(73L, result.lattice.frameId)
        assertEquals(setOf(0, 1, 2), result.lattice.slotBounds.keys)
    }

    @Test fun previousFrameTrayTracksCannotInventMissingLatestSlot() {
        val board = surfaceBoardCandidates()
        val frames = listOf(
            surfaceScan(81L, board + trayCandidates()),
            surfaceScan(82L, board + trayCandidates()),
            surfaceScan(83L, board + trayCandidates().take(2))
        )

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.lattice.status)
        assertTrue(result.lattice.slotBounds.isEmpty())
    }

    @Test fun candidateCrossingBoardSurfaceBoundaryRemainsUnknown() {
        val board = surfaceBoardCandidates()
        val boundaryCandidate = CryptoHexEdgeCandidate(120, 150, 16, 12, 0.96f)
        val frames = listOf(
            surfaceScan(91L, board + trayCandidates()),
            surfaceScan(92L, board + trayCandidates()),
            surfaceScan(93L, board + trayCandidates() + boundaryCandidate)
        )

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.lattice.status)
        assertTrue(result.lattice.slotBounds.isEmpty())
        assertTrue(result.lattice.reason.contains("batas papan/tray"))
    }

    @Test fun fourLatestTrayObjectsRemainAmbiguous() {
        val board = surfaceBoardCandidates()
        val frames = listOf(
            surfaceScan(101L, board),
            surfaceScan(102L, board),
            surfaceScan(103L, board + trayCandidates(4))
        )

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.lattice.status)
        assertTrue(result.lattice.slotBounds.isEmpty())
    }

    @Test fun nearbyMovingTrackWithoutStrongContourOverlapDoesNotRejectSlots() {
        val board = surfaceBoardCandidates()
        val slots = trayCandidates()
        fun frame(frameId: Long, movingX: Int) = surfaceScan(
            frameId,
            board + slots + CryptoHexEdgeCandidate(movingX, 185, 16, 12, 0.79f)
        )
        val frames = listOf(frame(121L, 20), frame(122L, 30), frame(123L, 39))

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)

        assertEquals(CryptoHexTemporalStatus.VALID, result.temporal.status)
        assertTrue(result.temporal.movingTracks.isNotEmpty())
        assertEquals(CryptoHexLatticeStatus.VALID, result.lattice.status)
        assertEquals(setOf(0, 1, 2), result.lattice.slotBounds.keys)
    }

    @Test fun movingTrackMayRejectButNeverCreateATraySlot() {
        val board = surfaceBoardCandidates()
        val stationary = trayCandidates().drop(1)
        val frames = listOf(
            surfaceScan(111L, board + stationary + CryptoHexEdgeCandidate(35, 185, 16, 12, 0.95f)),
            surfaceScan(112L, board + stationary + CryptoHexEdgeCandidate(45, 185, 16, 12, 0.95f)),
            surfaceScan(113L, board + stationary + CryptoHexEdgeCandidate(55, 185, 16, 12, 0.95f))
        )

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)

        assertEquals(CryptoHexTemporalStatus.VALID, result.temporal.status)
        assertTrue(result.temporal.movingTracks.isNotEmpty())
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.lattice.status)
        assertTrue(result.lattice.slotBounds.isEmpty())
    }

    @Test fun boundedDiameterRejectsLegacyBridgeAndEmitsNoPartialSlots() {
        val board = surfaceBoardCandidates()
        val independentObjects = listOf(65, 85, 125, 165).map { x ->
            CryptoHexEdgeCandidate(x, 185, 12, 8, 0.95f)
        }
        // Deliberately stronger than its neighbors: edgeSupport must not bypass
        // the spatial integrity check.
        val bridgeHypothesis = CryptoHexEdgeCandidate(75, 185, 12, 8, 0.99f)
        val result = CryptoHexHexLatticeGrouper.group(
            surfaceScan(131L, board + independentObjects + bridgeHypothesis)
        )
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertTrue(result.slotBounds.isEmpty())
        assertTrue(result.reason.contains("diameter 2D"))
    }

    @Test fun boundedDiameterResultIsIndependentOfCandidateOrder() {
        val board = surfaceBoardCandidates()
        val tray = listOf(65, 85, 125, 165).map { x ->
            CryptoHexEdgeCandidate(x, 185, 12, 8, 0.95f)
        } + CryptoHexEdgeCandidate(75, 185, 12, 8, 0.99f)
        val forward = CryptoHexHexLatticeGrouper.group(surfaceScan(132L, board + tray))
        val reversed = CryptoHexHexLatticeGrouper.group(surfaceScan(132L, board + tray.reversed()))
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, forward.status)
        assertEquals(forward.status, reversed.status)
        assertTrue(forward.slotBounds.isEmpty())
        assertTrue(reversed.slotBounds.isEmpty())
        assertTrue(forward.reason.contains("diameter 2D"))
        assertTrue(reversed.reason.contains("diameter 2D"))
    }

    @Test fun boundedDiameterAllowsNormalRadiusTwelveComponentAtExactLimit() {
        val board = surfaceBoardCandidates()
        // Adjacent links are 9 px (within mergeDistance 10.5); endpoint span
        // is exactly 18 px, matching 1.5 * radiusX (12).
        val tray = listOf(65, 74, 83, 125, 165).map { x ->
            CryptoHexEdgeCandidate(x, 185, 12, 8, 0.95f)
        }
        val result = CryptoHexHexLatticeGrouper.group(surfaceScan(133L, board + tray))
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
        assertEquals(setOf(0, 1, 2), result.slotBounds.keys)
    }

    @Test fun boundedDiameterRejectsComponentJustAboveExactLimit() {
        val board = surfaceBoardCandidates()
        // Adjacent links remain <= 10.5 px, but the 19 px endpoint span
        // exceeds the 18 px radius-aware component envelope.
        val tray = listOf(65, 74, 84, 125, 165).map { x ->
            CryptoHexEdgeCandidate(x, 185, 12, 8, 0.95f)
        }
        val result = CryptoHexHexLatticeGrouper.group(surfaceScan(134L, board + tray))
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertTrue(result.slotBounds.isEmpty())
        assertTrue(result.reason.contains("diameter 2D"))
    }

    @Test fun boundedDiameterMeasuresBothAxesForDiagonalBridge() {
        val board = surfaceBoardCandidates()
        val tray = listOf(
            CryptoHexEdgeCandidate(65, 185, 12, 8, 0.95f),
            CryptoHexEdgeCandidate(72, 192, 12, 8, 0.95f),
            CryptoHexEdgeCandidate(79, 199, 12, 8, 0.95f),
            CryptoHexEdgeCandidate(125, 185, 12, 8, 0.95f),
            CryptoHexEdgeCandidate(165, 185, 12, 8, 0.95f)
        )
        val result = CryptoHexHexLatticeGrouper.group(surfaceScan(135L, board + tray))
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertTrue(result.slotBounds.isEmpty())
    }


}
