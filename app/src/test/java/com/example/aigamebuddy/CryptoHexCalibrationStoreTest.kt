package com.example.aigamebuddy

import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CryptoHexCalibrationStoreTest {
    private fun context(): Context = RuntimeEnvironment.getApplication()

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
        calibrationId = "unit-test-calibration",
        calibratedFrameWidth = 200,
        calibratedFrameHeight = 100
    )

    private fun clear() {
        CryptoHexCalibrationStore.clear(context())
    }

    @Test fun restoresValidCalibrationForExactFrameDimensions() {
        clear()
        val now = 1_800_000_000_000L
        val regions = validRegions()
        assertTrue(CryptoHexCalibrationStore.save(context(), regions, now))
        assertEquals(regions, CryptoHexCalibrationStore.load(context(), 200, 100, now + 1L))
        clear()
    }

    @Test fun rejectsAndClearsCalibrationForDifferentFrameDimensions() {
        clear()
        val now = 1_800_000_000_000L
        assertTrue(CryptoHexCalibrationStore.save(context(), validRegions(), now))
        assertNull(CryptoHexCalibrationStore.load(context(), 201, 100, now + 1L))
        assertNull(CryptoHexCalibrationStore.load(context(), 200, 100, now + 2L))
    }

    @Test fun rejectsAndClearsExpiredCalibration() {
        clear()
        val now = 1_800_000_000_000L
        assertTrue(CryptoHexCalibrationStore.save(context(), validRegions(), now))
        assertNull(
            CryptoHexCalibrationStore.load(
                context(), 200, 100, now + CryptoHexCalibrationStore.MAX_AGE_MS + 1L
            )
        )
        assertNull(CryptoHexCalibrationStore.load(context(), 200, 100, now + 2L))
    }

    @Test fun rejectsAndClearsCorruptConfiguration() {
        clear()
        context().getSharedPreferences("crypto_hex_calibration", Context.MODE_PRIVATE)
            .edit().putString("validated_regions_v1", "{broken").commit()
        assertNull(CryptoHexCalibrationStore.load(context(), 200, 100, 1_800_000_000_000L))
    }

    @Test fun rejectsInvalidCandidateInsteadOfPersistingIt() {
        clear()
        val invalid = validRegions().copy(
            middleTileSlot = NormalizedRect(0.30f, 0.70f, 0.50f, 0.86f)
        )
        assertFalse(CryptoHexCalibrationStore.save(context(), invalid, 1_800_000_000_000L))
        assertNull(CryptoHexCalibrationStore.load(context(), 200, 100, 1_800_000_000_001L))
    }
}
