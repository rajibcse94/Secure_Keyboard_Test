enum Key: Equatable {
    case character(Character)
    case delete
    case done
    case shift
    case symbols
}

/// Which key goes where.
///
/// Swift's `shuffled()` uses the system's secure random numbers.
enum KeyLayout {
    static func pin(_ places: KeyPlaces) -> [[Key]] {
        let digits = keys(places.pinDigits)
        return [Array(digits[0..<3]), Array(digits[3..<6]), Array(digits[6..<9]), [.delete, digits[9], .done]]
    }

    static func password(_ places: KeyPlaces, upperCase: Bool, symbols: Bool) -> [[Key]] {
        var rows = symbols ? places.symbolRows : places.letterRows
        if upperCase && !symbols { rows = rows.map { $0.map { Character($0.uppercased()) } } }
        return [
            keys(places.passwordDigits),
            keys(rows[0]),
            keys(rows[1]),
            [.shift] + keys(rows[2]) + [.delete],
            [.symbols, .character(" "), .done],
        ]
    }

    private static func keys(_ characters: [Character]) -> [Key] { characters.map(Key.character) }
}

/// Where each character sits. One set of places is kept until the next change, so a key can be found again
/// after switching between small, capital and symbol keys.
///
/// PIN digits are always shuffled. Finding one of ten keys is quick, but finding one of 26 letters is slow,
/// so letters keep their normal places unless `shufflePassword` is true.
struct KeyPlaces {
    let pinDigits = "0123456789".shuffled()
    let passwordDigits: [Character]
    let letterRows: [[Character]]
    let symbolRows: [[Character]]

    init(shufflePassword: Bool) {
        func order(_ characters: String) -> [Character] { shufflePassword ? characters.shuffled() : Array(characters) }
        passwordDigits = order("1234567890")
        letterRows = Self.rows(order("qwertyuiopasdfghjklzxcvbnm"), first: 10, second: 9)
        symbolRows = Self.rows(order("@#$%&*-+=!?/:;'\"().,_~^[]"), first: 9, second: 9)
    }

    private static func rows(_ characters: [Character], first: Int, second: Int) -> [[Character]] {
        [
            Array(characters[..<first]),
            Array(characters[first..<(first + second)]),
            Array(characters[(first + second)...]),
        ]
    }
}
