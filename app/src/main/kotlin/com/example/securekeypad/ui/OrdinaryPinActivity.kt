package com.example.securekeypad.ui

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.widget.EditText

/** An ordinary PIN screen with none of the protections, so the difference is easy to see. */
class OrdinaryPinActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = Page(this)
        page.title("Ordinary PIN screen")
        page.body(
            "This screen is unprotected on purpose. Take a screenshot or start a screen recording, " +
                "then type a made-up PIN. The keyboard and the last digit can be seen.",
            Palette.DANGER,
        )
        page.add(
            EditText(this).apply {
                hint = "Type a made-up PIN"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            },
            20,
        )
        page.body("Now try the same on the secure PIN screen. The screenshot is blocked or comes out blank.")
        page.button("Back", primary = false) { finish() }
        setContentView(page)
    }
}
