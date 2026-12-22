package com.example.securekeypad

import com.example.securekeypad.bank.AttackSimulator
import com.example.securekeypad.bank.Decision
import com.example.securekeypad.bank.DemoBank
import com.example.securekeypad.bank.Payment
import com.example.securekeypad.security.SecretBuffer
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoBankTest {
    private var time = 0L
    private val phone = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
    private val bank = DemoBank { time }.apply { registerDevice(phone.public) }

    private fun typed(text: String) = SecretBuffer(32).apply { text.forEach(::append) }

    private fun pay(pin: String, signer: KeyPair = phone, delay: Long = 0): Decision {
        val request = bank.startPayment(Payment("Demo Friend", "0000-3333", 100))
        val sealed = typed(pin).sealAndWipe(bank.sealer, request.nonce)
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(signer.private)
            update(DemoBank.approvalMessage(request, sealed))
            sign()
        }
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

    @Test fun simulatedAttacksAreAllBlocked() = assertEquals(
        listOf(Decision.UNKNOWN_DEVICE, Decision.UNKNOWN_DEVICE, Decision.EXPIRED_OR_USED),
        AttackSimulator.run().map { it.decision },
    )

    @Test fun loginNeedsTheRightPasswordAndAFreshNonce() {
        val nonce = bank.startLogin()
        val sealed = typed(DemoBank.DEMO_PASSWORD).sealAndWipe(bank.sealer, nonce)
        assertTrue(bank.login(sealed))
        assertFalse(bank.login(sealed))
        bank.startLogin()
        assertFalse(bank.login(sealed))
        assertFalse(bank.login(typed("wrong").sealAndWipe(bank.sealer, bank.startLogin())))
        assertFalse(bank.login(typed("").sealAndWipe(bank.sealer, bank.startLogin())))
    }

    @Test fun bufferIsEmptyAfterSealingAndNeverPrintsItsContents() {
        val buffer = typed("482615")
        assertFalse(buffer.toString().contains("4"))
        buffer.sealAndWipe(bank.sealer, bank.startLogin())
        assertEquals(0, buffer.length)
    }
}
