package io.github.rajibcse94.securekeyboard

/** A sign that someone else may be watching or controlling the phone. [message] can be shown to the customer. */
data class Risk(val kind: Kind, val message: String) {
    enum class Kind {
        SCREEN_RECORDED,
        OTHER_DISPLAY,
        USB_DEBUGGING,
        TAPS_SHOWN,
        SPYING_APP,
        SCREEN_COVERED,
        SOFTWARE_INPUT,
        PHONE_CALL,
    }
}

/** How strict the keyboard is. The defaults are the strictest settings that a person can still use. */
data class SecurityPolicy(
    /**
     * With USB debugging on, a computer can tap the screen. Set this to true only in your own developer
     * builds, for example with `BuildConfig.DEBUG`.
     */
    val allowUsbDebugging: Boolean = false,

    /** Also stop while the customer is on a call, because scammers often stay on the phone. */
    val stopDuringCalls: Boolean = false,

    /**
     * Stores that check their apps. An app that can read the screen is trusted only if it is an
     * accessibility tool that came with the phone or from one of these. A hacker's app can call itself an
     * accessibility tool, so its own word is not enough.
     */
    val trustedStores: Set<String> = setOf("com.android.vending"),
)
