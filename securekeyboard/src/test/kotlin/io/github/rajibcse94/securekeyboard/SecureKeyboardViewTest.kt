package io.github.rajibcse94.securekeyboard

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.Dialog
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import io.github.rajibcse94.securekeyboard.server.SealedSecretOpener
import java.security.KeyPairGenerator
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The keyboard on its own in an empty app that has no protection of its own. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 30, 34, 36])
class SecureKeyboardViewTest {
    private val controller by lazy { Robolectric.buildActivity(Activity::class.java).setup() }
    private val activity get() = controller.get()
    private val nonce = ByteArray(16) { it.toByte() }
    private val lengths = mutableListOf<Int>()
    private val stops = mutableListOf<List<Risk>>()
    private var timeUps = 0
    private var doneCount = 0

    private val listener = object : SecureKeyboardView.Listener {
        override fun onLengthChanged(length: Int) { lengths += length }
        override fun onDone() { doneCount++ }
        override fun onStopped(risks: List<Risk>) { stops += risks }
        override fun onTimeUp() { timeUps++ }
    }

    @Before fun grantInstallTimePermissions() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
        "android.permission.HIDE_OVERLAY_WINDOWS",
        "android.permission.DETECT_SCREEN_RECORDING",
    )

    private fun keyboard(
        mode: SecureKeyboardView.Mode = SecureKeyboardView.Mode.PIN,
        places: Int = 6,
        policy: SecurityPolicy = SecurityPolicy(),
        strength: SecureKeyboardView.Strength = SecureKeyboardView.Strength.EASY,
    ) = SecureKeyboardView(activity, mode, places, BankKey(BANK.public), { nonce }, listener, policy, strength = strength)

    private fun shown(keyboard: SecureKeyboardView = keyboard()) = keyboard.also {
        activity.setContentView(it)
        settle()
    }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun keys(root: View): List<TextView> = when (root) {
        is ViewGroup -> (0 until root.childCount).flatMap { keys(root.getChildAt(it)) }
        else -> listOf(root as TextView)
    }

    private fun SecureKeyboardView.tap(text: String) = assertTrue(keys(this).first { it.text.toString() == text }.performClick())
    private fun SecureKeyboardView.digits() = keys(this).map { it.text.toString() }.filter { it.singleOrNull()?.isDigit() == true }

    private fun SecureKeyboardView.touch(flags: Int = 0, deviceId: Int = 3): Boolean {
        val event = MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_DOWN, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }),
            arrayOf(MotionEvent.PointerCoords()),
            0, 0, 1f, 1f, deviceId, 0, 0, flags,
        )
        return onFilterTouchEventForSecurity(event)
    }

    private fun assertStopped(keyboard: SecureKeyboardView, vararg kinds: Risk.Kind) {
        assertEquals("erased at once", 0, keyboard.length)
        settle()
        assertEquals(listOf(kinds.toList()), stops.map { risks -> risks.map { it.kind } })
        assertTrue("the keys are gone", keys(keyboard).isEmpty())
    }

    @Test fun theBankCanOpenWhatWasTyped() {
        val keyboard = shown()
        "4826".forEach { keyboard.tap(it.toString()) }
        keyboard.tap("9")
        keyboard.tap("⌫")
        keyboard.tap("OK")
        assertEquals(1, doneCount)
        assertEquals("4826", String(SealedSecretOpener.open(keyboard.take(), BANK.private, nonce, 6)))
        assertEquals(0, keyboard.length)
    }

    @Test fun theSizeDoesNotShowTheLength() {
        val keyboard = shown()
        keyboard.tap("1")
        val short = keyboard.take()
        repeat(6) { keyboard.tap("1") }
        assertEquals(short.size, keyboard.take().size)
    }

    @Test fun nothingTypedCannotBeSent() {
        val keyboard = shown()
        assertThrows(IllegalStateException::class.java) { keyboard.take() }
        keyboard.tap("1")
        keyboard.tap("⌫")
        assertThrows(IllegalStateException::class.java) { keyboard.take() }
    }

    @Test fun itBlocksScreenshotsWithoutHelpFromTheApp() {
        assertEquals(0, activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        shown()
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test fun itBlocksScreenshotsOfADialogToo() {
        val dialog = Dialog(activity).apply { setContentView(keyboard()) }
        dialog.show()
        settle()
        val flags = (dialog.window!!.decorView.layoutParams as WindowManager.LayoutParams).flags
        assertTrue(flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
    }

    @Test fun thereAreNoKeysBeforeItIsOnScreen() = assertTrue(keys(keyboard()).isEmpty())

    private fun SecureKeyboardView.texts() = keys(this).map { it.text.toString() }

    @Test fun pinKeysStayStillUntilTheEntryEnds() {
        val keyboard = shown()
        val before = keyboard.texts()
        repeat(6) { keyboard.tap("7") }
        assertEquals(before, keyboard.texts())
        val next = List(5) {
            keyboard.tap("7")
            keyboard.take()
            keyboard.texts()
        }
        assertTrue("6 random layouts are never mostly the same", (next + listOf(before)).distinct().size >= 5)
    }

    @Test fun pinKeysMoveAfterEveryDigitWhenStrongest() {
        val keyboard = shown(keyboard(strength = SecureKeyboardView.Strength.STRONGEST))
        val layouts = mutableListOf(keyboard.texts())
        repeat(6) { keyboard.tap("7"); layouts += keyboard.texts() }
        assertTrue("7 random layouts are never mostly the same", layouts.distinct().size >= 6)
    }

    @Test fun pinKeysStayStillForScreenReaderUsersEvenWhenStrongest() {
        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        val keyboard = shown(keyboard(strength = SecureKeyboardView.Strength.STRONGEST))
        val before = keyboard.texts()
        keyboard.tap("7")
        assertEquals(before, keyboard.texts())
    }

    @Test fun strongestPasswordKeysChangeOnlyBetweenEntries() {
        val keyboard = shown(keyboard(SecureKeyboardView.Mode.PASSWORD, 32, strength = SecureKeyboardView.Strength.STRONGEST))
        val before = keyboard.texts()
        keyboard.tap("a")
        assertEquals(before, keyboard.texts())
        keyboard.take()
        assertFalse(before == keyboard.texts())
    }

    @Test fun aPasswordWithCapitalsAndSymbolsCanBeTyped() {
        val keyboard = shown(keyboard(SecureKeyboardView.Mode.PASSWORD, 32))
        listOf("⇧", "D", "⇧", "e", "m", "o", "#+=", "@", "abc", "1", "space").forEach { keyboard.tap(it) }
        assertEquals("Demo@1 ", String(SealedSecretOpener.open(keyboard.take(), BANK.private, nonce, 32)))
    }

    @Test fun aRealKeyboardCanPressAKey() {
        val keyboard = shown()
        assertTrue(keys(keyboard).first { it.text.toString() == "1" }.requestFocus())
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            activity.dispatchKeyEvent(KeyEvent(0, 0, action, KeyEvent.KEYCODE_ENTER, 0, 0, 3, 0))
        }
        settle()
        assertEquals(1, keyboard.length)
    }

    @Test fun softwareBackKeyIsNotMistakenForRemoteControl() {
        val keyboard = shown()
        keyboard.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0, 0, -1, 0))
        settle()
        assertTrue(stops.isEmpty())
    }

    @Test fun itIsHiddenFromSpyingAppsAndAutofill() {
        val keyboard = shown()
        assertFalse(keyboard.onCheckIsTextEditor())
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, keyboard.importantForAutofill)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertTrue(keys(keyboard).all { it.isAccessibilityDataSensitive })
        } else {
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, keyboard.importantForAccessibility)
        }
    }

    @Test fun softwareTapsStopIt() {
        val keyboard = shown()
        keyboard.tap("1")
        assertFalse(keyboard.touch(deviceId = -1))
        assertStopped(keyboard, Risk.Kind.SOFTWARE_INPUT)
    }

    @Test fun softwareKeyPressesStopIt() {
        val keyboard = shown()
        keyboard.tap("1")
        assertTrue(keyboard.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER, 0, 0, -1, 0)))
        assertStopped(keyboard, Risk.Kind.SOFTWARE_INPUT)
    }

    @Test fun coveredTouchesStopIt() {
        val keyboard = shown()
        keyboard.tap("1")
        assertFalse(keyboard.touch(MotionEvent.FLAG_WINDOW_IS_OBSCURED))
        assertStopped(keyboard, Risk.Kind.SCREEN_COVERED)
    }

    @Test fun afterAStopItWorksOnlyWhenTheAppTriesAgain() {
        val keyboard = shown()
        val oldKey = keys(keyboard).first { it.text.toString() == "1" }
        keyboard.touch(deviceId = -1)
        oldKey.performClick()
        assertEquals("a key that was still on screen does nothing", 0, keyboard.length)
        settle()
        assertEquals(emptyList<Risk>(), keyboard.tryAgain())
        keyboard.tap("1")
        assertEquals(1, keyboard.length)
    }

    @Test fun usbDebuggingStopsItUnlessTheAppAllowsIt() {
        Settings.Global.putInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 1)
        assertStopped(shown(), Risk.Kind.USB_DEBUGGING)
        assertEquals(10, shown(keyboard(policy = SecurityPolicy(allowUsbDebugging = true))).digits().size)
    }

    @Test fun showingTapsOnTheScreenStopsItWhileTyping() {
        for (setting in listOf("show_touches", "pointer_location")) {
            stops.clear()
            Settings.System.putInt(activity.contentResolver, setting, 0)
            val keyboard = shown()
            keyboard.tap("1")
            Settings.System.putInt(activity.contentResolver, setting, 1)
            activity.contentResolver.notifyChange(Settings.System.getUriFor(setting), null)
            settle()
            assertStopped(keyboard, Risk.Kind.TAPS_SHOWN)
            Settings.System.putInt(activity.contentResolver, setting, 0)
        }
    }

    /** The test tool cannot start casting on Android 7. */
    @Test @Config(sdk = [30, 34, 36]) fun castingStopsIt() {
        val keyboard = shown()
        keyboard.tap("1")
        activity.getSystemService(DisplayManager::class.java)
            .createVirtualDisplay("cast", 400, 800, 160, null, DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
        settle()
        assertStopped(keyboard, Risk.Kind.OTHER_DISPLAY)
    }

    @Test fun callsStopItOnlyIfAsked() {
        activity.getSystemService(AudioManager::class.java).mode = AudioManager.MODE_IN_CALL
        assertEquals(10, shown().digits().size)
        assertStopped(shown(keyboard(policy = SecurityPolicy(stopDuringCalls = true))), Risk.Kind.PHONE_CALL)
    }

    @Test fun losingFocusErasesWhatWasTyped() {
        val keyboard = shown()
        keyboard.tap("1")
        keyboard.onWindowFocusChanged(false)
        assertEquals(0, keyboard.length)
        assertEquals(0, lengths.last())
    }

    @Test fun takingItOffTheScreenErasesEverything() {
        val keyboard = shown()
        keyboard.tap("1")
        activity.setContentView(View(activity))
        assertEquals(0, keyboard.length)
        assertTrue(keys(keyboard).isEmpty())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
        assertEquals(0, timeUps)
    }

    @Test fun halfTypedPinIsErasedWhenNoKeyIsPressedForAWhile() {
        val keyboard = shown()
        repeat(3) {
            keyboard.tap("1")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(29))
        }
        assertEquals("slow typing is fine", 3, keyboard.length)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(0, keyboard.length)
        assertEquals(1, timeUps)
    }

    /** Switches on an accessibility app that can read the screen. */
    private fun enableService(isTool: Boolean, cameWithPhone: Boolean = false, store: String? = null) {
        val service = AccessibilityServiceInfo()
        val canRead = AccessibilityServiceInfo.CAPABILITY_CAN_RETRIEVE_WINDOW_CONTENT
        ReflectionHelpers.setField(service, "mCapabilities", canRead)
        ReflectionHelpers.setField(service, "mResolveInfo", ResolveInfo().apply {
            nonLocalizedLabel = "Screen Helper"
            serviceInfo = ServiceInfo().apply {
                packageName = HELPER
                applicationInfo = ApplicationInfo().apply {
                    packageName = HELPER
                    flags = if (cameWithPhone) ApplicationInfo.FLAG_SYSTEM else 0
                }
            }
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ReflectionHelpers.callInstanceMethod<Unit>(
            service, "setAccessibilityTool", ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, isTool),
        )
        val packages = shadowOf(activity.packageManager)
        packages.installPackage(PackageInfo().apply {
            packageName = HELPER
            applicationInfo = ApplicationInfo().apply { packageName = HELPER }
        })
        if (store != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            packages.setInstallSourceInfo(HELPER, store, store)
        } else if (store != null) {
            activity.packageManager.setInstallerPackageName(HELPER, store)
        }
        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setEnabledAccessibilityServiceList(listOf(service))
    }

    @Test fun anAppThatOnlyClaimsToBeAnAccessibilityToolStopsIt() {
        enableService(isTool = true)
        assertStopped(shown(), Risk.Kind.SPYING_APP)
        assertTrue(stops.single().single().message.contains("Screen Helper"))
    }

    @Test fun anAppFromAnUnknownStoreStopsIt() {
        enableService(isTool = true, store = "com.example.store")
        assertStopped(shown(), Risk.Kind.SPYING_APP)
    }

    @Test fun accessibilityToolsFromTheStoreOrThePhoneMakerAreTrusted() {
        enableService(isTool = true, store = "com.android.vending")
        assertTrue(shown().touch(deviceId = -1))
        enableService(isTool = true, cameWithPhone = true)
        assertTrue(shown().touch(deviceId = -1))
        assertTrue(stops.isEmpty())
    }

    @Test @Config(sdk = [34, 36]) fun aStoreAppThatIsNotAnAccessibilityToolStopsIt() {
        enableService(isTool = false, store = "com.android.vending")
        assertStopped(shown(), Risk.Kind.SPYING_APP)
    }

    @Test fun keysLookSoundAndFeelTheSameWhenPressed() = keys(shown()).forEach { key ->
        assertFalse(key.background.isStateful)
        assertFalse(key.textColors.isStateful)
        assertNull(key.stateListAnimator)
        assertFalse(key.isSoundEffectsEnabled)
        assertFalse(key.isHapticFeedbackEnabled)
    }

    private companion object {
        const val HELPER = "com.example.helper"
        val BANK = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    }
}
