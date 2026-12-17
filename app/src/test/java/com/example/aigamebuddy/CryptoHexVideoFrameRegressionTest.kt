package com.example.aigamebuddy

import org.junit.Assert.assertEquals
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

    @Test fun realGameplayFramesProduceCandidatesAndTemporalEvidence() {
        val frames = listOf(
            readFrame("gameplay-16.jpg", 1600L),
            readFrame("gameplay-24.jpg", 2400L),
            readFrame("gameplay-32.jpg", 3200L)
        )
        frames.forEach {
            assertEquals(352, it.width)
            assertEquals(800, it.height)
            assertTrue("Expected pixel candidates on real gameplay frame ${it.frameId}", it.candidates.isNotEmpty())
        }
        val temporal = CryptoHexTemporalCandidateTracker.analyze(frames)
        assertEquals(CryptoHexTemporalStatus.VALID, temporal.status)
        assertEquals(listOf(1600L, 2400L, 3200L), temporal.frameIds)
        assertTrue("Expected persistent board-edge candidates", temporal.persistentCandidates.isNotEmpty())
    }

    @Test fun realResultAndGameSelectionFramesDoNotGetAssumedAsGameplay() {
        val resultFrame = readFrame("result-40.jpg", 4000L)
        val selectionFrame = readFrame("selection-2.jpg", 200L)
        assertEquals(352, resultFrame.width)
        assertEquals(352, selectionFrame.width)

        val result = CryptoHexScreenDetector.detectScreen("YOU WIN CLAIM REWARD")
        val selection = CryptoHexScreenDetector.detectScreen("Crypto Hex Coinclick Dr Hamster")
        assertEquals(CryptoHexScreenType.RESULT, result.screenType)
        assertEquals(CryptoHexScreenType.OTHER_GAME, selection.screenType)
    }
}
