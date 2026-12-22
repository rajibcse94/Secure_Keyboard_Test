import Foundation

/// Holds a PIN or password while it is being typed. `SecureKeyboardView` uses it for you. It is public so
/// that tests of the bank's side can make the same thing the keyboard makes.
///
/// Each character is encrypted for the bank the moment it arrives, and only the encrypted form is kept.
/// The app has no key that opens it, so not even this class can read back what was typed.
///
/// `newNonce` is asked for the bank's one-time number when typing starts, and again after a wipe.
public final class SecretBuffer: CustomStringConvertible {
    private let capacity: Int
    private let sealer: SecretSealer
    private let newNonce: () -> Data
    private var sealedCharacters: [Data] = []
    private var nonce: Data?

    public init(capacity: Int, bankKey: BankKey, newNonce: @escaping () -> Data) {
        precondition((1...SecureKeyboardView.maxCharacters).contains(capacity))
        self.capacity = capacity
        self.newNonce = newNonce
        sealer = SecretSealer(bankKey: bankKey)
    }

    public var length: Int { sealedCharacters.count }

    /// Returns false when it is full. Only printable ASCII is supported.
    @discardableResult
    public func append(_ character: Character) -> Bool {
        guard let value = character.asciiValue, (0x20...0x7E).contains(value) else {
            preconditionFailure("Only printable ASCII is supported")
        }
        if length == capacity { return false }
        let currentNonce = nonce ?? newNonce()
        nonce = currentNonce
        sealedCharacters.append(sealer.seal(value, position: length, nonce: currentNonce))
        return true
    }

    public func deleteLast() {
        _ = sealedCharacters.popLast()
    }

    public func wipe() {
        sealedCharacters.removeAll()
        nonce = nil
    }

    /// The encrypted characters in order, always the same size, or nil if nothing was typed.
    /// The buffer is empty afterwards.
    public func take() -> Data? {
        guard let nonce, length > 0 else { return nil }
        var out = sealer.header
        sealedCharacters.forEach { out.append($0) }
        for position in length..<capacity {
            out.append(sealer.seal(SecretSealer.empty, position: position, nonce: nonce))
        }
        wipe()
        return out
    }

    public var description: String { "SecretBuffer(hidden)" }
}
