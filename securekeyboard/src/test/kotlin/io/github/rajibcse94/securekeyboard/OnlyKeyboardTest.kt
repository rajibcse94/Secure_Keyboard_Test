package io.github.rajibcse94.securekeyboard

import android.app.Activity
import android.app.Dialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

/** The app is locked to its own keyboards, and that is enough to type ordinary text. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [24, 30, 34, 36])
class OnlyKeyboardTest {
    private val activity by lazy { Robolectric.buildActivity(Activity::class.java).setup().get() }
    private val changes = mutableListOf<String>()
    private val done = mutableListOf<String>()

    private val listener = object : TextKeyboardView.Listener {
        override fun onTextChanged(text: String) { changes += text }
        override fun onDone(text: String) { done += text }
    }

    private fun keys(root: View): List<TextView> = when (root) {
        is ViewGroup -> (0 until root.childCount).flatMap { keys(root.getChildAt(it)) }
        else -> listOf(root as TextView)
    }

    private fun TextKeyboardView.tap(vararg texts: String) =
        texts.forEach { text -> assertTrue(keys(this).first { it.text.toString() == text }.performClick()) }

    private fun assertFlag(flag: Int, flags: Int) = assertNotEquals(0, flags and flag)

    @Test fun ordinaryTextCanBeTyped() {
        val keyboard = TextKeyboardView(activity, maxLength = 5, initialText = "A", listener = listener)
        keyboard.tap("⇧", "B", "⇧", "c", "space", "⌫", "#+=", "@", "OK")
        assertEquals(listOf("AB", "ABc", "ABc ", "ABc", "ABc@"), changes)
        assertEquals(listOf("ABc@"), done)
        keyboard.tap("1", "2")
        assertEquals("no more than the limit", "ABc@1", keyboard.text)
    }

    @Test fun screenshotsAreBlockedForOrdinaryTextToo() {
        activity.setContentView(TextKeyboardView(activity, maxLength = 5, listener = listener))
        assertFlag(WindowManager.LayoutParams.FLAG_SECURE, activity.window.attributes.flags)
    }

    @Test fun everyScreenIsLocked() {
        KeyboardLock.lock(RuntimeEnvironment.getApplication())
        assertFlag(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, activity.window.attributes.flags)
    }

    @Test @Config(sdk = [30, 34, 36]) fun dialogsAreLockedToo() {
        KeyboardLock.lock(RuntimeEnvironment.getApplication())
        val dialog = Dialog(activity).apply { setContentView(EditText(activity)) }
        dialog.show()
        ReflectionHelpers.callInstanceMethod<Unit>(
            activity.window.decorView.viewTreeObserver,
            "dispatchOnWindowFocusChange",
            ReflectionHelpers.ClassParameter.from(Boolean::class.javaPrimitiveType, false),
        )
        shadowOf(Looper.getMainLooper()).idle()
        assertFlag(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM, dialog.window!!.attributes.flags)
    }
}
