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
import java.security.Signature

/** Login, home, payment, PIN, approval and result. All data is fake. */
class MainActivity : Activity() {
    private val bank = DemoBank()
    private val guard = ScreenGuard(this, ::onRiskChanged)
    private val deviceKey by lazy { DeviceKey(this) }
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
        button("Log in") { ifSafe(::showWelcome) { showLogin() } }
        button("Compare with an ordinary PIN screen", primary = false) {
            startActivity(Intent(this@MainActivity, OrdinaryPinActivity::class.java))
        }
    }

    private fun showLogin(error: String? = null) {
        secretScreen(
            heading = "Password",
            detail = "Type ${DemoBank.DEMO_PASSWORD}. Every character stays hidden, including the last one.",
            error = error,
            mode = SecureKeypadView.Mode.PASSWORD,
            minLength = 1,
            back = ::showWelcome,
        ) { keypad ->
            val nonce = bank.startLogin()
            if (bank.login(keypad.seal(bank.sealer, nonce))) showHome() else showLogin("Wrong password. Try again.")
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
        button("Continue") {
            val cents = parseCents(amount.text.toString())
            if (cents == null) {
                amount.error = "Enter an amount from 0.01 to 10,000.00"
                return@button
            }
            val (name, account) = RECIPIENTS[choices.indexOfFirst { it.isChecked }]
            val payment = Payment(name, account, cents)
            ifSafe(::showPaymentForm) { showPin(payment) }
        }
    }

    // PIN and approval

    private fun showPin(payment: Payment, error: String? = null) {
        val biometrics = getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG)
        if (biometrics != BiometricManager.BIOMETRIC_SUCCESS) return showBiometricsNeeded(biometrics)

        secretScreen(
            heading = "Payment PIN",
            detail = "${formatMoney(payment.amountCents)} to ${payment.recipient}\nType ${DemoBank.DEMO_PIN}. " +
                "The digits move every time.",
            error = error,
            mode = SecureKeypadView.Mode.PIN,
            minLength = SecureKeypadView.Mode.PIN.maxLength,
            back = ::showPaymentForm,
        ) { keypad ->
            val request = bank.startPayment(payment)
            requestApproval(request, keypad.seal(bank.sealer, request.nonce))
        }
    }

    private fun requestApproval(request: PaymentRequest, sealedPin: ByteArray) {
        val signature = unlockableSignature() ?: return
        val payment = request.payment
        show(back = { approval?.cancel() }) {
            title("Approve this payment")
            panel("Amount", formatMoney(payment.amountCents))
            panel("To", "${payment.recipient}\n${payment.account}")
            body("Use your fingerprint or face to approve exactly this payment.")
        }
        val cancel = CancellationSignal().also { approval = it }
        BiometricPrompt.Builder(this)
            .setTitle("Pay ${formatMoney(payment.amountCents)}")
            .setSubtitle("To ${payment.recipient}")
            .setDescription("Account ${payment.account}")
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(true)
            .setNegativeButton("Cancel", mainExecutor) { _, _ -> showNotApproved("You cancelled the payment.") }
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(signature),
                cancel,
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        approval = null
                        val unlocked = result.cryptoObject!!.signature!!
                        unlocked.update(DemoBank.approvalMessage(request, sealedPin))
                        showDecision(payment, bank.approve(request.id, sealedPin, unlocked.sign()), sealedPin)
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        approval = null
                        showNotApproved(message.toString())
                    }
                },
            )
    }

    /** Null means the user has already been shown why the phone's key cannot be used. */
    private fun unlockableSignature(): Signature? = try {
        bank.registerDevice(deviceKey.getOrCreatePublicKey())
        deviceKey.lockedSignature()
    } catch (_: KeyPermanentlyInvalidatedException) {
        deviceKey.delete()
        showNotApproved(
            "The fingerprints or faces on this phone have changed, so its payment key was cancelled. " +
                "A real bank would check who you are before registering the phone again.",
        )
        null
    } catch (_: GeneralSecurityException) {
        showNotApproved("This phone could not create its secure payment key.")
        null
    } catch (_: ProviderException) {
        showNotApproved("This phone's secure hardware did not respond. Try again.")
        null
    }

    private fun showDecision(payment: Payment, decision: Decision, sealedPin: ByteArray) {
        if (decision == Decision.WRONG_PIN) return showPin(payment, "Wrong PIN. Try again.")
        show(back = ::showHome) {
            title(decision.message)
            panel("Amount", formatMoney(payment.amountCents))
            panel("To", "${payment.recipient}\n${payment.account}")
            panel(
                "All that left the keypad (your PIN, encrypted)",
                Base64.encodeToString(sealedPin, Base64.NO_WRAP).take(64) + "…",
            )
            button("Done") { showHome() }
        }
    }

    private fun showNotApproved(reason: String): Unit = show(back = ::showHome) {
        title("Payment not approved")
        body(reason, Palette.TEXT)
        body("No fake money was sent.")
        button("Back to home") { showHome() }
    }

    private fun showBiometricsNeeded(status: Int): Unit = show(back = ::showHome) {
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
            body("This phone has no strong fingerprint or face unlock available, so it cannot approve payments.")
        }
        body("The screen lock PIN is not accepted instead, because a hacker may know it.")
        button("Back to home", primary = false) { showHome() }
    }

    // Demonstrations

    private fun showAttacks(): Unit = show(back = ::showHome) {
        title("The hacker knows your PIN")
        body("These attacks were just run against a copy of the demo bank, using the correct PIN.")
        AttackSimulator.run().forEach { result ->
            val blocked = result.decision != Decision.APPROVED
            panel(
                result.attack,
                if (blocked) "Blocked: ${result.decision.message}" else "Not blocked",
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
        deviceKey.getOrCreatePublicKey()
        if (deviceKey.isHardwareBacked()) "On" else "Not available, software only"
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
        onSubmit: (SecureKeypadView) -> Unit,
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
            onLengthChanged = ::showLength,
            onDone = {
                if (keypad.length < minLength) message.text = "Enter all $minLength digits." else onSubmit(keypad)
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
