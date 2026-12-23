package com.portalpad.app.viture

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import com.portalpad.app.data.PreferencesRepository
import com.portalpad.app.data.SideModeConfig
import com.portalpad.app.data.TheaterModeConfig
import com.portalpad.app.service.BoundShellBackend
import com.portalpad.app.service.MediaController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * App-scoped controller managing VITURE USB connection, electrochromic lens tint
 * control, and IMU-driven Look-Down / Look-Away / Look-Up gestures.
 *
 * Completely dormant when non-VITURE displays (XREAL, HDMI monitors, TVs) are used.
 */
class VitureGlassesController(
    private val context: Context,
    private val prefs: PreferencesRepository,
    private val scope: CoroutineScope,
    private val privilegedBackendProvider: () -> BoundShellBackend? = { null },
    private val privilegedModeActiveProvider: () -> Boolean = { false },
    private val media: MediaController? = null,
    private val onExternalToast: ((String, Long) -> Unit)? = null,
) {
    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    // Dedicated single thread serializes all USB/SDK calls so open/close/setFilm/IMU never race.
    private val sdkExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VitureSdkThread").apply { isDaemon = true }
    }
    private val sdkDispatcher = sdkExecutor.asCoroutineDispatcher()

    private val detector = LookDownElectrochromicDetector()
    private val detectorLock = Any()
    private val wearTracker = WearStatusTracker()
    private val volumeChordDetector = VolumeChordDetector()
    private val _state = MutableStateFlow(VitureRuntimeState(sdkAvailable = VitureSdkBridge.isAvailable))
    val state: StateFlow<VitureRuntimeState> = _state.asStateFlow()

    private val connectionCoordinator = VitureConnectionCoordinator()
    private val configLoadedDeferred = CompletableDeferred<Unit>()
    @Volatile private var configLoaded: Boolean = false
    @Volatile private var headGesturesEnabled: Boolean = true
    @Volatile private var pendingCalibrationBaselineCapture: Boolean = false
    @Volatile private var currentConfig: VitureElectrochromicConfig = VitureElectrochromicConfig()
    @Volatile private var activeDevice: UsbDevice? = null
    @Volatile private var activeConnection: UsbDeviceConnection? = null
    @Volatile private var lastObservedFilmSeq: Long = -1L
    @Volatile private var lastObservedWearSeq: Long = -1L
    @Volatile private var lastPositiveFilmVoltage: Float? = null
    @Volatile private var lastSentFilmVoltage: Float = 0f
    @Volatile private var lastSentFilmAtMs: Long = 0L
    @Volatile private var recalibrateGraceUntilMs: Long = 0L
    @Volatile private var filmVoltageReadable: Boolean = false
    @Volatile private var filmVoltageConfirmed: Boolean = false
    @Volatile private var silentGrantInFlight: Boolean = false
    @Volatile private var pendingPopupAfterSilentGrant: Boolean = false
    @Volatile private var started: Boolean = false
    @Volatile private var lookUpParkRequested: Boolean = false
    @Volatile private var clearLayoutRequested: Boolean = false
    @Volatile private var activeClearDockTarget: Pair<com.portalpad.app.data.SideCorner, Int>? = null
    private val layoutMutex = Mutex()
    private var lookUpSnapshot: LookUpParkSnapshot? = null
    private var clearLayoutSnapshot: ClearLayoutSnapshot? = null

    val hasActiveGestureLayout: Boolean
        get() = lookUpParkRequested || clearLayoutRequested || lookUpSnapshot != null || clearLayoutSnapshot != null

    private data class ClearLayoutSnapshot(
        val prevSideMode: SideModeConfig,
        val prevTheaterMode: TheaterModeConfig,
        val prevScreenSizePct: Int,
    )

    private data class LookUpParkSnapshot(
        val source: ParkSource,
        val prevSideMode: SideModeConfig,
        val prevTheaterMode: TheaterModeConfig,
        val prevScreenSizePct: Int,
        val pausedPackages: List<String>,
        val didMuteAudio: Boolean,
        val prevRawVolume: Int,
    )

    private var pollJob: Job? = null
    private var configJob: Job? = null
    private var silentGrantTimeoutJob: Job? = null
    private var retryJob: Job? = null
    private var wearRecalibrateJob: Job? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (device != null && isSupportedViture(device)) {
                        connectionCoordinator.clearPermissionPromptIfMatches(device.deviceName)
                        cancelGraceFallbackTimer()
                        if (granted) {
                            connectToDevice(device)
                        } else {
                            _state.update {
                                it.copy(
                                    connectionStatus = VitureConnectionStatus.DISCONNECTED,
                                    productId = device.productId,
                                    marketName = resolveMarketName(device.productId),
                                    statusMessage = "USB permission denied — tap Connect to retry.",
                                )
                            }
                        }
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    if (device != null && isSupportedViture(device)) {
                        Log.i(TAG, "VITURE USB attached: PID=0x${device.productId.toString(16)}")
                        onUsbDeviceAttached(device)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (device != null) {
                        val hadFallback = connectionCoordinator.getFallbackDevice() == device.deviceName
                        val shouldDisconnect = connectionCoordinator.onDetach(device.deviceName) ||
                            activeDevice?.deviceName == device.deviceName
                        if (hadFallback) {
                            cancelGraceFallbackTimer()
                        }
                        if (shouldDisconnect) {
                            Log.i(TAG, "VITURE USB detached: PID=0x${device.productId.toString(16)}")
                            disconnect("VITURE glasses disconnected")
                        }
                    }
                }
            }
        }
    }

    /** Registers USB receivers, loads saved preferences first, then performs an initial device scan. */
    fun start() {
        if (started) return
        started = true

        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(usbReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(usbReceiver, filter)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register USB receiver: ${t.message}")
        }

        configJob = scope.launch {
            var isFirstEmission = true
            try {
                prefs.vitureElectrochromicConfig.collectLatest { incoming ->
                    val sanitized = incoming.sanitized()
                    val prev = currentConfig
                    currentConfig = sanitized
                    if (isFirstEmission) {
                        isFirstEmission = false
                        configLoaded = true
                        configLoadedDeferred.complete(Unit)
                        // Silent scan only AFTER saved settings are loaded so IMU state is accurate.
                        if (started) {
                            scanAndConnect(requestPermissionIfMissing = false)
                        }
                    } else {
                        handleConfigTransition(prev, sanitized)
                    }
                }
            } finally {
                if (!configLoaded) {
                    configLoaded = true
                    configLoadedDeferred.complete(Unit)
                }
            }
        }
    }

    /** Scans connected USB devices for supported VITURE glasses. */
    fun scanAndConnect(requestPermissionIfMissing: Boolean = true) {
        if (!VitureSdkBridge.isAvailable) {
            _state.update {
                it.copy(
                    sdkAvailable = false,
                    connectionStatus = VitureConnectionStatus.DISCONNECTED,
                    statusMessage = "VITURE SDK requires an arm64-v8a Android device.",
                )
            }
            return
        }
        val mgr = usbManager ?: return
        val device = mgr.deviceList.values.firstOrNull { isSupportedViture(it) }
        if (device == null) {
            if (activeDevice != null) {
                disconnect()
            } else {
                _state.update {
                    it.copy(
                        connectionStatus = VitureConnectionStatus.DISCONNECTED,
                        productId = null,
                        marketName = null,
                        statusMessage = null,
                    )
                }
            }
            return
        }

        // Already connected or connecting to this exact device.
        if (connectionCoordinator.isConnecting(device.deviceName) ||
            (activeDevice?.deviceName == device.deviceName && _state.value.isConnected)
        ) {
            return
        }

        if (mgr.hasPermission(device)) {
            cancelGraceFallbackTimer()
            if (requestPermissionIfMissing) {
                cancelPendingRetry()
            }
            connectToDevice(device, retryAttempt = 0)
        } else if (privilegedBackendProvider()?.isReady == true) {
            cancelGraceFallbackTimer()
            attemptSilentGrantThenConnect(device, requestPopupIfMissing = requestPermissionIfMissing)
        } else if (privilegedModeActiveProvider() && requestPermissionIfMissing) {
            scheduleGraceFallbackTimer(device)
        } else if (requestPermissionIfMissing) {
            requestUsbPermissionPopup(mgr, device)
        } else {
            _state.update {
                it.copy(
                    connectionStatus = VitureConnectionStatus.DISCONNECTED,
                    productId = device.productId,
                    marketName = resolveMarketName(device.productId),
                    statusMessage = "VITURE detected — tap Connect to allow USB control.",
                )
            }
        }
    }

    /**
     * Handles a VITURE plug-in delivered via [VitureUsbAttachActivity] or runtime broadcast.
     *
     * When Shizuku/Root mode is active, the instant OS attach handler is disabled so this
     * path runs first: it tries the silent privileged grant (plus persistent default save),
     * waits briefly if the helper is still binding, and automatically falls back to Android's
     * USB permission prompt if silent grant cannot complete.
     */
    fun onUsbDeviceAttached(device: UsbDevice) {
        if (!VitureSdkBridge.isAvailable || !isSupportedViture(device)) return
        if (connectionCoordinator.isConnecting(device.deviceName) ||
            (activeDevice?.deviceName == device.deviceName && _state.value.isConnected)
        ) {
            return
        }
        val mgr = usbManager ?: return
        if (mgr.hasPermission(device)) {
            cancelGraceFallbackTimer()
            cancelPendingRetry()
            Log.i(TAG, "VITURE attached with permission granted: PID=0x${device.productId.toString(16)}")
            connectToDevice(device, retryAttempt = 0)
        } else if (privilegedBackendProvider()?.isReady == true) {
            cancelGraceFallbackTimer()
            attemptSilentGrantThenConnect(device, requestPopupIfMissing = true)
        } else if (privilegedModeActiveProvider()) {
            scheduleGraceFallbackTimer(device)
        } else {
            // In standard (NONE) mode, Android's USB_DEVICE_ATTACHED handler owns the
            // "Always open" prompt, so don't stack a duplicate dialog on top of it.
            _state.update {
                it.copy(
                    connectionStatus = VitureConnectionStatus.DISCONNECTED,
                    productId = device.productId,
                    marketName = resolveMarketName(device.productId),
                    statusMessage = "VITURE detected — tap Connect to allow USB control.",
                )
            }
        }
    }

    /** Retries silent USB grant/connection when Shizuku or Root finishes binding. */
    fun onPrivilegedBackendReady() {
        if (!started || !VitureSdkBridge.isAvailable) return
        val mgr = usbManager ?: return
        val device = mgr.deviceList.values.firstOrNull { isSupportedViture(it) } ?: return
        if (connectionCoordinator.isConnecting(device.deviceName) ||
            (activeDevice?.deviceName == device.deviceName && _state.value.isConnected)
        ) {
            cancelGraceFallbackTimer()
            return
        }
        val hadPendingAttachFallback = connectionCoordinator.getFallbackDevice() == device.deviceName
        cancelGraceFallbackTimer()
        if (mgr.hasPermission(device)) {
            connectToDevice(device, retryAttempt = 0)
        } else {
            attemptSilentGrantThenConnect(
                device = device,
                requestPopupIfMissing = hadPendingAttachFallback,
            )
        }
    }

    private fun scheduleGraceFallbackTimer(device: UsbDevice) {
        if (connectionCoordinator.getFallbackDevice() == device.deviceName && silentGrantTimeoutJob?.isActive == true) {
            return
        }
        cancelGraceFallbackTimer()
        connectionCoordinator.setFallbackDevice(device.deviceName)
        _state.update {
            it.copy(
                connectionStatus = VitureConnectionStatus.CONNECTING,
                productId = device.productId,
                marketName = resolveMarketName(device.productId),
                statusMessage = "Waiting for Shizuku/Root to grant USB access…",
            )
        }
        silentGrantTimeoutJob = scope.launch {
            delay(SILENT_GRANT_GRACE_TIMEOUT_MS)
            if (connectionCoordinator.getFallbackDevice() != device.deviceName) return@launch
            connectionCoordinator.setFallbackDevice(null)
            val mgr = usbManager ?: return@launch
            val stillAttached = mgr.deviceList.values.any { it.deviceName == device.deviceName }
            if (!stillAttached) return@launch
            if (activeDevice?.deviceName == device.deviceName && _state.value.isConnected) return@launch
            if (mgr.hasPermission(device)) {
                connectToDevice(device, retryAttempt = 0)
            } else if (privilegedBackendProvider()?.isReady == true) {
                attemptSilentGrantThenConnect(device, requestPopupIfMissing = true)
            } else {
                Log.i(TAG, "Privileged backend not ready after grace window — showing USB permission prompt")
                requestUsbPermissionPopup(mgr, device)
            }
        }
    }

    private fun cancelGraceFallbackTimer() {
        silentGrantTimeoutJob?.cancel()
        silentGrantTimeoutJob = null
        connectionCoordinator.setFallbackDevice(null)
    }

    private fun cancelPendingRetry() {
        retryJob?.cancel()
        retryJob = null
        connectionCoordinator.clearRetry()
    }

    private fun attemptSilentGrantThenConnect(device: UsbDevice, requestPopupIfMissing: Boolean) {
        if (requestPopupIfMissing) {
            pendingPopupAfterSilentGrant = true
        }
        if (silentGrantInFlight) return
        silentGrantInFlight = true
        scope.launch(sdkDispatcher) {
            try {
                val mgr = usbManager ?: return@launch
                if (!mgr.deviceList.values.any { it.deviceName == device.deviceName }) return@launch
                if (mgr.hasPermission(device)) {
                    pendingPopupAfterSilentGrant = false
                    connectToDevice(device, retryAttempt = 0)
                    return@launch
                }
                val backend = privilegedBackendProvider()
                if (backend?.isReady == true) {
                    val userId = currentUserId()
                    val invoked = runCatching {
                        backend.grantUsbDevicePermission(
                            device = device,
                            uid = Process.myUid(),
                            packageName = context.packageName,
                            userId = userId,
                        )
                    }.getOrDefault(false)
                    if (!mgr.deviceList.values.any { it.deviceName == device.deviceName }) return@launch
                    val hasNow = mgr.hasPermission(device)
                    Log.i(
                        TAG,
                        "Silent USB grant invoked=$invoked hasPermission=$hasNow user=$userId PID=0x${device.productId.toString(16)}",
                    )
                    if (hasNow) {
                        pendingPopupAfterSilentGrant = false
                        connectionCoordinator.clearPermissionPromptIfMatches(device.deviceName)
                        connectToDevice(device, retryAttempt = 0)
                        return@launch
                    }
                }
                val showPopup = pendingPopupAfterSilentGrant
                pendingPopupAfterSilentGrant = false
                if (!mgr.deviceList.values.any { it.deviceName == device.deviceName }) return@launch
                if (showPopup) {
                    requestUsbPermissionPopup(mgr, device)
                } else {
                    _state.update {
                        it.copy(
                            connectionStatus = VitureConnectionStatus.DISCONNECTED,
                            productId = device.productId,
                            marketName = resolveMarketName(device.productId),
                            statusMessage = "VITURE detected — tap Connect to allow USB control.",
                        )
                    }
                }
            } finally {
                silentGrantInFlight = false
            }
        }
    }

    private fun requestUsbPermissionPopup(mgr: UsbManager, device: UsbDevice) {
        if (mgr.hasPermission(device)) {
            connectionCoordinator.clearPermissionPromptIfMatches(device.deviceName)
            connectToDevice(device, retryAttempt = 0)
            return
        }
        if (connectionCoordinator.getPermissionPromptDevice() == device.deviceName) {
            return
        }
        connectionCoordinator.setPermissionPromptDevice(device.deviceName)
        _state.update {
            it.copy(
                connectionStatus = VitureConnectionStatus.REQUESTING_PERMISSION,
                productId = device.productId,
                marketName = resolveMarketName(device.productId),
                statusMessage = "Approve USB access to enable lens tint controls.",
            )
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val permIntent = PendingIntent.getBroadcast(
            context,
            REQUEST_CODE_USB_PERMISSION,
            Intent(ACTION_USB_PERMISSION).apply { setPackage(context.packageName) },
            flags,
        )
        runCatching { mgr.requestPermission(device, permIntent) }.onFailure { err ->
            connectionCoordinator.clearPermissionPromptIfMatches(device.deviceName)
            Log.w(TAG, "USB requestPermission failed: ${err.message}")
            _state.update {
                it.copy(
                    connectionStatus = VitureConnectionStatus.ERROR,
                    statusMessage = "Could not request USB permission.",
                )
            }
        }
    }

    private fun currentUserId(): Int = Process.myUid() / PER_USER_RANGE

    /** Manually sets the electrochromic film voltage (`0.0f..1.0f`). */
    fun setManualFilmVoltage(targetVoltage: Float) {
        val current = _state.value
        if (!current.supportsElectrochromic) return
        val maxLevel = current.maxFilmLevel
        val snapped = if (maxLevel > 0) {
            val rounded = kotlin.math.round(targetVoltage.coerceIn(0f, 1f) * maxLevel).toInt().coerceIn(0, maxLevel)
            (rounded.toFloat() / maxLevel.toFloat()).coerceIn(0f, 1f)
        } else {
            targetVoltage.coerceIn(0f, 1f)
        }

        val updated = synchronized(detectorLock) {
            recalibrateGraceUntilMs = 0L
            detector.onManualFilmChanged(snapped)
        }
        rememberPositiveVoltage(snapped)
        filmVoltageReadable = true
        filmVoltageConfirmed = true
        lastSentFilmVoltage = snapped
        lastSentFilmAtMs = SystemClock.elapsedRealtime()
        val exitAct = updated.action as? LookDownElectrochromicDetector.Action.ExitLookUpPark
        if (exitAct != null) {
            exitLookUpParkAsync(targetVoltage = exitAct.targetVoltage, writeFilm = false)
        } else if (lookUpParkRequested && !updated.lookUpParked) {
            exitLookUpParkAsync(targetVoltage = snapped, writeFilm = false)
        }
        if (!updated.lookUpParked && updated.clearTrigger == ClearTrigger.NONE) {
            restoreClearSideModeAsync()
        }
        _state.update {
            it.copy(
                filmVoltage = snapped,
                savedVoltageBeforeClear = updated.savedVoltageBeforeClear,
                lookDownPhase = updated.phase,
                clearTrigger = updated.clearTrigger,
                lookAwayDirection = updated.lookAwayDirection,
                tintManuallyOff = updated.tintManuallyOff,
                lookUpParked = updated.lookUpParked,
                parkSource = updated.parkSource,
                dwellProgress = updated.dwellProgress,
            )
        }

        scope.launch(sdkDispatcher) {
            val rc = VitureSdkBridge.setFilmVoltage(snapped)
            if (rc != 0) {
                Log.w(TAG, "Manual setFilmVoltage($snapped) failed rc=$rc")
            }
            lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
        }
    }

    /** Manually exits Right-Tilt parked mode (e.g., from Settings "Resume" button). */
    fun resumeFromLookUpPark() {
        val result = synchronized(detectorLock) { detector.resumeFromLookUpPark() }
        val exitAct = result.action as? LookDownElectrochromicDetector.Action.ExitLookUpPark
        val writeFilm = exitAct?.writeFilm == true && _state.value.supportsElectrochromic
        val restoreVoltage = exitAct?.targetVoltage ?: 0f
        exitLookUpParkAsync(targetVoltage = restoreVoltage, writeFilm = writeFilm)
        _state.update {
            it.copy(
                filmVoltage = if (writeFilm && restoreVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON) {
                    restoreVoltage
                } else {
                    it.filmVoltage
                },
                savedVoltageBeforeClear = result.savedVoltageBeforeClear,
                lookDownPhase = result.phase,
                clearTrigger = result.clearTrigger,
                lookAwayDirection = result.lookAwayDirection,
                tintManuallyOff = result.tintManuallyOff,
                lookUpParked = result.lookUpParked,
                parkSource = result.parkSource,
                dwellProgress = result.dwellProgress,
            )
        }
    }

    /**
     * Handles a 4-finger trackpad or air mouse tap:
     * Always recalibrates, turns dim mode back on, and restores the last normal viewing mode
     * (whether already in normal viewing or inside any active gesture/parked mode).
     */
    fun recalibrateFromFourFingerTap(): Boolean {
        if (!currentConfig.fourFingerRecalibrateEnabled) return false
        return recalibrateAndRestoreNormal(reason = "4-finger tap")
    }

    /**
     * Handles phone Volume Up key events while PortalPad is open and in view.
     * Pressing Volume Up 3 times within [VolumeChordDetector.DEFAULT_TRIPLE_TAP_WINDOW_MS] (1.1s)
     * recalibrates and restores normal viewing with dim mode on.
     */
    fun handleVolumeKeyEvent(event: KeyEvent, onTriggered: (() -> Unit)? = null): Boolean {
        if (!currentConfig.volumeChordRecalibrateEnabled ||
            (!_state.value.isConnected && !hasActiveGestureLayout)
        ) {
            volumeChordDetector.reset()
            return false
        }
        return when (
            synchronized(volumeChordDetector) {
                volumeChordDetector.onKeyEvent(
                    keyCode = event.keyCode,
                    action = event.action,
                    eventTimeMs = event.eventTime,
                    repeatCount = event.repeatCount,
                    downTimeMs = event.downTime,
                )
            }
        ) {
            VolumeChordDetector.Result.TRIGGERED -> {
                val calibrated = recalibrateAndRestoreNormal(reason = "triple volume up")
                if (calibrated) {
                    onExternalToast?.invoke("Recalibrated", CALIBRATION_TOAST_MS)
                    onTriggered?.invoke()
                }
                calibrated
            }
            VolumeChordDetector.Result.CONSUMED -> true
            VolumeChordDetector.Result.PASS_THROUGH -> false
        }
    }

    /** Returns the last known positive tint voltage, or `1.0f` (100%) if none has been observed. */
    fun resolveRecalibrateTargetVoltage(): Float =
        lastPositiveFilmVoltage?.takeIf { it > LookDownElectrochromicDetector.CLEAR_EPSILON } ?: 1.0f

    /**
     * Toggles the top-bar master switch for head gestures (Look-Down, Look-Away, Quick Look-Up, Right-Tilt)
     * without wiping the user's saved per-gesture preferences. When transitioning from disabled -> enabled,
     * runs a full recalibration and captures a fresh baseline once the IMU resumes.
     */
    fun toggleHeadGesturesEnabled(): Boolean {
        val next = !headGesturesEnabled
        setHeadGesturesEnabled(next)
        return next
    }

    fun setHeadGesturesEnabled(enabled: Boolean) {
        if (headGesturesEnabled == enabled) return
        headGesturesEnabled = enabled
        if (!enabled) {
            pendingCalibrationBaselineCapture = false
            wearRecalibrateJob?.cancel()
            wearRecalibrateJob = null
            val res = synchronized(detectorLock) { detector.onDisabled() }
            applyDetectorDisableResult(res, closeImu = true)
            _state.update {
                it.copy(
                    headGesturesEnabled = false,
                    statusMessage = "Head gestures paused.",
                )
            }
        } else {
            _state.update { it.copy(headGesturesEnabled = true) }
            recalibrateAndRestoreNormal(
                reason = "head gestures enabled",
                captureFreshPoseIfImuClosed = true,
            )
        }
    }

    /**
     * Unified recalibration entry point used by the top bar button, volume chord, wear sensor,
     * 4-finger tap exit, head gesture re-enable, and Settings calibrate button:
     * 1. Cancels pending wear-sensor recalibration and all active gesture timers/windows.
     * 2. Restores the true pre-gesture layout snapshot (never a temporary gesture Side Mode) plus
     *    any paused media or muted audio.
     * 3. Turns electrochromic dim mode back ON to the last positive tint level (or 100% if unknown).
     * 4. Zeros pitch, yaw, and roll baselines to the current smoothed pose (or next live sample when
     *    [captureFreshPoseIfImuClosed] is true and the IMU was paused).
     */
    fun recalibrateAndRestoreNormal(
        reason: String = "manual",
        captureFreshPoseIfImuClosed: Boolean = false,
    ): Boolean {
        wearRecalibrateJob?.cancel()
        wearRecalibrateJob = null

        val currentState = _state.value
        if (activeDevice == null && !currentState.isConnected && !hasActiveGestureLayout) {
            Log.d(TAG, "Recalibrate ($reason) skipped — no glasses connected or active layout")
            return false
        }
        val supportsFilm = currentState.supportsElectrochromic
        val rawTarget = resolveRecalibrateTargetVoltage()
        val targetVoltage = snapVoltageToHardware(rawTarget, currentState.maxFilmLevel)
        val nowMs = SystemClock.elapsedRealtime()
        val waitForFreshPose = captureFreshPoseIfImuClosed && !currentState.imuActive

        val result: LookDownElectrochromicDetector.UpdateResult
        val rawPitch: Float?
        val rawYaw: Float?
        val rawRoll: Float?
        synchronized(detectorLock) {
            if (supportsFilm && activeDevice != null) {
                filmVoltageReadable = true
                filmVoltageConfirmed = true
                lastSentFilmVoltage = targetVoltage
                lastSentFilmAtMs = nowMs
                recalibrateGraceUntilMs = nowMs + RECALIBRATE_ECHO_GRACE_MS
            }
            if (waitForFreshPose) {
                detector.clearPoseHistory()
                pendingCalibrationBaselineCapture = true
            }
            result = detector.resetToNormalForCalibration(targetVoltage)
            rawPitch = if (waitForFreshPose) null else detector.lastSmoothedRawElevationDeg
            rawYaw = if (waitForFreshPose) null else detector.currentYawCenterDeg
            rawRoll = if (waitForFreshPose) null else detector.lastSmoothedRawRollDeg
            _state.update {
                it.copy(
                    filmVoltage = if (supportsFilm) targetVoltage else it.filmVoltage,
                    relativeElevationDeg = if (rawPitch != null || waitForFreshPose) 0f else it.relativeElevationDeg,
                    relativeYawDeg = if (rawYaw != null || waitForFreshPose) 0f else it.relativeYawDeg,
                    yawCenterOffsetDeg = rawYaw ?: if (waitForFreshPose) null else it.yawCenterOffsetDeg,
                    relativeRollDeg = if (rawRoll != null || waitForFreshPose) 0f else it.relativeRollDeg,
                    lookDownPhase = result.phase,
                    clearTrigger = result.clearTrigger,
                    lookAwayDirection = result.lookAwayDirection,
                    tintManuallyOff = result.tintManuallyOff,
                    lookUpParked = result.lookUpParked,
                    parkSource = result.parkSource,
                    dwellProgress = result.dwellProgress,
                    steadyAutoCenterProgress = result.steadyAutoCenterProgress,
                    savedVoltageBeforeClear = result.savedVoltageBeforeClear,
                    headGesturesEnabled = headGesturesEnabled,
                    statusMessage = "Recalibrated & restored normal view (dim ${kotlin.math.round(targetVoltage.coerceIn(0f, 1f) * 100f).toInt()}%) — $reason.",
                )
            }
        }

        if (rawPitch != null || rawRoll != null) {
            val updated = currentConfig.copy(
                baselinePitchOffsetDeg = rawPitch ?: currentConfig.baselinePitchOffsetDeg,
                baselineRollOffsetDeg = rawRoll ?: currentConfig.baselineRollOffsetDeg,
            ).sanitized()
            currentConfig = updated
            scope.launch { prefs.setVitureElectrochromicConfig(updated) }
        }

        restoreAnyGestureLayoutAndMediaAsync()

        if (supportsFilm && activeDevice != null) {
            scope.launch(sdkDispatcher) {
                val writeNow = SystemClock.elapsedRealtime()
                lastSentFilmVoltage = targetVoltage
                lastSentFilmAtMs = writeNow
                recalibrateGraceUntilMs = writeNow + RECALIBRATE_ECHO_GRACE_MS
                val rc = VitureSdkBridge.setFilmVoltage(targetVoltage)
                if (rc != 0) {
                    Log.w(TAG, "Recalibrate ($reason) setFilmVoltage($targetVoltage) failed rc=$rc")
                }
                lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
            }
        }

        val anyEnabled = anyGestureEnabled(currentConfig)
        if (anyEnabled && !_state.value.imuActive && supportsFilm) {
            syncImuRunningState()
        }
        return true
    }

    /** Saves the current smoothed pitch/yaw/roll as `0°`, restores pre-gesture layout, and turns dim on. */
    fun calibrateStraightAhead() {
        recalibrateAndRestoreNormal(reason = "settings button")
    }

    /** Resets baseline pitch/roll offsets to `0°` and re-captures yaw center on next pose sample. */
    fun resetBaselineOffset() {
        val lastPitch: Float?
        val lastRoll: Float?
        synchronized(detectorLock) {
            detector.resetYawCenter()
            detector.clearSessionBaselines()
            lastPitch = detector.lastSmoothedRawElevationDeg
            lastRoll = detector.lastSmoothedRawRollDeg
        }
        val updated = currentConfig.copy(
            baselinePitchOffsetDeg = 0f,
            baselineRollOffsetDeg = 0f,
        ).sanitized()
        currentConfig = updated
        scope.launch { prefs.setVitureElectrochromicConfig(updated) }
        _state.update {
            it.copy(
                relativeElevationDeg = lastPitch,
                relativeYawDeg = null,
                yawCenterOffsetDeg = null,
                relativeRollDeg = lastRoll,
                statusMessage = "Straight-ahead calibration reset.",
            )
        }
    }

    fun updateConfig(transform: (VitureElectrochromicConfig) -> VitureElectrochromicConfig) {
        val next = transform(currentConfig).sanitized()
        val prev = currentConfig
        currentConfig = next
        scope.launch { prefs.setVitureElectrochromicConfig(next) }
        handleConfigTransition(prev, next)
    }

    fun disconnect(message: String? = null) {
        cancelGraceFallbackTimer()
        cancelPendingRetry()
        wearRecalibrateJob?.cancel()
        wearRecalibrateJob = null
        volumeChordDetector.reset()
        wearTracker.reset()
        pendingPopupAfterSilentGrant = false
        pendingCalibrationBaselineCapture = false
        pollJob?.cancel()
        pollJob = null
        connectionCoordinator.cancelAll()
        exitLookUpParkAsync(targetVoltage = 0f, writeFilm = false)
        restoreClearSideModeAsync()
        synchronized(detectorLock) {
            recalibrateGraceUntilMs = 0L
            detector.reset()
        }
        lastObservedFilmSeq = -1L
        lastObservedWearSeq = -1L
        lastPositiveFilmVoltage = null
        filmVoltageReadable = false
        filmVoltageConfirmed = false
        val oldConn = activeConnection
        activeDevice = null
        activeConnection = null

        _state.update {
            VitureRuntimeState(
                connectionStatus = VitureConnectionStatus.DISCONNECTED,
                headGesturesEnabled = headGesturesEnabled,
                sdkAvailable = VitureSdkBridge.isAvailable,
                statusMessage = message,
            )
        }

        scope.launch(sdkDispatcher) {
            // Only close the global SDK bridge if no newer connection has already started.
            if (activeDevice == null) {
                VitureSdkBridge.close()
            }
            runCatching { oldConn?.close() }
        }
    }

    private fun connectToDevice(device: UsbDevice, retryAttempt: Int = 0) {
        val mgr = usbManager ?: return
        val attemptId = connectionCoordinator.beginAttempt(
            deviceName = device.deviceName,
            allowReplace = retryAttempt > 0,
        )
        if (attemptId == 0L) return

        val marketName = resolveMarketName(device.productId)
        _state.update {
            it.copy(
                connectionStatus = VitureConnectionStatus.CONNECTING,
                productId = device.productId,
                marketName = marketName,
                headGesturesEnabled = headGesturesEnabled,
                statusMessage = if (retryAttempt == 0) {
                    "Connecting to $marketName…"
                } else {
                    "Retrying connection to $marketName ($retryAttempt/${VitureConnectionRetryPolicy.MAX_RETRIES})…"
                },
            )
        }

        scope.launch(sdkDispatcher) {
            try {
                // Ensure saved preferences are loaded before opening the device & deciding IMU state.
                if (!configLoaded) {
                    withTimeoutOrNull(CONFIG_LOAD_TIMEOUT_MS) {
                        configLoadedDeferred.await()
                    }
                }
                if (!connectionCoordinator.isAttemptActive(attemptId)) return@launch

                pollJob?.cancel()
                pollJob = null
                wearRecalibrateJob?.cancel()
                wearRecalibrateJob = null
                wearTracker.reset()
                pendingCalibrationBaselineCapture = false
                VitureSdkBridge.close()
                runCatching { activeConnection?.close() }
                activeConnection = null
                activeDevice = null
                lastObservedWearSeq = -1L
                lastPositiveFilmVoltage = null
                filmVoltageReadable = false
                filmVoltageConfirmed = false
                synchronized(detectorLock) {
                    recalibrateGraceUntilMs = 0L
                    detector.reset()
                }

                val conn = runCatching { mgr.openDevice(device) }.getOrNull()
                if (!connectionCoordinator.isAttemptActive(attemptId)) {
                    runCatching { conn?.close() }
                    return@launch
                }
                if (conn == null) {
                    scheduleRetryOrReportError(
                        device = device,
                        attemptId = attemptId,
                        failedRetryAttempt = retryAttempt,
                        reason = "USB open failed",
                        finalErrorMessage = "Could not open USB connection to glasses.",
                    )
                    return@launch
                }

                val rc = VitureSdkBridge.open(device.productId, conn.fileDescriptor)
                if (!connectionCoordinator.isAttemptActive(attemptId)) {
                    VitureSdkBridge.close()
                    runCatching { conn.close() }
                    return@launch
                }
                if (rc != 0) {
                    runCatching { conn.close() }
                    scheduleRetryOrReportError(
                        device = device,
                        attemptId = attemptId,
                        failedRetryAttempt = retryAttempt,
                        reason = "SDK code $rc",
                        finalErrorMessage = "VITURE SDK init failed (code $rc).",
                    )
                    return@launch
                }

                if (!connectionCoordinator.markConnected(attemptId, device.deviceName)) {
                    VitureSdkBridge.close()
                    runCatching { conn.close() }
                    return@launch
                }
                activeDevice = device
                activeConnection = conn

                val devType = VitureSdkBridge.getDeviceType()
                val maxFilm = VitureSdkBridge.getMaxFilmLevel()
                val reportedVoltage: Float? = if (maxFilm > 0) {
                    VitureSdkBridge.getCachedFilmVoltage().takeIf { it >= 0f }
                        ?: VitureSdkBridge.readFilmVoltage().takeIf { it >= 0f }
                } else {
                    0f
                }
                if (!connectionCoordinator.isAttemptActive(attemptId)) {
                    VitureSdkBridge.close()
                    runCatching { conn.close() }
                    activeDevice = null
                    activeConnection = null
                    return@launch
                }

                // Snapshot sequence AFTER initial read so only subsequent live hardware events count as manual toggles.
                lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                // Seed wear sensor status without triggering an immediate recalibration on connect.
                lastObservedWearSeq = VitureSdkBridge.getWearSequence()
                wearTracker.onWearStatus(VitureSdkBridge.getWearStatus())

                if (maxFilm <= 0) {
                    _state.update {
                        VitureRuntimeState(
                            connectionStatus = VitureConnectionStatus.UNSUPPORTED_FILM,
                            marketName = marketName,
                            productId = device.productId,
                            deviceType = devType,
                            maxFilmLevel = 0,
                            filmVoltage = 0f,
                            headGesturesEnabled = headGesturesEnabled,
                            sdkAvailable = true,
                            statusMessage = "$marketName does not support electrochromic film.",
                        )
                    }
                    return@launch
                }

                val hasPositiveInitial = reportedVoltage != null &&
                    reportedVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON
                if (hasPositiveInitial) {
                    rememberPositiveVoltage(reportedVoltage)
                }
                val effectiveVoltage = LookDownElectrochromicDetector.resolveInitialFilmVoltage(reportedVoltage)
                filmVoltageReadable = true
                filmVoltageConfirmed = hasPositiveInitial
                val manualOffAtStart = synchronized(detectorLock) {
                    detector.initializeFilmState(effectiveVoltage)
                    detector.isTintManuallyOff
                }
                if (!hasPositiveInitial) {
                    Log.i(
                        TAG,
                        "Startup film read was $reportedVoltage for $marketName — assuming Tinted (1.0f) until a live change arrives.",
                    )
                }

                val anyEnabled = anyGestureEnabled(currentConfig)
                var imuOpened = false
                if (anyEnabled) {
                    imuOpened = VitureSdkBridge.openImu() == 0
                    if (!imuOpened) {
                        Log.w(TAG, "openImu failed for $marketName (PID=0x${device.productId.toString(16)})")
                    }
                }
                if (!connectionCoordinator.isAttemptActive(attemptId)) {
                    VitureSdkBridge.close()
                    runCatching { conn.close() }
                    activeDevice = null
                    activeConnection = null
                    return@launch
                }

                val offHeadAtStart = wearTracker.isNotWorn
                _state.update {
                    VitureRuntimeState(
                        connectionStatus = VitureConnectionStatus.CONNECTED,
                        marketName = marketName,
                        productId = device.productId,
                        deviceType = devType,
                        maxFilmLevel = maxFilm,
                        filmVoltage = effectiveVoltage,
                        lookDownPhase = when {
                            manualOffAtStart -> LookDownPhase.PAUSED_TINT_OFF
                            offHeadAtStart -> LookDownPhase.IDLE
                            anyEnabled && imuOpened -> LookDownPhase.NORMAL_VIEWING
                            else -> LookDownPhase.IDLE
                        },
                        tintManuallyOff = manualOffAtStart,
                        imuActive = imuOpened,
                        headGesturesEnabled = headGesturesEnabled,
                        suspendedByWear = offHeadAtStart,
                        sdkAvailable = true,
                        statusMessage = if (!imuOpened && anyEnabled) {
                            "Tint connected; head-tracking IMU unavailable in current glasses mode."
                        } else if (!headGesturesEnabled) {
                            "Connected — head gestures paused."
                        } else if (offHeadAtStart) {
                            "Connected — gestures paused while glasses are off."
                        } else {
                            null
                        },
                    )
                }

                startPollingLoop(attemptId)
            } finally {
                connectionCoordinator.finishConnecting(attemptId)
            }
        }
    }

    private fun scheduleRetryOrReportError(
        device: UsbDevice,
        attemptId: Long,
        failedRetryAttempt: Int,
        reason: String,
        finalErrorMessage: String,
    ) {
        if (!connectionCoordinator.isAttemptActive(attemptId)) return
        val mgr = usbManager
        val stillAttached = mgr?.deviceList?.values?.any { it.deviceName == device.deviceName } == true
        if (!stillAttached) {
            connectionCoordinator.cancelAll()
            _state.update {
                VitureRuntimeState(
                    connectionStatus = VitureConnectionStatus.DISCONNECTED,
                    headGesturesEnabled = headGesturesEnabled,
                    sdkAvailable = VitureSdkBridge.isAvailable,
                    statusMessage = "VITURE glasses disconnected",
                )
            }
            return
        }
        val nextDelayMs = VitureConnectionRetryPolicy.nextRetryDelayMs(failedRetryAttempt)
        if (nextDelayMs != null && mgr.hasPermission(device) && started &&
            connectionCoordinator.scheduleRetry(attemptId, device.deviceName)
        ) {
            val nextRetryNumber = failedRetryAttempt + 1
            Log.i(TAG, "VITURE connect failed ($reason); retrying $nextRetryNumber/${VitureConnectionRetryPolicy.MAX_RETRIES} in ${nextDelayMs}ms")
            _state.update {
                it.copy(
                    connectionStatus = VitureConnectionStatus.CONNECTING,
                    productId = device.productId,
                    marketName = resolveMarketName(device.productId),
                    headGesturesEnabled = headGesturesEnabled,
                    statusMessage = "Connection failed ($reason) — retrying ($nextRetryNumber/${VitureConnectionRetryPolicy.MAX_RETRIES})…",
                )
            }
            retryJob?.cancel()
            retryJob = scope.launch {
                delay(nextDelayMs)
                if (!started) return@launch
                if (!connectionCoordinator.consumeRetry(device.deviceName)) return@launch
                val currentMgr = usbManager ?: return@launch
                val stillPresent = currentMgr.deviceList.values.any { it.deviceName == device.deviceName }
                if (!stillPresent || !currentMgr.hasPermission(device)) return@launch
                if (activeDevice?.deviceName == device.deviceName && _state.value.isConnected) return@launch
                connectToDevice(device, retryAttempt = nextRetryNumber)
            }
        } else {
            Log.w(TAG, "VITURE connect failed permanently ($reason) after $failedRetryAttempt retries")
            _state.update {
                it.copy(
                    connectionStatus = VitureConnectionStatus.ERROR,
                    productId = device.productId,
                    marketName = resolveMarketName(device.productId),
                    headGesturesEnabled = headGesturesEnabled,
                    statusMessage = finalErrorMessage,
                )
            }
        }
    }

    private fun handleConfigTransition(
        prev: VitureElectrochromicConfig,
        next: VitureElectrochromicConfig,
    ) {
        val prevAny = anyGestureEnabled(prev)
        val nextAny = anyGestureEnabled(next)

        if (!prev.lookAwayEnabled && next.lookAwayEnabled) {
            synchronized(detectorLock) { detector.resetYawCenter() }
        }

        if (prev.wearAutoRecalibrateEnabled && !next.wearAutoRecalibrateEnabled) {
            wearRecalibrateJob?.cancel()
            wearRecalibrateJob = null
        }

        if (prev.steadyAutoCenterEnabled != next.steadyAutoCenterEnabled ||
            prev.steadyAutoCenterIncludePitchRoll != next.steadyAutoCenterIncludePitchRoll ||
            prev.steadyAutoCenterHoldSec != next.steadyAutoCenterHoldSec
        ) {
            synchronized(detectorLock) {
                detector.onSteadyAutoCenterConfigChanged(
                    enabled = next.steadyAutoCenterEnabled,
                    includePitchRoll = next.steadyAutoCenterIncludePitchRoll,
                )
            }
            _state.update { it.copy(steadyAutoCenterProgress = 0f) }
        }

        if (prev.lookUpRecalibrateDoubleEnabled != next.lookUpRecalibrateDoubleEnabled) {
            val res = synchronized(detectorLock) { detector.onLookUpRecalibrateDoubleChanged() }
            _state.update {
                it.copy(
                    lookDownPhase = res.phase,
                    dwellProgress = res.dwellProgress,
                )
            }
        }

        if (prev.rightTiltDoubleTapEnabled != next.rightTiltDoubleTapEnabled) {
            val res = synchronized(detectorLock) { detector.onRightTiltDoubleTapSettingChanged() }
            _state.update {
                it.copy(
                    lookDownPhase = res.phase,
                    dwellProgress = res.dwellProgress,
                )
            }
        }

        // Live preview of Right-Tilt Side Mode position / size while parked
        // without overwriting the saved pre-park snapshot.
        val rightTiltLayoutChanged =
            prev.rightTiltSideCorner != next.rightTiltSideCorner || prev.rightTiltSideSizePct != next.rightTiltSideSizePct
        if (lookUpParkRequested && rightTiltLayoutChanged) {
            scope.launch(Dispatchers.IO) {
                layoutMutex.withLock {
                    val snap = lookUpSnapshot ?: return@withLock
                    if (!lookUpParkRequested || snap.source != ParkSource.RIGHT_TILT) return@withLock
                    val previewTarget = next.rightTiltSideCorner to next.rightTiltSideSizePct
                    runCatching {
                        prefs.setSideModeConfig(
                            snap.prevSideMode.withAllSize(previewTarget.first, previewTarget.second, enable = true),
                        )
                    }.onFailure { err ->
                        Log.w(TAG, "Park live preview update failed: ${err.message}")
                    }
                }
            }
        }

        // Live preview / immediate toggle for Look-Down & Look-Away (shared or per-direction) Side Mode while cleared.
        val clearSideChanged =
            prev.lookDownSideModeEnabled != next.lookDownSideModeEnabled ||
                prev.lookDownSideCorner != next.lookDownSideCorner ||
                prev.lookDownSideSizePct != next.lookDownSideSizePct ||
                prev.lookAwaySideModeEnabled != next.lookAwaySideModeEnabled ||
                prev.lookAwaySideCorner != next.lookAwaySideCorner ||
                prev.lookAwaySideSizePct != next.lookAwaySideSizePct ||
                prev.lookAwaySeparateLeftRightSideMode != next.lookAwaySeparateLeftRightSideMode ||
                prev.lookAwayLeftSideCorner != next.lookAwayLeftSideCorner ||
                prev.lookAwayLeftSideSizePct != next.lookAwayLeftSideSizePct ||
                prev.lookAwayRightSideCorner != next.lookAwayRightSideCorner ||
                prev.lookAwayRightSideSizePct != next.lookAwayRightSideSizePct
        if (clearSideChanged && !lookUpParkRequested && _state.value.isTemporarilyCleared) {
            syncClearSideModeAsync(_state.value.clearTrigger, _state.value.lookAwayDirection, next)
        }

        if (prevAny && !nextAny) {
            val res = synchronized(detectorLock) { detector.onDisabled() }
            applyDetectorDisableResult(res, closeImu = true)
        } else {
            if (prev.autoClearEnabled && !next.autoClearEnabled) {
                val res = synchronized(detectorLock) { detector.onLookDownDisabled() }
                applyDetectorDisableResult(res, closeImu = false)
            }
            if (prev.lookAwayEnabled && !next.lookAwayEnabled) {
                val res = synchronized(detectorLock) { detector.onLookAwayDisabled() }
                applyDetectorDisableResult(res, closeImu = false)
            }
            if (prev.lookUpRecalibrateEnabled && !next.lookUpRecalibrateEnabled) {
                val res = synchronized(detectorLock) { detector.onLookUpRecalibrateDisabled() }
                applyDetectorDisableResult(res, closeImu = false)
            }
            if (prev.rightTiltToggleEnabled && !next.rightTiltToggleEnabled) {
                val res = synchronized(detectorLock) { detector.onRightTiltDisabled() }
                applyDetectorDisableResult(res, closeImu = false)
            }
            if (nextAny && (!_state.value.imuActive || !prevAny)) {
                syncImuRunningState()
            }
        }
    }

    private fun applyDetectorDisableResult(
        result: LookDownElectrochromicDetector.UpdateResult,
        closeImu: Boolean,
    ) {
        val exitAct = result.action as? LookDownElectrochromicDetector.Action.ExitLookUpPark
        val restore = when (val act = result.action) {
            is LookDownElectrochromicDetector.Action.RestoreFilm -> act.targetVoltage
            is LookDownElectrochromicDetector.Action.ExitLookUpPark ->
                if (act.writeFilm && act.targetVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON) act.targetVoltage else null
            else -> null
        }
        if (exitAct != null) {
            exitLookUpParkAsync(targetVoltage = exitAct.targetVoltage, writeFilm = exitAct.writeFilm)
        }
        if (!result.lookUpParked && result.clearTrigger == ClearTrigger.NONE) {
            restoreClearSideModeAsync()
        } else if (!result.lookUpParked && result.clearTrigger != ClearTrigger.NONE) {
            syncClearSideModeAsync(result.clearTrigger, result.lookAwayDirection, currentConfig)
        }
        _state.update {
            it.copy(
                lookDownPhase = result.phase,
                clearTrigger = result.clearTrigger,
                lookAwayDirection = result.lookAwayDirection,
                tintManuallyOff = result.tintManuallyOff,
                lookUpParked = result.lookUpParked,
                parkSource = result.parkSource,
                dwellProgress = result.dwellProgress,
                savedVoltageBeforeClear = result.savedVoltageBeforeClear,
                filmVoltage = restore ?: it.filmVoltage,
            )
        }
        scope.launch(sdkDispatcher) {
            if (exitAct == null && restore != null && _state.value.supportsElectrochromic) {
                lastSentFilmVoltage = restore
                lastSentFilmAtMs = SystemClock.elapsedRealtime()
                VitureSdkBridge.setFilmVoltage(restore)
                lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
            }
            if (closeImu) {
                if (activeDevice != null) {
                    VitureSdkBridge.closeImu()
                }
                _state.update { it.copy(imuActive = false) }
            }
        }
    }

    /**
     * Suspends head gestures while the wear sensor reports `not worn` (`0`) without overwriting
     * the user's [headGesturesEnabled] preference. Cancels any pending timers, clears stale pose
     * history, exits any gesture-driven clear/parked mode, and restores normal viewing tint.
     */
    private fun suspendGesturesForNotWorn() {
        wearRecalibrateJob?.cancel()
        wearRecalibrateJob = null
        pendingCalibrationBaselineCapture = false
        val res = synchronized(detectorLock) {
            detector.clearPoseHistory()
            detector.onDisabled()
        }
        applyDetectorDisableResult(res, closeImu = false)
        _state.update {
            it.copy(
                suspendedByWear = true,
                headGesturesEnabled = headGesturesEnabled,
                statusMessage = if (headGesturesEnabled) "Gestures paused — glasses not worn." else it.statusMessage,
            )
        }
        Log.i(TAG, "Wear sensor reported NOT WORN — suspended gestures and restored normal tint")
    }

    private fun syncClearSideModeAsync(
        trigger: ClearTrigger,
        direction: LookAwayDirection,
        cfg: VitureElectrochromicConfig,
    ) {
        if (lookUpParkRequested) return
        val target = resolveClearDockTarget(trigger, direction, cfg)
        if (target == null) {
            if (clearLayoutRequested || clearLayoutSnapshot != null) {
                restoreClearSideModeAsync()
            }
            return
        }
        if (clearLayoutRequested && activeClearDockTarget == target) return
        clearLayoutRequested = true
        activeClearDockTarget = target
        scope.launch(Dispatchers.IO) {
            layoutMutex.withLock {
                if (!clearLayoutRequested || lookUpParkRequested) return@withLock
                val snap = clearLayoutSnapshot ?: run {
                    val prevSide = runCatching { prefs.sideModeConfig.first() }
                        .getOrDefault(SideModeConfig())
                    val prevTheater = runCatching { prefs.theaterModeConfig.first() }
                        .getOrDefault(TheaterModeConfig())
                    val prevSize = runCatching { prefs.screenSizePct.first() }
                        .getOrDefault(100)
                    ClearLayoutSnapshot(prevSide, prevTheater, prevSize).also {
                        clearLayoutSnapshot = it
                    }
                }
                if (snap.prevTheaterMode.isFramingDisplay()) {
                    runCatching { prefs.setTheaterModeConfig(snap.prevTheaterMode.withOff()) }
                        .onFailure { Log.w(TAG, "Auto-clear failed to pause Theater Mode: ${it.message}") }
                }
                val docked = snap.prevSideMode.withAllSize(
                    corner = target.first,
                    pct = target.second,
                    enable = true,
                )
                runCatching { prefs.setSideModeConfig(docked) }
                    .onFailure { Log.w(TAG, "Auto-clear failed to dock Side Mode: ${it.message}") }
                Log.i(TAG, "Auto-clear docked Side Mode: trigger=$trigger corner=${target.first} size=${target.second}%")
            }
        }
    }

    private fun restoreClearSideModeAsync() {
        if (!clearLayoutRequested && clearLayoutSnapshot == null) return
        clearLayoutRequested = false
        activeClearDockTarget = null
        scope.launch(Dispatchers.IO) {
            layoutMutex.withLock {
                val snap = clearLayoutSnapshot ?: return@withLock
                clearLayoutSnapshot = null
                if (lookUpParkRequested) return@withLock
                runCatching { prefs.setSideModeConfig(snap.prevSideMode) }
                    .onFailure { Log.w(TAG, "Auto-clear failed to restore Side Mode: ${it.message}") }
                runCatching { prefs.setScreenSizePct(snap.prevScreenSizePct) }
                    .onFailure { Log.w(TAG, "Auto-clear failed to restore screen size: ${it.message}") }
                if (snap.prevTheaterMode.isFramingDisplay()) {
                    runCatching { prefs.setTheaterModeConfig(snap.prevTheaterMode) }
                        .onFailure { Log.w(TAG, "Auto-clear failed to restore Theater Mode: ${it.message}") }
                }
                Log.i(TAG, "Auto-clear restored layout (theaterRestored=${snap.prevTheaterMode.isFramingDisplay()})")
            }
        }
    }

    /**
     * Restores the true pre-gesture layout snapshot (preferring [lookUpSnapshot], which already
     * inherits any prior [clearLayoutSnapshot]) plus paused media / muted audio. Leaves a user's
     * non-gesture Side Mode completely untouched when no gesture snapshot exists.
     */
    private fun restoreAnyGestureLayoutAndMediaAsync() {
        val hadLookUp = lookUpParkRequested || lookUpSnapshot != null
        val hadClear = clearLayoutRequested || clearLayoutSnapshot != null
        lookUpParkRequested = false
        clearLayoutRequested = false
        activeClearDockTarget = null
        if (!hadLookUp && !hadClear) return
        scope.launch(Dispatchers.IO) {
            layoutMutex.withLock {
                val parkSnap = lookUpSnapshot
                val clearSnap = clearLayoutSnapshot
                lookUpSnapshot = null
                clearLayoutSnapshot = null
                if (parkSnap != null) {
                    runCatching { prefs.setSideModeConfig(parkSnap.prevSideMode) }
                        .onFailure { Log.w(TAG, "Recalibrate failed to restore Side Mode: ${it.message}") }
                    runCatching { prefs.setScreenSizePct(parkSnap.prevScreenSizePct) }
                        .onFailure { Log.w(TAG, "Recalibrate failed to restore screen size: ${it.message}") }
                    if (parkSnap.prevTheaterMode.isFramingDisplay()) {
                        runCatching { prefs.setTheaterModeConfig(parkSnap.prevTheaterMode) }
                            .onFailure { Log.w(TAG, "Recalibrate failed to restore Theater Mode: ${it.message}") }
                    }
                    if (parkSnap.didMuteAudio) {
                        media?.setMutedSilent(muted = false, restoreRawVolume = parkSnap.prevRawVolume)
                    }
                    if (parkSnap.pausedPackages.isNotEmpty()) {
                        media?.resumePausedSessions(parkSnap.pausedPackages)
                    }
                } else if (clearSnap != null) {
                    runCatching { prefs.setSideModeConfig(clearSnap.prevSideMode) }
                        .onFailure { Log.w(TAG, "Recalibrate failed to restore clear Side Mode: ${it.message}") }
                    runCatching { prefs.setScreenSizePct(clearSnap.prevScreenSizePct) }
                        .onFailure { Log.w(TAG, "Recalibrate failed to restore clear screen size: ${it.message}") }
                    if (clearSnap.prevTheaterMode.isFramingDisplay()) {
                        runCatching { prefs.setTheaterModeConfig(clearSnap.prevTheaterMode) }
                            .onFailure { Log.w(TAG, "Recalibrate failed to restore clear Theater Mode: ${it.message}") }
                    }
                }
            }
        }
    }

    private fun enterLookUpParkAsync(
        cfg: VitureElectrochromicConfig,
        source: ParkSource = ParkSource.RIGHT_TILT,
    ) {
        val effectiveSource = ParkSource.RIGHT_TILT
        val muteEnabled = cfg.rightTiltMuteEnabled
        val targetCorner = cfg.rightTiltSideCorner
        val targetSizePct = cfg.rightTiltSideSizePct
        lookUpParkRequested = true
        clearLayoutRequested = false
        activeClearDockTarget = null
        scope.launch(Dispatchers.IO) {
            layoutMutex.withLock {
                if (!lookUpParkRequested || lookUpSnapshot != null) return@withLock
                // Inherit any active clear-mode layout snapshot so exiting restores the
                // true original layout rather than a temporary Look-Down/Look-Away dock.
                val inherited = clearLayoutSnapshot
                clearLayoutSnapshot = null
                val prevSide = inherited?.prevSideMode
                    ?: runCatching { prefs.sideModeConfig.first() }.getOrDefault(SideModeConfig())
                val prevTheater = inherited?.prevTheaterMode
                    ?: runCatching { prefs.theaterModeConfig.first() }.getOrDefault(TheaterModeConfig())
                val prevSize = inherited?.prevScreenSizePct
                    ?: runCatching { prefs.screenSizePct.first() }.getOrDefault(100)

                val (wasMuted, prevRawVol) = if (muteEnabled) {
                    media?.captureMuteSnapshot() ?: (false to -1)
                } else {
                    false to -1
                }
                val didMute = muteEnabled && !wasMuted
                if (didMute) {
                    media?.setMutedSilent(muted = true)
                }
                val pausedPkgs = media?.pausePlayingSessions().orEmpty()

                lookUpSnapshot = LookUpParkSnapshot(
                    source = effectiveSource,
                    prevSideMode = prevSide,
                    prevTheaterMode = prevTheater,
                    prevScreenSizePct = prevSize,
                    pausedPackages = pausedPkgs,
                    didMuteAudio = didMute,
                    prevRawVolume = prevRawVol,
                )

                if (prevTheater.isFramingDisplay()) {
                    runCatching { prefs.setTheaterModeConfig(prevTheater.withOff()) }
                        .onFailure { Log.w(TAG, "$effectiveSource failed to pause Theater Mode: ${it.message}") }
                }
                val parkedSide = prevSide.withAllSize(
                    corner = targetCorner,
                    pct = targetSizePct,
                    enable = true,
                )
                runCatching { prefs.setSideModeConfig(parkedSide) }
                    .onFailure { Log.w(TAG, "$effectiveSource failed to dock Side Mode: ${it.message}") }
                Log.i(
                    TAG,
                    "$effectiveSource parked: corner=$targetCorner size=$targetSizePct% paused=${pausedPkgs.size} muted=$didMute theaterWasActive=${prevTheater.isFramingDisplay()}",
                )
            }
        }
    }

    private fun exitLookUpParkAsync(targetVoltage: Float, writeFilm: Boolean) {
        lookUpParkRequested = false
        if (writeFilm && targetVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON &&
            activeDevice != null && _state.value.supportsElectrochromic
        ) {
            scope.launch(sdkDispatcher) {
                lastSentFilmVoltage = targetVoltage
                lastSentFilmAtMs = SystemClock.elapsedRealtime()
                val rc = VitureSdkBridge.setFilmVoltage(targetVoltage)
                if (rc != 0) {
                    Log.w(TAG, "Look-Up exit setFilmVoltage($targetVoltage) failed rc=$rc")
                }
                lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
            }
        }
        scope.launch(Dispatchers.IO) {
            layoutMutex.withLock {
                val snap = lookUpSnapshot ?: return@withLock
                lookUpSnapshot = null
                runCatching { prefs.setSideModeConfig(snap.prevSideMode) }
                    .onFailure { Log.w(TAG, "Look-Up failed to restore Side Mode: ${it.message}") }
                runCatching { prefs.setScreenSizePct(snap.prevScreenSizePct) }
                    .onFailure { Log.w(TAG, "Look-Up failed to restore screen size: ${it.message}") }
                if (snap.prevTheaterMode.isFramingDisplay()) {
                    runCatching { prefs.setTheaterModeConfig(snap.prevTheaterMode) }
                        .onFailure { Log.w(TAG, "Look-Up failed to restore Theater Mode: ${it.message}") }
                }
                if (snap.didMuteAudio) {
                    media?.setMutedSilent(muted = false, restoreRawVolume = snap.prevRawVolume)
                }
                if (snap.pausedPackages.isNotEmpty()) {
                    media?.resumePausedSessions(snap.pausedPackages)
                }
                Log.i(
                    TAG,
                    "Look-Up restored: resumed=${snap.pausedPackages.size} unmuted=${snap.didMuteAudio} theaterRestored=${snap.prevTheaterMode.isFramingDisplay()}",
                )
            }
        }
    }

    private fun syncImuRunningState() {
        if (!_state.value.supportsElectrochromic) return
        val anyEnabled = anyGestureEnabled(currentConfig)
        scope.launch(sdkDispatcher) {
            if (anyEnabled && !_state.value.imuActive) {
                val ok = VitureSdkBridge.openImu() == 0
                val (manualOff, parkSrc, isParked) = synchronized(detectorLock) {
                    Triple(detector.isTintManuallyOff, detector.currentParkSource, detector.isLookUpParked)
                }
                _state.update {
                    it.copy(
                        imuActive = ok,
                        lookDownPhase = when {
                            manualOff -> LookDownPhase.PAUSED_TINT_OFF
                            parkSrc == ParkSource.RIGHT_TILT -> LookDownPhase.PARKED_RIGHT_TILT
                            ok -> LookDownPhase.NORMAL_VIEWING
                            else -> LookDownPhase.IDLE
                        },
                        lookUpParked = isParked,
                        parkSource = parkSrc,
                        statusMessage = if (!ok) {
                            "Tint connected; head-tracking IMU unavailable in current glasses mode."
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }

    private fun startPollingLoop(attemptId: Long) {
        pollJob?.cancel()
        pollJob = scope.launch(sdkDispatcher) {
            var lastPoseSeq = -1f
            var lastFilmReadRetryMs = 0L
            while (isActive && connectionCoordinator.isAttemptActive(attemptId) && activeDevice != null) {
                val nowLoop = SystemClock.elapsedRealtime()

                // 1) Sync hardware temple-button tint changes reported via GlassStateCallback first
                //    so a live button press is never swallowed by the startup retry poll below.
                val filmSeq = VitureSdkBridge.getFilmSequence()
                if (filmSeq != lastObservedFilmSeq) {
                    lastObservedFilmSeq = filmSeq
                    val cached = VitureSdkBridge.getCachedFilmVoltage()
                    val now = SystemClock.elapsedRealtime()
                    val echoOfOwnWrite = (now - lastSentFilmAtMs) < OWN_WRITE_ECHO_WINDOW_MS &&
                        abs(cached - lastSentFilmVoltage) < 0.04f
                    val staleZeroAfterRecalibrate = now < recalibrateGraceUntilMs &&
                        cached <= LookDownElectrochromicDetector.CLEAR_EPSILON &&
                        lastSentFilmVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON
                    if (cached >= 0f && !echoOfOwnWrite && !staleZeroAfterRecalibrate) {
                        rememberPositiveVoltage(cached)
                        filmVoltageReadable = true
                        filmVoltageConfirmed = true
                        val manual = synchronized(detectorLock) { detector.onManualFilmChanged(cached) }
                        val exitAct = manual.action as? LookDownElectrochromicDetector.Action.ExitLookUpPark
                        if (exitAct != null) {
                            exitLookUpParkAsync(targetVoltage = exitAct.targetVoltage, writeFilm = false)
                        } else if (lookUpParkRequested && !manual.lookUpParked) {
                            exitLookUpParkAsync(targetVoltage = cached, writeFilm = false)
                        }
                        if (!manual.lookUpParked && manual.clearTrigger == ClearTrigger.NONE) {
                            restoreClearSideModeAsync()
                        }
                        _state.update {
                            it.copy(
                                filmVoltage = cached.coerceIn(0f, 1f),
                                savedVoltageBeforeClear = manual.savedVoltageBeforeClear,
                                lookDownPhase = manual.phase,
                                clearTrigger = manual.clearTrigger,
                                lookAwayDirection = manual.lookAwayDirection,
                                tintManuallyOff = manual.tintManuallyOff,
                                lookUpParked = manual.lookUpParked,
                                parkSource = manual.parkSource,
                                dwellProgress = manual.dwellProgress,
                            )
                        }
                    }
                }

                // 2) If startup film level was unconfirmed (missing or stale 0%), sync only positive levels
                //    (e.g., multi-level Beast returning 0.625f) so a stale 0% never pauses auto-clear.
                if (!filmVoltageConfirmed && _state.value.supportsElectrochromic &&
                    (nowLoop - lastFilmReadRetryMs) >= FILM_READ_RETRY_MS
                ) {
                    lastFilmReadRetryMs = nowLoop
                    val readBack = VitureSdkBridge.readFilmVoltage()
                    if (readBack > LookDownElectrochromicDetector.CLEAR_EPSILON) {
                        rememberPositiveVoltage(readBack)
                        filmVoltageConfirmed = true
                        filmVoltageReadable = true
                        lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                        val manualOff = synchronized(detectorLock) { detector.isTintManuallyOff }
                        if (!_state.value.isTemporarilyCleared && !manualOff) {
                            _state.update { it.copy(filmVoltage = readBack.coerceIn(0f, 1f)) }
                        }
                    } else {
                        // Keep sequence aligned with our own poll so a stale 0% isn't re-read as a button press.
                        lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                    }
                }

                // 2b) Track VITURE Gen2 wear-sensor transitions:
                //     - 1 -> 0: suspend head gestures and restore normal tint without changing user preference.
                //     - 0 -> 1: resume gestures (if previously enabled) and optionally recalibrate after 1s settle.
                val wearSeq = VitureSdkBridge.getWearSequence()
                if (wearSeq != lastObservedWearSeq) {
                    lastObservedWearSeq = wearSeq
                    val wearStatus = VitureSdkBridge.getWearStatus()
                    when (wearTracker.onWearStatus(wearStatus)) {
                        WearStatusTracker.Decision.SCHEDULE_RECALIBRATE -> {
                            synchronized(detectorLock) {
                                detector.clearPoseHistory()
                            }
                            _state.update {
                                it.copy(
                                    suspendedByWear = false,
                                    statusMessage = if (headGesturesEnabled) null else it.statusMessage,
                                )
                            }
                            Log.i(TAG, "Wear sensor reported WORN — resuming gestures (enabled=$headGesturesEnabled)")
                            if (currentConfig.wearAutoRecalibrateEnabled && headGesturesEnabled) {
                                wearRecalibrateJob?.cancel()
                                wearRecalibrateJob = scope.launch {
                                    delay(WearStatusTracker.SETTLE_DELAY_MS)
                                    if (currentConfig.wearAutoRecalibrateEnabled &&
                                        headGesturesEnabled &&
                                        activeDevice != null &&
                                        wearTracker.currentStatus == WearStatusTracker.STATUS_WORN
                                    ) {
                                        recalibrateAndRestoreNormal(reason = "glasses worn")
                                        onExternalToast?.invoke("Recalibrated", CALIBRATION_TOAST_MS)
                                    }
                                }
                            }
                        }
                        WearStatusTracker.Decision.CANCEL_PENDING -> {
                            suspendGesturesForNotWorn()
                        }
                        WearStatusTracker.Decision.NONE -> Unit
                    }
                }

                // 3) Feed head-pose elevation, yaw & roll into the unified detector (only when not off-head).
                val anyEnabled = anyGestureEnabled(currentConfig)
                if (anyEnabled && _state.value.imuActive && !wearTracker.isNotWorn) {
                    val snap = VitureSdkBridge.getPoseSnapshot()
                    if (snap != null && snap.size >= 9) {
                        val seq = snap[8]
                        val devType = snap[7].toInt()
                        if (seq != lastPoseSeq) {
                            lastPoseSeq = seq
                            val rawElev = LookDownElectrochromicDetector.normalizeElevationDeg(snap, devType)
                            val rawYaw = LookDownElectrochromicDetector.normalizeYawDeg(snap, devType)
                            val rawRoll = LookDownElectrochromicDetector.normalizeRollDeg(snap, devType)
                            val now = SystemClock.elapsedRealtime()
                            var capturedBaselineConfig: VitureElectrochromicConfig? = null
                            val loopConfig: VitureElectrochromicConfig
                            val prevPhase: LookDownPhase
                            var newVoltage: Float
                            var res: LookDownElectrochromicDetector.UpdateResult
                            synchronized(detectorLock) {
                                prevPhase = detector.currentPhase
                                if (pendingCalibrationBaselineCapture) {
                                    pendingCalibrationBaselineCapture = false
                                    val nextCfg = currentConfig.copy(
                                        baselinePitchOffsetDeg = rawElev,
                                        baselineRollOffsetDeg = rawRoll,
                                    ).sanitized()
                                    capturedBaselineConfig = nextCfg
                                    currentConfig = nextCfg
                                }
                                loopConfig = currentConfig
                                newVoltage = _state.value.filmVoltage
                                val effectiveVoltageArg = when {
                                    !filmVoltageReadable -> -1f
                                    now < recalibrateGraceUntilMs &&
                                        newVoltage <= LookDownElectrochromicDetector.CLEAR_EPSILON &&
                                        lastSentFilmVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON ->
                                        lastSentFilmVoltage
                                    else -> newVoltage
                                }
                                res = detector.onPoseSample(
                                    rawElevationDeg = rawElev,
                                    rawYawDeg = rawYaw,
                                    currentFilmVoltage = effectiveVoltageArg,
                                    config = loopConfig,
                                    nowMs = now,
                                    rawRollDeg = rawRoll,
                                )
                            }
                            capturedBaselineConfig?.let { toPersist ->
                                scope.launch { prefs.setVitureElectrochromicConfig(toPersist) }
                            }
                            if (prevPhase != res.phase) {
                                if (res.phase == LookDownPhase.PENDING_LOOK_UP_CALIBRATE_SETTLE) {
                                    Log.i(
                                        TAG,
                                        "Quick look-up armed calibration (relPitch=${res.relativeElevationDeg}, settleMs=${loopConfig.lookUpRecalibrateSettleMs})",
                                    )
                                    onExternalToast?.invoke("Look-up detected — calibrating when settled", CALIBRATION_TOAST_MS)
                                } else if (prevPhase == LookDownPhase.PENDING_LOOK_UP_CALIBRATE &&
                                    res.phase != LookDownPhase.AWAITING_SECOND_LOOK_UP_CALIBRATE &&
                                    res.action == LookDownElectrochromicDetector.Action.None
                                ) {
                                    Log.d(TAG, "Quick look-up glance cancelled before hold (${res.relativeElevationDeg}°) -> ${res.phase}")
                                }
                            }
                            if (res.action is LookDownElectrochromicDetector.Action.TriggerRecalibrate) {
                                val triggerAct = res.action as LookDownElectrochromicDetector.Action.TriggerRecalibrate
                                Log.i(TAG, "Quick look-up triggering full recalibration (relPitch=${res.relativeElevationDeg})")
                                recalibrateAndRestoreNormal(reason = triggerAct.reason)
                                onExternalToast?.invoke("Recalibrated", CALIBRATION_TOAST_MS)
                                delay(POLL_INTERVAL_MS)
                                continue
                            }
                            when (val act = res.action) {
                                is LookDownElectrochromicDetector.Action.ClearFilm -> {
                                    rememberPositiveVoltage(act.savedVoltage)
                                    lastSentFilmVoltage = 0f
                                    lastSentFilmAtMs = now
                                    recalibrateGraceUntilMs = 0L
                                    val rc = VitureSdkBridge.setFilmVoltage(0f)
                                    if (rc == 0) {
                                        newVoltage = 0f
                                        syncClearSideModeAsync(act.trigger, act.lookAwayDirection, loopConfig)
                                    } else {
                                        Log.w(TAG, "Auto-clear setFilmVoltage(0f) failed rc=$rc — reverting phase")
                                        res = synchronized(detectorLock) { detector.revertFailedClear() }
                                    }
                                    lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                                }
                                is LookDownElectrochromicDetector.Action.RestoreFilm -> {
                                    lastSentFilmVoltage = act.targetVoltage
                                    lastSentFilmAtMs = now
                                    val rc = VitureSdkBridge.setFilmVoltage(act.targetVoltage)
                                    if (rc == 0) {
                                        newVoltage = act.targetVoltage
                                        restoreClearSideModeAsync()
                                    } else {
                                        Log.w(TAG, "Auto-restore setFilmVoltage(${act.targetVoltage}) failed rc=$rc — keeping saved tint")
                                        res = synchronized(detectorLock) { detector.revertFailedRestore(act.targetVoltage) }
                                    }
                                    lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                                }
                                is LookDownElectrochromicDetector.Action.EnterLookUpPark -> {
                                    rememberPositiveVoltage(act.savedVoltage)
                                    lastSentFilmVoltage = 0f
                                    lastSentFilmAtMs = now
                                    recalibrateGraceUntilMs = 0L
                                    val rc = VitureSdkBridge.setFilmVoltage(0f)
                                    if (rc == 0) {
                                        newVoltage = 0f
                                    } else {
                                        Log.w(TAG, "${act.source} enter setFilmVoltage(0f) failed rc=$rc")
                                    }
                                    lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                                    enterLookUpParkAsync(loopConfig, act.source)
                                }
                                is LookDownElectrochromicDetector.Action.ExitLookUpPark -> {
                                    if (act.writeFilm && act.targetVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON) {
                                        lastSentFilmVoltage = act.targetVoltage
                                        lastSentFilmAtMs = now
                                        val rc = VitureSdkBridge.setFilmVoltage(act.targetVoltage)
                                        if (rc == 0) {
                                            newVoltage = act.targetVoltage
                                        } else {
                                            Log.w(TAG, "${act.source} exit setFilmVoltage(${act.targetVoltage}) failed rc=$rc")
                                        }
                                        lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                                    }
                                    exitLookUpParkAsync(targetVoltage = act.targetVoltage, writeFilm = false)
                                }
                                is LookDownElectrochromicDetector.Action.TriggerRecalibrate -> Unit
                                LookDownElectrochromicDetector.Action.None -> {
                                    if (!res.lookUpParked &&
                                        res.clearTrigger != ClearTrigger.NONE &&
                                        (
                                            res.clearTrigger != _state.value.clearTrigger ||
                                                res.lookAwayDirection != _state.value.lookAwayDirection
                                            )
                                    ) {
                                        syncClearSideModeAsync(res.clearTrigger, res.lookAwayDirection, loopConfig)
                                    }
                                }
                            }
                            if (!connectionCoordinator.isAttemptActive(attemptId)) break
                            _state.update {
                                it.copy(
                                    filmVoltage = newVoltage,
                                    smoothedRawElevationDeg = res.smoothedRawElevationDeg,
                                    relativeElevationDeg = res.relativeElevationDeg,
                                    smoothedRawYawDeg = res.smoothedRawYawDeg,
                                    relativeYawDeg = res.relativeYawDeg,
                                    yawCenterOffsetDeg = res.yawCenterOffsetDeg,
                                    smoothedRawRollDeg = res.smoothedRawRollDeg,
                                    relativeRollDeg = res.relativeRollDeg,
                                    lookDownPhase = res.phase,
                                    clearTrigger = res.clearTrigger,
                                    lookAwayDirection = res.lookAwayDirection,
                                    tintManuallyOff = res.tintManuallyOff,
                                    lookUpParked = res.lookUpParked,
                                    parkSource = res.parkSource,
                                    dwellProgress = res.dwellProgress,
                                    steadyAutoCenterProgress = res.steadyAutoCenterProgress,
                                    savedVoltageBeforeClear = res.savedVoltageBeforeClear,
                                )
                            }
                        }
                    }
                }

                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun isSupportedViture(device: UsbDevice): Boolean {
        if (VitureModels.isVitureDevice(device.vendorId, device.productId)) return true
        return device.vendorId == VitureModels.VITURE_VENDOR_ID &&
            VitureSdkBridge.isProductIdValid(device.productId)
    }

    private fun resolveMarketName(productId: Int): String {
        val sdkName = VitureSdkBridge.getMarketName(productId).trim()
        return sdkName.ifEmpty { VitureModels.fallbackDisplayName(productId) }
    }

    private fun formatSignedDeg(value: Float): String {
        val rounded = kotlin.math.round(value).toInt()
        return if (rounded > 0) "+${rounded}°" else "${rounded}°"
    }

    private fun rememberPositiveVoltage(voltage: Float?) {
        if (voltage != null && voltage.isFinite() && voltage > LookDownElectrochromicDetector.CLEAR_EPSILON) {
            lastPositiveFilmVoltage = voltage.coerceIn(0f, 1f)
        }
    }

    private fun snapVoltageToHardware(voltage: Float, maxLevel: Int): Float {
        val clamped = voltage.coerceIn(0f, 1f)
        return if (maxLevel > 0) {
            val rounded = kotlin.math.round(clamped * maxLevel).toInt().coerceIn(0, maxLevel)
            (rounded.toFloat() / maxLevel.toFloat()).coerceIn(0f, 1f)
        } else {
            clamped
        }
    }

    fun release() {
        cancelGraceFallbackTimer()
        cancelPendingRetry()
        wearRecalibrateJob?.cancel()
        wearRecalibrateJob = null
        configJob?.cancel()
        if (!configLoaded) {
            configLoaded = true
            configLoadedDeferred.complete(Unit)
        }
        pollJob?.cancel()
        if (started) {
            started = false
            try {
                context.unregisterReceiver(usbReceiver)
            } catch (_: Throwable) {
            }
        }
        disconnect()
    }

    private fun anyGestureEnabled(cfg: VitureElectrochromicConfig): Boolean =
        headGesturesEnabled && hasIndividualGestureEnabled(cfg)

    companion object {
        private const val TAG = "VitureGlassesCtrl"
        private const val ACTION_USB_PERMISSION = "com.portalpad.app.viture.USB_PERMISSION"
        private const val REQUEST_CODE_USB_PERMISSION = 0x5649
        private const val PER_USER_RANGE = 100_000
        private const val SILENT_GRANT_GRACE_TIMEOUT_MS = 2500L
        private const val CONFIG_LOAD_TIMEOUT_MS = 1500L
        private const val POLL_INTERVAL_MS = 50L
        private const val OWN_WRITE_ECHO_WINDOW_MS = 1200L
        private const val RECALIBRATE_ECHO_GRACE_MS = 900L
        private const val CALIBRATION_TOAST_MS = 1400L
        private const val FILM_READ_RETRY_MS = 1000L

        private fun hasIndividualGestureEnabled(cfg: VitureElectrochromicConfig): Boolean =
            cfg.autoClearEnabled ||
                cfg.lookAwayEnabled ||
                cfg.lookUpRecalibrateEnabled ||
                cfg.rightTiltToggleEnabled

        internal fun resolveClearDockTarget(
            trigger: ClearTrigger,
            direction: LookAwayDirection,
            cfg: VitureElectrochromicConfig,
        ): Pair<com.portalpad.app.data.SideCorner, Int>? {
            val lookAwayTarget: Pair<com.portalpad.app.data.SideCorner, Int>? =
                if (!cfg.lookAwaySideModeEnabled) {
                    null
                } else if (cfg.lookAwaySeparateLeftRightSideMode) {
                    when (direction) {
                        LookAwayDirection.LEFT -> cfg.lookAwayLeftSideCorner to cfg.lookAwayLeftSideSizePct
                        LookAwayDirection.RIGHT -> cfg.lookAwayRightSideCorner to cfg.lookAwayRightSideSizePct
                        LookAwayDirection.NONE -> cfg.lookAwaySideCorner to cfg.lookAwaySideSizePct
                    }
                } else {
                    cfg.lookAwaySideCorner to cfg.lookAwaySideSizePct
                }
            return when (trigger) {
                ClearTrigger.LOOK_DOWN ->
                    if (cfg.lookDownSideModeEnabled) cfg.lookDownSideCorner to cfg.lookDownSideSizePct else null
                ClearTrigger.LOOK_AWAY -> lookAwayTarget
                ClearTrigger.BOTH ->
                    (if (cfg.lookDownSideModeEnabled) cfg.lookDownSideCorner to cfg.lookDownSideSizePct else null)
                        ?: lookAwayTarget
                ClearTrigger.NONE -> null
            }
        }
    }
}
