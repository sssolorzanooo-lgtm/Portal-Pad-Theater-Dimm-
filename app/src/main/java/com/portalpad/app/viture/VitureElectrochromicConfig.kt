package com.portalpad.app.viture

import com.portalpad.app.data.SideCorner
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * Persisted settings for VITURE electrochromic lens control, Look-Down Auto-Clear,
 * and opt-in Look-Away (left/right head turn) Auto-Clear.
 * Stored as JSON in DataStore under `viture_electrochromic_config` (automatically backed up).
 */
@Serializable
data class VitureElectrochromicConfig(
    val autoClearEnabled: Boolean = true,
    /** Angle relative to calibrated straight-ahead baseline (negative = looking down). */
    val lookDownAngleDeg: Float = DEFAULT_LOOK_DOWN_ANGLE_DEG,
    /** Angle relative to baseline required to restore tint (must stay >= lookDown + 8 deg). */
    val lookUpAngleDeg: Float = DEFAULT_LOOK_UP_ANGLE_DEG,
    /** Time head must remain below [lookDownAngleDeg] before clearing lenses. */
    val lookDownDwellMs: Int = DEFAULT_LOOK_DOWN_DWELL_MS,
    /** Time head must remain above [lookUpAngleDeg] before restoring previous tint. */
    val lookUpDwellMs: Int = DEFAULT_LOOK_UP_DWELL_MS,
    /** User-calibrated straight-ahead raw elevation offset in degrees. */
    val baselinePitchOffsetDeg: Float = 0f,
    /** User-calibrated straight-ahead raw roll offset in degrees. */
    val baselineRollOffsetDeg: Float = 0f,
    /** Opt-in: clear tint when turning head left or right away from center. */
    val lookAwayEnabled: Boolean = false,
    /** Absolute horizontal yaw turn from center required to trigger Look-Away clear (deg). */
    val lookAwayAngleDeg: Float = DEFAULT_LOOK_AWAY_ANGLE_DEG,
    /** Absolute horizontal yaw from center required to restore tint (<= lookAway - 8 deg). */
    val lookAwayRestoreAngleDeg: Float = DEFAULT_LOOK_AWAY_RESTORE_ANGLE_DEG,
    /** Time head must remain turned away before clearing lenses. */
    val lookAwayDwellMs: Int = DEFAULT_LOOK_AWAY_DWELL_MS,
    /** Time head must remain near center before restoring previous tint. */
    val lookAwayRestoreDwellMs: Int = DEFAULT_LOOK_AWAY_RESTORE_DWELL_MS,
    /** Opt-in: quick upward glance arms recalibration, firing after head returns down and settles. */
    val lookUpRecalibrateEnabled: Boolean = false,
    /** Relative upward pitch required to trigger Quick Look-Up recalibrate (positive deg). */
    val lookUpRecalibrateAngleDeg: Float = DEFAULT_LOOK_UP_RECALIBRATE_ANGLE_DEG,
    /** Relative pitch user must drop back below before calibration countdown begins & to re-arm. */
    val lookUpRecalibrateRearmAngleDeg: Float = DEFAULT_LOOK_UP_RECALIBRATE_REARM_ANGLE_DEG,
    /** Quick upward glance dwell required to arm calibration (ms). */
    val lookUpRecalibrateHoldMs: Int = DEFAULT_LOOK_UP_RECALIBRATE_HOLD_MS,
    /** Delay after head returns below [lookUpRecalibrateRearmAngleDeg] before recalibrating (ms, default 1000). */
    val lookUpRecalibrateSettleMs: Int = DEFAULT_LOOK_UP_RECALIBRATE_SETTLE_MS,
    /** Opt-in: require two quick upward glances within the window to arm calibration. */
    val lookUpRecalibrateDoubleEnabled: Boolean = false,
    /** Allow a 4-finger trackpad / air mouse tap to always recalibrate & restore normal view (default on). */
    val fourFingerRecalibrateEnabled: Boolean = true,
    /** Opt-in: latch gesture on right-shoulder head roll (clears tint, pauses media, parks in Side Mode). */
    val rightTiltToggleEnabled: Boolean = false,
    /** Relative right-shoulder roll required to trigger Right-Tilt toggle (positive deg). */
    val rightTiltAngleTriggerDeg: Float = DEFAULT_LOOK_UP_TRIGGER_ANGLE_DEG,
    /** Relative roll user must return below before another Right-Tilt toggle can fire. */
    val rightTiltRearmAngleDeg: Float = DEFAULT_LOOK_UP_REARM_ANGLE_DEG,
    /** Time head must remain tilted right before toggling Right-Tilt mode. */
    val rightTiltTriggerDwellMs: Int = DEFAULT_LOOK_UP_TRIGGER_DWELL_MS,
    /** Target Side Mode corner while parked in Right-Tilt mode (defaults to Top Center). */
    val rightTiltSideCorner: SideCorner = SideCorner.TC,
    /** Target Side Mode size percentage while parked in Right-Tilt mode (40–99%, default 50%). */
    val rightTiltSideSizePct: Int = DEFAULT_LOOK_UP_SIDE_SIZE_PCT,
    /** Opt-in: mute audio while parked in Right-Tilt mode and restore on exit (default off). */
    val rightTiltMuteEnabled: Boolean = false,
    /** Opt-in: require two quick right-shoulder tilts within the window to activate Right-Tilt park. */
    val rightTiltDoubleTapEnabled: Boolean = false,
    /** Opt-in: dock screen into Side Mode while Look-Down auto-clear is active (default off). */
    val lookDownSideModeEnabled: Boolean = false,
    /** Target Side Mode corner while Look-Down auto-clear is active (defaults to Top Center). */
    val lookDownSideCorner: SideCorner = SideCorner.TC,
    /** Target Side Mode size percentage while Look-Down auto-clear is active (40–99%, default 50%). */
    val lookDownSideSizePct: Int = DEFAULT_LOOK_UP_SIDE_SIZE_PCT,
    /** Opt-in: dock screen into Side Mode while Look-Away auto-clear is active (default off). */
    val lookAwaySideModeEnabled: Boolean = false,
    /** Target Side Mode corner while Look-Away auto-clear is active (defaults to Top Center). */
    val lookAwaySideCorner: SideCorner = SideCorner.TC,
    /** Target Side Mode size percentage while Look-Away auto-clear is active (40–99%, default 50%). */
    val lookAwaySideSizePct: Int = DEFAULT_LOOK_UP_SIDE_SIZE_PCT,
    /** Opt-in: use different Side Mode corner & size for looking left vs looking right (default off). */
    val lookAwaySeparateLeftRightSideMode: Boolean = false,
    /** Target Side Mode corner while looking left (used when [lookAwaySeparateLeftRightSideMode] is on). */
    val lookAwayLeftSideCorner: SideCorner = SideCorner.TL,
    /** Target Side Mode size percentage while looking left (40–99%, default 50%). */
    val lookAwayLeftSideSizePct: Int = DEFAULT_LOOK_UP_SIDE_SIZE_PCT,
    /** Target Side Mode corner while looking right (used when [lookAwaySeparateLeftRightSideMode] is on). */
    val lookAwayRightSideCorner: SideCorner = SideCorner.TR,
    /** Target Side Mode size percentage while looking right (40–99%, default 50%). */
    val lookAwayRightSideSizePct: Int = DEFAULT_LOOK_UP_SIDE_SIZE_PCT,
    /** Allow pressing Volume Up + Volume Down together while PortalPad is open to recalibrate (default on). */
    val volumeChordRecalibrateEnabled: Boolean = true,
    /** Auto-recalibrate and restore normal view 1s after putting supported Gen2 glasses on (default on). */
    val wearAutoRecalibrateEnabled: Boolean = true,
    /** Opt-in: silently nudge baseline center while holding steady in normal viewing (never touches tint/layout). */
    val steadyAutoCenterEnabled: Boolean = false,
    /** When true, steady auto-center also adapts pitch & roll (session-only, capped at ±20°); false = yaw only. */
    val steadyAutoCenterIncludePitchRoll: Boolean = false,
    /** Continuous stillness duration required before silent auto-center updates the baseline (10–45s, default 25s). */
    val steadyAutoCenterHoldSec: Int = DEFAULT_STEADY_AUTO_CENTER_HOLD_SEC,
) {
    /** Clamps values into safe bounds and enforces minimum hysteresis separation on pitch & yaw. */
    fun sanitized(): VitureElectrochromicConfig {
        val down = lookDownAngleDeg.coerceIn(MIN_LOOK_DOWN_ANGLE_DEG, MAX_LOOK_DOWN_ANGLE_DEG)
        val up = lookUpAngleDeg.coerceIn(
            (down + MIN_HYSTERESIS_DEG).coerceAtMost(MAX_LOOK_UP_ANGLE_DEG),
            MAX_LOOK_UP_ANGLE_DEG,
        )
        val away = lookAwayAngleDeg.coerceIn(MIN_LOOK_AWAY_ANGLE_DEG, MAX_LOOK_AWAY_ANGLE_DEG)
        val awayRestore = lookAwayRestoreAngleDeg.coerceIn(
            MIN_LOOK_AWAY_RESTORE_ANGLE_DEG,
            (away - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_AWAY_RESTORE_ANGLE_DEG),
        )
        val upCalTrigger = lookUpRecalibrateAngleDeg.coerceIn(
            MIN_LOOK_UP_TRIGGER_ANGLE_DEG,
            MAX_LOOK_UP_TRIGGER_ANGLE_DEG,
        )
        val upCalRearm = lookUpRecalibrateRearmAngleDeg.coerceIn(
            MIN_LOOK_UP_REARM_ANGLE_DEG,
            (upCalTrigger - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_UP_REARM_ANGLE_DEG),
        )
        val rightTiltTrigger = rightTiltAngleTriggerDeg.coerceIn(
            MIN_LOOK_UP_TRIGGER_ANGLE_DEG,
            MAX_LOOK_UP_TRIGGER_ANGLE_DEG,
        )
        val rightTiltRearm = rightTiltRearmAngleDeg.coerceIn(
            MIN_LOOK_UP_REARM_ANGLE_DEG,
            (rightTiltTrigger - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_UP_REARM_ANGLE_DEG),
        )
        return copy(
            lookDownAngleDeg = down,
            lookUpAngleDeg = up,
            lookDownDwellMs = lookDownDwellMs.coerceIn(MIN_LOOK_DOWN_DWELL_MS, MAX_LOOK_DOWN_DWELL_MS),
            lookUpDwellMs = lookUpDwellMs.coerceIn(MIN_LOOK_UP_DWELL_MS, MAX_LOOK_UP_DWELL_MS),
            baselinePitchOffsetDeg = baselinePitchOffsetDeg.coerceIn(MIN_BASELINE_DEG, MAX_BASELINE_DEG),
            baselineRollOffsetDeg = baselineRollOffsetDeg.coerceIn(MIN_BASELINE_DEG, MAX_BASELINE_DEG),
            lookAwayAngleDeg = away,
            lookAwayRestoreAngleDeg = awayRestore,
            lookAwayDwellMs = lookAwayDwellMs.coerceIn(MIN_LOOK_AWAY_DWELL_MS, MAX_LOOK_AWAY_DWELL_MS),
            lookAwayRestoreDwellMs = lookAwayRestoreDwellMs.coerceIn(
                MIN_LOOK_AWAY_RESTORE_DWELL_MS,
                MAX_LOOK_AWAY_RESTORE_DWELL_MS,
            ),
            lookUpRecalibrateAngleDeg = upCalTrigger,
            lookUpRecalibrateRearmAngleDeg = upCalRearm,
            lookUpRecalibrateHoldMs = lookUpRecalibrateHoldMs.coerceIn(
                MIN_LOOK_UP_TRIGGER_DWELL_MS,
                MAX_LOOK_UP_TRIGGER_DWELL_MS,
            ),
            lookUpRecalibrateSettleMs = lookUpRecalibrateSettleMs.coerceIn(
                MIN_LOOK_UP_RECALIBRATE_SETTLE_MS,
                MAX_LOOK_UP_RECALIBRATE_SETTLE_MS,
            ),
            rightTiltAngleTriggerDeg = rightTiltTrigger,
            rightTiltRearmAngleDeg = rightTiltRearm,
            rightTiltTriggerDwellMs = rightTiltTriggerDwellMs.coerceIn(
                MIN_LOOK_UP_TRIGGER_DWELL_MS,
                MAX_LOOK_UP_TRIGGER_DWELL_MS,
            ),
            rightTiltSideSizePct = rightTiltSideSizePct.coerceIn(MIN_LOOK_UP_SIDE_SIZE_PCT, MAX_LOOK_UP_SIDE_SIZE_PCT),
            lookDownSideSizePct = lookDownSideSizePct.coerceIn(MIN_LOOK_UP_SIDE_SIZE_PCT, MAX_LOOK_UP_SIDE_SIZE_PCT),
            lookAwaySideSizePct = lookAwaySideSizePct.coerceIn(MIN_LOOK_UP_SIDE_SIZE_PCT, MAX_LOOK_UP_SIDE_SIZE_PCT),
            lookAwayLeftSideSizePct = lookAwayLeftSideSizePct.coerceIn(MIN_LOOK_UP_SIDE_SIZE_PCT, MAX_LOOK_UP_SIDE_SIZE_PCT),
            lookAwayRightSideSizePct = lookAwayRightSideSizePct.coerceIn(MIN_LOOK_UP_SIDE_SIZE_PCT, MAX_LOOK_UP_SIDE_SIZE_PCT),
            steadyAutoCenterHoldSec = steadyAutoCenterHoldSec.coerceIn(
                MIN_STEADY_AUTO_CENTER_HOLD_SEC,
                MAX_STEADY_AUTO_CENTER_HOLD_SEC,
            ),
        )
    }

    /** Convenience updater for look-down angle that shifts look-up up if needed to keep hysteresis. */
    fun withLookDownAngle(newDownDeg: Float): VitureElectrochromicConfig {
        val clampedDown = newDownDeg.coerceIn(MIN_LOOK_DOWN_ANGLE_DEG, MAX_LOOK_DOWN_ANGLE_DEG)
        val minUp = (clampedDown + MIN_HYSTERESIS_DEG).coerceAtMost(MAX_LOOK_UP_ANGLE_DEG)
        val adjustedUp = if (lookUpAngleDeg < minUp) minUp else lookUpAngleDeg
        return copy(
            lookDownAngleDeg = clampedDown,
            lookUpAngleDeg = adjustedUp,
        ).sanitized()
    }

    /** Convenience updater for look-up angle that shifts look-down down if needed to keep hysteresis. */
    fun withLookUpAngle(newUpDeg: Float): VitureElectrochromicConfig {
        val clampedUp = newUpDeg.coerceIn(MIN_LOOK_UP_ANGLE_DEG, MAX_LOOK_UP_ANGLE_DEG)
        val maxDown = (clampedUp - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_DOWN_ANGLE_DEG)
        val adjustedDown = if (lookDownAngleDeg > maxDown) maxDown else lookDownAngleDeg
        return copy(
            lookDownAngleDeg = adjustedDown,
            lookUpAngleDeg = clampedUp,
        ).sanitized()
    }

    /** Convenience updater for look-away turn angle that pulls restore angle inward if needed. */
    fun withLookAwayAngle(newAwayDeg: Float): VitureElectrochromicConfig {
        val clampedAway = newAwayDeg.coerceIn(MIN_LOOK_AWAY_ANGLE_DEG, MAX_LOOK_AWAY_ANGLE_DEG)
        val maxRestore = (clampedAway - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_AWAY_RESTORE_ANGLE_DEG)
        val adjustedRestore = if (lookAwayRestoreAngleDeg > maxRestore) maxRestore else lookAwayRestoreAngleDeg
        return copy(
            lookAwayAngleDeg = clampedAway,
            lookAwayRestoreAngleDeg = adjustedRestore,
        ).sanitized()
    }

    /** Convenience updater for look-away restore angle that pushes turn angle outward if needed. */
    fun withLookAwayRestoreAngle(newRestoreDeg: Float): VitureElectrochromicConfig {
        val clampedRestore = newRestoreDeg.coerceIn(MIN_LOOK_AWAY_RESTORE_ANGLE_DEG, MAX_LOOK_AWAY_RESTORE_ANGLE_DEG)
        val minAway = (clampedRestore + MIN_HYSTERESIS_DEG).coerceAtMost(MAX_LOOK_AWAY_ANGLE_DEG)
        val adjustedAway = if (lookAwayAngleDeg < minAway) minAway else lookAwayAngleDeg
        return copy(
            lookAwayAngleDeg = adjustedAway,
            lookAwayRestoreAngleDeg = clampedRestore,
        ).sanitized()
    }

    /** Convenience updater for Quick Look-Up recalibrate trigger angle that pulls re-arm angle down if needed. */
    fun withLookUpRecalibrateAngle(newTriggerDeg: Float): VitureElectrochromicConfig {
        val clampedTrigger = newTriggerDeg.coerceIn(MIN_LOOK_UP_TRIGGER_ANGLE_DEG, MAX_LOOK_UP_TRIGGER_ANGLE_DEG)
        val maxRearm = (clampedTrigger - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_UP_REARM_ANGLE_DEG)
        val adjustedRearm = if (lookUpRecalibrateRearmAngleDeg > maxRearm) maxRearm else lookUpRecalibrateRearmAngleDeg
        return copy(
            lookUpRecalibrateAngleDeg = clampedTrigger,
            lookUpRecalibrateRearmAngleDeg = adjustedRearm,
        ).sanitized()
    }

    /** Convenience updater for Quick Look-Up recalibrate re-arm angle that pushes trigger angle up if needed. */
    fun withLookUpRecalibrateRearmAngle(newRearmDeg: Float): VitureElectrochromicConfig {
        val clampedRearm = newRearmDeg.coerceIn(MIN_LOOK_UP_REARM_ANGLE_DEG, MAX_LOOK_UP_REARM_ANGLE_DEG)
        val minTrigger = (clampedRearm + MIN_HYSTERESIS_DEG).coerceAtMost(MAX_LOOK_UP_TRIGGER_ANGLE_DEG)
        val adjustedTrigger = if (lookUpRecalibrateAngleDeg < minTrigger) minTrigger else lookUpRecalibrateAngleDeg
        return copy(
            lookUpRecalibrateAngleDeg = adjustedTrigger,
            lookUpRecalibrateRearmAngleDeg = clampedRearm,
        ).sanitized()
    }

    /** Convenience updater for right-tilt trigger angle that pulls re-arm angle down if needed. */
    fun withRightTiltTriggerAngle(newTriggerDeg: Float): VitureElectrochromicConfig {
        val clampedTrigger = newTriggerDeg.coerceIn(MIN_LOOK_UP_TRIGGER_ANGLE_DEG, MAX_LOOK_UP_TRIGGER_ANGLE_DEG)
        val maxRearm = (clampedTrigger - MIN_HYSTERESIS_DEG).coerceAtLeast(MIN_LOOK_UP_REARM_ANGLE_DEG)
        val adjustedRearm = if (rightTiltRearmAngleDeg > maxRearm) maxRearm else rightTiltRearmAngleDeg
        return copy(
            rightTiltAngleTriggerDeg = clampedTrigger,
            rightTiltRearmAngleDeg = adjustedRearm,
        ).sanitized()
    }

    /** Convenience updater for right-tilt re-arm angle that pushes trigger angle up if needed. */
    fun withRightTiltRearmAngle(newRearmDeg: Float): VitureElectrochromicConfig {
        val clampedRearm = newRearmDeg.coerceIn(MIN_LOOK_UP_REARM_ANGLE_DEG, MAX_LOOK_UP_REARM_ANGLE_DEG)
        val minTrigger = (clampedRearm + MIN_HYSTERESIS_DEG).coerceAtMost(MAX_LOOK_UP_TRIGGER_ANGLE_DEG)
        val adjustedTrigger = if (rightTiltAngleTriggerDeg < minTrigger) minTrigger else rightTiltAngleTriggerDeg
        return copy(
            rightTiltAngleTriggerDeg = adjustedTrigger,
            rightTiltRearmAngleDeg = clampedRearm,
        ).sanitized()
    }

    companion object {
        const val DEFAULT_LOOK_DOWN_ANGLE_DEG = -35f
        const val DEFAULT_LOOK_UP_ANGLE_DEG = -14f
        const val DEFAULT_LOOK_DOWN_DWELL_MS = 550
        const val DEFAULT_LOOK_UP_DWELL_MS = 350

        const val DEFAULT_LOOK_AWAY_ANGLE_DEG = 35f
        const val DEFAULT_LOOK_AWAY_RESTORE_ANGLE_DEG = 18f
        const val DEFAULT_LOOK_AWAY_DWELL_MS = 500
        const val DEFAULT_LOOK_AWAY_RESTORE_DWELL_MS = 350

        const val DEFAULT_LOOK_UP_TRIGGER_ANGLE_DEG = 18f
        const val DEFAULT_LOOK_UP_REARM_ANGLE_DEG = 8f
        const val DEFAULT_LOOK_UP_TRIGGER_DWELL_MS = 450
        const val DEFAULT_LOOK_UP_SIDE_SIZE_PCT = 50

        const val DEFAULT_LOOK_UP_RECALIBRATE_ANGLE_DEG = 18f
        const val DEFAULT_LOOK_UP_RECALIBRATE_REARM_ANGLE_DEG = 8f
        const val DEFAULT_LOOK_UP_RECALIBRATE_HOLD_MS = 300
        const val DEFAULT_LOOK_UP_RECALIBRATE_SETTLE_MS = 1000
        const val MIN_LOOK_UP_RECALIBRATE_SETTLE_MS = 300
        const val MAX_LOOK_UP_RECALIBRATE_SETTLE_MS = 3000

        const val MIN_LOOK_DOWN_ANGLE_DEG = -45f
        const val MAX_LOOK_DOWN_ANGLE_DEG = -12f
        const val MIN_LOOK_UP_ANGLE_DEG = -35f
        const val MAX_LOOK_UP_ANGLE_DEG = 0f
        const val MIN_HYSTERESIS_DEG = 8f

        const val MIN_LOOK_DOWN_DWELL_MS = 250
        const val MAX_LOOK_DOWN_DWELL_MS = 1500
        const val MIN_LOOK_UP_DWELL_MS = 150
        const val MAX_LOOK_UP_DWELL_MS = 1000

        const val MIN_LOOK_AWAY_ANGLE_DEG = 20f
        const val MAX_LOOK_AWAY_ANGLE_DEG = 70f
        const val MIN_LOOK_AWAY_RESTORE_ANGLE_DEG = 5f
        const val MAX_LOOK_AWAY_RESTORE_ANGLE_DEG = 60f

        const val MIN_LOOK_AWAY_DWELL_MS = 250
        const val MAX_LOOK_AWAY_DWELL_MS = 1500
        const val MIN_LOOK_AWAY_RESTORE_DWELL_MS = 150
        const val MAX_LOOK_AWAY_RESTORE_DWELL_MS = 1000

        const val MIN_LOOK_UP_TRIGGER_ANGLE_DEG = 10f
        const val MAX_LOOK_UP_TRIGGER_ANGLE_DEG = 45f
        const val MIN_LOOK_UP_REARM_ANGLE_DEG = 0f
        const val MAX_LOOK_UP_REARM_ANGLE_DEG = 37f
        const val MIN_LOOK_UP_TRIGGER_DWELL_MS = 200
        const val MAX_LOOK_UP_TRIGGER_DWELL_MS = 1500
        const val MIN_LOOK_UP_SIDE_SIZE_PCT = 40
        const val MAX_LOOK_UP_SIDE_SIZE_PCT = 99

        const val MIN_BASELINE_DEG = -30f
        const val MAX_BASELINE_DEG = 30f

        const val DEFAULT_STEADY_AUTO_CENTER_HOLD_SEC = 25
        const val MIN_STEADY_AUTO_CENTER_HOLD_SEC = 10
        const val MAX_STEADY_AUTO_CENTER_HOLD_SEC = 45
        const val STEADY_WINDOW_DEG = 4f
        const val STEADY_MAX_PITCH_ROLL_SHIFT_DEG = 20f
    }
}

