package com.portalpad.app

import com.portalpad.app.data.SideCorner
import com.portalpad.app.viture.ClearTrigger
import com.portalpad.app.viture.LookAwayDirection
import com.portalpad.app.viture.LookDownElectrochromicDetector
import com.portalpad.app.viture.LookDownPhase
import com.portalpad.app.viture.ParkSource
import com.portalpad.app.viture.VitureElectrochromicConfig
import com.portalpad.app.viture.VitureGlassesController
import com.portalpad.app.viture.VitureModels
import com.portalpad.app.viture.VitureRuntimeState
import com.portalpad.app.viture.VolumeChordDetector
import com.portalpad.app.viture.WearStatusTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class VitureElectrochromicTest {

    @Test
    fun defaults_matchUpdatedLookDownAndLookAwayPreferences() {
        val cfg = VitureElectrochromicConfig()
        assertEquals(-35f, cfg.lookDownAngleDeg, 0.01f)
        assertEquals(-14f, cfg.lookUpAngleDeg, 0.01f)
        assertEquals(550, cfg.lookDownDwellMs)
        assertEquals(350, cfg.lookUpDwellMs)
        assertFalse(cfg.lookAwayEnabled)
        assertEquals(35f, cfg.lookAwayAngleDeg, 0.01f)
        assertEquals(18f, cfg.lookAwayRestoreAngleDeg, 0.01f)
        assertEquals(500, cfg.lookAwayDwellMs)
        assertEquals(350, cfg.lookAwayRestoreDwellMs)
    }

    @Test
    fun normalizeElevation_gen1Gen2_negatesNwuPitch() {
        val downPose = floatArrayOf(0f, 30f, 15f, 1f, 0f, 0f, 0f)
        assertEquals(-30f, LookDownElectrochromicDetector.normalizeElevationDeg(downPose, VitureModels.DEVICE_TYPE_GEN2), 0.01f)

        val upPose = floatArrayOf(0f, -12f, 0f, 1f, 0f, 0f, 0f)
        assertEquals(12f, LookDownElectrochromicDetector.normalizeElevationDeg(upPose, VitureModels.DEVICE_TYPE_GEN1), 0.01f)
    }

    @Test
    fun normalizeElevation_carinaQuaternion_matchesOpenGlYUp() {
        val pitchRad = Math.toRadians(-35.0)
        val qw = cos(pitchRad / 2.0).toFloat()
        val qx = sin(pitchRad / 2.0).toFloat()
        val pose = floatArrayOf(0f, 0f, 0f, qw, qx, 0f, 0f)
        assertEquals(-35f, LookDownElectrochromicDetector.normalizeElevationDeg(pose, VitureModels.DEVICE_TYPE_CARINA), 0.1f)
    }

    @Test
    fun normalizeYaw_gen1Gen2AndCarina_rightPositiveLeftNegative() {
        // Gen1/2 NWU: positive yaw = leftward -> negated so right is positive
        val leftPose = floatArrayOf(0f, 0f, 40f, 1f, 0f, 0f, 0f)
        assertEquals(-40f, LookDownElectrochromicDetector.normalizeYawDeg(leftPose, VitureModels.DEVICE_TYPE_GEN2), 0.01f)

        // Carina OpenGL Y-up: rotate around +Y by -45 deg (turning RIGHT) -> +45 deg
        val yawRad = Math.toRadians(-45.0)
        val qw = cos(yawRad / 2.0).toFloat()
        val qy = sin(yawRad / 2.0).toFloat()
        val rightCarina = floatArrayOf(0f, 0f, 0f, qw, 0f, qy, 0f)
        assertEquals(45f, LookDownElectrochromicDetector.normalizeYawDeg(rightCarina, VitureModels.DEVICE_TYPE_CARINA), 0.1f)
    }

    @Test
    fun config_enforcesMinimumHysteresisGapOnPitchAndYaw() {
        val base = VitureElectrochromicConfig(
            lookDownAngleDeg = -35f,
            lookUpAngleDeg = -14f,
            lookAwayAngleDeg = 35f,
            lookAwayRestoreAngleDeg = 18f,
        )
        val raisedDown = base.withLookDownAngle(-14f)
        assertEquals(-14f, raisedDown.lookDownAngleDeg, 0.01f)
        assertEquals(-6f, raisedDown.lookUpAngleDeg, 0.01f)

        val loweredUp = base.withLookUpAngle(-20f)
        assertEquals(-20f, loweredUp.lookUpAngleDeg, 0.01f)
        assertEquals(-35f, loweredUp.lookDownAngleDeg, 0.01f) // already satisfies 8° hysteresis

        val pushedDown = base.copy(lookDownAngleDeg = -24f, lookUpAngleDeg = -14f).withLookUpAngle(-20f)
        assertEquals(-20f, pushedDown.lookUpAngleDeg, 0.01f)
        assertEquals(-28f, pushedDown.lookDownAngleDeg, 0.01f)

        val tightAway = base.withLookAwayAngle(22f)
        assertEquals(22f, tightAway.lookAwayAngleDeg, 0.01f)
        assertEquals(14f, tightAway.lookAwayRestoreAngleDeg, 0.01f)

        val wideRestore = base.withLookAwayRestoreAngle(32f)
        assertEquals(32f, wideRestore.lookAwayRestoreAngleDeg, 0.01f)
        assertEquals(40f, wideRestore.lookAwayAngleDeg, 0.01f)
    }

    @Test
    fun quickGlanceDown_doesNotClearFilm() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig()

        detector.onElevationSample(0f, 1.0f, cfg, nowMs = 0L)
        val enter = detector.onElevationSample(-40f, 1.0f, cfg, nowMs = 100L)
        assertEquals(LookDownPhase.PENDING_CLEAR, enter.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, enter.action)

        val mid = detector.onElevationSample(-40f, 1.0f, cfg, nowMs = 500L)
        assertEquals(LookDownPhase.PENDING_CLEAR, mid.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, mid.action)

        val backUp = detector.onElevationSample(-5f, 1.0f, cfg, nowMs = 550L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, backUp.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, backUp.action)
        assertNull(backUp.savedVoltageBeforeClear)
    }

    @Test
    fun sustainedLookDownAndReturn_clearsThenRestoresExactMultiLevelTint() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig()

        val initialTint = 0.625f
        detector.onElevationSample(-2f, initialTint, cfg, nowMs = 0L)
        // -30 deg is ABOVE the new -35 deg default -> must stay tinted!
        val slightDown = detector.onElevationSample(-30f, initialTint, cfg, nowMs = 100L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, slightDown.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, slightDown.action)

        // -38 deg crosses -35 deg threshold -> clears after 550ms
        detector.onElevationSample(-38f, initialTint, cfg, nowMs = 200L)
        val cleared = detector.onElevationSample(-38f, initialTint, cfg, nowMs = 760L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, cleared.phase)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(initialTint, ClearTrigger.LOOK_DOWN), cleared.action)
        assertEquals(initialTint, cleared.savedVoltageBeforeClear ?: -1f, 0.001f)

        // Inside hysteresis hold band (-20 deg between -35 and -14): stays cleared.
        val holdBand = detector.onElevationSample(-20f, 0f, cfg, nowMs = 1200L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, holdBand.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, holdBand.action)

        // Return above -14 deg and hold for 350ms -> restores exact 0.625f.
        val pendingRestore = detector.onElevationSample(-10f, 0f, cfg, nowMs = 1500L)
        assertEquals(LookDownPhase.PENDING_RESTORE, pendingRestore.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, pendingRestore.action)

        val restored = detector.onElevationSample(-2f, 0f, cfg, nowMs = 1860L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, restored.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(initialTint), restored.action)
        assertNull(restored.savedVoltageBeforeClear)
    }

    @Test
    fun hardwareButtonTurningTintOff_pausesAutoClearUntilTurnedBackOn() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        // Start straight-ahead (0 pitch, 0 yaw) with tint OFF on glasses -> paused immediately.
        detector.initializeFilmState(0f)
        val paused = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 0L)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, paused.phase)
        assertTrue(paused.tintManuallyOff)
        assertEquals(LookDownElectrochromicDetector.Action.None, paused.action)

        val stillPaused = detector.onPoseSample(-45f, 50f, 0f, cfg, nowMs = 2000L)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, stillPaused.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, stillPaused.action)

        // User turns tint ON via glasses button while looking straight ahead -> resumes cleanly.
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 2100L)
        val reEnabled = detector.onManualFilmChanged(1.0f)
        assertFalse(reEnabled.tintManuallyOff)
        assertEquals(LookDownPhase.NORMAL_VIEWING, reEnabled.phase)

        // Now look down past -35 deg -> clears normally.
        detector.onPoseSample(-40f, 0f, 1.0f, cfg, nowMs = 2200L)
        val cleared = detector.onPoseSample(-40f, 0f, 1.0f, cfg, nowMs = 2800L)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_DOWN), cleared.action)

        // User hits glasses button to explicitly turn tint OFF while temporarily cleared -> cancels restore!
        val manualOff = detector.onManualFilmChanged(0f)
        assertTrue(manualOff.tintManuallyOff)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, manualOff.phase)
        assertNull(manualOff.savedVoltageBeforeClear)

        // Looking back up must NOT force tint back on.
        val upAfterManualOff = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 3500L)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, upAfterManualOff.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, upAfterManualOff.action)
    }

    @Test
    fun lookAway_clearsLeftAndRight_holdsIndefinitely_andHandlesWrapAround() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        // Anchor heading near +170 deg to test wrap-around across ±180 deg!
        detector.onPoseSample(0f, 170f, 1.0f, cfg, nowMs = 0L)

        // Turn RIGHT by +40 deg -> wrapped raw yaw = -150 deg (relative = +40 deg)
        val enterRight = detector.onPoseSample(0f, -150f, 1.0f, cfg, nowMs = 100L)
        assertEquals(40f, enterRight.relativeYawDeg ?: 0f, 0.1f)
        assertEquals(LookDownPhase.PENDING_CLEAR, enterRight.phase)

        // After 500ms -> clears with LOOK_AWAY
        val clearedRight = detector.onPoseSample(0f, -150f, 1.0f, cfg, nowMs = 620L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, clearedRight.phase)
        assertEquals(ClearTrigger.LOOK_AWAY, clearedRight.clearTrigger)
        assertEquals(
            LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_AWAY, LookAwayDirection.RIGHT),
            clearedRight.action,
        )

        // Hold sideways for 60 seconds -> MUST STAY cleared (no auto-recenter)!
        val longHold = detector.onPoseSample(0f, -150f, 0f, cfg, nowMs = 60_620L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, longHold.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, longHold.action)

        // Turn back inside ±18 deg (raw +175 -> relative +5 deg) and hold 350ms -> restores!
        detector.onPoseSample(0f, 175f, 0f, cfg, nowMs = 61_000L)
        val restored = detector.onPoseSample(0f, 175f, 0f, cfg, nowMs = 61_400L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, restored.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(1.0f), restored.action)

        // Turn LEFT by -38 deg (raw +132 -> relative -38 deg) -> clears again!
        detector.onPoseSample(0f, 132f, 1.0f, cfg, nowMs = 62_000L)
        val clearedLeft = detector.onPoseSample(0f, 132f, 1.0f, cfg, nowMs = 62_550L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, clearedLeft.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_AWAY, LookAwayDirection.LEFT),
            clearedLeft.action,
        )
    }

    @Test
    fun combinedLookDownAndLookAway_staysClearedUntilBothReturnSafe() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        detector.onPoseSample(0f, 0f, 0.75f, cfg, nowMs = 0L)
        // Look both down (-40) and right (+42)
        detector.onPoseSample(-40f, 42f, 0.75f, cfg, nowMs = 100L)
        val cleared = detector.onPoseSample(-40f, 42f, 0.75f, cfg, nowMs = 700L)
        assertEquals(ClearTrigger.BOTH, cleared.clearTrigger)
        assertEquals(
            LookDownElectrochromicDetector.Action.ClearFilm(0.75f, ClearTrigger.BOTH, LookAwayDirection.RIGHT),
            cleared.action,
        )

        // Lift head straight UP (0 pitch) while still looking RIGHT (+42 yaw) -> MUST stay cleared!
        val pitchOnlyUp = detector.onPoseSample(0f, 42f, 0f, cfg, nowMs = 1500L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, pitchOnlyUp.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, pitchOnlyUp.action)

        // Now turn back to center (0 yaw) as well -> restores exact 0.75f after 350ms!
        detector.onPoseSample(0f, 5f, 0f, cfg, nowMs = 1800L)
        val restored = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 2200L)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.75f), restored.action)
    }

    @Test
    fun disablingLookAwayWhileClearedByLookAway_restoresPreviousTintImmediately() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        detector.onPoseSample(0f, 0f, 0.875f, cfg, nowMs = 0L)
        detector.onPoseSample(0f, 45f, 0.875f, cfg, nowMs = 100L)
        detector.onPoseSample(0f, 45f, 0.875f, cfg, nowMs = 650L)

        val disabled = detector.onLookAwayDisabled()
        assertEquals(LookDownPhase.NORMAL_VIEWING, disabled.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.875f), disabled.action)
    }

    @Test
    fun baselineCalibration_shiftsThresholdsAroundReclinedPosture() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            lookDownAngleDeg = -35f,
            lookUpAngleDeg = -14f,
            lookDownDwellMs = 400,
            lookUpDwellMs = 250,
            baselinePitchOffsetDeg = 15f,
        )

        detector.onElevationSample(15f, 1.0f, cfg, nowMs = 0L)
        val enter = detector.onElevationSample(-22f, 1.0f, cfg, nowMs = 100L)
        assertEquals(LookDownPhase.PENDING_CLEAR, enter.phase)
        assertEquals(-37f, enter.relativeElevationDeg ?: 0f, 0.01f)

        val cleared = detector.onElevationSample(-22f, 1.0f, cfg, nowMs = 550L)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_DOWN), cleared.action)

        detector.onElevationSample(5f, 0f, cfg, nowMs = 700L)
        val restored = detector.onElevationSample(5f, 0f, cfg, nowMs = 1000L)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(1.0f), restored.action)
    }

    @Test
    fun vitureModels_recognizesProXrAndLumaProAndRejectsNonViture() {
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1019)) // Pro XR
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1121)) // Luma / Luma Pro
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1101)) // Luma Ultra
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1201)) // Beast
        assertFalse(VitureModels.isVitureDevice(0x3318, 0x0424)) // XREAL
    }

    @Test
    fun manualTintOnWhileTurnedAway_rearmsOnlyLookAway_lookDownStillWorksAndRestores() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        // Anchor straight-ahead at (0, 0) with tint ON.
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L)

        // Turn sideways past 35 deg -> cleared by LOOK_AWAY.
        detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 100L)
        val clearedAway = detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 650L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, clearedAway.phase)

        // User turns tint back ON while still turned away (or stale yaw center shifted > 18 deg).
        val manualOn = detector.onManualFilmChanged(1.0f)
        assertEquals(LookDownPhase.NORMAL_VIEWING, manualOn.phase)

        // Yaw remains disarmed while off-center, so Look-Away does not immediately override user.
        val stillSideways = detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 1500L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, stillSideways.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, stillSideways.action)

        // Look-Down MUST still work immediately even with yaw stuck at +45 deg!
        detector.onPoseSample(-40f, 45f, 1.0f, cfg, nowMs = 1600L)
        val clearedDown = detector.onPoseSample(-40f, 45f, 1.0f, cfg, nowMs = 2200L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, clearedDown.phase)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_DOWN), clearedDown.action)

        // Looking back UP must restore tint even while yaw is still off-center at +45 deg!
        detector.onPoseSample(0f, 45f, 0f, cfg, nowMs = 2400L)
        val restored = detector.onPoseSample(0f, 45f, 0f, cfg, nowMs = 2800L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, restored.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(1.0f), restored.action)
    }

    @Test
    fun failedClearOnLookAway_revertsCleanlySoLookDownStillWorks() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L)
        detector.onPoseSample(0f, 40f, 1.0f, cfg, nowMs = 100L)
        val attempt = detector.onPoseSample(0f, 40f, 1.0f, cfg, nowMs = 650L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, attempt.phase)

        // Simulate transient USB setFilmVoltage(0f) failure on reconnect.
        val reverted = detector.revertFailedClear()
        assertEquals(LookDownPhase.NORMAL_VIEWING, reverted.phase)
        assertEquals(ClearTrigger.NONE, reverted.clearTrigger)
        assertNull(reverted.savedVoltageBeforeClear)

        // Looking straight back ahead and down works normally without toggling Look-Away.
        detector.onPoseSample(-40f, 0f, 1.0f, cfg, nowMs = 800L)
        val clearedDown = detector.onPoseSample(-40f, 0f, 1.0f, cfg, nowMs = 1400L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, clearedDown.phase)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_DOWN), clearedDown.action)
    }

    @Test
    fun failedRestore_keepsSavedTintForRetry() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig()

        detector.onPoseSample(0f, 0f, 0.75f, cfg, nowMs = 0L)
        detector.onPoseSample(-40f, 0f, 0.75f, cfg, nowMs = 100L)
        detector.onPoseSample(-40f, 0f, 0.75f, cfg, nowMs = 700L)

        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 900L)
        val restoreAttempt = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1300L)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.75f), restoreAttempt.action)

        // Simulate transient USB failure restoring film -> must keep 0.75f and retry after dwell.
        val rolledBack = detector.revertFailedRestore(0.75f)
        assertEquals(LookDownPhase.PENDING_RESTORE, rolledBack.phase)
        assertEquals(0.75f, rolledBack.savedVoltageBeforeClear ?: -1f, 0.001f)

        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1400L)
        val retry = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1800L)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.75f), retry.action)
    }

    @Test
    fun unreadableInitialFilmVoltage_doesNotTriggerPausedTintOff() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        // Passing -1f indicates initial tint could not yet be read on reconnect.
        val unknown = detector.onPoseSample(-40f, 0f, -1f, cfg, nowMs = 0L)
        assertFalse(unknown.tintManuallyOff)
        assertEquals(LookDownPhase.NORMAL_VIEWING, unknown.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, unknown.action)

        // Once a valid tinted reading arrives (1.0f), Look-Down clears normally.
        detector.onPoseSample(-40f, 0f, 1.0f, cfg, nowMs = 200L)
        val cleared = detector.onPoseSample(-40f, 0f, 1.0f, cfg, nowMs = 800L)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_DOWN), cleared.action)
    }

    @Test
    fun disablingLookAwayClearsYawRearmLock() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L)
        detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 100L)
        detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 650L)
        detector.onManualFilmChanged(1.0f) // arms yaw re-arm lock

        // Disabling and re-enabling Look-Away clears the yaw re-arm lock cleanly.
        detector.onLookAwayDisabled()
        detector.resetYawCenter()
        detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 1000L) // new center = 45
        detector.onPoseSample(0f, 85f, 1.0f, cfg, nowMs = 1100L)
        val clearedAgain = detector.onPoseSample(0f, 85f, 1.0f, cfg, nowMs = 1650L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, clearedAgain.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_AWAY, LookAwayDirection.RIGHT),
            clearedAgain.action,
        )
    }

    @Test
    fun startupDefault_assumesTintedOnMissingOrZero_andPreservesPositiveLevels() {
        assertEquals(1.0f, VitureRuntimeState().filmVoltage, 0.001f)
        assertEquals(1.0f, LookDownElectrochromicDetector.resolveInitialFilmVoltage(null), 0.001f)
        assertEquals(1.0f, LookDownElectrochromicDetector.resolveInitialFilmVoltage(-1f), 0.001f)
        assertEquals(1.0f, LookDownElectrochromicDetector.resolveInitialFilmVoltage(0f), 0.001f)
        assertEquals(1.0f, LookDownElectrochromicDetector.resolveInitialFilmVoltage(Float.NaN), 0.001f)
        assertEquals(0.625f, LookDownElectrochromicDetector.resolveInitialFilmVoltage(0.625f), 0.001f)
        assertEquals(1.0f, LookDownElectrochromicDetector.resolveInitialFilmVoltage(1.0f), 0.001f)
    }

    @Test
    fun startupAssumedTinted_armsBothLookDownAndLookAway_andLiveButtonOffStillPauses() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookAwayEnabled = true)

        // Simulate connect where hardware reports stale 0% -> assume Tinted (1.0f).
        val effectiveInitial = LookDownElectrochromicDetector.resolveInitialFilmVoltage(0f)
        detector.initializeFilmState(effectiveInitial)
        assertFalse(detector.isTintManuallyOff)

        // Straight-ahead anchor.
        detector.onPoseSample(0f, 0f, effectiveInitial, cfg, nowMs = 0L)

        // Look-Down works immediately without tapping Tinted first.
        detector.onPoseSample(-40f, 0f, effectiveInitial, cfg, nowMs = 100L)
        val clearedDown = detector.onPoseSample(-40f, 0f, effectiveInitial, cfg, nowMs = 700L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, clearedDown.phase)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_DOWN), clearedDown.action)

        // Restore back to straight ahead.
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 900L)
        val restored = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1300L)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(1.0f), restored.action)

        // Look-Away works immediately too.
        detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 1500L)
        val clearedAway = detector.onPoseSample(0f, 45f, 1.0f, cfg, nowMs = 2050L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, clearedAway.phase)

        // Live glasses button turning tint OFF still pauses strictly until turned back ON.
        val buttonOff = detector.onManualFilmChanged(0f)
        assertTrue(buttonOff.tintManuallyOff)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, buttonOff.phase)

        val ignoredWhileOff = detector.onPoseSample(-45f, 0f, 0f, cfg, nowMs = 3000L)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, ignoredWhileOff.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, ignoredWhileOff.action)
    }

    @Test
    fun lookUpDefaults_andHysteresisUpdaters() {
        val cfg = VitureElectrochromicConfig()
        assertFalse(cfg.lookUpToggleEnabled)
        assertEquals(18f, cfg.lookUpAngleTriggerDeg, 0.01f)
        assertEquals(8f, cfg.lookUpRearmAngleDeg, 0.01f)
        assertEquals(450, cfg.lookUpTriggerDwellMs)
        assertEquals(SideCorner.TC, cfg.lookUpSideCorner)
        assertEquals(50, cfg.lookUpSideSizePct)
        assertFalse(cfg.lookUpMuteEnabled)

        val pulledDown = cfg.withLookUpTriggerAngle(12f)
        assertEquals(12f, pulledDown.lookUpAngleTriggerDeg, 0.01f)
        assertEquals(4f, pulledDown.lookUpRearmAngleDeg, 0.01f)

        val pushedUp = cfg.withLookUpRearmAngle(15f)
        assertEquals(15f, pushedUp.lookUpRearmAngleDeg, 0.01f)
        assertEquals(23f, pushedUp.lookUpAngleTriggerDeg, 0.01f)

        val clampedSize = cfg.copy(lookUpSideSizePct = 10).sanitized()
        assertEquals(40, clampedSize.lookUpSideSizePct)
        assertEquals(99, cfg.copy(lookUpSideSizePct = 120).sanitized().lookUpSideSizePct)
    }

    @Test
    fun lookUpLatch_staysParkedStraight_requiresRearm_andYieldsDownAway() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookAwayEnabled = true,
            lookUpToggleEnabled = true,
            lookUpAngleTriggerDeg = 18f,
            lookUpRearmAngleDeg = 8f,
            lookUpTriggerDwellMs = 450,
        )

        detector.onPoseSample(0f, 0f, 0.75f, cfg, nowMs = 0L)

        // Start looking up (+22°) -> PENDING_LOOK_UP
        val pending = detector.onPoseSample(22f, 0f, 0.75f, cfg, nowMs = 100L)
        assertEquals(LookDownPhase.PENDING_LOOK_UP, pending.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, pending.action)

        // Hold for >= 450 ms -> enters park & saves 0.75f
        val parked = detector.onPoseSample(22f, 0f, 0.75f, cfg, nowMs = 600L)
        assertTrue(parked.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, parked.phase)
        assertEquals(LookDownElectrochromicDetector.Action.EnterLookUpPark(0.75f), parked.action)

        // Staying above re-arm (+22°) must NOT immediately toggle back off
        val stillUp = detector.onPoseSample(22f, 0f, 0f, cfg, nowMs = 1500L)
        assertTrue(stillUp.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, stillUp.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, stillUp.action)

        // Returning straight ahead (0°) keeps parked mode active AND re-arms
        val straight = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 2000L)
        assertTrue(straight.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, straight.phase)

        // While parked, Look-Down & Look-Away must yield completely
        val downWhileParked = detector.onPoseSample(-42f, 50f, 0f, cfg, nowMs = 3000L)
        assertTrue(downWhileParked.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, downWhileParked.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, downWhileParked.action)

        // Second armed Look-Up exits park and restores saved voltage 0.75f
        detector.onPoseSample(22f, 0f, 0f, cfg, nowMs = 3500L)
        val exited = detector.onPoseSample(22f, 0f, 0f, cfg, nowMs = 4000L)
        assertFalse(exited.lookUpParked)
        assertEquals(LookDownPhase.NORMAL_VIEWING, exited.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 0.75f, writeFilm = true),
            exited.action,
        )
    }

    @Test
    fun lookUp_pausesOnManualTintOff_andHonorsManualTintOnWhileParked() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(autoClearEnabled = false, lookUpToggleEnabled = true)

        // Manual tint OFF pauses Look-Up completely
        val off = detector.onManualFilmChanged(0f)
        assertTrue(off.tintManuallyOff)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, off.phase)

        val ignored = detector.onPoseSample(30f, 0f, 0f, cfg, nowMs = 1000L)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, ignored.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, ignored.action)

        // Turning tint back ON resumes gesture
        detector.onManualFilmChanged(1.0f)
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 1200L)
        detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 1300L)
        val parked = detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 1800L)
        assertTrue(parked.lookUpParked)

        // Turning tint ON manually while parked exits park layout without overwriting manual tint
        val manualOn = detector.onManualFilmChanged(0.6f)
        assertFalse(manualOn.lookUpParked)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 0.6f, writeFilm = false),
            manualOn.action,
        )
    }

    @Test
    fun lookUp_disableAndResumeExitParkCleanly() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(autoClearEnabled = false, lookUpToggleEnabled = true)

        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L)
        detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 100L)
        val parked = detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 600L)
        assertTrue(parked.lookUpParked)

        val disabledExit = detector.onLookUpDisabled()
        assertFalse(disabledExit.lookUpParked)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 1.0f, writeFilm = true),
            disabledExit.action,
        )

        // Re-park and test manual one-tap Resume
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 800L)
        detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 900L)
        assertTrue(detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 1400L).lookUpParked)

        val resumed = detector.resumeFromLookUpPark()
        assertFalse(resumed.lookUpParked)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 1.0f, writeFilm = true),
            resumed.action,
        )
    }

    @Test
    fun sideModeDefaults_forLookDownAndLookAway_andClamping() {
        val cfg = VitureElectrochromicConfig()
        assertFalse(cfg.lookDownSideModeEnabled)
        assertEquals(SideCorner.TC, cfg.lookDownSideCorner)
        assertEquals(50, cfg.lookDownSideSizePct)
        assertFalse(cfg.lookAwaySideModeEnabled)
        assertEquals(SideCorner.TC, cfg.lookAwaySideCorner)
        assertEquals(50, cfg.lookAwaySideSizePct)
        assertFalse(cfg.lookUpDoubleTapEnabled)

        val clamped = cfg.copy(
            lookDownSideSizePct = 5,
            lookAwaySideSizePct = 150,
        ).sanitized()
        assertEquals(40, clamped.lookDownSideSizePct)
        assertEquals(99, clamped.lookAwaySideSizePct)
    }

    @Test
    fun lookUpDoubleTap_requiresTwoQuickGlancesToEnter_oneGlanceToExit() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = false,
            lookUpToggleEnabled = true,
            lookUpDoubleTapEnabled = true,
            lookUpAngleTriggerDeg = 18f,
            lookUpRearmAngleDeg = 8f,
            lookUpTriggerDwellMs = 450,
        )

        detector.onPoseSample(0f, 0f, 0.8f, cfg, nowMs = 0L)

        // First upward glance completes -> AWAITING_SECOND_LOOK_UP (must NOT park yet)
        detector.onPoseSample(24f, 0f, 0.8f, cfg, nowMs = 100L)
        val firstDone = detector.onPoseSample(24f, 0f, 0.8f, cfg, nowMs = 600L)
        assertFalse(firstDone.lookUpParked)
        assertEquals(LookDownPhase.AWAITING_SECOND_LOOK_UP, firstDone.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, firstDone.action)

        // Holding up without dipping below re-arm must NOT count as a second glance
        val stillUp = detector.onPoseSample(24f, 0f, 0.8f, cfg, nowMs = 1000L)
        assertFalse(stillUp.lookUpParked)
        assertEquals(LookDownPhase.AWAITING_SECOND_LOOK_UP, stillUp.phase)

        // Dip back level to re-arm inside window
        val rearmed = detector.onPoseSample(0f, 0f, 0.8f, cfg, nowMs = 1200L)
        assertFalse(rearmed.lookUpParked)
        assertEquals(LookDownPhase.AWAITING_SECOND_LOOK_UP, rearmed.phase)

        // Second quick glance starts within window and confirms in <= 300ms
        detector.onPoseSample(24f, 0f, 0.8f, cfg, nowMs = 1400L)
        val parked = detector.onPoseSample(24f, 0f, 0.8f, cfg, nowMs = 1750L)
        assertTrue(parked.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, parked.phase)
        assertEquals(LookDownElectrochromicDetector.Action.EnterLookUpPark(0.8f), parked.action)

        // Exit requires only a SINGLE look-up even when double-tap is enabled
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 2000L)
        detector.onPoseSample(24f, 0f, 0f, cfg, nowMs = 2100L)
        val exited = detector.onPoseSample(24f, 0f, 0f, cfg, nowMs = 2600L)
        assertFalse(exited.lookUpParked)
        assertEquals(LookDownPhase.NORMAL_VIEWING, exited.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 0.8f, writeFilm = true),
            exited.action,
        )
    }

    @Test
    fun lookUpDoubleTap_windowExpiresAndClearsOnSettingToggleOrTintOff() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = false,
            lookUpToggleEnabled = true,
            lookUpDoubleTapEnabled = true,
            lookUpTriggerDwellMs = 450,
        )

        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L)
        detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 100L)
        assertEquals(
            LookDownPhase.AWAITING_SECOND_LOOK_UP,
            detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 600L).phase,
        )

        // Return level and let window expire (> 1800ms after 600ms)
        val expired = detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 2600L)
        assertFalse(expired.lookUpParked)
        assertEquals(LookDownPhase.NORMAL_VIEWING, expired.phase)

        // Re-arm window, then verify toggling double-tap clears pending phase cleanly
        detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 2700L)
        assertEquals(
            LookDownPhase.AWAITING_SECOND_LOOK_UP,
            detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 3200L).phase,
        )
        val settingChanged = detector.onLookUpDoubleTapSettingChanged()
        assertEquals(LookDownPhase.NORMAL_VIEWING, settingChanged.phase)

        // Manual tint-off also clears pending double-tap window and enters PAUSED_TINT_OFF
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 3300L)
        detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 3400L)
        assertEquals(
            LookDownPhase.AWAITING_SECOND_LOOK_UP,
            detector.onPoseSample(25f, 0f, 1.0f, cfg, nowMs = 3900L).phase,
        )
        val tintOff = detector.onManualFilmChanged(0f)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, tintOff.phase)
    }

    @Test
    fun fourFingerTap_defaultsOn_andManualParkWorksWithTintOnOrOff() {
        val cfg = VitureElectrochromicConfig()
        assertTrue(cfg.lookUpFourFingerTapEnabled)

        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val entered = detector.enterLookUpParkManually(currentFilmVoltage = 0.75f)
        assertTrue(entered.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, entered.phase)
        assertEquals(LookDownElectrochromicDetector.Action.EnterLookUpPark(0.75f), entered.action)

        val exited = detector.resumeFromLookUpPark()
        assertFalse(exited.lookUpParked)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 0.75f, writeFilm = true),
            exited.action,
        )

        // When tint is manually off, manual 4-finger park still enters parked state without writing tint on exit.
        detector.onManualFilmChanged(0f)
        val enteredTintOff = detector.enterLookUpParkManually(currentFilmVoltage = 0f)
        assertTrue(enteredTintOff.lookUpParked)
        assertEquals(LookDownPhase.PARKED_LOOK_UP, enteredTintOff.phase)
        assertEquals(LookDownElectrochromicDetector.Action.EnterLookUpPark(0f), enteredTintOff.action)

        val exitedTintOff = detector.resumeFromLookUpPark()
        assertFalse(exitedTintOff.lookUpParked)
        assertEquals(LookDownPhase.PAUSED_TINT_OFF, exitedTintOff.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(targetVoltage = 0f, writeFilm = false),
            exitedTintOff.action,
        )
    }

    @Test
    fun normalizeRoll_gen1Gen2AndCarina_rightPositiveLeftNegative() {
        // Gen1/2 NWU: right ear down around +X = positive roll
        val rightGen2 = floatArrayOf(22f, 0f, 0f, 1f, 0f, 0f, 0f)
        assertEquals(22f, LookDownElectrochromicDetector.normalizeRollDeg(rightGen2, VitureModels.DEVICE_TYPE_GEN2), 0.01f)
        val leftGen1 = floatArrayOf(-18f, 0f, 0f, 1f, 0f, 0f, 0f)
        assertEquals(-18f, LookDownElectrochromicDetector.normalizeRollDeg(leftGen1, VitureModels.DEVICE_TYPE_GEN1), 0.01f)

        // Carina OpenGL Y-up: right-shoulder tilt of +25° is rotation around +Z by -25°
        val rollRad = Math.toRadians(-25.0)
        val rightCarina = floatArrayOf(
            0f, 0f, 0f,
            cos(rollRad / 2.0).toFloat(), 0f, 0f, sin(rollRad / 2.0).toFloat(),
        )
        assertEquals(25f, LookDownElectrochromicDetector.normalizeRollDeg(rightCarina, VitureModels.DEVICE_TYPE_CARINA), 0.1f)

        // Left-shoulder tilt of -20° is rotation around +Z by +20°
        val leftRad = Math.toRadians(20.0)
        val leftCarina = floatArrayOf(
            0f, 0f, 0f,
            cos(leftRad / 2.0).toFloat(), 0f, 0f, sin(leftRad / 2.0).toFloat(),
        )
        assertEquals(-20f, LookDownElectrochromicDetector.normalizeRollDeg(leftCarina, VitureModels.DEVICE_TYPE_CARINA), 0.1f)

        // Combined yaw * pitch * roll quaternion preserves exact roll angle
        val qYaw = quatAxisAngle(0.0, 1.0, 0.0, Math.toRadians(-40.0))
        val qPitch = quatAxisAngle(1.0, 0.0, 0.0, Math.toRadians(15.0))
        val qRoll = quatAxisAngle(0.0, 0.0, 1.0, Math.toRadians(-28.0))
        val qCombined = quatMul(quatMul(qYaw, qPitch), qRoll)
        val combinedPose = floatArrayOf(0f, 0f, 0f, qCombined[0], qCombined[1], qCombined[2], qCombined[3])
        assertEquals(28f, LookDownElectrochromicDetector.normalizeRollDeg(combinedPose, VitureModels.DEVICE_TYPE_CARINA), 0.15f)
    }

    @Test
    fun rightTiltDefaults_andHysteresisUpdaters() {
        val cfg = VitureElectrochromicConfig()
        assertFalse(cfg.rightTiltToggleEnabled)
        assertEquals(18f, cfg.rightTiltAngleTriggerDeg, 0.01f)
        assertEquals(8f, cfg.rightTiltRearmAngleDeg, 0.01f)
        assertEquals(450, cfg.rightTiltTriggerDwellMs)
        assertEquals(SideCorner.TC, cfg.rightTiltSideCorner)
        assertEquals(50, cfg.rightTiltSideSizePct)
        assertFalse(cfg.rightTiltMuteEnabled)
        assertFalse(cfg.rightTiltDoubleTapEnabled)
        assertTrue(cfg.rightTiltFourFingerTapEnabled)
        assertEquals(0f, cfg.baselineRollOffsetDeg, 0.01f)

        val pulledDown = cfg.withRightTiltTriggerAngle(12f)
        assertEquals(12f, pulledDown.rightTiltAngleTriggerDeg, 0.01f)
        assertEquals(4f, pulledDown.rightTiltRearmAngleDeg, 0.01f)

        val pushedUp = cfg.withRightTiltRearmAngle(15f)
        assertEquals(15f, pushedUp.rightTiltRearmAngleDeg, 0.01f)
        assertEquals(23f, pushedUp.rightTiltAngleTriggerDeg, 0.01f)

        val clamped = cfg.copy(
            rightTiltSideSizePct = 15,
            baselineRollOffsetDeg = 60f,
        ).sanitized()
        assertEquals(40, clamped.rightTiltSideSizePct)
        assertEquals(30f, clamped.baselineRollOffsetDeg, 0.01f)
        assertEquals(99, cfg.copy(rightTiltSideSizePct = 150).sanitized().rightTiltSideSizePct)
    }

    @Test
    fun rightTiltLatch_staysParked_ignoresLookUp_andExitsOnSingleRightTilt() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookAwayEnabled = true,
            lookUpToggleEnabled = true,
            rightTiltToggleEnabled = true,
            rightTiltAngleTriggerDeg = 18f,
            rightTiltRearmAngleDeg = 8f,
            rightTiltTriggerDwellMs = 450,
        )

        detector.onPoseSample(0f, 0f, 0.75f, cfg, nowMs = 0L, rawRollDeg = 0f)

        // Start tilting right toward shoulder (+24°) -> PENDING_RIGHT_TILT
        val pending = detector.onPoseSample(0f, 0f, 0.75f, cfg, nowMs = 100L, rawRollDeg = 24f)
        assertEquals(LookDownPhase.PENDING_RIGHT_TILT, pending.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, pending.action)

        // Hold >= 450ms -> enters PARKED_RIGHT_TILT
        val parked = detector.onPoseSample(0f, 0f, 0.75f, cfg, nowMs = 600L, rawRollDeg = 24f)
        assertTrue(parked.lookUpParked)
        assertEquals(ParkSource.RIGHT_TILT, parked.parkSource)
        assertEquals(LookDownPhase.PARKED_RIGHT_TILT, parked.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.EnterLookUpPark(0.75f, ParkSource.RIGHT_TILT),
            parked.action,
        )

        // Staying tilted must NOT immediately toggle off
        val stillTilted = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1500L, rawRollDeg = 24f)
        assertEquals(ParkSource.RIGHT_TILT, stillTilted.parkSource)
        assertEquals(LookDownPhase.PARKED_RIGHT_TILT, stillTilted.phase)

        // Returning level keeps Right-Tilt park active and re-arms
        val level = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1800L, rawRollDeg = 0f)
        assertEquals(ParkSource.RIGHT_TILT, level.parkSource)
        assertEquals(LookDownPhase.PARKED_RIGHT_TILT, level.phase)

        // Reclining / looking UP must NOT accidentally exit Right-Tilt park, and down/away yield too
        val lookUpWhileParked = detector.onPoseSample(30f, 0f, 0f, cfg, nowMs = 2000L, rawRollDeg = 0f)
        assertEquals(ParkSource.RIGHT_TILT, lookUpWhileParked.parkSource)
        assertEquals(LookDownPhase.PARKED_RIGHT_TILT, lookUpWhileParked.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, lookUpWhileParked.action)
        val lookUpHeld = detector.onPoseSample(30f, 0f, 0f, cfg, nowMs = 2800L, rawRollDeg = 0f)
        assertEquals(ParkSource.RIGHT_TILT, lookUpHeld.parkSource)

        val downAwayWhileParked = detector.onPoseSample(-42f, 50f, 0f, cfg, nowMs = 3000L, rawRollDeg = 0f)
        assertEquals(ParkSource.RIGHT_TILT, downAwayWhileParked.parkSource)
        assertEquals(LookDownElectrochromicDetector.Action.None, downAwayWhileParked.action)

        // Tilting right again exits park and restores saved voltage 0.75f
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 3400L, rawRollDeg = 24f)
        val exited = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 3900L, rawRollDeg = 24f)
        assertFalse(exited.lookUpParked)
        assertEquals(ParkSource.NONE, exited.parkSource)
        assertEquals(LookDownPhase.NORMAL_VIEWING, exited.phase)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(0.75f, writeFilm = true, source = ParkSource.RIGHT_TILT),
            exited.action,
        )
    }

    @Test
    fun rightTiltDoubleTap_requiresTwoQuickTiltsToEnter_oneTiltToExit() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = false,
            rightTiltToggleEnabled = true,
            rightTiltDoubleTapEnabled = true,
            rightTiltTriggerDwellMs = 450,
        )

        detector.onPoseSample(0f, 0f, 0.85f, cfg, nowMs = 0L, rawRollDeg = 0f)

        // First right tilt arms confirmation window instead of parking immediately
        detector.onPoseSample(0f, 0f, 0.85f, cfg, nowMs = 100L, rawRollDeg = 25f)
        val firstDone = detector.onPoseSample(0f, 0f, 0.85f, cfg, nowMs = 600L, rawRollDeg = 25f)
        assertFalse(firstDone.lookUpParked)
        assertEquals(LookDownPhase.AWAITING_SECOND_RIGHT_TILT, firstDone.phase)

        // Dip level to re-arm inside window
        detector.onPoseSample(0f, 0f, 0.85f, cfg, nowMs = 1000L, rawRollDeg = 0f)

        // Second quick right tilt confirms in <= 300ms
        detector.onPoseSample(0f, 0f, 0.85f, cfg, nowMs = 1200L, rawRollDeg = 25f)
        val parked = detector.onPoseSample(0f, 0f, 0.85f, cfg, nowMs = 1550L, rawRollDeg = 25f)
        assertTrue(parked.lookUpParked)
        assertEquals(ParkSource.RIGHT_TILT, parked.parkSource)
        assertEquals(LookDownPhase.PARKED_RIGHT_TILT, parked.phase)

        // Single right tilt exits park even when double-tap is enabled
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1900L, rawRollDeg = 0f)
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 2000L, rawRollDeg = 25f)
        val exited = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 2500L, rawRollDeg = 25f)
        assertFalse(exited.lookUpParked)
        assertEquals(ParkSource.NONE, exited.parkSource)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(0.85f, writeFilm = true, source = ParkSource.RIGHT_TILT),
            exited.action,
        )
    }

    @Test
    fun rightTilt_disableExitsOwnPark_leavesLookUpPark_andResumeWorks() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = false,
            lookUpToggleEnabled = true,
            rightTiltToggleEnabled = true,
        )

        // Park via Right-Tilt
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L, rawRollDeg = 0f)
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 100L, rawRollDeg = 24f)
        assertEquals(
            ParkSource.RIGHT_TILT,
            detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 600L, rawRollDeg = 24f).parkSource,
        )

        // Disabling Look-Up must NOT exit Right-Tilt park
        val lookUpOff = detector.onLookUpDisabled()
        assertEquals(ParkSource.RIGHT_TILT, lookUpOff.parkSource)
        assertEquals(LookDownElectrochromicDetector.Action.None, lookUpOff.action)

        // Disabling Right-Tilt exits Right-Tilt park and restores tint
        val rightTiltOff = detector.onRightTiltDisabled()
        assertEquals(ParkSource.NONE, rightTiltOff.parkSource)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(1.0f, writeFilm = true, source = ParkSource.RIGHT_TILT),
            rightTiltOff.action,
        )

        // Re-park via Right-Tilt and exit via manual resume (4-finger tap / Resume button path)
        detector.onPoseSample(0f, 0f, 0.9f, cfg, nowMs = 800L, rawRollDeg = 0f)
        detector.onPoseSample(0f, 0f, 0.9f, cfg, nowMs = 900L, rawRollDeg = 24f)
        assertEquals(
            ParkSource.RIGHT_TILT,
            detector.onPoseSample(0f, 0f, 0.9f, cfg, nowMs = 1400L, rawRollDeg = 24f).parkSource,
        )
        val resumed = detector.resumeFromLookUpPark()
        assertFalse(resumed.lookUpParked)
        assertEquals(ParkSource.NONE, resumed.parkSource)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(0.9f, writeFilm = true, source = ParkSource.RIGHT_TILT),
            resumed.action,
        )
    }

    @Test
    fun recalibrationConfigDefaults_volumeChordAndWearAutoAreOn() {
        val cfg = VitureElectrochromicConfig()
        assertTrue(cfg.volumeChordRecalibrateEnabled)
        assertTrue(cfg.wearAutoRecalibrateEnabled)
    }

    @Test
    fun volumeChordDetector_triggersInEitherOrder_ignoresSingleAndRepeats() {
        val chord = VolumeChordDetector(chordWindowMs = 250L)

        // Single volume-up press passes straight through
        assertEquals(
            VolumeChordDetector.Result.PASS_THROUGH,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_DOWN, 1000L),
        )
        assertEquals(
            VolumeChordDetector.Result.PASS_THROUGH,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_UP, 1120L),
        )

        // Up then Down within 250ms triggers once, suppresses repeats and releases
        assertEquals(
            VolumeChordDetector.Result.PASS_THROUGH,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_DOWN, 2000L),
        )
        assertEquals(
            VolumeChordDetector.Result.TRIGGERED,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_DOWN, VolumeChordDetector.ACTION_DOWN, 2100L),
        )
        assertEquals(
            VolumeChordDetector.Result.CONSUMED,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_DOWN, 2400L, repeatCount = 1),
        )
        assertEquals(
            VolumeChordDetector.Result.CONSUMED,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_DOWN, VolumeChordDetector.ACTION_DOWN, 2450L, repeatCount = 1),
        )
        assertEquals(
            VolumeChordDetector.Result.CONSUMED,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_UP, 2500L),
        )
        assertEquals(
            VolumeChordDetector.Result.CONSUMED,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_DOWN, VolumeChordDetector.ACTION_UP, 2520L),
        )

        // Down then Up within 250ms also triggers once
        assertEquals(
            VolumeChordDetector.Result.PASS_THROUGH,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_DOWN, VolumeChordDetector.ACTION_DOWN, 3000L),
        )
        assertEquals(
            VolumeChordDetector.Result.TRIGGERED,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_DOWN, 3250L),
        )
        chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_DOWN, VolumeChordDetector.ACTION_UP, 3300L)
        chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_UP, 3310L)

        // Second press outside 250ms window does NOT trigger
        assertEquals(
            VolumeChordDetector.Result.PASS_THROUGH,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_UP, VolumeChordDetector.ACTION_DOWN, 4000L),
        )
        assertEquals(
            VolumeChordDetector.Result.PASS_THROUGH,
            chord.onKeyEvent(VolumeChordDetector.KEYCODE_VOLUME_DOWN, VolumeChordDetector.ACTION_DOWN, 4300L),
        )
    }

    @Test
    fun wearStatusTracker_onlySchedulesOnZeroToOne_andCancelsOnRemove() {
        val tracker = WearStatusTracker()

        // Initial unknown -> worn must NOT falsely trigger on connect
        assertEquals(WearStatusTracker.Decision.NONE, tracker.onWearStatus(WearStatusTracker.STATUS_WORN))
        // Duplicate worn -> worn ignored
        assertEquals(WearStatusTracker.Decision.NONE, tracker.onWearStatus(WearStatusTracker.STATUS_WORN))
        // Worn -> not worn cancels any pending settle timer
        assertEquals(WearStatusTracker.Decision.CANCEL_PENDING, tracker.onWearStatus(WearStatusTracker.STATUS_NOT_WORN))
        // Duplicate not worn ignored
        assertEquals(WearStatusTracker.Decision.NONE, tracker.onWearStatus(WearStatusTracker.STATUS_NOT_WORN))
        // Not worn -> worn schedules recalibration
        assertEquals(WearStatusTracker.Decision.SCHEDULE_RECALIBRATE, tracker.onWearStatus(WearStatusTracker.STATUS_WORN))
        // Invalid status ignored
        assertEquals(WearStatusTracker.Decision.NONE, tracker.onWearStatus(WearStatusTracker.STATUS_UNKNOWN))
        assertEquals(WearStatusTracker.STATUS_WORN, tracker.currentStatus)
    }

    @Test
    fun resetToNormalForCalibration_clearsAllModes_zerosYaw_andRestoresTargetTint() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookAwayEnabled = true,
            lookUpToggleEnabled = true,
            rightTiltToggleEnabled = true,
        )

        // 1) From LOOK_DOWN clear
        detector.onPoseSample(0f, 15f, 0.625f, cfg, nowMs = 0L, rawRollDeg = 5f)
        detector.onPoseSample(-40f, 15f, 0.625f, cfg, nowMs = 100L, rawRollDeg = 5f)
        val cleared = detector.onPoseSample(-40f, 15f, 0.625f, cfg, nowMs = 700L, rawRollDeg = 5f)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, cleared.phase)

        val fromDown = detector.resetToNormalForCalibration(targetTintVoltage = 0.625f)
        assertEquals(LookDownPhase.NORMAL_VIEWING, fromDown.phase)
        assertEquals(ClearTrigger.NONE, fromDown.clearTrigger)
        assertFalse(fromDown.tintManuallyOff)
        assertFalse(fromDown.lookUpParked)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.625f), fromDown.action)

        // 2) From RIGHT_TILT park with drifted yaw
        detector.onPoseSample(0f, 40f, 0.8f, cfg, nowMs = 900L, rawRollDeg = 0f)
        detector.onPoseSample(0f, 40f, 0.8f, cfg, nowMs = 1000L, rawRollDeg = 25f)
        assertEquals(
            ParkSource.RIGHT_TILT,
            detector.onPoseSample(0f, 40f, 0.8f, cfg, nowMs = 1500L, rawRollDeg = 25f).parkSource,
        )
        val fromTilt = detector.resetToNormalForCalibration(targetTintVoltage = 1.0f)
        assertEquals(LookDownPhase.NORMAL_VIEWING, fromTilt.phase)
        assertEquals(ParkSource.NONE, fromTilt.parkSource)
        assertEquals(0f, fromTilt.relativeYawDeg ?: -1f, 0.01f)
        assertEquals(40f, fromTilt.yawCenterOffsetDeg ?: -1f, 0.01f)
        assertEquals(
            LookDownElectrochromicDetector.Action.ExitLookUpPark(1.0f, writeFilm = true, source = ParkSource.RIGHT_TILT),
            fromTilt.action,
        )

        // 3) From PAUSED_TINT_OFF clears manual-off lock and restores target tint
        detector.onManualFilmChanged(0f)
        assertTrue(detector.isTintManuallyOff)
        val fromManualOff = detector.resetToNormalForCalibration(targetTintVoltage = 0.75f)
        assertFalse(fromManualOff.tintManuallyOff)
        assertEquals(LookDownPhase.NORMAL_VIEWING, fromManualOff.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.75f), fromManualOff.action)
    }

    @Test
    fun lookAwayLeftRightSideMode_defaultsAndClamping() {
        val cfg = VitureElectrochromicConfig()
        assertFalse(cfg.lookAwaySeparateLeftRightSideMode)
        assertEquals(SideCorner.TL, cfg.lookAwayLeftSideCorner)
        assertEquals(50, cfg.lookAwayLeftSideSizePct)
        assertEquals(SideCorner.TR, cfg.lookAwayRightSideCorner)
        assertEquals(50, cfg.lookAwayRightSideSizePct)

        val clamped = cfg.copy(
            lookAwayLeftSideSizePct = 10,
            lookAwayRightSideSizePct = 150,
        ).sanitized()
        assertEquals(40, clamped.lookAwayLeftSideSizePct)
        assertEquals(99, clamped.lookAwayRightSideSizePct)
    }

    @Test
    fun lookAwayDirection_tracksLeftRight_switchesWhileCleared_andResolvesSeparateTargets() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = false,
            lookAwayEnabled = true,
            lookAwayAngleDeg = 35f,
            lookAwayRestoreAngleDeg = 18f,
            lookAwayDwellMs = 500,
            lookAwayRestoreDwellMs = 350,
            lookAwaySideModeEnabled = true,
            lookAwaySideCorner = SideCorner.TC,
            lookAwaySideSizePct = 50,
            lookAwaySeparateLeftRightSideMode = true,
            lookAwayLeftSideCorner = SideCorner.BL,
            lookAwayLeftSideSizePct = 45,
            lookAwayRightSideCorner = SideCorner.TR,
            lookAwayRightSideSizePct = 70,
        )

        // Seed center at 0°
        detector.onPoseSample(0f, 0f, 1.0f, cfg, nowMs = 0L)

        // Turn LEFT (-40°) and hold >= 500ms -> CLEARED_LOOKING_AWAY with LEFT direction
        detector.onPoseSample(0f, -40f, 1.0f, cfg, nowMs = 100L)
        val leftClear = detector.onPoseSample(0f, -40f, 1.0f, cfg, nowMs = 650L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_AWAY, leftClear.phase)
        assertEquals(LookAwayDirection.LEFT, leftClear.lookAwayDirection)
        assertEquals(
            LookDownElectrochromicDetector.Action.ClearFilm(1.0f, ClearTrigger.LOOK_AWAY, LookAwayDirection.LEFT),
            leftClear.action,
        )
        assertEquals(
            SideCorner.BL to 45,
            VitureGlassesController.resolveClearDockTarget(leftClear.clearTrigger, leftClear.lookAwayDirection, cfg),
        )

        // Swing across to RIGHT (+42°) while still cleared -> direction updates to RIGHT
        val rightWhileCleared = detector.onPoseSample(0f, 42f, 0f, cfg, nowMs = 900L)
        assertEquals(LookAwayDirection.RIGHT, rightWhileCleared.lookAwayDirection)
        assertEquals(
            SideCorner.TR to 70,
            VitureGlassesController.resolveClearDockTarget(
                rightWhileCleared.clearTrigger,
                rightWhileCleared.lookAwayDirection,
                cfg,
            ),
        )

        // When separate left/right mode is OFF, both directions use shared TC @ 50%
        val sharedCfg = cfg.copy(lookAwaySeparateLeftRightSideMode = false)
        assertEquals(
            SideCorner.TC to 50,
            VitureGlassesController.resolveClearDockTarget(ClearTrigger.LOOK_AWAY, LookAwayDirection.LEFT, sharedCfg),
        )
        assertEquals(
            SideCorner.TC to 50,
            VitureGlassesController.resolveClearDockTarget(ClearTrigger.LOOK_AWAY, LookAwayDirection.RIGHT, sharedCfg),
        )

        // Entering hysteresis band (e.g. +25°) keeps RIGHT direction until restore completes
        val inBand = detector.onPoseSample(0f, 25f, 0f, cfg, nowMs = 1100L)
        assertEquals(LookAwayDirection.RIGHT, inBand.lookAwayDirection)

        // Return to center and hold restore dwell -> direction resets to NONE
        detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1300L)
        val restored = detector.onPoseSample(0f, 0f, 0f, cfg, nowMs = 1700L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, restored.phase)
        assertEquals(LookAwayDirection.NONE, restored.lookAwayDirection)
    }

    @Test
    fun steadyAutoCenter_defaultsAndClamping() {
        val cfg = VitureElectrochromicConfig()
        assertFalse(cfg.steadyAutoCenterEnabled)
        assertFalse(cfg.steadyAutoCenterIncludePitchRoll)
        assertEquals(25, cfg.steadyAutoCenterHoldSec)

        assertEquals(10, cfg.copy(steadyAutoCenterHoldSec = 2).sanitized().steadyAutoCenterHoldSec)
        assertEquals(45, cfg.copy(steadyAutoCenterHoldSec = 99).sanitized().steadyAutoCenterHoldSec)
    }

    @Test
    fun steadyAutoCenter_yawOnly_nudgesSilentlyAfter25s_resetsOnMovementAndCleared() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookAwayEnabled = true,
            steadyAutoCenterEnabled = true,
            steadyAutoCenterIncludePitchRoll = false,
            steadyAutoCenterHoldSec = 25,
        )

        // Start centered at (pitch=0, yaw=0, roll=0)
        detector.onPoseSample(0f, 0f, 0.8f, cfg, nowMs = 0L, rawRollDeg = 0f)

        // Shift slightly to yaw=18°, pitch=-8° (still inside NORMAL_VIEWING)
        val anchor = detector.onPoseSample(-8f, 18f, 0.8f, cfg, nowMs = 1_000L, rawRollDeg = 5f)
        assertEquals(0f, anchor.steadyAutoCenterProgress, 0.01f)

        // Halfway through (13.5s) -> progress ~0.5, yaw NOT recentered yet
        val half = detector.onPoseSample(-8f, 19f, 0.8f, cfg, nowMs = 13_500L, rawRollDeg = 5f)
        assertEquals(0.5f, half.steadyAutoCenterProgress, 0.02f)
        assertEquals(0f, half.yawCenterOffsetDeg ?: -1f, 0.01f)

        // Head turns > ±4° (to 25°) -> stillness timer resets to 0
        val moved = detector.onPoseSample(-8f, 25f, 0.8f, cfg, nowMs = 14_000L, rawRollDeg = 5f)
        assertEquals(0f, moved.steadyAutoCenterProgress, 0.01f)

        // Hold steady at 25° for 25s (pitch=-8°, roll=5°) -> ONLY yaw recenters silently, action == None
        val almostDone = detector.onPoseSample(-8f, 25f, 0.8f, cfg, nowMs = 38_000L, rawRollDeg = 5f)
        assertEquals(24f / 25f, almostDone.steadyAutoCenterProgress, 0.02f)
        val applied = detector.onPoseSample(-8f, 25f, 0.8f, cfg, nowMs = 39_000L, rawRollDeg = 5f)
        assertEquals(LookDownElectrochromicDetector.Action.None, applied.action)
        assertEquals(25f, applied.yawCenterOffsetDeg ?: -1f, 0.01f)
        assertEquals(0f, applied.relativeYawDeg ?: -1f, 0.01f)
        // Yaw-only mode leaves pitch & roll relative to saved 0° baseline
        assertEquals(-8f, applied.relativeElevationDeg ?: 0f, 0.01f)
        assertEquals(5f, applied.relativeRollDeg ?: 0f, 0.01f)
        assertEquals(0f, applied.steadyAutoCenterProgress, 0.01f)

        // Never advances while cleared (Look-Down)
        detector.onPoseSample(-40f, 25f, 0.8f, cfg, nowMs = 40_000L, rawRollDeg = 5f)
        detector.onPoseSample(-40f, 25f, 0.8f, cfg, nowMs = 40_700L, rawRollDeg = 5f)
        val whileCleared = detector.onPoseSample(-40f, 25f, 0f, cfg, nowMs = 70_000L, rawRollDeg = 5f)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, whileCleared.phase)
        assertEquals(0f, whileCleared.steadyAutoCenterProgress, 0.01f)
    }

    @Test
    fun steadyAutoCenter_withPitchRoll_capsSessionShiftAt20Deg_andClearsOnDisable() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookDownAngleDeg = -35f,
            lookAwayEnabled = false,
            steadyAutoCenterEnabled = true,
            steadyAutoCenterIncludePitchRoll = true,
            steadyAutoCenterHoldSec = 10,
            baselinePitchOffsetDeg = 0f,
            baselineRollOffsetDeg = 0f,
        )

        // Hold slightly reclined posture: pitch = -28°, roll = +12° (saved baseline = 0°)
        detector.onPoseSample(-28f, 10f, 1.0f, cfg, nowMs = 0L, rawRollDeg = 12f)
        val applied = detector.onPoseSample(-28f, 10f, 1.0f, cfg, nowMs = 10_000L, rawRollDeg = 12f)
        assertEquals(LookDownElectrochromicDetector.Action.None, applied.action)
        // Session pitch shift is capped at -20° (so -28° reads as -8° relative to session baseline -20°)
        assertEquals(-8f, applied.relativeElevationDeg ?: 0f, 0.01f)
        // Roll +12° is within ±20° cap, so relative roll becomes 0°
        assertEquals(0f, applied.relativeRollDeg ?: -1f, 0.01f)
        assertEquals(10f, applied.yawCenterOffsetDeg ?: -1f, 0.01f)

        // Turning off pitch/roll adaptation restores saved 0° baseline immediately on next sample
        detector.onSteadyAutoCenterConfigChanged(enabled = true, includePitchRoll = false)
        val reverted = detector.onPoseSample(-28f, 10f, 1.0f, cfg.copy(steadyAutoCenterIncludePitchRoll = false), nowMs = 11_000L, rawRollDeg = 12f)
        assertEquals(-28f, reverted.relativeElevationDeg ?: 0f, 0.01f)
        assertEquals(12f, reverted.relativeRollDeg ?: 0f, 0.01f)
    }

    private fun quatAxisAngle(ax: Double, ay: Double, az: Double, angleRad: Double): FloatArray {
        val half = angleRad / 2.0
        val s = sin(half)
        return floatArrayOf(cos(half).toFloat(), (ax * s).toFloat(), (ay * s).toFloat(), (az * s).toFloat())
    }

    private fun quatMul(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
        a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
        a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
        a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
    )
}
