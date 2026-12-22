package com.example.securekeypad.security

import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Encrypts a secret with the bank's public key, so only the bank can open it.
 * The bank's one-time nonce is sealed in with it, so old ciphertext cannot be reused.
 */
class SecretSealer(private val bankKey: PublicKey) {

    fun seal(secret: ByteArray, nonce: ByteArray): ByteArray {
        require(nonce.size == NONCE_BYTES)
        val plain = nonce + secret
        try {
            return cipher(Cipher.ENCRYPT_MODE, bankKey).doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    companion object {
        const val NONCE_BYTES = 16

        /** Bank side. Returns nonce followed by secret. */
        fun open(sealed: ByteArray, bankKey: PrivateKey): ByteArray =
            cipher(Cipher.DECRYPT_MODE, bankKey).doFinal(sealed)

        private fun cipher(mode: Int, key: java.security.Key): Cipher =
            Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").apply {
                init(
                    mode,
                    key,
                    OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT),
                )
            }
    }
}
