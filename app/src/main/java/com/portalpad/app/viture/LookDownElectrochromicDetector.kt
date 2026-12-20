package com.portalpad.app.viture

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2

/**
 * Pure Kotlin state machine for VITURE electrochromic auto-clear control:
 * - Look-Down Auto-Clear (vertical head pitch, negative = down)
 * - Look-Away Auto-Clear (horizontal head yaw, left = negative / right = positive)
 * - Strict hardware-button / manual tint-off priority: when tint is manually off, auto-clear
 *   enters [LookDownPhase.PAUSED_TINT_OFF] and performs zero automatic film writes until the
 *   user turns tint back on.
 */
class LookDownElectrochromicDetector(
    private val smoothingAlpha: Float = DEFAULT_SMOOTHING_ALPHA,
) {
    sealed interface Action {
        data object None : Action
        data class ClearFilm(val savedVoltage: Float, val trigger: ClearTrigger) : Action
        data class RestoreFilm(val targetVoltage: Float) : Action
    }

    data class UpdateResult(
        val phase: LookDownPhase,
        val clearTrigger: ClearTrigger,
        val tintManuallyOff: Boolean,
        val smoothedRawElevationDeg: Float?,
        val relativeElevationDeg: Float?,
        val smoothedRawYawDeg: Float?,
        val relativeYawDeg: Float?,
        val yawCenterOffsetDeg: Float?,
        val dwellProgress: Float,
        val savedVoltageBeforeClear: Float?,
        val action: Action,
    )

    private var smoothedRawDeg: Float? = null
    private var currentRelativeDeg: Float? = null
    private var smoothedRawYawDeg: Float? = null
    private var yawCenterDeg: Float? = null
    private var currentRelativeYawDeg: Float? = null

    private var phase: LookDownPhase = LookDownPhase.IDLE
    private var clearTrigger: ClearTrigger = ClearTrigger.NONE
    private var tintManuallyOff: Boolean = false
    private var pitchClearStartMs: Long? = null
    private var yawClearStartMs: Long? = null
    private var restoreStartMs: Long? = null
    private var lastTriggerForRestore: ClearTrigger = ClearTrigger.NONE
    private var dwellProgress: Float = 0f
    private var savedVoltage: Float? = null
    // Separate per-axis re-arm flags ensure a stale/off-center yaw never locks out Look-Down.
    private var rearmPitchWhenSafe: Boolean = false
    private var rearmYawWhenSafe: Boolean = false

    val lastSmoothedRawElevationDeg: Float? get() = smoothedRawDeg
    val lastRelativeElevationDeg: Float? get() = currentRelativeDeg
    val lastSmoothedRawYawDeg: Float? get() = smoothedRawYawDeg
    val lastRelativeYawDeg: Float? get() = currentRelativeYawDeg
    val currentYawCenterDeg: Float? get() = yawCenterDeg
    val currentPhase: LookDownPhase get() = phase
    val currentClearTrigger: ClearTrigger get() = clearTrigger
    val isTintManuallyOff: Boolean get() = tintManuallyOff
    val savedVoltageBeforeClear: Float? get() = savedVoltage

    fun reset() {
        smoothedRawDeg = null
        currentRelativeDeg = null
        smoothedRawYawDeg = null
        yawCenterDeg = null
        currentRelativeYawDeg = null
        phase = LookDownPhase.IDLE
        clearTrigger = ClearTrigger.NONE
        tintManuallyOff = false
        clearTimers()
        lastTriggerForRestore = ClearTrigger.NONE
        savedVoltage = null
        rearmPitchWhenSafe = false
        rearmYawWhenSafe = false
    }

    /** Seeds initial manual tint-off state on connect without touching pose history. */
    fun initializeFilmState(initialVoltage: Float) {
        val clamped = initialVoltage.coerceIn(0f, 1f)
        if (clamped <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            clearTimers()
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            phase = LookDownPhase.PAUSED_TINT_OFF
        } else {
            tintManuallyOff = false
            if (phase == LookDownPhase.PAUSED_TINT_OFF) {
                phase = LookDownPhase.NORMAL_VIEWING
            }
        }
    }

    /** Locks the current smoothed yaw heading as straight-ahead `0°`. */
    fun calibrateYawCenterToCurrent(): Float? {
        val rawYaw = smoothedRawYawDeg ?: return null
        yawCenterDeg = rawYaw
        currentRelativeYawDeg = 0f
        yawClearStartMs = null
        rearmYawWhenSafe = false
        return rawYaw
    }

    /** Clears yaw center so the next incoming pose sample locks a fresh straight-ahead heading. */
    fun resetYawCenter() {
        yawCenterDeg = null
        currentRelativeYawDeg = null
        yawClearStartMs = null
        rearmYawWhenSafe = false
    }

    /**
     * Reverts a clear transition when the hardware USB write fails so the next pose sample
     * retries cleanly instead of stranding the state machine in a cleared phase.
     */
    fun revertFailedClear(): UpdateResult {
        savedVoltage = null
        clearTrigger = ClearTrigger.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        clearTimers()
        phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
        return snapshot(Action.None)
    }

    /**
     * Reverts a restore transition when the hardware USB write fails so the saved tint level
     * is kept and retried on subsequent safe-zone samples.
     */
    fun revertFailedRestore(targetVoltage: Float): UpdateResult {
        if (tintManuallyOff) {
            return snapshot(Action.None)
        }
        savedVoltage = targetVoltage.coerceIn(0f, 1f)
        restoreStartMs = null
        dwellProgress = 0f
        phase = LookDownPhase.PENDING_RESTORE
        return snapshot(Action.None)
    }

    /**
     * Called when both Look-Down and Look-Away are disabled.
     * Restores saved tint immediately if currently cleared and tint wasn't manually turned off.
     */
    fun onDisabled(): UpdateResult {
        val restoreVoltage = savedVoltage?.takeIf { !tintManuallyOff && it > CLEAR_EPSILON }
        val action = if (restoreVoltage != null && isClearedPhase(phase)) {
            Action.RestoreFilm(restoreVoltage)
        } else {
            Action.None
        }
        clearTrigger = ClearTrigger.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        clearTimers()
        savedVoltage = null
        rearmPitchWhenSafe = false
        rearmYawWhenSafe = false
        phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.IDLE
        return snapshot(action)
    }

    /**
     * Called when Look-Down is toggled off while Look-Away may still be active.
     */
    fun onLookDownDisabled(): UpdateResult {
        pitchClearStartMs = null
        rearmPitchWhenSafe = false
        if (clearTrigger == ClearTrigger.LOOK_DOWN) {
            val restoreVoltage = savedVoltage?.takeIf { !tintManuallyOff && it > CLEAR_EPSILON }
            clearTrigger = ClearTrigger.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            savedVoltage = null
            phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
            return snapshot(if (restoreVoltage != null) Action.RestoreFilm(restoreVoltage) else Action.None)
        } else if (clearTrigger == ClearTrigger.BOTH) {
            clearTrigger = ClearTrigger.LOOK_AWAY
            lastTriggerForRestore = ClearTrigger.LOOK_AWAY
            phase = LookDownPhase.CLEARED_LOOKING_AWAY
        }
        return snapshot(Action.None)
    }

    /**
     * Called when Look-Away is toggled off while Look-Down may still be active.
     */
    fun onLookAwayDisabled(): UpdateResult {
        yawClearStartMs = null
        rearmYawWhenSafe = false
        if (clearTrigger == ClearTrigger.LOOK_AWAY) {
            val restoreVoltage = savedVoltage?.takeIf { !tintManuallyOff && it > CLEAR_EPSILON }
            clearTrigger = ClearTrigger.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            savedVoltage = null
            phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
            return snapshot(if (restoreVoltage != null) Action.RestoreFilm(restoreVoltage) else Action.None)
        } else if (clearTrigger == ClearTrigger.BOTH) {
            clearTrigger = ClearTrigger.LOOK_DOWN
            lastTriggerForRestore = ClearTrigger.LOOK_DOWN
            phase = LookDownPhase.CLEARED_LOOKING_DOWN
        }
        return snapshot(Action.None)
    }

    /**
     * Called when the user manually changes tint via the physical glasses button or app slider.
     *
     * - Turning tint OFF (`<= 0`): pauses auto-clear completely (`PAUSED_TINT_OFF`) and cancels
     *   any pending restore so the glasses stay clear until the user explicitly turns tint back ON.
     * - Turning tint ON (`> 0`): clears the manual-off lock and resumes auto-clear, re-arming only
     *   the specific axis (pitch or yaw) that was active when tint was turned back on.
     */
    fun onManualFilmChanged(newVoltage: Float): UpdateResult {
        val clamped = newVoltage.coerceIn(0f, 1f)
        if (clamped <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            phase = LookDownPhase.PAUSED_TINT_OFF
        } else {
            val wasCleared = isClearedPhase(phase)
            val wasPending = phase == LookDownPhase.PENDING_CLEAR
            val activeTrigger = if (clearTrigger != ClearTrigger.NONE) clearTrigger else lastTriggerForRestore
            val pitchActive = (wasCleared && (activeTrigger == ClearTrigger.LOOK_DOWN || activeTrigger == ClearTrigger.BOTH)) ||
                (wasPending && pitchClearStartMs != null)
            val yawActive = (wasCleared && (activeTrigger == ClearTrigger.LOOK_AWAY || activeTrigger == ClearTrigger.BOTH)) ||
                (wasPending && yawClearStartMs != null)

            tintManuallyOff = false
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            phase = LookDownPhase.NORMAL_VIEWING
            // Never immediately override the user turning tint back on, but keep each axis independent.
            rearmPitchWhenSafe = pitchActive
            rearmYawWhenSafe = yawActive
        }
        return snapshot(Action.None)
    }

    /**
     * Convenience overload for elevation-only callers/tests (leaves yaw unchanged / 0°).
     */
    fun onElevationSample(
        rawElevationDeg: Float,
        currentFilmVoltage: Float,
        config: VitureElectrochromicConfig,
        nowMs: Long,
    ): UpdateResult = onPoseSample(
        rawElevationDeg = rawElevationDeg,
        rawYawDeg = smoothedRawYawDeg ?: 0f,
        currentFilmVoltage = currentFilmVoltage,
        config = config,
        nowMs = nowMs,
    )

    /**
     * Advances the unified Pitch (Look-Down) + Yaw (Look-Away) state machine.
     *
     * Passing a negative [currentFilmVoltage] signals that the hardware tint level could not be
     * read yet on reconnect; in that state, the detector keeps tracking pose without falsely
     * entering [LookDownPhase.PAUSED_TINT_OFF] or issuing an auto-clear.
     */
    fun onPoseSample(
        rawElevationDeg: Float,
        rawYawDeg: Float,
        currentFilmVoltage: Float,
        config: VitureElectrochromicConfig,
        nowMs: Long,
    ): UpdateResult {
        if (!rawElevationDeg.isFinite()) {
            return snapshot(Action.None)
        }

        val cfg = config.sanitized()

        // Smooth elevation (linear)
        val prevSmoothPitch = smoothedRawDeg
        val smoothPitch = if (prevSmoothPitch == null) {
            rawElevationDeg
        } else {
            prevSmoothPitch + smoothingAlpha * (rawElevationDeg - prevSmoothPitch)
        }
        smoothedRawDeg = smoothPitch
        val relPitch = smoothPitch - cfg.baselinePitchOffsetDeg
        currentRelativeDeg = relPitch

        // Smooth yaw (shortest-angle wrap-around across ±180°)
        if (rawYawDeg.isFinite()) {
            val prevSmoothYaw = smoothedRawYawDeg
            val smoothYaw = if (prevSmoothYaw == null) {
                wrapAngleDeg(rawYawDeg)
            } else {
                val delta = wrapAngleDeg(rawYawDeg - prevSmoothYaw)
                wrapAngleDeg(prevSmoothYaw + smoothingAlpha * delta)
            }
            smoothedRawYawDeg = smoothYaw
            val center = yawCenterDeg ?: smoothYaw.also { yawCenterDeg = it }
            currentRelativeYawDeg = wrapAngleDeg(smoothYaw - center)
        }

        val relYaw = currentRelativeYawDeg ?: 0f
        val anyEnabled = cfg.autoClearEnabled || cfg.lookAwayEnabled

        if (!anyEnabled) {
            return onDisabled()
        }

        // Strict hardware-button / manual tint-off gate: never trigger or restore while tint is off.
        if (tintManuallyOff) {
            phase = LookDownPhase.PAUSED_TINT_OFF
            clearTrigger = ClearTrigger.NONE
            clearTimers()
            return snapshot(Action.None)
        }

        // Unknown/unreadable tint level right after reconnect: keep tracking pose, don't pause or clear.
        if (currentFilmVoltage < 0f && !isClearedPhase(phase)) {
            if (phase == LookDownPhase.IDLE || phase == LookDownPhase.PAUSED_TINT_OFF) {
                phase = LookDownPhase.NORMAL_VIEWING
            }
            clearTimers()
            return snapshot(Action.None)
        }

        val filmVoltage = currentFilmVoltage.coerceIn(0f, 1f)

        // If tint is already off on the glasses outside our own cleared state, pause automatically.
        if (!isClearedPhase(phase) && filmVoltage <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            clearTimers()
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            phase = LookDownPhase.PAUSED_TINT_OFF
            return snapshot(Action.None)
        }

        if (phase == LookDownPhase.IDLE || phase == LookDownPhase.PAUSED_TINT_OFF) {
            phase = LookDownPhase.NORMAL_VIEWING
        }

        val downTriggered = cfg.autoClearEnabled && relPitch <= cfg.lookDownAngleDeg
        val awayTriggered = cfg.lookAwayEnabled && abs(relYaw) >= cfg.lookAwayAngleDeg
        val downSafe = !cfg.autoClearEnabled || relPitch >= cfg.lookUpAngleDeg
        val awaySafe = !cfg.lookAwayEnabled || abs(relYaw) <= cfg.lookAwayRestoreAngleDeg

        // Clear each axis re-arm independently so stale/off-center yaw can never lock out Look-Down.
        if (rearmPitchWhenSafe && downSafe) {
            rearmPitchWhenSafe = false
        }
        if (rearmYawWhenSafe && awaySafe) {
            rearmYawWhenSafe = false
        }

        val downCandidate = downTriggered && !rearmPitchWhenSafe
        val awayCandidate = awayTriggered && !rearmYawWhenSafe

        var action: Action = Action.None

        if (!isClearedPhase(phase)) {
            // Update independent enter dwell timers for Pitch and Yaw.
            val pitchProgress = if (downCandidate) {
                val start = pitchClearStartMs ?: nowMs.also { pitchClearStartMs = it }
                ((nowMs - start).coerceAtLeast(0L).toFloat() / cfg.lookDownDwellMs.toFloat()).coerceIn(0f, 1f)
            } else {
                pitchClearStartMs = null
                0f
            }

            val yawProgress = if (awayCandidate) {
                val start = yawClearStartMs ?: nowMs.also { yawClearStartMs = it }
                ((nowMs - start).coerceAtLeast(0L).toFloat() / cfg.lookAwayDwellMs.toFloat()).coerceIn(0f, 1f)
            } else {
                yawClearStartMs = null
                0f
            }

            val pitchReady = downCandidate && (nowMs - (pitchClearStartMs ?: nowMs)) >= cfg.lookDownDwellMs
            val yawReady = awayCandidate && (nowMs - (yawClearStartMs ?: nowMs)) >= cfg.lookAwayDwellMs

            if (pitchReady || yawReady) {
                val trigger = combineTrigger(
                    down = pitchReady || downCandidate,
                    away = yawReady || awayCandidate,
                )
                clearTrigger = trigger
                lastTriggerForRestore = trigger
                savedVoltage = filmVoltage
                pitchClearStartMs = null
                yawClearStartMs = null
                restoreStartMs = null
                dwellProgress = 1f
                phase = clearedPhaseFor(trigger)
                action = Action.ClearFilm(savedVoltage = filmVoltage, trigger = trigger)
            } else if (downCandidate || awayCandidate) {
                phase = LookDownPhase.PENDING_CLEAR
                dwellProgress = maxOf(pitchProgress, yawProgress)
            } else {
                phase = LookDownPhase.NORMAL_VIEWING
                dwellProgress = 0f
            }
        } else {
            // Currently cleared: keep trigger label updated for accurate UI feedback (ignoring disarmed axes).
            val activeNow = combineTrigger(down = downCandidate, away = awayCandidate)
            if (activeNow != ClearTrigger.NONE) {
                clearTrigger = activeNow
                lastTriggerForRestore = activeNow
            }

            val needPitchSafe = lastTriggerForRestore == ClearTrigger.LOOK_DOWN ||
                lastTriggerForRestore == ClearTrigger.BOTH ||
                downCandidate
            val needYawSafe = lastTriggerForRestore == ClearTrigger.LOOK_AWAY ||
                lastTriggerForRestore == ClearTrigger.BOTH ||
                awayCandidate

            if ((!needPitchSafe || downSafe) && (!needYawSafe || awaySafe)) {
                val restoreDelayMs = when (lastTriggerForRestore) {
                    ClearTrigger.LOOK_DOWN -> cfg.lookUpDwellMs
                    ClearTrigger.LOOK_AWAY -> cfg.lookAwayRestoreDwellMs
                    ClearTrigger.BOTH -> maxOf(cfg.lookUpDwellMs, cfg.lookAwayRestoreDwellMs)
                    ClearTrigger.NONE -> cfg.lookUpDwellMs
                }
                val start = restoreStartMs ?: nowMs.also { restoreStartMs = it }
                val elapsed = (nowMs - start).coerceAtLeast(0L)
                dwellProgress = (elapsed.toFloat() / restoreDelayMs.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.PENDING_RESTORE
                if (elapsed >= restoreDelayMs) {
                    val toRestore = savedVoltage
                    savedVoltage = null
                    clearTrigger = ClearTrigger.NONE
                    lastTriggerForRestore = ClearTrigger.NONE
                    clearTimers()
                    phase = LookDownPhase.NORMAL_VIEWING
                    if (toRestore != null && toRestore > CLEAR_EPSILON) {
                        action = Action.RestoreFilm(toRestore)
                    }
                }
            } else {
                // Still looking down or turned away (or inside hysteresis band): stay cleared indefinitely.
                restoreStartMs = null
                dwellProgress = 0f
                phase = clearedPhaseFor(clearTrigger)
            }
        }

        return snapshot(action)
    }

    private fun isClearedPhase(p: LookDownPhase): Boolean =
        p == LookDownPhase.CLEARED_LOOKING_DOWN ||
            p == LookDownPhase.CLEARED_LOOKING_AWAY ||
            p == LookDownPhase.PENDING_RESTORE

    private fun clearedPhaseFor(trigger: ClearTrigger): LookDownPhase = when (trigger) {
        ClearTrigger.LOOK_AWAY -> LookDownPhase.CLEARED_LOOKING_AWAY
        ClearTrigger.LOOK_DOWN,
        ClearTrigger.BOTH,
        ClearTrigger.NONE,
        -> LookDownPhase.CLEARED_LOOKING_DOWN
    }

    private fun combineTrigger(down: Boolean, away: Boolean): ClearTrigger = when {
        down && away -> ClearTrigger.BOTH
        down -> ClearTrigger.LOOK_DOWN
        away -> ClearTrigger.LOOK_AWAY
        else -> ClearTrigger.NONE
    }

    private fun clearTimers() {
        pitchClearStartMs = null
        yawClearStartMs = null
        restoreStartMs = null
        dwellProgress = 0f
    }

    private fun snapshot(action: Action): UpdateResult = UpdateResult(
        phase = phase,
        clearTrigger = clearTrigger,
        tintManuallyOff = tintManuallyOff,
        smoothedRawElevationDeg = smoothedRawDeg,
        relativeElevationDeg = currentRelativeDeg,
        smoothedRawYawDeg = smoothedRawYawDeg,
        relativeYawDeg = currentRelativeYawDeg,
        yawCenterOffsetDeg = yawCenterDeg,
        dwellProgress = dwellProgress,
        savedVoltageBeforeClear = savedVoltage,
        action = action,
    )

    companion object {
        const val DEFAULT_SMOOTHING_ALPHA = 0.28f
        const val CLEAR_EPSILON = 0.001f

        /**
         * Resolves startup film voltage on connect: preserves any valid positive hardware reading
         * (e.g., `0.625f` on multi-level models) and defaults to `1.0f` (Tinted) when the startup
         * read fails (`null`/negative) or reports a stale boot `0%`.
         */
        fun resolveInitialFilmVoltage(reportedVoltage: Float?): Float {
            if (reportedVoltage == null || !reportedVoltage.isFinite()) return 1f
            return if (reportedVoltage > CLEAR_EPSILON) reportedVoltage.coerceIn(0f, 1f) else 1f
        }

        /** Wraps any angle in degrees into `(-180f, 180f]`. */
        fun wrapAngleDeg(angleDeg: Float): Float {
            var a = angleDeg % 360f
            if (a > 180f) a -= 360f
            if (a <= -180f) a += 360f
            return a
        }

        /**
         * Normalizes raw SDK pose samples into a unified elevation angle in degrees:
         * `0°` = straight ahead, negative = looking down, positive = looking up.
         */
        fun normalizeElevationDeg(pose7: FloatArray, deviceType: Int): Float {
            if (pose7.size < 7) return Float.NaN
            return if (deviceType == VitureModels.DEVICE_TYPE_CARINA) {
                val qw = pose7[3]
                val qx = pose7[4]
                val qy = pose7[5]
                val qz = pose7[6]
                val fwdY = 2.0 * (qw.toDouble() * qx.toDouble() - qy.toDouble() * qz.toDouble())
                Math.toDegrees(asin(fwdY.coerceIn(-1.0, 1.0))).toFloat()
            } else {
                // Gen1/Gen2 NWU frame: positive pitch = nose down, negate so down is negative.
                -pose7[1]
            }
        }

        /**
         * Normalizes raw SDK pose samples into a unified horizontal yaw angle in degrees:
         * `0°` = straight ahead, negative = turning LEFT, positive = turning RIGHT.
         */
        fun normalizeYawDeg(pose7: FloatArray, deviceType: Int): Float {
            if (pose7.size < 7) return Float.NaN
            return if (deviceType == VitureModels.DEVICE_TYPE_CARINA) {
                val qw = pose7[3].toDouble()
                val qx = pose7[4].toDouble()
                val qy = pose7[5].toDouble()
                val qz = pose7[6].toDouble()
                // Forward vector (0, 0, -1) rotated by unit quaternion (w, x, y, z) in OpenGL Y-up:
                val fwdX = -2.0 * (qw * qy + qx * qz)
                val fwdZ = -(1.0 - 2.0 * (qx * qx + qy * qy))
                wrapAngleDeg(Math.toDegrees(atan2(fwdX, -fwdZ)).toFloat())
            } else {
                // Gen1/Gen2 NWU frame: positive yaw = CCW (leftward) -> negate so right is positive.
                wrapAngleDeg(-pose7[2])
            }
        }
    }
}
