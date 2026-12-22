# Secure Keyboard

A keyboard that lives inside a financial app, on Android and iPhone. The app uses no other keyboard, and a hacker who
watches or controls the phone does not see which keys are pressed for a PIN, password or OTP.

**[Download the Android demo (APK, 2.2 MB)](download/SecureKeyboardDemo.apk?raw=true)** ·
**[Add the keyboard to your app](docs/ADD_TO_YOUR_APP.md)** · [How it works](#how-it-works) · [Limits](#limits)

> This is a demo. Never type a real PIN or password into it.

## See the demo

First an ordinary app, then the secure keyboard. The right phone is what a hacker sees.

![Simulation: in the ordinary app the hacker captures the PIN 482615. With the secure keyboard the hacker sees a black screen and captures nothing.](docs/images/simulation.gif)

*This is a browser simulation of Android, not a recording of a real phone. To try it yourself, open [preview.html](docs/preview.html),
download the file, and open it in any browser.*

## The Android demo app

| 1. Start | 2. Type a PIN | 3. What the bank gets |
|---|---|---|
| ![Start screen with buttons to type a PIN or a password](docs/images/app-start.png) | ![PIN screen with digits in new places and dots for what was typed](docs/images/app-pin.png) | ![Result screen: the PIN was correct and only encrypted text left the keyboard](docs/images/app-result.png) |

| Password | Ordinary text, such as a name | Another keyboard cannot open | If something is wrong |
|---|---|---|---|
| ![Password screen with letters in their normal places](docs/images/app-password.png) | ![A name typed with the app's own keyboard](docs/images/app-text.png) | ![A normal text box that opens no keyboard when tapped](docs/images/app-other.png) | ![The keyboard closed and the screen explains why](docs/images/app-stopped.png) |

*Drawn by the app's own code on a computer, not taken on a phone. On a phone the keyboard blocks screenshots.*

The iPhone keyboard looks almost the same:

![The iPhone PIN keyboard and password keyboard](docs/images/ios-keyboard.png)

## The rules of this keyboard

| Rule | Android | iPhone |
|---|---|---|
| **Only this app can use it.** Other apps on the phone cannot see or choose it | Yes | Yes |
| **This app opens no other keyboard,** for a PIN or for ordinary text | Yes. Android itself is told not to open one | Yes. Other companies' keyboards are refused, and Apple's is closed as soon as it tries to open |
| **No themes, animations or add-ons.** The look is fixed and there is nothing to install | Yes | Yes |
| **Nothing shows which key you press.** No key lights up, grows, moves, sounds or vibrates, and no character appears. You see only a dot | Yes | Yes |
| **No screenshots** | Yes. The picture is black or refused | **Apple does not allow blocking.** The picture shows the keys but not which ones you pressed, and what you typed is erased |

The dots stay, because without them you could not tell whether a tap worked. They show how many characters were typed, not
which ones. For a blind customer who uses a screen reader, the phone says the keys aloud, so they should use earphones.

## Easy to use

- **One new thing to learn:** the PIN digits are in new places each time. They stay still while you type.
- **Letters are in their normal places,** so a password is as easy to type as usual.
- **Take your time.** Typing is erased only after 30 seconds without a tap.
- **If the keyboard closes,** it says why and what to do, with a "Try again" button.

An app can choose the **strongest mode** instead. PIN digits then move after every tap and letters are mixed up. It is slower to
use, and helps only against someone who can tell where your finger lands but cannot see the screen.

## How it works

![Flowchart. The bank sends a one-time number. The app checks that it is safe to type and opens its own keyboard, the only one that can open in the app. For each key: you tap, the app checks again, and the key is encrypted. Then your fingerprint or face approves, and the bank checks everything. A red box shows where typing stops.](docs/images/flowchart.png)

## Install the demo

You need Android 11 or newer.

1. On the phone, tap **[Download the demo](download/SecureKeyboardDemo.apk?raw=true)** and open the file.
2. If Android asks, allow your browser to install apps, then tap **Install**. Android may warn you, because the app is not
   from the Play Store.
3. Tap **Type a PIN** and type the pretend PIN `482615`. Then approve with your fingerprint or face.
4. Try to take a screenshot while the keyboard is open.
5. Tap **Try to open another keyboard**, then tap the text box. No keyboard opens.

If USB debugging is on, the keyboard stays closed and tells you to turn it off. If you installed version 1.0, uninstall it first.

## Limits

- **Not yet tested on a real phone,** and not yet checked by an independent security company. Both are needed before real
  customers use it.
- **iPhone screenshots cannot be blocked.** They show the keys, but not which one was tapped. While the screen is recorded or
  shared, the keys disappear. An iPhone app cannot know that iPhone Mirroring to a Mac is on.
- **English letters, digits and common symbols only.** Because no other keyboard can open, other languages need to be added first.
- **A keyboard connected by Bluetooth or cable** cannot type a PIN or password. It can type in an ordinary text box, unless the app
  uses the box shown in the guide.
- **On a fully hacked phone** (rooted or jailbroken), no keyboard can promise that typing stays hidden. The bank must also check the phone.
- **In easy mode, letters keep their normal places.** Someone who can tell where your finger lands, but cannot see the screen, could work
  out a password. For a PIN they learn only whether a digit was repeated.
- **Blind customers:** on Android 13 and older the keyboard does not work with TalkBack, so the app must offer another way, such as a
  fingerprint.
- **Someone standing next to you** can still see your finger and the screen.
- The demo's bank is a pretend one inside the app. A real bank's server must do the checking and lock the account after a few
  wrong tries.

## Build and test

Needs JDK 17+ and the Android SDK (platform 36).

    ./gradlew :bank-server-example:test :securekeyboard:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease

With a phone or emulator connected, `./gradlew :securekeyboard:connectedAndroidTest` checks the keyboard on it. GitHub runs
the other Android tests and the iPhone tests on every push. The demo is signed with a test key. A real app needs its own.

## What is in this repository

| Path | What it is |
|---|---|
| `securekeyboard/` | The Android keyboard, ready to add to an app |
| `ios/SecureKeyboard/` | The iPhone keyboard, ready to add to an app |
| `bank-server-example/` | How the bank's server opens what was typed |
| `app/` | The Android demo app |
| `docs/ADD_TO_YOUR_APP.md` | How to add the keyboard, and what it protects on each phone |
| `docs/SEALED_FORMAT.md` | The exact format, for the bank's developers |
| `download/` | The demo app, ready to install |
