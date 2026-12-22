package com.example.securekeypad.bank

import com.example.securekeypad.security.DeviceKey
import io.github.rajibcse94.securekeyboard.BankKey
import io.github.rajibcse94.securekeyboard.server.SealedSecretOpener
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.GeneralSecurityException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlin.random.asKotlinRandom

data class Payment(val recipient: String, val account: String, val amountCents: Long)

/** An approved payment the bank has not sent yet, so the customer has time to cancel it. */
class HeldPayment(val id: String, val payment: Payment, val releaseAt: Long, val reasons: List<String>)

/** One payment waiting for approval. The nonce makes the approval usable once. */
class PaymentRequest(val id: String, val nonce: ByteArray, val payment: Payment)

enum class Decision(val message: String) {
    APPROVED("Payment approved"),
    UNKNOWN_DEVICE("No valid approval from the registered phone"),
    WRONG_PIN("Wrong PIN"),
    LOCKED("PIN locked after too many wrong tries"),
    EXPIRED_OR_USED("This request has expired or was already used"),
    HELD("Payment held for 24 hours"),
    OVER_DAILY_LIMIT("Over the daily limit"),
    NOT_ENOUGH_MONEY("Not enough money"),
    FROZEN("The account is frozen"),
}

/**
 * Stands in for a real bank's server. Everything here is fake and runs inside the app.
 * In a real product this code, its clock and the private key would only ever exist on the server.
 *
 * It assumes the customer's phone may be fully controlled by someone else, so a correct approval is
 * not enough to move a lot of money quickly.
 */
class DemoBank(private val now: () -> Long = System::currentTimeMillis) {
    private val random = SecureRandom()
    private val bankKeys: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val salt = randomBytes(16)
    private val passwordHash = hash(DEMO_PASSWORD.toByteArray())

    /** In a real bank this key would never leave its secure hardware (an HSM). */
    private val pinCheckKey = SecretKeySpec(randomBytes(32), "HmacSHA256")

    /**
     * The expected answer for every set of digits the bank can ask for, so the PIN itself is not kept.
     * The secret key matters: without it, answers this short could be guessed from the stored values.
     */
    private val pinAnswers: Map<List<Int>, ByteArray> = PIN_POSITION_SETS.associateWith { positions ->
        pinCheck(positions, ByteArray(positions.size) { DEMO_PIN[positions[it] - 1].code.toByte() })
    }
    private val pending = mutableMapOf<String, Pair<PaymentRequest, Long>>()
    private var loginNonce: ByteArray? = null
    private var deviceKey: PublicKey? = null
    private var loginKey: PublicKey? = null
    private var phoneReplacedAt: Long? = null
    private var wrongPins = 0
    private var wrongPasswords = 0

    private class SentPayment(val amountCents: Long, val at: Long, val risky: Boolean)

    private val sent = mutableListOf<SentPayment>()
    private val held = mutableListOf<HeldPayment>()
    private val firstPaidAt = mutableMapOf<String, Long>()
    private val alertLog = mutableListOf<String>()
    private var balance = 12_500_00L

    /** What the customer can spend. Held payments are already taken off. */
    val balanceCents: Long get() {
        sendDuePayments()
        return balance
    }

    val heldPayments: List<HeldPayment> get() {
        sendDuePayments()
        return held.toList()
    }

    /** Newest first. A real bank would also send these to another device, such as by email. */
    val alerts: List<String> get() {
        sendDuePayments()
        return alertLog.asReversed().toList()
    }

    var isFrozen = false
        private set

    /**
     * Which PIN digits to ask for next, counted from 1. They change only after a correct answer.
     * Otherwise a hacker who saw some digits could start again until the bank asks for those.
     */
    var pinPositions: List<Int> = PIN_POSITION_SETS.random(random.asKotlinRandom())
        private set

    val publicKey = BankKey(bankKeys.public)

    fun startLogin(): ByteArray = randomBytes(SealedSecretOpener.NONCE_BYTES).also { loginNonce = it }

    val passwordLoginIsOff get() = loginKey != null

    val passwordIsLocked get() = wrongPasswords >= MAX_WRONG_PASSWORDS

    /** Always refused once the customer has set up login without a password. */
    fun login(sealedPassword: ByteArray): Boolean {
        val nonce = takeLoginNonce() ?: return false
        if (isFrozen || passwordLoginIsOff || passwordIsLocked) return false
        if (matches(sealedPassword, nonce, MAX_PASSWORD_LENGTH, passwordHash, ::hash)) {
            wrongPasswords = 0
            return true
        }
        wrongPasswords++
        alertLog += if (passwordIsLocked) "Password locked after too many wrong tries" else "Wrong password typed"
        return false
    }

