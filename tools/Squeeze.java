import com.android.apksig.ApkSignerEngine;
import com.android.apksig.DefaultApkSignerEngine;
import com.android.apksig.util.DataSources;

import java.io.*;
import java.nio.ByteBuffer;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.zip.*;

/**
 * Packs the files in an app again, as small as the usual zip format allows, and changes nothing in them.
 * Ordinary tools stop at a good match for each repeated piece of text; this looks for the cheapest way through the
 * whole file, over and over, the way Google's Zopfli does. Every file is unpacked and compared before it is written.
 *
 * It also signs the app, with the library that Google's apksigner is made of. That tool itself would first fill the
 * app up to a multiple of 4096 bytes.
 *
 * Usage: java -cp .../build-tools/36.0.0/lib/apksigner.jar tools/Squeeze.java key.keystore oldest-android in.apk out.apk [in.apk out.apk ...]
 * Large files that are the same in several apps are only worked on once.
 */
final class Squeeze {
    static final int[] LEN_BASE = new int[29], LEN_BITS = new int[29], DIST_BASE = new int[30], DIST_BITS = new int[30];
    static final int[] LEN_SYM = new int[259], DIST_SYM = new int[32769];
    static final int[] ORDER = {16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15};

    static {
        for (int i = 0, b = 3; i < 28; i++) { LEN_BITS[i] = i < 8 ? 0 : i / 4 - 1; LEN_BASE[i] = b; b += 1 << LEN_BITS[i]; }
        LEN_BASE[28] = 258;
        for (int i = 0, b = 1; i < 30; i++) { DIST_BITS[i] = i < 4 ? 0 : i / 2 - 1; DIST_BASE[i] = b; b += 1 << DIST_BITS[i]; }
        for (int i = 0; i < 29; i++) for (int l = LEN_BASE[i]; l < 259; l++) LEN_SYM[l] = i;
        for (int i = 0; i < 30; i++) for (int d = DIST_BASE[i]; d <= 32768; d++) DIST_SYM[d] = i;
    }

    // ---- writing bits ----

    static final class Bits {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        long hold; int n;
        void put(int v, int bits) {
            hold |= (long) v << n;
            for (n += bits; n >= 8; n -= 8) { out.write((int) hold); hold >>>= 8; }
        }
        void code(int code, int bits) { put(Integer.reverse(code) >>> 32 - bits, bits); }
        byte[] done() { if (n > 0) out.write((int) hold); return out.toByteArray(); }
    }

    /** The best lengths of codes that stay within a limit (the package-merge method). */
    static int[] lengths(int[] freq, int limit) {
        int[] len = new int[freq.length];
        List<Integer> syms = new ArrayList<>();
        for (int i = 0; i < freq.length; i++) if (freq[i] > 0) syms.add(i);
        if (syms.isEmpty()) return len;
        if (syms.size() == 1) { len[syms.get(0)] = 1; return len; }
        syms.sort(Comparator.comparingInt(i -> freq[i]));
        class Pack { long w; int sym = -1; Pack a, b; }
        List<Pack> last = new ArrayList<>();
        for (int level = 0; level < limit; level++) {
            List<Pack> now = new ArrayList<>();
            for (int s : syms) { Pack p = new Pack(); p.w = freq[s]; p.sym = s; now.add(p); }
            for (int i = 0; i + 1 < last.size(); i += 2) { Pack p = new Pack(); p.a = last.get(i); p.b = last.get(i + 1); p.w = p.a.w + p.b.w; now.add(p); }
            now.sort(Comparator.comparingLong(p -> p.w));
            last = now;
        }
        Deque<Pack> todo = new ArrayDeque<>(last.subList(0, 2 * syms.size() - 2));
        while (!todo.isEmpty()) { Pack p = todo.pop(); if (p.sym >= 0) len[p.sym]++; else { todo.push(p.a); todo.push(p.b); } }
        return len;
    }