enum class LookDownPhase {
    IDLE,
    PAUSED_TINT_OFF,
    NORMAL_VIEWING,
    PENDING_CLEAR,
    CLEARED_LOOKING_DOWN,
    CLEARED_LOOKING_AWAY,
    PENDING_RESTORE,
    PENDING_LOOK_UP_CALIBRATE,
    AWAITING_SECOND_LOOK_UP_CALIBRATE,
    PENDING_LOOK_UP_CALIBRATE_SETTLE,
    PENDING_RIGHT_TILT,
    AWAITING_SECOND_RIGHT_TILT,
    PARKED_RIGHT_TILT,
}

enum class ParkSource {
    NONE,
    RIGHT_TILT,
}

enum class ClearTrigger {
    NONE,
    LOOK_DOWN,
    LOOK_AWAY,
    BOTH,
}

enum class LookAwayDirection {
    NONE,
    LEFT,
    RIGHT,
}

enum class VitureConnectionStatus {
    DISCONNECTED,
    REQUESTING_PERMISSION,
    CONNECTING,
    CONNECTED,
    UNSUPPORTED_FILM,
    ERROR,
}

data class VitureRuntimeState(
    val connectionStatus: VitureConnectionStatus = VitureConnectionStatus.DISCONNECTED,
    val marketName: String? = null,
    val productId: Int? = null,
    val deviceType: Int = -1,
    val maxFilmLevel: Int = 0,
    val filmVoltage: Float = 1f,
    val savedVoltageBeforeClear: Float? = null,
    val smoothedRawElevationDeg: Float? = null,
    val relativeElevationDeg: Float? = null,
    val smoothedRawYawDeg: Float? = null,
    val relativeYawDeg: Float? = null,
    val yawCenterOffsetDeg: Float? = null,
    val smoothedRawRollDeg: Float? = null,
    val relativeRollDeg: Float? = null,
    val lookDownPhase: LookDownPhase = LookDownPhase.IDLE,
    val clearTrigger: ClearTrigger = ClearTrigger.NONE,
    val lookAwayDirection: LookAwayDirection = LookAwayDirection.NONE,
    val tintManuallyOff: Boolean = false,
    val lookUpParked: Boolean = false,
    val parkSource: ParkSource = ParkSource.NONE,
    val dwellProgress: Float = 0f,
    val steadyAutoCenterProgress: Float = 0f,
    val imuActive: Boolean = false,
    val headGesturesEnabled: Boolean = true,
    val suspendedByWear: Boolean = false,
    val sdkAvailable: Boolean = true,
    val statusMessage: String? = null,
) {
    val isConnected: Boolean
        get() = connectionStatus == VitureConnectionStatus.CONNECTED ||
            connectionStatus == VitureConnectionStatus.UNSUPPORTED_FILM

    val supportsElectrochromic: Boolean
        get() = connectionStatus == VitureConnectionStatus.CONNECTED && maxFilmLevel > 0

    val isBinaryFilm: Boolean
        get() = maxFilmLevel == 1

    val currentFilmStep: Int
        get() = if (maxFilmLevel <= 0) 0 else (filmVoltage.coerceIn(0f, 1f) * maxFilmLevel).roundToInt()

    val isTemporarilyCleared: Boolean
        get() = savedVoltageBeforeClear != null &&
            (
                lookDownPhase == LookDownPhase.CLEARED_LOOKING_DOWN ||
                    lookDownPhase == LookDownPhase.CLEARED_LOOKING_AWAY ||
                    lookDownPhase == LookDownPhase.PENDING_RESTORE
                )
}

