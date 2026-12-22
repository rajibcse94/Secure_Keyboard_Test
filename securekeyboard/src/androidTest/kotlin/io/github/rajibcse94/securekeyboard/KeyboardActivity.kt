package io.github.rajibcse94.securekeyboard

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.FrameLayout
import java.security.KeyPairGenerator
import java.util.concurrent.CopyOnWriteArrayList

/** A plain app with nothing in it but the keyboard, and no protection of its own. */
class KeyboardActivity : Activity() {
    lateinit var keyboard: SecureKeyboardView
    val stops = CopyOnWriteArrayList<Risk>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val listener = object : SecureKeyboardView.Listener {
            override fun onLengthChanged(length: Int) = Unit
            override fun onDone() = Unit
            override fun onStopped(risks: List<Risk>) { stops += risks }
            override fun onTimeUp() = Unit
        }
        // The tests are started over USB debugging, so it has to be allowed here.
        val policy = SecurityPolicy(allowUsbDebugging = true)
        keyboard = SecureKeyboardView(this, SecureKeyboardView.Mode.PIN, 6, BankKey(BANK.public), { NONCE }, listener, policy)
        val page = FrameLayout(this).apply { setBackgroundColor(Color.WHITE) }
        page.addView(
            keyboard,
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER),
        )
        setContentView(page)
    }

    companion object {
        val BANK = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val NONCE = ByteArray(16) { it.toByte() }
    }
}

/** An ordinary text box, which normally opens the phone's keyboard. */
class TextFieldActivity : Activity() {
    lateinit var field: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        field = EditText(this)
        setContentView(field)
    }
}

class SpyService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
    override fun onInterrupt() = Unit
}