    static int[] codes(int[] len) {
        int[] code = new int[len.length];
        for (int l = 1, c = 0; l < 16; l++, c <<= 1) for (int i = 0; i < len.length; i++) if (len[i] == l) code[i] = c++;
        return code;
    }

    /** The table of code lengths at the start of a block. Returns its size; writes it when there is somewhere to. */
    static int table(int[] ll, int[] dl, Bits to) {
        int best = Integer.MAX_VALUE, bestWay = 0;
        for (int way = 0; way < 8; way++) { int s = table(ll, dl, null, way); if (s < best) { best = s; bestWay = way; } }
        if (to != null) table(ll, dl, to, bestWay);
        return best;
    }

    static int table(int[] ll, int[] dl, Bits to, int way) {
        int nl = 286, nd = 30;
        while (nl > 257 && ll[nl - 1] == 0) nl--;
        while (nd > 1 && dl[nd - 1] == 0) nd--;
        int[] all = new int[nl + nd];
        System.arraycopy(ll, 0, all, 0, nl);
        System.arraycopy(dl, 0, all, nl, nd);
        List<int[]> runs = new ArrayList<>();
        for (int i = 0; i < all.length; ) {
            int v = all[i], n = 1;
            while (i + n < all.length && all[i + n] == v) n++;
            i += n;
            if (v == 0) {
                while (n >= 11 && (way & 1) == 0) { int k = Math.min(n, 138); runs.add(new int[]{18, k - 11, 7}); n -= k; }
                while (n >= 3 && (way & 2) == 0) { int k = Math.min(n, 10); runs.add(new int[]{17, k - 3, 3}); n -= k; }
            } else if (n >= 4 && (way & 4) == 0) {
                runs.add(new int[]{v, 0, 0});
                n--;
                while (n >= 3) { int k = Math.min(n, 6); if (n - k > 0 && n - k < 3 && n >= 6) k = Math.max(3, n - 3); runs.add(new int[]{16, k - 3, 2}); n -= k; }
            }
            while (n-- > 0) runs.add(new int[]{v, 0, 0});
        }
        int[] f = new int[19];
        for (int[] r : runs) f[r[0]]++;
        int[] cl = lengths(f, 7), cc = codes(cl);
        int nc = 19;
        while (nc > 4 && cl[ORDER[nc - 1]] == 0) nc--;
        int size = 14 + 3 * nc;
        for (int[] r : runs) size += cl[r[0]] + r[2];
        if (to != null) {
            to.put(nl - 257, 5); to.put(nd - 1, 5); to.put(nc - 4, 4);
            for (int i = 0; i < nc; i++) to.put(cl[ORDER[i]], 3);
            for (int[] r : runs) { to.code(cc[r[0]], cl[r[0]]); if (r[2] > 0) to.put(r[1], r[2]); }
        }
        return size;
    }

    // ---- choosing what to repeat ----

    final byte[] d;
    /** For every place, pairs of length and distance: the nearest match for each length worth knowing. */
    final int[][] found;

    Squeeze(byte[] data) {
        d = data;
        found = new int[d.length][];
        int[] head = new int[1 << 16], prev = new int[d.length];
        Arrays.fill(head, -1);
        int[] buf = new int[600];
        for (int i = 0; i < d.length; i++) {
            int n = 0;
            if (i + 2 < d.length) {
                int h = ((d[i] & 255) << 8 ^ (d[i + 1] & 255) << 4 ^ (d[i + 2] & 255) * 0x9E5) & 0xFFFF, best = 2;
                int max = Math.min(258, d.length - i);
                int tries = d.length > 1 << 20 ? 1500 : 32768; // or tables of numbers in large files would take minutes
                for (int j = head[h]; j >= 0 && i - j <= 32768 && best < max && tries-- > 0; j = prev[j]) {
                    if (d[j + best] != d[i + best]) continue;
                    int l = 0;
                    while (l < max && d[j + l] == d[i + l]) l++;
                    if (l > best) { best = l; buf[n++] = l; buf[n++] = i - j; }
                }
                prev[i] = head[h];
                head[h] = i;
            }
            found[i] = Arrays.copyOf(buf, n);
        }
    }

