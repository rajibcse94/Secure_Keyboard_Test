package com.example.securekeypad.security

import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.interfaces.RSAPrivateKey
import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Encrypts typed characters one at a time with the bank's public key, so only the bank can open them.
 *
 * The encryption is randomized, so the same digit looks different every time. The bank's one-time
 * nonce and the character's position are sealed in too, so old or reordered characters are refused.
 */
class SecretSealer(private val bankKey: PublicKey) {

    fun seal(char: Char, position: Int, nonce: ByteArray): ByteArray {
        require(nonce.size == NONCE_BYTES)
        val plain = nonce + byteArrayOf(position.toByte(), char.code.toByte())
        try {
            return cipher(Cipher.ENCRYPT_MODE, bankKey).doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    companion object {
        const val NONCE_BYTES = 16
        const val MAX_CHARACTERS = 32

        /** Bank side. Throws unless every character is genuine, in order and sealed with [nonce]. */
        fun open(sealed: ByteArray, bankKey: PrivateKey, nonce: ByteArray): ByteArray {
            val blockBytes = ((bankKey as RSAPrivateKey).modulus.bitLength() + 7) / 8
            val count = sealed.size / blockBytes
            if (count !in 1..MAX_CHARACTERS || sealed.size % blockBytes != 0) {
                throw GeneralSecurityException("Unexpected length")
            }
            val secret = ByteArray(count)
            var complete = false
            try {
                for (position in 0 until count) {
                    val plain = cipher(Cipher.DECRYPT_MODE, bankKey)
                        .doFinal(sealed, position * blockBytes, blockBytes)
                    val expectedStart = nonce + position.toByte()
                    val genuine = plain.size == expectedStart.size + 1 &&
                        MessageDigest.isEqual(plain.copyOf(expectedStart.size), expectedStart)
                    if (genuine) secret[position] = plain.last()
                    plain.fill(0)
                    if (!genuine) throw GeneralSecurityException("Wrong nonce or position")
                }
                complete = true
                return secret
            } finally {
                if (!complete) secret.fill(0)
            }
        }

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
