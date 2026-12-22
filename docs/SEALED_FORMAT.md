# What the keyboard gives to the bank

The Android and iPhone keyboards make exactly the same bytes. `bank-server-example` opens them in Java.

| Bytes | What |
|---|---|
| 1 | Format version, now `1` |
| 8 | Key ID: the first 8 bytes of SHA-256 of the bank's public key (DER, SubjectPublicKeyInfo) |
| places × key size | One RSA block for each place, 256 bytes each for a 2048-bit key |

`places` is the keyboard's `maxLength`. Every place is always sent, so the size does not show how long a password is.

Each block is RSA-OAEP with SHA-256, MGF1 with SHA-256 and an empty label. Inside it are 18 bytes:

| Bytes | What |
|---|---|
| 16 | The bank's one-time number (nonce) |
| 1 | Position, from 0 |
| 1 | The character in ASCII, or `0` for an unused place |

## What the bank must do

1. Make a new random 16-byte nonce for each entry. Remember which customer, purpose (login, payment, PIN change) and
   `places` it is for. Let it expire after about two minutes.
2. When the bytes come back, delete the nonce first, so that nobody can send the same bytes twice.
3. Refuse the bytes unless the length, nonce and positions are right. Empty places may only come at the end.
4. Compare the PIN inside an HSM. Count wrong tries for each customer on the server, and lock after a few.
5. Give the same answer for every kind of failure, and never write the bytes to a log.
