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
    private var wrongPins = 0

    val sealer = SecretSealer(bankKeys.public)

    fun startLogin(): ByteArray = randomBytes(SecretSealer.NONCE_BYTES).also { loginNonce = it }

    fun login(sealedPassword: ByteArray): Boolean {
        val nonce = loginNonce ?: return false
        loginNonce = null
        return matches(sealedPassword, nonce, passwordHash)
    }

    fun registerDevice(key: PublicKey) {
        deviceKey = key
    }

    fun startPayment(payment: Payment): PaymentRequest {
        val request = PaymentRequest(UUID.randomUUID().toString(), randomBytes(SecretSealer.NONCE_BYTES), payment)
        pending[request.id] = request to now() + REQUEST_LIFETIME_MS
        return request
    }

    /** Checks the phone's signature first, so a stranger cannot even use up PIN attempts. */
    fun approve(requestId: String, sealedPin: ByteArray, signature: ByteArray): Decision {
        val (request, expiresAt) = pending.remove(requestId) ?: return Decision.EXPIRED_OR_USED
        if (now() > expiresAt) return Decision.EXPIRED_OR_USED
        // The bank rebuilds the message from its own record, so a changed amount or recipient fails.
        if (!isSignedByDevice(approvalMessage(request, sealedPin), signature)) return Decision.UNKNOWN_DEVICE
        if (wrongPins >= MAX_WRONG_PINS) return Decision.LOCKED
        if (!matches(sealedPin, request.nonce, pinHash)) {
            wrongPins++
            return if (wrongPins >= MAX_WRONG_PINS) Decision.LOCKED else Decision.WRONG_PIN
        }
        wrongPins = 0
        return Decision.APPROVED
    }

    private fun isSignedByDevice(message: ByteArray, signature: ByteArray): Boolean {
        val key = deviceKey ?: return false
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
        val opened = try {
            SecretSealer.open(sealed, bankKeys.private)
        } catch (_: GeneralSecurityException) {
            return false
        }
        val secret = opened.copyOfRange(nonce.size, opened.size)
        try {
            return MessageDigest.isEqual(opened.copyOf(nonce.size), nonce) &&
                MessageDigest.isEqual(hash(secret), expectedHash)
        } finally {
            opened.fill(0)
            secret.fill(0)
        }
    }

    private fun hash(secret: ByteArray): ByteArray {
        val chars = CharArray(secret.size) { secret[it].toInt().toChar() }
        if (chars.isEmpty()) return ByteArray(0)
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

        /** Exactly what the phone signs: this request, amount, recipient and encrypted PIN. */
        fun approvalMessage(request: PaymentRequest, sealedPin: ByteArray): ByteArray {
            val out = ByteArrayOutputStream()
            DataOutputStream(out).run {
                writeUTF("payment-approval-v1")
                writeUTF(request.id)
                write(request.nonce)
                writeUTF(request.payment.recipient)
                writeUTF(request.payment.account)
                writeLong(request.payment.amountCents)
                writeInt(sealedPin.size)
                write(sealedPin)
            }
            return out.toByteArray()
        }
    }
}