object VitureModels {
    const val VITURE_VENDOR_ID = 0x35CA

    const val DEVICE_TYPE_GEN1 = 0
    const val DEVICE_TYPE_GEN2 = 1
    const val DEVICE_TYPE_CARINA = 2

    val KNOWN_PRODUCT_IDS: Set<Int> = setOf(
        0x1011, 0x1013, 0x1015, 0x1017, 0x101B, // Viture One / Lite
        0x1019, 0x101D,                         // Viture Pro XR
        0x1121, 0x1131, 0x1141, 0x1151,         // Luma / Luma Pro
        0x1101, 0x1104,                         // Luma Ultra (Carina)
        0x1201, 0x1211,                         // Beast
        0x1221,                                 // Phantom Beast
    )

    fun isVitureDevice(vendorId: Int, productId: Int): Boolean =
        vendorId == VITURE_VENDOR_ID && productId in KNOWN_PRODUCT_IDS

    fun fallbackDisplayName(productId: Int): String = when (productId) {
        0x1011, 0x1013, 0x1015, 0x1017, 0x101B -> "VITURE One / Lite"
        0x1019, 0x101D -> "VITURE Pro XR"
        0x1121, 0x1131, 0x1141, 0x1151 -> "VITURE Luma / Luma Pro"
        0x1101, 0x1104 -> "VITURE Luma Ultra"
        0x1201, 0x1211 -> "VITURE Beast"
        0x1221 -> "VITURE Phantom Beast"
        else -> "VITURE Glasses"
    }
}
