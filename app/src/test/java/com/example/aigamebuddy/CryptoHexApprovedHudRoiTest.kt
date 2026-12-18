package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoHexApprovedHudRoiTest {
    @Test
    fun acceptsOnlyTheOwnerApprovedReferenceFrameDimensions() {
        assertTrue(CryptoHexApprovedHudRoi.isValidFor(352, 800))
        assertFalse(CryptoHexApprovedHudRoi.isValidFor(353, 800))
        assertFalse(CryptoHexApprovedHudRoi.isValidFor(352, 801))
        assertFalse(CryptoHexApprovedHudRoi.isValidFor(176, 400))
    }

    @Test
    fun keepsExactApprovedHalfOpenPixelBoundsWithoutScaling() {
        assertEquals(
            CryptoHexApprovedHudRoi.PixelBounds(14, 164, 84, 187),
            CryptoHexApprovedHudRoi.SCORE
        )
        assertEquals(
            CryptoHexApprovedHudRoi.PixelBounds(268, 164, 339, 187),
            CryptoHexApprovedHudRoi.TIMER
        )
        assertEquals(70, CryptoHexApprovedHudRoi.SCORE.right - CryptoHexApprovedHudRoi.SCORE.left)
        assertEquals(23, CryptoHexApprovedHudRoi.SCORE.bottom - CryptoHexApprovedHudRoi.SCORE.top)
        assertEquals(71, CryptoHexApprovedHudRoi.TIMER.right - CryptoHexApprovedHudRoi.TIMER.left)
        assertEquals(23, CryptoHexApprovedHudRoi.TIMER.bottom - CryptoHexApprovedHudRoi.TIMER.top)
    }

    @Test
    fun rejectsInvalidOrOutOfFrameBounds() {
        assertFalse(CryptoHexApprovedHudRoi.PixelBounds(-1, 0, 10, 10).isInside(352, 800))
        assertFalse(CryptoHexApprovedHudRoi.PixelBounds(0, 0, 353, 10).isInside(352, 800))
        assertFalse(CryptoHexApprovedHudRoi.PixelBounds(10, 10, 10, 20).isInside(352, 800))
    }
}
