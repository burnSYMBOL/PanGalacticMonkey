package com.example.tvbrowser.core;

import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** The ciphers behind saved passwords: AES-GCM, which also notices a wrong key, and keys made from a PIN. */
final class Vault {
    private static final int ROUNDS = 120_000, IV = 12;

    private Vault() {}

    static byte[] random(int bytes) {
        byte[] b = new byte[bytes];
        new SecureRandom().nextBytes(b);
        return b;
    }

    static Key key(byte[] raw) { return new SecretKeySpec(raw, "AES"); }

    /** Slow on purpose, so that trying every PIN takes long. */
    static Key fromPin(String pin, byte[] salt) throws GeneralSecurityException {
        return key(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                .generateSecret(new PBEKeySpec(pin.toCharArray(), salt, ROUNDS, 256)).getEncoded());
    }

    static byte[] seal(Key key, byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key); // the cipher picks a new random IV itself
        byte[] text = c.doFinal(data), all = Arrays.copyOf(c.getIV(), IV + text.length);
        System.arraycopy(text, 0, all, IV, text.length);
        return all;
    }

    /** Throws when the key is wrong or anything was changed. */
    static byte[] open(Key key, byte[] sealed) throws GeneralSecurityException {
        if (sealed.length < IV) throw new GeneralSecurityException("too short");
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, sealed, 0, IV));
        return c.doFinal(sealed, IV, sealed.length - IV);
    }

    /** Seconds to wait after this many wrong PINs in a row. */
    static int pause(int wrong) { return wrong < 5 ? 0 : (int) Math.min(3600, 30L << Math.min(wrong - 5, 10)); }
}
