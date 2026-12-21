package com.portalpad.app.viture

import android.util.Log

/**
 * Safe JNI wrapper around `libportalpad_viture.so` (which links against the official
 * VITURE `libglasses.so`). Fails closed on non-arm64 ABIs or JVM unit tests without crashing.
 */
object VitureSdkBridge {
    private const val TAG = "VitureSdkBridge"

    val isAvailable: Boolean = try {
        System.loadLibrary("portalpad_viture")
        true
    } catch (t: Throwable) {
        Log.w(TAG, "VITURE native SDK unavailable on this ABI/runtime: ${t.message}")
        false
    }

    fun getVersion(): String = if (isAvailable) runCatching { nativeGetVersion() }.getOrDefault("") else ""

    fun isProductIdValid(pid: Int): Boolean =
        if (isAvailable) runCatching { nativeIsProductIdValid(pid) }.getOrDefault(false) else false

    fun isProductSupportNativeDof(pid: Int): Boolean =
        if (isAvailable) runCatching { nativeIsProductSupportNativeDof(pid) }.getOrDefault(false) else false

    fun getMarketName(pid: Int): String =
        if (isAvailable) runCatching { nativeGetMarketName(pid) }.getOrDefault("") else ""

    fun open(pid: Int, fd: Int): Int =
        if (isAvailable) runCatching { nativeOpen(pid, fd) }.getOrDefault(-99) else -99

    fun close() {
        if (isAvailable) runCatching { nativeClose() }
    }

    fun getDeviceType(): Int =
        if (isAvailable) runCatching { nativeGetDeviceType() }.getOrDefault(-1) else -1

    fun getMaxFilmLevel(): Int =
        if (isAvailable) runCatching { nativeGetMaxFilmLevel() }.getOrDefault(0) else 0

    fun readFilmVoltage(): Float =
        if (isAvailable) runCatching { nativeReadFilmVoltage() }.getOrDefault(-1f) else -1f

    fun setFilmVoltage(voltage: Float): Int =
        if (isAvailable) runCatching { nativeSetFilmVoltage(voltage) }.getOrDefault(-99) else -99

    fun getCachedFilmVoltage(): Float =
        if (isAvailable) runCatching { nativeGetCachedFilmVoltage() }.getOrDefault(-1f) else -1f

    fun getFilmSequence(): Long =
        if (isAvailable) runCatching { nativeGetFilmSequence() }.getOrDefault(0L) else 0L

    /** Returns `0` (not worn), `1` (worn), or `-1` (unknown / unsupported on this model). */
    fun getWearStatus(): Int =
        if (isAvailable) runCatching { nativeGetWearStatus() }.getOrDefault(-1) else -1

    fun getWearSequence(): Long =
        if (isAvailable) runCatching { nativeGetWearSequence() }.getOrDefault(0L) else 0L

    fun openImu(): Int =
        if (isAvailable) runCatching { nativeOpenImu() }.getOrDefault(-99) else -99

    fun closeImu(): Int =
        if (isAvailable) runCatching { nativeCloseImu() }.getOrDefault(-99) else -99

    /**
     * Returns `[d0..d6, deviceType, sequenceLow24]` or null if no pose sample has arrived yet.
     */
    fun getPoseSnapshot(): FloatArray? =
        if (isAvailable) runCatching { nativeGetPoseSnapshot() }.getOrNull() else null

    private external fun nativeGetVersion(): String
    private external fun nativeIsProductIdValid(pid: Int): Boolean
    private external fun nativeIsProductSupportNativeDof(pid: Int): Boolean
    private external fun nativeGetMarketName(pid: Int): String
    private external fun nativeOpen(pid: Int, fd: Int): Int
    private external fun nativeClose()
    private external fun nativeGetDeviceType(): Int
    private external fun nativeGetMaxFilmLevel(): Int
    private external fun nativeReadFilmVoltage(): Float
    private external fun nativeSetFilmVoltage(voltage: Float): Int
    private external fun nativeGetCachedFilmVoltage(): Float
    private external fun nativeGetFilmSequence(): Long
    private external fun nativeGetWearStatus(): Int
    private external fun nativeGetWearSequence(): Long
    private external fun nativeOpenImu(): Int
    private external fun nativeCloseImu(): Int
    private external fun nativeGetPoseSnapshot(): FloatArray?
}
