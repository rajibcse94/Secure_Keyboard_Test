import UIKit

/// Closes every other on-screen keyboard as soon as it tries to open in this app, for all text and not only
/// for PINs.
///
/// Call `start()` once when the app launches. From then on, use `SecureKeyboardView` for secrets and
/// `TextKeyboardView` for ordinary text, because a normal text field can no longer be typed in.
///
/// Also refuse keyboards made by other companies in your app delegate, which is Apple's own switch for that:
///
///     func application(_ application: UIApplication,
///                      shouldAllowExtensionPointIdentifier id: UIApplication.ExtensionPointIdentifier) -> Bool {
///         id != .keyboard
///     }
public enum KeyboardLock {
    private static var observers: [NSObjectProtocol] = []

    public static func start() {
        guard observers.isEmpty else { return }
        observe(UITextField.textDidBeginEditingNotification) { ($0 as? UIView)?.endEditing(true) }
        observe(UITextView.textDidBeginEditingNotification) { ($0 as? UIView)?.endEditing(true) }
        // Everything else that opens a keyboard, such as a web page inside the app.
        observe(UIResponder.keyboardWillShowNotification) { _ in
            for case let scene as UIWindowScene in UIApplication.shared.connectedScenes {
                scene.windows.forEach { $0.endEditing(true) }
            }
        }
    }

    private static func observe(_ name: Notification.Name, _ action: @escaping (Any?) -> Void) {
        observers.append(NotificationCenter.default.addObserver(forName: name, object: nil, queue: nil) { action($0.object) })
    }

    /// Only for tests.
    static func stop() {
        observers.forEach(NotificationCenter.default.removeObserver)
        observers = []
    }
}
