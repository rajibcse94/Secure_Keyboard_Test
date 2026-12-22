package com.example.securekeypad

import android.content.pm.PackageManager
import android.os.Looper
import android.provider.Settings
import android.security.keystore.KeyProperties
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.TextView
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.ui.MainActivity
import io.github.rajibcse94.securekeyboard.SecureKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 34, 36], shadows = [FakeBiometricPrompt::class, FakeBiometricManager::class])
class MainActivityTest {
    private val activity by lazy { Robolectric.buildActivity(MainActivity::class.java).setup().get() }

    /** Real phones grant these at install time. Robolectric does not. */
    @Before fun grantInstallTimePermissions() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
        "android.permission.HIDE_OVERLAY_WINDOWS",
        "android.permission.DETECT_SCREEN_RECORDING",
    )

    @Before fun addAFingerprint() {
        FakeKeyStore.install()
        FakeBiometricPrompt.fingerMatches = true
        FakeBiometricManager.fingerprintAdded = true
    }

    private fun views(root: View = activity.window.decorView): List<View> =
        listOf(root) + ((root as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun find(text: String) = views().filterIsInstance<TextView>().firstOrNull { it.text.toString() == text }

    private fun tap(text: String) = assertTrue(checkNotNull(find(text)) { "No \"$text\" on screen" }.performClick())

    private fun type(pin: String) {
        pin.forEach { tap(it.toString()) }
        tap("OK")
    }

    private fun keys() = views(views().filterIsInstance<SecureKeyboardView>().single()).filterIsInstance<TextView>().map { it.text.toString() }

    @Test fun theRightPinAndFingerprintAreApproved() {
        tap("Type a PIN")
        type(DemoBank.PIN)
        assertNotNull(find("Correct PIN"))
        val spec = FakeKeyStore.specs.values.single()
        assertTrue(spec.isUserAuthenticationRequired)
        assertEquals("no time window after unlocking", 0, spec.userAuthenticationValidityDurationSeconds)
        assertEquals("screen lock PIN not accepted", KeyProperties.AUTH_BIOMETRIC_STRONG, spec.userAuthenticationType)
        assertTrue(spec.isInvalidatedByBiometricEnrollment)
    }

    @Test fun aStolenPinIsUselessWithoutTheFingerprint() {
        FakeBiometricPrompt.fingerMatches = false
        tap("Type a PIN")
        type(DemoBank.PIN)
        assertNotNull(find("Not approved"))
    }

    @Test fun aWrongPinCanBeTypedAgain() {
        tap("Type a PIN")
        type("111111")
        assertNotNull(find("Wrong PIN. Try again."))
        type(DemoBank.PIN)
        assertNotNull(find("Correct PIN"))
    }

    @Test fun aPhoneWithoutAFingerprintCanStillTryTheKeyboard() {
        FakeBiometricManager.fingerprintAdded = false
        tap("Type a PIN")
        type(DemoBank.PIN)
        assertNotNull(find("Correct PIN"))
    }

    @Test fun anUnfinishedPinIsNotSent() {
        tap("Type a PIN")
        type("12")
        assertNotNull(find("Type all 6 digits."))
        assertNotNull(find("●●○○○○"))
    }

    @Test fun thePasswordCanBeTyped() {
        tap("Type a password")
        for (key in listOf("⇧", "D", "⇧", "e", "m", "o", "#+=", "@", "abc", "1", "2", "3")) tap(key)
        assertNotNull(find("●".repeat(DemoBank.PASSWORD.length)))
        tap("OK")
        assertNotNull(find("Correct password"))
    }

    @Test fun strongestModeMovesTheKeys() {
        views().filterIsInstance<CheckBox>().single().performClick()
        tap("Type a PIN")
        val layouts = List(6) { keys().also { tap("7") } }
        assertNotEquals(1, layouts.distinct().size)
    }

    @Test fun ordinaryTextUsesTheAppsOwnKeyboard() {
        tap("Type ordinary text")
        for (key in listOf("⇧", "R", "⇧", "a", "space", "1", "2", "⌫")) tap(key)
        assertNotNull(find("Ra 1"))
    }

    @Test fun noOtherKeyboardCanOpen() {
        val flags = activity.window.attributes.flags
        assertNotEquals(0, flags and WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
    }

    /** An app offers a keyboard to the rest of the phone only by declaring such a service. */
    @Test fun otherAppsCannotUseThisKeyboard() {
        val info = activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_SERVICES)
        assertTrue(info.services.orEmpty().none { it.permission == android.Manifest.permission.BIND_INPUT_METHOD })
    }

    @Test fun aRiskIsExplainedAndTheKeyboardComesBackWhenItIsGone() {
        Settings.Global.putInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 1)
        tap("Type a PIN")
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(find("Keyboard closed to protect you"))
        Settings.Global.putInt(activity.contentResolver, Settings.Global.ADB_ENABLED, 0)
        tap("Try again")
        assertEquals(12, keys().size)
    }
}
