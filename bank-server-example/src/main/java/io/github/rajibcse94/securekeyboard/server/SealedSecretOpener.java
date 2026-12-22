package io.github.rajibcse94.securekeyboard.server;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.MGF1ParameterSpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * The bank's side: opens what the Android or iPhone keyboard sealed. This belongs on the bank's server,
 * never in an app.
 *
 * <p>In production, keep the private key in an HSM and do the opening and the PIN check there, so that the
 * PIN never appears in ordinary server memory. docs/SEALED_FORMAT.md describes the bytes.
 */
public final class SealedSecretOpener {
    public static final int NONCE_BYTES = 16;
    public static final int MAX_CHARACTERS = 32;

    private static final byte FORMAT_VERSION = 1;
    private static final int KEY_ID_BYTES = 8;
    private static final int HEADER_BYTES = 1 + KEY_ID_BYTES;

    private SealedSecretOpener() {}

    /** Which of the bank's keys the phone used. Compare it with {@link #keyIdOf} for each key in use. */
    public static byte[] keyId(byte[] sealed) throws GeneralSecurityException {
        if (sealed.length < HEADER_BYTES || sealed[0] != FORMAT_VERSION) {
            throw new GeneralSecurityException("Unknown format");
        }
        return Arrays.copyOfRange(sealed, 1, HEADER_BYTES);
    }

    public static byte[] keyIdOf(PublicKey bankKey) throws GeneralSecurityException {
        return Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(bankKey.getEncoded()), KEY_ID_BYTES);
    }

    /**
     * Throws unless every character is genuine, in order and sealed with {@code nonce}.
     *
     * @param nonce the one-time number the bank gave this customer for this one entry. Delete it from the
     *     bank's records before calling this, so that the same sealed bytes can never be used twice.
     * @param places the keyboard's maximum length for this entry, such as 3 when 3 PIN digits were asked for
     * @return the typed characters, as ASCII. Fill the array with zeros after use.
     */
    public static byte[] open(byte[] sealed, PrivateKey bankKey, byte[] nonce, int places)
            throws GeneralSecurityException {
        keyId(sealed);
        if (nonce.length != NONCE_BYTES || places < 1 || places > MAX_CHARACTERS) {
            throw new IllegalArgumentException("Unexpected nonce or places");
        }
        int blockBytes = (((RSAPrivateKey) bankKey).getModulus().bitLength() + 7) / 8;
        if (sealed.length != HEADER_BYTES + places * blockBytes) {
            throw new GeneralSecurityException("Unexpected length");
        }
        byte[] secret = new byte[places];
        try {
            int length = 0;
            boolean ended = false;
            for (int position = 0; position < places; position++) {
                byte value = openOne(sealed, HEADER_BYTES + position * blockBytes, blockBytes, bankKey, nonce, position);
                if (value == 0) {
                    ended = true;
                } else if (ended || value < 0x20 || value > 0x7E) {
                    throw new GeneralSecurityException("Unexpected character");
                } else {
                    secret[length++] = value;
                }
            }
            if (length == 0) throw new GeneralSecurityException("Nothing was typed");
            return Arrays.copyOf(secret, length);
        } finally {
            Arrays.fill(secret, (byte) 0);
        }
    }

    private static byte openOne(byte[] sealed, int offset, int size, PrivateKey bankKey, byte[] nonce, int position)
            throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(
                Cipher.DECRYPT_MODE,
                bankKey,
                new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        byte[] plain = cipher.doFinal(sealed, offset, size);
        try {
            boolean genuine = plain.length == NONCE_BYTES + 2
                    && MessageDigest.isEqual(Arrays.copyOf(plain, NONCE_BYTES), nonce)
                    && plain[NONCE_BYTES] == position;
            if (!genuine) throw new GeneralSecurityException("Wrong nonce or position");
            return plain[NONCE_BYTES + 1];
        } finally {
            Arrays.fill(plain, (byte) 0);
        }
    }
}
