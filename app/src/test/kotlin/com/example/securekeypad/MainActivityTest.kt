package com.example.securekeypad

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.security.keystore.KeyProperties
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.ui.MainActivity
import com.example.securekeypad.ui.Page
import io.github.rajibcse94.securekeyboard.SecureKeyboardView
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 34, 36], shadows = [FakeBiometricPrompt::class, FakeBiometricManager::class])
class MainActivityTest {
    private val controller by lazy { Robolectric.buildActivity(MainActivity::class.java).setup() }
    private val activity get() = controller.get()

    /** Real phones grant these at install time. Robolectric does not. */
    @Before fun grantInstallTimePermissions() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
        "android.permission.HIDE_OVERLAY_WINDOWS",
        "android.permission.DETECT_SCREEN_RECORDING",
    )

    @Before fun addAFingerprint() {
        FakeKeyStore.install()
        FakeBiometricPrompt.fingerMatches = true
        FakeBiometricPrompt.timesShown = 0
        FakeBiometricPrompt.waits = false
        FakeBiometricManager.fingerprintAdded = true
    }

    private fun views(root: View = activity.window.decorView): List<View> =
        listOf(root) + ((root as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun find(text: String) =
        views().filterIsInstance<TextView>().firstOrNull { it.text.toString() == text }

    private fun tap(text: String) = assertTrue(checkNotNull(find(text)) { "No \"$text\" on screen" }.performClick())

    private fun keypad() = views().filterIsInstance<SecureKeyboardView>().single()

    private fun touch(flags: Int, deviceId: Int = 3, on: View = keypad()): Boolean {
        val time = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(
            time, time, MotionEvent.ACTION_DOWN, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }),
            arrayOf(MotionEvent.PointerCoords().apply { x = 5f; y = 5f }),
            0, 0, 1f, 1f, deviceId, 0, 0, flags,
        )
        return on.onFilterTouchEventForSecurity(event)
    }

    @Test fun screenCaptureIsBlocked() =
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)

    @Test fun demoPasswordLogsInThroughTheKeypadAndIsNeverShown() {
        tap("Log in with the demo password")
        for (char in DemoBank.DEMO_PASSWORD) {
            when {
                char.isUpperCase() -> { tap("⇧"); tap(char.toString()); tap("⇧") }
                char == '@' -> { tap("#+="); tap("@"); tap("abc") }
                else -> tap(char.toString())
            }
        }
        assertNotNull(find("●".repeat(DemoBank.DEMO_PASSWORD.length)))
        tap("OK")
        assertNotNull(find("Hello, demo customer"))
    }

    @Test fun wrongPasswordIsRejected() {
        tap("Log in with the demo password")
        tap("a")
        tap("OK")
        assertNotNull(find("Wrong password. Try again."))
    }

    @Test fun leavingTheAppErasesWhatWasTyped() {
        tap("Log in with the demo password")
        tap("a")
        assertEquals(1, keypad().length)
        controller.pause().stop()
        assertEquals(0, keypad().length)
    }

    @Test fun touchesAreIgnoredWhileTheKeypadIsCovered() {
        tap("Log in with the demo password")
        tap("a")
        assertTrue(touch(0))
        assertFalse(touch(MotionEvent.FLAG_WINDOW_IS_OBSCURED))
        assertFalse(touch(MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))
        assertEquals("erased at once", 0, keypad().length)
        settle()
        assertNotNull(find("Paused to protect you"))
        assertNotNull(find("Another app is covering the screen."))
    }

    private fun logInWithPhone() {
        tap("Log in without a password")
        tap("Set up and log in")
        assertNotNull(find("Hello, demo customer"))
    }

    private fun setCallMode(mode: Int) {
        activity.getSystemService(AudioManager::class.java).mode = mode
    }

    private fun page() = views().filterIsInstance<Page>().single()

    /** A screen reader that came with the phone. */
    private fun turnOnTalkBack() {
        val talkBack = AccessibilityServiceInfo()
        ReflectionHelpers.setField(talkBack, "mResolveInfo", ResolveInfo().apply {
            serviceInfo = ServiceInfo().apply { applicationInfo = ApplicationInfo().apply { flags = ApplicationInfo.FLAG_SYSTEM } }
        })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val isTool = ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, true)
            ReflectionHelpers.callInstanceMethod<Unit>(talkBack, "setAccessibilityTool", isTool)
        }
        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setEnabledAccessibilityServiceList(listOf(talkBack))
    }

    @Test fun tapsMadeBySoftwareAreIgnoredUnlessAScreenReaderIsOn() {
        assertTrue(touch(0, on = page()))
        for (softwareDevice in -2..0) assertFalse(touch(0, softwareDevice, page()))
        turnOnTalkBack()
        assertTrue(touch(0, -2, page()))
    }

    @Test fun leavingTheAppLogsOut() {
        logInWithPhone()
        controller.pause().stop().restart().start().resume()
        assertNotNull(find("You were logged out because you left the app."))
    }

    @Test fun anUnusedAppLogsOut() {
        logInWithPhone()
        val limit = Duration.ofMillis(MainActivity.IDLE_LIMIT_MS.toLong())
        shadowOf(Looper.getMainLooper()).idleFor(limit.minusSeconds(1))
        activity.onUserInteraction()
        shadowOf(Looper.getMainLooper()).idleFor(limit.minusSeconds(1))
        assertNotNull(find("Hello, demo customer"))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertNotNull(find("You were logged out because the app was not used for a while."))
    }

    @Test fun paymentWaitsUntilTheCallEnds() {
        logInWithPhone()
        setCallMode(AudioManager.MODE_IN_COMMUNICATION)
        tap("Send a fake payment")
        tap("Continue without typing a PIN")
        assertNotNull(find("Paused to protect you"))
        tap("Check again")
        assertNotNull(find("Paused to protect you"))
        setCallMode(AudioManager.MODE_NORMAL)
        tap("Check again")
        assertNotNull(find("Send a fake payment"))
    }

    @Test fun fingerprintIsNotUsedIfACallStartedWhileThePinWasTyped() {
        logInWithPhone()
        tap("Send a fake payment")
        tap("Continue with PIN")
        typePin(DemoBank.DEMO_PIN)
        setCallMode(AudioManager.MODE_IN_CALL)
        tap("OK")
        assertNotNull(find("Paused to protect you"))
    }

    @Test fun usbDebuggingStopsTheKeypad() {
        Settings.Global.putInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 1)
        tap("Log in with the demo password")
        assertNotNull(find("Paused to protect you"))
    }

    @Test fun leavingWhileTheFingerprintPromptIsOpenDropsThePayment() {
        logInWithPhone()
        FakeBiometricPrompt.waits = true
        tap("Send a fake payment")
        tap("Continue without typing a PIN")
        assertNotNull(find("Approve this payment"))
        controller.pause().stop().restart().start().resume()
        assertNotNull(find("Secure Keypad Demo"))
        assertNull(find("Payment not approved"))
    }

    @Test fun largePaymentIsHeldAndCanBeCancelled() {
        logInWithPhone()
        tap("Send a fake payment")
        views().filterIsInstance<EditText>().single().setText("4000")
        tap("Continue without typing a PIN")
        assertNotNull(find("Payment held for 24 hours"))
        tap("Done")
        assertNotNull(find("$8,500.00"))
        tap("Held payments (1)")
        tap("Cancel this payment")
        assertNotNull(find("$12,500.00"))
        tap("Security alerts")
        assertNotNull(find("•  Held payment cancelled: Demo Electricity"))
    }

    @Test fun freezingNeedsNoLoginAndLeavesNoWayIn() {
        tap("Freeze my account")
        tap("Freeze now")
        assertNotNull(find("Account frozen"))
        assertNull(find("Log in without a password"))
        assertNull(find("Log in with the demo password"))
        tap("Start the demo again")
        assertNotNull(find("Log in without a password"))
    }

    /** The places of the PIN digits the screen asks for. */
    private fun askedPositions() = views().filterIsInstance<TextView>().firstNotNullOf { view ->
        view.text.toString().substringAfter("Type only the ", "").substringBefore(" digits").ifEmpty { null }
    }.let { text -> Regex("""\d""").findAll(text).map { it.value.toInt() }.toList() }

    /** Types only the digits of [pin] that the screen asks for. */
    private fun typePin(pin: String) = askedPositions().forEach { tap(pin[it - 1].toString()) }

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()

    private fun openPin() {
        logInWithPhone()
        tap("Send a fake payment")
        tap("Continue with PIN")
    }

    private fun digitsOnKeys() =
        views(keypad()).filterIsInstance<TextView>().map { it.text.toString() }.filter { it.singleOrNull()?.isDigit() == true }

    @Test fun pinKeysMoveAfterEveryDigit() {
        openPin()
        val layouts = mutableListOf(digitsOnKeys())
        repeat(3) { tap("7"); layouts += digitsOnKeys() }
        repeat(3) { tap("⌫") }
        repeat(3) { tap("7"); layouts += digitsOnKeys() }
        assertTrue("7 random layouts are never mostly the same", layouts.distinct().size >= 6)
        layouts.forEach { assertEquals(('0'..'9').map(Char::toString), it.sorted()) }
    }

    @Test fun pinKeysStayPutForScreenReaderUsersUntilThePinIsSent() {
        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        openPin()
        val before = digitsOnKeys()
        tap("7")
        assertEquals(before, digitsOnKeys())
    }

    @Test fun onlyTheAskedDigitsCanBeTyped() {
        openPin()
        assertEquals(3, askedPositions().size)
        tap("1")
        tap("OK")
        assertNotNull(find("Type all 3 digits."))
        repeat(5) { tap("1") }
        assertEquals(3, keypad().length)
    }

    @Test fun halfTypedPinIsErasedWhenTimeRunsOut() {
        openPin()
        val looper = shadowOf(Looper.getMainLooper())
        looper.idleFor(Duration.ofSeconds(60))
        tap("1")
        looper.idleFor(Duration.ofSeconds(29))
        tap("2")
        assertEquals(2, keypad().length)
        looper.idleFor(Duration.ofSeconds(1))
        assertEquals(0, keypad().length)
        assertNotNull(find("Time ran out, so what you typed was erased. Start again."))
        typePin(DemoBank.DEMO_PIN)
        tap("OK")
        assertNotNull(find("Payment approved"))
    }

    @Test fun passwordIsErasedWhenTimeRunsOut() {
        tap("Log in with the demo password")
        tap("a")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(90))
        assertEquals(0, keypad().length)
    }

    @Test fun softwareTapWhileTypingErasesAndCloses() {
        openPin()
        tap("1")
        assertFalse(touch(0, deviceId = -1, on = page()))
        assertEquals(0, keypad().length)
        settle()
        assertNotNull(find("Paused to protect you"))
    }

    private fun pressEnterOnKey(digit: String, deviceId: Int) {
        settle() // Keys only reach views that have been laid out.
        assertTrue(checkNotNull(find(digit)).requestFocus())
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            activity.dispatchKeyEvent(KeyEvent(0, 0, action, KeyEvent.KEYCODE_ENTER, 0, 0, deviceId, 0))
        }
        settle()
    }

    @Test fun softwareKeyPressCannotPressAKeypadKey() {
        openPin()
        pressEnterOnKey("1", deviceId = -1)
        assertNotNull(find("Paused to protect you"))
    }

    @Test fun softwareBackKeyIsNotMistakenForRemoteControl() {
        openPin()
        settle()
        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
            page().dispatchKeyEvent(KeyEvent(0, 0, action, KeyEvent.KEYCODE_BACK, 0, 0, -1, 0))
        }
        settle()
        assertNull(find("Paused to protect you"))
    }

    @Test fun realKeyboardCanPressAKeypadKey() {
        openPin()
        pressEnterOnKey("1", deviceId = 3)
        assertEquals(1, keypad().length)
    }

    @Test fun castingThatStartsWhileTypingErasesAndCloses() {
        openPin()
        tap("1")
        val typedInto = keypad()
        activity.getSystemService(DisplayManager::class.java)
            .createVirtualDisplay("cast", 400, 800, 160, null, DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION)
        settle()
        assertEquals(0, typedInto.length)
        assertNotNull(find("The screen is being shown on another display."))
    }

    @Test fun usbDebuggingThatStartsWhileTypingErasesAndCloses() {
        openPin()
        tap("1")
        val typedInto = keypad()
        Settings.Global.putInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 1)
        activity.contentResolver.notifyChange(Settings.Global.getUriFor(Settings.Global.ADB_ENABLED), null)
        settle()
        assertEquals(0, typedInto.length)
        assertNotNull(find("Paused to protect you"))
    }

    @Test fun somethingOpeningOnTopErasesWhatWasTyped() {
        openPin()
        tap("1")
        activity.onWindowFocusChanged(false)
        assertEquals(0, keypad().length)
        assertNotNull(find("What you typed was erased. Start again."))
    }

    @Test fun pressedKeysLookSoundAndFeelTheSame() {
        openPin()
        val key = checkNotNull(find("5"))
        assertFalse(key.background.isStateful)
        assertFalse(key.textColors.isStateful)
        assertNull(key.stateListAnimator)
        assertNull(key.foreground)
        assertFalse(key.isSoundEffectsEnabled)
        assertFalse(key.isHapticFeedbackEnabled)
    }

    @Test fun thePhonesKeyboardIsNeverUsedForASecret() {
        openPin()
        assertTrue(views().none { it.onCheckIsTextEditor() })
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS, keypad().importantForAutofill)
    }

    @Test fun keypadIsHiddenFromSpyingAccessibilityApps() {
        openPin()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertTrue(page().isAccessibilityDataSensitive)
            assertTrue(checkNotNull(find("5")).isAccessibilityDataSensitive)
        } else {
            assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, keypad().importantForAccessibility)
        }
    }

    @Test fun paymentKeyNeedsAFreshFingerprintOrFaceEveryTime() {
        openPin()
        typePin(DemoBank.DEMO_PIN)
        tap("OK")
        val spec = FakeKeyStore.specs.getValue("payment-approval")
        assertTrue(spec.isUserAuthenticationRequired)
        assertEquals("no time window after unlocking", 0, spec.userAuthenticationValidityDurationSeconds)
        assertEquals("screen lock PIN not accepted", KeyProperties.AUTH_BIOMETRIC_STRONG, spec.userAuthenticationType)
        assertTrue(spec.isInvalidatedByBiometricEnrollment)
    }

    @Test fun correctPinIsUselessWithoutTheFingerprint() {
        logInWithPhone()
        FakeBiometricPrompt.fingerMatches = false
        tap("Send a fake payment")
        tap("Continue with PIN")
        typePin(DemoBank.DEMO_PIN)
        tap("OK")
        assertNotNull(find("Payment not approved"))
        tap("Back to home")
        assertNotNull(find("$12,500.00"))
    }

    @Test fun phoneLoginNeedsNoTypingAndSwitchesThePasswordOff() {
        logInWithPhone()
        assertEquals(setOf("login"), FakeKeyStore.keys.keys)
        activity.onBackPressed()
        assertNull(find("Log in with the demo password"))
        tap("Log in without a password")
        assertNotNull(find("Hello, demo customer"))
        assertEquals(2, FakeBiometricPrompt.timesShown)
    }

    @Test fun phoneLoginIsNotSetUpIfTheFingerprintFails() {
        FakeBiometricPrompt.fingerMatches = false
        tap("Log in without a password")
        tap("Set up and log in")
        assertNotNull(find("Not logged in"))
        tap("Back to start")
        assertNotNull(find("Log in with the demo password"))
    }

    @Test fun startingAgainBringsThePasswordBack() {
        logInWithPhone()
        activity.onBackPressed()
        tap("Start the demo again")
        assertNotNull(find("Log in with the demo password"))
    }

    @Test fun paymentWithoutAPinNeverOpensTheKeypad() {
        logInWithPhone()
        tap("Send a fake payment")
        tap("Continue without typing a PIN")
        assertNotNull(find("Payment approved"))
        assertEquals(setOf("login", "payment-approval"), FakeKeyStore.keys.keys)
    }

    @Test fun paymentWithoutAPinIsRefusedIfTheFingerprintFails() {
        logInWithPhone()
        FakeBiometricPrompt.fingerMatches = false
        tap("Send a fake payment")
        tap("Continue without typing a PIN")
        assertNotNull(find("Payment not approved"))
    }

    @Test fun paymentWithThePinWorksAfterAWrongTry() {
        logInWithPhone()
        tap("Send a fake payment")
        tap("Continue with PIN")
        typePin("000000")
        tap("OK")
        assertNotNull(find("Wrong PIN. Try again."))
        typePin(DemoBank.DEMO_PIN)
        tap("OK")
        assertNotNull(find("Payment approved"))
    }

    @Test fun blindCustomersAreOfferedPaymentWithoutAPinFirstWhenTheKeypadIsHidden() {
        shadowOf(activity.getSystemService(AccessibilityManager::class.java)).setTouchExplorationEnabled(true)
        logInWithPhone()
        tap("Send a fake payment")
        val choices = views().filterIsInstance<Button>().map { it.text.toString() }.filter { it.startsWith("Continue") }
        val keypadIsHidden = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        assertEquals(if (keypadIsHidden) "Continue without typing a PIN" else "Continue with PIN", choices.first())
        assertEquals(2, choices.size)
    }

    @Test fun phoneWithoutAFingerprintExplainsWhatIsNeeded() {
        FakeBiometricManager.fingerprintAdded = false
        tap("Log in without a password")
        assertNotNull(find("Fingerprint or face needed"))
        tap("Back")
        assertNotNull(find("Secure Keypad Demo"))
    }
}
