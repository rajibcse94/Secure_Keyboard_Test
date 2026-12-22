package io.github.rajibcse94.securekeyboard

import java.io.ByteArrayOutputStream

/**
 * Holds a PIN or password while it is being typed. [SecureKeyboardView] uses it for you. It is public
 * so that tests of the bank's side can make the same thing the keyboard makes.
 *
 * Each character is encrypted for the bank the moment it arrives, and only the encrypted form is
 * kept. The app has no key that opens it, so not even this class can read back what was typed.
 *
 * [newNonce] is asked for the bank's one-time number when typing starts, and again after a wipe.
 */
class SecretBuffer(
    private val capacity: Int,
    bankKey: BankKey,
    private val newNonce: () -> ByteArray,
) {
    init {
        require(capacity in 1..SecureKeyboardView.MAX_CHARACTERS)
    }

    private val sealer = SecretSealer(bankKey)
    private val sealedCharacters = ArrayList<ByteArray>(capacity)
    private var nonce: ByteArray? = null

    val length get() = sealedCharacters.size

    fun append(char: Char): Boolean {
        require(char.code in 0x20..0x7E) { "Only printable ASCII is supported" }
        if (length == capacity) return false
        val currentNonce = nonce ?: newNonce().copyOf().also { nonce = it }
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

    /** The encrypted characters in order, always the same size. The buffer is empty afterwards. */
    fun take(): ByteArray {
        check(length > 0) { "Nothing was typed" }
        val currentNonce = checkNotNull(nonce)
        val out = ByteArrayOutputStream()
        out.write(sealer.header())
        sealedCharacters.forEach(out::write)
        for (position in length until capacity) out.write(sealer.sealEmpty(position, currentNonce))
        wipe()
        return out.toByteArray()
    }

    override fun toString() = "SecretBuffer(hidden)"
}
