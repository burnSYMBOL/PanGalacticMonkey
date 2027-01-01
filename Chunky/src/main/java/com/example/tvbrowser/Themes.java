package com.example.tvbrowser;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapRegionDecoder;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;

import com.example.tvbrowser.core.Http;
import com.example.tvbrowser.core.Kind;
import com.example.tvbrowser.core.Panel;
import com.example.tvbrowser.core.Theme;
import com.example.tvbrowser.core.Ui;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Firefox themes. Gecko refuses them on Android, but a theme is only a list of colours and maybe a picture, so this
 * reads them itself. Once put on, it costs as much as the browser's own colours do.
 */
final class Themes {
    private static final String STORE = "https://addons.mozilla.org/api/v5/addons/";
    private static final int MOST = 15_000_000;

    private final MainActivity activity;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final File folder;
    /** What is on now: the name, and the colours of its one or two looks. */
    private JSONObject theme;
    private Panel panel;

    Themes(MainActivity a) {
        activity = a;
        folder = new File(a.getFilesDir(), "theme");
        File f = new File(folder, "theme.json");
        Ui.skin = null;
        if (!f.exists()) return;
        try {
            theme = new JSONObject(new String(Http.bytes(new FileInputStream(f)), "UTF-8"));
            wear();
        } catch (IOException | JSONException e) {
            Log.w("Monkey", "theme", e);
            theme = null;
        }
    }

    // ---- putting one on ----

    private String look() { return theme.optString("look", "theme"); }

    private void wear() throws JSONException {
        JSONObject o = theme.getJSONObject(look());
        Ui.Skin s = new Ui.Skin();
        s.bar = o.getInt("bar");
        s.light = Theme.inkOn(s.bar) == Color.BLACK;
        s.ink = o.getInt("ink");
        s.field = o.getInt("field");
        s.fieldInk = o.getInt("field_ink");
        s.accent = o.getInt("accent");
        Bitmap b = BitmapFactory.decodeFile(new File(folder, look() + ".png").getPath());
        if (b != null) {
            BitmapDrawable d = new BitmapDrawable(activity.getResources(), b);
            d.setGravity(Gravity.END | Gravity.FILL_VERTICAL);
            s.picture = d;
        }
        Ui.skin = s;
    }

    /** From its light look to its dark one or back. False if it has only one. */
    boolean flip() {
        if (theme == null || !theme.has("dark_theme")) return false;
        try {
            theme.put("look", look().equals("theme") ? "dark_theme" : "theme");
            keep();
            wear();
        } catch (IOException | JSONException e) {
            Log.w("Monkey", "theme", e);
        }
        return true;
    }

    void takeOff() {
        if (theme == null) return;
        theme = null;
        Ui.skin = null;
        for (String f : new String[]{"theme.json", "theme.png", "dark_theme.png"}) new File(folder, f).delete();
    }

    private void keep() throws IOException {
        folder.mkdirs();
        try (FileOutputStream out = new FileOutputStream(new File(folder, "theme.json"))) { out.write(theme.toString().getBytes("UTF-8")); }
    }

    // ---- the screen ----

    Panel.Row row() {
        Panel.Row r = new Panel.Row("Firefox themes\u2026", this::show).value(theme == null ? null : "\u2713");
        return r.subtitle(theme == null ? "From Mozilla's add-on store" : theme.optString("name"));
    }

    private final List<JSONObject> found = new ArrayList<>();
    private final Map<String, Bitmap> previews = new HashMap<>();
    private String news, asked;
    private int page;
    private boolean more;

    void show() { show(null); }

    /** @param words to look for, or null for the most popular */
    private void show(String words) {
        found.clear();
        previews.clear();
        asked = words;
        page = 0;
        more = false;
        panel = new Panel(activity, words == null ? "Firefox themes" : "Themes: " + words).rows(rows -> {
            panel.message(news);
            rows.add(new Panel.Row("Search\u2026", () -> new Panel(activity, "Search for a theme")
                    .input("space, forest, neon\u2026", "", false, this::show).show()));
            rows.add(new Panel.Row("No theme", () -> {
                takeOff();
                activity.themeChanged(panel);
            }).value(theme == null ? "\u2713" : null).stay());
            for (JSONObject a : found) {
                String name = a.optString("name");
                rows.add(new Panel.Row(name, () -> get(a.optString("file"), name)).picture(previews.get(a.optString("preview")))
                        .value(theme != null && a.optString("file").equals(theme.optString("from")) ? "\u2713" : null).stay());
            }
            if (more) rows.add(new Panel.Row("More\u2026", this::list).stay());
        });
        list();
        panel.show();
    }

