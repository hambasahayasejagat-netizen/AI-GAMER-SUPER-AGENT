package com.example.aigamebuddy

import android.graphics.Bitmap
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CryptoHexFramePipelineTest {
    private fun validRegions() = CryptoHexFrameRegions(
        gameViewport = NormalizedRect(0.05f, 0.05f, 0.95f, 0.95f),
        scoreHud = NormalizedRect(0.08f, 0.08f, 0.22f, 0.16f),
        timerHud = NormalizedRect(0.78f, 0.08f, 0.92f, 0.16f),
        boardSearch = NormalizedRect(0.18f, 0.20f, 0.82f, 0.56f),
        bottomSlotsSearch = NormalizedRect(0.10f, 0.64f, 0.90f, 0.90f),
        leftTileSlot = NormalizedRect(0.18f, 0.70f, 0.34f, 0.86f),
        middleTileSlot = NormalizedRect(0.42f, 0.70f, 0.58f, 0.86f),
        rightTileSlot = NormalizedRect(0.66f, 0.70f, 0.82f, 0.86f),
        forbiddenZones = emptyList(),
        calibrationId = "test-calibration",
        calibratedFrameWidth = 200,
        calibratedFrameHeight = 100
    )

    @Test fun acceptsThreeOrderedSlotsBelowBoard() {
        assertTrue(validRegions().isValidFor(200, 100))
    }

    @Test fun rejectsEmptyOrChangedFrameDimensions() {
        val regions = validRegions()
        assertFalse(regions.isValidFor(0, 0))
        assertFalse(regions.isValidFor(100, 200))
        assertFalse(regions.isValidFor(201, 100))
    }

    @Test fun rejectsSlotAboveOrIntersectingBoard() {
        val above = validRegions().copy(
            middleTileSlot = NormalizedRect(0.42f, 0.50f, 0.58f, 0.68f)
        )
        assertFalse(above.isValidFor(200, 100))
        val overlapping = validRegions().copy(
            leftTileSlot = NormalizedRect(0.18f, 0.52f, 0.34f, 0.72f)
        )
        assertFalse(overlapping.isValidFor(200, 100))
    }

    @Test fun rejectsOverlappingOrOutOfOrderSlots() {
        val overlap = validRegions().copy(
            middleTileSlot = NormalizedRect(0.30f, 0.70f, 0.50f, 0.86f)
        )
        assertFalse(overlap.isValidFor(200, 100))
        val reversed = validRegions().copy(
            leftTileSlot = NormalizedRect(0.66f, 0.70f, 0.82f, 0.86f),
            rightTileSlot = NormalizedRect(0.18f, 0.70f, 0.34f, 0.86f)
        )
        assertFalse(reversed.isValidFor(200, 100))
    }

    @Test fun rejectsRegionsOutsideViewportAndForbiddenIntersections() {
        val outside = validRegions().copy(
            rightTileSlot = NormalizedRect(0.90f, 0.70f, 0.99f, 0.86f)
        )
        assertFalse(outside.isValidFor(200, 100))
        val forbidden = validRegions().copy(
            forbiddenZones = listOf(NormalizedRect(0.65f, 0.68f, 0.84f, 0.88f))
        )
        assertFalse(forbidden.isValidFor(200, 100))
    }

    @Test fun rejectsInvalidNormalizedBounds() {
        val invalid = validRegions().copy(
            boardSearch = NormalizedRect(-0.1f, 0.2f, 0.82f, 0.56f)
        )
        assertFalse(invalid.isValidFor(200, 100))
    }

    @Test fun cropsEachSlotFromMatchingFrame() {
        val regions = validRegions()
        val bitmap = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888)
        try {
            val left = regions.leftSlotCrop(bitmap)
            val middle = regions.middleSlotCrop(bitmap)
            val right = regions.rightSlotCrop(bitmap)
            assertNotNull(left)
            assertNotNull(middle)
            assertNotNull(right)
            assertEquals(32, left!!.width)
            assertEquals(16, left.height)
            assertEquals(32, middle!!.width)
            assertEquals(16, middle.height)
            assertEquals(32, right!!.width)
            assertEquals(16, right.height)
            left.recycle()
            middle.recycle()
            right.recycle()
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun cropReturnsNullForIncompatibleFrame() {
        val regions = validRegions()
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        try {
            assertNull(regions.leftSlotCrop(bitmap))
        } finally {
            bitmap.recycle()
        }
    }
}
