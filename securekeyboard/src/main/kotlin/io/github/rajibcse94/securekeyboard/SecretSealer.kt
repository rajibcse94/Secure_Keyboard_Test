package io.github.rajibcse94.securekeyboard

import java.security.spec.MGF1ParameterSpec
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * Encrypts typed characters one at a time with the bank's public key, so only the bank can open them.
 *
 * The encryption is randomized, so the same digit looks different every time. The bank's one-time
 * nonce and the character's position are sealed in too, so old or reordered characters are refused.
 * docs/SEALED_FORMAT.md describes the result. The iPhone keyboard makes exactly the same format.
 */
internal class SecretSealer(private val bankKey: BankKey) {

    fun seal(char: Char, position: Int, nonce: ByteArray): ByteArray = sealByte(char.code.toByte(), position, nonce)

    /** Unused places are filled in, so the size does not show how long the PIN or password is. */
    fun sealEmpty(position: Int, nonce: ByteArray): ByteArray = sealByte(EMPTY, position, nonce)

    fun header(): ByteArray = byteArrayOf(FORMAT_VERSION) + bankKey.id

    private fun sealByte(value: Byte, position: Int, nonce: ByteArray): ByteArray {
        require(nonce.size == SecureKeyboardView.NONCE_BYTES) { "The bank's nonce must be ${SecureKeyboardView.NONCE_BYTES} bytes" }
        val plain = nonce + byteArrayOf(position.toByte(), value)
        try {
            return Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").run {
                init(
                    Cipher.ENCRYPT_MODE,
                    bankKey.publicKey,
                    OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT),
                )
                doFinal(plain)
            }
        } finally {
            plain.fill(0)
        }
    }

    companion object {
        const val FORMAT_VERSION: Byte = 1
        private const val EMPTY: Byte = 0
    }
}
