// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "SecureKeyboard",
    platforms: [.iOS(.v15)],
    products: [.library(name: "SecureKeyboard", targets: ["SecureKeyboard"])],
    targets: [
        .target(name: "SecureKeyboard"),
        .testTarget(name: "SecureKeyboardTests", dependencies: ["SecureKeyboard"]),
    ]
)
