package io.github.rajibcse94.securekeyboard

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.LinearLayout
import android.widget.TextView
import java.security.SecureRandom

/**
 * A keyboard drawn by the app itself, so the phone's keyboard never sees the PIN or password.
 *
 * Each character is encrypted for the bank as its key is pressed. The rest of the app is only told
 * how many there are, and gets the encrypted result from [take].
 *
 * The keyboard protects itself. While it is on screen it blocks screenshots of its window and watches
 * for recording, remote control and spying apps. If it finds one, it erases what was typed, removes
 * its keys and calls [Listener.onStopped].
 *
 * [maxLength] is how many characters can be typed, and the bank must open the result with the same
 * number. [newNonce] returns the bank's one-time number. Fetch it before showing the keyboard. It is
 * asked for again after an erase, and may return the same number as long as nothing was sent with it.
 */
@SuppressLint("ViewConstructor")
class SecureKeyboardView(
    context: Context,
    private val mode: Mode,
    maxLength: Int,
    bankKey: BankKey,
    newNonce: () -> ByteArray,
    private val listener: Listener,
    policy: SecurityPolicy = SecurityPolicy(),
    private val colors: KeyboardColors = KeyboardColors(),
    private val strength: Strength = Strength.EASY,
) : LinearLayout(context) {

    enum class Mode { PIN, PASSWORD }

    /**
     * How much the keys move. This only matters to someone who can see where the finger lands but cannot see
     * the screen, for example by reading the phone's motion sensors.
     */
    enum class Strength {
        /**
         * PIN digits are in new places each time the keyboard opens and then stay still, so such a person only
         * learns whether a digit was repeated. Password letters are in their normal places, so there such a
         * person could learn the letters.
         */
        EASY,

        /** PIN digits move after every key, and password letters are in new places each time. Slower to use. */
        STRONGEST,
    }

    interface Listener {
        /** For drawing dots. The characters themselves are never given to the app. */
        fun onLengthChanged(length: Int)

        /** OK was pressed. Check [length], then call [take]. */
        fun onDone()

        /** Everything typed was erased and the keys are gone. Explain why, then call [tryAgain]. */
        fun onStopped(risks: List<Risk>)

        /** No key was pressed for [IDLE_LIMIT_MS], so what was typed was erased. The keys are still there. */
        fun onTimeUp()
    }

    private val random = SecureRandom()
    private val secret = SecretBuffer(maxLength, bankKey, newNonce)
    private val guard = ScreenGuard(activityOf(context), policy, ::onRiskChanged)
    private var places = newPlaces()
    private val accessibility = context.getSystemService(AccessibilityManager::class.java)
    private val timeUp = Runnable {
        reset()
        listener.onTimeUp()
    }
    private var watching = false
    private var stopped = false
    private var upperCase = false
    private var symbols = false

    val length get() = secret.length

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        filterTouchesWhenObscured = true
        isSaveFromParentEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Only declared accessibility tools, such as TalkBack, can read the keys.
            setAccessibilityDataSensitive(ACCESSIBILITY_DATA_SENSITIVE_YES)
        } else {
            // Older phones cannot tell TalkBack from malware, so no service can read the keys.
            // The app must give blind customers another way, such as a fingerprint.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
    }

    /** Hands over the encrypted characters, forgets them, and moves the keys. */
    fun take(): ByteArray {
        val sealed = secret.take()
        reset()
        return sealed
    }

    /** Erases what was typed and moves the keys to new places. */
    fun reset() {
        erase()
        showKeys()
        listener.onLengthChanged(0)
    }

    /** Looks for risks again after [Listener.onStopped]. If none are left, the keys come back. */
    fun tryAgain(): List<Risk> {
        val risks = guard.risks()
        if (risks.isEmpty()) {
            stopped = false
            reset()
        }
        return risks
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        guard.protectWindow()
        blockCaptureOfThisWindow()
        startWatching()
    }

    override fun onDetachedFromWindow() {
        stopWatching()
        erase()
        removeAllViews()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) {
            startWatching()
        } else {
            stopWatching()
            if (length > 0) reset()
        }
    }

    /** The notification panel or another app's window may have opened on top, so start again. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus && length > 0) reset()
    }

    /** Ignores touches made by software, and touches while another window covers any part of this one. */
    override fun onFilterTouchEventForSecurity(event: MotionEvent): Boolean {
        val coveredFlags = MotionEvent.FLAG_WINDOW_IS_OBSCURED or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED else 0
        val risk = when {
            event.flags and coveredFlags != 0 ->
                Risk(Risk.Kind.SCREEN_COVERED, context.getString(R.string.securekeyboard_risk_covered))
            guard.isMadeBySoftware(event) -> softwareInput()
            else -> return !stopped
        }
        if (event.actionMasked == MotionEvent.ACTION_DOWN) stop(listOf(risk))
        return false
    }

    /** Keys can be pressed with Enter or a remote control's keys, not only by touch. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Android itself sends the Back key for its on-screen button.
        if (event.keyCode == KeyEvent.KEYCODE_BACK || !guard.isMadeBySoftware(event)) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) stop(listOf(softwareInput()))
        return true
    }

    private fun softwareInput() =
        Risk(Risk.Kind.SOFTWARE_INPUT, context.getString(R.string.securekeyboard_risk_software_input))

    /** The keyboard may be in a dialog, which has its own window. */
    private fun blockCaptureOfThisWindow() {
        val params = rootView.layoutParams as? WindowManager.LayoutParams ?: return
        if (params.flags and WindowManager.LayoutParams.FLAG_SECURE != 0) return
        params.flags = params.flags or WindowManager.LayoutParams.FLAG_SECURE
        context.getSystemService(WindowManager::class.java).updateViewLayout(rootView, params)
    }

    private fun startWatching() {
        if (watching) return onRiskChanged()
        watching = true
        guard.startWatching()
        stopped = false
        val risks = guard.risks()
        if (risks.isEmpty()) showKeys() else stop(risks)
    }

    private fun stopWatching() {
        if (!watching) return
        watching = false
        guard.stopWatching()
    }

    private fun onRiskChanged() {
        if (stopped) return
        val risks = guard.risks()
        if (risks.isNotEmpty()) stop(risks)
    }

    private fun stop(risks: List<Risk>) {
        if (stopped) return
        stopped = true
        erase()
        // Android may still be delivering the touch that led here, so change the screen only after that.
        post {
            showKeys()
            listener.onLengthChanged(length)
            listener.onStopped(risks)
        }
    }

    private fun erase() {
        removeCallbacks(timeUp)
        secret.wipe()
        places = newPlaces()
        upperCase = false
        symbols = false
    }

    private fun press(key: Key) {
        if (stopped) return
        when (key) {
            is Key.Character -> if (secret.append(key.char)) onCharacterAdded()
            Key.Delete -> {
                secret.deleteLast()
                if (length == 0) removeCallbacks(timeUp)
            }
            Key.Done -> return listener.onDone()
            Key.Shift -> {
                upperCase = !upperCase
                return showKeys()
            }
            Key.Symbols -> {
                symbols = !symbols
                return showKeys()
            }
        }
        listener.onLengthChanged(secret.length)
    }

    private fun onCharacterAdded() {
        removeCallbacks(timeUp)
        postDelayed(timeUp, idleLimitMs())
        // Screen reader users find keys by touch, so for them the keys stay put until the entry is finished.
        if (mode == Mode.PIN && strength == Strength.STRONGEST && !accessibility.isTouchExplorationEnabled) {
            places = newPlaces()
            showKeys()
        }
    }

    private fun newPlaces() = KeyPlaces(random, shufflePassword = strength == Strength.STRONGEST)

    /** People who asked Android for more time get it. */
    private fun idleLimitMs(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            accessibility.getRecommendedTimeoutMillis(IDLE_LIMIT_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS).toLong()
        } else {
            IDLE_LIMIT_MS.toLong()
        }

    /** Draws the keys, or keeps their space empty while stopped or off screen. */
    private fun showKeys() {
        removeAllViews()
        val keysAllowed = watching && !stopped
        val rows = when (mode) {
            Mode.PIN -> KeyLayout.pin(places)
            Mode.PASSWORD -> KeyLayout.password(places, upperCase, symbols)
        }
        for (row in rows) {
            val rowView = LinearLayout(context)
            if (keysAllowed) {
                for (key in row) {
                    val weight = if (key == Key.Character(' ')) 3f else 1f
                    rowView.addView(keyView(key), LayoutParams(0, LayoutParams.MATCH_PARENT, weight).apply {
                        val gap = dp(if (mode == Mode.PIN) 5 else 2)
                        setMargins(gap, gap, gap, gap)
                    })
                }
            }
            addView(rowView, LayoutParams(LayoutParams.MATCH_PARENT, dp(if (mode == Mode.PIN) 72 else 54)))
        }
    }

    /** A key that looks, sounds and feels the same whether or not it is being pressed. */
    private fun keyView(key: Key): View = TextView(context).apply {
        text = when (key) {
            is Key.Character -> if (key.char == ' ') context.getString(R.string.securekeyboard_space) else key.char.toString()
            Key.Delete -> "⌫"
            Key.Done -> context.getString(R.string.securekeyboard_ok)
            Key.Shift -> "⇧"
            Key.Symbols -> if (symbols) "abc" else "#+="
        }
        val description = when (key) {
            is Key.Character -> null
            Key.Delete -> R.string.securekeyboard_delete
            Key.Done -> R.string.securekeyboard_ok
            Key.Shift -> if (upperCase) R.string.securekeyboard_lower_case else R.string.securekeyboard_upper_case
            Key.Symbols -> if (symbols) R.string.securekeyboard_letters else R.string.securekeyboard_symbols
        }
        contentDescription = description?.let(context::getString)
        gravity = Gravity.CENTER
        maxLines = 1
        textSize = if (mode == Mode.PIN) 26f else 18f
        setTextColor(if (key == Key.Done) colors.okText else colors.keyText)
        val keyColor = when (key) {
            is Key.Character -> colors.key
            Key.Done -> colors.okKey
            else -> colors.specialKey
        }
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(keyColor)
        }
        isFocusable = true // Before Android 8 a clickable view does not get this by itself.
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        filterTouchesWhenObscured = true
        setOnClickListener { press(key) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val NONCE_BYTES = 16
        const val MAX_CHARACTERS = 32
        const val IDLE_LIMIT_MS = 30_000

        private tailrec fun activityOf(context: Context): Activity = when (context) {
            is Activity -> context
            is ContextWrapper -> activityOf(context.baseContext)
            else -> throw IllegalArgumentException("SecureKeyboardView needs an Activity context")
        }
    }
}
