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
import com.portalpad.app.data.PreferencesRepository
import com.portalpad.app.service.BoundShellBackend
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * App-scoped controller managing VITURE USB connection, electrochromic lens tint
 * control, and IMU-driven Look-Down Auto-Clear.
 *
 * Completely dormant when non-VITURE displays (XREAL, HDMI monitors, TVs) are used.
 */
class VitureGlassesController(
    private val context: Context,
    private val prefs: PreferencesRepository,
    private val scope: CoroutineScope,
    private val privilegedBackendProvider: () -> BoundShellBackend? = { null },
    private val privilegedModeActiveProvider: () -> Boolean = { false },
) {
    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    // Dedicated single thread serializes all USB/SDK calls so open/close/setFilm/IMU never race.
    private val sdkExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "VitureSdkThread").apply { isDaemon = true }
    }
    private val sdkDispatcher = sdkExecutor.asCoroutineDispatcher()

    private val detector = LookDownElectrochromicDetector()
    private val _state = MutableStateFlow(VitureRuntimeState(sdkAvailable = VitureSdkBridge.isAvailable))
    val state: StateFlow<VitureRuntimeState> = _state.asStateFlow()

    @Volatile private var currentConfig: VitureElectrochromicConfig = VitureElectrochromicConfig()
    @Volatile private var activeDevice: UsbDevice? = null
    @Volatile private var activeConnection: UsbDeviceConnection? = null
    @Volatile private var lastObservedFilmSeq: Long = -1L
    @Volatile private var lastSentFilmVoltage: Float = 0f
    @Volatile private var lastSentFilmAtMs: Long = 0L
    @Volatile private var filmVoltageReadable: Boolean = false
    @Volatile private var filmVoltageConfirmed: Boolean = false
    @Volatile private var silentGrantInFlight: Boolean = false
    @Volatile private var pendingPopupAfterSilentGrant: Boolean = false
    @Volatile private var pendingFallbackDeviceName: String? = null
    @Volatile private var permissionPromptInFlightFor: String? = null
    @Volatile private var connectingDeviceName: String? = null
    @Volatile private var started: Boolean = false

    private var pollJob: Job? = null
    private var configJob: Job? = null
    private var silentGrantTimeoutJob: Job? = null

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
                        if (permissionPromptInFlightFor == device.deviceName) {
                            permissionPromptInFlightFor = null
                        }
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
                        if (permissionPromptInFlightFor == device.deviceName) {
                            permissionPromptInFlightFor = null
                        }
                        if (pendingFallbackDeviceName == device.deviceName) {
                            cancelGraceFallbackTimer()
                        }
                    }
                    val cur = activeDevice
                    if (device != null && cur != null && device.deviceName == cur.deviceName) {
                        Log.i(TAG, "VITURE USB detached: PID=0x${device.productId.toString(16)}")
                        disconnect("VITURE glasses disconnected")
                    }
                }
            }
        }
    }

    /** Registers USB receivers, starts observing preferences, and performs an initial device scan. */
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
            prefs.vitureElectrochromicConfig.collectLatest { incoming ->
                val sanitized = incoming.sanitized()
                val prev = currentConfig
                currentConfig = sanitized
                handleConfigTransition(prev, sanitized)
            }
        }

        // Silent scan on launch (only auto-connect if permission was already granted).
        scanAndConnect(requestPermissionIfMissing = false)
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

        // Already connected to this exact device.
        if (activeDevice?.deviceName == device.deviceName && _state.value.isConnected) {
            return
        }

        if (mgr.hasPermission(device)) {
            cancelGraceFallbackTimer()
            connectToDevice(device)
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
        if (connectingDeviceName == device.deviceName ||
            (activeDevice?.deviceName == device.deviceName && _state.value.isConnected)
        ) {
            return
        }
        val mgr = usbManager ?: return
        if (mgr.hasPermission(device)) {
            cancelGraceFallbackTimer()
            Log.i(TAG, "VITURE attached with permission granted: PID=0x${device.productId.toString(16)}")
            connectToDevice(device)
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
        if (connectingDeviceName == device.deviceName ||
            (activeDevice?.deviceName == device.deviceName && _state.value.isConnected)
        ) {
            cancelGraceFallbackTimer()
            return
        }
        val hadPendingAttachFallback = pendingFallbackDeviceName == device.deviceName
        cancelGraceFallbackTimer()
        if (mgr.hasPermission(device)) {
            connectToDevice(device)
        } else {
            attemptSilentGrantThenConnect(
                device = device,
                requestPopupIfMissing = hadPendingAttachFallback,
            )
        }
    }

    private fun scheduleGraceFallbackTimer(device: UsbDevice) {
        if (pendingFallbackDeviceName == device.deviceName && silentGrantTimeoutJob?.isActive == true) {
            return
        }
        cancelGraceFallbackTimer()
        pendingFallbackDeviceName = device.deviceName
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
            if (pendingFallbackDeviceName != device.deviceName) return@launch
            pendingFallbackDeviceName = null
            val mgr = usbManager ?: return@launch
            val stillAttached = mgr.deviceList.values.any { it.deviceName == device.deviceName }
            if (!stillAttached) return@launch
            if (activeDevice?.deviceName == device.deviceName && _state.value.isConnected) return@launch
            if (mgr.hasPermission(device)) {
                connectToDevice(device)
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
        pendingFallbackDeviceName = null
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
                if (mgr.hasPermission(device)) {
                    pendingPopupAfterSilentGrant = false
                    connectToDevice(device)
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
                    val hasNow = mgr.hasPermission(device)
                    Log.i(
                        TAG,
                        "Silent USB grant invoked=$invoked hasPermission=$hasNow user=$userId PID=0x${device.productId.toString(16)}",
                    )
                    if (hasNow) {
                        pendingPopupAfterSilentGrant = false
                        permissionPromptInFlightFor = null
                        connectToDevice(device)
                        return@launch
                    }
                }
                val showPopup = pendingPopupAfterSilentGrant
                pendingPopupAfterSilentGrant = false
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
            permissionPromptInFlightFor = null
            connectToDevice(device)
            return
        }
        if (permissionPromptInFlightFor == device.deviceName) {
            return
        }
        permissionPromptInFlightFor = device.deviceName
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
            permissionPromptInFlightFor = null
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

        val updated = detector.onManualFilmChanged(snapped)
        filmVoltageReadable = true
        filmVoltageConfirmed = true
        lastSentFilmVoltage = snapped
        lastSentFilmAtMs = SystemClock.elapsedRealtime()
        _state.update {
            it.copy(
                filmVoltage = snapped,
                savedVoltageBeforeClear = updated.savedVoltageBeforeClear,
                lookDownPhase = updated.phase,
                clearTrigger = updated.clearTrigger,
                tintManuallyOff = updated.tintManuallyOff,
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

    /** Saves the current smoothed pitch & yaw as the user's `0°` straight-ahead reference. */
    fun calibrateStraightAhead() {
        val rawPitch = detector.lastSmoothedRawElevationDeg
        val rawYaw = detector.calibrateYawCenterToCurrent()
        if (rawPitch == null && rawYaw == null) return
        val updated = if (rawPitch != null) {
            currentConfig.copy(baselinePitchOffsetDeg = rawPitch).sanitized()
        } else {
            currentConfig
        }
        currentConfig = updated
        if (rawPitch != null) {
            scope.launch { prefs.setVitureElectrochromicConfig(updated) }
        }
        _state.update {
            it.copy(
                relativeElevationDeg = if (rawPitch != null) 0f else it.relativeElevationDeg,
                relativeYawDeg = if (rawYaw != null) 0f else it.relativeYawDeg,
                yawCenterOffsetDeg = rawYaw ?: it.yawCenterOffsetDeg,
                statusMessage = when {
                    rawPitch != null && rawYaw != null ->
                        "Straight-ahead calibrated (pitch ${formatSignedDeg(rawPitch)}, yaw centered)."
                    rawPitch != null ->
                        "Straight-ahead pitch calibrated (${formatSignedDeg(rawPitch)})."
                    else -> "Straight-ahead yaw centered."
                },
            )
        }
    }

    /** Resets baseline pitch offset to `0°` and re-captures yaw center on next pose sample. */
    fun resetBaselineOffset() {
        detector.resetYawCenter()
        val updated = currentConfig.copy(baselinePitchOffsetDeg = 0f).sanitized()
        currentConfig = updated
        scope.launch { prefs.setVitureElectrochromicConfig(updated) }
        _state.update {
            it.copy(
                relativeElevationDeg = detector.lastSmoothedRawElevationDeg,
                relativeYawDeg = null,
                yawCenterOffsetDeg = null,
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
        permissionPromptInFlightFor = null
        pendingPopupAfterSilentGrant = false
        pollJob?.cancel()
        pollJob = null
        detector.reset()
        lastObservedFilmSeq = -1L
        filmVoltageReadable = false
        filmVoltageConfirmed = false
        val oldConn = activeConnection
        connectingDeviceName = null
        activeDevice = null
        activeConnection = null

        _state.update {
            VitureRuntimeState(
                connectionStatus = VitureConnectionStatus.DISCONNECTED,
                sdkAvailable = VitureSdkBridge.isAvailable,
                statusMessage = message,
            )
        }

        scope.launch(sdkDispatcher) {
            VitureSdkBridge.close()
            runCatching { oldConn?.close() }
        }
    }

    private fun connectToDevice(device: UsbDevice) {
        val mgr = usbManager ?: return
        if (connectingDeviceName == device.deviceName ||
            (activeDevice?.deviceName == device.deviceName && _state.value.isConnected)
        ) {
            return
        }
        connectingDeviceName = device.deviceName
        _state.update {
            it.copy(
                connectionStatus = VitureConnectionStatus.CONNECTING,
                productId = device.productId,
                marketName = resolveMarketName(device.productId),
                statusMessage = "Connecting to ${resolveMarketName(device.productId)}…",
            )
        }

        scope.launch(sdkDispatcher) {
            try {
                pollJob?.cancel()
                pollJob = null
                VitureSdkBridge.close()
                runCatching { activeConnection?.close() }
                activeConnection = null
                activeDevice = null
                filmVoltageReadable = false
                filmVoltageConfirmed = false
                detector.reset()

                val conn = runCatching { mgr.openDevice(device) }.getOrNull()
                if (conn == null) {
                    _state.update {
                        it.copy(
                            connectionStatus = VitureConnectionStatus.ERROR,
                            statusMessage = "Could not open USB connection to glasses.",
                        )
                    }
                    return@launch
                }

                val rc = VitureSdkBridge.open(device.productId, conn.fileDescriptor)
                if (rc != 0) {
                    runCatching { conn.close() }
                    _state.update {
                        it.copy(
                            connectionStatus = VitureConnectionStatus.ERROR,
                            statusMessage = "VITURE SDK init failed (code $rc).",
                        )
                    }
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
            // Snapshot sequence AFTER initial read so only subsequent live hardware events count as manual toggles.
            lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
            val marketName = resolveMarketName(device.productId)

            if (maxFilm <= 0) {
                _state.update {
                    VitureRuntimeState(
                        connectionStatus = VitureConnectionStatus.UNSUPPORTED_FILM,
                        marketName = marketName,
                        productId = device.productId,
                        deviceType = devType,
                        maxFilmLevel = 0,
                        filmVoltage = 0f,
                        sdkAvailable = true,
                        statusMessage = "$marketName does not support electrochromic film.",
                    )
                }
                return@launch
            }

            val hasPositiveInitial = reportedVoltage != null &&
                reportedVoltage > LookDownElectrochromicDetector.CLEAR_EPSILON
            val effectiveVoltage = LookDownElectrochromicDetector.resolveInitialFilmVoltage(reportedVoltage)
            filmVoltageReadable = true
            filmVoltageConfirmed = hasPositiveInitial
            detector.initializeFilmState(effectiveVoltage)
            if (!hasPositiveInitial) {
                Log.i(
                    TAG,
                    "Startup film read was $reportedVoltage for $marketName — assuming Tinted (1.0f) until a live change arrives.",
                )
            }

            val anyEnabled = currentConfig.autoClearEnabled || currentConfig.lookAwayEnabled
            var imuOpened = false
            if (anyEnabled) {
                imuOpened = VitureSdkBridge.openImu() == 0
                if (!imuOpened) {
                    Log.w(TAG, "openImu failed for $marketName (PID=0x${device.productId.toString(16)})")
                }
            }

            _state.update {
                VitureRuntimeState(
                    connectionStatus = VitureConnectionStatus.CONNECTED,
                    marketName = marketName,
                    productId = device.productId,
                    deviceType = devType,
                    maxFilmLevel = maxFilm,
                    filmVoltage = effectiveVoltage,
                    lookDownPhase = when {
                        detector.isTintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                        anyEnabled && imuOpened -> LookDownPhase.NORMAL_VIEWING
                        else -> LookDownPhase.IDLE
                    },
                    tintManuallyOff = detector.isTintManuallyOff,
                    imuActive = imuOpened,
                    sdkAvailable = true,
                    statusMessage = if (!imuOpened && anyEnabled) {
                        "Tint connected; head-tracking IMU unavailable in current glasses mode."
                    } else {
                        null
                    },
                )
            }

            startPollingLoop()
            } finally {
                if (connectingDeviceName == device.deviceName) {
                    connectingDeviceName = null
                }
            }
        }
    }

    private fun handleConfigTransition(
        prev: VitureElectrochromicConfig,
        next: VitureElectrochromicConfig,
    ) {
        val prevAny = prev.autoClearEnabled || prev.lookAwayEnabled
        val nextAny = next.autoClearEnabled || next.lookAwayEnabled

        if (!prev.lookAwayEnabled && next.lookAwayEnabled) {
            detector.resetYawCenter()
        }

        if (prevAny && !nextAny) {
            applyDetectorDisableResult(detector.onDisabled(), closeImu = true)
        } else {
            if (prev.autoClearEnabled && !next.autoClearEnabled) {
                applyDetectorDisableResult(detector.onLookDownDisabled(), closeImu = false)
            }
            if (prev.lookAwayEnabled && !next.lookAwayEnabled) {
                applyDetectorDisableResult(detector.onLookAwayDisabled(), closeImu = false)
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
        val restore = (result.action as? LookDownElectrochromicDetector.Action.RestoreFilm)?.targetVoltage
        _state.update {
            it.copy(
                lookDownPhase = result.phase,
                clearTrigger = result.clearTrigger,
                tintManuallyOff = result.tintManuallyOff,
                dwellProgress = result.dwellProgress,
                savedVoltageBeforeClear = result.savedVoltageBeforeClear,
                filmVoltage = restore ?: it.filmVoltage,
            )
        }
        scope.launch(sdkDispatcher) {
            if (restore != null && _state.value.supportsElectrochromic) {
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

    private fun syncImuRunningState() {
        if (!_state.value.supportsElectrochromic) return
        val anyEnabled = currentConfig.autoClearEnabled || currentConfig.lookAwayEnabled
        scope.launch(sdkDispatcher) {
            if (anyEnabled && !_state.value.imuActive) {
                val ok = VitureSdkBridge.openImu() == 0
                _state.update {
                    it.copy(
                        imuActive = ok,
                        lookDownPhase = when {
                            detector.isTintManuallyOff -> LookDownPhase.PAUSED_TINT_OFF
                            ok -> LookDownPhase.NORMAL_VIEWING
                            else -> LookDownPhase.IDLE
                        },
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

    private fun startPollingLoop() {
        pollJob?.cancel()
        pollJob = scope.launch(sdkDispatcher) {
            var lastPoseSeq = -1f
            var lastFilmReadRetryMs = 0L
            while (isActive && activeDevice != null) {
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
                    if (cached >= 0f && !echoOfOwnWrite) {
                        filmVoltageReadable = true
                        filmVoltageConfirmed = true
                        val manual = detector.onManualFilmChanged(cached)
                        _state.update {
                            it.copy(
                                filmVoltage = cached.coerceIn(0f, 1f),
                                savedVoltageBeforeClear = manual.savedVoltageBeforeClear,
                                lookDownPhase = manual.phase,
                                clearTrigger = manual.clearTrigger,
                                tintManuallyOff = manual.tintManuallyOff,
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
                        filmVoltageConfirmed = true
                        filmVoltageReadable = true
                        lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                        if (!_state.value.isTemporarilyCleared && !detector.isTintManuallyOff) {
                            _state.update { it.copy(filmVoltage = readBack.coerceIn(0f, 1f)) }
                        }
                    } else {
                        // Keep sequence aligned with our own poll so a stale 0% isn't re-read as a button press.
                        lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                    }
                }

                // 2) Feed head-pose elevation & yaw into the unified detector.
                val anyEnabled = currentConfig.autoClearEnabled || currentConfig.lookAwayEnabled
                if (anyEnabled && _state.value.imuActive) {
                    val snap = VitureSdkBridge.getPoseSnapshot()
                    if (snap != null && snap.size >= 9) {
                        val seq = snap[8]
                        val devType = snap[7].toInt()
                        if (seq != lastPoseSeq) {
                            lastPoseSeq = seq
                            val rawElev = LookDownElectrochromicDetector.normalizeElevationDeg(snap, devType)
                            val rawYaw = LookDownElectrochromicDetector.normalizeYawDeg(snap, devType)
                            val now = SystemClock.elapsedRealtime()
                            val currentVoltageArg = if (filmVoltageReadable) _state.value.filmVoltage else -1f
                            var res = detector.onPoseSample(
                                rawElevationDeg = rawElev,
                                rawYawDeg = rawYaw,
                                currentFilmVoltage = currentVoltageArg,
                                config = currentConfig,
                                nowMs = now,
                            )
                            var newVoltage = _state.value.filmVoltage
                            when (val act = res.action) {
                                is LookDownElectrochromicDetector.Action.ClearFilm -> {
                                    lastSentFilmVoltage = 0f
                                    lastSentFilmAtMs = now
                                    val rc = VitureSdkBridge.setFilmVoltage(0f)
                                    if (rc == 0) {
                                        newVoltage = 0f
                                    } else {
                                        Log.w(TAG, "Auto-clear setFilmVoltage(0f) failed rc=$rc — reverting phase")
                                        res = detector.revertFailedClear()
                                    }
                                    lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                                }
                                is LookDownElectrochromicDetector.Action.RestoreFilm -> {
                                    lastSentFilmVoltage = act.targetVoltage
                                    lastSentFilmAtMs = now
                                    val rc = VitureSdkBridge.setFilmVoltage(act.targetVoltage)
                                    if (rc == 0) {
                                        newVoltage = act.targetVoltage
                                    } else {
                                        Log.w(TAG, "Auto-restore setFilmVoltage(${act.targetVoltage}) failed rc=$rc — keeping saved tint")
                                        res = detector.revertFailedRestore(act.targetVoltage)
                                    }
                                    lastObservedFilmSeq = VitureSdkBridge.getFilmSequence()
                                }
                                LookDownElectrochromicDetector.Action.None -> Unit
                            }
                            _state.update {
                                it.copy(
                                    filmVoltage = newVoltage,
                                    smoothedRawElevationDeg = res.smoothedRawElevationDeg,
                                    relativeElevationDeg = res.relativeElevationDeg,
                                    smoothedRawYawDeg = res.smoothedRawYawDeg,
                                    relativeYawDeg = res.relativeYawDeg,
                                    yawCenterOffsetDeg = res.yawCenterOffsetDeg,
                                    lookDownPhase = res.phase,
                                    clearTrigger = res.clearTrigger,
                                    tintManuallyOff = res.tintManuallyOff,
                                    dwellProgress = res.dwellProgress,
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

    fun release() {
        cancelGraceFallbackTimer()
        configJob?.cancel()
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

    companion object {
        private const val TAG = "VitureGlassesCtrl"
        private const val ACTION_USB_PERMISSION = "com.portalpad.app.viture.USB_PERMISSION"
        private const val REQUEST_CODE_USB_PERMISSION = 0x5649
        private const val PER_USER_RANGE = 100_000
        private const val SILENT_GRANT_GRACE_TIMEOUT_MS = 2500L
        private const val POLL_INTERVAL_MS = 50L
        private const val OWN_WRITE_ECHO_WINDOW_MS = 1200L
        private const val FILM_READ_RETRY_MS = 1000L
    }
}
