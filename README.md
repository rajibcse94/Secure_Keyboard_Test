# Secure Keypad Demo (Android 11 and newer)

A pretend bank app with fake data and no internet permission. It shows how a financial app can hide a
password or PIN while it is typed, and make a stolen PIN useless.

## Try it

1. Install the APK on a phone with a fingerprint or secure face unlock set up.
2. Log in with the fake password `Demo@123`.
3. Send a fake payment with the fake PIN `482615`, then approve it with your fingerprint or face.
4. Open "Compare with an ordinary PIN screen" and try a screenshot there, then on the secure screen.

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
