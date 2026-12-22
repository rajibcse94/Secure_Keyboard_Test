package com.example.securekeypad

import com.example.securekeypad.bank.AttackSimulator
import com.example.securekeypad.bank.Decision
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.bank.Payment
import com.example.securekeypad.security.SecretBuffer
import com.example.securekeypad.security.SecretSealer
import java.security.GeneralSecurityException
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBankTest {
    private var time = 0L
    private val phone = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    private val bank = DemoBank { time }.apply { registerDevice(phone.public) }

    private fun typed(text: String, nonce: ByteArray) =
        SecretBuffer(32, bank.sealer) { nonce }.apply { text.forEach(::append) }

    private fun sign(signer: KeyPair, message: ByteArray) = Signature.getInstance("SHA256withECDSA").run {
        initSign(signer.private)
        update(message)
        sign()
    }

    /** A null [pin] approves without one. */
    private fun pay(pin: String?, signer: KeyPair = phone, delay: Long = 0): Decision {
        val request = bank.startPayment(Payment("Demo Friend", "0000-3333", 100))
        val sealed = pin?.let { typed(it, request.nonce).take() }
        val signature = sign(signer, DemoBank.approvalMessage(request, sealed))
        time += delay
        return bank.approve(request.id, sealed, signature)
    }

    @Test fun correctPinFromRegisteredPhoneIsApproved() = assertEquals(Decision.APPROVED, pay(DemoBank.DEMO_PIN))

    @Test fun wrongPinsLockTheAccount() {
        assertEquals(Decision.WRONG_PIN, pay("000000"))
        assertEquals(Decision.WRONG_PIN, pay("000000"))
        assertEquals(Decision.LOCKED, pay("000000"))
        assertEquals(Decision.LOCKED, pay(DemoBank.DEMO_PIN))
    }

    @Test fun anotherPhoneIsRejectedAndCannotUseUpPinAttempts() {
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        repeat(5) { assertEquals(Decision.UNKNOWN_DEVICE, pay("000000", signer = other)) }
        assertEquals(Decision.APPROVED, pay(DemoBank.DEMO_PIN))
    }

    @Test fun oldRequestExpires() =
        assertEquals(Decision.EXPIRED_OR_USED, pay(DemoBank.DEMO_PIN, delay = DemoBank.REQUEST_LIFETIME_MS + 1))

    @Test fun registeredPhoneCanPayWithoutAPin() {
        assertEquals(Decision.APPROVED, pay(null))
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        assertEquals(Decision.UNKNOWN_DEVICE, pay(null, signer = other))
        assertEquals(Decision.EXPIRED_OR_USED, pay(null, delay = DemoBank.REQUEST_LIFETIME_MS + 1))
    }

    @Test fun lockedPinAlsoStopsPaymentsWithoutAPin() {
        repeat(DemoBank.MAX_WRONG_PINS) { pay("000000") }
        assertEquals(Decision.LOCKED, pay(null))
    }

    @Test fun approvalGivenWithAPinCannotBeUsedWithoutIt() {
        val request = bank.startPayment(Payment("Demo Friend", "0000-3333", 100))
        val sealed = typed("000000", request.nonce).take()
        val signature = sign(phone, DemoBank.approvalMessage(request, sealed))
        assertEquals(Decision.UNKNOWN_DEVICE, bank.approve(request.id, null, signature))
    }

    @Test fun simulatedAttacksAreAllBlocked() {
        val results = AttackSimulator.run()
        assertEquals(6, results.size)
        results.forEach { assertNotNull(it.attack, it.blockedBecause) }
    }

    @Test fun loginNeedsTheRightPasswordAndAFreshNonce() {
        val sealed = typed(DemoBank.DEMO_PASSWORD, bank.startLogin()).take()
        assertTrue(bank.login(sealed))
        assertFalse(bank.login(sealed))
        bank.startLogin()
        assertFalse(bank.login(sealed))
        assertFalse(bank.login(typed("wrong", bank.startLogin()).take()))
        assertFalse(bank.login(typed("", bank.startLogin()).take()))
        assertFalse(bank.login(typed("x".repeat(32), bank.startLogin()).take() + ByteArray(256)))
    }

    @Test fun phoneLoginNeedsTheRegisteredKeyAndAFreshNonce() {
        val login = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        assertFalse(bank.loginWithPhone(sign(login, DemoBank.loginMessage(bank.startLogin()))))
        bank.registerLoginKey(login.public)
        val signature = sign(login, DemoBank.loginMessage(bank.startLogin()))
        assertTrue(bank.loginWithPhone(signature))
        assertFalse(bank.loginWithPhone(signature))
        bank.startLogin()
        assertFalse(bank.loginWithPhone(signature))
        assertFalse(bank.loginWithPhone(sign(phone, DemoBank.loginMessage(bank.startLogin()))))
    }

    @Test fun correctPasswordIsRefusedAfterPhoneLoginIsSetUp() {
        bank.registerLoginKey(phone.public)
        assertFalse(bank.login(typed(DemoBank.DEMO_PASSWORD, bank.startLogin()).take()))
    }

    @Test fun eachCharacterIsEncryptedSeparatelyAndNeverLooksTheSameTwice() {
        val buffer = typed("4444", bank.startLogin())
        assertFalse(buffer.toString().contains("4"))
        val blocks = buffer.take().toList().chunked(256)
        assertEquals(4, blocks.distinct().size)
        assertEquals(0, buffer.length)
    }

    @Test fun deletingRemovesOnlyTheLastCharacter() {
        val buffer = typed(DemoBank.DEMO_PASSWORD + "x", bank.startLogin())
        buffer.deleteLast()
        assertTrue(bank.login(buffer.take()))
    }

    @Test fun reorderedCharactersAreRefused() {
        val nonce = bank.startLogin()
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val own = SecretBuffer(2, SecretSealer(keys.public)) { nonce }.apply { append('a'); append('b') }.take()
        assertEquals("ab", String(SecretSealer.open(own, keys.private, nonce)))
        assertThrows(GeneralSecurityException::class.java) {
            SecretSealer.open(own.copyOfRange(256, 512) + own.copyOf(256), keys.private, nonce)
        }
    }

    @Test fun wipingAsksForANewNonce() {
        var asked = 0
        val buffer = SecretBuffer(6, bank.sealer) { asked++; ByteArray(SecretSealer.NONCE_BYTES) }
        buffer.append('1')
        buffer.append('2')
        assertEquals(1, asked)
        buffer.wipe()
        buffer.append('1')
        assertEquals(2, asked)
    }
}
