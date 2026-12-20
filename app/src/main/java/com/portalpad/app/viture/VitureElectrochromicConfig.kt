package com.portalpad.app.viture

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/**
 * Persisted settings for VITURE electrochromic lens control, Look-Down Auto-Clear,
 * and opt-in Experimental Look-Away (left/right head turn) Auto-Clear.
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
    /** Experimental opt-in: clear tint when turning head left or right away from center. */
    val lookAwayEnabled: Boolean = false,
    /** Absolute horizontal yaw turn from center required to trigger Look-Away clear (deg). */
    val lookAwayAngleDeg: Float = DEFAULT_LOOK_AWAY_ANGLE_DEG,
    /** Absolute horizontal yaw from center required to restore tint (<= lookAway - 8 deg). */
    val lookAwayRestoreAngleDeg: Float = DEFAULT_LOOK_AWAY_RESTORE_ANGLE_DEG,
    /** Time head must remain turned away before clearing lenses. */
    val lookAwayDwellMs: Int = DEFAULT_LOOK_AWAY_DWELL_MS,
    /** Time head must remain near center before restoring previous tint. */
    val lookAwayRestoreDwellMs: Int = DEFAULT_LOOK_AWAY_RESTORE_DWELL_MS,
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
        return copy(
            lookDownAngleDeg = down,
            lookUpAngleDeg = up,
            lookDownDwellMs = lookDownDwellMs.coerceIn(MIN_LOOK_DOWN_DWELL_MS, MAX_LOOK_DOWN_DWELL_MS),
            lookUpDwellMs = lookUpDwellMs.coerceIn(MIN_LOOK_UP_DWELL_MS, MAX_LOOK_UP_DWELL_MS),
            baselinePitchOffsetDeg = baselinePitchOffsetDeg.coerceIn(MIN_BASELINE_DEG, MAX_BASELINE_DEG),
            lookAwayAngleDeg = away,
            lookAwayRestoreAngleDeg = awayRestore,
            lookAwayDwellMs = lookAwayDwellMs.coerceIn(MIN_LOOK_AWAY_DWELL_MS, MAX_LOOK_AWAY_DWELL_MS),
            lookAwayRestoreDwellMs = lookAwayRestoreDwellMs.coerceIn(
                MIN_LOOK_AWAY_RESTORE_DWELL_MS,
                MAX_LOOK_AWAY_RESTORE_DWELL_MS,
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

    companion object {
        const val DEFAULT_LOOK_DOWN_ANGLE_DEG = -35f
        const val DEFAULT_LOOK_UP_ANGLE_DEG = -14f
        const val DEFAULT_LOOK_DOWN_DWELL_MS = 550
        const val DEFAULT_LOOK_UP_DWELL_MS = 350

        const val DEFAULT_LOOK_AWAY_ANGLE_DEG = 35f
        const val DEFAULT_LOOK_AWAY_RESTORE_ANGLE_DEG = 18f
        const val DEFAULT_LOOK_AWAY_DWELL_MS = 500
        const val DEFAULT_LOOK_AWAY_RESTORE_DWELL_MS = 350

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

        const val MIN_BASELINE_DEG = -30f
        const val MAX_BASELINE_DEG = 30f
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
}

enum class ClearTrigger {
    NONE,
    LOOK_DOWN,
    LOOK_AWAY,
    BOTH,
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
    val filmVoltage: Float = 0f,
    val savedVoltageBeforeClear: Float? = null,
    val smoothedRawElevationDeg: Float? = null,
    val relativeElevationDeg: Float? = null,
    val smoothedRawYawDeg: Float? = null,
    val relativeYawDeg: Float? = null,
    val yawCenterOffsetDeg: Float? = null,
    val lookDownPhase: LookDownPhase = LookDownPhase.IDLE,
    val clearTrigger: ClearTrigger = ClearTrigger.NONE,
    val tintManuallyOff: Boolean = false,
    val dwellProgress: Float = 0f,
    val imuActive: Boolean = false,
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
