package com.example.securekeypad.bank

import com.example.securekeypad.security.DeviceKey
import io.github.rajibcse94.securekeyboard.BankKey
import io.github.rajibcse94.securekeyboard.server.SealedSecretOpener
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature

enum class Answer { CORRECT, WRONG, NOT_YOUR_PHONE }

/**
 * Stands in for a real bank's server. Everything here is fake and runs inside the app.
 *
 * It only shows how the keyboard's result is opened. A real server also locks the account after a few wrong
 * tries, keeps no readable PIN, and does the rest of docs/SEALED_FORMAT.md.
 */
class DemoBank {
    private val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
    private var nonce: ByteArray? = null
    private var phoneKey: PublicKey? = null

    /** The only part of the bank's key that a real app would contain. */
    val publicKey = BankKey(keys.public)

    /** Each number works for one try. */
    fun newNonce(): ByteArray =
        ByteArray(SealedSecretOpener.NONCE_BYTES).also(SecureRandom()::nextBytes).also { nonce = it }

    /** A real bank must first check who the customer is. */
    fun registerPhone(key: PublicKey) {
        phoneKey = key
    }

    fun checkPassword(sealed: ByteArray): Answer = check(sealed, PASSWORD, PASSWORD_PLACES)

    /** Once a phone is registered, the right PIN is refused without that phone's [signature]. */
    fun checkPin(sealed: ByteArray, signature: ByteArray?): Answer {
        val key = phoneKey
        if (key != null && !isSigned(key, sealed, signature)) return Answer.NOT_YOUR_PHONE
        return check(sealed, PIN, PIN.length)
    }

    private fun check(sealed: ByteArray, expected: String, places: Int): Answer {
        val currentNonce = nonce ?: return Answer.WRONG
        nonce = null
        val typed = try {
            SealedSecretOpener.open(sealed, keys.private, currentNonce, places)
        } catch (_: GeneralSecurityException) {
            return Answer.WRONG
        }
        val correct = MessageDigest.isEqual(typed, expected.toByteArray())
        typed.fill(0)
        return if (correct) Answer.CORRECT else Answer.WRONG
    }

    private fun isSigned(key: PublicKey, sealed: ByteArray, signature: ByteArray?): Boolean {
        if (signature == null) return false
        return try {
            Signature.getInstance(DeviceKey.ALGORITHM).run {
                initVerify(key)
                update(approvalMessage(sealed))
                verify(signature)
            }
        } catch (_: GeneralSecurityException) {
            false
        }
    }

    companion object {
        const val PIN = "482615"
        const val PASSWORD = "Demo@123"
        const val PASSWORD_PLACES = SealedSecretOpener.MAX_CHARACTERS

        /** What the phone signs. The label stops the signature being used for anything else. */
        fun approvalMessage(sealed: ByteArray): ByteArray = "pin-approval-v1".toByteArray() + sealed
    }
}
