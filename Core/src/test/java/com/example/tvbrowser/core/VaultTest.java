package com.example.tvbrowser.core;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.security.GeneralSecurityException;
import java.security.Key;
import java.util.Arrays;

public class VaultTest {
    private static void refuses(Key k, byte[] sealed) {
        try {
            Vault.open(k, sealed);
        } catch (GeneralSecurityException e) {
            return;
        }
        fail("opened");
    }

    @Test public void onlyTheRightPinOpens() throws Exception {
        byte[] salt = Vault.random(16), secret = "pässwörd ' \" \\".getBytes("UTF-8");
        byte[] sealed = Vault.seal(Vault.fromPin("482913", salt), secret);
        assertArrayEquals(secret, Vault.open(Vault.fromPin("482913", salt), sealed));
        refuses(Vault.fromPin("482914", salt), sealed);
        refuses(Vault.fromPin("482913", Vault.random(16)), sealed);
        sealed[sealed.length - 1] ^= 1;
        refuses(Vault.fromPin("482913", salt), sealed);
        refuses(Vault.fromPin("482913", salt), new byte[3]);
    }

    @Test public void theSameTextNeverLooksTheSame() throws Exception {
        Key k = Vault.key(Vault.random(32));
        assertFalse(Arrays.equals(Vault.seal(k, new byte[8]), Vault.seal(k, new byte[8])));
    }

    @Test public void wrongPinsTakeLongerAndLonger() {
        int[] want = {0, 0, 0, 0, 0, 30, 60, 120, 240, 480, 960, 1920, 3600, 3600};
        for (int i = 0; i < want.length; i++) assertEquals(want[i], Vault.pause(i));
        assertEquals(3600, Vault.pause(Integer.MAX_VALUE));
    }
}
