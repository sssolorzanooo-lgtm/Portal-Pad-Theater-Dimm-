package com.portalpad.app.viture

import kotlin.math.abs

/**
 * Detects a simultaneous Volume Up + Volume Down press while PortalPad is open and in view.
 *
 * Pure Kotlin (no Android framework dependency) so chord timing and edge cases are directly
 * unit-testable. Single volume presses pass straight through; once both buttons are pressed
 * within [chordWindowMs], the chord fires once and suppresses repeats/releases until both keys
 * are lifted.
 */
class VolumeChordDetector(
    private val chordWindowMs: Long = DEFAULT_CHORD_WINDOW_MS,
) {
    enum class Result {
        /** Pass the event through to normal system volume handling. */
        PASS_THROUGH,
        /** Swallow the event as part of an active chord without re-firing. */
        CONSUMED,
        /** Chord just triggered: swallow the event and run recalibration once. */
        TRIGGERED,
    }

    private var upDownAtMs: Long? = null
    private var downDownAtMs: Long? = null
    private var chordConsumingUp: Boolean = false
    private var chordConsumingDown: Boolean = false

    fun reset() {
        upDownAtMs = null
        downDownAtMs = null
        chordConsumingUp = false
        chordConsumingDown = false
    }

    fun onKeyEvent(
        keyCode: Int,
        action: Int,
        eventTimeMs: Long,
        repeatCount: Int = 0,
    ): Result {
        val isUpKey = keyCode == KEYCODE_VOLUME_UP
        val isDownKey = keyCode == KEYCODE_VOLUME_DOWN
        if (!isUpKey && !isDownKey) {
            return Result.PASS_THROUGH
        }

        if (action == ACTION_DOWN) {
            if (repeatCount > 0) {
                val consuming = if (isUpKey) chordConsumingUp else chordConsumingDown
                return if (consuming) Result.CONSUMED else Result.PASS_THROUGH
            }
            if (isUpKey) {
                upDownAtMs = eventTimeMs
                val otherDownAt = downDownAtMs
                if (!chordConsumingUp && !chordConsumingDown &&
                    otherDownAt != null &&
                    abs(eventTimeMs - otherDownAt) <= chordWindowMs
                ) {
                    chordConsumingUp = true
                    chordConsumingDown = true
                    return Result.TRIGGERED
                }
                return if (chordConsumingUp) Result.CONSUMED else Result.PASS_THROUGH
            } else {
                downDownAtMs = eventTimeMs
                val otherDownAt = upDownAtMs
                if (!chordConsumingUp && !chordConsumingDown &&
                    otherDownAt != null &&
                    abs(eventTimeMs - otherDownAt) <= chordWindowMs
                ) {
                    chordConsumingUp = true
                    chordConsumingDown = true
                    return Result.TRIGGERED
                }
                return if (chordConsumingDown) Result.CONSUMED else Result.PASS_THROUGH
            }
        }

        if (action == ACTION_UP) {
            return if (isUpKey) {
                upDownAtMs = null
                val wasConsumed = chordConsumingUp
                chordConsumingUp = false
                if (wasConsumed) Result.CONSUMED else Result.PASS_THROUGH
            } else {
                downDownAtMs = null
                val wasConsumed = chordConsumingDown
                chordConsumingDown = false
                if (wasConsumed) Result.CONSUMED else Result.PASS_THROUGH
            }
        }

        return Result.PASS_THROUGH
    }

    companion object {
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val DEFAULT_CHORD_WINDOW_MS = 250L
    }
}
