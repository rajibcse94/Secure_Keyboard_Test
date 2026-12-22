package io.github.rajibcse94.securekeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.widget.LinearLayout
import java.security.SecureRandom

/**
 * The same keyboard for ordinary text, such as a name or a search, so that the app never needs another one.
 *
 * The app gets the text and shows it in a plain TextView, not an EditText. Then nothing else can type into it:
 * no other keyboard, no paste and no voice typing. Never use this for a PIN, password or OTP, because the text
 * is not encrypted and the app can read it. Use [SecureKeyboardView] for those.
 */
@SuppressLint("ViewConstructor")
class TextKeyboardView(
    context: Context,
    private val maxLength: Int,
    initialText: String = "",
    private val listener: Listener,
) : LinearLayout(context) {

    interface Listener {
        fun onTextChanged(text: String)

        /** OK was pressed. */
        fun onDone(text: String)
    }

    var text = initialText
        private set

    private val keyViews = KeyViews(this, large = false, ::press)
    private val places = KeyPlaces(SecureRandom(), shufflePassword = false)
    private var upperCase = false
    private var symbols = false

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        showKeys()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        blockCaptureOfItsWindow()
    }

    private fun press(key: Key) {
        when (key) {
            is Key.Character -> if (text.length < maxLength) change(text + key.char)
            Key.Delete -> if (text.isNotEmpty()) change(text.dropLast(1))
            Key.Done -> listener.onDone(text)
            Key.Shift -> {
                upperCase = !upperCase
                showKeys()
            }
            Key.Symbols -> {
                symbols = !symbols
                showKeys()
            }
        }
    }

    private fun change(newText: String) {
        text = newText
        listener.onTextChanged(newText)
    }

    private fun showKeys() = keyViews.show(KeyLayout.password(places, upperCase, symbols), upperCase, symbols)
}
