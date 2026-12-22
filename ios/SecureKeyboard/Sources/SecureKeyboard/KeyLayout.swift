enum Key: Equatable {
    case character(Character)
    case delete
    case done
    case shift
    case symbols
}

/// Which key goes where. Digits, letters and symbols are all shuffled.
///
/// Swift's `shuffled()` uses the system's secure random numbers.
enum KeyLayout {
    static func pin() -> [[Key]] {
        let digits = keys("0123456789".shuffled())
        return [Array(digits[0..<3]), Array(digits[3..<6]), Array(digits[6..<9]), [.delete, digits[9], .done]]
    }

    static func password(_ places: PasswordPlaces, upperCase: Bool, symbols: Bool) -> [[Key]] {
        var rows = symbols ? places.symbolRows : places.letterRows
        if upperCase && !symbols { rows = rows.map { $0.map { Character($0.uppercased()) } } }
        return [
            keys(places.digits),
            keys(rows[0]),
            keys(rows[1]),
            [.shift] + keys(rows[2]) + [.delete],
            [.symbols, .character(" "), .done],
        ]
    }

    private static func keys(_ characters: [Character]) -> [Key] { characters.map(Key.character) }
}

/// Where each character sits on the password keyboard. One set of places is normally kept for a whole
/// password, so a key can be found again after switching between small, capital and symbol keys.
struct PasswordPlaces {
    let digits = "0123456789".shuffled()
    let letterRows = rows("abcdefghijklmnopqrstuvwxyz", first: 10, second: 9)
    let symbolRows = rows("@#$%&*-+=!?/:;'\"().,_~^[]", first: 9, second: 9)

    private static func rows(_ characters: String, first: Int, second: Int) -> [[Character]] {
        let shuffled = characters.shuffled()
        return [
            Array(shuffled[..<first]),
            Array(shuffled[first..<(first + second)]),
            Array(shuffled[(first + second)...]),
        ]
    }
}
