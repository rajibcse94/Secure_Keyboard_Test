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
        page.title("Ordinary keyboard")
        page.body(
            "Unprotected on purpose. Type a made-up PIN and take a screenshot. " +
                "You can see the keyboard and the last digit.",
            Palette.DANGER,
        )
        page.add(
            EditText(this).apply {
                hint = "Type a made-up PIN"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            },
            20,
        )
        page.body("Then try the same with the secure keyboard. The screenshot is blocked or black.")
        page.button("Back", primary = false) { finish() }
        setContentView(page)
    }
}
