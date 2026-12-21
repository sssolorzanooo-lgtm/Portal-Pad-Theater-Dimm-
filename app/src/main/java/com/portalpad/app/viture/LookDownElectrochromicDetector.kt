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
        data class EnterLookUpPark(val savedVoltage: Float) : Action
        data class ExitLookUpPark(val targetVoltage: Float, val writeFilm: Boolean = true) : Action
    }

    data class UpdateResult(
        val phase: LookDownPhase,
        val clearTrigger: ClearTrigger,
        val tintManuallyOff: Boolean,
        val lookUpParked: Boolean,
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
    private var lookUpStartMs: Long? = null
    private var lookUpAwaitSecondUntilMs: Long? = null
    private var lastTriggerForRestore: ClearTrigger = ClearTrigger.NONE
    private var dwellProgress: Float = 0f
    private var savedVoltage: Float? = null
    private var lookUpParked: Boolean = false
    private var lookUpArmed: Boolean = true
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
    val isLookUpParked: Boolean get() = lookUpParked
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
        lookUpParked = false
        lookUpArmed = true
        lookUpAwaitSecondUntilMs = null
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
            lookUpAwaitSecondUntilMs = null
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
     * Called when all three gestures (Look-Down, Look-Away, Look-Up) are disabled.
     * Restores saved tint / exits Look-Up park immediately if active.
     */
    fun onDisabled(): UpdateResult {
        val restoreVoltage = savedVoltage?.takeIf { !tintManuallyOff && it > CLEAR_EPSILON }
        val action = when {
            lookUpParked -> Action.ExitLookUpPark(
                targetVoltage = restoreVoltage ?: 0f,
                writeFilm = restoreVoltage != null,
            )
            restoreVoltage != null && isClearedPhase(phase) -> Action.RestoreFilm(restoreVoltage)
            else -> Action.None
        }
        clearTrigger = ClearTrigger.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        clearTimers()
        savedVoltage = null
        lookUpParked = false
        lookUpArmed = true
        lookUpAwaitSecondUntilMs = null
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

    /** Called when Look-Up double-tap setting toggles; clears any pending confirmation window. */
    fun onLookUpDoubleTapSettingChanged(): UpdateResult {
        lookUpAwaitSecondUntilMs = null
        lookUpStartMs = null
        if (phase == LookDownPhase.AWAITING_SECOND_LOOK_UP || phase == LookDownPhase.PENDING_LOOK_UP) {
            dwellProgress = 0f
            phase = when {
                tintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                lookUpParked -> LookDownPhase.PARKED_LOOK_UP
                else -> LookDownPhase.NORMAL_VIEWING
            }
        }
        return snapshot(Action.None)
    }

    /** Called when Look-Up Toggle Mode is disabled; exits park immediately so screen isn't stranded. */
    fun onLookUpDisabled(): UpdateResult {
        lookUpStartMs = null
        lookUpAwaitSecondUntilMs = null
        lookUpArmed = true
        if (!lookUpParked) {
            if (phase == LookDownPhase.PENDING_LOOK_UP || phase == LookDownPhase.AWAITING_SECOND_LOOK_UP) {
                dwellProgress = 0f
                phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
            }
            return snapshot(Action.None)
        }
        return exitLookUpParkInternal(writeFilm = !tintManuallyOff)
    }

    /** Manual one-tap exit from Look-Up parked mode (e.g., from Settings "Resume now" button or 4-finger tap). */
    fun resumeFromLookUpPark(): UpdateResult {
        if (!lookUpParked) return snapshot(Action.None)
        return exitLookUpParkInternal(writeFilm = !tintManuallyOff)
    }

    /** Manual entry into Look-Up parked mode (e.g., via 4-finger trackpad or air mouse tap). */
    fun enterLookUpParkManually(currentFilmVoltage: Float): UpdateResult {
        if (lookUpParked) return snapshot(Action.None)
        val saveVoltage = if (tintManuallyOff || currentFilmVoltage <= CLEAR_EPSILON) {
            0f
        } else {
            currentFilmVoltage.coerceIn(0f, 1f)
        }
        lookUpParked = true
        lookUpArmed = false
        lookUpStartMs = null
        lookUpAwaitSecondUntilMs = null
        pitchClearStartMs = null
        yawClearStartMs = null
        restoreStartMs = null
        clearTrigger = ClearTrigger.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        savedVoltage = if (saveVoltage > CLEAR_EPSILON) saveVoltage else null
        dwellProgress = 1f
        phase = LookDownPhase.PARKED_LOOK_UP
        return snapshot(Action.EnterLookUpPark(savedVoltage = saveVoltage))
    }

    private fun exitLookUpParkInternal(writeFilm: Boolean): UpdateResult {
        val restoreVoltage = savedVoltage?.takeIf { it > CLEAR_EPSILON } ?: 0f
        lookUpParked = false
        lookUpArmed = false
        lookUpAwaitSecondUntilMs = null
        savedVoltage = null
        clearTrigger = ClearTrigger.NONE
        lastTriggerForRestore = ClearTrigger.NONE
        clearTimers()
        phase = if (tintManuallyOff) LookDownPhase.PAUSED_TINT_OFF else LookDownPhase.NORMAL_VIEWING
        return snapshot(
            Action.ExitLookUpPark(
                targetVoltage = restoreVoltage,
                writeFilm = writeFilm && restoreVoltage > CLEAR_EPSILON,
            ),
        )
    }

    /**
     * Called when the user manually changes tint via the physical glasses button or app slider.
     *
     * - Turning tint OFF (`<= 0`): pauses auto-clear completely (`PAUSED_TINT_OFF`) and cancels
     *   any pending restore so the glasses stay clear until the user explicitly turns tint back ON.
     * - Turning tint ON (`> 0`): clears the manual-off lock and resumes gestures. If Look-Up was
     *   parked, exits the parked layout while honoring the user's new manual tint voltage.
     */
    fun onManualFilmChanged(newVoltage: Float): UpdateResult {
        val clamped = newVoltage.coerceIn(0f, 1f)
        if (clamped <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            lastTriggerForRestore = ClearTrigger.NONE
            clearTimers()
            lookUpParked = false
            lookUpArmed = true
            lookUpAwaitSecondUntilMs = null
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            phase = LookDownPhase.PAUSED_TINT_OFF
            return snapshot(Action.None)
        } else {
            val wasLookUpParked = lookUpParked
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
            lookUpParked = false
            lookUpArmed = !wasLookUpParked
            lookUpAwaitSecondUntilMs = null
            phase = LookDownPhase.NORMAL_VIEWING
            // Never immediately override the user turning tint back on, but keep each axis independent.
            rearmPitchWhenSafe = pitchActive
            rearmYawWhenSafe = yawActive
            return snapshot(
                if (wasLookUpParked) {
                    Action.ExitLookUpPark(targetVoltage = clamped, writeFilm = false)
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
        val anyEnabled = cfg.autoClearEnabled || cfg.lookAwayEnabled || cfg.lookUpToggleEnabled

        if (!anyEnabled) {
            return onDisabled()
        }

        // Strict hardware-button / manual tint-off gate: never trigger or restore while tint is off.
        if (tintManuallyOff) {
            phase = if (lookUpParked) LookDownPhase.PARKED_LOOK_UP else LookDownPhase.PAUSED_TINT_OFF
            clearTrigger = ClearTrigger.NONE
            clearTimers()
            return snapshot(Action.None)
        }

        // Unknown/unreadable tint level right after reconnect: keep tracking pose, don't pause or clear.
        if (currentFilmVoltage < 0f && !isClearedPhase(phase) && !lookUpParked) {
            if (phase == LookDownPhase.IDLE || phase == LookDownPhase.PAUSED_TINT_OFF) {
                phase = LookDownPhase.NORMAL_VIEWING
            }
            clearTimers()
            return snapshot(Action.None)
        }

        val filmVoltage = currentFilmVoltage.coerceIn(0f, 1f)

        // If tint is already off on the glasses outside our own cleared/parked state, pause automatically.
        if (!isClearedPhase(phase) && !lookUpParked && filmVoltage <= CLEAR_EPSILON) {
            tintManuallyOff = true
            savedVoltage = null
            clearTrigger = ClearTrigger.NONE
            clearTimers()
            rearmPitchWhenSafe = false
            rearmYawWhenSafe = false
            lookUpArmed = true
            phase = LookDownPhase.PAUSED_TINT_OFF
            return snapshot(Action.None)
        }

        if (phase == LookDownPhase.IDLE || phase == LookDownPhase.PAUSED_TINT_OFF) {
            phase = if (lookUpParked) LookDownPhase.PARKED_LOOK_UP else LookDownPhase.NORMAL_VIEWING
        }

        // Expire the second-glance window if no second upward glance has started before deadline.
        val awaitUntil = lookUpAwaitSecondUntilMs
        if (awaitUntil != null && lookUpStartMs == null && nowMs > awaitUntil) {
            lookUpAwaitSecondUntilMs = null
            if (phase == LookDownPhase.AWAITING_SECOND_LOOK_UP) {
                dwellProgress = 0f
                phase = LookDownPhase.NORMAL_VIEWING
            }
        }

        // Re-arm Look-Up latch only after returning below lookUpRearmAngleDeg.
        if (!lookUpArmed && relPitch <= cfg.lookUpRearmAngleDeg) {
            lookUpArmed = true
        }

        val lookUpCandidate = cfg.lookUpToggleEnabled && lookUpArmed && relPitch >= cfg.lookUpAngleTriggerDeg

        // While parked in Look-Up mode, Look-Down & Look-Away yield completely so looking straight
        // or down never fights the parked state. Only a SINGLE armed Look-Up exits park mode.
        if (lookUpParked) {
            pitchClearStartMs = null
            yawClearStartMs = null
            restoreStartMs = null
            lookUpAwaitSecondUntilMs = null
            if (lookUpCandidate) {
                val start = lookUpStartMs ?: nowMs.also { lookUpStartMs = it }
                val elapsed = (nowMs - start).coerceAtLeast(0L)
                dwellProgress = (elapsed.toFloat() / cfg.lookUpTriggerDwellMs.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.PENDING_LOOK_UP
                if (elapsed >= cfg.lookUpTriggerDwellMs) {
                    return snapshot(exitLookUpParkInternal(writeFilm = true).action)
                }
            } else {
                lookUpStartMs = null
                dwellProgress = 0f
                phase = LookDownPhase.PARKED_LOOK_UP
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
            if (lookUpCandidate) {
                pitchClearStartMs = null
                yawClearStartMs = null
                val confirmingSecond = cfg.lookUpDoubleTapEnabled && lookUpAwaitSecondUntilMs != null
                val requiredDwellMs = if (confirmingSecond) {
                    minOf(cfg.lookUpTriggerDwellMs, LOOK_UP_SECOND_CONFIRM_MAX_DWELL_MS)
                } else {
                    cfg.lookUpTriggerDwellMs
                }
                val start = lookUpStartMs ?: nowMs.also { lookUpStartMs = it }
                val elapsed = (nowMs - start).coerceAtLeast(0L)
                dwellProgress = (elapsed.toFloat() / requiredDwellMs.toFloat()).coerceIn(0f, 1f)
                phase = LookDownPhase.PENDING_LOOK_UP
                if (elapsed >= requiredDwellMs) {
                    if (cfg.lookUpDoubleTapEnabled && !confirmingSecond) {
                        // First glance complete: arm the 1.8s double-tap window and wait for re-arm + 2nd glance.
                        lookUpAwaitSecondUntilMs = nowMs + LOOK_UP_DOUBLE_TAP_WINDOW_MS
                        lookUpArmed = false
                        lookUpStartMs = null
                        dwellProgress = 1f
                        phase = LookDownPhase.AWAITING_SECOND_LOOK_UP
                    } else {
                        lookUpParked = true
                        lookUpArmed = false
                        lookUpStartMs = null
                        lookUpAwaitSecondUntilMs = null
                        savedVoltage = filmVoltage
                        clearTrigger = ClearTrigger.NONE
                        lastTriggerForRestore = ClearTrigger.NONE
                        dwellProgress = 1f
                        phase = LookDownPhase.PARKED_LOOK_UP
                        action = Action.EnterLookUpPark(savedVoltage = filmVoltage)
                    }
                }
                return snapshot(action)
            } else {
                lookUpStartMs = null
                val activeWindowUntil = lookUpAwaitSecondUntilMs
                if (cfg.lookUpToggleEnabled && cfg.lookUpDoubleTapEnabled &&
                    activeWindowUntil != null && nowMs <= activeWindowUntil && !downCandidate && !awayCandidate
                ) {
                    val remaining = (activeWindowUntil - nowMs).coerceAtLeast(0L)
                    dwellProgress = (remaining.toFloat() / LOOK_UP_DOUBLE_TAP_WINDOW_MS.toFloat()).coerceIn(0f, 1f)
                    phase = LookDownPhase.AWAITING_SECOND_LOOK_UP
                    return snapshot(Action.None)
                }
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
        lookUpStartMs = null
        dwellProgress = 0f
    }

    private fun snapshot(action: Action): UpdateResult = UpdateResult(
        phase = phase,
        clearTrigger = clearTrigger,
        tintManuallyOff = tintManuallyOff,
        lookUpParked = lookUpParked,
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
    }
}
