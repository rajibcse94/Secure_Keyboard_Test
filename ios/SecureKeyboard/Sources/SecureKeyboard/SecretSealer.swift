import Foundation
import Security

/// Encrypts typed characters one at a time with the bank's public key, so only the bank can open them.
///
/// The encryption is randomized, so the same digit looks different every time. The bank's one-time nonce
/// and the character's position are sealed in too, so old or reordered characters are refused.
/// docs/SEALED_FORMAT.md describes the result. The Android keyboard makes exactly the same format.
struct SecretSealer {
    static let algorithm = SecKeyAlgorithm.rsaEncryptionOAEPSHA256
    static let formatVersion: UInt8 = 1

    /// Marks an unused place, so the size does not show how long the PIN or password is.
    static let empty: UInt8 = 0

    let bankKey: BankKey

    var header: Data { Data([Self.formatVersion]) + bankKey.id }

    func seal(_ value: UInt8, position: Int, nonce: Data) -> Data {
        precondition(nonce.count == SecureKeyboardView.nonceBytes, "The bank's nonce must be 16 bytes")
        var plain = nonce
        plain.append(UInt8(position))
        plain.append(value)
        defer { plain.resetBytes(in: plain.startIndex..<plain.endIndex) }
        guard let sealed = SecKeyCreateEncryptedData(bankKey.secKey, Self.algorithm, plain as CFData, nil) else {
            preconditionFailure("BankKey only accepts keys that can do this")
        }
        return sealed as Data
    }
}
