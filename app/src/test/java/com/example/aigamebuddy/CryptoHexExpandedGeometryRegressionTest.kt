package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * Expanded geometry matrix. Synthetic scans exercise the grouper without
 * changing production thresholds; the cap test uses actual extractor pixels.
 */
class CryptoHexExpandedGeometryRegressionTest {
    private fun board(scale: Int = 1): List<CryptoHexEdgeCandidate> {
        val result = mutableListOf<CryptoHexEdgeCandidate>()
        for (row in 0 until 3) {
            val rx = 10 * scale
            val ry = 8 * scale
            val step = 15 * scale
            val y = (70 + row * 16) * scale
            val stagger = if (row % 2 == 1) step / 2 else 0
            for (column in 0 until 3) {
                result += CryptoHexEdgeCandidate(
                    (55 * scale) + column * step + stagger, y, rx, ry, 0.91f
                )
            }
        }
        return result
    }

    private fun scan(
        id: Long,
        width: Int = 240,
        height: Int = 260,
        scale: Int = 1,
        tray: List<CryptoHexEdgeCandidate> = listOf(65, 110, 155).map {
            CryptoHexEdgeCandidate(it * scale, 185 * scale, 16 * scale, 12 * scale, 0.95f)
        },
        extras: List<CryptoHexEdgeCandidate> = emptyList(),
        limit: Boolean = false
    ) = CryptoHexEdgeScan(
        frameId = id,
        width = width,
        height = height,
        candidates = board(scale) + tray + extras,
        reason = "expanded geometry matrix",
        rawCandidateCount = board(scale).size + tray.size + extras.size,
        candidateLimitReached = limit,
        consolidatedCandidateCount = board(scale).size + tray.size + extras.size,
        boardSurfaceBounds = PixelRect(20 * scale, 40 * scale, 220 * scale, 145 * scale)
    )

    private fun assertUnknown(result: CryptoHexLatticeResult) {
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertTrue("UNKNOWN must never expose partial slot bounds", result.slotBounds.isEmpty())
    }

    @Test fun g1_similarityScaledResolutionPreservesCleanGeometry() {
        for (scale in listOf(1, 2)) {
            val result = CryptoHexHexLatticeGrouper.group(
                scan(100L + scale, 240 * scale, 260 * scale, scale)
            )
            assertEquals("Similarity scale=$scale", CryptoHexLatticeStatus.VALID, result.status)
            assertEquals(setOf(0, 1, 2), result.slotBounds.keys)
        }
    }

    @Test fun g2_canvasAspectAndMarginsDoNotChangeLocalTopology() {
        val portrait = scan(110L)
        val widerCanvas = scan(111L, width = 400, height = 300)
        assertEquals(CryptoHexLatticeStatus.VALID, CryptoHexHexLatticeGrouper.group(portrait).status)
        assertEquals(CryptoHexLatticeStatus.VALID, CryptoHexHexLatticeGrouper.group(widerCanvas).status)
    }

    @Test fun g3_radiusAndSpacingEnvelopeSeparatesExactAndOverLimitCases() {
        val exact = listOf(65, 74, 83, 89, 135, 185).map {
            CryptoHexEdgeCandidate(it, 185, 16, 12, 0.95f)
        }
        val over = listOf(65, 74, 83, 90, 135, 185).map {
            CryptoHexEdgeCandidate(it, 185, 16, 12, 0.95f)
        }
        assertEquals(CryptoHexLatticeStatus.VALID,
            CryptoHexHexLatticeGrouper.group(scan(120L, tray = exact)).status)
        assertUnknown(CryptoHexHexLatticeGrouper.group(scan(121L, tray = over)))
    }

    @Test fun g4DenseNearbyEvidenceDoesNotRejectThreeSlotsButFourObjectsAreAmbiguous() {
        val duplicates = listOf(
            CryptoHexEdgeCandidate(67, 181, 16, 12, 0.92f),
            CryptoHexEdgeCandidate(112, 181, 16, 12, 0.93f),
            CryptoHexEdgeCandidate(157, 181, 16, 12, 0.94f)
        )
        assertEquals(CryptoHexLatticeStatus.VALID,
            CryptoHexHexLatticeGrouper.group(scan(130L, extras = duplicates)).status)
        val four = listOf(65, 110, 155, 200).map {
            CryptoHexEdgeCandidate(it, 185, 16, 12, 0.95f)
        }
        assertUnknown(CryptoHexHexLatticeGrouper.group(scan(131L, tray = four)))
    }

