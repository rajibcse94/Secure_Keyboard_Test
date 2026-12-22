import UIKit

/// The same keyboard for ordinary text, such as a name or a search, so that the app never needs another one.
///
/// The app gets the text and shows it in a UILabel, not a UITextField. Then nothing else can type into it: no
/// other keyboard, no paste and no dictation. Never use this for a PIN, password or OTP, because the text is
/// not encrypted and the app can read it. Use `SecureKeyboardView` for those.
public final class TextKeyboardView: UIView {
    public private(set) var text: String
    public var onTextChanged: (String) -> Void = { _ in }

    /// OK was pressed.
    public var onDone: (String) -> Void = { _ in }

    private let maxLength: Int
    private let keysView = KeysView(large: false)
    private let places = KeyPlaces(shufflePassword: false)
    private var upperCase = false
    private var symbols = false

    public init(maxLength: Int, initialText: String = "") {
        self.maxLength = maxLength
        text = initialText
        super.init(frame: .zero)
        semanticContentAttribute = .forceLeftToRight
        keysView.fill(self)
        keysView.onPress = { [weak self] in self?.press($0) }
        showKeys()
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Create it in code") }

    public override var intrinsicContentSize: CGSize {
        CGSize(width: UIView.noIntrinsicMetric, height: keysView.height)
    }

    private func press(_ key: Key) {
        switch key {
        case .character(let character):
            if text.count < maxLength { change(text + String(character)) }
        case .delete:
            if !text.isEmpty { change(String(text.dropLast())) }
        case .done:
            onDone(text)
        case .shift:
            upperCase.toggle()
            showKeys()
        case .symbols:
            symbols.toggle()
            showKeys()
        }
    }

    private func change(_ newText: String) {
        text = newText
        onTextChanged(newText)
    }

    private func showKeys() {
        keysView.show(KeyLayout.password(places, upperCase: upperCase, symbols: symbols), upperCase: upperCase, symbols: symbols)
    }
}
