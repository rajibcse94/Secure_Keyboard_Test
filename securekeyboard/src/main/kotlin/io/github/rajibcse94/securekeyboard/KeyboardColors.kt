package io.github.rajibcse94.securekeyboard

import android.graphics.Color

/** Lets the keyboard match the app it is in. A key never changes colour when it is pressed. */
data class KeyboardColors(
    val key: Int = Color.parseColor("#E9EDEB"),
    val specialKey: Int = Color.parseColor("#D3DBD7"),
    val keyText: Int = Color.parseColor("#17211D"),
    val okKey: Int = Color.parseColor("#0B6E4F"),
    val okText: Int = Color.WHITE,
)
