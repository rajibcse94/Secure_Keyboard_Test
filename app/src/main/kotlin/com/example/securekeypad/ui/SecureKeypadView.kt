package com.example.securekeypad.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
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
 *
 * [maxLength] is how many characters can be typed. They are erased if they are not sent within the
 * mode's time limit, counted from the first one.
 */
@SuppressLint("ViewConstructor")
class SecureKeypadView(
    context: Context,
    private val mode: Mode,
    maxLength: Int,
    sealer: SecretSealer,
    newNonce: () -> ByteArray,
    private val onLengthChanged: (Int) -> Unit,
    private val onDone: () -> Unit,
    private val onCoveredTouch: () -> Unit,
    private val onTimeUp: () -> Unit,
) : LinearLayout(context) {

    enum class Mode(val timeLimitMs: Int) { PIN(30_000), PASSWORD(90_000) }

    private val random = SecureRandom()
    private val secret = SecretBuffer(maxLength, sealer, newNonce)
    private var passwordPlaces = PasswordPlaces(random)
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val timeUp = Runnable {
        reset()
        onTimeUp()
    }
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

    /** Hands over the encrypted characters, forgets them, and moves the keys. */
    fun take(): ByteArray {
        val sealed = secret.take()
        reset()
        return sealed
    }

    /** Erases what was typed and moves the keys to new places. */
    fun reset() {
        removeCallbacks(timeUp)
        secret.wipe()
        passwordPlaces = PasswordPlaces(random)
        upperCase = false
        symbols = false
        showKeys()
        onLengthChanged(0)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(timeUp)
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
            is Key.Character -> if (secret.append(key.char)) onCharacterAdded()
            Key.Delete -> {
                secret.deleteLast()
                if (length == 0) removeCallbacks(timeUp)
            }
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

    private fun onCharacterAdded() {
        if (length == 1) {
            // People who asked Android for more time get it.
            val limit = accessibility.getRecommendedTimeoutMillis(mode.timeLimitMs, AccessibilityManager.FLAG_CONTENT_CONTROLS)
            postDelayed(timeUp, limit.toLong())
        }
        // Screen reader users find keys by touch, so for them the digits stay put until the PIN is finished.
        if (mode == Mode.PIN && !accessibility.isTouchExplorationEnabled) showKeys()
    }

    private fun showKeys() {
        removeAllViews()
        val rows = when (mode) {
            Mode.PIN -> KeyLayout.pin(random)
            Mode.PASSWORD -> KeyLayout.password(passwordPlaces, upperCase, symbols)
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
