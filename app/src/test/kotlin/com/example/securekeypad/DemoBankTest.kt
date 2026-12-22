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

    /** The digits of [pin] the bank asks for now. */
    private fun asked(pin: String) = bank.pinPositions.map { pin[it - 1] }.joinToString("")

    /** A null [pin] approves without one. */
    private fun pay(pin: String?, signer: KeyPair = phone, delay: Long = 0): Decision {
        val request = bank.startPayment(Payment("Demo Friend", "0000-3333", 100))
        val sealed = pin?.let { typed(asked(it), request.nonce).take() }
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

    private fun send(dollars: Long, pin: String? = DemoBank.DEMO_PIN, account: String = "0000-3333"): Decision {
        val request = bank.startPayment(Payment("Demo Friend", account, dollars * 100))
        val sealed = pin?.let { typed(asked(it), request.nonce).take() }
        return bank.approve(request.id, sealed, sign(phone, DemoBank.approvalMessage(request, sealed)))
    }

    /** Makes the recipient a known one. */
    private fun payOnceAndWaitADay() {
        assertEquals(Decision.APPROVED, send(1))
        time += DemoBank.DAY_MS
    }

    @Test fun largePaymentToANewRecipientIsHeldThenSent() {
        assertEquals(Decision.HELD, send(301))
        assertEquals(12_199_00L, bank.balanceCents)
        time += DemoBank.DAY_MS - 1
        assertEquals(1, bank.heldPayments.size)
        time += 1
        assertEquals(0, bank.heldPayments.size)
        assertEquals(12_199_00L, bank.balanceCents)
        assertEquals("Payment sent: Demo Friend", bank.alerts.first())
        assertFalse(bank.cancelHeld("already sent"))
    }

    @Test fun smallPaymentsToANewRecipientAddUp() {
        repeat(3) { assertEquals(Decision.APPROVED, send(100)) }
        assertEquals(Decision.HELD, send(1))
        assertEquals("another new recipient shares the limit", Decision.HELD, send(1, account = "0000-2222"))
    }

    @Test fun knownRecipientIsPaidAtOnceUpToTheDailyLimit() {
        payOnceAndWaitADay()
        assertEquals(Decision.APPROVED, send(5_000))
        assertEquals(Decision.OVER_DAILY_LIMIT, send(1))
        time += DemoBank.DAY_MS
        assertEquals(Decision.APPROVED, send(5_000))
        time += DemoBank.DAY_MS
        assertEquals(Decision.NOT_ENOUGH_MONEY, send(5_000))
    }

    @Test fun largePaymentWithoutAPinIsHeldEvenForAKnownRecipient() {
        payOnceAndWaitADay()
        assertEquals(Decision.APPROVED, send(300, pin = null))
        assertEquals(Decision.HELD, send(1, pin = null))
        assertEquals(Decision.APPROVED, send(1_000))
    }

    @Test fun everyPaymentIsHeldForADayAfterThePhoneIsReplaced() {
        payOnceAndWaitADay()
        bank.registerDevice(phone.public)
        assertEquals("registering the same phone changes nothing", Decision.APPROVED, send(1))
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        bank.registerDevice(other.public)
        assertEquals(Decision.UNKNOWN_DEVICE, pay(DemoBank.DEMO_PIN))
        assertEquals(Decision.HELD, pay(DemoBank.DEMO_PIN, signer = other))
        time += DemoBank.DAY_MS
        assertEquals(Decision.APPROVED, pay(DemoBank.DEMO_PIN, signer = other))
    }

    @Test fun cancellingAHeldPaymentReturnsTheMoneyOnce() {
        assertEquals(Decision.HELD, send(4_000))
        val id = bank.heldPayments.single().id
        assertTrue(bank.cancelHeld(id))
        assertFalse(bank.cancelHeld(id))
        assertEquals(12_500_00L, bank.balanceCents)
        time += DemoBank.DAY_MS
        assertEquals(12_500_00L, bank.balanceCents)
    }

    @Test fun freezingStopsEverythingAndCancelsHeldPayments() {
        send(4_000)
        val request = bank.startPayment(Payment("Demo Friend", "0000-3333", 100))
        bank.freeze()
        assertEquals(12_500_00L, bank.balanceCents)
        assertEquals(Decision.FROZEN, bank.approve(request.id, null, ByteArray(0)))
        assertEquals(Decision.FROZEN, send(1))
        assertFalse(bank.login(typed(DemoBank.DEMO_PASSWORD, bank.startLogin()).take()))
        assertFalse(bank.registerLoginKey(phone.public))
    }

    @Test fun passwordLocksAfterTooManyWrongTries() {
        repeat(DemoBank.MAX_WRONG_PASSWORDS - 1) { bank.login(typed("wrong", bank.startLogin()).take()) }
        assertTrue(bank.login(typed(DemoBank.DEMO_PASSWORD, bank.startLogin()).take()))
        repeat(DemoBank.MAX_WRONG_PASSWORDS) { bank.login(typed("wrong", bank.startLogin()).take()) }
        assertFalse(bank.login(typed(DemoBank.DEMO_PASSWORD, bank.startLogin()).take()))
    }

    @Test fun loginKeyCannotBeReplaced() {
        assertTrue(bank.registerLoginKey(phone.public))
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        assertFalse(bank.registerLoginKey(other.public))
        assertFalse(bank.loginWithPhone(sign(other, DemoBank.loginMessage(bank.startLogin()))))
    }

    private fun payTyping(digits: String): Decision {
        val request = bank.startPayment(Payment("Demo Friend", "0000-3333", 100))
        val sealed = typed(digits, request.nonce).take()
        return bank.approve(request.id, sealed, sign(phone, DemoBank.approvalMessage(request, sealed)))
    }

    @Test fun bankAsksForThreeDifferentDigitsAndEveryDigitGetsItsTurn() {
        val used = mutableSetOf<Int>()
        repeat(60) {
            val positions = bank.pinPositions
            assertEquals(3, positions.distinct().size)
            assertEquals(positions.sorted(), positions)
            used += positions
            assertEquals(Decision.APPROVED, pay(DemoBank.DEMO_PIN))
            assertFalse("never the same digits twice in a row", positions == bank.pinPositions)
            time += DemoBank.DAY_MS
        }
        assertEquals((1..6).toSet(), used)
    }

    @Test fun digitsAskedForStayTheSameUntilTheyAreRight() {
        val positions = bank.pinPositions
        repeat(30) { bank.startPayment(Payment("Demo Friend", "0000-3333", 100)) }
        assertEquals(positions, bank.pinPositions)
        assertEquals(Decision.WRONG_PIN, pay("000000"))
        assertEquals(positions, bank.pinPositions)
        assertEquals(Decision.APPROVED, pay(null))
        assertEquals("paying without a PIN does not change them", positions, bank.pinPositions)
    }

    @Test fun digitsSeenOnceDoNotWorkForTheNextPayment() {
        val seen = asked(DemoBank.DEMO_PIN)
        assertEquals(Decision.APPROVED, payTyping(seen))
        assertEquals(Decision.WRONG_PIN, payTyping(seen))
    }

    @Test fun wholePinOrTooFewDigitsAreRefused() {
        assertEquals(Decision.WRONG_PIN, payTyping(DemoBank.DEMO_PIN))
        assertEquals(Decision.WRONG_PIN, payTyping(asked(DemoBank.DEMO_PIN).dropLast(1)))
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
        assertEquals(13, results.size)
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