    /** The cheapest way from one place to another, by these prices. Gives lengths (1 for a plain byte) and distances. */
    int[][] path(int from, int to, double[] lp, double[] dp) {
        int n = to - from;
        double[] cost = new double[n + 1];
        int[] len = new int[n + 1], dist = new int[n + 1];
        Arrays.fill(cost, 1e30);
        cost[0] = 0;
        double[] lc = new double[259];
        for (int l = 3; l < 259; l++) lc[l] = lp[257 + LEN_SYM[l]] + LEN_BITS[LEN_SYM[l]];
        for (int i = 0; i < n; i++) {
            double c = cost[i] + lp[d[from + i] & 255];
            if (c < cost[i + 1]) { cost[i + 1] = c; len[i + 1] = 1; dist[i + 1] = 0; }
            int l = 3;
            int[] m = found[from + i];
            for (int k = 0; k < m.length; k += 2) {
                int q = m[k + 1], s = DIST_SYM[q];
                double base = cost[i] + dp[s] + DIST_BITS[s];
                for (int top = Math.min(m[k], n - i); l <= top; l++) {
                    double e = base + lc[l];
                    if (e < cost[i + l]) { cost[i + l] = e; len[i + l] = l; dist[i + l] = q; }
                }
            }
        }
        int count = 0;
        for (int i = n; i > 0; i -= len[i]) count++;
        int[][] steps = new int[2][count];
        for (int i = n; i > 0; i -= len[i]) { steps[0][--count] = len[i]; steps[1][count] = dist[i]; }
        return steps;
    }

    static final class Block { int from, to; int[][] steps; int[] ll, dl; long size; }

    int[][] count(int from, int[][] steps) {
        int[] lf = new int[286], df = new int[30];
        lf[256] = 1;
        for (int i = 0, p = from; i < steps[0].length; p += steps[0][i++]) {
            if (steps[1][i] == 0) lf[d[p] & 255]++;
            else { lf[257 + LEN_SYM[steps[0][i]]]++; df[DIST_SYM[steps[1][i]]]++; }
        }
        return new int[][]{lf, df};
    }

    Block measure(int from, int to, int[][] steps) {
        Block b = new Block();
        b.from = from; b.to = to; b.steps = steps;
        int[][] f = count(from, steps);
        b.ll = lengths(f[0], 15); b.dl = lengths(f[1], 15);
        // Some old unpackers want at least two distances.
        int used = 0;
        for (int l : b.dl) if (l > 0) used++;
        for (int i = 0; used < 2; i++) if (b.dl[i] == 0) { b.dl[i] = 1; used++; }
        b.size = 3 + table(b.ll, b.dl, null);
        for (int i = 0; i < 286; i++) b.size += (long) f[0][i] * (b.ll[i] + (i > 256 ? LEN_BITS[i - 257] : 0));
        for (int i = 0; i < 30; i++) b.size += (long) f[1][i] * (b.dl[i] + DIST_BITS[i]);
        return b;
    }

    static double[] prices(int[] f, Random r) {
        double sum = 0;
        double[] p = new double[f.length];
        int[] g = f.clone();
        if (r != null) for (int i = 0; i < g.length; i++) if (r.nextInt(3) == 0) g[i] = f[r.nextInt(f.length)];
        for (int x : g) sum += x;
        for (int i = 0; i < p.length; i++) p[i] = Math.log((sum + 1) / Math.max(g[i], .6)) / Math.log(2);
        return p;
    }

