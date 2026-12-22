# Secure Keypad Demo (Android 11 and newer)

A pretend bank app with fake data and no internet permission. It shows how a financial app can hide a
password or PIN while it is typed, and make a stolen PIN useless.

**[Download the app (APK, 2.6 MB)](download/SecureKeypadDemo.apk?raw=true)** ·
[See the demo](#see-the-demo) · [App screens](#app-screens) · [Install and try it](#install-and-try-it) ·
[What protects what](#what-protects-what) · [Limits](#limits) · [Build](#build)

> Never type a real password or PIN into this demo. Use only the fake ones below.

## See the demo

The left phone is yours. The right phone is what a hacker watching your screen gets. First an ordinary
app, then a secure app.

![Simulation: in the ordinary app the hacker captures the PIN 482615. In the secure app the hacker sees a black screen and captures nothing.](docs/images/simulation.gif)

*This is a browser simulation, not a recording of a real phone.*

| | Ordinary app | Secure app |
|---|---|---|
| Pressed key | Lights up | Looks the same as every other key |
| Last digit typed | Shows for a moment | Always hidden |
| Digit positions | Always the same | Shuffled every time |
| Hacker's view of the screen | Everything | Black |
| Needed to pay | PIN only | PIN, this phone, and a fingerprint or face |

**Try the simulation yourself:** open [docs/preview.html](docs/preview.html), press the download button
at the top right of the file, then open the downloaded file in any browser.

## App screens

These pictures were drawn by the app's own code in an Android test tool on a computer, not taken on a
phone. On a phone, the secure app is designed to block screenshots of itself.

| 1. Start | 2. Password | 3. Home |
|---|---|---|
| ![Start screen with the fake password and PIN](docs/images/app-welcome.png) | ![Password screen with the app's own keyboard and four dots](docs/images/app-password.png) | ![Home screen with a fake balance](docs/images/app-home.png) |

| 4. Fake payment | 5. Secure PIN | 6. Stolen PIN blocked |
|---|---|---|
| ![Payment form](docs/images/app-payment.png) | ![PIN screen with shuffled digits and three dots](docs/images/app-pin.png) | ![Three attacks with the correct PIN, all blocked](docs/images/app-attacks.png) |

The app also has an ordinary PIN screen with no protection, so you can compare. It uses the phone's
normal keyboard, which is not in this picture.

<img src="docs/images/app-ordinary.png" width="270" alt="Ordinary PIN screen, unprotected on purpose">

## Install and try it

You need a phone with Android 11 or newer, and a fingerprint or secure face unlock set up.

1. On the phone, open this page and tap
   **[Download the app](download/SecureKeypadDemo.apk?raw=true)**.
2. Open the downloaded file. If Android asks, allow your browser to install apps, then tap **Install**.
   Android may warn you because the app is not from the Play Store.
3. Tap **Log in** and type the fake password `Demo@123`.
4. Tap **Send a fake payment**, then **Continue**, and type the fake PIN `482615`.
5. Approve with your fingerprint or face.
6. Tap **See what a hacker with your PIN can do** to watch three attacks get blocked.
7. Go back to the start and open **Compare with an ordinary PIN screen**. Take a screenshot there, then
   try one on the secure screen.

The app is a test build. Turn off the "install apps" permission for your browser afterwards, and
uninstall the app when you are done.

## What protects what

| Threat | Protection | Android version |
|---|---|---|
| Screenshots, recording, casting | `FLAG_SECURE` | All |
| Seeing keys pressed | Own keypad with no highlight, sound or vibration, and shuffled digits | All |
| Malicious keyboard | The system keyboard is never opened for a secret | All |
| Windows drawn on top | Covered touches are ignored | All |
| Windows drawn on top | Other apps' overlays are hidden | 12+ |
| Accessibility malware | Keys are hidden from all services | 11 to 13 |
| Accessibility malware | Keys are readable only by declared accessibility tools | 14+ |
| Someone recording or controlling the phone | The keypad does not open | Service check 12+, recording check 15+ |
| Stolen PIN | Bank also needs this phone's hardware key and a fresh fingerprint or face | All |

## Limits

- This demo has not yet been checked on a real phone. Fingerprint or face approval, the hardware key and
  black screenshots still need that check.
- On a rooted or fully compromised phone, no app can guarantee that typing stays hidden.
- On Android 11 to 13 the keypad does not work with TalkBack. A real app needs another safe route for
  blind customers.
- Password letters keep their usual places. Only digits are shuffled.
- The PIN is held in memory until OK is pressed, then encrypted and erased.
- A real bank must keep `DemoBank` on its server, check key attestation and device integrity, verify
  identity before registering a phone, and have the whole design independently security tested.

## Build

Needs JDK 17+, and the Android SDK (platform 36, build tools 36.0.0).

    ./gradlew :app:testDebugUnitTest :app:assembleDebug

The APK is written to `app/build/outputs/apk/debug/`.

## What is in this repository

| Path | What it is |
|---|---|
| `download/SecureKeypadDemo.apk` | The app, ready to install |
| `docs/preview.html` | The browser simulation |
| `docs/images/` | The pictures on this page |
| `app/src/main/.../ui` | The screens and the secure keypad |
| `app/src/main/.../security` | Screen protection, encryption and the phone's key |
| `app/src/main/.../bank` | The pretend bank and the attack demonstration |
| `app/src/test` | Automated tests |