    @Test fun g5DiscardableNoiseKeepsValidWhileClippedAndBoundaryEvidenceFailClosed() {
        val noise = CryptoHexEdgeCandidate(30, 220, 8, 8, 0.60f)
        assertEquals(CryptoHexLatticeStatus.VALID,
            CryptoHexHexLatticeGrouper.group(scan(140L, extras = listOf(noise))).status)
        val clipped = CryptoHexEdgeCandidate(5, 185, 16, 12, 0.98f)
        assertUnknown(CryptoHexHexLatticeGrouper.group(scan(141L, tray = listOf(
            clipped,
            CryptoHexEdgeCandidate(110, 185, 16, 12, 0.95f),
            CryptoHexEdgeCandidate(155, 185, 16, 12, 0.95f)
        ))))
        val boundary = CryptoHexEdgeCandidate(120, 150, 16, 12, 0.98f)
        assertUnknown(CryptoHexHexLatticeGrouper.group(scan(142L, extras = listOf(boundary))))
    }

    @Test fun g6HorizontalVerticalDiagonalAndIrregularBridgesRemainUnknown() {
        val bridges = listOf(
            listOf(65 to 185, 72 to 185, 79 to 185, 86 to 185, 93 to 185, 145 to 185, 190 to 185),
            listOf(65 to 158, 65 to 165, 65 to 172, 65 to 179, 65 to 186, 145 to 185, 190 to 185),
            listOf(65 to 158, 72 to 165, 79 to 172, 86 to 179, 93 to 186, 145 to 185, 190 to 185),
            listOf(65 to 158, 72 to 158, 72 to 165, 79 to 172, 86 to 179, 93 to 186, 145 to 185)
        )
        bridges.forEachIndexed { index, points ->
            val candidates = points.map { (x, y) ->
                CryptoHexEdgeCandidate(x, y, 16, 12, 0.96f)
            }
            assertUnknown(CryptoHexHexLatticeGrouper.group(
                scan(150L + index, tray = candidates)
            ))
        }
    }

    @Test fun g7BoundedDuplicateHypothesesStillMergeIntoThreeLegitimateObjects() {
        val tray = listOf(
            65, 74, 83, 110, 119, 128, 155, 164, 173
        ).map { CryptoHexEdgeCandidate(it, 185, 16, 12, 0.95f) }
        val result = CryptoHexHexLatticeGrouper.group(scan(160L, tray = tray))
        assertEquals(CryptoHexLatticeStatus.VALID, result.status)
        assertEquals(setOf(0, 1, 2), result.slotBounds.keys)
    }

    @Test fun g8ActualExtractorOverflowSetsLimitFlagAndGrouperReturnsUnknown() {
        val width = 512
        val height = 1024
        val random = Random(73421L)
        val pixels = IntArray(width * height) {
            val gray = random.nextInt(256)
            (0xff shl 24) or (gray shl 16) or (gray shl 8) or gray
        }
        val extracted = CryptoHexHexEdgeCandidateExtractor.extract(170L, width, height, pixels)

        assertEquals("Extractor must retain no more than the hard budget", 2048, extracted.candidates.size)
        assertTrue(
            "Noise-rich full-frame evidence must actually overflow the extractor budget; " +
                "raw=${extracted.rawCandidateCount}, consolidated=${extracted.consolidatedCandidateCount}",
            extracted.candidateLimitReached
        )
        val grouped = CryptoHexHexLatticeGrouper.group(extracted)
        assertUnknown(grouped)
        assertFalse(grouped.slotBounds.isNotEmpty())
    }

    @Test fun belowCapAmbiguousGeometryRemainsUnknownWithoutLimitFlag() {
        val ambiguous = scan(180L, tray = listOf(
            CryptoHexEdgeCandidate(65, 185, 16, 12, 0.95f),
            CryptoHexEdgeCandidate(110, 185, 16, 12, 0.95f)
        ))
        assertFalse(ambiguous.candidateLimitReached)
        assertTrue(ambiguous.candidates.size < 2048)
        assertUnknown(CryptoHexHexLatticeGrouper.group(ambiguous))
    }
}
