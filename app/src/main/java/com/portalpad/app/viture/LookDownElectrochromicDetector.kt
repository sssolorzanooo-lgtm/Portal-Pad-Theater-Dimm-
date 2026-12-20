package com.portalpad.app.viture

import kotlin.math.asin

/**
 * Pure Kotlin state machine for Look-Down Auto-Clear electrochromic control.
 *
 * Uses:
 * - Unified elevation convention across Gen1/Gen2 (NWU) and Carina (OpenGL Y-up):
 *   0° = level / straight ahead, negative = looking down, positive = looking up.
 * - Low-pass exponential moving average (EMA) smoothing to suppress micro-jitter.
 * - User-calibrated baseline offset so seated/reclined postures feel natural.
 * - Dual-threshold hysteresis + asymmetric dwell timers to ignore quick glances down
 *   and prevent flickering around the boundary.
 * - Exact float voltage snapshot/restore supporting both binary (One/Pro/Luma) and
 *   multi-level (Beast) electrochromic lenses.
 */
class LookDownElectrochromicDetector(
    private val smoothingAlpha: Float = DEFAULT_SMOOTHING_ALPHA,
) {
    sealed interface Action {
        data object None : Action
        data class ClearFilm(val savedVoltage: Float) : Action
        data class RestoreFilm(val targetVoltage: Float) : Action
    }

    data class UpdateResult(
        val phase: LookDownPhase,
        val smoothedRawElevationDeg: Float?,
        val relativeElevationDeg: Float?,
        val dwellProgress: Float,
        val savedVoltageBeforeClear: Float?,
        val action: Action,
    )

    private var smoothedRawDeg: Float? = null
    private var currentRelativeDeg: Float? = null
    private var phase: LookDownPhase = LookDownPhase.IDLE
    private var dwellStartMs: Long? = null
    private var dwellProgress: Float = 0f
    private var savedVoltage: Float? = null
    private var rearmAboveLookUpRequired: Boolean = false

    val lastSmoothedRawElevationDeg: Float? get() = smoothedRawDeg
    val lastRelativeElevationDeg: Float? get() = currentRelativeDeg
    val currentPhase: LookDownPhase get() = phase
    val savedVoltageBeforeClear: Float? get() = savedVoltage

    fun reset() {
        smoothedRawDeg = null
        currentRelativeDeg = null
        phase = LookDownPhase.IDLE
        dwellStartMs = null
        dwellProgress = 0f
        savedVoltage = null
        rearmAboveLookUpRequired = false
    }

    /**
     * Called when the user disables Auto-Clear. If lenses are currently cleared by
     * this detector with a saved non-zero tint, emits [Action.RestoreFilm] immediately.
     */
    fun onDisabled(): UpdateResult {
        val restoreVoltage = savedVoltage?.takeIf { it > CLEAR_EPSILON }
        val action = if (
            restoreVoltage != null &&
            (phase == LookDownPhase.CLEARED_LOOKING_DOWN || phase == LookDownPhase.PENDING_RESTORE)
        ) {
            Action.RestoreFilm(restoreVoltage)
        } else {
            Action.None
        }
        phase = LookDownPhase.IDLE
        dwellStartMs = null
        dwellProgress = 0f
        savedVoltage = null
        rearmAboveLookUpRequired = false
        return snapshot(action)
    }

    /**
     * Called when the user manually adjusts tint (via slider or hardware temple button).
     * While cleared (looking down), a manual change takes precedence so the detector
     * doesn't fight the user with a stale restore value.
     */
    fun onManualFilmChanged(newVoltage: Float): UpdateResult {
        val clamped = newVoltage.coerceIn(0f, 1f)
        if (phase == LookDownPhase.CLEARED_LOOKING_DOWN || phase == LookDownPhase.PENDING_RESTORE) {
            savedVoltage = null
            dwellStartMs = null
            dwellProgress = 0f
            phase = LookDownPhase.NORMAL_VIEWING
            // If user manually turned tint back on while still looking down, wait until they
            // look back up above lookUpAngleDeg once before auto-clearing again.
            rearmAboveLookUpRequired = clamped > CLEAR_EPSILON
        } else if (phase == LookDownPhase.PENDING_CLEAR && clamped <= CLEAR_EPSILON) {
            dwellStartMs = null
            dwellProgress = 0f
            phase = LookDownPhase.NORMAL_VIEWING
        }
        return snapshot(Action.None)
    }

    /**
     * Advances the state machine using a new raw elevation sample (degrees, negative = down).
     */
    fun onElevationSample(
        rawElevationDeg: Float,
        currentFilmVoltage: Float,
        config: VitureElectrochromicConfig,
        nowMs: Long,
    ): UpdateResult {
        if (!rawElevationDeg.isFinite()) {
            return snapshot(Action.None)
        }

        val cfg = config.sanitized()
        val prevSmooth = smoothedRawDeg
        val smooth = if (prevSmooth == null) {
            rawElevationDeg
        } else {
            prevSmooth + smoothingAlpha * (rawElevationDeg - prevSmooth)
        }
        smoothedRawDeg = smooth
        val rel = smooth - cfg.baselinePitchOffsetDeg
        currentRelativeDeg = rel

        if (!cfg.autoClearEnabled) {
            val disabled = onDisabled()
            return disabled.copy(
                smoothedRawElevationDeg = smooth,
                relativeElevationDeg = rel,
            )
        }

        if (phase == LookDownPhase.IDLE) {
            phase = LookDownPhase.NORMAL_VIEWING
        }

        if (rearmAboveLookUpRequired) {
            if (rel >= cfg.lookUpAngleDeg) {
                rearmAboveLookUpRequired = false
            } else {
                dwellStartMs = null
                dwellProgress = 0f
                return snapshot(Action.None)
            }
        }

        val filmVoltage = currentFilmVoltage.coerceIn(0f, 1f)
        var action: Action = Action.None

        when (phase) {
            LookDownPhase.IDLE,
            LookDownPhase.NORMAL_VIEWING,
            -> {
                if (rel <= cfg.lookDownAngleDeg) {
                    phase = LookDownPhase.PENDING_CLEAR
                    dwellStartMs = nowMs
                    dwellProgress = 0f
                } else {
                    dwellStartMs = null
                    dwellProgress = 0f
                }
            }

            LookDownPhase.PENDING_CLEAR -> {
                if (rel > cfg.lookDownAngleDeg) {
                    // Quick glance ended before dwell expired — stay tinted.
                    phase = LookDownPhase.NORMAL_VIEWING
                    dwellStartMs = null
                    dwellProgress = 0f
                } else {
                    val start = dwellStartMs ?: nowMs.also { dwellStartMs = it }
                    val elapsed = (nowMs - start).coerceAtLeast(0L)
                    val progress = (elapsed.toFloat() / cfg.lookDownDwellMs.toFloat()).coerceIn(0f, 1f)
                    dwellProgress = progress
                    if (elapsed >= cfg.lookDownDwellMs) {
                        phase = LookDownPhase.CLEARED_LOOKING_DOWN
                        dwellStartMs = null
                        dwellProgress = 1f
                        if (filmVoltage > CLEAR_EPSILON) {
                            savedVoltage = filmVoltage
                            action = Action.ClearFilm(filmVoltage)
                        } else {
                            // User already had lenses clear — do not force tint on when looking up.
                            savedVoltage = null
                        }
                    }
                }
            }

            LookDownPhase.CLEARED_LOOKING_DOWN -> {
                if (rel >= cfg.lookUpAngleDeg) {
                    phase = LookDownPhase.PENDING_RESTORE
                    dwellStartMs = nowMs
                    dwellProgress = 0f
                } else {
                    dwellStartMs = null
                    dwellProgress = 0f
                }
            }

            LookDownPhase.PENDING_RESTORE -> {
                if (rel < cfg.lookUpAngleDeg) {
                    // Head dropped back below restore threshold before dwell expired.
                    phase = LookDownPhase.CLEARED_LOOKING_DOWN
                    dwellStartMs = null
                    dwellProgress = 0f
                } else {
                    val start = dwellStartMs ?: nowMs.also { dwellStartMs = it }
                    val elapsed = (nowMs - start).coerceAtLeast(0L)
                    val progress = (elapsed.toFloat() / cfg.lookUpDwellMs.toFloat()).coerceIn(0f, 1f)
                    dwellProgress = progress
                    if (elapsed >= cfg.lookUpDwellMs) {
                        val toRestore = savedVoltage
                        savedVoltage = null
                        dwellStartMs = null
                        dwellProgress = 0f
                        phase = LookDownPhase.NORMAL_VIEWING
                        if (toRestore != null && toRestore > CLEAR_EPSILON) {
                            action = Action.RestoreFilm(toRestore)
                        }
                    }
                }
            }
        }

        return snapshot(action)
    }

    private fun snapshot(action: Action): UpdateResult = UpdateResult(
        phase = phase,
        smoothedRawElevationDeg = smoothedRawDeg,
        relativeElevationDeg = currentRelativeDeg,
        dwellProgress = dwellProgress,
        savedVoltageBeforeClear = savedVoltage,
        action = action,
    )

    companion object {
        const val DEFAULT_SMOOTHING_ALPHA = 0.28f
        const val CLEAR_EPSILON = 0.001f

        /**
         * Normalizes raw SDK pose samples into a unified elevation angle in degrees:
         * `0°` = straight ahead, negative = looking down, positive = looking up.
         *
         * - Gen1/Gen2 (NWU frame): `pose7 = [roll, pitch, yaw, qw, qx, qy, qz]` -> `-pitch`.
         * - Carina (OpenGL Y-up frame): `pose7 = [px, py, pz, qw, qx, qy, qz]` -> `asin(fwd.y)`
         *   where `fwd = quat * (0, 0, -1)`.
         */
        fun normalizeElevationDeg(pose7: FloatArray, deviceType: Int): Float {
            if (pose7.size < 7) return Float.NaN
            return if (deviceType == VitureModels.DEVICE_TYPE_CARINA) {
                val qw = pose7[3]
                val qx = pose7[4]
                val qy = pose7[5]
                val qz = pose7[6]
                // Rotate (0, 0, -1) by unit quaternion (w, x, y, z) and extract the Y component:
                // fwd.y = -2 * (qy*qz - qw*qx) = 2 * (qw*qx - qy*qz)
                val fwdY = 2.0 * (qw.toDouble() * qx.toDouble() - qy.toDouble() * qz.toDouble())
                Math.toDegrees(asin(fwdY.coerceIn(-1.0, 1.0))).toFloat()
            } else {
                // Gen1/Gen2 NWU frame: positive pitch = nose down, negate so down is negative.
                -pose7[1]
            }
        }
    }
}
