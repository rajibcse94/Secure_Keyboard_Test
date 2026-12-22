package io.github.rajibcse94.securekeyboard

import java.util.Random

internal sealed interface Key {
    data class Character(val char: Char) : Key
    data object Delete : Key
    data object Done : Key
    data object Shift : Key
    data object Symbols : Key
}

/** Which key goes where. Digits, letters and symbols are all shuffled. */
internal object KeyLayout {
    fun pin(random: Random): List<List<Key>> {
        val digits = shuffledDigits(random)
        return digits.take(9).chunked(3) + listOf(listOf(Key.Delete, digits[9], Key.Done))
    }

    fun password(places: PasswordPlaces, upperCase: Boolean, symbols: Boolean): List<List<Key>> {
        val rows = when {
            symbols -> places.symbolRows
            upperCase -> places.letterRows.map { it.uppercase() }
            else -> places.letterRows
        }.map(::keys)
        return listOf(keys(places.digits), rows[0], rows[1], listOf(Key.Shift) + rows[2] + Key.Delete) +
            listOf(listOf(Key.Symbols, Key.Character(' '), Key.Done))
    }

    fun shuffledDigits(random: Random): List<Key> = keys(shuffle("0123456789", random))

    private fun keys(characters: String) = characters.map { Key.Character(it) }
}

/**
 * Where each character sits on the password keyboard. One set of places is normally kept for
 * a whole password, so a key can be found again after switching between small, capital and symbol keys.
 */
internal class PasswordPlaces(random: Random) {
    val digits = shuffle("0123456789", random)
    val letterRows = rows(shuffle("abcdefghijklmnopqrstuvwxyz", random), 10, 9)
    val symbolRows = rows(shuffle("@#$%&*-+=!?/:;'\"().,_~^[]", random), 9, 9)

    private fun rows(characters: String, first: Int, second: Int) = listOf(
        characters.take(first),
        characters.substring(first, first + second),
        characters.drop(first + second),
    )
}

private fun shuffle(characters: String, random: Random) = characters.toList().shuffled(random).joinToString("")
