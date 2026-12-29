package com.example.tvbrowser.core;

import java.nio.charset.StandardCharsets;

/** Draws the square code that phones scan. Only what a short address needs: up to 106 bytes, sizes 1 to 5, level L. */
final class Qr {
    private static final int[] DATA = {19, 34, 55, 80, 108}, CHECK = {7, 10, 15, 20, 26};

    private final int size;
    private final boolean[][] dark, fixed;

    /** The dots, by row and column, without a border. */
    static boolean[][] encode(String text) {
        byte[] in = text.getBytes(StandardCharsets.UTF_8);
        int v = 0;
        while (v < DATA.length && DATA[v] < in.length + 2) v++;
        if (v == DATA.length) throw new IllegalArgumentException("too long for this code");
        byte[] words = new byte[DATA[v] + CHECK[v]];
        // Four bits that say "bytes", eight for the length, the text, four of nothing, and then filling.
        words[0] = (byte) (0x40 | in.length >> 4);
        words[1] = (byte) (in.length << 4);
        for (int i = 0; i < in.length; i++) {
            words[i + 1] |= (byte) ((in[i] & 255) >> 4);
            words[i + 2] = (byte) (in[i] << 4);
        }
        for (int i = in.length + 2, k = 0; i < DATA[v]; i++, k++) words[i] = (byte) (k % 2 == 0 ? 0xEC : 0x11);
        check(words, DATA[v], CHECK[v]);

        boolean[][] best = null;
        int least = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            Qr q = new Qr(v + 1);
            q.write(words, mask);
            int bad = q.unevenness();
            if (bad < least) {
                least = bad;
                best = q.dark;
            }
        }
        return best;
    }

    private Qr(int version) {
        size = 17 + 4 * version;
        dark = new boolean[size][size];
        fixed = new boolean[size][size];
        for (int i = 0; i < size; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        square(3, 3, 4);
        square(3, size - 4, 4);
        square(size - 4, 3, 4);
        if (version > 1) square(size - 7, size - 7, 2);
    }

    private void set(int row, int col, boolean on) {
        dark[row][col] = on;
        fixed[row][col] = true;
    }

    /** One of the rings within rings: three big ones in the corners, a small one near the fourth. */
    private void square(int row, int col, int reach) {
        for (int r = -reach; r <= reach; r++) {
            for (int c = -reach; c <= reach; c++) {
                if (row + r < 0 || row + r >= size || col + c < 0 || col + c >= size) continue;
                int ring = Math.max(Math.abs(r), Math.abs(c));
                set(row + r, col + c, reach == 4 ? ring != 2 && ring != 4 : ring != 1);
            }
        }
    }

    private void write(byte[] words, int mask) {
        // Which level and mask this is, with its own check bits, written twice.
        int format = 1 << 3 | mask, rest = format;
        for (int i = 0; i < 10; i++) rest = rest << 1 ^ (rest >> 9) * 0x537;
        int bits = (format << 10 | rest) ^ 0x5412;
        for (int i = 0; i < 15; i++) {
            boolean on = (bits >> i & 1) != 0;
            set(i < 6 ? i : i < 8 ? i + 1 : size - 15 + i, 8, on);
            set(8, i < 8 ? size - 1 - i : i < 9 ? 7 : 14 - i, on);
        }
        set(size - 8, 8, true);

        int bit = 0;
        for (int right = size - 1; right > 0; right -= 2) {
            if (right == 6) right--;
            boolean up = (right + 1 & 2) == 0;
            for (int i = 0; i < size; i++) {
                int r = up ? size - 1 - i : i;
                for (int c = right; c > right - 2; c--) {
                    if (fixed[r][c]) continue;
                    boolean on = bit < words.length * 8 && (words[bit >> 3] >> 7 - (bit & 7) & 1) != 0;
                    bit++;
                    dark[r][c] = on ^ flips(mask, r, c);
                }
            }
        }
    }

    private static boolean flips(int mask, int r, int c) {
        int p = r * c;
        switch (mask) {
            case 0: return (r + c) % 2 == 0;
            case 1: return r % 2 == 0;
            case 2: return c % 3 == 0;
            case 3: return (r + c) % 3 == 0;
            case 4: return (r / 2 + c / 3) % 2 == 0;
            case 5: return p % 2 + p % 3 == 0;
            case 6: return (p % 2 + p % 3) % 2 == 0;
            default: return ((r + c) % 2 + p % 3) % 2 == 0;
        }
    }

    /** Long lines and blocks of one shade are harder to scan. */
    private int unevenness() {
        int sum = 0;
        for (int a = 0; a < size; a++) {
            int row = 0, col = 0;
            for (int b = 1; b < size; b++) {
                row = dark[a][b] == dark[a][b - 1] ? row + 1 : 0;
                col = dark[b][a] == dark[b - 1][a] ? col + 1 : 0;
                sum += (row == 4 ? 3 : row > 4 ? 1 : 0) + (col == 4 ? 3 : col > 4 ? 1 : 0);
                if (a > 0 && row > 0 && dark[a][b] == dark[a - 1][b] && dark[a][b] == dark[a - 1][b - 1]) sum += 3;
            }
        }
        return sum;
    }

    /** Puts the check bytes (Reed-Solomon) behind the data, so that a phone can read a smudged code. */
    private static void check(byte[] words, int data, int count) {
        int[] by = new int[count];
        by[count - 1] = 1;
        for (int i = 0, root = 1; i < count; i++, root = times(root, 2)) {
            for (int j = 0; j < count; j++) by[j] = times(by[j], root) ^ (j + 1 < count ? by[j + 1] : 0);
        }
        int[] rest = new int[count];
        for (int i = 0; i < data; i++) {
            int f = words[i] & 255 ^ rest[0];
            for (int j = 0; j < count; j++) rest[j] = (j + 1 < count ? rest[j + 1] : 0) ^ times(by[j], f);
        }
        for (int i = 0; i < count; i++) words[data + i] = (byte) rest[i];
    }

    private static int times(int a, int b) {
        int z = 0;
        for (int i = 7; i >= 0; i--) z = z << 1 ^ (z >> 7) * 0x11D ^ (b >> i & 1) * a;
        return z;
    }
}
