/// A sign that someone else may be watching. Show the customer a message in their own language.
public enum Risk: Equatable {
    /// The screen is being recorded, mirrored, shared or controlled from somewhere else.
    /// iOS does not say which one.
    case screenCaptured
    /// A screenshot was just taken.
    case screenshotTaken

    /// A plain English message, for apps that do not have their own.
    public var message: String {
        switch self {
        case .screenCaptured: return "Your screen is being recorded or shared. Stop that first, then try again."
        case .screenshotTaken: return "A screenshot was taken, so what you typed was erased."
        }
    }
}
