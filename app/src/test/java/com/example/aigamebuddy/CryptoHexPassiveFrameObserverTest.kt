package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexPassiveFrameObserverTest {
    private fun blankFrame() = IntArray(96 * 96) { 0xff202020.toInt() }

    @Test
    fun requiresThreeFramesAndKeepsAmbiguousGeometryUnknown() {
        val observer = CryptoHexPassiveFrameObserver()
        val first = observer.observePixels(1L, 96, 96, blankFrame())
        val second = observer.observePixels(2L, 96, 96, blankFrame())
        val third = observer.observePixels(3L, 96, 96, blankFrame())

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, first.status)
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, second.status)
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, third.status)
        assertEquals(0, third.slotCount)
        assertEquals(3, observer.bufferedFrameCount())
    }

    @Test
    fun rejectsOversizedFrameWithoutBuffering() {
        val observer = CryptoHexPassiveFrameObserver()

        val result = observer.observePixels(1L, 4096, 4096, intArrayOf(0))

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertEquals(0, observer.bufferedFrameCount())
    }

    @Test
    fun rejectsFrameOnePixelAbovePixelBudgetWithoutBuffering() {
        val observer = CryptoHexPassiveFrameObserver()

        // 2049 * 2048 = 4,196,352, exactly 2,048 pixels above the 4,194,304 cap.
        val result = observer.observePixels(1L, 2049, 2048, intArrayOf(0))

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertEquals(0, result.slotCount)
        assertEquals(0, observer.bufferedFrameCount())
    }

    @Test
    fun rejectsNonPositiveAndExtremeDimensionsWithoutOverflow() {
        val invalidDimensions = listOf(
            0 to 96,
            96 to 0,
            -1 to 96,
            96 to -1,
            Int.MAX_VALUE to Int.MAX_VALUE
        )

        invalidDimensions.forEachIndexed { index, (width, height) ->
            val observer = CryptoHexPassiveFrameObserver()
            val result = observer.observePixels(index + 1L, width, height, intArrayOf(0))

            assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
            assertEquals(0, result.slotCount)
            assertEquals(0, observer.bufferedFrameCount())
        }
    }

    @Test
    fun rejectsOutOfOrderFramesAndResetsTemporalWindow() {
        val observer = CryptoHexPassiveFrameObserver()
        observer.observePixels(10L, 96, 96, blankFrame())
        val result = observer.observePixels(9L, 96, 96, blankFrame())

        assertEquals(CryptoHexLatticeStatus.UNKNOWN, result.status)
        assertEquals(0, result.slotCount)
        assertEquals(0, observer.bufferedFrameCount())
    }

    @Test
    fun rejectsDimensionMismatchAndBoundsWindowToThree() {
        val observer = CryptoHexPassiveFrameObserver()
        observer.observePixels(1L, 96, 96, blankFrame())
        val mismatch = observer.observePixels(2L, 100, 96, IntArray(100 * 96))
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, mismatch.status)
        assertEquals(0, observer.bufferedFrameCount())

        observer.observePixels(3L, 96, 96, blankFrame())
        observer.observePixels(4L, 96, 96, blankFrame())
        observer.observePixels(5L, 96, 96, blankFrame())
        observer.observePixels(6L, 96, 96, blankFrame())
        assertEquals(3, observer.bufferedFrameCount())
    }

    @Test
    fun emergencyResetInvalidatesWindowWithoutWaitingForAnalysisLock() {
        val observer = CryptoHexPassiveFrameObserver()
        observer.observePixels(1L, 96, 96, blankFrame())
        observer.observePixels(2L, 96, 96, blankFrame())
        assertEquals(2, observer.bufferedFrameCount())

        // reset() is lock-free and the next read applies the epoch reset.
        observer.reset()

        assertEquals(0, observer.bufferedFrameCount())
        val afterReset = observer.observePixels(3L, 96, 96, blankFrame())
        assertEquals(CryptoHexLatticeStatus.UNKNOWN, afterReset.status)
        assertEquals(1, observer.bufferedFrameCount())
    }
}