    /** Login with no password. The registered phone signs the bank's one-time number instead. */
    fun loginWithPhone(signature: ByteArray): Boolean {
        val nonce = takeLoginNonce() ?: return false
        return !isFrozen && isSignedBy(loginKey, loginMessage(nonce), signature)
    }

    /**
     * Works once. Replacing the key needs an identity check, which this demo does not have.
     * A real bank must check who the customer is the first time too.
     */
    fun registerLoginKey(key: PublicKey): Boolean {
        if (loginKey != null || isFrozen) return false
        loginKey = key
        alertLog += "Login without a password was set up"
        return true
    }

    private fun takeLoginNonce() = loginNonce.also { loginNonce = null }

    /** Someone who has taken over a phone can register a new key, so a replacement starts a waiting period. */
    fun registerDevice(key: PublicKey) {
        val current = deviceKey
        if (current != null && current.encoded.contentEquals(key.encoded)) return
        if (current != null) {
            phoneReplacedAt = now()
            alertLog += "The phone that approves payments was changed. Every payment is held for 24 hours."
        }
        deviceKey = key
    }

    /** Needs no login, so it also works from another phone. Stops everything that has not been sent. */
    fun freeze() {
        if (isFrozen) return
        sendDuePayments()
        isFrozen = true
        pending.clear()
        held.toList().forEach { cancelHeld(it.id) }
        alertLog += "Account frozen"
    }

    /** Cancelling only ever keeps money in the account, so it needs no approval. */
    fun cancelHeld(id: String): Boolean {
        sendDuePayments()
        val payment = held.firstOrNull { it.id == id } ?: return false
        held -= payment
        balance += payment.payment.amountCents
        alertLog += "Held payment cancelled: ${payment.payment.recipient}"
        return true
    }

    fun startPayment(payment: Payment): PaymentRequest {
        pending.values.removeAll { (_, expiresAt) -> now() > expiresAt }
        val request = PaymentRequest(UUID.randomUUID().toString(), randomBytes(SealedSecretOpener.NONCE_BYTES), payment)
        pending[request.id] = request to now() + REQUEST_LIFETIME_MS
        return request
    }

    /**
     * Checks the phone's signature first, so a stranger cannot even use up PIN attempts.
     *
     * [sealedPin] holds the PIN digits at [pinPositions]. It is null when the customer approves without a PIN. The signature covers that choice,
     * so an approval that was given with a PIN cannot be passed off as one without.
     */
    fun approve(requestId: String, sealedPin: ByteArray?, signature: ByteArray): Decision {
        if (isFrozen) return Decision.FROZEN
        val (request, expiresAt) = pending.remove(requestId) ?: return Decision.EXPIRED_OR_USED
        if (now() > expiresAt) return Decision.EXPIRED_OR_USED
        // The bank rebuilds the message from its own record, so a changed amount or recipient fails.
        if (!isSignedBy(deviceKey, approvalMessage(request, sealedPin), signature)) return Decision.UNKNOWN_DEVICE
        if (wrongPins >= MAX_WRONG_PINS) return Decision.LOCKED
        if (sealedPin == null) return sendOrHold(request, withPin = false)
        if (!isCorrectPin(sealedPin, request.nonce)) {
            wrongPins++
            alertLog += "Wrong PIN typed"
            return if (wrongPins >= MAX_WRONG_PINS) Decision.LOCKED else Decision.WRONG_PIN
        }
        wrongPins = 0
        pinPositions = (PIN_POSITION_SETS - listOf(pinPositions)).random(random.asKotlinRandom())
        return sendOrHold(request, withPin = true)
    }

    /** The approval is genuine. Now limit the damage in case the person was tricked or the phone taken over. */
    private fun sendOrHold(request: PaymentRequest, withPin: Boolean): Decision {
        sendDuePayments()
        val payment = request.payment
        val sentToday = sent.filter { now() - it.at < DAY_MS }
        val usedToday = sentToday.sumOf { it.amountCents } + held.sumOf { it.payment.amountCents }
        if (payment.amountCents > balance) return Decision.NOT_ENOUGH_MONEY
        if (usedToday + payment.amountCents > DAILY_LIMIT_CENTS) return Decision.OVER_DAILY_LIMIT

        val phoneIsNew = phoneReplacedAt.isWithinADay()
        val recipientIsNew = firstPaidAt[payment.account].let { it == null || it.isWithinADay() }
        val risky = phoneIsNew || recipientIsNew || !withPin
        // Added up, so a large payment cannot be split into small ones.
        val riskyTotal = sentToday.filter { it.risky }.sumOf { it.amountCents } + payment.amountCents
        balance -= payment.amountCents
        if (phoneIsNew || (risky && riskyTotal > INSTANT_LIMIT_CENTS)) {
            val reasons = buildList {
                if (phoneIsNew) add("The phone that approves payments was changed less than 24 hours ago.")
                if (recipientIsNew) add("This recipient is new.")
                if (!withPin) add("It was approved without a PIN.")
            }
            held += HeldPayment(request.id, payment, now() + DAY_MS, reasons)
            alertLog += "Payment held: ${payment.recipient}. Cancel it if this was not you."
            return Decision.HELD
        }
        recordSent(payment, risky)
        return Decision.APPROVED
    }

