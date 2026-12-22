package com.example.securekeypad.bank

import com.example.securekeypad.security.DeviceKey
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class AttackResult(val attack: String, val decision: Decision)

/**
 * Runs real attacks against a separate copy of the demo bank. In each one the hacker already knows
 * the correct PIN. Software keys stand in for the owner's phone and the hacker's phone.
 */
object AttackSimulator {
    private val payment = Payment("Demo Electricity", "0000-1111", 25_00)

    fun run(): List<AttackResult> {
        val ownerPhone = newPhone()
        val hackerPhone = newPhone()
        val bank = DemoBank().apply { registerDevice(ownerPhone.public) }

        val fromOtherPhone = bank.startPayment(payment).let { request ->
            val pin = sealPin(bank, request)
            bank.approve(request.id, pin, sign(hackerPhone, request, pin))
        }

        val changedRecipient = run {
            val altered = bank.startPayment(Payment("Hacker", "6666-6666", 9_000_00))
            val shownToOwner = PaymentRequest(altered.id, altered.nonce, payment)
            val pin = sealPin(bank, altered)
            bank.approve(altered.id, pin, sign(ownerPhone, shownToOwner, pin))
        }

        val replayed = bank.startPayment(payment).let { request ->
            val pin = sealPin(bank, request)
            val signature = sign(ownerPhone, request, pin)
            check(bank.approve(request.id, pin, signature) == Decision.APPROVED)
            bank.approve(request.id, pin, signature)
        }

        return listOf(
            AttackResult("Uses your correct PIN on another phone", fromOtherPhone),
            AttackResult("Changes the amount and recipient after you approve", changedRecipient),
            AttackResult("Sends your approved payment a second time", replayed),
        )
    }

    private fun newPhone(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun sealPin(bank: DemoBank, request: PaymentRequest) =
        bank.sealer.seal(DemoBank.DEMO_PIN.toByteArray(), request.nonce)

    private fun sign(phone: KeyPair, request: PaymentRequest, sealedPin: ByteArray): ByteArray =
        Signature.getInstance(DeviceKey.ALGORITHM).run {
            initSign(phone.private)
            update(DemoBank.approvalMessage(request, sealedPin))
            sign()
        }
}
