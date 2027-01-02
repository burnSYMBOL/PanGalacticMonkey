package com.example.tvbrowser.core;

import static org.junit.Assert.*;

import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class SyncTest {
    private static Store.Link link(String t, String u) { return new Store.Link(t, u); }

    private static final class Device implements Sync.Browser {
        final List<Store.Link> marks = new ArrayList<>();
        final List<String> folders = new ArrayList<>();
        JSONObject state = new JSONObject();
        long now = 1_000_000_000_000L;

        void edit(long at) throws Exception { Sync.stamp(state, marks, now = at); }
        @Override public synchronized JSONObject ours() throws org.json.JSONException { return new JSONObject().put("marks", state); }
        @Override public synchronized void theirs(JSONObject m) throws org.json.JSONException {
            Sync.merge(state, m.getJSONObject("marks"));
            Sync.apply(state, marks, folders);
        }
        String urls() {
            List<String> all = new ArrayList<>();
            for (Store.Link l : marks) all.add(l.url + "=" + l.title + (l.folder == null ? "" : "@" + l.folder));
            java.util.Collections.sort(all);
            return all.toString();
        }
    }

    @Test public void devicesEndUpTheSame() throws Exception {
        byte[] key = Sync.key("abcdefghjkmn");
        Device a = new Device(), b = new Device();
        long t = 1_000_000_000_000L;
        a.marks.add(link("One", "https://one.com"));
        a.marks.add(link("Both", "https://both.com"));
        b.marks.add(link("Two", "https://two.com"));
        b.marks.add(link("Both, later", "https://both.com"));
        b.marks.get(0).folder = "News";
        a.edit(t);
        b.edit(t + 5);
        Sync.Server s = new Sync.Server(0, key, a);
        assertTrue(Sync.exchange("127.0.0.1", s.port(), 500, key, b));
        assertEquals("[https://both.com=Both, later, https://one.com=One, https://two.com=Two@News]", a.urls());
        assertEquals(a.urls(), b.urls());
        assertTrue(a.folders.contains("News"));

        // Removed on one device, then it goes on the other instead of coming back.
        a.marks.remove(0);
        a.edit(t + 10);
        assertTrue(Sync.exchange("127.0.0.1", s.port(), 500, key, b));
        assertEquals("[https://both.com=Both, later, https://two.com=Two@News]", b.urls());

        // Added again after that, it is there again.
        b.marks.add(link("One more time", "https://one.com"));
        b.edit(t + 20);
        assertTrue(Sync.exchange("127.0.0.1", s.port(), 500, key, b));
        assertTrue(a.urls().contains("One more time"));
        assertEquals(a.urls(), b.urls());

        // Nobody without the code learns or changes anything.
        Device c = new Device();
        c.marks.add(link("Stranger", "https://bad.com"));
        c.edit(t + 30);
        assertFalse(Sync.exchange("127.0.0.1", s.port(), 500, Sync.key("zzzzzzzzzzzz"), c));
        assertFalse(a.urls().contains("bad.com"));
        assertEquals("[https://bad.com=Stranger]", c.urls());
        s.close();
        assertFalse(Sync.exchange("127.0.0.1", s.port(), 200, key, b));
    }

    @Test public void onlyWebAddressesComeIn() throws Exception {
        Device a = new Device();
        a.theirs(new JSONObject("{\"marks\":{\"m\":{\"javascript:alert(1)\":{\"t\":\"x\",\"at\":5}},\"x\":{}}}"));
        assertEquals("[]", a.urls());
        JSONObject mine = new JSONObject();
        Sync.mergeTabs(mine, new JSONObject("{\"me\":{\"at\":9,\"tabs\":[]},\"tv\":{\"name\":\"TV\",\"at\":9,\"tabs\":[{\"url\":\"https://a.com\"},{\"url\":\"file:///etc\"}]}}"), "me");
        assertFalse(mine.has("me"));
        assertEquals(1, mine.getJSONObject("tv").getJSONArray("tabs").length());
    }

    private static JSONObject over(JSONObject o) throws Exception { return new JSONObject(o.toString()); }

    @Test public void settingsFollowTheLaterChange() throws Exception {
        JSONObject a = new JSONObject(), b = new JSONObject();
        JSONObject va = new JSONObject().put("zoom", 12.0).put("home", "https://a.com"), vb = new JSONObject().put("zoom", 1.1).put("home", "https://b.com");
        Sync.stampValues(a, va, 1000, 1000); // the first device keeps its own
        Sync.stampValues(b, vb, 1000, 0);
        Sync.mergeValues(b, over(a));
        Sync.mergeValues(a, over(b));
        assertEquals(0, Sync.news(a, va).length());
        JSONObject news = Sync.news(b, vb);
        assertEquals("https://a.com", news.getString("home"));
        assertEquals(12.0, news.getDouble("zoom"), 0);
        // 12 from the line and 12.0 from the device are the same, so nothing counts as changed.
        Sync.stampValues(b, new JSONObject().put("zoom", 12.0).put("home", "https://a.com"), 2000, 0);
        assertEquals(1000, b.getJSONObject("zoom").getLong("at"));
        // A change on the second one reaches the first.
        vb = new JSONObject().put("zoom", 12.0).put("home", "https://c.com");
        Sync.stampValues(b, vb, 3000, 0);
        Sync.mergeValues(a, over(b));
        assertEquals("{\"home\":\"https://c.com\"}", Sync.news(a, va).toString());
    }

    @Test public void aPageArrivesOnce() throws Exception {
        org.json.JSONArray sent = new org.json.JSONArray(), seen = new org.json.JSONArray();
        sent.put(new JSONObject().put("id", "1").put("to", "tv").put("url", "https://x.com").put("at", 1000));
        sent.put(new JSONObject().put("id", "2").put("to", "other").put("url", "https://y.com").put("at", 1000));
        sent.put(new JSONObject().put("id", "3").put("to", "tv").put("url", "javascript:alert(1)").put("at", 1000));
        JSONObject message = new JSONObject().put("sent", sent);
        assertEquals(1, Sync.arrived(message, "tv", seen).size());
        assertEquals(0, Sync.arrived(message, "tv", seen).size());
        assertEquals(2, Sync.waiting(sent, new JSONObject().put("got", seen), 2000).length());
        assertEquals(0, Sync.waiting(sent, new JSONObject(), 2000 + Sync.KEEP_SENT_MS).length());
    }

    @Test public void photosStaySharp() {
        assertEquals(1, Show.fit(1920, 1080, 1920, 1080));
        assertEquals(2, Show.fit(4032, 3024, 1920, 1080));
        assertEquals(4, Show.fit(3024, 8064, 1920, 1080));
    }
}
