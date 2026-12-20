package com.portalpad.app.viture

import android.app.Activity
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import com.portalpad.app.PortalPadApp

/**
 * Translucent, no-history trampoline for [UsbManager.ACTION_USB_DEVICE_ATTACHED].
 *
 * Wiring `@xml/viture_usb_device_filter` to this dedicated activity lets Android
 * offer the "Always open PortalPad Ultra when connected" checkbox once and
 * silently grant USB access on future plug-ins without bringing MainActivity
 * or Settings to the foreground.
 */
class VitureUsbAttachActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleUsbIntent(intent)
        closeSilently()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbIntent(intent)
        closeSilently()
    }

    private fun handleUsbIntent(incoming: Intent?) {
        if (incoming?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device: UsbDevice? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            incoming.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            incoming.getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
        if (device != null) {
            (applicationContext as? PortalPadApp)?.vitureGlasses?.onUsbDeviceAttached(device)
        }
    }

    private fun closeSilently() {
        finishAndRemoveTask()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
