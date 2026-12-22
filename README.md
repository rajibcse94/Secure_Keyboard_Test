# Secure Keypad Demo (Android 11 and newer)

A pretend bank app with fake data and no internet permission. It shows how a financial app can hide a
password or PIN while it is typed, and make a stolen password or PIN useless.

**New in version 1.4: a keyboard for your own app**

- **The keyboard is now a separate part** that any Android app can add. There is an iPhone version too.
  See [Add the secure keyboard to your app](docs/ADD_TO_YOUR_APP.md).
- **It protects itself**, even if the app around it forgets to.
- **A hacker's app that pretends to be an accessibility tool is refused.** Only tools that came with the phone or from the
  Play Store are trusted.
- **It stops if the phone is set to show where you tap.**
- **The encrypted result is always the same size**, so it does not show how long a password is.

**Version 1.3: a stronger keyboard**

- **The PIN keys move after every digit**, so the place you tap says very little.
- **The bank asks for only 3 of the 6 PIN digits**, such as the 2nd, 4th and 5th. They change after each correct PIN.
- **Every letter and symbol is shuffled** on the password keyboard.
- **What you typed is erased and the keypad closes** if casting, recording, remote control or a covering window starts.
- **A half-typed PIN is erased after 30 seconds**, and a password after 90 seconds.
- **Fake keyboard presses are ignored too.** Version 1.2 ignored only fake taps.

Version 1.2 added 24-hour payment holds, spending limits, a freeze button, automatic logout and security alerts.
Version 1.1 added login without a password, payment without typing a PIN, and encryption of each character.

