package com.example.securekeypad.security

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.InputEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import java.util.function.Consumer

/** Screen protections for one activity, and checks for signs that someone else is watching. */
class ScreenGuard(private val activity: Activity, private val onRiskChanged: () -> Unit) {
    private var beingRecorded = false

    /** Undoes everything startWatching did. */
    private val stopActions = mutableListOf<() -> Unit>()

    private val accessibility by lazy { activity.getSystemService(AccessibilityManager::class.java) }
    private val displays by lazy { activity.getSystemService(DisplayManager::class.java) }
    private val audio by lazy { activity.getSystemService(AudioManager::class.java) }

    /** Call from onCreate, before any content is shown. */
    fun protectWindow() {
        val window = activity.window
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity.setRecentsScreenshotEnabled(false)
    }

    /** Call from onStart. Reports a risk that begins while a secret is being typed, not only before. */
    fun startWatching() {
        val mainHandler = Handler(Looper.getMainLooper())
        val displayListener = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = onRiskChanged()
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) = Unit
        }
        displays.registerDisplayListener(displayListener, mainHandler)
        stopActions += { displays.unregisterDisplayListener(displayListener) }

        val debuggingObserver = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) = onRiskChanged()
        }
        val debuggingSetting = Settings.Global.getUriFor(Settings.Global.ADB_ENABLED)
        activity.contentResolver.registerContentObserver(debuggingSetting, false, debuggingObserver)
        stopActions += { activity.contentResolver.unregisterContentObserver(debuggingObserver) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val listener = AudioManager.OnModeChangedListener { onRiskChanged() }
            audio.addOnModeChangedListener(activity.mainExecutor, listener)
            stopActions += { audio.removeOnModeChangedListener(listener) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val listener = AccessibilityManager.AccessibilityServicesStateChangeListener { onRiskChanged() }
            accessibility.addAccessibilityServicesStateChangeListener(activity.mainExecutor, listener)
            stopActions += { accessibility.removeAccessibilityServicesStateChangeListener(listener) }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val callback = Consumer<Int> { state ->
                beingRecorded = state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
                onRiskChanged()
            }
            val initial = activity.windowManager.addScreenRecordingCallback(activity.mainExecutor, callback)
            beingRecorded = initial == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
            stopActions += { activity.windowManager.removeScreenRecordingCallback(callback) }
        }
    }

    /** Call from onStop. */
    fun stopWatching() {
        stopActions.forEach { it() }
        stopActions.clear()
        beingRecorded = false
    }

    /** Plain-language reasons not to open the keypad. Empty means nothing suspicious was found. */
    fun risks(): List<String> = buildList {
        if (beingRecorded) add("The screen is being recorded or shared.")

        if (displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()) {
            add("The screen is being shown on another display.")
        }

        if (Settings.Global.getInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 0) != 0) {
            add("USB debugging is on, so a computer could control this phone. Turn it off in Developer options.")
        }

        enabledServices().filter(::canReadScreenWithoutBeingAnAccessibilityTool).forEach { service ->
            val name = service.resolveInfo?.loadLabel(activity.packageManager) ?: "An unknown app"
            add("\"$name\" is allowed to read and control the screen.")
        }
    }

    /** A scammer often stays on the phone while the customer pays, so payments wait until the call ends. */
    fun paymentRisks(): List<String> = risks() + listOfNotNull(
        "You are on a call. A real bank never asks you to pay or move money during a call."
            .takeIf { audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION },
    )

    /**
     * True for a tap or key press made by software instead of a person. A real touchscreen or
     * keyboard has a device number of 1 or more. Best effort only: a rooted phone, or a computer with USB debugging, can fake it.
     */
    fun isMadeBySoftware(event: InputEvent) = event.deviceId < 1 && !accessibilityToolMayTap()

    /** TalkBack and similar tools tap for their users, so their taps are let through. */
    private fun accessibilityToolMayTap() = accessibility.isTouchExplorationEnabled ||
        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && enabledServices().any { it.isAccessibilityTool })

    private fun enabledServices() =
        accessibility.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)

    private fun canReadScreenWithoutBeingAnAccessibilityTool(service: AccessibilityServiceInfo): Boolean {
        val canRead = service.capabilities and
            AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0
        // Before Android 12 a genuine tool cannot be told apart, so do not lock out its users.
        return canRead && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !service.isAccessibilityTool
    }
}
