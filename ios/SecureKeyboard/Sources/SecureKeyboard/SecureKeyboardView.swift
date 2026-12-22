import UIKit

public protocol SecureKeyboardDelegate: AnyObject {
    /// For drawing dots. The characters themselves are never given to the app.
    func secureKeyboard(_ keyboard: SecureKeyboardView, didChangeLength length: Int)

    /// OK was pressed. Check `length`, then call `take()`.
    func secureKeyboardDidPressDone(_ keyboard: SecureKeyboardView)

    /// Everything typed was erased and the keys are gone. Explain why, then call `tryAgain()`.
    func secureKeyboard(_ keyboard: SecureKeyboardView, didStopFor risk: Risk)

    /// No key was pressed for `idleLimit`, so what was typed was erased. The keys are still there.
    func secureKeyboardDidRunOutOfTime(_ keyboard: SecureKeyboardView)
}

/// Lets the keyboard match the app it is in. A key never changes colour when it is pressed.
public struct KeyboardColors {
    public var key = UIColor.secondarySystemFill
    public var specialKey = UIColor.systemFill
    public var keyText = UIColor.label
    public var okKey = UIColor(red: 0.04, green: 0.43, blue: 0.31, alpha: 1)
    public var okText = UIColor.white

    public init() {}
}

/// A keyboard drawn by the app itself, so neither Apple's keyboard nor one the customer installed ever sees
/// the PIN or password.
///
/// Each character is encrypted for the bank as its key is pressed. The rest of the app is only told how
/// many there are, and gets the encrypted result from `take()`.
///
/// iOS has no supported way to block a screenshot. So the keyboard makes a picture of it worthless: no key
/// lights up, no character is shown, and the keys move. While the screen is recorded, mirrored or shared, it
/// erases what was typed and removes its keys.
public final class SecureKeyboardView: UIView {
    public static let nonceBytes = 16
    public static let maxCharacters = 32
    public static let idleLimit: TimeInterval = 30

    public enum Mode {
        case pin
        case password
    }

    /// How much the keys move. This only matters to someone who can see where the finger lands but cannot see
    /// the screen.
    public enum Strength {
        /// PIN digits are in new places each time the keyboard opens and then stay still, so such a person only
        /// learns whether a digit was repeated. Password letters are in their normal places, so there such a
        /// person could learn the letters.
        case easy
        /// PIN digits move after every key, and password letters are in new places each time. Slower to use.
        case strongest
    }

    public weak var delegate: SecureKeyboardDelegate?

    private let mode: Mode
    private let strength: Strength
    private let colors: KeyboardColors
    private let secret: SecretBuffer
    private let rowsView = UIStackView()
    private var places: KeyPlaces
    private var upperCase = false
    private var symbols = false
    private var stopped = false
    private var appIsActive = true
    private var timer: Timer?
    private var observers: [NSObjectProtocol] = []

    /// Tests replace this, because a simulator cannot record its own screen.
    var isScreenCaptured: (SecureKeyboardView) -> Bool = { $0.systemSaysCaptured }

