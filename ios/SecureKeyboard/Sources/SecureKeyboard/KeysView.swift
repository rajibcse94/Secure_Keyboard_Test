import UIKit

/// The keys as both keyboards draw them. The look is fixed, so there is nothing for a theme or animation to change.
final class KeysView: UIStackView {
    var onPress: (Key) -> Void = { _ in }
    private let large: Bool

    init(large: Bool) {
        self.large = large
        super.init(frame: .zero)
        axis = .vertical
        distribution = .fillEqually
        spacing = gap
    }

    @available(*, unavailable)
    required init(coder: NSCoder) { fatalError("Not used") }

    var height: CGFloat { large ? 288 : 270 }
    private var gap: CGFloat { large ? 10 : 5 }

    func fill(_ keyboard: UIView) {
        translatesAutoresizingMaskIntoConstraints = false
        keyboard.addSubview(self)
        NSLayoutConstraint.activate([
            topAnchor.constraint(equalTo: keyboard.topAnchor),
            bottomAnchor.constraint(equalTo: keyboard.bottomAnchor),
            leadingAnchor.constraint(equalTo: keyboard.leadingAnchor),
            trailingAnchor.constraint(equalTo: keyboard.trailingAnchor),
        ])
    }

    /// Replaces all keys at once. No rows means no keys.
    func show(_ rows: [[Key]], upperCase: Bool = false, symbols: Bool = false) {
        // If the app is animating something else at this moment, the keys must not slide along with it.
        UIView.performWithoutAnimation {
            arrangedSubviews.forEach { $0.removeFromSuperview() }
            for row in rows {
                let rowView = UIStackView()
                rowView.spacing = gap
                rowView.distribution = .fill
                let keys = row.map { keyView($0, upperCase: upperCase, symbols: symbols) }
                keys.forEach(rowView.addArrangedSubview)
                for (key, view) in zip(row, keys).dropFirst() {
                    let share: CGFloat = key == .character(" ") ? 3 : 1
                    view.widthAnchor.constraint(equalTo: keys[0].widthAnchor, multiplier: share).isActive = true
                }
                addArrangedSubview(rowView)
            }
            layoutIfNeeded()
        }
    }

    /// A key that looks, sounds and feels the same whether or not it is being pressed.
    private func keyView(_ key: Key, upperCase: Bool, symbols: Bool) -> UIView {
        let view = KeyView { [weak self] in self?.onPress(key) }
        view.layer.cornerRadius = 8
        view.label.font = .systemFont(ofSize: large ? 26 : 19)
        view.label.textColor = key == .done ? .white : .label
        view.backgroundColor = .systemFill
        switch key {
        case .character(let character):
            view.label.text = character == " " ? "space" : String(character)
            view.backgroundColor = .secondarySystemFill
        case .delete:
            view.label.text = "⌫"
            view.accessibilityLabel = "Delete"
        case .done:
            view.label.text = "OK"
            view.backgroundColor = UIColor(red: 0.04, green: 0.43, blue: 0.31, alpha: 1)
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