    private fun sendDuePayments() {
        val due = held.filter { now() >= it.releaseAt }
        held -= due.toSet()
        due.forEach { recordSent(it.payment, risky = false, at = it.releaseAt) }
    }

    private fun recordSent(payment: Payment, risky: Boolean, at: Long = now()) {
        sent += SentPayment(payment.amountCents, at, risky)
        firstPaidAt.putIfAbsent(payment.account, at)
        alertLog += "Payment sent: ${payment.recipient}"
    }

    private fun Long?.isWithinADay() = this != null && now() - this < DAY_MS

    private fun isSignedBy(key: PublicKey?, message: ByteArray, signature: ByteArray): Boolean {
        if (key == null) return false
        return try {
            Signature.getInstance(DeviceKey.ALGORITHM).run {
                initVerify(key)
                update(message)
                verify(signature)
            }
        } catch (_: GeneralSecurityException) {
            false
        }
    }

    private fun isCorrectPin(sealed: ByteArray, nonce: ByteArray) =
        matches(sealed, nonce, PIN_DIGITS_ASKED, pinAnswers.getValue(pinPositions)) { pinCheck(pinPositions, it) }

    private fun pinCheck(positions: List<Int>, digits: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(pinCheckKey)
            positions.forEach { update(it.toByte()) }
            doFinal(digits)
        }

    private fun matches(
        sealed: ByteArray,
        nonce: ByteArray,
        places: Int,
        expected: ByteArray,
        check: (ByteArray) -> ByteArray,
    ): Boolean {
        val secret = try {
            SealedSecretOpener.open(sealed, bankKeys.private, nonce, places)
        } catch (_: GeneralSecurityException) {
            return false
        }
        try {
            return MessageDigest.isEqual(check(secret), expected)
        } finally {
            secret.fill(0)
        }
    }

    private fun hash(secret: ByteArray): ByteArray {
        val chars = CharArray(secret.size) { secret[it].toInt().toChar() }
        val spec = PBEKeySpec(chars, salt, 20_000, 256)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun randomBytes(size: Int) = ByteArray(size).also(random::nextBytes)

    companion object {
        const val DEMO_PASSWORD = "Demo@123"
        const val DEMO_PIN = "482615"
        const val PIN_DIGITS_ASKED = 3
        const val MAX_PASSWORD_LENGTH = SealedSecretOpener.MAX_CHARACTERS
        const val MAX_WRONG_PINS = 3
        const val MAX_WRONG_PASSWORDS = 5
        const val DAY_MS = 24 * 60 * 60 * 1000L
        const val DAILY_LIMIT_CENTS = 5_000_00L

        /** The most that can leave at once, per day, when anything about a payment is unusual. */
        const val INSTANT_LIMIT_CENTS = 300_00L
        const val REQUEST_LIFETIME_MS = 2 * 60 * 1000L

        /** Every way to pick three different digits of the PIN, in order. */
        private val PIN_POSITION_SETS: List<List<Int>> = DEMO_PIN.indices.map { it + 1 }.let { all ->
            all.flatMap { a -> all.filter { it > a }.flatMap { b -> all.filter { it > b }.map { c -> listOf(a, b, c) } } }
        }

        /** What the phone signs to log in. The label stops it being used as a payment approval. */
        fun loginMessage(nonce: ByteArray): ByteArray = "login-v1".toByteArray() + nonce

        /** Exactly what the phone signs: this request, amount, recipient and encrypted PIN, if any. */
        fun approvalMessage(request: PaymentRequest, sealedPin: ByteArray?): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).run {
                writeUTF(if (sealedPin == null) "payment-approval-without-pin-v2" else "payment-approval-v2")
                writeUTF(request.id)
                write(request.nonce)
                writeUTF(request.payment.recipient)
                writeUTF(request.payment.account)
                writeLong(request.payment.amountCents)
                if (sealedPin != null) {
                    writeInt(sealedPin.size)
                    write(sealedPin)
                }
            }
            return out.toByteArray()
        }
    }
}
