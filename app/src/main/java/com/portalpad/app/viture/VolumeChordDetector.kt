package com.portalpad.app.viture

/**
 * Detects a quick triple press of Volume Up (3 presses within [tripleTapWindowMs]) while PortalPad
 * is open and in view on the phone.
 *
 * Pure Kotlin (no Android framework dependency) so timing and edge cases are directly unit-testable.
 * Key repeats (holding Volume Up to raise volume), Volume Down presses, and key releases always
 * pass straight through. Once the 3rd fresh press arrives inside the window, timestamps clear so
 * a stray 4th tap does not re-trigger.
 */
class VolumeChordDetector(
    private val tripleTapWindowMs: Long = DEFAULT_TRIPLE_TAP_WINDOW_MS,
) {
    enum class Result {
        /** Pass the event through to normal system volume handling. */
        PASS_THROUGH,
        /** Swallow the event without re-firing. */
        CONSUMED,
        /** Triple Volume Up just triggered: swallow this event and run recalibration once. */
        TRIGGERED,
    }

    private val upPressTimestampsMs = ArrayDeque<Long>()

    fun reset() {
        upPressTimestampsMs.clear()
    }

    fun onKeyEvent(
        keyCode: Int,
        action: Int,
        eventTimeMs: Long,
        repeatCount: Int = 0,
    ): Result {
        if (keyCode != KEYCODE_VOLUME_UP || action != ACTION_DOWN || repeatCount > 0) {
            return Result.PASS_THROUGH
        }

        // Guard against non-monotonic timestamps from synthetic or resumed streams.
        val last = upPressTimestampsMs.lastOrNull()
        if (last != null && eventTimeMs < last) {
            upPressTimestampsMs.clear()
        }

        val cutoff = eventTimeMs - tripleTapWindowMs
        while (upPressTimestampsMs.isNotEmpty() && upPressTimestampsMs.first() < cutoff) {
            upPressTimestampsMs.removeFirst()
        }

        upPressTimestampsMs.addLast(eventTimeMs)
        if (upPressTimestampsMs.size >= REQUIRED_TAPS) {
            upPressTimestampsMs.clear()
            return Result.TRIGGERED
        }
        return Result.PASS_THROUGH
    }

    companion object {
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val REQUIRED_TAPS = 3
        const val DEFAULT_TRIPLE_TAP_WINDOW_MS = 1100L
    }
}
