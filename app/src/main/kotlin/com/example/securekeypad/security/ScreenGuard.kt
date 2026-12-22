package com.example.securekeypad.security

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import java.util.function.Consumer

/** Screen protections for one activity, and checks for signs that someone else is watching. */
class ScreenGuard(private val activity: Activity, private val onRiskChanged: () -> Unit) {
    private var beingRecorded = false
    private var recordingCallback: Consumer<Int>? = null

    /** Call from onCreate, before any content is shown. */
    fun protectWindow() {
        val window = activity.window
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) window.setHideOverlayWindows(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) activity.setRecentsScreenshotEnabled(false)
    }

    /** Call from onStart. */
    fun startWatching() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        val callback = Consumer<Int> { state ->
            beingRecorded = state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
            onRiskChanged()
        }
        recordingCallback = callback
        val initial = activity.windowManager.addScreenRecordingCallback(activity.mainExecutor, callback)
        beingRecorded = initial == WindowManager.SCREEN_RECORDING_STATE_VISIBLE
    }

    /** Call from onStop. */
    fun stopWatching() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
        recordingCallback?.let(activity.windowManager::removeScreenRecordingCallback)
        recordingCallback = null
        beingRecorded = false
    }

    /** Plain-language reasons not to open the keypad. Empty means nothing suspicious was found. */
    fun risks(): List<String> = buildList {
        if (beingRecorded) add("The screen is being recorded or shared.")

        val displays = activity.getSystemService(DisplayManager::class.java)
        if (displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()) {
            add("The screen is being shown on another display.")
        }

        activity.getSystemService(AccessibilityManager::class.java)
            .getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .filter(::canReadScreenWithoutBeingAnAccessibilityTool)
            .forEach { service ->
                val name = service.resolveInfo?.loadLabel(activity.packageManager) ?: "An unknown app"
                add("\"$name\" is allowed to read and control the screen.")
            }
    }

    private fun canReadScreenWithoutBeingAnAccessibilityTool(service: AccessibilityServiceInfo): Boolean {
        val canRead = service.capabilities and
            AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0
        // Before Android 12 a genuine tool cannot be told apart, so do not lock out its users.
        return canRead && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !service.isAccessibilityTool
    }
}
