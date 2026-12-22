# Add the secure keyboard to your app

For developers. The keyboard takes a PIN, T-PIN, OTP or password and gives your app only encrypted bytes that the bank's
server can open.

**Before real customers use it:** try it on real phones, build the bank's server side, and have an independent
company test the security of the whole app. This keyboard has not had such a test yet.

## 1. Make the bank's key

    openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out bank-private.pem
    openssl pkey -in bank-private.pem -pubout -out bank-public.pem

This is for testing. For real use, make the key inside the bank's HSM so that the private key never leaves it. Put only
`bank-public.pem` in the app. Do not download it, because someone who can change the download could swap in their own key.

## 2. Android (7.0 and newer)

Copy the `securekeyboard` folder into your project, add `include(":securekeyboard")` to `settings.gradle.kts`, and add
`implementation(project(":securekeyboard"))` to your app.

```kotlin
val bankKey = BankKey.fromPem(BANK_PUBLIC_KEY)

// Get the nonce from your server before you open the keyboard.
val keyboard = SecureKeyboardView(
    context = this, // an Activity
    mode = SecureKeyboardView.Mode.PIN,
    maxLength = 6,
    bankKey = bankKey,
    newNonce = { nonceFromServer },
    listener = object : SecureKeyboardView.Listener {
        override fun onLengthChanged(length: Int) = showDots(length)
        override fun onDone() { if (keyboard.length == 6) send(keyboard.take()) }
        override fun onStopped(risks: List<Risk>) = showWarning(risks.map { it.message }) // then keyboard.tryAgain()
        override fun onTimeUp() = showMessage("Time ran out. Type it again.")
    },
    policy = SecurityPolicy(allowUsbDebugging = BuildConfig.DEBUG),
)
```

Declare `keyboard` as a `lateinit` property, because the listener uses it. In Compose, put it in an `AndroidView`. To
change the words or translate them, define strings with the names in `securekeyboard/src/main/res/values/strings.xml`.
The colours and shapes are fixed on purpose, so there is no way to add a theme or animation.

**Lock out every other keyboard.** Do this once, in your `Application`:

```kotlin
override fun onCreate() {
    super.onCreate()
    KeyboardLock.lock(this)
}
```

From then on the phone's keyboard never opens in your app, not even for an ordinary text field. For a name, an amount or a search use
`TextKeyboardView`, and show its text in a `TextView`, not an `EditText`. Then pasting, voice typing and Bluetooth keyboards cannot type
there either.

```kotlin
val name = TextKeyboardView(this, maxLength = 40, listener = object : TextKeyboardView.Listener {
    override fun onTextChanged(text: String) { nameView.text = text }
    override fun onDone(text: String) = next()
})
```

Never use `TextKeyboardView` for a PIN, password or OTP, because your app can read its text. On Android 7 to 9, also call
`KeyboardLock.lock(dialog.window!!)` before showing a dialog with a text field.

The keyboard blocks screenshots of its window and hides other apps' overlays, and it leaves both on afterwards.

## 3. iPhone (iOS 15 and newer)

In Xcode choose **File > Add Package Dependencies > Add Local** and pick `ios/SecureKeyboard`.

```swift
let keyboard = SecureKeyboardView(
    mode: .pin,
    maxLength: 6,
    bankKey: try BankKey(pem: bankPublicKey),
    newNonce: { nonceFromServer }
)
keyboard.delegate = self

func secureKeyboardDidPressDone(_ keyboard: SecureKeyboardView) {
    guard keyboard.length == 6, let sealed = keyboard.take() else { return }
    send(sealed)
}
```

In SwiftUI, wrap it in a `UIViewRepresentable`.

**Lock out every other keyboard.** Do both of these in your app delegate:

```swift
func application(_ application: UIApplication,
                 didFinishLaunchingWithOptions options: [UIApplication.LaunchOptionsKey: Any]?) -> Bool {
    KeyboardLock.start() // closes Apple's keyboard when it tries to open
    return true
}

func application(_ application: UIApplication,
                 shouldAllowExtensionPointIdentifier id: UIApplication.ExtensionPointIdentifier) -> Bool {
    id != .keyboard // Apple's own switch to refuse other companies' keyboards
}
```

For ordinary text use `TextKeyboardView`, and show its text in a `UILabel`, not a `UITextField`:

```swift
let name = TextKeyboardView(maxLength: 40)
name.onTextChanged = { nameLabel.text = $0 }
name.onDone = { _ in next() }
```

![The iPhone PIN keyboard and password keyboard](images/ios-keyboard.png)

*Drawn by the keyboard itself on an iPhone simulator, not a photo of a real iPhone.*

## Easy or strongest

`Strength.EASY` (`.easy` on iPhone) is the default. PIN digits get new places each time and stay still while typing. Letters
are in their normal places.

