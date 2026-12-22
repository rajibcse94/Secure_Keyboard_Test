package com.example.securekeypad.security

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * A key that proves something came from this phone.
 *
 * It is created in the phone's secure hardware and cannot be copied out. Every single use needs a
 * fresh fingerprint or face check. The screen lock PIN is not accepted, because someone who has
 * taken over the phone may know it.
 */
class DeviceKey(private val context: Context) {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** Throws if no fingerprint or face is enrolled. */
    fun getOrCreatePublicKey(): PublicKey {
        if (!store.containsAlias(ALIAS)) create()
        return store.getCertificate(ALIAS).publicKey
    }

    private fun create() {
        val hasStrongBox = context.packageManager.hasSystemFeature(PackageManager.FEATURE_STRONGBOX_KEYSTORE)
        if (hasStrongBox) {
            try {
                return generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                // Fall through to the phone's standard secure hardware.
            }
        }
        generate(strongBox = false)
    }

    /**
     * A signature that stays locked until BiometricPrompt approves it.
     * Throws KeyPermanentlyInvalidatedException if fingerprints or faces were changed.
     */
    fun lockedSignature(): Signature = Signature.getInstance(ALGORITHM).apply { initSign(privateKey()) }

    fun delete() = store.deleteEntry(ALIAS)

    private fun privateKey() = store.getKey(ALIAS, null) as PrivateKey

    private fun generate(strongBox: Boolean) {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .setInvalidatedByBiometricEnrollment(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            .apply { initialize(spec) }
            .generateKeyPair()
    }

    companion object {
        const val ALGORITHM = "SHA256withECDSA"
        private const val ALIAS = "pin-approval"
    }
}