    /** Finds a way, sees what the codes for it cost, and looks again with those prices until it stops getting better. */
    Block optimise(int from, int to, int rounds) {
        double[] lp = new double[286], dp = new double[30];
        Arrays.fill(lp, 8.5);
        for (int i = 257; i < 286; i++) lp[i] = 7;
        Arrays.fill(dp, 5);
        Block best = null;
        Random r = new Random(1);
        long before = 0;
        double[] lastL = null, lastD = null;
        boolean shaken = false;
        for (int i = 0; i < rounds; i++) {
            Block b = measure(from, to, path(from, to, lp, dp));
            if (best == null || b.size < best.size) best = b;
            int[][] f = count(from, b.steps);
            boolean stuck = b.size == before;
            if (stuck) { f = count(from, best.steps); shaken = true; }
            lp = prices(f[0], stuck ? r : null);
            dp = prices(f[1], stuck ? r : null);
            if (shaken && !stuck && lastL != null) {
                for (int k = 0; k < 286; k++) lp[k] = (lp[k] + lastL[k]) / 2;
                for (int k = 0; k < 30; k++) dp[k] = (dp[k] + lastD[k]) / 2;
            }
            lastL = lp; lastD = dp;
            before = b.size;
        }
        return best;
    }

    /** The best blocks for everything from this place on. What lies before it can still be repeated. */
    Block[] plan(int start, int rounds) {
        // Cut into many pieces, then join neighbours for as long as that saves room.
        int piece = Math.max(1024, (d.length - start) / 48);
        List<Block> blocks = new ArrayList<>();
        for (int i = start; i < d.length; i += piece) blocks.add(optimise(i, Math.min(d.length, i + piece), 4));
        while (blocks.size() > 1) {
            Block[] joined = new Block[blocks.size() - 1];
            java.util.stream.IntStream.range(0, joined.length).parallel().forEach(i -> joined[i] = join(blocks.get(i), blocks.get(i + 1)));
            int at = -1;
            long most = 0;
            for (int i = 0; i < joined.length; i++) {
                long saved = blocks.get(i).size + blocks.get(i + 1).size - joined[i].size;
                if (saved > most) { most = saved; at = i; }
            }
            if (at < 0) break;
            blocks.set(at, joined[at]);
            blocks.remove(at + 1);
        }
        return blocks.parallelStream().map(b -> { Block x = optimise(b.from, b.to, rounds); return x.size < b.size ? x : b; }).toArray(Block[]::new);
    }

    static final int PART = 4 << 20, WINDOW = 32768;

    /** Files of many megabytes go through in parts, each of which sees the end of the one before. */
    static byte[] pack(byte[] all) {
        int parts = Math.max(1, (all.length + PART - 1) / PART);
        Bits out = new Bits();
        // A few at a time: finding every repeat takes some fifty times the room of the part itself.
        int atOnce = Math.max(1, (int) (Runtime.getRuntime().maxMemory() / (400L << 20)));
        for (int from = 0; from < parts; from += atOnce) {
            Squeeze[] of = new Squeeze[Math.min(atOnce, parts - from)];
            Block[][] done = new Block[of.length][];
            int first = from;
            java.util.stream.IntStream.range(0, of.length).parallel().forEach(i -> {
                int at = (first + i) * PART, seen = Math.min(at, WINDOW);
                of[i] = new Squeeze(Arrays.copyOfRange(all, at - seen, Math.min(all.length, at + PART)));
                done[i] = of[i].plan(seen, parts > 1 ? 3 : all.length > 1 << 20 ? 15 : 60);
                Arrays.fill(of[i].found, null);
            });
            for (int i = 0; i < of.length; i++) of[i].write(done[i], first + i == parts - 1, out);
        }
        return out.done();
    }

    void write(Block[] done, boolean end, Bits out) {
        for (int i = 0; i < done.length; i++) {
            Block b = done[i];
            out.put(end && i == done.length - 1 ? 1 : 0, 1);
            out.put(2, 2);
            table(b.ll, b.dl, out);
            int[] lc = codes(b.ll), dc = codes(b.dl);
            for (int k = 0, p = b.from; k < b.steps[0].length; p += b.steps[0][k++]) {
                int l = b.steps[0][k], q = b.steps[1][k];
                if (q == 0) { out.code(lc[d[p] & 255], b.ll[d[p] & 255]); continue; }
                int s = LEN_SYM[l], t = DIST_SYM[q];
                out.code(lc[257 + s], b.ll[257 + s]);
                if (LEN_BITS[s] > 0) out.put(l - LEN_BASE[s], LEN_BITS[s]);
                out.code(dc[t], b.dl[t]);
                if (DIST_BITS[t] > 0) out.put(q - DIST_BASE[t], DIST_BITS[t]);
            }
            out.code(lc[256], b.ll[256]);
        }
    }