    /// `maxLength` is how many characters can be typed, and the bank must open the result with the same
    /// number. `newNonce` returns the bank's one-time number. Fetch it before showing the keyboard. It is
    /// asked for again after an erase, and may return the same number as long as nothing was sent with it.
    public init(
        mode: Mode,
        maxLength: Int,
        bankKey: BankKey,
        newNonce: @escaping () -> Data,
        colors: KeyboardColors = KeyboardColors(),
        strength: Strength = .easy
    ) {
        self.mode = mode
        self.colors = colors
        self.strength = strength
        places = KeyPlaces(shufflePassword: strength == .strongest)
        secret = SecretBuffer(capacity: maxLength, bankKey: bankKey, newNonce: newNonce)
        super.init(frame: .zero)
        semanticContentAttribute = .forceLeftToRight
        isExclusiveTouch = true
        rowsView.axis = .vertical
        rowsView.distribution = .fillEqually
        rowsView.spacing = spacing
        rowsView.translatesAutoresizingMaskIntoConstraints = false
        addSubview(rowsView)
        NSLayoutConstraint.activate([
            rowsView.topAnchor.constraint(equalTo: topAnchor),
            rowsView.bottomAnchor.constraint(equalTo: bottomAnchor),
            rowsView.leadingAnchor.constraint(equalTo: leadingAnchor),
            rowsView.trailingAnchor.constraint(equalTo: trailingAnchor),
        ])
        if #available(iOS 17.0, *) {
            registerForTraitChanges([UITraitSceneCaptureState.self]) { (view: SecureKeyboardView, _: UITraitCollection) in
                view.checkForCapture()
            }
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Create it in code, because it needs the bank's key") }

    deinit { stopWatching() }

    public var length: Int { secret.length }

    public override var intrinsicContentSize: CGSize {
        CGSize(width: UIView.noIntrinsicMetric, height: mode == .pin ? 288 : 270)
    }

    /// Hands over the encrypted characters, forgets them, and moves the keys. Nil if nothing was typed.
    public func take() -> Data? {
        let sealed = secret.take()
        reset()
        return sealed
    }

    /// Erases what was typed and moves the keys to new places.
    public func reset() {
        erase()
        showKeys()
        delegate?.secureKeyboard(self, didChangeLength: 0)
    }

    /// Looks for risks again after the delegate was told that the keyboard stopped. If none are left, the
    /// keys come back. Returns nil if it is safe.
    @discardableResult
    public func tryAgain() -> Risk? {
        if isScreenCaptured(self) { return .screenCaptured }
        stopped = false
        reset()
        return nil
    }

    // MARK: Watching for risks

    public override func didMoveToWindow() {
        super.didMoveToWindow()
        stopWatching()
        erase()
        stopped = false
        if window != nil {
            startWatching()
            checkForCapture()
        }
        showKeys()
    }

    private func startWatching() {
        appIsActive = true
        // The app switcher takes a picture of the app when it stops being active, so the keys go first.
        observe(UIApplication.willResignActiveNotification) { view in
            view.appIsActive = false
            view.reset()
        }
        observe(UIApplication.didBecomeActiveNotification) { view in
            view.appIsActive = true
            view.checkForCapture()
            view.showKeys()
        }
        observe(UIApplication.userDidTakeScreenshotNotification) { $0.stop(.screenshotTaken) }
        observe(UIScreen.capturedDidChangeNotification) { $0.checkForCapture() }
    }

    private func observe(_ name: Notification.Name, _ action: @escaping (SecureKeyboardView) -> Void) {
        observers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: nil) { [weak self] _ in
            if let self { action(self) }
        })
    }

    private func stopWatching() {
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
        timer?.invalidate()
    }

    private var systemSaysCaptured: Bool {
        if #available(iOS 17.0, *), traitCollection.sceneCaptureState == .active { return true }
        return window?.windowScene?.screen.isCaptured ?? false
    }

    private func checkForCapture() {
        // iOS can report a change while the view is still being added, before it has started watching.
        if !observers.isEmpty, isScreenCaptured(self) { stop(.screenCaptured) }
    }

    private func stop(_ risk: Risk) {
        if stopped { return }
        stopped = true
        reset()
        delegate?.secureKeyboard(self, didStopFor: risk)
    }

    private func erase() {
        timer?.invalidate()
        timer = nil
        secret.wipe()
        places = newPlaces()
        upperCase = false
        symbols = false
    }

    // MARK: Typing

    private func press(_ key: Key) {
        if stopped || !appIsActive { return }
        switch key {
        case .character(let character):
            if secret.append(character) { characterAdded() }
        case .delete:
            secret.deleteLast()
            if length == 0 { timer?.invalidate() }
        case .done:
            delegate?.secureKeyboardDidPressDone(self)
            return
        case .shift:
            upperCase.toggle()
            showKeys()
            return
        case .symbols:
            symbols.toggle()
            showKeys()
            return
        }
        delegate?.secureKeyboard(self, didChangeLength: length)
    }

    private func characterAdded() {
        let usesAssistiveTool = UIAccessibility.isVoiceOverRunning || UIAccessibility.isSwitchControlRunning
        // iOS has no setting for extra time, so people who use an assistive tool get four times as long.
        let limit = Self.idleLimit * (usesAssistiveTool ? 4 : 1)
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: limit, repeats: false) { [weak self] _ in self?.timeUp() }
        // VoiceOver and Switch Control users find keys one by one, so for them the keys stay put until the
        // entry is finished.
        if mode == .pin && strength == .strongest && !usesAssistiveTool {
            places = newPlaces()
            showKeys()
        }
    }

    func timeUp() {
        reset()
        delegate?.secureKeyboardDidRunOutOfTime(self)
    }

    private func newPlaces() -> KeyPlaces { KeyPlaces(shufflePassword: strength == .strongest) }

    // MARK: Drawing

    private var spacing: CGFloat { mode == .pin ? 10 : 5 }

    /// Draws the keys, or keeps their space empty while stopped or off screen.
    private func showKeys() {
        rowsView.arrangedSubviews.forEach { $0.removeFromSuperview() }
        guard window != nil, appIsActive, !stopped else { return }
        let rows = mode == .pin
            ? KeyLayout.pin(places)
            : KeyLayout.password(places, upperCase: upperCase, symbols: symbols)
        for row in rows {
            let rowView = UIStackView()
            rowView.spacing = spacing
            rowView.distribution = .fill
            let keys = row.map(keyView)
            keys.forEach(rowView.addArrangedSubview)
            for (key, view) in zip(row, keys).dropFirst() {
                let share: CGFloat = key == .character(" ") ? 3 : 1
                view.widthAnchor.constraint(equalTo: keys[0].widthAnchor, multiplier: share).isActive = true
            }
            rowsView.addArrangedSubview(rowView)
        }
    }

    /// A key that looks, sounds and feels the same whether or not it is being pressed.
    private func keyView(_ key: Key) -> UIView {
        let view = KeyView { [weak self] in self?.press(key) }
        view.layer.cornerRadius = 8
        view.label.font = .systemFont(ofSize: mode == .pin ? 26 : 19)
        view.label.textColor = key == .done ? colors.okText : colors.keyText
        view.backgroundColor = colors.specialKey
        switch key {
        case .character(let character):
            view.label.text = character == " " ? "space" : String(character)
            view.backgroundColor = colors.key
        case .delete:
            view.label.text = "⌫"
            view.accessibilityLabel = "Delete"
        case .done:
            view.label.text = "OK"
            view.backgroundColor = colors.okKey
        case .shift:
            view.label.text = "⇧"
            view.accessibilityLabel = upperCase ? "Lower case" : "Upper case"
        case .symbols:
            view.label.text = symbols ? "abc" : "#+="
            view.accessibilityLabel = symbols ? "Letters" : "Symbols"
        }
        if view.accessibilityLabel == nil { view.accessibilityLabel = view.label.text }
        return view
    }
}

/// Not a UIButton, because a button changes its look while it is pressed.
final class KeyView: UIControl {
    let label = UILabel()
    private let onPress: () -> Void

    init(onPress: @escaping () -> Void) {
        self.onPress = onPress
        super.init(frame: .zero)
        isExclusiveTouch = true
        isAccessibilityElement = true
        accessibilityTraits = .keyboardKey
        label.textAlignment = .center
        label.translatesAutoresizingMaskIntoConstraints = false
        addSubview(label)
        NSLayoutConstraint.activate([
            label.centerXAnchor.constraint(equalTo: centerXAnchor),
            label.centerYAnchor.constraint(equalTo: centerYAnchor),
        ])
        addTarget(self, action: #selector(pressed), for: .touchUpInside)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("Not used") }

    override func accessibilityActivate() -> Bool {
        onPress()
        return true
    }

    @objc func pressed() { onPress() }
}
