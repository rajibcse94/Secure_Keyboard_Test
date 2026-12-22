package com.example.securekeypad

import com.example.securekeypad.ui.Key
import com.example.securekeypad.ui.KeyLayout
import com.example.securekeypad.ui.PasswordPlaces
import com.example.securekeypad.ui.parseCents
import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyLayoutTest {
    private fun digits(rows: List<List<Key>>) =
        rows.flatten().filterIsInstance<Key.Character>().map { it.char }

    @Test fun everyPinLayoutHasEachDigitOnce() = repeat(100) {
        assertEquals(('0'..'9').toList(), digits(KeyLayout.pin(SecureRandom())).sorted())
    }

    @Test fun pinDigitsMove() {
        val layouts = List(20) { digits(KeyLayout.pin(SecureRandom())) }
        assertTrue(layouts.distinct().size > 15)
    }

    @Test fun demoPasswordCanBeTyped() {
        val places = PasswordPlaces(SecureRandom())
        val reachable = listOf(false to false, true to false, false to true)
            .flatMap { (upper, symbols) -> digits(KeyLayout.password(places, upper, symbols)) }
        assertTrue(reachable.containsAll("Demo@123".toList()))
    }

    @Test fun everyPasswordCharacterAppearsOnce() {
        val places = PasswordPlaces(SecureRandom())
        val small = digits(KeyLayout.password(places, upperCase = false, symbols = false))
        assertEquals((('0'..'9') + ('a'..'z') + ' ').sorted(), small.sorted())
        val symbols = digits(KeyLayout.password(places, upperCase = false, symbols = true))
        assertEquals("@#$%&*-+=!?/:;'\"().,_~^[] 0123456789".toList().sorted(), symbols.sorted())
    }

    @Test fun lettersMoveForEachPasswordButNotWhenSwitchingToCapitals() {
        val layouts = List(20) { PasswordPlaces(SecureRandom()) }
        assertEquals(20, layouts.map { it.letterRows }.distinct().size)
        val small = digits(KeyLayout.password(layouts[0], upperCase = false, symbols = false))
        val capital = digits(KeyLayout.password(layouts[0], upperCase = true, symbols = false))
        assertEquals(small.map { it.uppercaseChar() }, capital)
    }

    @Test fun amountsAreParsedExactly() {
        assertEquals(25_000L, parseCents("250.00"))
        assertEquals(1L, parseCents("0.01"))
        listOf("", ".", "0", "-1", "1.001", "10000.01").forEach { assertNull(parseCents(it)) }
    }
}
