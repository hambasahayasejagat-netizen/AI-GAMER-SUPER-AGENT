package com.example.aigamebuddy

import android.graphics.BitmapFactory
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Isolates the real-frame board/tray grouper regression from OCR and screen
 * classification. CI extracts the original video frames before unit tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CryptoHexTrayRegressionIsolationTest {
    private val fixtureDirectory = File("src/test/resources/cryptohex-video-fixtures")

    private fun readFrame(name: String, frameId: Long): CryptoHexEdgeScan {
        val file = File(fixtureDirectory, name)
        assumeTrue("Video fixture missing: " + name, file.isFile)
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw AssertionError("Unable to decode original frame: " + name)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return try {
            CryptoHexHexEdgeCandidateExtractor.extract(frameId, bitmap.width, bitmap.height, pixels)
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun originalGameplayFramesMustResolveExactlyThreeTraySlots() {
        val frames = listOf(
            readFrame("gameplay-16.jpg", 1600L),
            readFrame("gameplay-24.jpg", 2400L),
            readFrame("gameplay-32.jpg", 3200L)
        )
        frames.forEach { frame ->
            assertEquals(352, frame.width)
            assertEquals(800, frame.height)
            assertTrue("Original frame produced no candidates", frame.candidates.isNotEmpty())
        }

        val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(frames)
        assertEquals("Temporal evidence must remain valid: " + result.temporal.reason,
            CryptoHexTemporalStatus.VALID, result.temporal.status)
        assertEquals("Original gameplay tray must be detected: " + result.lattice.reason,
            CryptoHexLatticeStatus.VALID, result.lattice.status)
        assertEquals(3200L, result.lattice.frameId)
        assertEquals(352, result.lattice.frameWidth)
        assertEquals(800, result.lattice.frameHeight)
        assertEquals(setOf(0, 1, 2), result.lattice.slotBounds.keys)
        assertEquals(3, result.lattice.slotBounds.size)

        val slots = result.lattice.slotBounds.toSortedMap().values.toList()
        assertTrue("Tray slots must be ordered and non-overlapping",
            slots.zipWithNext().all { pair -> pair.first.right <= pair.second.left })
    }
}
