package com.example.securekeypad.bank

import com.example.securekeypad.security.DeviceKey
import com.example.securekeypad.security.SecretSealer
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
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class Payment(val recipient: String, val account: String, val amountCents: Long)

/** One payment waiting for approval. The nonce makes the approval usable once. */
class PaymentRequest(val id: String, val nonce: ByteArray, val payment: Payment)

enum class Decision(val message: String) {
    APPROVED("Payment approved"),
    UNKNOWN_DEVICE("No valid approval from the registered phone"),
    WRONG_PIN("Wrong PIN"),
    LOCKED("PIN locked after too many wrong tries"),
    EXPIRED_OR_USED("This request has expired or was already used"),
}

/**
 * Stands in for a real bank's server. Everything here is fake and runs inside the app.
 * In a real product this code and the private key would only ever exist on the server.
 */
class DemoBank(private val now: () -> Long = System::currentTimeMillis) {
    private val random = SecureRandom()
    private val bankKeys: KeyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private val salt = randomBytes(16)
    private val passwordHash = hash(DEMO_PASSWORD.toByteArray())
    private val pinHash = hash(DEMO_PIN.toByteArray())
    private val pending = mutableMapOf<String, Pair<PaymentRequest, Long>>()
    private var loginNonce: ByteArray? = null
    private var deviceKey: PublicKey? = null
    private var loginKey: PublicKey? = null
    private var wrongPins = 0

    val sealer = SecretSealer(bankKeys.public)

    fun startLogin(): ByteArray = randomBytes(SecretSealer.NONCE_BYTES).also { loginNonce = it }

    val passwordLoginIsOff get() = loginKey != null

    /** Always refused once the customer has set up login without a password. */
    fun login(sealedPassword: ByteArray): Boolean {
        val nonce = takeLoginNonce() ?: return false
        return !passwordLoginIsOff && matches(sealedPassword, nonce, passwordHash)
    }

    /** Login with no password. The registered phone signs the bank's one-time number instead. */
    fun loginWithPhone(signature: ByteArray): Boolean {
        val nonce = takeLoginNonce() ?: return false
        return isSignedBy(loginKey, loginMessage(nonce), signature)
    }

    /** A real bank must check who the customer is before it accepts a new phone. */
    fun registerLoginKey(key: PublicKey) {
        loginKey = key
    }

    private fun takeLoginNonce() = loginNonce.also { loginNonce = null }

    fun registerDevice(key: PublicKey) {
        deviceKey = key
    }

    fun startPayment(payment: Payment): PaymentRequest {
        val request = PaymentRequest(UUID.randomUUID().toString(), randomBytes(SecretSealer.NONCE_BYTES), payment)
        pending[request.id] = request to now() + REQUEST_LIFETIME_MS
        return request
    }

    /**
     * Checks the phone's signature first, so a stranger cannot even use up PIN attempts.
     *
     * [sealedPin] is null when the customer approves without a PIN. The signature covers that choice,
     * so an approval that was given with a PIN cannot be passed off as one without.
     */
    fun approve(requestId: String, sealedPin: ByteArray?, signature: ByteArray): Decision {
        val (request, expiresAt) = pending.remove(requestId) ?: return Decision.EXPIRED_OR_USED
        if (now() > expiresAt) return Decision.EXPIRED_OR_USED
        // The bank rebuilds the message from its own record, so a changed amount or recipient fails.
        if (!isSignedBy(deviceKey, approvalMessage(request, sealedPin), signature)) return Decision.UNKNOWN_DEVICE
        if (wrongPins >= MAX_WRONG_PINS) return Decision.LOCKED
        if (sealedPin == null) return Decision.APPROVED
        if (!matches(sealedPin, request.nonce, pinHash)) {
            wrongPins++
            return if (wrongPins >= MAX_WRONG_PINS) Decision.LOCKED else Decision.WRONG_PIN
        }
        wrongPins = 0
        return Decision.APPROVED
    }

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

    private fun matches(sealed: ByteArray, nonce: ByteArray, expectedHash: ByteArray): Boolean {
        val secret = try {
            SecretSealer.open(sealed, bankKeys.private, nonce)
        } catch (_: GeneralSecurityException) {
            return false
        }
        try {
            return MessageDigest.isEqual(hash(secret), expectedHash)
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
        const val MAX_WRONG_PINS = 3
        const val REQUEST_LIFETIME_MS = 2 * 60 * 1000L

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
