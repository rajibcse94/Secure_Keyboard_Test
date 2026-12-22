package io.github.rajibcse94.securekeyboard

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** The keys as both keyboards draw them. The look is fixed, so there is nothing for a theme or animation to change. */
internal class KeyViews(private val keyboard: LinearLayout, private val large: Boolean, private val press: (Key) -> Unit) {
    private val context get() = keyboard.context

    /** Replaces all keys at once. If [visible] is false, only their empty space is left. */
    fun show(rows: List<List<Key>>, upperCase: Boolean, symbols: Boolean, visible: Boolean = true) {
        keyboard.removeAllViews()
        for (row in rows) {
            val rowView = LinearLayout(context)
            if (visible) {
                for (key in row) {
                    val weight = if (key == Key.Character(' ')) 3f else 1f
                    rowView.addView(keyView(key, upperCase, symbols), LinearLayout.LayoutParams(0, MATCH_PARENT, weight).apply {
                        val gap = dp(if (large) 5 else 2)
                        setMargins(gap, gap, gap, gap)
                    })
                }
            }
            keyboard.addView(rowView, LinearLayout.LayoutParams(MATCH_PARENT, dp(if (large) 72 else 54)))
        }
    }

    /** A key that looks, sounds and feels the same whether or not it is being pressed. */
    private fun keyView(key: Key, upperCase: Boolean, symbols: Boolean): View = TextView(context).apply {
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
        textSize = if (large) 26f else 18f
        setTextColor(if (key == Key.Done) Color.WHITE else KEY_TEXT)
        background = GradientDrawable().apply {
            cornerRadius = dp(8).toFloat()
            setColor(
                when (key) {
                    is Key.Character -> KEY
                    Key.Done -> OK_KEY
                    else -> SPECIAL_KEY
                },
            )
        }
        isFocusable = true // Before Android 8 a clickable view does not get this by itself.
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) defaultFocusHighlightEnabled = false
        filterTouchesWhenObscured = true
        setOnClickListener { press(key) }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        val KEY = Color.parseColor("#E9EDEB")
        val SPECIAL_KEY = Color.parseColor("#D3DBD7")
        val KEY_TEXT = Color.parseColor("#17211D")
        val OK_KEY = Color.parseColor("#0B6E4F")
    }
}

/** Makes screenshots and recordings of this view's window black. A dialog has its own window. */
internal fun View.blockCaptureOfItsWindow() = addWindowFlags(rootView, WindowManager.LayoutParams.FLAG_SECURE)

internal fun addWindowFlags(root: View, flags: Int) {
    val params = root.layoutParams as? WindowManager.LayoutParams ?: return
    if (params.flags and flags == flags) return
    params.flags = params.flags or flags
    root.context.getSystemService(WindowManager::class.java).updateViewLayout(root, params)
}
