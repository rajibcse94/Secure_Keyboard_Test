package com.example.securekeypad.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.window.OnBackInvokedDispatcher
import com.example.securekeypad.bank.Answer
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.security.DeviceKey
import io.github.rajibcse94.securekeyboard.Risk
import io.github.rajibcse94.securekeyboard.SecureKeyboardView
import io.github.rajibcse94.securekeyboard.TextKeyboardView
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.Signature

/** Try the keyboard, then see what the bank and a hacker get. All data is fake. */
class MainActivity : Activity() {
    private val bank = DemoBank()
    private val phoneKey by lazy { DeviceKey(this) }
    private var strongest = false
    private var goBack: () -> Unit = ::finish

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
        showStart()
    }

    @Deprecated("Used before Android 13")
    @SuppressLint("GestureBackNavigation") // Newer versions use the dispatcher registered in onCreate.
    override fun onBackPressed() = goBack()

    private fun show(back: () -> Unit, build: Page.() -> Unit) {
        goBack = back
        setContentView(Page(this).apply(build))
    }

    private fun showStart(): Unit = show(back = ::finish) {
        title("Secure Keyboard Demo")
        body("Try the keyboard with a pretend PIN or password. Nothing leaves this phone.")
        body("Never type your real PIN or password here.", Palette.DANGER)
        button("Type a PIN") { showPin() }
        button("Type a password") { showPassword() }
        option("Strongest mode. Keys move more, so typing is slower.", strongest) { strongest = it }
        button("Type ordinary text", primary = false) { showText() }
        button("Try to open another keyboard", primary = false) { showOtherKeyboard() }
    }

    // Typing

    private fun showPin(error: String = ""): Unit = showKeyboard(
        heading = "Type the PIN ${DemoBank.PIN}",
        error = error,
        mode = SecureKeyboardView.Mode.PIN,
        maxLength = DemoBank.PIN.length,
        minLength = DemoBank.PIN.length,
        tryAgain = { showPin() },
        onTyped = ::approveWithFingerprint,
    )

    private fun showPassword(error: String = ""): Unit = showKeyboard(
        heading = "Type the password ${DemoBank.PASSWORD}",
        error = error,
        mode = SecureKeyboardView.Mode.PASSWORD,
        maxLength = DemoBank.PASSWORD_PLACES,
        minLength = 1,
        tryAgain = { showPassword() },
    ) { sealed ->
        when (bank.checkPassword(sealed)) {
            Answer.CORRECT -> showResult("Correct password", sealed, "The bank opened it and the password was right.")
            else -> showPassword("Wrong password. Try again.")
        }
    }

    private fun showKeyboard(
        heading: String,
        error: String,
        mode: SecureKeyboardView.Mode,
        maxLength: Int,
        minLength: Int,
        tryAgain: () -> Unit,
        onTyped: (ByteArray) -> Unit,
    ): Unit = show(back = ::showStart) {
        title(heading)
        val message = body(error, Palette.DANGER)
        message.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val dots = add(label("", 30f).apply { gravity = Gravity.CENTER }, 12)
        fun showLength(length: Int) {
            val empty = if (mode == SecureKeyboardView.Mode.PIN) maxLength - length else 0
            dots.text = "●".repeat(length) + "○".repeat(empty)
            dots.contentDescription = "$length characters typed"
        }
        lateinit var keyboard: SecureKeyboardView
        val listener = object : SecureKeyboardView.Listener {
            override fun onLengthChanged(length: Int) {
                if (length > 0) message.text = ""
                showLength(length)
            }

            override fun onDone() {
                if (keyboard.length >= minLength) {
                    onTyped(keyboard.take())
                } else {
                    message.text = if (minLength == 1) "Type the password first." else "Type all $minLength digits."
                }
            }

            override fun onStopped(risks: List<Risk>) = showStopped(risks, tryAgain)

            override fun onTimeUp() {
                message.text = "You stopped typing for a while, so it was erased. Start again."
            }
        }
        val strength = if (strongest) SecureKeyboardView.Strength.STRONGEST else SecureKeyboardView.Strength.EASY
        keyboard = SecureKeyboardView(context, mode, maxLength, bank.publicKey, bank::newNonce, listener, strength = strength)
        showLength(0)
        add(keyboard, 16)
    }

    private fun showStopped(risks: List<Risk>, tryAgain: () -> Unit): Unit = show(back = ::showStart) {
        title("Keyboard closed to protect you")
        body("What you typed was erased.", Palette.TEXT)
        risks.forEach { panel("Why", it.message, Palette.DANGER) }
        button("Try again") { tryAgain() }
        button("Back", primary = false) { showStart() }
    }

    // The only keyboard in the app

    /** Names, searches and so on. Nothing here is secret, so the app can read it. */
    private fun showText(): Unit = show(back = ::showStart) {
        title("Type your name")
        body("The app uses its own keyboard for ordinary text too. This text is not secret, so you can see it.")
        val shown = add(label("", 22f).apply { minHeight = dp(44) }, 16)
        val listener = object : TextKeyboardView.Listener {
            override fun onTextChanged(text: String) { shown.text = text }
            override fun onDone(text: String) = showStart()
        }
        add(TextKeyboardView(context, maxLength = 40, listener = listener), 16)
    }

    private fun showOtherKeyboard(): Unit = show(back = ::showStart) {
        title("Try to open another keyboard")
        body("This is a normal text box. In other apps, tapping it opens the phone's keyboard. Tap it here and nothing opens.", Palette.TEXT)
        add(EditText(context).apply { hint = "Tap here" }, 20)
        body("This app is locked to its own keyboard, and no other app on this phone can use that keyboard.")
        button("Back", primary = false) { showStart() }
    }

    // The registered phone and a finger, so that a stolen PIN is useless

    private fun approveWithFingerprint(sealed: ByteArray) {
        val canUse = getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG)
        val signature = if (canUse == BiometricManager.BIOMETRIC_SUCCESS) lockedSignature() else null
        if (signature == null) {
            return showPinAnswer(
                bank.checkPin(sealed, signature = null),
                sealed,
                "The PIN was right. A real bank would also ask for your fingerprint or face. Add one to this phone to try that.",
            )
        }
        val notApproved = ::showNotApproved
        BiometricPrompt.Builder(this)
            .setTitle("Is it really you?")
            .setSubtitle("A PIN alone is not enough")
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setNegativeButton("Cancel", mainExecutor) { _, _ -> notApproved() }
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(signature),
                CancellationSignal(),
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val signed = result.cryptoObject!!.signature!!.run {
                            update(DemoBank.approvalMessage(sealed))
                            sign()
                        }
                        // Only a phone whose owner just used a finger or face may become the registered one.
                        bank.registerPhone(phoneKey.getOrCreatePublicKey())
                        showPinAnswer(
                            bank.checkPin(sealed, signed),
                            sealed,
                            "The bank checked the PIN, this phone's own key and your fingerprint or face. A hacker who steals only the PIN gets nothing.",
                        )
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) = notApproved()
                },
            )
    }

    /** Stays locked until the fingerprint prompt approves it. Null if this phone cannot make one. */
    private fun lockedSignature(): Signature? = try {
        phoneKey.getOrCreatePublicKey()
        phoneKey.lockedSignature()
    } catch (_: GeneralSecurityException) {
        // Fingerprints or faces were added or removed, which cancels the key. A real bank would check who you are.
        phoneKey.delete()
        null
    } catch (_: ProviderException) {
        null
    }

    private fun showPinAnswer(answer: Answer, sealed: ByteArray, explanation: String): Unit = when (answer) {
        Answer.CORRECT -> showResult("Correct PIN", sealed, explanation)
        Answer.WRONG -> showPin("Wrong PIN. Try again.")
        Answer.NOT_YOUR_PHONE -> showNotApproved()
    }

    private fun showNotApproved(): Unit = show(back = ::showStart) {
        title("Not approved")
        body("The bank needs your fingerprint or face too, so the PIN alone does nothing.", Palette.TEXT)
        button("Try again") { showPin() }
        button("Back", primary = false) { showStart() }
    }

    private fun showResult(heading: String, sealed: ByteArray, explanation: String): Unit = show(back = ::showStart) {
        title(heading)
        body(explanation, Palette.TEXT)
        panel("What left the keyboard", Base64.encodeToString(sealed, Base64.NO_WRAP).take(64) + "…")
        body("Only the bank can open this. The rest of the app never saw what you typed.")
        button("Done") { showStart() }
    }
}