`Strength.STRONGEST` (`.strongest`) moves PIN digits after every tap and mixes up the letters. It is slower to use. It helps against someone
who can tell where the finger lands but cannot see the screen, for example from the phone's motion sensors. In easy mode such a
person could learn a password, but for a PIN only whether a digit was repeated.

## 4. Flutter and React Native

Use the same two native keyboards through a platform view (Flutter) or a native component (React Native). Pass only the
length and the sealed bytes to Dart or JavaScript. This repository does not have those wrappers yet.

## 5. The bank's server

`bank-server-example` shows how to open the bytes, and [SEALED_FORMAT.md](SEALED_FORMAT.md) lists what the server must check.

Also ask Google and Apple whether the phone and app can be trusted. An app cannot judge its own phone if a hacker controls it.

- **Android:** [Play Integrity](https://developer.android.com/google/play/integrity/verdicts). Use the SHA-256 of the
  sealed bytes as `requestHash`. Its `appAccessRiskVerdict` also tells you if another app may be watching or controlling the screen.
- **iPhone:** [App Attest](https://developer.apple.com/documentation/devicecheck/establishing-your-app-s-integrity). Sign
  the SHA-256 of the sealed bytes.

A stolen PIN should not be enough. Also require the registered phone's key and a fresh fingerprint or face, as the demo app does in `DeviceKey` and `MainActivity`.

## 6. What is protected on each phone

| Attack | Android | iPhone |
|---|---|---|
| Keyboard app that records typing | No other keyboard can open in the app | Other companies' keyboards are refused. Apple's is closed when it tries to open |
| Screenshot or recording | Black picture | **Apple gives no way to block a screenshot.** The picture shows the keys but not which one was pressed, and typing is erased. Recording, mirroring or sharing removes the keys |
| iPhone Mirroring to a Mac | Not applicable | **Cannot be detected for certain.** Apple has said there is no way to check for it |
| Seeing which key you press on the screen | Nothing changes except the dots: no light, pop-up, movement, sound or vibration | Same |
| Seeing where you tap | PIN digits are in new places each time, and "Show taps" stops the keyboard. See "Easy or strongest" | PIN digits are in new places each time |
| Another app that reads the screen | Stops for apps that are not a real accessibility tool from the phone maker or Play Store | iOS does not allow such apps |
| Another app drawn on top | Hidden on Android 12+, covered touches are refused | iOS does not allow such apps |
| Software that taps for the hacker | Refused | iOS does not allow such apps |
| Computer connected by USB | Refused while USB debugging is on | Not checked |
| Malware reading memory | Each character is encrypted as it is typed | Same |
| Copying the encrypted bytes and sending them again | Refused by the bank, because each nonce works once | Same |
| Swapping the bank's key on the way to the phone | The key is inside the app | Same |
| Guessing the length of a password from its size | Always the same size | Same |
| Rooted or jailbroken phone, or a changed copy of the app | **Cannot be stopped by a keyboard.** Use the checks in step 5 | Same |

Other limits:

- **Android 7 to 14** cannot tell the app that the screen is being recorded. The picture is still black.
- **Android 7 to 9** report a touch as covered only when the finger is on the covered part.
- **Android 7 to 13** hide the keys from TalkBack too, so blind customers need another way, such as a fingerprint.
- Accessibility tools from other stores are refused by default. Add a store with `SecurityPolicy(trustedStores = …)`.
- Only English letters, digits and common symbols can be typed, also with `TextKeyboardView`. An app locked with `KeyboardLock` cannot
  take text in other languages until those letters are added.
- `TextKeyboardView` adds and deletes only at the end of the text.
- Switching to capitals or symbols changes the letters on the keys, so someone who sees the screen knows that you switched.
- The dots show how many characters were typed. The app draws them, so it can leave them out.
- A screen reader says the keys aloud. Tell blind customers to use earphones.
- `KeyboardLock` works inside your app. It cannot close a keyboard in a page that another app shows for you, such as a browser tab.

## 7. What has been tested

| Check | How |
|---|---|
| Bank opens what the Android and iPhone keyboards make | Automated tests of both. The iPhone bytes are opened by the Java server example |
| Keys move, typing is erased, risks stop the keyboard | Automated tests for Android 7, 11, 14 and 16, and on an iPhone simulator with iOS 26 |
| Phone's keyboard opens without the lock and stays closed with it, also in a dialog. Screenshot is black, software taps are refused, touchscreen taps work, a fake accessibility tool stops the keyboard | Virtual phone with Android 15 |
| Apple's keyboard cannot be used once locked, and keys do not move while the app animates | Automated tests on an iPhone simulator |
| Refusing other companies' keyboards on iPhone | **Not tested.** The app does this with Apple's own switch |
| iPhone recording, mirroring and screenshots | **Only imitated.** The tests send the keyboard the same messages that iOS sends |
| Android casting and "Show taps" | **Only imitated** in automated tests |
| Real Android phone, real iPhone, TalkBack, VoiceOver | **Not tested yet** |
| Independent security test | **Not done yet** |