    Block join(Block a, Block b) {
        int[][] s = new int[2][];
        for (int i = 0; i < 2; i++) {
            s[i] = Arrays.copyOf(a.steps[i], a.steps[i].length + b.steps[i].length);
            System.arraycopy(b.steps[i], 0, s[i], a.steps[i].length, b.steps[i].length);
        }
        return measure(a.from, b.to, s);
    }

    static byte[] unpack(byte[] packed, int size) throws Exception {
        Inflater i = new Inflater(true);
        i.setInput(packed);
        byte[] out = new byte[size + 1];
        int n = 0, k;
        while ((k = i.inflate(out, n, out.length - n)) > 0) n += k;
        if (!i.finished()) throw new IOException("not complete");
        i.end();
        return Arrays.copyOf(out, n);
    }

    /** Every file starts with these. The date is 1 January 1981, as the Android tools write it. */
    private final static class Zip {
        static final Map<String, byte[]> ready = new HashMap<>();
        final ByteArrayOutputStream body = new ByteArrayOutputStream(), index = new ByteArrayOutputStream();
        int count;

        void add(String file, byte[] d, boolean pack) throws Exception {
            byte[] packed = d, name = file.getBytes("UTF-8");
            String same = d.length + "-" + Arrays.hashCode(d) + "-" + check(d);
            if (pack && ready.containsKey(same)) packed = ready.get(same);
            else if (pack && d.length > 0) {
                byte[] p = pack(d);
                if (!Arrays.equals(unpack(p, d.length), d)) throw new IOException("wrong: " + file);
                Deflater z = new Deflater(9, true);
                z.setInput(d);
                z.finish();
                byte[] usual = new byte[d.length + 100];
                int n = z.deflate(usual);
                if (n < p.length) p = Arrays.copyOf(usual, n);
                if (p.length < d.length) packed = p;
                if (d.length > 1 << 16) ready.put(same, packed);
            }
            boolean stored = packed == d;
            // Android reads unpacked files in place, so they have to start at a multiple of four.
            int fill = stored ? -(body.size() + 30 + name.length) & 3 : 0, at = body.size();
            int crc = check(d);
            body.write(new byte[]{'P', 'K', 3, 4});
            body.write(same(stored, crc, packed.length, d.length, name.length, fill));
            body.write(name);
            body.write(new byte[fill]);
            body.write(packed);
            index.write(new byte[]{'P', 'K', 1, 2, 20, 0});
            index.write(same(stored, crc, packed.length, d.length, name.length, 0));
            index.write(new byte[10]);
            number(index, at, 4);
            index.write(name);
            count++;
        }

        private static int check(byte[] d) {
            CRC32 crc = new CRC32();
            crc.update(d);
            return (int) crc.getValue();
        }

        private static byte[] same(boolean stored, int crc, int packed, int size, int name, int extra) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            for (int v : new int[]{20, 2048, stored ? 0 : 8, 0x0821, 0x0221}) number(b, v, 2);
            for (int v : new int[]{crc, packed, size}) number(b, v, 4);
            number(b, name, 2);
            number(b, extra, 2);
            return b.toByteArray();
        }

