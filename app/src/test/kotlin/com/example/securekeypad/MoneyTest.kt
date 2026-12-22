package com.example.securekeypad

import com.example.securekeypad.ui.parseCents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test fun amountsAreParsedExactly() {
        assertEquals(25_000L, parseCents("250.00"))
        assertEquals(1L, parseCents("0.01"))
        listOf("", ".", "0", "-1", "1.001", "10000.01").forEach { assertNull(parseCents(it)) }
    }
}
