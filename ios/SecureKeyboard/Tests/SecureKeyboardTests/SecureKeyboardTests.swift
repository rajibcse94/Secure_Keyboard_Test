import Security
import UIKit
import XCTest
@testable import SecureKeyboard

final class SecureKeyboardTests: XCTestCase, SecureKeyboardDelegate {
    private let nonce = Data(0..<16)
    private let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
    private var lengths: [Int] = []
    private var stops: [Risk] = []
    private var doneCount = 0
    private var timeUps = 0

    func secureKeyboard(_ keyboard: SecureKeyboardView, didChangeLength length: Int) { lengths.append(length) }
    func secureKeyboardDidPressDone(_ keyboard: SecureKeyboardView) { doneCount += 1 }
    func secureKeyboard(_ keyboard: SecureKeyboardView, didStopFor risk: Risk) { stops.append(risk) }
    func secureKeyboardDidRunOutOfTime(_ keyboard: SecureKeyboardView) { timeUps += 1 }

    private func shown(
        _ mode: SecureKeyboardView.Mode = .pin,
        places: Int = 6,
        strength: SecureKeyboardView.Strength = .easy,
        captured: Bool = false
    ) throws -> SecureKeyboardView {
        let nonce = self.nonce
        let keyboard = SecureKeyboardView(
            mode: mode, maxLength: places, bankKey: try BankKey(pem: TestKey.publicPem), newNonce: { nonce }, strength: strength
        )
        keyboard.delegate = self
        keyboard.isScreenCaptured = { _ in captured }
        keyboard.frame = CGRect(origin: CGPoint(x: 15, y: 400), size: CGSize(width: 360, height: keyboard.intrinsicContentSize.height))
        window.addSubview(keyboard)
        window.isHidden = false
        window.layoutIfNeeded()
        return keyboard
    }

    private func keys(_ view: UIView) -> [KeyView] {
        (view as? KeyView).map { [$0] } ?? view.subviews.flatMap(keys)
    }

    private func texts(_ keyboard: SecureKeyboardView) -> [String] { keys(keyboard).map { $0.label.text ?? "" } }

    private func tap(_ text: String, on keyboard: SecureKeyboardView) throws {
        try XCTUnwrap(keys(keyboard).first { $0.label.text == text }, "No \(text) key").pressed()
    }

