package com.example.securekeypad.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.example.securekeypad.security.SecretBuffer
import com.example.securekeypad.security.SecretSealer
import java.security.SecureRandom

/**
 * A keypad drawn by the app itself, so the phone's keyboard never sees the secret.
 *
 * Each character is encrypted for the bank as its key is pressed. The rest of the app is only told
 * how many there are, and gets the encrypted result.
 */
@SuppressLint("ViewConstructor")
class SecureKeypadView(
    context: Context,
    private val mode: Mode,
    sealer: SecretSealer,
    newNonce: () -> ByteArray,
    private val onLengthChanged: (Int) -> Unit,
    private val onDone: () -> Unit,
    private val onCoveredTouch: () -> Unit,
) : LinearLayout(context) {

    enum class Mode(val maxLength: Int) { PIN(6), PASSWORD(SecretSealer.MAX_CHARACTERS) }

    private val random = SecureRandom()
    private val secret = SecretBuffer(mode.maxLength, sealer, newNonce)
    private var digitRow = KeyLayout.shuffledDigits(random)
    private var upperCase = false
    private var symbols = false

    val length get() = secret.length

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        filterTouchesWhenObscured = true
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Only declared accessibility tools, such as TalkBack, can read the keys.
            setAccessibilityDataSensitive(ACCESSIBILITY_DATA_SENSITIVE_YES)
        } else {
            // Older phones cannot tell TalkBack from malware, so no service can read the keys.
            // Blind customers can log in and pay without this keypad.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        showKeys()
    }

    /** Hands over the encrypted characters, forgets them, and moves the digits. */
    fun take(): ByteArray {
        val sealed = secret.take()
        reset()
        return sealed
    }

    /** Erases what was typed and moves the digits to new places. */
    fun reset() {
        secret.wipe()
        digitRow = KeyLayout.shuffledDigits(random)
        upperCase = false
        symbols = false
        showKeys()
        onLengthChanged(0)
    }

    override fun onDetachedFromWindow() {
        secret.wipe()
        super.onDetachedFromWindow()
    }

    /** Ignores touches while another window covers any part of this one. */
    override fun onFilterTouchEventForSecurity(event: MotionEvent): Boolean {
        val covered = event.flags and
            (MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0
        if (covered && event.actionMasked == MotionEvent.ACTION_DOWN) onCoveredTouch()
        return !covered
    }

    private fun press(key: Key) {
        when (key) {
            is Key.Character -> secret.append(key.char)
            Key.Delete -> secret.deleteLast()
            Key.Done -> return onDone()
            Key.Shift -> {
                upperCase = !upperCase
                return showKeys()
            }
            Key.Symbols -> {
                symbols = !symbols
                return showKeys()
            }
        }
        onLengthChanged(secret.length)
    }

    private fun showKeys() {
        removeAllViews()
        val rows = when (mode) {
            Mode.PIN -> KeyLayout.pin(random)
            Mode.PASSWORD -> KeyLayout.password(digitRow, upperCase, symbols)
        }
        for (row in rows) {
            val rowView = LinearLayout(context)
            for (key in row) {
                val weight = if (key == Key.Character(' ')) 3f else 1f
                rowView.addView(keyView(key), LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                    val gap = dp(if (mode == Mode.PIN) 5 else 2)
                    setMargins(gap, gap, gap, gap)
                })
            }
            addView(rowView, LayoutParams(LayoutParams.MATCH_PARENT, dp(if (mode == Mode.PIN) 72 else 54)))
        }
    }

    /** A key that looks, sounds and feels the same whether or not it is being pressed. */
    private fun keyView(key: Key): View = TextView(context).apply {
        text = when (key) {
            is Key.Character -> if (key.char == ' ') "space" else key.char.toString()
            Key.Delete -> "⌫"
            Key.Done -> "OK"
            Key.Shift -> "⇧"
            Key.Symbols -> if (symbols) "abc" else "#+="
        }
        contentDescription = when (key) {
            is Key.Character -> null
            Key.Delete -> "Delete"
            Key.Done -> "OK"
            Key.Shift -> if (upperCase) "Lower case" else "Upper case"
            Key.Symbols -> if (symbols) "Letters" else "Symbols"
        }
        gravity = Gravity.CENTER
        maxLines = 1
        textSize = if (mode == Mode.PIN) 26f else 18f
        setTextColor(if (key == Key.Done) Palette.ON_ACCENT else Palette.TEXT)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(
                when (key) {
                    is Key.Character -> Palette.KEY
                    Key.Done -> Palette.ACCENT
                    else -> Palette.KEY_SPECIAL
                },
            )
        }
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        defaultFocusHighlightEnabled = false
        filterTouchesWhenObscured = true
        setOnClickListener { press(key) }
    }
}
