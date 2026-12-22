package com.portalpad.app.viture

/**
 * Delayed retry schedule for transient VITURE USB open / SDK init failures.
 */
object VitureConnectionRetryPolicy {
    const val MAX_RETRIES: Int = 2
    val RETRY_DELAYS_MS: LongArray = longArrayOf(600L, 1500L)

    /**
     * Returns the delay in milliseconds before the next retry attempt, or `null`
     * when retries are exhausted. [failedAttemptIndex] is 0 for the initial attempt,
     * 1 for the first retry, and so on.
     */
    fun nextRetryDelayMs(failedAttemptIndex: Int): Long? {
        if (failedAttemptIndex < 0 || failedAttemptIndex >= MAX_RETRIES) return null
        return RETRY_DELAYS_MS.getOrNull(failedAttemptIndex)
    }
}

/**
 * Thread-safe tracker for VITURE connection attempt IDs and in-flight device names.
 *
 * Every connect attempt receives a monotonically increasing ID. Cancelling (on disconnect,
 * detach, release, or a newer connect attempt) invalidates the previous ID so late
 * callbacks can never overwrite UI state or resurrect a zombie connection.
 */
internal class VitureConnectionCoordinator {
    private val lock = Any()
    private var nextId: Long = 0L
    private var activeAttemptId: Long = 0L
    private var connectingDeviceName: String? = null
    private var activeDeviceName: String? = null
    private var retryDeviceName: String? = null
    private var permissionPromptDeviceName: String? = null
    private var fallbackDeviceName: String? = null

    /**
     * Starts a new connection attempt for [deviceName]. Returns the unique attempt ID,
     * or `0L` if an attempt is already connecting for [deviceName] or it is already connected
     * (unless [allowReplace] is true, e.g. for an explicit retry).
     */
    fun beginAttempt(deviceName: String, allowReplace: Boolean = false): Long = synchronized(lock) {
        if (!allowReplace && (connectingDeviceName == deviceName || activeDeviceName == deviceName)) {
            return@synchronized 0L
        }
        val id = ++nextId
        activeAttemptId = id
        connectingDeviceName = deviceName
        if (retryDeviceName == deviceName) {
            retryDeviceName = null
        }
        id
    }

    /** Returns true only if [attemptId] is still the current non-cancelled attempt. */
    fun isAttemptActive(attemptId: Long): Boolean = synchronized(lock) {
        attemptId != 0L && activeAttemptId == attemptId
    }

    /** Returns true if [deviceName] is currently connecting or connected. */
    fun isConnectingOrConnected(deviceName: String): Boolean = synchronized(lock) {
        connectingDeviceName == deviceName || activeDeviceName == deviceName
    }

    fun isConnecting(deviceName: String): Boolean = synchronized(lock) {
        connectingDeviceName == deviceName
    }

    /**
     * Marks [attemptId] as connected to [deviceName]. Returns `false` if [attemptId]
     * was cancelled or superseded in the meantime.
     */
    fun markConnected(attemptId: Long, deviceName: String): Boolean = synchronized(lock) {
        if (attemptId == 0L || activeAttemptId != attemptId) return@synchronized false
        activeDeviceName = deviceName
        true
    }

    /**
     * Clears the in-flight connecting marker only when [attemptId] still owns it,
     * so a cancelled attempt cannot clobber a newer attempt's state.
     */
    fun finishConnecting(attemptId: Long) = synchronized(lock) {
        if (activeAttemptId == attemptId) {
            connectingDeviceName = null
        }
    }

    /** Records that a delayed retry is scheduled for [deviceName]. */
    fun scheduleRetry(attemptId: Long, deviceName: String): Boolean = synchronized(lock) {
        if (attemptId == 0L || activeAttemptId != attemptId) return@synchronized false
        retryDeviceName = deviceName
        true
    }

    /** Returns true if a scheduled retry for [deviceName] is still valid and consumes it. */
    fun consumeRetry(deviceName: String): Boolean = synchronized(lock) {
        if (retryDeviceName != deviceName) return@synchronized false
        retryDeviceName = null
        true
    }

    fun clearRetry() = synchronized(lock) {
        retryDeviceName = null
    }

    fun setPermissionPromptDevice(deviceName: String?) = synchronized(lock) {
        permissionPromptDeviceName = deviceName
    }

    fun clearPermissionPromptIfMatches(deviceName: String) = synchronized(lock) {
        if (permissionPromptDeviceName == deviceName) {
            permissionPromptDeviceName = null
        }
    }

    fun getPermissionPromptDevice(): String? = synchronized(lock) { permissionPromptDeviceName }

    fun setFallbackDevice(deviceName: String?) = synchronized(lock) {
        fallbackDeviceName = deviceName
    }

    fun clearFallbackIfMatches(deviceName: String) = synchronized(lock) {
        if (fallbackDeviceName == deviceName) {
            fallbackDeviceName = null
        }
    }

    fun getFallbackDevice(): String? = synchronized(lock) { fallbackDeviceName }

    /**
     * Invalidates any active/connecting attempt, clears device tracking, and advances
     * the generation counter so previously issued attempt IDs can never match again.
     */
    fun cancelAll(): Long = synchronized(lock) {
        val invalidated = ++nextId
        activeAttemptId = 0L
        connectingDeviceName = null
        activeDeviceName = null
        retryDeviceName = null
        permissionPromptDeviceName = null
        fallbackDeviceName = null
        invalidated
    }

    /**
     * Returns true when a USB detach for [deviceName] should trigger a full disconnect,
     * covering early unplugs before `activeDevice` is assigned as well as pending retries.
     */
    fun shouldDisconnectOnDetach(deviceName: String): Boolean = synchronized(lock) {
        deviceName == activeDeviceName ||
            deviceName == connectingDeviceName ||
            deviceName == retryDeviceName
    }

    /** Clears pending permission/fallback markers for [deviceName] on detach. */
    fun onDetach(deviceName: String): Boolean = synchronized(lock) {
        if (permissionPromptDeviceName == deviceName) {
            permissionPromptDeviceName = null
        }
        if (fallbackDeviceName == deviceName) {
            fallbackDeviceName = null
        }
        val shouldDisconnect = deviceName == activeDeviceName ||
            deviceName == connectingDeviceName ||
            deviceName == retryDeviceName
        if (shouldDisconnect) {
            retryDeviceName = null
        }
        shouldDisconnect
    }
}
