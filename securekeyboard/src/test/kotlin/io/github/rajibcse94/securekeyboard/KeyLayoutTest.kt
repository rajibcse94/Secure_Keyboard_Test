package io.github.rajibcse94.securekeyboard

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyLayoutTest {
    private val random = SecureRandom()

    private fun characters(rows: List<List<Key>>) = rows.flatten().filterIsInstance<Key.Character>().map { it.char }

    @Test fun everyPinLayoutHasEachDigitOnce() = repeat(100) {
        assertEquals(('0'..'9').toList(), characters(KeyLayout.pin(KeyPlaces(random, shufflePassword = false))).sorted())
    }

    @Test fun everyPasswordCharacterAppearsOnce() = listOf(false, true).forEach { shuffled ->
        val places = KeyPlaces(random, shuffled)
        val small = characters(KeyLayout.password(places, upperCase = false, symbols = false))
        assertEquals((('0'..'9') + ('a'..'z') + ' ').sorted(), small.sorted())
        val capital = characters(KeyLayout.password(places, upperCase = true, symbols = false))
        assertEquals("a capital is where its small letter was", small.map { it.uppercaseChar() }, capital)
        val symbols = characters(KeyLayout.password(places, upperCase = false, symbols = true))
        assertEquals("@#$%&*-+=!?/:;'\"().,_~^[] 0123456789".toList().sorted(), symbols.sorted())
    }

    @Test fun lettersAreInTheirNormalPlacesUnlessShuffled() {
        assertEquals(listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), KeyPlaces(random, shufflePassword = false).letterRows)
        assertEquals(20, List(20) { KeyPlaces(random, shufflePassword = true).letterRows }.distinct().size)
    }
}
