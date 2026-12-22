package io.github.rajibcse94.securekeyboard

import android.app.Application
import android.app.Dialog
import android.app.UiAutomation
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import io.github.rajibcse94.securekeyboard.server.SealedSecretOpener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Checks what only a phone can show. Connect a phone or start an emulator, then run
 * `./gradlew :securekeyboard:connectedAndroidTest`.
 */
class PhoneTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    // Without this flag Android switches off every accessibility app while tests run.
    private val automation: UiAutomation =
        instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
    private lateinit var activity: KeyboardActivity

    @Before fun open() {
        val intent = Intent(instrumentation.targetContext, KeyboardActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        activity = instrumentation.startActivitySync(intent) as KeyboardActivity
        waitUntil("the keyboard has focus") { activity.hasWindowFocus() }
    }

    @After fun close() {
        shell("settings delete secure enabled_accessibility_services")
        instrumentation.runOnMainSync { activity.finish() }
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { String(it.readBytes()) }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 60_000
        while (!condition()) {
            assertTrue("Waited too long until $what", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(200)
        }
    }

    private fun keys(view: View = activity.keyboard): List<TextView> = when (view) {
        is ViewGroup -> (0 until view.childCount).flatMap { keys(view.getChildAt(it)) }
        else -> listOf(view as TextView)
    }

    private fun press(text: String) = instrumentation.runOnMainSync { keys().first { it.text.toString() == text }.performClick() }

    @Test fun thePhonesOwnEncryptionMakesWhatTheBankCanOpen() {
        "482615".forEach { press(it.toString()) }
        lateinit var sealed: ByteArray
        instrumentation.runOnMainSync { sealed = activity.keyboard.take() }
        val typed = SealedSecretOpener.open(sealed, KeyboardActivity.BANK.private, KeyboardActivity.NONCE, 6)
        assertEquals("482615", String(typed))
    }

    @Test fun aScreenshotIsBlack() {
        val place = IntArray(2)
        instrumentation.runOnMainSync { activity.keyboard.getLocationOnScreen(place) }
        // Android may still show the app's opening screen for a moment. It has no keys on it.
        waitUntil("the whole keyboard is black in a screenshot") {
            val picture = automation.takeScreenshot() ?: return@waitUntil true // Android refused to take one at all.
            (0 until activity.keyboard.height step 10).all { y ->
                (0 until activity.keyboard.width step 10).all { x -> picture.getPixel(place[0] + x, place[1] + y) == Color.BLACK }
            }
        }
    }

    @Test fun aTapMadeBySoftwareStopsTheKeyboard() {
        press("1")
        val place = IntArray(2)
        lateinit var key: TextView
        instrumentation.runOnMainSync { key = keys().first { it.text.toString() == "5" }.also { it.getLocationOnScreen(place) } }
        val time = SystemClock.uptimeMillis()
        val x = place[0] + key.width / 2f
        val y = place[1] + key.height / 2f
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
        }
        waitUntil("the keyboard stops") { activity.stops.isNotEmpty() }
        assertEquals(Risk.Kind.SOFTWARE_INPUT, activity.stops.single().kind)
        assertEquals(0, activity.keyboard.length)
        assertTrue(keys().isEmpty())
    }

    @Test fun noOtherKeyboardOpensOnceTheAppIsLocked() {
        shell("settings put secure show_ime_with_hard_keyboard 1")
        val unlocked = openTextField()
        askForKeyboard(unlocked.field)
        waitUntil("the phone's keyboard opens in an app without the lock", ::phoneKeyboardIsOpen)
        instrumentation.runOnMainSync { unlocked.finish() }
        waitUntil("the phone's keyboard is gone") { !phoneKeyboardIsOpen() }

        KeyboardLock.lock(instrumentation.targetContext.applicationContext as Application)
        val locked = openTextField()
        askForKeyboard(locked.field)
        assertPhoneKeyboardStaysClosed()

        lateinit var inDialog: EditText
        instrumentation.runOnMainSync {
            inDialog = EditText(locked)
            Dialog(locked).apply { setContentView(inDialog) }.show()
        }
        waitUntil("the dialog has focus") { inDialog.hasWindowFocus() }
        askForKeyboard(inDialog)
        assertPhoneKeyboardStaysClosed()
        instrumentation.runOnMainSync { locked.finish() }
    }

    private fun openTextField(): TextFieldActivity {
        val intent = Intent(instrumentation.targetContext, TextFieldActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opened = instrumentation.startActivitySync(intent) as TextFieldActivity
        waitUntil("the text box has focus") { opened.hasWindowFocus() }
        return opened
    }

    private fun askForKeyboard(field: EditText) = instrumentation.runOnMainSync {
        field.requestFocus()
        field.context.getSystemService(InputMethodManager::class.java).showSoftInput(field, 0)
    }

    private fun phoneKeyboardIsOpen() = "mInputShown=true" in shell("dumpsys input_method")

    private fun assertPhoneKeyboardStaysClosed() = repeat(25) {
        assertFalse("the phone's keyboard opened", phoneKeyboardIsOpen())
        SystemClock.sleep(200)
    }

    /** Android hides such an app's view of the keys only if it admits that it is not an accessibility tool. */
    @Test fun aHackersAppThatClaimsToBeAnAccessibilityToolStopsTheKeyboardWhileTyping() {
        assumeTrue("Android tells apps about this only from 13", Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
        press("1")
        val spy = "${instrumentation.targetContext.packageName}/${SpyService::class.java.name}"
        shell("settings put secure enabled_accessibility_services $spy")
        shell("settings put secure accessibility_enabled 1")
        waitUntil("the keyboard stops") { activity.stops.isNotEmpty() }
        assertEquals(Risk.Kind.SPYING_APP, activity.stops.single().kind)
        assertTrue(activity.stops.single().message.contains("Fake helper"))
        assertEquals(0, activity.keyboard.length)
    }
}