    private void list() {
        Panel asking = panel;
        int next = ++page;
        String words = asked;
        news = "Asking Mozilla's add-on store\u2026";
        Http.IO.execute(() -> {
            try {
                JSONObject o = new JSONObject(Http.text(STORE + "search/?app=firefox&type=statictheme&page_size=20&lang=en-US&page=" + next
                        + (words == null ? "&sort=users" : "&q=" + Uri.encode(words))));
                JSONArray all = o.getJSONArray("results");
                List<JSONObject> here = new ArrayList<>();
                for (int i = 0; i < all.length(); i++) here.add(short_(all.getJSONObject(i)));
                handler.post(() -> {
                    if (asking != panel) return;
                    found.addAll(here);
                    more = !o.isNull("next");
                    news = found.isEmpty() ? "Nothing found" : "Press one to try it on.";
                    panel.refresh();
                });
                for (JSONObject a : here) {
                    if (asking != panel) return;
                    picture(a.optString("preview"));
                }
            } catch (IOException | JSONException e) {
                Log.w("Monkey", "themes", e);
                handler.post(() -> {
                    if (asking != panel) return;
                    news = "The add-on store didn't answer. Check the internet connection and try again.";
                    panel.refresh();
                });
            }
        });
    }

    private static JSONObject short_(JSONObject a) throws JSONException {
        JSONArray p = a.optJSONArray("previews");
        Object name = a.opt("name"); // with a language asked for, only one; else one for each
        if (name instanceof JSONObject) name = ((JSONObject) name).length() == 0 ? "" : ((JSONObject) name).opt(((JSONObject) name).keys().next());
        return new JSONObject().put("name", String.valueOf(name))
                .put("file", a.getJSONObject("current_version").getJSONObject("file").getString("url"))
                .put("preview", p == null || p.length() == 0 ? "" : p.getJSONObject(p.length() - 1).optString("thumbnail_url"));
    }

    private void picture(String url) {
        if (!url.startsWith("https://addons.mozilla.org/")) return;
        try {
            byte[] b = Http.bytes(Http.open(url).getInputStream(), 1_000_000);
            Bitmap small = BitmapFactory.decodeByteArray(b, 0, b.length);
            handler.post(() -> {
                previews.put(url, small);
                handler.removeCallbacks(fresh);
                handler.postDelayed(fresh, 120);
            });
        } catch (IOException e) {
            Log.w("Monkey", "theme picture", e);
        }
    }

    private final Runnable fresh = () -> { if (panel != null && panel.isShowing()) panel.refresh(); };

    // ---- getting one ----

    /** From a theme's page in the store, whose own button Gecko turns down. */
    void fromStorePage(String slug) {
        Http.IO.execute(() -> {
            try {
                JSONObject a = new JSONObject(Http.text(STORE + "addon/" + Uri.encode(slug) + "/?lang=en-US"));
                if (!"statictheme".equals(a.optString("type"))) return;
                JSONObject s = short_(a);
                handler.post(() -> get(s.optString("file"), s.optString("name")));
            } catch (IOException | JSONException e) {
                Log.w("Monkey", "theme", e);
            }
        });
    }

