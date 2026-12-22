import CryptoKit
import Foundation
import Security

/// The bank's public key, which locks what is typed. Only the bank has the private key that opens it.
///
/// Ship this key inside the app. If it were downloaded, someone who can change the download could swap in
/// their own key and read every PIN.
public struct BankKey {
    public enum KeyError: Error {
        /// Never put the bank's private key in an app.
        case privateKey
        /// It must be an RSA public key of 2048 to 4096 bits, as written by `openssl pkey -pubout`.
        case notAnRSAPublicKey
    }

    let secKey: SecKey

    /// Tells the bank which of its keys was used, so that keys can be replaced over time.
    let id: Data

    /// `pem` is a "BEGIN PUBLIC KEY" block.
    public init(pem: String) throws {
        if pem.uppercased().contains("PRIVATE") { throw KeyError.privateKey }
        let base64 = pem.components(separatedBy: .newlines).filter { !$0.hasPrefix("-----") }.joined()
        guard let der = Data(base64Encoded: base64, options: .ignoreUnknownCharacters) else { throw KeyError.notAnRSAPublicKey }
        let attributes = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPublic] as CFDictionary
        guard let key = SecKeyCreateWithData(der as CFData, attributes, nil),
              (256...512).contains(SecKeyGetBlockSize(key)),
              SecKeyIsAlgorithmSupported(key, .encrypt, SecretSealer.algorithm)
        else { throw KeyError.notAnRSAPublicKey }
        secKey = key
        id = Data(SHA256.hash(data: der)).prefix(8)
    }
}
