package io.github.rajibcse94.securekeyboard.server;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import org.junit.Before;
import org.junit.Test;

/** Opens bytes that the iPhone keyboard really made, copied from its test on an iPhone simulator. */
public class SealedSecretOpenerTest {
    private static final int HEADER = 9;
    private static final int BLOCK = 256;
    private static final int PLACES = 6;

    private final byte[] nonce = new byte[16];
    private PrivateKey key;
    private byte[] sealed;

    @Before public void load() throws Exception {
        for (int i = 0; i < nonce.length; i++) nonce[i] = (byte) i;
        key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(read("/test-only-private-key.txt")));
        sealed = read("/sealed-on-ios.txt");
    }

    private static byte[] read(String name) throws Exception {
        try (InputStream in = SealedSecretOpenerTest.class.getResourceAsStream(name)) {
            return Base64.getDecoder().decode(new String(in.readAllBytes(), StandardCharsets.US_ASCII).trim());
        }
    }

    private void assertRefused(byte[] changed) {
        assertThrows(GeneralSecurityException.class, () -> SealedSecretOpener.open(changed, key, nonce, PLACES));
    }

    @Test public void opensWhatTheIphoneKeyboardMade() throws Exception {
        assertEquals("4826", new String(SealedSecretOpener.open(sealed, key, nonce, PLACES), StandardCharsets.US_ASCII));
    }

    @Test public void theKeyIdMatchesTheBanksKey() throws Exception {
        RSAPrivateCrtKey rsa = (RSAPrivateCrtKey) key;
        PublicKey publicKey = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(rsa.getModulus(), rsa.getPublicExponent()));
        assertArrayEquals(SealedSecretOpener.keyIdOf(publicKey), SealedSecretOpener.keyId(sealed));
    }

    @Test public void refusesAnotherNonce() {
        nonce[0]++;
        assertRefused(sealed);
    }

    @Test public void refusesReorderedCharacters() {
        byte[] swapped = sealed.clone();
        System.arraycopy(sealed, HEADER, swapped, HEADER + BLOCK, BLOCK);
        System.arraycopy(sealed, HEADER + BLOCK, swapped, HEADER, BLOCK);
        assertRefused(swapped);
    }

    @Test public void refusesChangedMissingOrExtraBytes() {
        byte[] changed = sealed.clone();
        changed[HEADER + 5]++;
        assertRefused(changed);
        assertRefused(Arrays.copyOf(sealed, sealed.length - BLOCK));
        assertRefused(Arrays.copyOf(sealed, sealed.length + BLOCK));
        assertRefused(new byte[0]);
    }

    @Test public void refusesAnUnknownVersion() {
        byte[] changed = sealed.clone();
        changed[0] = 2;
        assertRefused(changed);
    }
}
