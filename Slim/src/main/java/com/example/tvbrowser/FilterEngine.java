package com.example.tvbrowser;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Decides whether a request is an advert, using the Adblock Plus list format (EasyList and co).
 *
 * <p>Most rules are plain host names. Those are kept as 64-bit hashes in one flat array and
 * checked by walking the host name once from the end, so a lookup costs the same with ten rules or
 * a hundred thousand and creates no garbage. The remaining rules are filed under one word from
 * their pattern, and only rules whose word occurs in the address are ever compared.
 *
 * <p>Build it on one thread, then share it: once filled it is never changed.
 */
final class FilterEngine {
    static final int SCRIPT = 1, IMAGE = 2, STYLE = 4, XHR = 8, FRAME = 16, MEDIA = 32, FONT = 64, OTHER = 128;
    static final int ANY = 255;

    private final Hosts blocked = new Hosts(1 << 16);
    private final Hosts blockedThirdParty = new Hosts(1 << 12);
    private final Hosts allowed = new Hosts(1 << 8);
    private final Hosts allowedPages = new Hosts(1 << 8);
    private final Rules blockRules = new Rules(1 << 13);
    private final Rules allowRules = new Rules(1 << 11);
    private int count;

    int size() { return count; }

    // ---- asking ----

    boolean blocks(String url, String pageHost, int type) {
        String u = url.toLowerCase(Locale.ROOT);
        int start = u.indexOf("://");
        if (start < 0) return false;
        start += 3;
        int end = start;
        while (end < u.length() && u.charAt(end) != '/' && u.charAt(end) != '?' && u.charAt(end) != ':') end++;
        String host = u.substring(start, end);
        boolean third = !site(host).equals(site(pageHost));

        boolean hit = blocked.matches(host) || third && blockedThirdParty.matches(host)
                || blockRules.matches(u, start, end, pageHost, third, type);
        return hit && !allowed.matches(host) && !allowedPages.matches(pageHost)
                && !allowRules.matches(u, start, end, pageHost, third, type);
    }

    /** "www.shop.co.uk" becomes "shop.co.uk". An estimate that is right for nearly every site. */
    static String site(String host) {
        int last = host.lastIndexOf('.');
        if (last <= 0 || Character.isDigit(host.charAt(host.length() - 1))) return host;
        int second = host.lastIndexOf('.', last - 1);
        if (second < 0) return host;
        if (host.length() - last == 3 && last - second <= 4) {
            int third = host.lastIndexOf('.', second - 1);
            return third < 0 ? host : host.substring(third + 1);
        }
        return host.substring(second + 1);
    }

    // ---- reading lists ----

    void read(BufferedReader in) throws IOException {
        for (String line; (line = in.readLine()) != null; ) add(line);
    }

    void add(String raw) {
        String s = raw.trim();
        if (s.length() < 4) return;
        char c = s.charAt(0);
        if (c == '!' || c == '[' || s.indexOf("##") >= 0 || s.indexOf("#@") >= 0
                || s.indexOf("#?") >= 0 || s.indexOf("#$") >= 0) return;
        if (s.startsWith("0.0.0.0 ") || s.startsWith("127.0.0.1 ")) { // hosts file
            String host = s.substring(s.indexOf(' ') + 1).trim();
            if (isHost(host) && !host.equals("localhost") && host.indexOf('.') > 0) {
                blocked.add(host.toLowerCase(Locale.ROOT));
                count++;
            }
            return;
        }
        if (c == '#') return;
        boolean allow = s.startsWith("@@");
        if (allow) s = s.substring(2);

        Rule r = new Rule();
        int dollar = s.lastIndexOf('$');
        if (dollar >= 0 && dollar + 1 < s.length() && isOptions(s, dollar + 1)) {
            if (!options(r, s.substring(dollar + 1), allow)) return;
            s = s.substring(0, dollar);
        }
        s = s.toLowerCase(Locale.ROOT);
        if (s.length() > 1 && s.charAt(0) == '/' && s.endsWith("/")) return; // regular expressions
        if (s.startsWith("||")) {
            r.atHost = true;
            s = s.substring(2);
        } else if (s.startsWith("|")) {
            r.atStart = true;
            s = s.substring(1);
        }
        if (s.endsWith("|")) {
            r.atEnd = true;
            s = s.substring(0, s.length() - 1);
        }
        while (s.startsWith("*")) {
            s = s.substring(1);
            r.atHost = r.atStart = false;
        }
        while (s.endsWith("*")) {
            s = s.substring(0, s.length() - 1);
            r.atEnd = false;
        }

        if (r.atHost && s.endsWith("^") && isHost(s.substring(0, s.length() - 1)) && r.only == null && r.except == null) {
            String host = s.substring(0, s.length() - 1);
            if (r.page) {
                allowedPages.add(host);
                count++;
                return;
            }
            if (r.types == ANY && r.party == 0) {
                (allow ? allowed : blocked).add(host);
                count++;
                return;
            }
            if (r.types == ANY && r.party == 1 && !allow) {
                blockedThirdParty.add(host);
                count++;
                return;
            }
        }
        if (r.page && r.types == ANY) return;
        if (s.length() < 3 && r.only == null) return; // would match nearly everything
        r.pattern = s;
        (allow ? allowRules : blockRules).add(r);
        count++;
    }

