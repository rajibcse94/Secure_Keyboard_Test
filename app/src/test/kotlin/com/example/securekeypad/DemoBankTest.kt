package com.example.securekeypad

import com.example.securekeypad.bank.Answer
import com.example.securekeypad.bank.DemoBank
import java.security.KeyPairGenerator
import org.junit.Assert.assertEquals
import org.junit.Test

class DemoBankTest {
    @Test fun nothingIsAcceptedFromAnotherPhone() {
        val bank = DemoBank()
        bank.registerPhone(KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair().public)
        bank.newNonce()
        assertEquals(Answer.NOT_YOUR_PHONE, bank.checkPin(ByteArray(9), signature = null))
        assertEquals(Answer.NOT_YOUR_PHONE, bank.checkPin(ByteArray(9), signature = ByteArray(70)))
    }

    @Test fun nonsenseIsRefused() {
        val bank = DemoBank()
        assertEquals("no number was given out", Answer.WRONG, bank.checkPassword(ByteArray(9)))
        bank.newNonce()
        assertEquals(Answer.WRONG, bank.checkPassword(ByteArray(9)))
    }
}
