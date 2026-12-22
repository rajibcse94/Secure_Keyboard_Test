package com.example.securekeypad

import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.security.keystore.KeyGenParameterSpec
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyPairGeneratorSpi
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Security
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import java.util.concurrent.Executor
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * Stands in for the secure hardware, which does not exist on a computer. The keys are ordinary
 * software keys, so these tests check the app's steps, not the phone's own protection.
 */
object FakeKeyStore {
    val keys = mutableMapOf<String, KeyPair>()

    /** What the app asked of the secure hardware for each key. */
    val specs = mutableMapOf<String, KeyGenParameterSpec>()

    fun install() {
        keys.clear()
        specs.clear()
        Security.removeProvider(NAME)
        Security.addProvider(FakeProvider())
    }

    const val NAME = "AndroidKeyStore"

    @Suppress("DEPRECATION")
    class FakeProvider : Provider(NAME, 1.0, "Test only") {
        init {
            put("KeyStore.$NAME", Store::class.java.name)
            put("KeyPairGenerator.EC", Generator::class.java.name)
        }
    }

    class Generator : KeyPairGeneratorSpi() {
        private lateinit var alias: String

        override fun initialize(keysize: Int, random: SecureRandom?) = throw UnsupportedOperationException()

        override fun initialize(params: AlgorithmParameterSpec, random: SecureRandom?) {
            specs[(params as KeyGenParameterSpec).keystoreAlias] = params
            alias = params.keystoreAlias
        }

        override fun generateKeyPair(): KeyPair {
            val provider = Security.getProviders("KeyPairGenerator.EC").first { it.name != NAME }
            return KeyPairGenerator.getInstance("EC", provider).apply { initialize(256) }.generateKeyPair()
                .also { keys[alias] = it }
        }
    }

    private class FakeCertificate(private val key: PublicKey) : Certificate("fake") {
        override fun getPublicKey() = key
        override fun getEncoded() = ByteArray(0)
        override fun verify(key: PublicKey?) = Unit
        override fun verify(key: PublicKey?, sigProvider: String?) = Unit
        override fun toString() = "FakeCertificate"
    }

    class Store : KeyStoreSpi() {
        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
        override fun engineGetKey(alias: String, password: CharArray?): Key? = keys[alias]?.private
        override fun engineGetCertificate(alias: String): Certificate? = keys[alias]?.let { FakeCertificate(it.public) }
        override fun engineDeleteEntry(alias: String) { keys.remove(alias) }
        override fun engineContainsAlias(alias: String) = alias in keys
        override fun engineIsKeyEntry(alias: String) = alias in keys
        override fun engineSize() = keys.size
        override fun engineAliases() = Collections.enumeration(keys.keys)
        override fun engineGetCertificateChain(alias: String) = null
        override fun engineGetCreationDate(alias: String) = Date()
        override fun engineIsCertificateEntry(alias: String) = false
        override fun engineGetCertificateAlias(cert: Certificate?) = null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) = Unit
        override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) = Unit
        override fun engineSetCertificateEntry(alias: String, cert: Certificate) = Unit
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
    }
}

/** Answers the fingerprint prompt straight away, or refuses it. */
@Implements(BiometricPrompt::class)
class FakeBiometricPrompt {
    @Implementation
    fun authenticate(
        crypto: BiometricPrompt.CryptoObject,
        cancel: CancellationSignal,
        executor: Executor,
        callback: BiometricPrompt.AuthenticationCallback,
    ) {
        timesShown++
        if (waits) return
        if (!fingerMatches) return callback.onAuthenticationError(BiometricPrompt.BIOMETRIC_ERROR_LOCKOUT, "Too many tries.")
        val result = BiometricPrompt.AuthenticationResult::class.java
            .getDeclaredConstructor(BiometricPrompt.CryptoObject::class.java, Int::class.java)
            .apply { isAccessible = true }
            .newInstance(crypto, BiometricPrompt.AUTHENTICATION_RESULT_TYPE_BIOMETRIC)
        callback.onAuthenticationSucceeded(result)
    }

    companion object {
        var fingerMatches = true
        var timesShown = 0

        /** Leaves the prompt open, as if nobody has touched the sensor yet. */
        var waits = false
    }
}

@Implements(BiometricManager::class)
class FakeBiometricManager {
    @Implementation
    fun canAuthenticate(authenticators: Int): Int =
        if (fingerprintAdded) BiometricManager.BIOMETRIC_SUCCESS else BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED

    companion object {
        var fingerprintAdded = true
    }
}
