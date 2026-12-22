package io.github.rajibcse94.securekeyboard

import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.Locale

/**
 * The bank's public key, which locks what is typed. Only the bank has the private key that opens it.
 *
 * Ship this key inside the app. If it were downloaded, someone who can change the download could
 * swap in their own key and read every PIN.
 */
class BankKey(val publicKey: PublicKey) {
    /** Tells the bank which of its keys was used, so that keys can be replaced over time. */
    internal val id: ByteArray

    internal val blockBytes: Int

    init {
        require(publicKey is RSAPublicKey && publicKey.modulus.bitLength() in 2048..4096) {
            "The bank key must be an RSA key of 2048 to 4096 bits"
        }
        id = MessageDigest.getInstance("SHA-256").digest(publicKey.encoded).copyOf(ID_BYTES)
        blockBytes = (publicKey.modulus.bitLength() + 7) / 8
    }

    companion object {
        internal const val ID_BYTES = 8

        /** [pem] is a "BEGIN PUBLIC KEY" block, as written by `openssl pkey -pubout`. */
        fun fromPem(pem: String): BankKey {
            require("PRIVATE" !in pem.uppercase(Locale.ROOT)) { "Never put the bank's private key in an app" }
            val base64 = pem.lines().filterNot { it.startsWith("-----") }.joinToString("") { it.trim() }
            val der = android.util.Base64.decode(base64, android.util.Base64.DEFAULT)
            return BankKey(KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(der)))
        }
    }
}