**[Download the app (APK, 2.2 MB)](download/SecureKeypadDemo.apk?raw=true)** ·
[See the demo](#see-the-demo) · [App screens](#app-screens) · [How the app works](#how-the-app-works) ·
[Install and try it](#install-and-try-it) ·
[What protects what](#what-protects-what) · [From every side](#from-every-side) · [Limits](#limits) · [Build](#build)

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
| Digit positions | Always the same | Shuffled after every digit |
| PIN digits typed | All 6 | Only the 3 the bank asks for |
| Hacker's view of the screen | Everything | Black |
| Needed to pay | PIN only | This phone and a fingerprint or face, with the PIN or without it |
| Large payment to a stranger | Sent at once | Held for 24 hours, can be cancelled |

**Try the simulation yourself:** open [docs/preview.html](docs/preview.html), press the download button
at the top right of the file, then open the downloaded file in any browser.

## App screens

These pictures were drawn by the app's own code in an Android test tool on a computer, not taken on a
phone. On a phone, the secure app is designed to block screenshots of itself.

| 1. Start | 2. Log in without a password | 3. Or with the password |
|---|---|---|
| ![Start screen with a button to log in without a password](docs/images/app-welcome.png) | ![Setup screen explaining that password login will be switched off](docs/images/app-phone-login.png) | ![Password screen with the app's own shuffled keyboard and four dots](docs/images/app-password.png) |

| 4. Home | 5. Fake payment, with or without a PIN | 6. Secure PIN |
|---|---|---|
| ![Home screen with a fake balance](docs/images/app-home.png) | ![Payment form with buttons to continue with a PIN or without one](docs/images/app-payment.png) | ![PIN screen asking for three digits of the PIN, with shuffled digits](docs/images/app-pin.png) |

| 7. Paid without typing a PIN | 8. Thirteen attacks stopped |
|---|---|
| ![Payment approved with no PIN typed or sent](docs/images/app-no-pin.png) | ![Thirteen attacks with the correct password and PIN, all stopped](docs/images/app-attacks.png) |

| 9. Large payment held | 10. Freeze the account | 11. Paused during a call |
|---|---|---|
| ![A payment of 4,000 dollars held for 24 hours with a cancel button](docs/images/app-held.png) | ![Freeze screen with a Freeze now button](docs/images/app-freeze.png) | ![Payment paused because the customer is on a call](docs/images/app-paused.png) |

The app also has an ordinary PIN screen with no protection, so you can compare. It uses the phone's
normal keyboard, which is not in this picture.

<img src="docs/images/app-ordinary.png" width="270" alt="Ordinary PIN screen, unprotected on purpose">

## Checked on a virtual phone

![Four pictures from a virtual Android 15 phone. The owner sees the app, but a screenshot of it is black. A test window covers the unprotected screen, but is hidden on the secure screen.](docs/images/virtual-phone-check.png)

*Android 15 running on a computer, not a real phone.*

## How the app works

![Flowchart from opening the app to logout, with the secure keyboard in detail. The app checks the phone is safe, you log in with fingerprint or face, and you choose a payment. The bank asks for 3 of 6 PIN digits and the app opens its own keyboard. For each digit: you tap, the app checks the tap is safe or erases the typing, the digit is encrypted, and all digits move. Then you approve with fingerprint or face, and the bank checks everything and sends the money or holds it for 24 hours.](docs/images/app-flowchart.png)

Blue steps run in the phone app, yellow steps use the phone's secure hardware, and green steps belong on the
bank's server. In this demo the bank is a pretend one inside the app.

## Install and try it

You need a phone with Android 11 or newer, and a fingerprint or secure face unlock set up.

**If you installed version 1.0, uninstall it first.** Versions 1.1 to 1.3 can be updated directly. If USB debugging is
on, turn it off first, or the app will pause.

1. On the phone, open this page and tap
   **[Download the app](download/SecureKeypadDemo.apk?raw=true)**.
2. Open the downloaded file. If Android asks, allow your browser to install apps, then tap **Install**.
   Android may warn you because the app is not from the Play Store.
3. To try the password keyboard, tap **Log in with the demo password** and type `Demo@123`. The letters are shuffled. Then go back
   to the start.
4. Tap **Log in without a password**, then **Set up and log in**, and use your fingerprint or face.
5. Tap **Send a fake payment**, then **Continue with PIN**, and type only the digits
   it asks for from the fake PIN `482615`. Approve with
   your fingerprint or face.
6. Send another one with **Continue without typing a PIN**. Together they are over $300, so this one is held.
   Cancel it.
7. Tap **See what a hacker with your PIN can do** to watch thirteen attacks get stopped.
8. Go back to the start and try **Freeze my account**. Then tap **Start the demo again**.
9. Open **Compare with an ordinary PIN screen**. Take a screenshot there, then
   try one on the secure screen.

The app is a test build. Turn off the "install apps" permission for your browser afterwards, and
uninstall the app when you are done.

## What protects what

| Threat | Protection | Android version |
|---|---|---|
| Screenshots, recording, casting | `FLAG_SECURE` | All |
| Seeing keys pressed | Own keypad with no highlight, sound or vibration | All |
| Working out the PIN from where you tap | The keys move after every digit | All |
| Working out the password from where you tap | Letters and symbols are shuffled for each password | All |
| Seeing you type the PIN once | Only 3 of 6 digits are asked for, and they change next time | All |
| Starting again until the bank asks for the digits already seen | The same digits are asked for until they are right | All |
| Showing your taps on the screen | The keypad does not open while "Show taps" is on | All |
| Leaving a half-typed PIN on the screen | Erased after 30 seconds (password: 90) | All |
| Someone watching you type the password | Log in without one, so nothing is typed | All |
| Malware reading the app's memory | Each character is encrypted for the bank as it is pressed | All |
| Malicious keyboard | The system keyboard is never opened for a secret | All |
| Windows drawn on top | A covered touch is ignored, what you typed is erased and the keypad closes | All |
| Windows drawn on top | Other apps' overlays are hidden | 12+ |
| Accessibility malware | Keys are hidden from all services | 11 to 13 |
| Accessibility malware | Keys are readable only by declared accessibility tools | 14+ |
| Accessibility malware that claims to be such a tool | The keypad does not open unless the tool came with the phone or from the Play Store | All |
| Someone recording or controlling the phone | The keypad does not open | Service check on all, recording check 15+ |
| A risk that starts while you are typing | What you typed is erased and the app stops | Displays and USB debugging 11+, calls 12+, services 13+, recording 15+ |
| Remote control by software | Taps and key presses that did not come from the touchscreen or a real keyboard are ignored, and typing stops | All |
| Remote control from a computer | The keypad does not open while USB debugging is on | All |
| Scammer on the phone with you | Payments wait until the call ends | All |
| Accessibility malware reading other screens | Every screen is readable only by declared accessibility tools | 14+ |
| Phone left unlocked | Logged out after two minutes, or when you leave the app | All |
| Being tricked into a large payment | Held for 24 hours, can be cancelled | All |
| Splitting a large payment into small ones | Small payments are added up | All |
| New phone or fingerprint added by the hacker | Old approval key is cancelled, then every payment is held for 24 hours | All |
| Guessing the password or PIN | Locked after 5 wrong passwords or 3 wrong PINs | All |
| Phone stolen | Freeze the account | All |
| Stolen password | Refused once login without a password is set up | All |
| Stolen PIN | Bank also needs this phone's hardware key and a fresh fingerprint or face | All |

## From every side

| Who | What they try or need | What happens |
|---|---|---|
| Hacker watching the screen | Read the PIN or password | Black screen, nothing lights up, keys move after every digit |
| Malware on the phone | Read keys, tap buttons, cover the screen | Screens hidden, software taps and covered taps ignored |
| Hacker who knows everything | Pay with the correct PIN | Needs your phone and finger, then limits and the 24-hour hold |
| Scammer on a call | Talk you into paying | Payments wait until the call ends, large ones are held |
| Thief with your phone | Use the open app, add a fingerprint | Logged out, key cancelled, payments held, account frozen |
| Honest customer | Pay a normal bill | Known recipients are paid at once, up to the daily limit |
| Blind customer | Pay without the keypad | Fingerprint or face, small amounts at once |
| Bank | Trust nothing the phone says | The bank side checks every rule again |

## Limits

- **Not yet checked on a real phone.** On a virtual Android 15 phone, screenshots were black, a test spying app
  could read nothing, its covering window was hidden, a software tap was ignored and the password time limit worked.
  Fingerprint or face approval, the hardware key and the PIN keypad were checked only by automated tests.
- **The payment rules are the strongest part, and they belong on the bank's server.** Here they run inside the
  app, so they only show the idea. They are forgotten when the app closes and they trust the phone's clock.
- **Some money can still be lost.** Up to $300 a day can leave at once, or up to $5,000 a day to recipients you
  have paid before. A held payment is sent if nobody cancels it in 24 hours.
- **Warning signs can be missed.** A computer or a rooted phone can fake finger taps, and before Android 15 the
  app cannot tell that the screen is being recorded. It still asks Android to block the recording.
- **Some honest people will be stopped,** such as those with USB debugging on or who are on a call.
- On a rooted or fully compromised phone, no app can guarantee that typing stays hidden.
- **Login without a password is a stand-in, not a real passkey.** It works in a similar way, but a real
  passkey needs the bank's own website and server
  ([Android's requirements](https://developer.android.com/identity/credential-manager/prerequisites)).
  This app has no internet connection. The setup lasts until the app is closed.
- **Blind customers:** on Android 11 to 13 the keypad still does not work with TalkBack, but they can now
  log in and pay without it. They need a fingerprint or secure face unlock. This has not yet been tried
  with TalkBack on a real phone.
- **Paying without a PIN is one check fewer.** Anyone whose fingerprint or face is saved on the phone could
  approve up to $300 a day at once. A real bank should let each customer choose.
- **Asking for 3 digits hides the PIN but makes one guess easier.** A guess is right 1 time in 1,000 instead of
  1 in 1,000,000. The PIN still locks after 3 wrong tries, and only the registered phone can try. A hacker who
  watches several payments can still collect all 6 digits.
- **Shuffled keys are slower to use.** If a screen reader is on, the PIN keys move only once for each PIN. On the
  password keyboard the letters stay in place until the password is finished, so repeated letters could show.
- **Encrypting each character shortens the risk but cannot remove it.** The character still exists for a
  moment while its key is pressed, and Android may leave small traces in memory.
- A real bank must keep `DemoBank` on its server, check key attestation and device integrity, verify
  identity before registering a phone, send alerts to another device, and have the whole design independently security tested.

## Build

Needs JDK 17+, and the Android SDK (platform 36, build tools 36.0.0).

    ./gradlew :bank-server-example:test :securekeyboard:testDebugUnitTest :app:testDebugUnitTest :app:assembleRelease

With a phone or emulator connected, `./gradlew :securekeyboard:connectedAndroidTest` checks the keyboard on it. The iPhone
keyboard is tested with Xcode, and GitHub runs all the tests except the connected ones on every push.

The APK is written to `app/build/outputs/apk/release/`. It is signed with the test key in `~/.android/debug.keystore`
and is closed to debuggers. A real app needs its own private key.

## What is in this repository

| Path | What it is |
|---|---|
| `download/SecureKeypadDemo.apk` | The app, ready to install |
| `docs/preview.html` | The browser simulation |
| `docs/images/` | The pictures on this page |
| `securekeyboard/` | **The Android keyboard**, ready to add to an app |
| `ios/SecureKeyboard/` | **The iPhone keyboard**, ready to add to an app |
| `bank-server-example/` | How the bank's server opens what was typed |
| `docs/ADD_TO_YOUR_APP.md` | How to add the keyboard, and what it can and cannot protect |
| `app/src/main/.../ui` | The demo app's screens |
| `app/src/main/.../security` | The phone's key |
| `app/src/main/.../bank` | The pretend bank and the attack demonstration |
| `app/src/test` | Automated tests |
