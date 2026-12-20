package com.portalpad.app

import com.portalpad.app.viture.LookDownElectrochromicDetector
import com.portalpad.app.viture.LookDownPhase
import com.portalpad.app.viture.VitureElectrochromicConfig
import com.portalpad.app.viture.VitureModels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class VitureElectrochromicTest {

    @Test
    fun normalizeElevation_gen1Gen2_negatesNwuPitch() {
        // NWU pitch +30 deg means looking DOWN 30 deg -> normalized elevation = -30 deg
        val downPose = floatArrayOf(0f, 30f, 15f, 1f, 0f, 0f, 0f)
        assertEquals(-30f, LookDownElectrochromicDetector.normalizeElevationDeg(downPose, VitureModels.DEVICE_TYPE_GEN2), 0.01f)

        // NWU pitch -12 deg means looking UP 12 deg -> normalized elevation = +12 deg
        val upPose = floatArrayOf(0f, -12f, 0f, 1f, 0f, 0f, 0f)
        assertEquals(12f, LookDownElectrochromicDetector.normalizeElevationDeg(upPose, VitureModels.DEVICE_TYPE_GEN1), 0.01f)
    }

    @Test
    fun normalizeElevation_carinaQuaternion_matchesOpenGlYUp() {
        // Pitch DOWN by 35 deg around +X in OpenGL Y-up frame.
        val pitchRad = Math.toRadians(-35.0)
        val qw = cos(pitchRad / 2.0).toFloat()
        val qx = sin(pitchRad / 2.0).toFloat()
        val pose = floatArrayOf(0f, 0f, 0f, qw, qx, 0f, 0f)
        assertEquals(-35f, LookDownElectrochromicDetector.normalizeElevationDeg(pose, VitureModels.DEVICE_TYPE_CARINA), 0.1f)
    }

    @Test
    fun config_enforcesMinimumHysteresisGap() {
        val base = VitureElectrochromicConfig(
            lookDownAngleDeg = -24f,
            lookUpAngleDeg = -12f,
        )
        val raisedDown = base.withLookDownAngle(-14f)
        assertEquals(-14f, raisedDown.lookDownAngleDeg, 0.01f)
        assertEquals(-6f, raisedDown.lookUpAngleDeg, 0.01f)

        val loweredUp = base.withLookUpAngle(-20f)
        assertEquals(-20f, loweredUp.lookUpAngleDeg, 0.01f)
        assertEquals(-28f, loweredUp.lookDownAngleDeg, 0.01f)
    }

    @Test
    fun quickGlanceDown_doesNotClearFilm() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookDownAngleDeg = -24f,
            lookUpAngleDeg = -12f,
            lookDownDwellMs = 550,
            lookUpDwellMs = 350,
        )

        detector.onElevationSample(0f, 1.0f, cfg, nowMs = 0L)
        val enter = detector.onElevationSample(-30f, 1.0f, cfg, nowMs = 100L)
        assertEquals(LookDownPhase.PENDING_CLEAR, enter.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, enter.action)

        // Hold only 400ms (< 550ms dwell), then glance back up.
        val mid = detector.onElevationSample(-30f, 1.0f, cfg, nowMs = 500L)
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
        val cfg = VitureElectrochromicConfig(
            autoClearEnabled = true,
            lookDownAngleDeg = -24f,
            lookUpAngleDeg = -12f,
            lookDownDwellMs = 550,
            lookUpDwellMs = 350,
        )

        // Beast-style multi-level tint at 5/8 = 0.625f
        val initialTint = 0.625f
        detector.onElevationSample(-2f, initialTint, cfg, nowMs = 0L)
        detector.onElevationSample(-32f, initialTint, cfg, nowMs = 100L)

        val cleared = detector.onElevationSample(-32f, initialTint, cfg, nowMs = 660L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, cleared.phase)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(initialTint), cleared.action)
        assertEquals(initialTint, cleared.savedVoltageBeforeClear ?: -1f, 0.001f)

        // Still inside hysteresis hold band (-18 deg between -24 and -12): must STAY cleared.
        val holdBand = detector.onElevationSample(-18f, 0f, cfg, nowMs = 1200L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, holdBand.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, holdBand.action)

        // Look back up above -12 deg and hold for >= 350ms -> restore exact 0.625f!
        val pendingRestore = detector.onElevationSample(-4f, 0f, cfg, nowMs = 1500L)
        assertEquals(LookDownPhase.PENDING_RESTORE, pendingRestore.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, pendingRestore.action)

        val restored = detector.onElevationSample(-2f, 0f, cfg, nowMs = 1860L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, restored.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(initialTint), restored.action)
        assertNull(restored.savedVoltageBeforeClear)
    }

    @Test
    fun alreadyClearFilm_doesNotAutoEnableTintOnLookUp() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookDownDwellMs = 300, lookUpDwellMs = 200)

        detector.onElevationSample(0f, 0f, cfg, nowMs = 0L)
        detector.onElevationSample(-35f, 0f, cfg, nowMs = 100L)
        val down = detector.onElevationSample(-35f, 0f, cfg, nowMs = 450L)
        assertEquals(LookDownPhase.CLEARED_LOOKING_DOWN, down.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, down.action)
        assertNull(down.savedVoltageBeforeClear)

        detector.onElevationSample(0f, 0f, cfg, nowMs = 600L)
        val up = detector.onElevationSample(0f, 0f, cfg, nowMs = 900L)
        assertEquals(LookDownPhase.NORMAL_VIEWING, up.phase)
        assertEquals(LookDownElectrochromicDetector.Action.None, up.action)
    }

    @Test
    fun baselineCalibration_shiftsThresholdsAroundReclinedPosture() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        // User is reclined looking UP by +15 deg as their "straight ahead" baseline.
        val cfg = VitureElectrochromicConfig(
            lookDownAngleDeg = -24f,
            lookUpAngleDeg = -12f,
            lookDownDwellMs = 400,
            lookUpDwellMs = 250,
            baselinePitchOffsetDeg = 15f,
        )

        // Raw elevation -10 deg is -25 deg relative to +15 deg baseline -> triggers clear!
        detector.onElevationSample(15f, 1.0f, cfg, nowMs = 0L)
        val enter = detector.onElevationSample(-10f, 1.0f, cfg, nowMs = 100L)
        assertEquals(LookDownPhase.PENDING_CLEAR, enter.phase)
        assertEquals(-25f, enter.relativeElevationDeg ?: 0f, 0.01f)

        val cleared = detector.onElevationSample(-10f, 1.0f, cfg, nowMs = 550L)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f), cleared.action)

        // Raw elevation +5 deg is -10 deg relative to +15 deg baseline (>= -12 deg) -> restores!
        detector.onElevationSample(5f, 0f, cfg, nowMs = 700L)
        val restored = detector.onElevationSample(5f, 0f, cfg, nowMs = 1000L)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(1.0f), restored.action)
    }

    @Test
    fun manualOverrideWhileLookingDown_cancelsStaleRestoreAndWaitsForRearm() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookDownDwellMs = 300, lookUpDwellMs = 200)

        detector.onElevationSample(0f, 1.0f, cfg, nowMs = 0L)
        detector.onElevationSample(-35f, 1.0f, cfg, nowMs = 100L)
        val cleared = detector.onElevationSample(-35f, 1.0f, cfg, nowMs = 450L)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(1.0f), cleared.action)

        // User manually enables tint (0.5f) while still looking down.
        val manual = detector.onManualFilmChanged(0.5f)
        assertNull(manual.savedVoltageBeforeClear)
        assertEquals(LookDownPhase.NORMAL_VIEWING, manual.phase)

        // Staying down should NOT immediately re-clear until user looks back up once.
        val stillDown = detector.onElevationSample(-35f, 0.5f, cfg, nowMs = 1200L)
        assertEquals(LookDownElectrochromicDetector.Action.None, stillDown.action)
        assertEquals(LookDownPhase.NORMAL_VIEWING, stillDown.phase)

        // Look back up to re-arm.
        detector.onElevationSample(0f, 0.5f, cfg, nowMs = 1400L)
        // Now looking down again triggers auto-clear normally, saving 0.5f.
        detector.onElevationSample(-35f, 0.5f, cfg, nowMs = 1500L)
        val recleared = detector.onElevationSample(-35f, 0.5f, cfg, nowMs = 1900L)
        assertEquals(LookDownElectrochromicDetector.Action.ClearFilm(0.5f), recleared.action)
    }

    @Test
    fun disablingAutoClearWhileCleared_restoresPreviousTintImmediately() {
        val detector = LookDownElectrochromicDetector(smoothingAlpha = 1f)
        val cfg = VitureElectrochromicConfig(lookDownDwellMs = 300, lookUpDwellMs = 200)

        detector.onElevationSample(0f, 0.875f, cfg, nowMs = 0L)
        detector.onElevationSample(-30f, 0.875f, cfg, nowMs = 100L)
        detector.onElevationSample(-30f, 0.875f, cfg, nowMs = 450L)

        val disabled = detector.onDisabled()
        assertEquals(LookDownPhase.IDLE, disabled.phase)
        assertEquals(LookDownElectrochromicDetector.Action.RestoreFilm(0.875f), disabled.action)
    }

    @Test
    fun vitureModels_recognizesProXrAndLumaProAndRejectsNonViture() {
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1019)) // Pro XR
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1121)) // Luma / Luma Pro
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1101)) // Luma Ultra
        assertTrue(VitureModels.isVitureDevice(0x35CA, 0x1201)) // Beast
        assertFalse(VitureModels.isVitureDevice(0x3318, 0x0424)) // XREAL
    }
}
