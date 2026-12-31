package com.example.tvbrowser;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;
import android.util.Log;

import org.mozilla.geckoview.GeckoResult;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.CRC32;

/**
 * Swaps the color channels of blue videos inside the step in which Gecko draws the video anyway. A filter on the page
 * (colors.js) has Gecko draw each frame several more times, which took more than half of a video's frames. This takes
 * none.
 *
 * Gecko's drawing process holds that step as text, a program for the graphics chip. Its text is changed in this
 * app's own memory, before Gecko hands it to the chip. The new texts and their places come from tools/engine-colors.py.
 * Unless every old text is exactly as expected, nothing is touched and colors.js does the work.
 */
final class EngineColors {
    private static final int PR_GET_DUMPABLE = 3, PR_SET_DUMPABLE = 4;
    private static final long ENGINE_WAIT_MS = 20_000, ANSWER_WAIT_MS = 3000;

    private EngineColors() {}

    /** Exists while the fix is wanted. A file, because the drawing process can't rely on this process's settings. */
    private static File wanted(Context c) { return new File(c.getFilesDir(), "engine-colors.on"); }

    /** What the drawing process answers: "yes" or "no". */
    private static File answer(Context c) { return new File(c.getFilesDir(), "engine-colors.done"); }

    // ---- In the app's main process

    /** Before the drawing process starts. */
    static void want(Context c, boolean on) {
        answer(c).delete();
        if (on) write(wanted(c), "");
        else wanted(c).delete();
    }

    /**
     * Whether the drawing process swaps the colors itself.
     * @param late when it does after all, but said so only after the pages stopped waiting for it
     */
    static GeckoResult<Boolean> works(Context c, Runnable late) {
        GeckoResult<Boolean> result = new GeckoResult<>();
        Handler h = new Handler(Looper.getMainLooper());
        long start = SystemClock.elapsedRealtime();
        h.post(new Runnable() {
            private boolean told;

            @Override
            public void run() {
                String said = read(answer(c));
                long since = SystemClock.elapsedRealtime() - start;
                if (told) {
                    if (said.equals("yes")) late.run();
                    else if (said.isEmpty() && since < ENGINE_WAIT_MS + 5000) h.postDelayed(this, 250);
                } else if (said.isEmpty() && since < ANSWER_WAIT_MS) {
                    h.postDelayed(this, 20);
                } else {
                    told = true;
                    result.complete(said.equals("yes"));
                    if (said.isEmpty()) h.postDelayed(this, 250);
                }
            }
        });
        return result;
    }

    /** Gecko starts its drawing process again by itself, and the programs are read afresh. */
    static void restartDrawing(Context c) {
        ActivityManager m = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningAppProcessInfo> all = m.getRunningAppProcesses();
        if (all == null) return;
        for (ActivityManager.RunningAppProcessInfo p : all) {
            if (isDrawing(p.processName)) Process.killProcess(p.pid);
        }
    }

    // ---- In Gecko's drawing process

    /** Some systems write more after the name. */
    private static boolean isDrawing(String process) { return process.contains(":gpu"); }

    static void onProcessStart(Context c) {
        // The name ends at the first zero.
        if (!isDrawing(read(new File("/proc/self/cmdline"))) || !wanted(c).exists()) return;
        Thread t = new Thread(() -> {
            boolean done = false;
            try {
                done = change(c);
            } catch (Exception | OutOfMemoryError e) {
                Log.w("Monkey", "engine colors", e);
            }
            write(answer(c), done ? "yes" : "no");
        }, "engine colors");
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private static final class Change {
        final long place;
        final int length;
        final long crc;
        final byte[] text;

        /** A line of engine-colors.txt. The new text is filled up with spaces, so that nothing moves. */
        Change(String line, boolean is64) {
            String[] part = line.split(" ", 5);
            place = Long.parseLong(part[is64 ? 1 : 0]);
            length = Integer.parseInt(part[2]);
            crc = Long.parseLong(part[3]);
            byte[] now = part[4].replace("\\n", "\n").getBytes(StandardCharsets.US_ASCII);
            text = Arrays.copyOf(now, length);
            Arrays.fill(text, now.length, length, (byte) ' ');
        }
    }

    private static boolean change(Context c) throws IOException, ErrnoException, InterruptedException {
        List<Change> changes = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getAssets().open("engine-colors.txt"), StandardCharsets.US_ASCII))) {
            r.readLine();
            for (String line; (line = r.readLine()) != null; ) changes.add(new Change(line, Process.is64Bit()));
        }
        // Gecko loads its library soon after this, and reads the programs well after that.
        long until = SystemClock.elapsedRealtime() + ENGINE_WAIT_MS;
        long[] places = find(changes);
        while (places == null && SystemClock.elapsedRealtime() < until) {
            Thread.sleep(2);
            places = find(changes);
        }
        if (places == null) return false;

        // Android closes a finished app's own memory file to it. This opens it for a moment.
        int before = Os.prctl(PR_GET_DUMPABLE, 0, 0, 0, 0);
        Os.prctl(PR_SET_DUMPABLE, 1, 0, 0, 0);
        try (RandomAccessFile memory = new RandomAccessFile("/proc/self/mem", "rw")) {
            for (int i = 0; i < places.length; i++) {
                CRC32 crc = new CRC32();
                crc.update(at(memory, places[i], changes.get(i).length));
                if (crc.getValue() != changes.get(i).crc) return false;
            }
            for (int i = 0; i < places.length; i++) {
                memory.seek(places[i]);
                memory.write(changes.get(i).text);
            }
            for (int i = 0; i < places.length; i++) {
                if (!Arrays.equals(at(memory, places[i], changes.get(i).length), changes.get(i).text)) return false;
            }
            return true;
        } finally {
            Os.prctl(PR_SET_DUMPABLE, before == 1 ? 1 : 0, 0, 0, 0);
        }
    }

    private static byte[] at(RandomAccessFile memory, long place, int length) throws IOException {
        byte[] b = new byte[length];
        memory.seek(place);
        memory.readFully(b);
        return b;
    }

    /** Where each text lies in memory, or null until the whole library is there. */
    private static long[] find(List<Change> changes) throws IOException {
        long[] places = new long[changes.size()];
        int found = 0;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/maps"))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (!line.endsWith("/libxul.so")) continue;
                String[] part = line.split(" +", 4); // from-to, rights, place in the file
                int dash = part[0].indexOf('-');
                long from = Long.parseLong(part[0].substring(0, dash), 16), to = Long.parseLong(part[0].substring(dash + 1), 16);
                long offset = Long.parseLong(part[2], 16);
                if (part[1].charAt(0) != 'r') continue;
                for (int i = 0; i < places.length; i++) {
                    Change x = changes.get(i);
                    if (places[i] != 0 || x.place < offset || x.place + x.length > offset + to - from) continue;
                    places[i] = from + x.place - offset;
                    found++;
                }
            }
        }
        return found == places.length ? places : null;
    }

    // ---- Small files

    private static String read(File f) {
        byte[] b = new byte[200];
        try (FileInputStream in = new FileInputStream(f)) {
            int n = Math.max(0, in.read(b));
            return new String(b, 0, n, StandardCharsets.US_ASCII).split("\0", 2)[0];
        } catch (IOException e) {
            return "";
        }
    }

    private static void write(File f, String text) {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.US_ASCII));
        } catch (IOException e) {
            Log.w("Monkey", f.getName(), e);
        }
    }
}
