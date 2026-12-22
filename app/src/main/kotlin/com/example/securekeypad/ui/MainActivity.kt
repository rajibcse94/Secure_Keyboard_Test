package com.example.securekeypad.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.provider.Settings
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.accessibility.AccessibilityManager
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.window.OnBackInvokedDispatcher
import com.example.securekeypad.bank.AttackSimulator
import com.example.securekeypad.bank.Decision
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.bank.Payment
import com.example.securekeypad.bank.PaymentRequest
import com.example.securekeypad.security.DeviceKey
import com.example.securekeypad.security.ScreenGuard
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.PublicKey
import java.security.Signature

/** Login, home, payment, PIN, approval and result. All data is fake. */
class MainActivity : Activity() {
    private var bank = DemoBank()
    private val guard = ScreenGuard(this, ::onRiskChanged)
    private val paymentKey by lazy { DeviceKey(this, DeviceKey.PAYMENT) }
    private val loginKey by lazy { DeviceKey(this, DeviceKey.LOGIN) }
    private var goBack: () -> Unit = ::finish

    /** Set while a secret is being typed. Leaving the app or a new risk runs it. */
    private var closeKeypad: (() -> Unit)? = null
    private var approval: CancellationSignal? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        guard.protectWindow()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
        showWelcome()
    }

    @Deprecated("Used before Android 13")
    @SuppressLint("GestureBackNavigation") // Newer versions use the dispatcher registered in onCreate.
    override fun onBackPressed() = goBack()

    override fun onStart() {
        super.onStart()
        guard.startWatching()
    }

    override fun onStop() {
        guard.stopWatching()
        approval?.cancel()
        closeKeypad?.invoke()
        super.onStop()
    }

    private fun onRiskChanged() {
        if (guard.risks().isEmpty()) return
        approval?.cancel()
        closeKeypad?.let { close ->
            close()
            showPaused(::showWelcome)
        }
    }

    private fun show(back: () -> Unit, build: Page.() -> Unit) {
        closeKeypad = null
        goBack = back
        setContentView(Page(this).apply(build))
    }

    // Login

    private fun showWelcome(): Unit = show(back = ::finish) {
        title("Secure Keypad Demo")
        body("A pretend bank app. No real money, no real account and no internet connection.")
        panel("Demo password", DemoBank.DEMO_PASSWORD)
        panel("Demo payment PIN", DemoBank.DEMO_PIN)
        body("Use only these. Never type a real password or PIN into a demo.", Palette.DANGER)
        button("Log in without a password") { ifSafe(::showWelcome) { showPhoneLogin() } }
        if (bank.passwordLoginIsOff) {
            body("Password login is off. The bank now refuses even the correct password.")
            button("Start the demo again", primary = false) {
                bank = DemoBank()
                showWelcome()
            }
        } else {
            button("Log in with the demo password", primary = false) {
                ifSafe(::showWelcome) { showPasswordLogin() }
            }
        }
        button("Compare with an ordinary PIN screen", primary = false) {
            startActivity(Intent(this@MainActivity, OrdinaryPinActivity::class.java))
        }
    }

    private fun showPasswordLogin(error: String? = null) {
        secretScreen(
            heading = "Password",
            detail = "Type ${DemoBank.DEMO_PASSWORD}. Every character stays hidden, including the last one.",
            error = error,
            mode = SecureKeypadView.Mode.PASSWORD,
            minLength = 1,
            back = ::showWelcome,
            newNonce = bank::startLogin,
        ) { sealedPassword ->
            if (bank.login(sealedPassword)) showHome() else showPasswordLogin("Wrong password. Try again.")
        }
    }

    private fun showPhoneLogin() {
        if (!hasBiometrics(back = ::showWelcome)) return
        if (bank.passwordLoginIsOff) requestLogin() else showPhoneLoginSetup()
    }

    private fun showPhoneLoginSetup(): Unit = show(back = ::showWelcome) {
        title("Log in without a password")
        body(
            "This phone makes a secret key that never leaves it. You unlock the key with your fingerprint " +
                "or face, so there is no password for a hacker to watch or steal.",
            Palette.TEXT,
        )
        panel("After setup", "Password login is switched off. A stolen password no longer works.")
        body("A real bank would first check who you are. This demo skips that check.")
        body("This works like a passkey, but it is a stand-in. A real passkey needs the bank's own website and server.")
        button("Set up and log in") { ifSafe(::showPhoneLoginSetup) { requestLogin() } }
        button("Back", primary = false) { showWelcome() }
    }

    /** The first successful login also registers this phone's key with the demo bank. */
    private fun requestLogin() {
        val stopped = { reason: String -> showStopped("Not logged in", reason, "Back to start", ::showWelcome) }
        val (publicKey, signature) = unlockable(loginKey, "login key", stopped) ?: return
        show(back = { approval?.cancel() }) {
            title("Log in")
            body("Use your fingerprint or face. Nothing needs to be typed.")
        }
        askForBiometrics(
            BiometricPrompt.Builder(this).setTitle("Log in to the demo bank").setConfirmationRequired(false),
            signature,
            stopped,
        ) { unlocked ->
            unlocked.update(DemoBank.loginMessage(bank.startLogin()))
            val signed = unlocked.sign()
            if (!bank.passwordLoginIsOff) bank.registerLoginKey(publicKey)
            if (bank.loginWithPhone(signed)) showHome() else stopped("The bank did not recognise this phone.")
        }
    }

    // Home and payment details

    private fun showHome(): Unit = show(back = ::showWelcome) {
        title("Hello, demo customer")
        panel("Fake balance", formatMoney(12_500_00))
        button("Send a fake payment") { showPaymentForm() }
        button("See what a hacker with your PIN can do", primary = false) { showAttacks() }
        button("Protection on this phone", primary = false) { showProtection() }
    }

    private fun showPaymentForm(): Unit = show(back = ::showHome) {
        title("Send a fake payment")
        body("Recipient")
        val choices = RECIPIENTS.map { (name, account) ->
            RadioButton(context).apply {
                id = android.view.View.generateViewId()
                text = "$name  ·  $account"
                textSize = 17f
                minHeight = dp(48)
            }
        }
        val group = add(RadioGroup(context))
        choices.forEach(group::addView)
        group.check(choices.first().id)
        body("Amount in dollars")
        val amount = add(EditText(context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText("250.00")
        })
        fun checkedPayment(): Payment? {
            val cents = parseCents(amount.text.toString())
            if (cents == null) {
                amount.error = "Enter an amount from 0.01 to 10,000.00"
                return null
            }
            val (name, account) = RECIPIENTS[choices.indexOfFirst { it.isChecked }]
            return Payment(name, account, cents)
        }

        fun withPin(primary: Boolean) = button("Continue with PIN", primary) {
            checkedPayment()?.let { ifSafe(::showPaymentForm) { showPin(it) } }
        }

        fun withoutPin(primary: Boolean) = button("Continue without typing a PIN", primary) {
            checkedPayment()?.let { ifSafe(::showPaymentForm) { payWithoutPin(it) } }
        }
        if (screenReaderCannotUseKeypad()) {
            body("Your screen reader cannot use the PIN keypad on this Android version. Pay without a PIN instead.")
            withoutPin(primary = true)
            withPin(primary = false)
        } else {
            withPin(primary = true)
            withoutPin(primary = false)
        }
    }

    /** Before Android 14 the keypad is hidden from every accessibility service, TalkBack included. */
    private fun screenReaderCannotUseKeypad() =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled

    // PIN and approval

    private fun showPin(payment: Payment, error: String? = null) {
        if (!hasBiometrics(back = ::showHome)) return
        lateinit var request: PaymentRequest
        secretScreen(
            heading = "Payment PIN",
            detail = "${formatMoney(payment.amountCents)} to ${payment.recipient}\nType ${DemoBank.DEMO_PIN}. " +
                "The digits move every time.",
            error = error,
            mode = SecureKeypadView.Mode.PIN,
            minLength = SecureKeypadView.Mode.PIN.maxLength,
            back = ::showPaymentForm,
            newNonce = { bank.startPayment(payment).also { request = it }.nonce },
        ) { sealedPin -> requestApproval(request, sealedPin) }
    }

    private fun payWithoutPin(payment: Payment) {
        if (hasBiometrics(back = ::showHome)) requestApproval(bank.startPayment(payment), sealedPin = null)
    }

    private fun requestApproval(request: PaymentRequest, sealedPin: ByteArray?) {
        val (publicKey, signature) = unlockable(paymentKey, "payment key", ::showNotApproved) ?: return
        bank.registerDevice(publicKey)
        val payment = request.payment
        show(back = { approval?.cancel() }) {
            title("Approve this payment")
            panel("Amount", formatMoney(payment.amountCents))
            panel("To", "${payment.recipient}\n${payment.account}")
            body("Use your fingerprint or face to approve exactly this payment.")
        }
        askForBiometrics(
            BiometricPrompt.Builder(this)
                .setTitle("Pay ${formatMoney(payment.amountCents)}")
                .setSubtitle("To ${payment.recipient}")
                .setDescription("Account ${payment.account}")
                .setConfirmationRequired(true),
            signature,
            ::showNotApproved,
        ) { unlocked ->
            unlocked.update(DemoBank.approvalMessage(request, sealedPin))
            showDecision(payment, bank.approve(request.id, sealedPin, unlocked.sign()), sealedPin)
        }
    }

    private fun askForBiometrics(
        prompt: BiometricPrompt.Builder,
        signature: Signature,
        onStopped: (String) -> Unit,
        onUnlocked: (Signature) -> Unit,
    ) {
        val cancel = CancellationSignal().also { approval = it }
        prompt
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setNegativeButton("Cancel", mainExecutor) { _, _ ->
                approval = null
                onStopped("You cancelled.")
            }
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(signature),
                cancel,
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        approval = null
                        onUnlocked(result.cryptoObject!!.signature!!)
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        approval = null
                        onStopped(message.toString())
                    }
                },
            )
    }

    /** Null means the user has already been shown why the phone's key cannot be used. */
    private fun unlockable(
        key: DeviceKey,
        name: String,
        onStopped: (String) -> Unit,
    ): Pair<PublicKey, Signature>? = try {
        key.getOrCreatePublicKey() to key.lockedSignature()
    } catch (_: KeyPermanentlyInvalidatedException) {
        key.delete()
        onStopped(
            "The fingerprints or faces on this phone have changed, so its $name was cancelled. " +
                "A real bank would check who you are before registering the phone again.",
        )
        null
    } catch (_: GeneralSecurityException) {
        onStopped("This phone could not create its secure $name.")
        null
    } catch (_: ProviderException) {
        onStopped("This phone's secure hardware did not respond. Try again.")
        null
    }

    private fun showDecision(payment: Payment, decision: Decision, sealedPin: ByteArray?) {
        if (decision == Decision.WRONG_PIN) return showPin(payment, "Wrong PIN. Try again.")
        show(back = ::showHome) {
            title(decision.message)
            panel("Amount", formatMoney(payment.amountCents))
            panel("To", "${payment.recipient}\n${payment.account}")
            if (sealedPin == null) {
                panel("PIN", "Not typed and not sent. This phone and your fingerprint or face approved it.")
            } else {
                panel(
                    "All that left the keypad (each digit, encrypted)",
                    Base64.encodeToString(sealedPin, Base64.NO_WRAP).take(64) + "…",
                )
            }
            button("Done") { showHome() }
        }
    }

    private fun showNotApproved(reason: String) =
        showStopped("Payment not approved", "$reason\n\nNo fake money was sent.", "Back to home", ::showHome)

    private fun showStopped(heading: String, reason: String, buttonText: String, back: () -> Unit) = show(back) {
        title(heading)
        body(reason, Palette.TEXT)
        button(buttonText) { back() }
    }

    /** False means the user has already been shown what is missing. */
    private fun hasBiometrics(back: () -> Unit): Boolean {
        val status = getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) showBiometricsNeeded(status, back)
        return status == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun showBiometricsNeeded(status: Int, back: () -> Unit): Unit = show(back) {
        title("Fingerprint or face needed")
        if (status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
            body("Add a fingerprint or secure face unlock to this phone, then try again.")
            button("Open settings") {
                startActivity(
                    Intent(Settings.ACTION_BIOMETRIC_ENROLL)
                        .putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG),
                )
            }
        } else {
            body("This phone has no strong fingerprint or face unlock available, so it cannot prove that you are here.")
        }
        body("The screen lock PIN is not accepted instead, because a hacker may know it.")
        button("Back", primary = false) { back() }
    }

    // Demonstrations

    private fun showAttacks(): Unit = show(back = ::showHome) {
        title("The hacker knows your password and PIN")
        body("These attacks were just run against a copy of the demo bank, using the correct password and PIN.")
        AttackSimulator.run().forEach { result ->
            val blocked = result.blockedBecause != null
            panel(
                result.attack,
                if (blocked) "Blocked: ${result.blockedBecause}" else "Not blocked",
                if (blocked) Palette.ACCENT else Palette.DANGER,
            )
        }
        button("Back to home", primary = false) { showHome() }
    }

    private fun showProtection(): Unit = show(back = ::showHome) {
        title("Protection on this phone")
        fun since(version: Int, name: String) =
            if (Build.VERSION.SDK_INT >= version) "On" else "Needs $name or newer"
        panel("Block screenshots and recording", "On")
        panel("Own keypad, no key highlight", "On")
        panel("Encrypt each character as it is typed", "On")
        panel("Hide windows drawn on top", since(Build.VERSION_CODES.S, "Android 12"))
        panel("Hide keys from spying accessibility apps", since(Build.VERSION_CODES.UPSIDE_DOWN_CAKE, "Android 14"))
        panel("Notice screen recording and pause", since(Build.VERSION_CODES.VANILLA_ICE_CREAM, "Android 15"))
        panel("Payment key in secure hardware", secureHardwareStatus())
        val risks = guard.risks()
        panel(
            "Signs of remote control right now",
            if (risks.isEmpty()) "None found" else risks.joinToString("\n"),
            if (risks.isEmpty()) Palette.TEXT else Palette.DANGER,
        )
        button("Back to home", primary = false) { showHome() }
    }

    private fun secureHardwareStatus() = try {
        paymentKey.getOrCreatePublicKey()
        if (paymentKey.isHardwareBacked()) "On" else "Not available, software only"
    } catch (_: Exception) {
        "Add a fingerprint or face to turn this on"
    }

    // Shared by the password and PIN screens

    private fun ifSafe(retry: () -> Unit, open: () -> Unit) {
        if (guard.risks().isEmpty()) open() else showPaused(retry)
    }

    private fun showPaused(retry: () -> Unit): Unit = show(back = ::showWelcome) {
        title("Paused to protect you")
        body("Someone may be able to see or control this phone, so the keypad was not opened.", Palette.TEXT)
        guard.risks().forEach { panel("Found", it, Palette.DANGER) }
        body(
            "Stop screen sharing, or turn the app off in Settings, Accessibility. " +
                "A real bank would also contact you another way.",
        )
        button("Check again") { ifSafe(retry, retry) }
    }

    private fun secretScreen(
        heading: String,
        detail: String,
        error: String?,
        mode: SecureKeypadView.Mode,
        minLength: Int,
        back: () -> Unit,
        newNonce: () -> ByteArray,
        onSubmit: (ByteArray) -> Unit,
    ) = show(back) {
        title(heading)
        body(detail)
        val message = body(error.orEmpty(), Palette.DANGER)
        val dots = add(label("", 30f).apply { gravity = Gravity.CENTER }, 12)
        fun showLength(length: Int) {
            val empty = if (mode == SecureKeypadView.Mode.PIN) mode.maxLength - length else 0
            dots.text = "●".repeat(length) + "○".repeat(empty)
            dots.contentDescription = "$length characters entered"
        }
        lateinit var keypad: SecureKeypadView
        keypad = SecureKeypadView(
            context,
            mode,
            bank.sealer,
            newNonce,
            onLengthChanged = ::showLength,
            onDone = {
                if (keypad.length < minLength) message.text = "Enter all $minLength digits." else onSubmit(keypad.take())
            },
            onCoveredTouch = { message.text = "Something is covering the screen. Close it to continue." },
        )
        showLength(0)
        add(keypad, 16)
        closeKeypad = keypad::reset
    }

    companion object {
        private val RECIPIENTS = listOf(
            "Demo Electricity" to "0000-1111",
            "Demo Grocery" to "0000-2222",
            "Demo Friend" to "0000-3333",
        )
    }
}
