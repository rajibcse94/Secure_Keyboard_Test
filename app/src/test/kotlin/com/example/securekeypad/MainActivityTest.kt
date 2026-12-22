package com.example.securekeypad

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.TextView
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.ui.MainActivity
import com.example.securekeypad.ui.SecureKeypadView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
@Config(sdk = [30, 34, 36])
class MainActivityTest {
    private val controller by lazy { Robolectric.buildActivity(MainActivity::class.java).setup() }
    private val activity get() = controller.get()

    /** Real phones grant these at install time. Robolectric does not. */
    @Before fun grantInstallTimePermissions() = shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
        "android.permission.HIDE_OVERLAY_WINDOWS",
        "android.permission.DETECT_SCREEN_RECORDING",
    )

    private fun views(root: View = activity.window.decorView): List<View> =
        listOf(root) + ((root as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { views(g.getChildAt(it)) } }.orEmpty())

    private fun find(text: String) =
        views().filterIsInstance<TextView>().firstOrNull { it.text.toString() == text }

    private fun tap(text: String) = assertTrue(checkNotNull(find(text)) { "No \"$text\" on screen" }.performClick())

    private fun keypad() = views().filterIsInstance<SecureKeypadView>().single()

    private fun touch(flags: Int): Boolean {
        val time = SystemClock.uptimeMillis()
        val event = MotionEvent.obtain(
            time, time, MotionEvent.ACTION_DOWN, 1,
            arrayOf(MotionEvent.PointerProperties().apply { id = 0 }),
            arrayOf(MotionEvent.PointerCoords().apply { x = 5f; y = 5f }),
            0, 0, 1f, 1f, 0, 0, 0, flags,
        )
        return keypad().onFilterTouchEventForSecurity(event)
    }

    @Test fun screenCaptureIsBlocked() =
        assertTrue(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)

    @Test fun demoPasswordLogsInThroughTheKeypadAndIsNeverShown() {
        tap("Log in")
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
        tap("Log in")
        tap("a")
        tap("OK")
        assertNotNull(find("Wrong password. Try again."))
    }

    @Test fun leavingTheAppErasesWhatWasTyped() {
        tap("Log in")
        tap("a")
        assertEquals(1, keypad().length)
        controller.pause().stop()
        assertEquals(0, keypad().length)
    }

    @Test fun touchesAreIgnoredWhileTheKeypadIsCovered() {
        tap("Log in")
        assertTrue(touch(0))
        assertFalse(touch(MotionEvent.FLAG_WINDOW_IS_OBSCURED))
        assertFalse(touch(MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED))
        assertNotNull(find("Something is covering the screen. Close it to continue."))
    }
}
