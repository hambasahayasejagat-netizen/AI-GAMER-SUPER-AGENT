package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import android.graphics.BitmapFactory
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CryptoHexVideoFrameRegressionTest {
    private val fixtureDirectory = File("src/test/resources/cryptohex-video-fixtures")

    private fun readFrame(name: String, frameId: Long): CryptoHexEdgeScan {
        val file = File(fixtureDirectory, name)
        assumeTrue("Video fixture missing: $name", file.isFile)
        val image = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw AssertionError("Unable to decode video fixture: $name")
        val pixels = IntArray(image.width * image.height)
        image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
        return try {
            CryptoHexHexEdgeCandidateExtractor.extract(frameId, image.width, image.height, pixels)
        } finally {
            image.recycle()
        }
    }

    private fun readOcr(name: String): String {
        val file = File(fixtureDirectory, name)
        assumeTrue("OCR output missing: $name", file.isFile)
        return file.readText().trim().also {
            assertTrue("OCR must be derived from fixture pixels: $name", it.isNotBlank())
        }
    }

    @Test fun realGameplayFramesProveBoardSlotsAndTemporalSeparation() {
        val frames = listOf(
            readFrame("gameplay-16.jpg", 1600L),
            readFrame("gameplay-24.jpg", 2400L),
            readFrame("gameplay-32.jpg", 3200L)
        )
        frames.forEach {
            assertEquals(352, it.width)
            assertEquals(800, it.height)
            assertTrue("Expected pixel candidates on real gameplay frame", it.candidates.isNotEmpty())
            val surface = it.boardSurfaceBounds
                ?: throw AssertionError("Expected a board-shaped color surface on real gameplay pixels")
            assertTrue("Board surface must be inside the actual frame",
                surface.isInside(it.width, it.height))
            assertTrue("Board surface must occupy a substantial frame region",
                surface.right - surface.left >= it.width * 0.55f &&
                    surface.bottom - surface.top >= it.height * 0.25f)
        }

        // Emit independent per-frame geometry evidence before temporal aggregation.
        // This diagnostic-only pass must not turn UNKNOWN into accepted calibration.
        val perFrameDiagnostics = frames.map { frame ->
            val lattice = CryptoHexHexLatticeGrouper.group(frame)
            val bounds = lattice.boardBounds?.let {
                "(${it.left},${it.top},${it.right},${it.bottom})"
            } ?: "null"
            val slots = lattice.slotBounds.toSortedMap().entries.joinToString(";") { (index, rect) ->
                "$index=(${rect.left},${rect.top},${rect.right},${rect.bottom})"
            }
            "frame=${frame.frameId} status=${lattice.status} candidates=${frame.candidates.size} " +
                "raw=${frame.rawCandidateCount} consolidated=${frame.consolidatedCandidateCount} limit=${frame.candidateLimitReached} " +
                "boardCells=${lattice.boardCellCandidates.size} boardBounds=$bounds slots=[$slots] " +
                "reason=${lattice.reason}"
        }
        println("CRYPTOHEX_PER_FRAME_GEOMETRY: " + perFrameDiagnostics.joinToString(" || "))

        val temporal = CryptoHexTemporalCandidateTracker.analyze(frames)
        assertEquals(CryptoHexTemporalStatus.VALID, temporal.status)
        assertEquals(listOf(1600L, 2400L, 3200L), temporal.frameIds)
        assertEquals(352, temporal.frameWidth)
        assertEquals(800, temporal.frameHeight)
        assertTrue("Expected persistent board candidates from real pixels", temporal.persistentCandidates.isNotEmpty())
        assertTrue("Expected moving block candidates to be separated from persistent board geometry", temporal.movingTracks.isNotEmpty())

        val grouped = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)
        assertEquals(CryptoHexTemporalStatus.VALID, grouped.temporal.status)
        val latest = frames.last()
        val movingSummary = grouped.temporal.movingTracks.take(40).joinToString(" | ") { track ->
            val observations = track.observations.joinToString(",") { (frame, candidate) ->
                "$frame@${candidate.centerX},${candidate.centerY}/r${candidate.radiusX}x${candidate.radiusY}"
            }
            "[$observations] displacement=${"%.1f".format(java.util.Locale.US, track.centerDisplacement)}"
        }
        val frameCounts = frames.joinToString(" | ") { frame -> "frame=${frame.frameId}:raw=${frame.rawCandidateCount},consolidated=${frame.consolidatedCandidateCount},selected=${frame.candidates.size},limit=${frame.candidateLimitReached}" }
        val diagnostic = "Real-frame lattice failed: ${grouped.lattice.reason}; perFrame=[$frameCounts]; " +
            "frame=${latest.frameId} ${latest.width}x${latest.height}; " +
            "latestCandidates=${latest.candidates.size}; rawCandidates=${latest.rawCandidateCount}; " +
            "candidateLimitReached=${latest.candidateLimitReached}; consolidated=${latest.consolidatedCandidateCount}; " +
            "persistent=${grouped.temporal.persistentCandidates.size}; " +
            "movingTracks=${grouped.temporal.movingTracks.size}; movingSummary=$movingSummary; " +
            "selectedBoardCells=${grouped.lattice.boardCellCandidates.size}"
        assertEquals(diagnostic, CryptoHexLatticeStatus.VALID, grouped.lattice.status)
        assertEquals(3200L, grouped.lattice.frameId)
        assertEquals(352, grouped.lattice.frameWidth)
        assertEquals(800, grouped.lattice.frameHeight)
        assertEquals(setOf(0, 1, 2), grouped.lattice.slotBounds.keys)
        assertEquals(3, grouped.lattice.slotBounds.size)
        assertTrue("Full board surface bounds must be present", grouped.lattice.boardBounds != null)
        assertTrue("All slot bounds must be below the detected board surface",
            grouped.lattice.slotBounds.values.all { it.top >= grouped.lattice.boardBounds!!.bottom })
        val slots = grouped.lattice.slotBounds.toSortedMap().values.toList()
        assertTrue("Slots must be ordered left-to-right", slots.zipWithNext().all { (a, b) -> a.right <= b.left })
        assertTrue("Board bounds must be present", grouped.lattice.boardBounds != null)
    }

    @Test fun actualOcrFromResultAndSelectionFramesNeverClaimsGameplay() {
        val resultFrame = readFrame("result-40.jpg", 4000L)
        val selectionFrame = readFrame("selection-2.jpg", 200L)
        assertEquals(352, resultFrame.width)
        assertEquals(800, resultFrame.height)
        assertEquals(352, selectionFrame.width)
        assertEquals(800, selectionFrame.height)
        assertTrue("Result frame must not contain a Crypto Hex board surface",
            resultFrame.boardSurfaceBounds == null)
        assertTrue("Selection frame must not contain a Crypto Hex board surface",
            selectionFrame.boardSurfaceBounds == null)

        // Negative frames must also fail the pixel-geometry gate, not only OCR
        // screen classification. A non-gameplay screen must never emit tray slots.
        listOf(resultFrame, selectionFrame).forEach { frame ->
            val geometry = CryptoHexHexLatticeGrouper.group(frame)
            assertEquals("Non-gameplay frame must remain UNKNOWN in geometry grouping",
                CryptoHexLatticeStatus.UNKNOWN, geometry.status)
            assertTrue("Non-gameplay frame must not emit tray slot coordinates",
                geometry.slotBounds.isEmpty())
            assertTrue("Extractor output must never exceed its hard candidate budget",
                frame.candidates.size <= 2048)
            if (frame.candidateLimitReached) {
                assertEquals("Truncated candidate evidence must remain UNKNOWN",
                    CryptoHexLatticeStatus.UNKNOWN, geometry.status)
            }
        }

        val resultOcr = readOcr("result-40.txt")
        val selectionOcr = readOcr("selection-2.txt")
        val result = CryptoHexScreenDetector.detectScreen(resultOcr, frameId = 4000L, visualEvidenceFrameId = 4000L)
        val selection = CryptoHexScreenDetector.detectScreen(selectionOcr, frameId = 200L, visualEvidenceFrameId = 200L)
        assertFalse("A result frame must never be classified as gameplay", result.screenType == CryptoHexScreenType.GAMEPLAY)
        assertFalse("A game-selection frame must never be classified as gameplay", selection.screenType == CryptoHexScreenType.GAMEPLAY)
        assertTrue(
            "Result frame must be rejected as RESULT or UNKNOWN",
            result.screenType == CryptoHexScreenType.RESULT || result.screenType == CryptoHexScreenType.UNKNOWN
        )
        assertTrue(
            "Selection frame must be rejected as MENU, OTHER_GAME, or UNKNOWN",
            selection.screenType == CryptoHexScreenType.MENU ||
                selection.screenType == CryptoHexScreenType.OTHER_GAME ||
                selection.screenType == CryptoHexScreenType.UNKNOWN
        )
    }

    @Test fun temporalAndOcrFrameMismatchRemainUnknown() {
        val frames = listOf(
            readFrame("gameplay-16.jpg", 1600L),
            readFrame("gameplay-24.jpg", 2400L),
            readFrame("gameplay-32.jpg", 3200L)
        )
        val mismatched = frames.toMutableList().also { list ->
            list[2] = list[2].copy(frameId = 3201L, width = 353)
        }
        val temporal = CryptoHexTemporalCandidateTracker.analyze(mismatched)
        assertEquals(CryptoHexTemporalStatus.UNKNOWN, temporal.status)

        val detection = CryptoHexScreenDetector.detectScreen(
            ocrText = readOcr("gameplay-32.txt"),
            hasValidHud = true,
            hasHexBoard = true,
            hasExactlyThreeSlots = true,
            cryptoHexIdentityConfirmed = true,
            timerSeconds = 20,
            frameId = 3200L,
            visualEvidenceFrameId = 3201L
        )
        assertEquals(CryptoHexScreenType.UNKNOWN, detection.screenType)
    }
}
