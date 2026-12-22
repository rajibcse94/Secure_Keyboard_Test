package com.example.securekeypad.security

import java.io.ByteArrayOutputStream

/**
 * Holds a PIN or password while it is being typed.
 *
 * Each character is encrypted for the bank the moment it arrives, and only the encrypted form is
 * kept. The app has no key that opens it, so not even this class can read back what was typed.
 *
 * [newNonce] is asked for the bank's one-time number when typing starts, and again after a wipe.
 */
class SecretBuffer(
    private val capacity: Int,
    private val sealer: SecretSealer,
    private val newNonce: () -> ByteArray,
) {
    private val sealedCharacters = ArrayList<ByteArray>(capacity)
    private var nonce: ByteArray? = null

    val length get() = sealedCharacters.size

    fun append(char: Char): Boolean {
        require(char.code in 0x20..0x7E) { "Only printable ASCII is supported" }
        if (length == capacity) return false
        val currentNonce = nonce ?: newNonce().also { nonce = it }
        sealedCharacters += sealer.seal(char, position = length, currentNonce)
        return true
    }

    fun deleteLast() {
        sealedCharacters.removeLastOrNull()
    }

    fun wipe() {
        sealedCharacters.clear()
        nonce = null
    }

    /** The encrypted characters in order. The buffer is empty afterwards. */
    fun take(): ByteArray {
        val out = ByteArrayOutputStream()
        sealedCharacters.forEach(out::write)
        wipe()
        return out.toByteArray()
    }

    override fun toString() = "SecretBuffer(hidden)"
}
