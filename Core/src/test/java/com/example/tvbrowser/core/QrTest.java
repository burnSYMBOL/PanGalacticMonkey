package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.decoder.Decoder;

import org.junit.Test;

/** Reads our codes back with ZXing, which phones and shops use. */
public class QrTest {
    private static String read(boolean[][] dots, int smudge) throws Exception {
        BitMatrix m = new BitMatrix(dots.length);
        for (int r = 0; r < dots.length; r++) for (int c = 0; c < dots.length; c++) if (dots[r][c]) m.set(c, r);
        for (int i = 0; i < smudge; i++) m.flip(dots.length - 1 - i, dots.length - 1);
        return new Decoder().decode(m, null).getText();
    }

    @Test
    public void everyLengthReadsBack() throws Exception {
        StringBuilder s = new StringBuilder();
        for (int n = 1; n <= 106; n++) {
            s.append((char) ('!' + n * 37 % 90));
            assertEquals(s.toString(), read(Qr.encode(s.toString()), 0));
        }
        assertThrows(IllegalArgumentException.class, () -> Qr.encode(s + "x"));
    }

    @Test
    public void addressesReadBack() throws Exception {
        for (int i = 0; i < 2000; i++) {
            String a = "http://192.168." + i % 256 + "." + (i * 7 % 256) + ":8765/" + Phone.newCode() + "/";
            assertEquals(a, read(Qr.encode(a), i % 6));
        }
    }
}
