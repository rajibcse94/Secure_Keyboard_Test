package com.example.securekeypad.bank

import com.example.securekeypad.security.DeviceKey
import io.github.rajibcse94.securekeyboard.SecretBuffer
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/** [blockedBecause] is null if the attack worked. */
class AttackResult(val attack: String, val blockedBecause: String?)

/**
 * Runs real attacks against a separate copy of the demo bank. The hacker already knows the correct
 * password and PIN. Software keys stand in for the owner's phone and the hacker's phone.
 */
object AttackSimulator {
    private val payment = Payment("Demo Electricity", "0000-1111", 25_00)

    fun run(): List<AttackResult> {
        val ownerPhone = newPhone()
        val ownerLogin = newPhone()
        val hackerPhone = newPhone()
        val bank = DemoBank().apply {
            registerDevice(ownerPhone.public)
            registerLoginKey(ownerLogin.public)
        }

        val stolenPassword = bank.login(typePassword(bank, DemoBank.DEMO_PASSWORD, bank.startLogin()))

        val loginFromOtherPhone = bank.loginWithPhone(sign(hackerPhone, DemoBank.loginMessage(bank.startLogin())))

        val fromOtherPhone = bank.startPayment(payment).let { request ->
            val pin = type(bank, bank.digitsAsked(), request.nonce)
            bank.approve(request.id, pin, approve(hackerPhone, request, pin))
        }

        val withoutPinFromOtherPhone = bank.startPayment(payment).let { request ->
            bank.approve(request.id, null, approve(hackerPhone, request, null))
        }

        val changedRecipient = run {
            val altered = bank.startPayment(Payment("Hacker", "6666-6666", 9_000_00))
            val shownToOwner = PaymentRequest(altered.id, altered.nonce, payment)
            val pin = type(bank, bank.digitsAsked(), altered.nonce)
            bank.approve(altered.id, pin, approve(ownerPhone, shownToOwner, pin))
        }

        val replayed = bank.startPayment(payment).let { request ->
            val pin = type(bank, bank.digitsAsked(), request.nonce)
            val signature = approve(ownerPhone, request, pin)
            check(bank.approve(request.id, pin, signature) == Decision.APPROVED)
            bank.approve(request.id, pin, signature)
        }

        val largePayment = Payment("Hacker", "6666-6666", 4_000_00)
        val trickedOwner = takenOverPhone(ownerPhone).pay(ownerPhone, largePayment)

        val splitIntoSmallOnes = takenOverPhone(ownerPhone).let { copy ->
            List(4) { copy.pay(ownerPhone, Payment("Hacker", "6666-6666", 100_00)) }.last()
        }

        val replacedPhone = takenOverPhone(ownerPhone).let { copy ->
            copy.registerDevice(hackerPhone.public)
            copy.pay(hackerPhone, payment)
        }

        val afterFreeze = takenOverPhone(ownerPhone).let { copy ->
            copy.freeze()
            copy.pay(ownerPhone, payment)
        }

        val guessedPassword = DemoBank().let { copy ->
            repeat(DemoBank.MAX_WRONG_PASSWORDS) { copy.login(typePassword(copy, "guess$it", copy.startLogin())) }
            copy.login(typePassword(copy, DemoBank.DEMO_PASSWORD, copy.startLogin()))
        }

        val watchedDigits = takenOverPhone(ownerPhone).let { copy ->
            val seen = copy.digitsAsked()
            check(copy.pay(ownerPhone, payment) == Decision.APPROVED)
            copy.pay(ownerPhone, payment, typedDigits = seen)
        }

        val waitedForWatchedDigits = takenOverPhone(ownerPhone).let { copy ->
            val seenPositions = copy.pinPositions
            check(copy.pay(ownerPhone, payment) == Decision.APPROVED)
            List(50) { copy.startPayment(payment).let { copy.pinPositions } }.any { it == seenPositions }
        }

        return listOf(
            login("Logs in with your correct password", stolenPassword, "Password login is off for this account"),
            login("Logs in without a password from another phone", loginFromOtherPhone, "Not your registered phone"),
            payment("Uses your correct PIN on another phone", fromOtherPhone),
            payment("Skips the PIN and pays from another phone", withoutPinFromOtherPhone),
            payment("Changes the amount and recipient after you approve", changedRecipient),
            payment("Sends your approved payment a second time", replayed),
            login("Guesses your password again and again", guessedPassword, "Password locked after 5 wrong tries"),
            payment("Watches the digits you type, then types them again", watchedDigits),
            login(
                "Starts again 50 times until the bank asks for the digits it saw",
                waitedForWatchedDigits,
                "The bank keeps asking for the same new digits",
            ),
            payment("Tricks you into approving a large payment", trickedOwner),
            payment("Splits it into small payments (the first \$300 gets through)", splitIntoSmallOnes),
            payment("Registers a new phone key with your PIN", replacedPhone),
            payment("Pays after you freeze the account", afterFreeze),
        )
    }

    /** A fresh bank whose customer's phone is controlled by the hacker. */
    private fun takenOverPhone(phone: KeyPair) = DemoBank().apply { registerDevice(phone.public) }

    /** What a hacker who knows the whole PIN, or a customer, types for the digits the bank wants now. */
    private fun DemoBank.digitsAsked() = pinPositions.map { DemoBank.DEMO_PIN[it - 1] }.joinToString("")

    private fun DemoBank.pay(phone: KeyPair, payment: Payment, typedDigits: String = digitsAsked()): Decision {
        val request = startPayment(payment)
        val pin = type(this, typedDigits, request.nonce)
        return approve(request.id, pin, approve(phone, request, pin))
    }

    private fun login(attack: String, worked: Boolean, reason: String) =
        AttackResult(attack, if (worked) null else reason)

    private fun payment(attack: String, decision: Decision) =
        AttackResult(attack, if (decision == Decision.APPROVED) null else decision.message)

    private fun newPhone(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun typePassword(bank: DemoBank, password: String, nonce: ByteArray) =
        type(bank, password, nonce, DemoBank.MAX_PASSWORD_LENGTH)

    private fun type(bank: DemoBank, secret: String, nonce: ByteArray, places: Int = DemoBank.PIN_DIGITS_ASKED): ByteArray =
        SecretBuffer(places, bank.publicKey) { nonce }.apply { secret.forEach(::append) }.take()

    private fun approve(phone: KeyPair, request: PaymentRequest, sealedPin: ByteArray?) =
        sign(phone, DemoBank.approvalMessage(request, sealedPin))

    private fun sign(phone: KeyPair, message: ByteArray): ByteArray =
        Signature.getInstance(DeviceKey.ALGORITHM).run {
            initSign(phone.private)
            update(message)
            sign()
        }
}
