package com.example.securekeypad.security

/**
 * Holds a PIN or password while it is being typed.
 *
 * A String cannot be erased from memory, so the characters live in one byte array that is
 * overwritten as soon as they are encrypted. There is deliberately no way to read them back.
 */
class SecretBuffer(private val capacity: Int) {
    private val bytes = ByteArray(capacity)

    var length = 0
        private set

    fun append(char: Char): Boolean {
        require(char.code in 0x20..0x7E) { "Only printable ASCII is supported" }
        if (length == capacity) return false
        bytes[length++] = char.code.toByte()
        return true
    }

    fun deleteLast() {
        if (length > 0) bytes[--length] = 0
    }

    fun wipe() {
        bytes.fill(0)
        length = 0
    }

    /** Encrypts the contents for the bank and erases them, even if encryption fails. */
    fun sealAndWipe(sealer: SecretSealer, nonce: ByteArray): ByteArray {
        val secret = bytes.copyOf(length)
        try {
            return sealer.seal(secret, nonce)
        } finally {
            secret.fill(0)
            wipe()
        }
    }

    override fun toString() = "SecretBuffer(hidden)"
}
