package com.example.aigamebuddy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class CryptoHexScreenClassificationTest {
    private fun detect(
        text: String,
        hud: Boolean = true,
        board: Boolean = false,
        slots: Boolean = false,
        identity: Boolean = true,
        timer: Int? = 37
    ) = CryptoHexScreenDetector.detectScreen(
        ocrText = text,
        timerSeconds = timer,
        score = 0,
        hasValidHud = hud,
        hasHexBoard = board,
        hasExactlyThreeSlots = slots,
        cryptoHexIdentityConfirmed = identity
    )

    @Test fun coinclickHudIsOtherGameNotGameplay() {
        assertEquals(CryptoHexScreenType.OTHER_GAME,
            detect("Coinclick Score 0 Timer 00:37", board = false, slots = false).screenType)
    }

    @Test fun drHamsterIsOtherGame() {
        assertEquals(CryptoHexScreenType.OTHER_GAME,
            detect("Dr. Hamster Score 3900 Timer 00:15").screenType)
    }

    @Test fun cryptoHexControlsAreInstructionsBeforeGameplayEvidence() {
        assertEquals(CryptoHexScreenType.INSTRUCTIONS,
            detect("Crypto Hex CONTROLS - DRAG THE HEXAGONAL TILES ONTO THE FIELD",
                board = true, slots = true).screenType)
    }

    @Test fun tapToCollectIsInstructionNotGameplay() {
        assertEquals(CryptoHexScreenType.INSTRUCTIONS,
            detect("TAP TO COLLECT Score 0 Timer 00:40", board = true, slots = true).screenType)
    }

    @Test fun waitCooldownHasPriority() {
        assertEquals(CryptoHexScreenType.COOLDOWN,
            detect("Crypto Hex WAIT... try again", board = true, slots = true).screenType)
    }

    @Test fun resultAndSubmittingHavePriority() {
        assertEquals(CryptoHexScreenType.RESULT,
            detect("YOU WIN! Score 6000 Points CLAIM REWARD", board = true, slots = true).screenType)
        assertEquals(CryptoHexScreenType.RESULT,
            detect("SUBMITTING...", board = true, slots = true).screenType)
    }

    @Test fun genericHudAloneCannotIdentifyCryptoHexGameplay() {
        assertEquals(CryptoHexScreenType.UNKNOWN,
            detect("Score 0 Timer 00:37", identity = false).screenType)
    }

    @Test fun gameplayRequiresAllSameFrameEvidence() {
        assertEquals(CryptoHexScreenType.GAMEPLAY,
            detect("Crypto Hex", board = true, slots = true).screenType)
        assertEquals(CryptoHexScreenType.UNKNOWN,
            detect("unknown", board = true, slots = false).screenType)
        assertEquals(CryptoHexScreenType.UNKNOWN,
            detect("unknown", board = false, slots = true).screenType)
        assertEquals(CryptoHexScreenType.UNKNOWN,
            detect("unknown", hud = false, board = true, slots = true).screenType)
        assertEquals(CryptoHexScreenType.UNKNOWN,
            detect("unknown", board = true, slots = true, timer = null).screenType)
    }

    @Test fun missingSlotEvidenceDoesNotEraseThreeSlotLayoutModel() {
        val slots = mapOf(
            0 to PixelRect(10, 70, 35, 95),
            1 to PixelRect(45, 70, 70, 95),
            2 to PixelRect(80, 70, 105, 95)
        )
        val layout = CryptoHexLayoutDetection(
            frameWidth = 120,
            frameHeight = 110,
            boardBounds = PixelRect(20, 10, 100, 60),
            boardConfidence = 0.99f,
            tileSlotBounds = slots,
            forbiddenBounds = emptyList()
        )
        assertTrue(CryptoHexScreenDetector.calibrate(layout).safeZones?.tileSlotZones?.keys == setOf(0, 1, 2))
        // Slot presence is structural: the right slot remains present even if its tile is visually empty.
        assertEquals(3, layout.tileSlotBounds.size)
    }

    @Test fun parserRequiresHudBoardAndThreeSlotsTogether() {
        val parsed = CryptoHexOcrParser.parse(
            "Score 0 Timer 00:37",
            gameHudValidated = true,
            cryptoHexIdentityConfirmed = true,
            boardStructureConfirmed = true,
            threeTileSlotsConfirmed = false
        )
        assertEquals(CryptoHexScreenType.UNKNOWN, parsed.screenDetection.screenType)
    }

    @Test fun analyzerWaitsOnOtherGame() {
        val decision = CryptoHexAnalyzer.decide(
            CryptoHexObservation(
                screenType = CryptoHexScreenType.OTHER_GAME,
                score = 0,
                timerSeconds = 37,
                boardConfidence = 0f,
                boardBoundsValid = false,
                tiles = emptyList()
            ),
            safeZones = null
        )
        assertEquals(CryptoHexDecisionStatus.WAIT, decision.status)
    }
}
