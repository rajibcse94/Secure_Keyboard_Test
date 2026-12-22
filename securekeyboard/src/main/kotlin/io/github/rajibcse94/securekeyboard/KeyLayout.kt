package io.github.rajibcse94.securekeyboard

import java.util.Random

internal sealed interface Key {
    data class Character(val char: Char) : Key
    data object Delete : Key
    data object Done : Key
    data object Shift : Key
    data object Symbols : Key
}

/** Which key goes where. */
internal object KeyLayout {
    fun pin(places: KeyPlaces): List<List<Key>> {
        val digits = keys(places.pinDigits)
        return digits.take(9).chunked(3) + listOf(listOf(Key.Delete, digits[9], Key.Done))
    }

    fun password(places: KeyPlaces, upperCase: Boolean, symbols: Boolean): List<List<Key>> {
        val rows = when {
            symbols -> places.symbolRows
            upperCase -> places.letterRows.map { it.uppercase() }
            else -> places.letterRows
        }.map(::keys)
        return listOf(keys(places.passwordDigits), rows[0], rows[1], listOf(Key.Shift) + rows[2] + Key.Delete) +
            listOf(listOf(Key.Symbols, Key.Character(' '), Key.Done))
    }

    private fun keys(characters: String) = characters.map { Key.Character(it) }
}

/**
 * Where each character sits. One set of places is kept until the next change, so a key can be found again
 * after switching between small, capital and symbol keys.
 *
 * PIN digits are always shuffled. Finding one of ten keys is quick, but finding one of 26 letters is slow,
 * so letters keep their normal places unless [shufflePassword] is true.
 */
internal class KeyPlaces(random: Random, shufflePassword: Boolean) {
    private val order: (String) -> String =
        if (shufflePassword) { characters -> shuffle(characters, random) } else { characters -> characters }

    val pinDigits = shuffle("0123456789", random)
    val passwordDigits = order("1234567890")
    val letterRows = rows(order("qwertyuiopasdfghjklzxcvbnm"), 10, 9)
    val symbolRows = rows(order("@#$%&*-+=!?/:;'\"().,_~^[]"), 9, 9)

    private fun rows(characters: String, first: Int, second: Int) = listOf(
        characters.take(first),
        characters.substring(first, first + second),
        characters.drop(first + second),
    )

    private fun shuffle(characters: String, random: Random) = characters.toList().shuffled(random).joinToString("")
}
