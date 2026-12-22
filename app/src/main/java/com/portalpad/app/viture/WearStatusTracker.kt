package com.portalpad.app.viture

/**
 * Tracks VITURE Gen2 wear-sensor state transitions (`0` = not worn, `1` = worn).
 *
 * Only schedules an automatic recalibration on a true `0 -> 1` put-on transition, ignoring
 * initial unknown reads (`-1 -> 1`) and duplicate `1 -> 1` updates. Taking the glasses back off
 * (`1 -> 0`) cancels any pending settle timer.
 */
class WearStatusTracker {
    enum class Decision {
        NONE,
        SCHEDULE_RECALIBRATE,
        CANCEL_PENDING,
    }

    private var lastStatus: Int = STATUS_UNKNOWN

    val currentStatus: Int get() = lastStatus

    /** True only when the wear sensor explicitly reports not worn (`0`); unknown (`-1`) stays active. */
    val isNotWorn: Boolean get() = lastStatus == STATUS_NOT_WORN

    fun reset() {
        lastStatus = STATUS_UNKNOWN
    }

    fun onWearStatus(status: Int): Decision {
        if (status != STATUS_NOT_WORN && status != STATUS_WORN) {
            return Decision.NONE
        }
        val prev = lastStatus
        lastStatus = status
        return when {
            prev == STATUS_NOT_WORN && status == STATUS_WORN -> Decision.SCHEDULE_RECALIBRATE
            prev != STATUS_NOT_WORN && status == STATUS_NOT_WORN -> Decision.CANCEL_PENDING
            else -> Decision.NONE
        }
    }

    companion object {
        const val STATUS_UNKNOWN = -1
        const val STATUS_NOT_WORN = 0
        const val STATUS_WORN = 1
        const val SETTLE_DELAY_MS = 1000L
    }
}
