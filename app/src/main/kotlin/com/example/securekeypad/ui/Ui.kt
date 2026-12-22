package com.example.securekeypad.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

object Palette {
    val TEXT = Color.parseColor("#17211D")
    val MUTED = Color.parseColor("#56635D")
    val ACCENT = Color.parseColor("#0B6E4F")
    val ON_ACCENT = Color.WHITE
    val PANEL = Color.parseColor("#EFF5F2")
    val KEY = Color.parseColor("#E9EDEB")
    val KEY_SPECIAL = Color.parseColor("#D3DBD7")
    val DANGER = Color.parseColor("#A32020")
}

fun Context.dp(value: Int) = (value * resources.displayMetrics.density).toInt()
fun View.dp(value: Int) = context.dp(value)

/** A scrolling page that keeps clear of the status bar, navigation bar and keyboard. */
class Page(context: Context) : ScrollView(context) {
    /** Return true to ignore a touch anywhere on the page. */
    var refuseTouch: (MotionEvent) -> Boolean = { false }

    /** Return true to ignore a key press. Never asked about typing in a normal text box. */
    var refuseKey: (KeyEvent) -> Boolean = { false }

    val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(20), dp(20), dp(20))
    }

    init {
        isFillViewport = true
        setBackgroundColor(Color.WHITE)
        addView(column, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setOnApplyWindowInsetsListener { view, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    /** Android 14+: only declared accessibility tools, such as TalkBack, can read or press anything here. */
    fun hideFromSpyingApps() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            setAccessibilityDataSensitive(ACCESSIBILITY_DATA_SENSITIVE_YES)
        }
    }

    override fun onFilterTouchEventForSecurity(event: MotionEvent) =
        !refuseTouch(event) && super.onFilterTouchEventForSecurity(event)

    /** Buttons and keypad keys can be pressed with Enter or a remote control's keys, not only by touch. */
    override fun dispatchKeyEvent(event: KeyEvent) =
        (findFocus() !is EditText && refuseKey(event)) || super.dispatchKeyEvent(event)

    fun <T : View> add(view: T, topMargin: Int = 0): T {
        column.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            this.topMargin = dp(topMargin)
        })
        return view
    }

    fun title(text: String) = add(label(text, 26f, bold = true).apply { isAccessibilityHeading = true })

    fun body(text: String, color: Int = Palette.MUTED) = add(label(text, 16f, color = color), 8)

    fun panel(heading: String, text: String, color: Int = Palette.TEXT) {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(Palette.PANEL)
            }
        }
        panel.addView(label(heading, 14f, color = Palette.MUTED))
        panel.addView(label(text, 17f, color = color))
        add(panel, 12)
    }

    fun button(text: String, primary: Boolean = true, onClick: () -> Unit) = add(
        Button(context).apply {
            this.text = text
            isAllCaps = false
            textSize = 16f
            stateListAnimator = null
            minHeight = dp(52)
            setTextColor(if (primary) Palette.ON_ACCENT else Palette.ACCENT)
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                if (primary) setColor(Palette.ACCENT) else setStroke(dp(1), Palette.ACCENT)
            }
            filterTouchesWhenObscured = true
            setOnClickListener { onClick() }
        },
        12,
    )

    fun label(text: String, size: Float, bold: Boolean = false, color: Int = Palette.TEXT) =
        TextView(context).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }
}
