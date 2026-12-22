package com.example.securekeypad.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import com.example.securekeypad.bank.AttackSimulator
import com.example.securekeypad.bank.Decision
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.bank.HeldPayment
import com.example.securekeypad.bank.Payment
import com.example.securekeypad.bank.PaymentRequest
import com.example.securekeypad.security.DeviceKey
import io.github.rajibcse94.securekeyboard.Risk
import io.github.rajibcse94.securekeyboard.ScreenGuard
import io.github.rajibcse94.securekeyboard.SecureKeyboardView
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.PublicKey
import java.security.Signature
import java.text.DateFormat
import java.util.Date

/** Login, home, payment, PIN, approval and result. All data is fake. */
class MainActivity : Activity() {
    private var bank = DemoBank()
    private val guard = ScreenGuard(this, onRiskChanged = ::onRiskChanged)
    private val paymentKey by lazy { DeviceKey(this, DeviceKey.PAYMENT) }
    private val loginKey by lazy { DeviceKey(this, DeviceKey.LOGIN) }
    private var goBack: () -> Unit = ::finish

    /** Set while a secret is being typed. Leaving the app or a new risk runs it. */
    private var closeKeypad: (() -> Unit)? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var approval: CancellationSignal? = null

    /** What must not be happening while the current screen takes a secret or an approval. */
    private var currentRisks: () -> List<String> = ::ordinaryRisks
    private var loggedIn = false
    private val idleTimer = Handler(Looper.getMainLooper())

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
        if (loggedIn) showWelcome("You were logged out because you left the app.")
        restartIdleTimer()
    }

    override fun onStop() {
        guard.stopWatching()
        idleTimer.removeCallbacksAndMessages(null)
        dropApproval()
        closeKeypad?.invoke()
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        restartIdleTimer()
    }

    /** The notification panel or another app's window may have opened on top, so start again. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) closeKeypad?.invoke()
    }

    /** Logs out a phone that was put down. People who asked Android for more time get it. */
    private fun restartIdleTimer() {
        idleTimer.removeCallbacksAndMessages(null)
        val wait = getSystemService(AccessibilityManager::class.java)
            .getRecommendedTimeoutMillis(IDLE_LIMIT_MS, AccessibilityManager.FLAG_CONTENT_CONTROLS)
        idleTimer.postDelayed({
            if (loggedIn || closeKeypad != null || approval != null) {
                dropApproval()
                closeKeypad?.invoke()
                showWelcome("You were logged out because the app was not used for a while.")
            }
        }, wait.toLong())
    }

    private fun ordinaryRisks() = guard.risks().map { it.message }

    /** A scammer often stays on the phone while the customer pays, so payments wait until the call ends. */
    private fun paymentRisks() = guard.risks(checkCalls = true).map { it.message }

    private fun onRiskChanged() {
        if (closeKeypad == null && approval == null) return
        val risks = currentRisks
        if (risks().isNotEmpty()) stopForRisk(risks)
    }

    /** Erases what was typed and leaves the keypad or the fingerprint request. */
    private fun stopForRisk(risks: () -> List<String>, found: List<String> = risks()) {
        dropApproval()
        closeKeypad?.invoke()
        showPaused(if (loggedIn) ::showHome else ::showWelcome, risks, found)
    }

    /** For something that was only noticed because of one tap or key press. */
    private fun stopTypingBecause(found: String) {
        val close = closeKeypad ?: return
        close()
        // Android is still delivering the tap, so change the screen only after that.
        mainHandler.post { if (closeKeypad === close) stopForRisk(currentRisks, listOf(found)) }
    }

    /** Cancels a fingerprint request and ignores any answer that still arrives. */
    private fun dropApproval() {
        val current = approval
        approval = null
        current?.cancel()
    }

    private fun refuseTouch(event: MotionEvent): Boolean {
        if (!guard.isMadeBySoftware(event)) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onSoftwareInput()
        return true
    }

    private fun refuseKey(event: KeyEvent): Boolean {
        // Android itself sends the Back key for its on-screen button. Going back only ever erases typing.
        if (event.keyCode == KeyEvent.KEYCODE_BACK || !guard.isMadeBySoftware(event)) return false
        if (event.action == KeyEvent.ACTION_DOWN) onSoftwareInput()
        return true
    }

    private fun onSoftwareInput() {
        Toast.makeText(this, "Ignored a tap that did not come from the screen.", Toast.LENGTH_SHORT).show()
        stopTypingBecause("Something pressed a key without touching the screen. This phone may be controlled by someone else.")
    }

    private fun show(back: () -> Unit, build: Page.() -> Unit) {
        closeKeypad = null
        goBack = back
        currentRisks = ::ordinaryRisks
        val page = Page(this)
        page.refuseTouch = ::refuseTouch
        page.refuseKey = ::refuseKey
        page.hideFromSpyingApps()
        setContentView(page.apply(build))
    }

    // Login

    private fun showWelcome() = showWelcome(notice = null)

    private fun showWelcome(notice: String?): Unit = show(back = ::finish) {
        loggedIn = false
        title("Secure Keypad Demo")
        notice?.let { body(it, Palette.TEXT) }
        body("A pretend bank app. No real money, no real account and no internet connection.")
        panel("Demo password", DemoBank.DEMO_PASSWORD)
        panel("Demo payment PIN", DemoBank.DEMO_PIN)
        body("Use only these. Never type a real password or PIN into a demo.", Palette.DANGER)
        if (bank.isFrozen) {
            panel("Account frozen", "Nobody can log in or pay, not even you.", Palette.DANGER)
            body("A real bank would check who you are before it unfreezes the account.")
        } else {
            button("Log in without a password") { ifSafe(::showWelcome) { showPhoneLogin() } }
            if (bank.passwordLoginIsOff) {
                body("Password login is off. The bank now refuses even the correct password.")
            } else if (bank.passwordIsLocked) {
                body("Password login is locked after too many wrong tries.", Palette.DANGER)
            } else {
                button("Log in with the demo password", primary = false) {
                    ifSafe(::showWelcome) { showPasswordLogin() }
                }
            }
            button("Freeze my account", primary = false) { showFreeze(back = ::showWelcome) }
        }
        if (bank.isFrozen || bank.passwordLoginIsOff || bank.passwordIsLocked) {
            button("Start the demo again", primary = false) {
                bank = DemoBank()
                showWelcome()
            }
        }
        button("Compare with an ordinary PIN screen", primary = false) {
            startActivity(Intent(this@MainActivity, OrdinaryPinActivity::class.java))
        }
    }

    private fun showPasswordLogin(error: String? = null) {
        secretScreen(
            heading = "Password",
            detail = "Type ${DemoBank.DEMO_PASSWORD}. Every key is in a new place. What you type stays hidden.",
            error = error,
            mode = SecureKeyboardView.Mode.PASSWORD,
            lengths = 1..DemoBank.MAX_PASSWORD_LENGTH,
            back = ::showWelcome,
            newNonce = bank::startLogin,
        ) { sealedPassword ->
            when {
                bank.login(sealedPassword) -> showHome()
                bank.passwordIsLocked -> showWelcome()
                else -> showPasswordLogin("Wrong password. Try again.")
            }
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
        loggedIn = true
        title("Hello, demo customer")
        panel("Fake balance", formatMoney(bank.balanceCents))
        val held = bank.heldPayments
        if (held.isNotEmpty()) {
            button("Held payments (${held.size})") { showHeldPayments() }
        }
        button("Send a fake payment") { showPaymentForm() }
        button("See what a hacker with your PIN can do", primary = false) { showAttacks() }
        button("Protection on this phone", primary = false) { showProtection() }
        button("Security alerts", primary = false) { showAlerts() }
        button("Freeze my account", primary = false) { showFreeze(back = ::showHome) }
    }

    private fun showHeldPayments(): Unit = show(back = ::showHome) {
        title("Held payments")
        body("The bank has not sent these yet. If you did not make one, cancel it and freeze your account.")
        bank.heldPayments.forEach { held ->
            panel("${formatMoney(held.payment.amountCents)} to ${held.payment.recipient}", explain(held))
            button("Cancel this payment", primary = false) {
                bank.cancelHeld(held.id)
                if (bank.heldPayments.isEmpty()) showHome() else showHeldPayments()
            }
        }
        button("Back to home", primary = false) { showHome() }
    }

    private fun explain(held: HeldPayment) =
        "Will be sent ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(held.releaseAt))}.\n" +
            held.reasons.joinToString("\n")

    private fun showAlerts(): Unit = show(back = ::showHome) {
        title("Security alerts")
        body("A real bank would also send these to your email or another phone, where a hacker cannot hide them.")
        val alerts = bank.alerts
        if (alerts.isEmpty()) body("Nothing yet.", Palette.TEXT)
        alerts.forEach { body("•  $it", Palette.TEXT) }
        button("Back to home", primary = false) { showHome() }
    }

    private fun showFreeze(back: () -> Unit): Unit = show(back) {
        title("Freeze your account?")
        body(
            "Use this if your phone is stolen or someone else is controlling it. All logins and payments stop, " +
                "and held payments are cancelled.",
            Palette.TEXT,
        )
        body("A real bank would offer this on another phone, on its website and by telephone too.")
        button("Freeze now") {
            bank.freeze()
            showWelcome()
        }
        button("Go back", primary = false) { back() }
    }

    private fun showPaymentForm(): Unit = show(back = ::showHome) {
        title("Send a fake payment")
        body("Recipient")
        val choices = RECIPIENTS.map { (name, account) ->
            RadioButton(context).apply {
                id = View.generateViewId()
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
        body(
            "Up to ${formatMoney(DemoBank.INSTANT_LIMIT_CENTS)} a day goes at once to new recipients or without a PIN. " +
                "Anything above that is held for 24 hours, so you can cancel it. The daily limit is " +
                "${formatMoney(DemoBank.DAILY_LIMIT_CENTS)}.",
        )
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
            checkedPayment()?.let { ifSafe(::showPaymentForm, ::paymentRisks) { showPin(it) } }
        }

        fun withoutPin(primary: Boolean) = button("Continue without typing a PIN", primary) {
            checkedPayment()?.let { ifSafe(::showPaymentForm, ::paymentRisks) { payWithoutPin(it) } }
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
            screenReaderIsOn()

    private fun screenReaderIsOn() = getSystemService(AccessibilityManager::class.java).isTouchExplorationEnabled

    private fun ordinals(positions: List<Int>): String {
        val names = positions.map { listOf("1st", "2nd", "3rd", "4th", "5th", "6th")[it - 1] }
        return names.dropLast(1).joinToString() + " and " + names.last()
    }

    // PIN and approval

    private fun showPin(payment: Payment, error: String? = null) {
        if (!hasBiometrics(back = ::showHome)) return
        lateinit var request: PaymentRequest
        val positions = bank.pinPositions
        secretScreen(
            heading = "Payment PIN",
            detail = "${formatMoney(payment.amountCents)} to ${payment.recipient}\n" +
                "Type only the ${ordinals(positions)} digits of ${DemoBank.DEMO_PIN}. The keys move after every digit.",
            error = error,
            mode = SecureKeyboardView.Mode.PIN,
            lengths = positions.size..positions.size,
            back = ::showPaymentForm,
            newNonce = { bank.startPayment(payment).also { request = it }.nonce },
        ) { sealedPin -> requestApproval(request, sealedPin) }
        currentRisks = ::paymentRisks
    }

    private fun payWithoutPin(payment: Payment) {
        if (hasBiometrics(back = ::showHome)) requestApproval(bank.startPayment(payment), sealedPin = null)
    }

    private fun requestApproval(request: PaymentRequest, sealedPin: ByteArray?) {
        val (publicKey, signature) = unlockable(paymentKey, "payment key", ::showNotApproved) ?: return
        val payment = request.payment
        show(back = { approval?.cancel() }) {
            title("Approve this payment")
            panel("Amount", formatMoney(payment.amountCents))
            panel("To", "${payment.recipient}\n${payment.account}")
            body("Use your fingerprint or face to approve exactly this payment.")
        }
        currentRisks = ::paymentRisks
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
            val signed = unlocked.sign()
            // Only a phone whose owner just used a fingerprint or face may become the registered one.
            bank.registerDevice(publicKey)
            showDecision(payment, bank.approve(request.id, sealedPin, signed), sealedPin)
        }
    }

    private fun askForBiometrics(
        prompt: BiometricPrompt.Builder,
        signature: Signature,
        onStopped: (String) -> Unit,
        onUnlocked: (Signature) -> Unit,
    ) {
        val cancel = CancellationSignal().also { approval = it }

        /** False if this request was dropped. */
        fun finish(): Boolean = (approval === cancel).also { if (it) approval = null }
        prompt
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setNegativeButton("Cancel", mainExecutor) { _, _ ->
                if (finish()) onStopped("You cancelled.")
            }
            .build()
            .authenticate(
                BiometricPrompt.CryptoObject(signature),
                cancel,
                mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        if (!finish()) return
                        val risks = currentRisks
                        if (risks().isEmpty()) {
                            onUnlocked(result.cryptoObject!!.signature!!)
                        } else {
                            showPaused(if (loggedIn) ::showHome else ::showWelcome, risks)
                        }
                    }

                    override fun onAuthenticationError(code: Int, message: CharSequence) {
                        if (finish()) onStopped(message.toString())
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
            bank.heldPayments.firstOrNull { it.payment === payment }?.let { held ->
                panel("Not sent yet", explain(held))
                button("Cancel this payment") {
                    bank.cancelHeld(held.id)
                    showHome()
                }
            }
            if (decision == Decision.OVER_DAILY_LIMIT) {
                body("You can send up to ${formatMoney(DemoBank.DAILY_LIMIT_CENTS)} in 24 hours.", Palette.TEXT)
            }
            if (sealedPin == null) {
                panel("PIN", "Not typed and not sent. You approved with this phone and your fingerprint or face.")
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
                if (blocked) "Stopped: ${result.blockedBecause}" else "Not stopped",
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
        panel("Move the PIN keys after every digit", if (screenReaderIsOn()) "Off while a screen reader is on" else "On")
        panel("Ask for only ${DemoBank.PIN_DIGITS_ASKED} digits of the PIN", "On")
        panel("Shuffle the password letters", "On")
        panel("Erase a half-typed PIN after ${SecureKeyboardView.Mode.PIN.timeLimitMs / 1000} seconds", "On")
        panel("Ignore taps and key presses made by software", "On")
        panel("Log out when you leave or stop using the app", "On")
        panel(
            "App closed to debuggers",
            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) "On" else "Off, this is a developer build",
        )
        panel("Hide windows drawn on top", since(Build.VERSION_CODES.S, "Android 12"))
        panel("Hide screens from spying accessibility apps", since(Build.VERSION_CODES.UPSIDE_DOWN_CAKE, "Android 14"))
        panel("Notice screen recording and pause", since(Build.VERSION_CODES.VANILLA_ICE_CREAM, "Android 15"))
        panel("Payment key in secure hardware", secureHardwareStatus())
        val risks = paymentRisks()
        panel(
            "Warning signs right now",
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

    private fun ifSafe(retry: () -> Unit, risks: () -> List<String> = ::ordinaryRisks, open: () -> Unit) {
        if (risks().isEmpty()) open() else showPaused(retry, risks)
    }

    private fun showPaused(
        retry: () -> Unit,
        risks: () -> List<String>,
        found: List<String> = risks(),
    ): Unit = show(back = ::showWelcome) {
        title("Paused to protect you")
        body("Someone may be watching, controlling this phone or misleading you, so the app stopped here.", Palette.TEXT)
        found.forEach { panel("Found", it, Palette.DANGER) }
        body(
            "End the call, stop screen sharing, or turn the app off in Settings, Accessibility. " +
                "A real bank would also contact you another way.",
        )
        button("Check again") { ifSafe(retry, risks, retry) }
    }

    private fun secretScreen(
        heading: String,
        detail: String,
        error: String?,
        mode: SecureKeyboardView.Mode,
        lengths: IntRange,
        back: () -> Unit,
        newNonce: () -> ByteArray,
        onSubmit: (ByteArray) -> Unit,
    ) = show(back) {
        title(heading)
        body(detail)
        val message = body(error.orEmpty(), Palette.DANGER)
        message.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        val dots = add(label("", 30f).apply { gravity = Gravity.CENTER }, 12)
        fun showLength(length: Int) {
            val empty = if (mode == SecureKeyboardView.Mode.PIN) lengths.last - length else 0
            dots.text = "●".repeat(length) + "○".repeat(empty)
            dots.contentDescription = "$length characters entered"
        }
        lateinit var keypad: SecureKeyboardView
        val listener = object : SecureKeyboardView.Listener {
            override fun onLengthChanged(length: Int) {
                if (length > 0) message.text = ""
                showLength(length)
            }

            override fun onDone() {
                if (keypad.length in lengths) {
                    onSubmit(keypad.take())
                } else {
                    message.text = if (lengths.first == 1) "Type your password first." else "Type all ${lengths.first} digits."
                }
            }

            override fun onStopped(risks: List<Risk>) {
                if (closeKeypad != null) stopForRisk(currentRisks, risks.map { it.message })
            }

            override fun onTimeUp() {
                message.text = "Time ran out, so what you typed was erased. Start again."
            }
        }
        keypad = SecureKeyboardView(context, mode, lengths.last, bank.publicKey, newNonce, listener)
        showLength(0)
        add(keypad, 16)
        closeKeypad = {
            if (keypad.length > 0) message.text = "What you typed was erased. Start again."
            keypad.reset()
        }
    }

    companion object {
        const val IDLE_LIMIT_MS = 2 * 60 * 1000
        private val RECIPIENTS = listOf(
            "Demo Electricity" to "0000-1111",
            "Demo Grocery" to "0000-2222",
            "Demo Friend" to "0000-3333",
        )
    }
}