    void get(String url, String name) {
        Ui.toast(activity, "Getting the theme\u2026");
        int wide = Math.max(activity.getResources().getDisplayMetrics().widthPixels, activity.getResources().getDisplayMetrics().heightPixels);
        Http.IO.execute(() -> {
            try {
                Map<String, byte[]> files = new HashMap<>();
                try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(Http.bytes(Http.open(url).getInputStream(), MOST)))) {
                    int left = 2 * MOST;
                    for (ZipEntry e; (e = z.getNextEntry()) != null; ) {
                        if (e.isDirectory() || e.getName().startsWith("META-INF/")) continue;
                        byte[] b = read(z, left);
                        left -= b.length;
                        files.put(e.getName(), b);
                    }
                }
                byte[] m = files.get("manifest.json");
                if (m == null) throw new IOException("no manifest");
                String text = new String(m, "UTF-8");
                JSONObject manifest = new JSONObject(text.startsWith("\uFEFF") ? text.substring(1) : text);
                if (!manifest.has("theme")) throw new IOException("not a theme");
                JSONObject now = new JSONObject().put("from", url).put("name", name != null && !name.isEmpty() ? name : manifest.optString("name"));
                Map<String, Bitmap> pictures = new HashMap<>();
                for (String look : new String[]{"theme", "dark_theme"}) {
                    if (manifest.optJSONObject(look) != null) now.put(look, colors(manifest.getJSONObject(look), files, wide, b -> pictures.put(look, b)));
                }
                handler.post(() -> put(now, pictures));
            } catch (IOException | JSONException | RuntimeException | OutOfMemoryError e) {
                Log.w("Monkey", "theme", e);
                handler.post(() -> Ui.toast(activity, "This theme can't be read"));
            }
        });
    }

    private static byte[] read(ZipInputStream z, int most) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = z.read(buf)) > 0; ) {
            if (out.size() + n > most) throw new IOException("Too big");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private void put(JSONObject now, Map<String, Bitmap> pictures) {
        takeOff();
        theme = now;
        try {
            keep();
            for (Map.Entry<String, Bitmap> p : pictures.entrySet()) {
                try (FileOutputStream out = new FileOutputStream(new File(folder, p.getKey() + ".png"))) { p.getValue().compress(Bitmap.CompressFormat.PNG, 100, out); }
            }
            wear();
        } catch (IOException | JSONException e) {
            Log.w("Monkey", "theme", e);
            takeOff();
        }
        activity.themeChanged(panel != null && panel.isShowing() ? panel : null);
        if (theme != null) Ui.toast(activity, "Theme: " + theme.optString("name"));
    }

    // ---- reading one ----

    private interface Picture { void is(Bitmap b); }

    /** Everything worked out once, so that putting it on is only reading five numbers. */
    private JSONObject colors(JSONObject t, Map<String, byte[]> files, int wide, Picture result) throws JSONException {
        JSONObject c = t.optJSONObject("colors"), images = t.optJSONObject("images");
        if (c == null) c = new JSONObject();
        Integer frame = first(c, "frame", "accentcolor");
        if (frame == null) frame = 0xFFFFFFFF;
        frame |= 0xFF000000;
        Integer words = first(c, "bookmark_text", "toolbar_text", "tab_background_text", "textcolor");
        Integer toolbar = first(c, "toolbar");
        if (toolbar == null) toolbar = words != null && Theme.inkOn(words | 0xFF000000) == Color.BLACK ? 0x1AFFFFFF : 0x66FFFFFF; // as Firefox does
        Bitmap art = images == null ? null : art(images, files, frame, wide);
        int behind = frame;
        if (art != null) {
            new Canvas(art).drawColor(toolbar);
            behind = average(art);
            result.is(art);
        }
        int bar = art != null ? behind : over(toolbar, behind);
        Integer icons = first(c, "icons", "bookmark_text", "toolbar_text", "tab_background_text", "textcolor");
        int ink = Theme.readable(icons == null ? Theme.inkOn(bar) : over(icons, bar), bar, 3);
        Integer field = first(c, "toolbar_field");
        int box = field == null ? Theme.mix(bar, Theme.inkOn(bar) == Color.BLACK ? Color.WHITE : Color.BLACK, 0.35f) : over(field, bar);
        Integer typed = first(c, "toolbar_field_text");
        Integer accent = first(c, "icons_attention", "tab_line", "toolbar_field_border_focus", "button_background_active");
        if (accent == null || Color.alpha(accent) < 128) accent = frame;
        return new JSONObject().put("bar", bar).put("ink", ink).put("field", box)
                .put("field_ink", Theme.readable(typed == null ? Theme.inkOn(box) : over(typed, box), box, 4.5))
                .put("accent", Theme.visible(accent | 0xFF000000, bar, box));
    }

    private static int over(int top, int under) { return Theme.mix(under, top | 0xFF000000, Color.alpha(top) / 255f); }

    private static int average(Bitmap b) {
        return Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(b, 64, 8, true), 1, 1, true).getPixel(0, 0) | 0xFF000000;
    }

    /** The strip behind the bar: the theme's picture from the right, as in Firefox, or its run of colours. */
    private Bitmap art(JSONObject images, Map<String, byte[]> files, int frame, int wide) throws JSONException {
        int high = Ui.dp(activity, Kind.TOUCH ? 52 : 48);
        String main = images.optString("theme_frame", images.optString("headerURL"));
        List<Object> all = new ArrayList<>();
        if (!main.isEmpty()) all.add(main);
        JSONArray others = images.optJSONArray("additional_backgrounds");
        for (int i = 0; others != null && i < others.length(); i++) all.add(others.get(i));
        for (Object one : all) {
            Bitmap strip = Bitmap.createBitmap(wide, high, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(strip);
            c.drawColor(frame);
            if (one instanceof JSONObject && ((JSONObject) one).has("linear-gradient")) {
                List<Integer> run = new ArrayList<>();
                Matcher m = Pattern.compile("#[0-9a-fA-F]{3,8}|(?:rgb|hsl)a?\\([^)]*\\)").matcher(((JSONObject) one).optString("linear-gradient"));
                while (m.find()) {
                    Integer v = color(m.group());
                    if (v != null) run.add(over(v, frame));
                }
                if (run.size() < 2) continue;
                int[] colors = new int[run.size()];
                for (int i = 0; i < colors.length; i++) colors[i] = run.get(i);
                Paint p = new Paint();
                p.setShader(new LinearGradient(0, 0, wide, 0, colors, null, Shader.TileMode.CLAMP));
                c.drawPaint(p);
                return strip;
            }
            byte[] b = files.get(String.valueOf(one).replaceFirst("^\\.?/+", ""));
            Bitmap part = b == null ? null : cut(b, wide, high);
            if (part == null) continue; // an SVG, which Android can't draw
            Matrix m = new Matrix();
            float s = high / (float) part.getHeight();
            m.setScale(s, s);
            m.postTranslate(wide - part.getWidth() * s, 0);
            c.drawBitmap(part, m, new Paint(Paint.FILTER_BITMAP_FLAG));
            return strip;
        }
        return null;
    }

    /** Only the corner that will be seen. Some are thousands of pixels wide. */
    @SuppressWarnings("deprecation") // the newer way needs Android 12
    private static Bitmap cut(byte[] b, int wide, int high) {
        BitmapFactory.Options size = new BitmapFactory.Options();
        size.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, size);
        if (size.outWidth <= 0) return null;
        int h = Math.min(size.outHeight, 96), w = Math.min(size.outWidth, Math.max(1, Math.round(wide * h / (float) high)));
        Rect corner = new Rect(size.outWidth - w, 0, size.outWidth, h);
        try {
            BitmapRegionDecoder d = BitmapRegionDecoder.newInstance(b, 0, b.length, false);
            return d.decodeRegion(corner, null);
        } catch (IOException e) { // a GIF, or another kind that can only be read whole
            if ((long) size.outWidth * size.outHeight > 12_000_000) return null;
            Bitmap all = BitmapFactory.decodeByteArray(b, 0, b.length);
            return all == null ? null : Bitmap.createBitmap(all, corner.left, 0, w, h);
        }
    }

    private static Integer first(JSONObject c, String... names) {
        for (String n : names) {
            Integer v = c.isNull(n) ? null : color(c.opt(n));
            if (v != null && Color.alpha(v) > 0) return v;
        }
        return null;
    }

    /** [255, 0, 0], "#f00", "rgb(255, 0, 0)", "hsl(0, 100%, 50%)" or "red". */
    static Integer color(Object o) {
        try {
            if (o instanceof JSONArray) {
                JSONArray a = (JSONArray) o;
                return Color.argb(a.length() > 3 ? part(a.getDouble(3)) : 255, a.getInt(0), a.getInt(1), a.getInt(2));
            }
            String s = String.valueOf(o).trim().toLowerCase(Locale.ROOT);
            if (s.equals("transparent")) return 0;
            if (s.startsWith("#")) {
                String h = s.substring(1);
                if (h.length() < 5) h = h.replaceAll("(.)", "$1$1");
                long v = Long.parseLong(h, 16);
                return h.length() == 8 ? (int) (v >> 8 | (v & 255) << 24) : h.length() == 6 ? (int) v | 0xFF000000 : null;
            }
            if (!s.contains("(")) return Color.parseColor(s);
            Matcher m = Pattern.compile("[-+]?[\\d.]+%?").matcher(s);
            List<String> n = new ArrayList<>();
            while (m.find()) n.add(m.group());
            int alpha = n.size() > 3 ? part(number(n.get(3))) : 255;
            if (s.startsWith("rgb")) return Color.argb(alpha, channel(n.get(0)), channel(n.get(1)), channel(n.get(2)));
            if (!s.startsWith("hsl")) return null;
            double hue = ((number(n.get(0)) % 360) + 360) % 360, sat = number(n.get(1)), light = number(n.get(2));
            int[] rgb = new int[3];
            for (int i = 0; i < 3; i++) {
                double k = (new int[]{0, 8, 4}[i] + hue / 30) % 12;
                rgb[i] = part(light - sat * Math.min(light, 1 - light) * Math.max(-1, Math.min(Math.min(k - 3, 9 - k), 1)));
            }
            return Color.argb(alpha, rgb[0], rgb[1], rgb[2]);
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    private static double number(String s) { return s.endsWith("%") ? Double.parseDouble(s.substring(0, s.length() - 1)) / 100 : Double.parseDouble(s); }
    private static int part(double of1) { return (int) Math.round(Math.max(0, Math.min(1, of1)) * 255); }
    private static int channel(String s) { return s.endsWith("%") ? part(number(s)) : (int) Math.max(0, Math.min(255, number(s))); }
}