    /// The bank's side, only to check the keyboard. The same steps as SealedSecretOpener.java.
    private func open(_ sealed: Data, places: Int) throws -> String {
        let attributes = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPrivate] as CFDictionary
        let key = try XCTUnwrap(SecKeyCreateWithData(Data(base64Encoded: TestKey.privatePkcs1)! as CFData, attributes, nil))
        XCTAssertEqual(sealed.count, 9 + places * 256)
        var text = ""
        for position in 0..<places {
            let block = sealed.dropFirst(9 + position * 256).prefix(256)
            let plain = try XCTUnwrap(SecKeyCreateDecryptedData(key, .rsaEncryptionOAEPSHA256, Data(block) as CFData, nil)) as Data
            XCTAssertEqual(plain.prefix(17), nonce + [UInt8(position)])
            if plain[17] != 0 { text.append(Character(UnicodeScalar(plain[17]))) }
        }
        return text
    }

    func testTheBankCanOpenWhatWasTyped() throws {
        let keyboard = try shown()
        for digit in ["4", "8", "2", "6", "9"] { try tap(digit, on: keyboard) }
        try tap("⌫", on: keyboard)
        try tap("OK", on: keyboard)
        XCTAssertEqual(doneCount, 1)
        let sealed = try XCTUnwrap(keyboard.take())
        XCTAssertEqual(try open(sealed, places: 6), "4826")
        XCTAssertEqual(keyboard.length, 0)
        XCTAssertNil(keyboard.take())
        // The Java test of the bank's server opens a copy of this line, which proves that both sides agree.
        print("SEALED_ON_IOS:" + sealed.base64EncodedString())
    }

    func testAPasswordWithCapitalsAndSymbolsCanBeTyped() throws {
        let keyboard = try shown(.password, places: 32)
        for text in ["⇧", "D", "⇧", "e", "m", "o", "#+=", "@", "abc", "1", "space"] { try tap(text, on: keyboard) }
        XCTAssertEqual(try open(try XCTUnwrap(keyboard.take()), places: 32), "Demo@1 ")
    }

    func testTheSizeDoesNotShowTheLength() throws {
        let keyboard = try shown()
        try tap("1", on: keyboard)
        let short = keyboard.take()?.count
        for _ in 0..<8 { try tap("1", on: keyboard) }
        XCTAssertEqual(keyboard.length, 6)
        XCTAssertEqual(short, keyboard.take()?.count)
    }

    func testPinKeysStayStillUntilTheEntryEnds() throws {
        let keyboard = try shown()
        var layouts = [texts(keyboard)]
        for _ in 0..<6 { try tap("7", on: keyboard) }
        XCTAssertEqual(layouts[0], texts(keyboard))
        for _ in 0..<5 {
            try tap("7", on: keyboard)
            _ = keyboard.take()
            layouts.append(texts(keyboard))
        }
        XCTAssertGreaterThanOrEqual(Set(layouts).count, 5)
        for layout in layouts { XCTAssertEqual(layout.sorted(), (["⌫", "OK"] + (0...9).map(String.init)).sorted()) }
    }

    func testPinKeysMoveAfterEveryDigitWhenStrongest() throws {
        let keyboard = try shown(strength: .strongest)
        var layouts = [texts(keyboard)]
        for _ in 0..<6 {
            try tap("7", on: keyboard)
            layouts.append(texts(keyboard))
        }
        XCTAssertGreaterThanOrEqual(Set(layouts).count, 6)
    }

    func testStrongestPasswordKeysChangeOnlyBetweenEntries() throws {
        let keyboard = try shown(.password, places: 32, strength: .strongest)
        let before = texts(keyboard)
        try tap("a", on: keyboard)
        XCTAssertEqual(before, texts(keyboard))
        _ = keyboard.take()
        XCTAssertNotEqual(before, texts(keyboard))
    }

    func testEveryPasswordCharacterAppearsOnce() {
        for shuffled in [false, true] {
            let places = KeyPlaces(shufflePassword: shuffled)
            func characters(symbols: Bool) -> [Character] {
                KeyLayout.password(places, upperCase: false, symbols: symbols).joined().compactMap {
                    if case .character(let character) = $0 { return character } else { return nil }
                }.sorted()
            }
            XCTAssertEqual(characters(symbols: false), "abcdefghijklmnopqrstuvwxyz 0123456789".sorted())
            XCTAssertEqual(characters(symbols: true), "@#$%&*-+=!?/:;'\"().,_~^[] 0123456789".sorted())
        }
        XCTAssertEqual(KeyPlaces(shufflePassword: false).letterRows.map { String($0) }, ["qwertyuiop", "asdfghjkl", "zxcvbnm"])
    }

    func testRecordingThatStartsWhileTypingErasesAndRemovesTheKeys() throws {
        let keyboard = try shown()
        try tap("1", on: keyboard)
        keyboard.isScreenCaptured = { _ in true }
        NotificationCenter.default.post(name: UIScreen.capturedDidChangeNotification, object: nil)
        XCTAssertEqual(keyboard.length, 0)
        XCTAssertEqual(lengths.last, 0)
        XCTAssertEqual(stops, [.screenCaptured])
        XCTAssertTrue(keys(keyboard).isEmpty)
        XCTAssertEqual(keyboard.tryAgain(), .screenCaptured)
        keyboard.isScreenCaptured = { _ in false }
        XCTAssertNil(keyboard.tryAgain())
        XCTAssertEqual(keys(keyboard).count, 12)
    }

    func testItHasNoKeysIfRecordingIsAlreadyOn() throws {
        let nonce = self.nonce
        let keyboard = SecureKeyboardView(mode: .pin, maxLength: 6, bankKey: try BankKey(pem: TestKey.publicPem), newNonce: { nonce })
        keyboard.delegate = self
        keyboard.isScreenCaptured = { _ in true }
        window.addSubview(keyboard)
        XCTAssertTrue(keys(keyboard).isEmpty)
        XCTAssertEqual(stops, [.screenCaptured])
    }

    func testAScreenshotErasesWhatWasTyped() throws {
        let keyboard = try shown()
        try tap("1", on: keyboard)
        NotificationCenter.default.post(name: UIApplication.userDidTakeScreenshotNotification, object: nil)
        XCTAssertEqual(keyboard.length, 0)
        XCTAssertEqual(stops, [.screenshotTaken])
    }

    func testLeavingTheAppErasesAndHidesTheKeysFromTheAppSwitcher() throws {
        let keyboard = try shown()
        try tap("1", on: keyboard)
        NotificationCenter.default.post(name: UIApplication.willResignActiveNotification, object: nil)
        XCTAssertEqual(keyboard.length, 0)
        XCTAssertTrue(keys(keyboard).isEmpty)
        NotificationCenter.default.post(name: UIApplication.didBecomeActiveNotification, object: nil)
        XCTAssertEqual(keys(keyboard).count, 12)
    }

    func testTakingItOffTheScreenErasesEverything() throws {
        let keyboard = try shown()
        try tap("1", on: keyboard)
        keyboard.removeFromSuperview()
        XCTAssertEqual(keyboard.length, 0)
        XCTAssertTrue(keys(keyboard).isEmpty)
    }

    func testRunningOutOfTimeErasesWhatWasTyped() throws {
        let keyboard = try shown()
        try tap("1", on: keyboard)
        keyboard.timeUp()
        XCTAssertEqual(keyboard.length, 0)
        XCTAssertEqual(timeUps, 1)
        XCTAssertEqual(keys(keyboard).count, 12)
    }

    func testAPressedKeyLooksTheSame() throws {
        let keyboard = try shown()
        let key = try XCTUnwrap(keys(keyboard).first)
        let before = picture(of: key)
        key.isHighlighted = true
        XCTAssertEqual(before, picture(of: key))
    }

    func testKeysDoNotSlideWhenTheAppIsAnimating() throws {
        let keyboard = try shown(strength: .strongest)
        UIView.animate(withDuration: 10) {
            try? self.tap("1", on: keyboard)
            self.window.layoutIfNeeded()
        }
        XCTAssertEqual(keys(keyboard).count, 12)
        for key in keys(keyboard) { XCTAssertNil(key.layer.animationKeys(), "\(key.label.text ?? "") moves") }
    }

    func testOrdinaryTextCanBeTyped() throws {
        let keyboard = TextKeyboardView(maxLength: 5, initialText: "A")
        var changes: [String] = []
        var done: [String] = []
        keyboard.onTextChanged = { changes.append($0) }
        keyboard.onDone = { done.append($0) }
        for text in ["⇧", "B", "⇧", "c", "space", "⌫", "#+=", "@", "OK", "1", "2"] {
            try XCTUnwrap(keys(keyboard).first { $0.label.text == text }, "No \(text) key").pressed()
        }
        XCTAssertEqual(changes, ["AB", "ABc", "ABc ", "ABc", "ABc@", "ABc@1"])
        XCTAssertEqual(done, ["ABc@"])
    }

    func testNoOtherKeyboardCanBeUsed() {
        window.makeKeyAndVisible()
        let frame = CGRect(x: 0, y: 0, width: 100, height: 40)
        let fields: [UIView] = [UITextField(frame: frame), UITextView(frame: frame)]
        for field in fields {
            window.addSubview(field)
            field.becomeFirstResponder()
            XCTAssertTrue(field.isFirstResponder, "without the lock it opens")
            field.resignFirstResponder()

            KeyboardLock.start()
            defer { KeyboardLock.stop() }
            field.becomeFirstResponder()
            XCTAssertFalse(field.isFirstResponder)
        }
    }

    func testItNeverOpensAKeyboardThatAnotherCompanyMade() throws {
        XCTAssertFalse(try shown().canBecomeFirstResponder)
    }

    func testAPrivateKeyIsRefused() {
        XCTAssertThrowsError(try BankKey(pem: "-----BEGIN PRIVATE KEY-----\n\(TestKey.privatePkcs1)\n-----END PRIVATE KEY-----"))
        XCTAssertThrowsError(try BankKey(pem: "not a key"))
    }

    func testSavePictures() throws {
        for (name, mode) in [("pin", SecureKeyboardView.Mode.pin), ("password", .password)] {
            window.subviews.forEach { $0.removeFromSuperview() }
            window.backgroundColor = .systemBackground
            let keyboard = try shown(mode)
            let attachment = XCTAttachment(data: picture(of: keyboard), uniformTypeIdentifier: "public.png")
            attachment.name = "ios-\(name)"
            attachment.lifetime = .keepAlways
            add(attachment)
        }
    }

    private func picture(of view: UIView) -> Data {
        UIGraphicsImageRenderer(bounds: view.bounds).pngData { view.layer.render(in: $0.cgContext) }
    }
}
