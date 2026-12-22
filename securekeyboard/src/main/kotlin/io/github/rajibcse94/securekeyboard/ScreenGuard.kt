package io.github.rajibcse94.securekeyboard

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
class ScreenGuard(
    private val activity: Activity,
    private val policy: SecurityPolicy = SecurityPolicy(),
    private val onRiskChanged: () -> Unit,
) {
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

        val settingsObserver = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) = onRiskChanged()
        }
        val settings = listOf(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED)) +
            TAP_DISPLAY_SETTINGS.map(Settings.System::getUriFor)
        settings.forEach { activity.contentResolver.registerContentObserver(it, false, settingsObserver) }
        stopActions += { activity.contentResolver.unregisterContentObserver(settingsObserver) }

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

    /** Reasons not to type a secret now. Empty means nothing suspicious was found. */
    fun risks(): List<Risk> = risks(checkCalls = policy.stopDuringCalls)

    /** [checkCalls] true also reports a phone or internet call, whatever the policy says. */
    fun risks(checkCalls: Boolean): List<Risk> = buildList {
        fun found(kind: Risk.Kind, message: Int, vararg details: Any) = add(Risk(kind, activity.getString(message, *details)))

        if (beingRecorded) found(Risk.Kind.SCREEN_RECORDED, R.string.securekeyboard_risk_recorded)

        if (displays.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).isNotEmpty()) {
            found(Risk.Kind.OTHER_DISPLAY, R.string.securekeyboard_risk_other_display)
        }

        if (!policy.allowUsbDebugging &&
            Settings.Global.getInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 0) != 0
        ) {
            found(Risk.Kind.USB_DEBUGGING, R.string.securekeyboard_risk_usb_debugging)
        }

        if (TAP_DISPLAY_SETTINGS.any(::isOn)) found(Risk.Kind.TAPS_SHOWN, R.string.securekeyboard_risk_taps_shown)

        enabledServices().filter { canReadScreen(it) && !isTrustedTool(it) }.forEach { service ->
            val name = service.resolveInfo?.loadLabel(activity.packageManager)
                ?: activity.getString(R.string.securekeyboard_risk_unknown_app)
            found(Risk.Kind.SPYING_APP, R.string.securekeyboard_risk_spying_app, name)
        }

        val onCall = audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION
        if (checkCalls && onCall) found(Risk.Kind.PHONE_CALL, R.string.securekeyboard_risk_call)
    }

    /**
     * True for a tap or key press made by software instead of a person. A real touchscreen or
     * keyboard has a device number of 1 or more. Best effort only: a rooted phone, or a computer with
     * USB debugging, can fake it.
     */
    fun isMadeBySoftware(event: InputEvent) = event.deviceId < 1 && !accessibilityToolMayTap()

    /** TalkBack and similar tools tap for their users, so their taps are let through. */
    private fun accessibilityToolMayTap() = enabledServices().any(::isTrustedTool)

    private fun enabledServices() =
        accessibility.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)

    private fun canReadScreen(service: AccessibilityServiceInfo) =
        service.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT != 0

    /**
     * Before Android 12 an app cannot say that it is an accessibility tool, so there only its origin counts.
     */
    private fun isTrustedTool(service: AccessibilityServiceInfo): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !service.isAccessibilityTool) return false
        val app = service.resolveInfo?.serviceInfo?.applicationInfo ?: return false
        val cameWithThePhone = app.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
        return cameWithThePhone || storeOf(app.packageName) in policy.trustedStores
    }

    private fun storeOf(packageName: String): String? = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.packageManager.getInstallSourceInfo(packageName).installingPackageName
        } else {
            @Suppress("DEPRECATION")
            activity.packageManager.getInstallerPackageName(packageName)
        }
    } catch (_: PackageManager.NameNotFoundException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Some Android versions may not let apps read these settings. The keys move, so a missed warning reveals little. */
    private fun isOn(setting: String) = try {
        Settings.System.getInt(activity.contentResolver, setting, 0) != 0
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        /** "Show taps" and "Pointer location" in Developer options draw every touch on the screen. */
        val TAP_DISPLAY_SETTINGS = listOf("show_touches", "pointer_location")
    }
}
