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
        data class ClearFilm(
            val savedVoltage: Float,
            val trigger: ClearTrigger,
            val lookAwayDirection: LookAwayDirection = LookAwayDirection.NONE,
        ) : Action
        data class RestoreFilm(val targetVoltage: Float) : Action
        data class EnterLookUpPark(
            val savedVoltage: Float,
            val source: ParkSource = ParkSource.RIGHT_TILT,
        ) : Action
        data class ExitLookUpPark(
            val targetVoltage: Float,
            val writeFilm: Boolean = true,
            val source: ParkSource = ParkSource.RIGHT_TILT,
        ) : Action
        data class TriggerRecalibrate(val reason: String = "look up") : Action
    }

    data class UpdateResult(
        val phase: LookDownPhase,
        val clearTrigger: ClearTrigger,
        val tintManuallyOff: Boolean,
        val lookUpParked: Boolean,
        val parkSource: ParkSource,
        val smoothedRawElevationDeg: Float?,
        val relativeElevationDeg: Float?,
        val smoothedRawYawDeg: Float?,
        val relativeYawDeg: Float?,
        val yawCenterOffsetDeg: Float?,
        val smoothedRawRollDeg: Float?,
        val relativeRollDeg: Float?,
        val dwellProgress: Float,
        val savedVoltageBeforeClear: Float?,
        val action: Action,
        val lookAwayDirection: LookAwayDirection = LookAwayDirection.NONE,
        val steadyAutoCenterProgress: Float = 0f,
    )

    private var smoothedRawDeg: Float? = null
    private var currentRelativeDeg: Float? = null
    private var smoothedRawYawDeg: Float? = null
    private var yawCenterDeg: Float? = null
    private var currentRelativeYawDeg: Float? = null
    private var smoothedRawRollDeg: Float? = null
    private var currentRelativeRollDeg: Float? = null
    private var sessionPitchBaselineDeg: Float? = null
    private var sessionRollBaselineDeg: Float? = null
    private var steadyStartMs: Long? = null
    private var steadyAnchorPitchDeg: Float? = null
    private var steadyAnchorYawDeg: Float? = null
    private var steadyAnchorRollDeg: Float? = null
    private var steadyAutoCenterProgress: Float = 0f

    private var phase: LookDownPhase = LookDownPhase.IDLE
    private var clearTrigger: ClearTrigger = ClearTrigger.NONE
    private var lookAwayDirection: LookAwayDirection = LookAwayDirection.NONE
    private var tintManuallyOff: Boolean = false
    private var pitchClearStartMs: Long? = null
    private var yawClearStartMs: Long? = null
    private var restoreStartMs: Long? = null
    private var lookUpCalStartMs: Long? = null
    private var lookUpCalAwaitSecondUntilMs: Long? = null
    private var lookUpCalArmedForSettle: Boolean = false
    private var lookUpCalSettleStartMs: Long? = null
    private var rightTiltStartMs: Long? = null
    private var rightTiltAwaitSecondUntilMs: Long? = null
    private var lastTriggerForRestore: ClearTrigger = ClearTrigger.NONE
    private var dwellProgress: Float = 0f
    private var savedVoltage: Float? = null
    private var parkSource: ParkSource = ParkSource.NONE
    private var lookUpCalArmed: Boolean = true
    private var rightTiltArmed: Boolean = true
    // Separate per-axis re-arm flags ensure a stale/off-center yaw never locks out Look-Down.
    private var rearmPitchWhenSafe: Boolean = false
    private var rearmYawWhenSafe: Boolean = false

    private val lookUpParked: Boolean get() = parkSource != ParkSource.NONE

    val lastSmoothedRawElevationDeg: Float? get() = smoothedRawDeg
    val lastRelativeElevationDeg: Float? get() = currentRelativeDeg
    val lastSmoothedRawYawDeg: Float? get() = smoothedRawYawDeg
    val lastRelativeYawDeg: Float? get() = currentRelativeYawDeg
    val currentYawCenterDeg: Float? get() = yawCenterDeg
    val lastSmoothedRawRollDeg: Float? get() = smoothedRawRollDeg
    val lastRelativeRollDeg: Float? get() = currentRelativeRollDeg
    val currentPhase: LookDownPhase get() = phase
    val currentClearTrigger: ClearTrigger get() = clearTrigger
    val currentLookAwayDirection: LookAwayDirection get() = lookAwayDirection
    val isTintManuallyOff: Boolean get() = tintManuallyOff
    val isLookUpParked: Boolean get() = lookUpParked
    val currentParkSource: ParkSource get() = parkSource
    val savedVoltageBeforeClear: Float? get() = savedVoltage

    fun reset() {
        smoothedRawDeg = null
        currentRelativeDeg = null
        smoothedRawYawDeg = null
        yawCenterDeg = null
        currentRelativeYawDeg = null
        smoothedRawRollDeg = null
        currentRelativeRollDeg = null
        phase = LookDownPhase.IDLE
        clearTrigger = ClearTrigger.NONE
        lookAwayDirection = LookAwayDirection.NONE
        tintManuallyOff = false
        clearTimers()
        lastTriggerForRestore = ClearTrigger.NONE
        savedVoltage = null
        parkSource = ParkSource.NONE
        lookUpCalArmed = true
        rightTiltArmed = true
        clearLookUpCalState()
        rightTiltAwaitSecondUntilMs = null
        rearmPitchWhenSafe = false
        rearmYawWhenSafe = false
        clearSessionBaselines()
    }

    /** Seeds initial manual tint-off state on connect without touching pose history. */
    fun initializeFilmState(initialVoltage: Float) {
        val clamped = initialVoltage.coerceIn(0f, 1f)
        if (clamped <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            lookAwayDirection = LookAwayDirection.NONE
            clearTimers()
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            clearLookUpCalState()
            rightTiltAwaitSecondUntilMs = null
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
        resetSteadyAutoCenter()
    }

    /** Clears cached pose samples and baselines so the next live IMU sample calibrates cleanly. */
    fun clearPoseHistory() {
        smoothedRawDeg = null
        currentRelativeDeg = null
        smoothedRawYawDeg = null
        yawCenterDeg = null
        currentRelativeYawDeg = null
        smoothedRawRollDeg = null
        currentRelativeRollDeg = null
        yawClearStartMs = null
        rearmYawWhenSafe = false
        clearSessionBaselines()
    }

    /** Clears in-memory session-only pitch/roll baselines and resets the stillness timer. */
    fun clearSessionBaselines() {
        sessionPitchBaselineDeg = null
        sessionRollBaselineDeg = null
        resetSteadyAutoCenter()
    }

    /** Resets stillness tracking when steady auto-center settings change, clearing session pitch/roll if disabled. */
    fun onSteadyAutoCenterConfigChanged(enabled: Boolean, includePitchRoll: Boolean) {
        resetSteadyAutoCenter()
        if (!enabled || !includePitchRoll) {
            sessionPitchBaselineDeg = null
            sessionRollBaselineDeg = null
        }
    }

    /**
     * Unified recalibration reset: exits any active park/clear mode, clears timers and double-tap
     * windows, clears manual tint-off lock, re-arms Look-Up and Right-Tilt latches, zeros the yaw
     * center to the current smoothed heading, and returns to [LookDownPhase.NORMAL_VIEWING].
     */
    fun resetToNormalForCalibration(targetTintVoltage: Float): UpdateResult {
        val target = targetTintVoltage.coerceIn(0f, 1f)
        val prevParkSource = parkSource
        val wasCleared = isClearedPhase(phase)
        val wasManualOff = tintManuallyOff

        parkSource = ParkSource.NONE
        clearTrigger = ClearTrigger.NONE
        lookAwayDirection = LookAwayDirection.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        savedVoltage = null
        clearTimers()
        clearLookUpCalState()
        rightTiltAwaitSecondUntilMs = null
        tintManuallyOff = false
        rearmPitchWhenSafe = false
        rearmYawWhenSafe = false
        lookUpCalArmed = true
        rightTiltArmed = true
        clearSessionBaselines()
        calibrateYawCenterToCurrent()
        phase = LookDownPhase.NORMAL_VIEWING

        val action = when {
            prevParkSource != ParkSource.NONE -> Action.ExitLookUpPark(
                targetVoltage = target,
                writeFilm = true,
                source = prevParkSource,
            )
            wasCleared || wasManualOff -> Action.RestoreFilm(target)
            else -> Action.None
        }
        return snapshot(action)
    }

    /**
     * Reverts a clear transition when the hardware USB write fails so the next pose sample
     * retries cleanly instead of stranding the state machine in a cleared phase.
     */
    fun revertFailedClear(): UpdateResult {
        savedVoltage = null
        clearTrigger = ClearTrigger.NONE
        lookAwayDirection = LookAwayDirection.NONE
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
     * Called when all gestures (Look-Down, Look-Away, Look-Up, Right-Tilt) are disabled.
     * Restores saved tint / exits active park immediately if active.
     */
    fun onDisabled(): UpdateResult {
        val restoreVoltage = savedVoltage?.takeIf { !tintManuallyOff && it > CLEAR_EPSILON }
        val activeSource = parkSource
        val action = when {
            activeSource != ParkSource.NONE -> Action.ExitLookUpPark(
                targetVoltage = restoreVoltage ?: 0f,
                writeFilm = restoreVoltage != null,
                source = activeSource,
            )
            restoreVoltage != null && (isClearedPhase(phase) || isClearedPhaseForFallback()) -> Action.RestoreFilm(restoreVoltage)
            else -> Action.None
        }
        clearTrigger = ClearTrigger.NONE
        lookAwayDirection = LookAwayDirection.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        clearTimers()
        savedVoltage = null
        parkSource = ParkSource.NONE
        lookUpCalArmed = true
        rightTiltArmed = true
        clearLookUpCalState()
        rightTiltAwaitSecondUntilMs = null
        rearmPitchWhenSafe = false
        rearmYawWhenSafe = false
        phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.IDLE
        return snapshot(action)
    }

    /**
     * Called when Look-Down is toggled off while Look-Away or Look-Up may still be active.
     */
    fun onLookDownDisabled(): UpdateResult {
        pitchClearStartMs = null
        rearmPitchWhenSafe = false
        if (lookUpParked) {
            return snapshot(Action.None)
        }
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
     * Called when Look-Away is toggled off while Look-Down or Look-Up may still be active.
     */
    fun onLookAwayDisabled(): UpdateResult {
        yawClearStartMs = null
        rearmYawWhenSafe = false
        if (lookUpParked) {
            return snapshot(Action.None)
        }
        if (clearTrigger == ClearTrigger.LOOK_AWAY) {
            val restoreVoltage = savedVoltage?.takeIf { !tintManuallyOff && it > CLEAR_EPSILON }
            clearTrigger = ClearTrigger.NONE
            lookAwayDirection = LookAwayDirection.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            savedVoltage = null
            phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
            return snapshot(if (restoreVoltage != null) Action.RestoreFilm(restoreVoltage) else Action.None)
        } else if (clearTrigger == ClearTrigger.BOTH) {
            clearTrigger = ClearTrigger.LOOK_DOWN
            lookAwayDirection = LookAwayDirection.NONE
            lastTriggerForRestore = ClearTrigger.LOOK_DOWN
            phase = LookDownPhase.CLEARED_LOOKING_DOWN
        }
        return snapshot(Action.None)
    }

    /** Called when Quick Look-Up double-glance setting toggles; clears any pending confirmation/settle window. */
    fun onLookUpRecalibrateDoubleChanged(): UpdateResult {
        clearLookUpCalState()
        if (isLookUpCalPhase(phase)) {
            dwellProgress = 0f
            phase = when {
                tintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                parkSource != ParkSource.NONE -> parkedPhaseFor(parkSource)
                isClearedPhaseForFallback() -> clearedPhaseFor(clearTrigger)
                else -> LookDownPhase.NORMAL_VIEWING
            }
        }
        return snapshot(Action.None)
    }

    /** Called when Right-Tilt double-tap setting toggles; clears any pending confirmation window. */
    fun onRightTiltDoubleTapSettingChanged(): UpdateResult {
        rightTiltAwaitSecondUntilMs = null
        rightTiltStartMs = null
        if (phase == LookDownPhase.AWAITING_SECOND_RIGHT_TILT || phase == LookDownPhase.PENDING_RIGHT_TILT) {
            dwellProgress = 0f
            phase = when {
                tintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                parkSource != ParkSource.NONE -> parkedPhaseFor(parkSource)
                else -> LookDownPhase.NORMAL_VIEWING
            }
        }
        return snapshot(Action.None)
    }

    /** Called when Quick Look-Up to Calibrate is disabled; cancels any pending glance or settle countdown. */
    fun onLookUpRecalibrateDisabled(): UpdateResult {
        clearLookUpCalState()
        lookUpCalArmed = true
        if (isLookUpCalPhase(phase)) {
            dwellProgress = 0f
            phase = when {
                tintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                parkSource != ParkSource.NONE -> parkedPhaseFor(parkSource)
                isClearedPhaseForFallback() -> clearedPhaseFor(clearTrigger)
                else -> LookDownPhase.NORMAL_VIEWING
            }
        }
        return snapshot(Action.None)
    }

    /** Called when Right-Tilt Toggle Mode is disabled; exits Right-Tilt park immediately so screen isn't stranded. */
    fun onRightTiltDisabled(): UpdateResult {
        rightTiltStartMs = null
        rightTiltAwaitSecondUntilMs = null
        rightTiltArmed = true
        if (parkSource != ParkSource.RIGHT_TILT) {
            if (phase == LookDownPhase.PENDING_RIGHT_TILT || phase == LookDownPhase.AWAITING_SECOND_RIGHT_TILT) {
                dwellProgress = 0f
                phase = when {
                    tintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                    parkSource != ParkSource.NONE -> parkedPhaseFor(parkSource)
                    else -> LookDownPhase.NORMAL_VIEWING
                }
            }
            return snapshot(Action.None)
        }
        return exitLookUpParkInternal(writeFilm = !tintManuallyOff)
    }

    /** Manual one-tap exit from parked mode (e.g., Settings "Resume now" button). */
    fun resumeFromLookUpPark(): UpdateResult {
        if (!lookUpParked) return snapshot(Action.None)
        return exitLookUpParkInternal(writeFilm = !tintManuallyOff)
    }

    private fun exitLookUpParkInternal(writeFilm: Boolean): UpdateResult {
        val restoreVoltage = savedVoltage?.takeIf { it > CLEAR_EPSILON } ?: 0f
        val exitedSource = parkSource
        parkSource = ParkSource.NONE
        if (exitedSource == ParkSource.RIGHT_TILT) {
            rightTiltArmed = false
        }
        clearLookUpCalState()
        rightTiltAwaitSecondUntilMs = null
        savedVoltage = null
        clearTrigger = ClearTrigger.NONE
        lookAwayDirection = LookAwayDirection.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        clearTimers()
        phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
        return snapshot(
            Action.ExitLookUpPark(
                targetVoltage = restoreVoltage,
                writeFilm = writeFilm && restoreVoltage > CLEAR_EPSILON,
                source = exitedSource,
            ),
        )
    }

    /**
     * Called when the user manually changes tint via the physical glasses button or app slider.
     *
     * - Turning tint OFF (`<= 0`): pauses auto-clear completely (`PAUSED_TINT_OFF`) and cancels
     *   any pending restore so the glasses stay clear until the user explicitly turns tint back ON.
     * - Turning tint ON (`> 0`): clears the manual-off lock and resumes gestures. If Look-Up or
     *   Right-Tilt was parked, exits the parked layout while honoring the user's new manual tint voltage.
     */
    fun onManualFilmChanged(newVoltage: Float): UpdateResult {
        val clamped = newVoltage.coerceIn(0f, 1f)
        if (clamped <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            lookAwayDirection = LookAwayDirection.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            parkSource = ParkSource.NONE
            lookUpCalArmed = true
            rightTiltArmed = true
            clearLookUpCalState()
            rightTiltAwaitSecondUntilMs = null
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            phase = LookDownPhase.PAUSED_TINT_OFF
            return snapshot(Action.None)
        } else {
            val prevParkSource = parkSource
            val wasLookUpParked = prevParkSource != ParkSource.NONE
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
            lookAwayDirection = LookAwayDirection.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            parkSource = ParkSource.NONE
            lookUpCalArmed = true
            rightTiltArmed = prevParkSource != ParkSource.RIGHT_TILT
            clearLookUpCalState()
            rightTiltAwaitSecondUntilMs = null
            phase = LookDownPhase.NORMAL_VIEWING
            // Never immediately override the user turning tint back on, but keep each axis independent.
            rearmPitchWhenSafe = pitchActive
            rearmYawWhenSafe = yawActive
            return snapshot(
                if (wasLookUpParked) {
                    Action.ExitLookUpPark(targetVoltage = clamped, writeFilm = false, source = prevParkSource)
                } else {
                    Action.None
                },
            )
        }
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
     * Advances the unified Pitch (Look-Down / Look-Up) + Yaw (Look-Away) + Roll (Right-Tilt) state machine.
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
        rawRollDeg: Float = Float.NaN,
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
        val effectivePitchBaseline = sessionPitchBaselineDeg ?: cfg.baselinePitchOffsetDeg
        val relPitch = smoothPitch - effectivePitchBaseline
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

        // Smooth roll (shortest-angle wrap-around, gravity-anchored: right ear down = positive deg)
        if (rawRollDeg.isFinite()) {
            val prevSmoothRoll = smoothedRawRollDeg
            val smoothRoll = if (prevSmoothRoll == null) {
                wrapAngleDeg(rawRollDeg)
            } else {
                val delta = wrapAngleDeg(rawRollDeg - prevSmoothRoll)
                wrapAngleDeg(prevSmoothRoll + smoothingAlpha * delta)
            }
            smoothedRawRollDeg = smoothRoll
            val effectiveRollBaseline = sessionRollBaselineDeg ?: cfg.baselineRollOffsetDeg
            currentRelativeRollDeg = wrapAngleDeg(smoothRoll - effectiveRollBaseline)
        }

        val relYaw = currentRelativeYawDeg ?: 0f
        val relRoll = currentRelativeRollDeg ?: 0f
        val anyEnabled = cfg.autoClearEnabled ||
            cfg.lookAwayEnabled ||
            cfg.lookUpRecalibrateEnabled ||
            cfg.rightTiltToggleEnabled

        if (!anyEnabled) {
            return onDisabled()
        }

        // Strict hardware-button / manual tint-off gate: never trigger or restore while tint is off.
        if (tintManuallyOff) {
            phase = if (parkSource != ParkSource.NONE) parkedPhaseFor(parkSource) else LookDownPhase.PAUSED_TINT_OFF
            clearTrigger = ClearTrigger.NONE
            lookAwayDirection = LookAwayDirection.NONE
            clearTimers()
            clearLookUpCalState()
            return snapshot(Action.None)
        }

        // Unknown/unreadable tint level right after reconnect: keep tracking pose, don't pause or clear.
        if (currentFilmVoltage < 0f && !isClearedPhase(phase) && !lookUpParked && !isClearedPhaseForFallback()) {
            if (phase == LookDownPhase.IDLE || phase == LookDownPhase.PAUSED_TINT_OFF) {
                phase = LookDownPhase.NORMAL_VIEWING
            }
            clearTimers()
            return snapshot(Action.None)
        }

        val filmVoltage = currentFilmVoltage.coerceIn(0f, 1f)

        // If tint is already off on the glasses outside our own cleared/parked state, pause automatically.
        if (!isClearedPhase(phase) && !lookUpParked && !isClearedPhaseForFallback() && filmVoltage <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            lookAwayDirection = LookAwayDirection.NONE
            clearTimers()
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            lookUpCalArmed = true
            clearLookUpCalState()
            rightTiltArmed = true
            phase = LookDownPhase.PAUSED_TINT_OFF
            return snapshot(Action.None)
        }

        if (phase == LookDownPhase.IDLE || phase == LookDownPhase.PAUSED_TINT_OFF) {
            phase = if (parkSource != ParkSource.NONE) parkedPhaseFor(parkSource) else LookDownPhase.NORMAL_VIEWING
        }

        // Expire pending double-tap windows if no second gesture started before deadline.
        val awaitUpUntil = lookUpCalAwaitSecondUntilMs
        if (awaitUpUntil != null && lookUpCalStartMs == null && nowMs > awaitUpUntil) {
            lookUpCalAwaitSecondUntilMs = null
            if (isLookUpCalPhase(phase) && !lookUpCalArmedForSettle) {
                dwellProgress = 0f
                phase = fallbackPhaseAfterLookUp()
            }
        }
        val awaitTiltUntil = rightTiltAwaitSecondUntilMs
        if (awaitTiltUntil != null && rightTiltStartMs == null && nowMs > awaitTiltUntil) {
            rightTiltAwaitSecondUntilMs = null
            if (phase == LookDownPhase.AWAITING_SECOND_RIGHT_TILT) {
                dwellProgress = 0f
                phase = LookDownPhase.NORMAL_VIEWING
            }
        }

        // Re-arm latches only after returning below their respective re-arm angles.
        if (!lookUpCalArmed && !lookUpCalArmedForSettle && relPitch <= cfg.lookUpRecalibrateRearmAngleDeg) {
            lookUpCalArmed = true
        }
        if (!rightTiltArmed && relRoll <= cfg.rightTiltRearmAngleDeg) {
            rightTiltArmed = true
        }

        // Evaluate Quick Look-Up to Calibrate across normal, cleared, and Right-Tilt parked states.
        if (cfg.lookUpRecalibrateEnabled) {
            val lookUpAction = evaluateLookUpRecalibrate(
                cfg = cfg,
                relPitch = relPitch,
                nowMs = nowMs,
            )
            if (lookUpAction != null) {
                updateSteadyAutoCenter(cfg = cfg, nowMs = nowMs, action = lookUpAction)
                return snapshot(lookUpAction)
            }
            if (lookUpCalArmedForSettle ||
                phase == LookDownPhase.PENDING_LOOK_UP_CALIBRATE ||
                phase == LookDownPhase.AWAITING_SECOND_LOOK_UP_CALIBRATE
            ) {
                updateSteadyAutoCenter(cfg = cfg, nowMs = nowMs, action = Action.None)
                return snapshot(Action.None)
            }
        }

        val rightTiltCandidate = cfg.rightTiltToggleEnabled && rightTiltArmed && relRoll >= cfg.rightTiltAngleTriggerDeg

        // While parked in Right-Tilt, Look-Down & Look-Away yield completely. Only a SINGLE armed
        // Right-Tilt exits park mode (Quick Look-Up Calibrate, 4-finger tap, and Resume also exit cleanly).
        if (parkSource == ParkSource.RIGHT_TILT) {
            pitchClearStartMs = null
            yawClearStartMs = null
            restoreStartMs = null
            rightTiltAwaitSecondUntilMs = null
            if (rightTiltCandidate) {
                val start = rightTiltStartMs ?: nowMs.also { rightTiltStartMs = it }
                val elapsed = (nowMs - start).coerceAtLeast(0L)
                dwellProgress = (elapsed.toFloat() / cfg.rightTiltTriggerDwellMs.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.PENDING_RIGHT_TILT
                if (elapsed >= cfg.rightTiltTriggerDwellMs) {
                    return snapshot(exitLookUpParkInternal(writeFilm = true).action)
                }
            } else {
                rightTiltStartMs = null
                dwellProgress = 0f
                phase = LookDownPhase.PARKED_RIGHT_TILT
            }
            return snapshot(Action.None)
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
            if (rightTiltCandidate) {
                pitchClearStartMs = null
                yawClearStartMs = null
                val confirmingSecond = cfg.rightTiltDoubleTapEnabled && rightTiltAwaitSecondUntilMs != null
                val requiredDwellMs = if (confirmingSecond) {
                    minOf(cfg.rightTiltTriggerDwellMs, LOOK_UP_SECOND_CONFIRM_MAX_DWELL_MS)
                } else {
                    cfg.rightTiltTriggerDwellMs
                }
                val start = rightTiltStartMs ?: nowMs.also { rightTiltStartMs = it }
                val elapsed = (nowMs - start).coerceAtLeast(0L)
                dwellProgress = (elapsed.toFloat() / requiredDwellMs.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.PENDING_RIGHT_TILT
                if (elapsed >= requiredDwellMs) {
                    if (cfg.rightTiltDoubleTapEnabled && !confirmingSecond) {
                        rightTiltAwaitSecondUntilMs = nowMs + LOOK_UP_DOUBLE_TAP_WINDOW_MS
                        rightTiltArmed = false
                        rightTiltStartMs = null
                        dwellProgress = 1f
                        phase = LookDownPhase.AWAITING_SECOND_RIGHT_TILT
                    } else {
                        parkSource = ParkSource.RIGHT_TILT
                        rightTiltArmed = false
                        rightTiltStartMs = null
                        rightTiltAwaitSecondUntilMs = null
                        savedVoltage = filmVoltage
                        clearTrigger = ClearTrigger.NONE
                        lookAwayDirection = LookAwayDirection.NONE
                        lastTriggerForRestore = ClearTrigger.NONE
                        dwellProgress = 1f
                        phase = LookDownPhase.PARKED_RIGHT_TILT
                        action = Action.EnterLookUpPark(savedVoltage = filmVoltage, source = ParkSource.RIGHT_TILT)
                    }
                }
                return snapshot(action)
            } else {
                rightTiltStartMs = null
            }

            val activeTiltWindowUntil = rightTiltAwaitSecondUntilMs
            if (cfg.rightTiltToggleEnabled && cfg.rightTiltDoubleTapEnabled &&
                activeTiltWindowUntil != null && nowMs <= activeTiltWindowUntil && !downCandidate && !awayCandidate
            ) {
                val remaining = (activeTiltWindowUntil - nowMs).coerceAtLeast(0L)
                dwellProgress = (remaining.toFloat() / LOOK_UP_DOUBLE_TAP_WINDOW_MS.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.AWAITING_SECOND_RIGHT_TILT
                return snapshot(Action.None)
            }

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
                val direction = if (trigger == ClearTrigger.LOOK_AWAY || trigger == ClearTrigger.BOTH) {
                    if (relYaw < 0f) LookAwayDirection.LEFT else LookAwayDirection.RIGHT
                } else {
                    LookAwayDirection.NONE
                }
                clearTrigger = trigger
                lookAwayDirection = direction
                lastTriggerForRestore = trigger
                savedVoltage = filmVoltage
                pitchClearStartMs = null
                yawClearStartMs = null
                restoreStartMs = null
                dwellProgress = 1f
                phase = clearedPhaseFor(trigger)
                action = Action.ClearFilm(
                    savedVoltage = filmVoltage,
                    trigger = trigger,
                    lookAwayDirection = direction,
                )
            } else if (downCandidate || awayCandidate) {
                phase = LookDownPhase.PENDING_CLEAR
                dwellProgress = maxOf(pitchProgress, yawProgress)
            } else {
                phase = LookDownPhase.NORMAL_VIEWING
                dwellProgress = 0f
            }
        } else {
            // Currently cleared: keep trigger label & yaw direction updated for accurate docking/UI (ignoring disarmed axes).
            val activeNow = combineTrigger(down = downCandidate, away = awayCandidate)
            if (activeNow != ClearTrigger.NONE) {
                clearTrigger = activeNow
                lastTriggerForRestore = activeNow
                if (awayCandidate) {
                    lookAwayDirection = if (relYaw < 0f) LookAwayDirection.LEFT else LookAwayDirection.RIGHT
                } else if (awaySafe) {
                    lookAwayDirection = LookAwayDirection.NONE
                }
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
                    lookAwayDirection = LookAwayDirection.NONE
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

        updateSteadyAutoCenter(cfg = cfg, nowMs = nowMs, action = action)
        return snapshot(action)
    }

    private fun updateSteadyAutoCenter(
        cfg: VitureElectrochromicConfig,
        nowMs: Long,
        action: Action,
    ) {
        val eligible = cfg.steadyAutoCenterEnabled &&
            phase == LookDownPhase.NORMAL_VIEWING &&
            !tintManuallyOff &&
            !lookUpParked &&
            action == Action.None &&
            pitchClearStartMs == null &&
            yawClearStartMs == null &&
            restoreStartMs == null &&
            lookUpCalStartMs == null &&
            lookUpCalAwaitSecondUntilMs == null &&
            !lookUpCalArmedForSettle &&
            lookUpCalSettleStartMs == null &&
            rightTiltStartMs == null &&
            rightTiltAwaitSecondUntilMs == null
        if (!eligible) {
            resetSteadyAutoCenter()
            return
        }

        val curPitch = smoothedRawDeg ?: run {
            resetSteadyAutoCenter()
            return
        }
        val curYaw = smoothedRawYawDeg
        val curRoll = smoothedRawRollDeg
        val anchorPitch = steadyAnchorPitchDeg
        val anchorYaw = steadyAnchorYawDeg
        val anchorRoll = steadyAnchorRollDeg
        val startMs = steadyStartMs

        val movedTooMuch = startMs == null ||
            (curYaw != null && anchorYaw != null &&
                abs(wrapAngleDeg(curYaw - anchorYaw)) > VitureElectrochromicConfig.STEADY_WINDOW_DEG) ||
            (cfg.steadyAutoCenterIncludePitchRoll && (
                (anchorPitch != null && abs(curPitch - anchorPitch) > VitureElectrochromicConfig.STEADY_WINDOW_DEG) ||
                    (curRoll != null && anchorRoll != null &&
                        abs(wrapAngleDeg(curRoll - anchorRoll)) > VitureElectrochromicConfig.STEADY_WINDOW_DEG)
                ))

        if (movedTooMuch) {
            steadyAnchorPitchDeg = curPitch
            steadyAnchorYawDeg = curYaw
            steadyAnchorRollDeg = curRoll
            steadyStartMs = nowMs
            steadyAutoCenterProgress = 0f
            return
        }

        val holdMs = cfg.steadyAutoCenterHoldSec.toLong() * 1000L
        val elapsed = (nowMs - startMs).coerceAtLeast(0L)
        steadyAutoCenterProgress = (elapsed.toFloat() / holdMs.toFloat()).coerceIn(0f, 1f)
        if (elapsed >= holdMs) {
            if (curYaw != null) {
                yawCenterDeg = curYaw
                currentRelativeYawDeg = 0f
            }
            if (cfg.steadyAutoCenterIncludePitchRoll) {
                val maxShift = VitureElectrochromicConfig.STEADY_MAX_PITCH_ROLL_SHIFT_DEG
                val pitchDelta = (curPitch - cfg.baselinePitchOffsetDeg).coerceIn(-maxShift, maxShift)
                val newPitchBase = (cfg.baselinePitchOffsetDeg + pitchDelta).coerceIn(
                    VitureElectrochromicConfig.MIN_BASELINE_DEG,
                    VitureElectrochromicConfig.MAX_BASELINE_DEG,
                )
                sessionPitchBaselineDeg = newPitchBase
                currentRelativeDeg = curPitch - newPitchBase
                if (curRoll != null) {
                    val rollDelta = wrapAngleDeg(curRoll - cfg.baselineRollOffsetDeg).coerceIn(-maxShift, maxShift)
                    val newRollBase = wrapAngleDeg(cfg.baselineRollOffsetDeg + rollDelta).coerceIn(
                        VitureElectrochromicConfig.MIN_BASELINE_DEG,
                        VitureElectrochromicConfig.MAX_BASELINE_DEG,
                    )
                    sessionRollBaselineDeg = newRollBase
                    currentRelativeRollDeg = wrapAngleDeg(curRoll - newRollBase)
                }
            }
            // Start a fresh stillness window cleanly after nudging the baseline.
            steadyAnchorPitchDeg = curPitch
            steadyAnchorYawDeg = curYaw
            steadyAnchorRollDeg = curRoll
            steadyStartMs = nowMs
            steadyAutoCenterProgress = 0f
        }
    }

    private fun resetSteadyAutoCenter() {
        steadyStartMs = null
        steadyAnchorPitchDeg = null
        steadyAnchorYawDeg = null
        steadyAnchorRollDeg = null
        steadyAutoCenterProgress = 0f
    }

    private fun evaluateLookUpRecalibrate(
        cfg: VitureElectrochromicConfig,
        relPitch: Float,
        nowMs: Long,
    ): Action? {
        if (lookUpCalArmedForSettle) {
            // Wait for head to come back below re-arm angle, then hold steady for settle delay.
            if (relPitch <= cfg.lookUpRecalibrateRearmAngleDeg) {
                val start = lookUpCalSettleStartMs ?: nowMs.also { lookUpCalSettleStartMs = it }
                val elapsed = (nowMs - start).coerceAtLeast(0L)
                dwellProgress = (elapsed.toFloat() / cfg.lookUpRecalibrateSettleMs.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.PENDING_LOOK_UP_CALIBRATE_SETTLE
                if (elapsed >= cfg.lookUpRecalibrateSettleMs) {
                    clearLookUpCalState()
                    lookUpCalArmed = true
                    return Action.TriggerRecalibrate(reason = "look up")
                }
            } else {
                lookUpCalSettleStartMs = null
                dwellProgress = 0f
                phase = LookDownPhase.PENDING_LOOK_UP_CALIBRATE_SETTLE
            }
            return null
        }

        val lookUpCandidate = lookUpCalArmed && relPitch >= cfg.lookUpRecalibrateAngleDeg
        if (lookUpCandidate) {
            pitchClearStartMs = null
            yawClearStartMs = null
            restoreStartMs = null
            rightTiltStartMs = null
            rightTiltAwaitSecondUntilMs = null
            val confirmingSecond = cfg.lookUpRecalibrateDoubleEnabled && lookUpCalAwaitSecondUntilMs != null
            val requiredHoldMs = if (confirmingSecond) {
                minOf(cfg.lookUpRecalibrateHoldMs, LOOK_UP_SECOND_CONFIRM_MAX_DWELL_MS)
            } else {
                cfg.lookUpRecalibrateHoldMs
            }
            val start = lookUpCalStartMs ?: nowMs.also { lookUpCalStartMs = it }
            val elapsed = (nowMs - start).coerceAtLeast(0L)
            dwellProgress = (elapsed.toFloat() / requiredHoldMs.toFloat()).coerceIn(0f, 1f)
            phase = LookDownPhase.PENDING_LOOK_UP_CALIBRATE
            if (elapsed >= requiredHoldMs) {
                if (cfg.lookUpRecalibrateDoubleEnabled && !confirmingSecond) {
                    lookUpCalAwaitSecondUntilMs = nowMs + LOOK_UP_DOUBLE_TAP_WINDOW_MS
                    lookUpCalArmed = false
                    lookUpCalStartMs = null
                    dwellProgress = 1f
                    phase = LookDownPhase.AWAITING_SECOND_LOOK_UP_CALIBRATE
                } else {
                    lookUpCalArmed = false
                    lookUpCalStartMs = null
                    lookUpCalAwaitSecondUntilMs = null
                    lookUpCalArmedForSettle = true
                    lookUpCalSettleStartMs = null
                    dwellProgress = 0f
                    phase = LookDownPhase.PENDING_LOOK_UP_CALIBRATE_SETTLE
                }
            }
            return null
        } else {
            lookUpCalStartMs = null
        }

        val activeWindowUntil = lookUpCalAwaitSecondUntilMs
        if (cfg.lookUpRecalibrateDoubleEnabled && activeWindowUntil != null && nowMs <= activeWindowUntil) {
            val remaining = (activeWindowUntil - nowMs).coerceAtLeast(0L)
            dwellProgress = (remaining.toFloat() / LOOK_UP_DOUBLE_TAP_WINDOW_MS.toFloat()).coerceIn(0f, 1f)
            phase = LookDownPhase.AWAITING_SECOND_LOOK_UP_CALIBRATE
            return null
        }

        // If a quick glance up started and dropped back below trigger before holdMs completed
        // (or double-glance window expired), leave the pending look-up phase immediately so
        // Look-Down, Look-Away, Right-Tilt, and future look-up glances never get stuck.
        if (isLookUpCalPhase(phase)) {
            dwellProgress = 0f
            phase = fallbackPhaseAfterLookUp()
        }
        return null
    }

    private fun fallbackPhaseAfterLookUp(): LookDownPhase = when {
        parkSource != ParkSource.NONE -> parkedPhaseFor(parkSource)
        isClearedPhaseForFallback() -> clearedPhaseFor(clearTrigger)
        else -> LookDownPhase.NORMAL_VIEWING
    }

    private fun isLookUpCalPhase(p: LookDownPhase): Boolean =
        p == LookDownPhase.PENDING_LOOK_UP_CALIBRATE ||
            p == LookDownPhase.AWAITING_SECOND_LOOK_UP_CALIBRATE ||
            p == LookDownPhase.PENDING_LOOK_UP_CALIBRATE_SETTLE

    private fun isClearedPhaseForFallback(): Boolean =
        savedVoltage != null && clearTrigger != ClearTrigger.NONE

    private fun clearLookUpCalState() {
        lookUpCalStartMs = null
        lookUpCalAwaitSecondUntilMs = null
        lookUpCalArmedForSettle = false
        lookUpCalSettleStartMs = null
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

    private fun parkedPhaseFor(source: ParkSource): LookDownPhase = when (source) {
        ParkSource.RIGHT_TILT -> LookDownPhase.PARKED_RIGHT_TILT
        ParkSource.NONE -> LookDownPhase.NORMAL_VIEWING
    }

    private fun clearTimers() {
        pitchClearStartMs = null
        yawClearStartMs = null
        restoreStartMs = null
        lookUpCalStartMs = null
        rightTiltStartMs = null
        dwellProgress = 0f
    }

    private fun snapshot(action: Action): UpdateResult = UpdateResult(
        phase = phase,
        clearTrigger = clearTrigger,
        tintManuallyOff = tintManuallyOff,
        lookUpParked = lookUpParked,
        parkSource = parkSource,
        smoothedRawElevationDeg = smoothedRawDeg,
        relativeElevationDeg = currentRelativeDeg,
        smoothedRawYawDeg = smoothedRawYawDeg,
        relativeYawDeg = currentRelativeYawDeg,
        yawCenterOffsetDeg = yawCenterDeg,
        smoothedRawRollDeg = smoothedRawRollDeg,
        relativeRollDeg = currentRelativeRollDeg,
        dwellProgress = dwellProgress,
        savedVoltageBeforeClear = savedVoltage,
        action = action,
        lookAwayDirection = lookAwayDirection,
        steadyAutoCenterProgress = steadyAutoCenterProgress,
    )

    companion object {
        const val DEFAULT_SMOOTHING_ALPHA = 0.28f
        const val CLEAR_EPSILON = 0.001f
        const val LOOK_UP_DOUBLE_TAP_WINDOW_MS = 1800L
        const val LOOK_UP_SECOND_CONFIRM_MAX_DWELL_MS = 300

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

        /**
         * Normalizes raw SDK pose samples into a unified head roll angle in degrees:
         * `0°` = upright/level, negative = tilting LEFT ear toward left shoulder,
         * positive = tilting RIGHT ear toward right shoulder.
         */
        fun normalizeRollDeg(pose7: FloatArray, deviceType: Int): Float {
            if (pose7.size < 7) return Float.NaN
            return if (deviceType == VitureModels.DEVICE_TYPE_CARINA) {
                val qw = pose7[3].toDouble()
                val qx = pose7[4].toDouble()
                val qy = pose7[5].toDouble()
                val qz = pose7[6].toDouble()
                // In OpenGL Y-up (X right, Y up, Z back), tilting right drops +X below the horizon (rightY < 0).
                val rightY = 2.0 * (qw * qz + qx * qy)
                val upY = 1.0 - 2.0 * (qx * qx + qz * qz)
                wrapAngleDeg(Math.toDegrees(atan2(-rightY, upY)).toFloat())
            } else {
                // Gen1/Gen2 NWU frame (X forward, Y left, Z up): right-hand rule around +X gives right ear down = positive roll.
                wrapAngleDeg(pose7[0])
            }
        }
    }
}