    private static boolean isHost(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '-' || c == '.' || c == '_')) return false;
        }
        return true;
    }

    /** A dollar sign can also be part of an address. */
    private static boolean isOptions(String s, int from) {
        for (int i = from; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '=') return true;
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9'
                    || c == '-' || c == '~' || c == ',' || c == '_')) return false;
        }
        return true;
    }

    /** False when the rule needs something this engine cannot do, so it is safer to leave it out. */
    private static boolean options(Rule r, String list, boolean allow) {
        int yes = 0, no = 0;
        for (String o : list.split(",")) {
            boolean not = o.startsWith("~");
            String name = not ? o.substring(1) : o;
            int t = 0;
            switch (name) {
                case "script": t = SCRIPT; break;
                case "image": t = IMAGE; break;
                case "stylesheet": case "css": t = STYLE; break;
                case "xmlhttprequest": case "xhr": t = XHR; break;
                case "subdocument": case "frame": t = FRAME; break;
                case "media": t = MEDIA; break;
                case "font": t = FONT; break;
                case "other": case "object": case "ping": case "websocket": t = OTHER; break;
                case "third-party": case "3p": r.party = not ? 2 : 1; break;
                case "first-party": case "1p": r.party = not ? 1 : 2; break;
                case "match-case": case "important": case "all": break;
                case "document": case "doc":
                    if (allow) r.page = true;
                    break;
                case "popup":
                    break;
                default:
                    if (name.startsWith("domain=")) {
                        domains(r, name.substring(7));
                        break;
                    }
                    return false;
            }
            if (not) no |= t;
            else yes |= t;
        }
        if (yes == 0 && no == 0 && !r.page) {
            // "$popup" or "$document" alone is about whole pages, not the things inside them.
            for (String o : list.split(",")) if (o.equals("popup") || o.equals("document") || o.equals("doc")) return false;
        }
        if (yes != 0) r.types = yes;
        else r.types = ANY & ~no;
        return true;
    }

    private static void domains(Rule r, String list) {
        String[] all = list.toLowerCase(Locale.ROOT).split("\\|");
        int out = 0;
        for (String d : all) if (d.startsWith("~")) out++;
        String[] only = new String[all.length - out], except = new String[out];
        int a = 0, b = 0;
        for (String d : all) {
            if (d.startsWith("~")) except[b++] = d.substring(1);
            else only[a++] = d;
        }
        r.only = only.length > 0 ? only : null;
        r.except = except.length > 0 ? except : null;
    }

    // ---- the prepared copy ----

    /** Raise this whenever the format or the way rules are read changes. */
    private static final int FORMAT = 0x4d4b0001;

    /**
     * Saves the rules in the shape they are used in, which loads many times faster than the lists.
     * All text goes into one string, and everything else is numbers that point into it.
     */
    void save(DataOutputStream out, long stamp) throws IOException {
        StringBuilder pool = new StringBuilder();
        Map<String, Integer> hosts = new HashMap<>();
        List<String> names = new ArrayList<>();
        out.writeInt(FORMAT);
        out.writeLong(stamp);
        out.writeInt(count);
        for (Hosts h : new Hosts[]{blocked, blockedThirdParty, allowed, allowedPages}) h.save(out);
        for (Rules all : new Rules[]{blockRules, allowRules}) {
            List<Rule> list = all.list();
            for (Rule r : list) {
                for (String[] some : new String[][]{r.only, r.except}) {
                    if (some != null) for (String d : some) if (!hosts.containsKey(d)) {
                        hosts.put(d, names.size());
                        names.add(d);
                    }
                }
            }
        }
        out.writeInt(names.size());
        for (String n : names) {
            pool.append(n);
            out.writeInt(n.length());
        }
        for (Rules all : new Rules[]{blockRules, allowRules}) {
            List<Rule> list = all.list();
            out.writeInt(list.size());
            for (Rule r : list) {
                pool.append(r.pattern);
                out.writeInt(r.pattern.length());
                out.writeInt(r.types | r.party << 8 | (r.atHost ? 1 << 10 : 0) | (r.atStart ? 1 << 11 : 0)
                        | (r.atEnd ? 1 << 12 : 0) | (r.page ? 1 << 13 : 0) | (r.wordless ? 1 << 14 : 0));
                out.writeInt(r.word);
                for (String[] some : new String[][]{r.only, r.except}) {
                    out.writeInt(some == null ? 0 : some.length);
                    if (some != null) for (String d : some) out.writeInt(hosts.get(d));
                }
            }
        }
        byte[] text = pool.toString().getBytes(StandardCharsets.UTF_8);
        out.writeInt(text.length);
        out.write(text);
        out.writeInt(FORMAT); // a file that was cut short has something else here
    }

    /** Null when the copy was made from other lists, by another version, or is damaged. */
    static FilterEngine load(byte[] data, long stamp) {
        try {
            ByteBuffer in = ByteBuffer.wrap(data);
            if (in.getInt() != FORMAT || in.getLong() != stamp || in.getInt(data.length - 4) != FORMAT) return null;
            FilterEngine e = new FilterEngine();
            e.count = in.getInt();
            for (Hosts h : new Hosts[]{e.blocked, e.blockedThirdParty, e.allowed, e.allowedPages}) h.load(in);
            // The text comes last, so its place is found by reading the numbers first.
            String[] names = new String[in.getInt()];
            int[] lengths = new int[names.length];
            in.asIntBuffer().get(lengths);
            in.position(in.position() + lengths.length * 4);
            Rules[] both = {e.blockRules, e.allowRules};
            List<Rule> rules = new ArrayList<>();
            List<int[]> only = new ArrayList<>(), except = new ArrayList<>();
            int[] sizes = new int[2];
            for (int i = 0; i < 2; i++) {
                sizes[i] = in.getInt();
                for (int n = 0; n < sizes[i]; n++) {
                    Rule r = new Rule();
                    r.length = in.getInt();
                    int flags = in.getInt();
                    r.types = flags & ANY;
                    r.party = flags >> 8 & 3;
                    r.atHost = (flags & 1 << 10) != 0;
                    r.atStart = (flags & 1 << 11) != 0;
                    r.atEnd = (flags & 1 << 12) != 0;
                    r.page = (flags & 1 << 13) != 0;
                    r.wordless = (flags & 1 << 14) != 0;
                    r.word = in.getInt();
                    only.add(numbers(in));
                    except.add(numbers(in));
                    rules.add(r);
                }
            }
            int size = in.getInt();
            String pool = new String(data, in.position(), size, StandardCharsets.UTF_8);
            int at = 0;
            for (int i = 0; i < names.length; i++) names[i] = pool.substring(at, at += lengths[i]);
            for (int i = 0; i < rules.size(); i++) {
                Rule r = rules.get(i);
                r.pattern = pool.substring(at, at += r.length);
                r.only = pick(names, only.get(i));
                r.except = pick(names, except.get(i));
                both[i < sizes[0] ? 0 : 1].file(r);
            }
            return at == pool.length() ? e : null;
        } catch (RuntimeException damaged) {
            return null;
        }
    }

    private static int[] numbers(ByteBuffer in) {
        int n = in.getInt();
        if (n == 0) return null;
        if (n < 0 || n > in.remaining() / 4) throw new IllegalArgumentException();
        int[] out = new int[n];
        for (int i = 0; i < n; i++) out[i] = in.getInt();
        return out;
    }

    private static String[] pick(String[] names, int[] which) {
        if (which == null) return null;
        String[] out = new String[which.length];
        for (int i = 0; i < out.length; i++) out[i] = names[which[i]];
        return out;
    }

    // ---- plain host names ----

    static final class Hosts {
        private static final long SEED = 0xcbf29ce484222325L, PRIME = 0x100000001b3L;
        private long[] slots;
        private int used;

        Hosts(int size) { slots = new long[size]; }

        void add(String host) {
            long h = SEED;
            for (int i = host.length() - 1; i >= 0; i--) h = (h ^ host.charAt(i)) * PRIME;
            if (used * 2 > slots.length) {
                long[] old = slots;
                slots = new long[old.length * 2];
                for (long v : old) if (v != 0) slots[find(v)] = v;
            }
            int i = find(h);
            if (slots[i] == 0) {
                slots[i] = h;
                used++;
            }
        }

        void save(DataOutputStream out) throws IOException {
            out.writeInt(slots.length);
            out.writeInt(used);
            for (long v : slots) if (v != 0) out.writeLong(v);
        }

        void load(ByteBuffer in) {
            slots = new long[in.getInt()];
            used = in.getInt();
            if (used * 2L > slots.length + 2L) throw new IllegalArgumentException();
            for (int i = 0; i < used; i++) {
                long v = in.getLong();
                slots[find(v)] = v;
            }
        }

        private int find(long h) {
            int mask = slots.length - 1, i = (int) (h ^ h >>> 32) & mask;
            while (slots[i] != 0 && slots[i] != h) i = i + 1 & mask;
            return i;
        }

        /** True for the host itself and for anything under it. */
        boolean matches(String host) {
            if (used == 0) return false;
            long h = SEED;
            for (int i = host.length() - 1; i >= 0; i--) {
                char c = host.charAt(i);
                if (c == '.' && slots[find(h)] != 0) return true;
                h = (h ^ c) * PRIME;
            }
            return slots[find(h)] != 0;
        }
    }

    // ---- everything else ----

    static final class Rule {
        String pattern;
        boolean atHost, atStart, atEnd, page;
        int types = ANY;
        int party; // 1 = only from other sites, 2 = only from the same site
        String[] only, except;
        int word;
        boolean wordless;
        int length; // of the pattern, while the prepared copy is being read
        Rule next;

        boolean matches(String url, int hostStart, int hostEnd, String page, boolean third, int type) {
            if ((types & type) == 0 || party == 1 && !third || party == 2 && third) return false;
            if (only != null && !in(page, only) || except != null && in(page, except)) return false;
            if (atStart) return at(url, 0, false);
            if (!atHost) return at(url, 0, true);
            for (int i = hostStart; i < hostEnd; i++) {
                if ((i == hostStart || url.charAt(i - 1) == '.') && at(url, i, false)) return true;
            }
            return false;
        }

        private static boolean in(String host, String[] list) {
            for (String d : list) {
                if (host.endsWith(d) && (host.length() == d.length()
                        || host.charAt(host.length() - d.length() - 1) == '.')) return true;
            }
            return false;
        }

        private boolean at(String u, int from, boolean floating) {
            String p = pattern;
            int pl = p.length(), ul = u.length(), pi = 0, ui = from;
            int star = floating ? 0 : -1, mark = from;
            while (true) {
                if (pi == pl) {
                    if (!atEnd || ui == ul) return true;
                } else {
                    char c = p.charAt(pi);
                    if (c == '*') {
                        star = ++pi;
                        mark = ui;
                        continue;
                    }
                    if (ui < ul ? c == u.charAt(ui) || c == '^' && separator(u.charAt(ui)) : c == '^') {
                        pi++;
                        if (ui < ul) ui++;
                        continue;
                    }
                }
                if (star < 0 || mark >= ul) return false;
                pi = star;
                ui = ++mark;
            }
        }

        private static boolean separator(char c) {
            return !(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.' || c == '%');
        }
    }

    static final class Rules {
        private final Rule[] table;
        private Rule wordless;

        Rules(int size) { table = new Rule[size]; }

        private static boolean letter(char c) {
            return c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '%';
        }

        void add(Rule r) {
            // Pick the longest complete word: one that cannot be part of a longer word in a match.
            String p = r.pattern;
            int best = 0, bestAt = -1;
            for (int i = 0; i < p.length(); ) {
                if (!letter(p.charAt(i))) { i++; continue; }
                int j = i;
                while (j < p.length() && letter(p.charAt(j))) j++;
                boolean open = i == 0 ? !(r.atHost || r.atStart) : p.charAt(i - 1) == '*';
                boolean end = j == p.length() ? !r.atEnd : p.charAt(j) == '*';
                String w = p.substring(i, j);
                if (!open && !end && j - i > best && !w.equals("https") && !w.equals("http") && !w.equals("www") && !w.equals("com")) {
                    best = j - i;
                    bestAt = i;
                }
                i = j;
            }
            r.wordless = bestAt < 0;
            int h = 0;
            for (int i = Math.max(0, bestAt); i < bestAt + best; i++) h = h * 31 + p.charAt(i);
            r.word = h;
            file(r);
        }

        /** Puts a rule whose word is known in its place. */
        void file(Rule r) {
            if (r.wordless) {
                r.next = wordless;
                wordless = r;
                return;
            }
            int h = r.word, slot = (h ^ h >>> 15) & table.length - 1;
            r.next = table[slot];
            table[slot] = r;
        }

        List<Rule> list() {
            List<Rule> out = new ArrayList<>();
            for (Rule r = wordless; r != null; r = r.next) out.add(r);
            for (Rule first : table) for (Rule r = first; r != null; r = r.next) out.add(r);
            return out;
        }

        boolean matches(String u, int hs, int he, String page, boolean third, int type) {
            for (Rule r = wordless; r != null; r = r.next) if (r.matches(u, hs, he, page, third, type)) return true;
            int h = 0;
            boolean in = false;
            for (int i = 0, n = u.length(); i <= n; i++) {
                char c = i < n ? u.charAt(i) : ' ';
                if (letter(c)) {
                    h = h * 31 + c;
                    in = true;
                } else if (in) {
                    for (Rule r = table[(h ^ h >>> 15) & table.length - 1]; r != null; r = r.next) {
                        if (r.word == h && r.matches(u, hs, he, page, third, type)) return true;
                    }
                    h = 0;
                    in = false;
                }
            }
            return false;
        }

        int wordlessCount() {
            int n = 0;
            for (Rule r = wordless; r != null; r = r.next) n++;
            return n;
        }
    }

    int slowRules() { return blockRules.wordlessCount() + allowRules.wordlessCount(); }

    static int typeOf(String url, String accept, String extension) {
        switch (extension) {
            case "js": case "mjs": return SCRIPT;
            case "css": return STYLE;
            case "png": case "jpg": case "jpeg": case "gif": case "webp": case "svg": case "ico": case "avif": return IMAGE;
            case "woff": case "woff2": case "ttf": case "otf": return FONT;
            case "mp4": case "webm": case "m3u8": case "ts": case "mp3": case "m4s": case "aac": return MEDIA | XHR;
        }
        if (accept != null) {
            if (accept.startsWith("text/html")) return FRAME;
            if (accept.startsWith("text/css")) return STYLE;
            if (accept.startsWith("image/")) return IMAGE;
        }
        return SCRIPT | XHR | OTHER;
    }

    @Override
    public String toString() {
        return Arrays.toString(new int[]{blocked.used, blockedThirdParty.used, allowed.used, allowedPages.used, count});
    }
}