        byte[] end(int indexAt) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.writeBytes(new byte[]{'P', 'K', 5, 6, 0, 0, 0, 0});
            number(b, count, 2);
            number(b, count, 2);
            number(b, index.size(), 4);
            number(b, indexAt, 4);
            number(b, 0, 2);
            return b.toByteArray();
        }

        static void number(ByteArrayOutputStream b, int v, int bytes) { for (int i = 0; i < bytes; i++) b.write(v >> 8 * i); }
    }

    static com.android.apksig.util.DataSource source(byte[] b) { return DataSources.asDataSource(ByteBuffer.wrap(b)); }

    /** The compiler signs its work with 230 letters of settings that nothing reads. They become spaces, in place. */
    static byte[] unmark(byte[] dex) throws Exception {
        byte[] mark = "~~R8{".getBytes();
        for (int i = 0, k; i < dex.length - 5; i++) {
            if (!Arrays.equals(dex, i, i + 5, mark, 0, 5)) continue;
            for (k = i + 5; dex[k] != 0; k++) dex[k] = ' ';
            java.security.MessageDigest sha = java.security.MessageDigest.getInstance("SHA-1");
            sha.update(dex, 32, dex.length - 32);
            System.arraycopy(sha.digest(), 0, dex, 12, 20);
            Adler32 sum = new Adler32();
            sum.update(dex, 12, dex.length - 12);
            for (k = 0; k < 4; k++) dex[8 + k] = (byte) (sum.getValue() >> 8 * k);
            break;
        }
        return dex;
    }

    public static void main(String[] a) throws Exception {
        for (int i = 2; i < a.length; i += 2) one(a[0], Integer.parseInt(a[1]), a[i], a[i + 1]);
    }

    static void one(String key, int oldest, String from, String to) throws Exception {
        char[] password = System.getenv().getOrDefault("MONKEY_KEY_PASSWORD", "android").toCharArray();
        KeyStore keys = KeyStore.getInstance(new File(key), password);
        String alias = keys.aliases().nextElement();
        ApkSignerEngine signer = new DefaultApkSignerEngine.Builder(List.of(new DefaultApkSignerEngine.SignerConfig.Builder("CERT",
                (PrivateKey) keys.getKey(alias, password), List.of((X509Certificate) keys.getCertificate(alias))).build()), oldest)
                .setV1SigningEnabled(oldest < 24).setV2SigningEnabled(true).setV3SigningEnabled(false).setCreatedBy("Squeeze").build();
        Zip out = new Zip();
        long before = new File(from).length();
        try (ZipFile in = new ZipFile(from)) {
            for (ZipEntry e : Collections.list(in.entries())) {
                // The old signature and the libraries' version marks. Their licenses stay.
                if (e.getName().startsWith("META-INF/") && !e.getName().contains("LICENSE") && !e.getName().contains("NOTICE")) continue;
                byte[] d = in.getInputStream(e).readAllBytes();
                if (e.getName().endsWith(".dex")) d = unmark(d);
                out.add(e.getName(), d, e.getMethod() == ZipEntry.DEFLATED);
                ApkSignerEngine.InspectJarEntryRequest look = signer.outputJarEntry(e.getName());
                if (look == null) continue;
                look.getDataSink().consume(d, 0, d.length);
                look.done();
            }
        }
        // Android before version 7 reads the signature from three files, and newer ones from a block behind the files.
        ApkSignerEngine.OutputJarSignatureRequest old = signer.outputJarEntries();
        if (old != null) {
            for (ApkSignerEngine.OutputJarSignatureRequest.JarEntry e : old.getAdditionalJarEntries()) {
                out.add(e.getName(), e.getData(), true);
                ApkSignerEngine.InspectJarEntryRequest look = signer.outputJarEntry(e.getName());
                if (look == null) continue;
                look.getDataSink().consume(e.getData(), 0, e.getData().length);
                look.done();
            }
            old.done();
        }
        byte[] body = out.body.toByteArray(), index = out.index.toByteArray();
        ApkSignerEngine.OutputApkSigningBlockRequest request = signer.outputZipSections(source(body), source(index), source(out.end(body.length)));
        byte[] block = request.getApkSigningBlock();
        try (OutputStream file = new FileOutputStream(to)) {
            file.write(body);
            file.write(block);
            file.write(index);
            file.write(out.end(body.length + block.length));
        }
        request.done();
        signer.outputDone();
        System.out.println("From " + before + " to " + new File(to).length() + " bytes");
    }
}
