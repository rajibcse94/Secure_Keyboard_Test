package com.example.securekeypad.ui

import java.util.Random

sealed interface Key {
    data class Character(val char: Char) : Key
    data object Delete : Key
    data object Done : Key
    data object Shift : Key
    data object Symbols : Key
}

/** Which key goes where. Digits are shuffled, letters keep their usual places so people can type. */
object KeyLayout {
    fun pin(random: Random): List<List<Key>> {
        val digits = shuffledDigits(random)
        return digits.take(9).chunked(3) + listOf(listOf(Key.Delete, digits[9], Key.Done))
    }

    fun password(digits: List<Key>, upperCase: Boolean, symbols: Boolean): List<List<Key>> {
        val rows = if (symbols) {
            listOf("@#$%&*-+=", "!?/:;'\"()", ".,_~^[]")
        } else {
            listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { if (upperCase) it.uppercase() else it }
        }
        val letters = rows.map { row -> row.map { Key.Character(it) } }
        return listOf(digits, letters[0], letters[1], listOf(Key.Shift) + letters[2] + Key.Delete) +
            listOf(listOf(Key.Symbols, Key.Character(' '), Key.Done))
    }

    fun shuffledDigits(random: Random): List<Key> = ('0'..'9').map { Key.Character(it) }.shuffled(random)
}
