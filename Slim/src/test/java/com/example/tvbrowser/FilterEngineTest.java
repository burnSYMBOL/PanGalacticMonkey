package com.example.tvbrowser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FilterEngineTest {
    private static FilterEngine with(String... rules) {
        FilterEngine e = new FilterEngine();
        for (String r : rules) e.add(r);
        return e;
    }

    private static boolean blocks(FilterEngine e, String url) {
        return e.blocks(url, "news.example.com", FilterEngine.SCRIPT);
    }

    @Test public void hostRulesCoverSubdomainsOnly() {
        FilterEngine e = with("||ads.net^");
        assertTrue(blocks(e, "https://ads.net/a.js"));
        assertTrue(blocks(e, "https://cdn.ads.net:8080/a.js"));
        assertFalse(blocks(e, "https://goodads.net/a.js"));
        assertFalse(blocks(e, "https://ads.net.example.org/a.js"));
    }

    @Test public void thirdParty() {
        FilterEngine e = with("||example.com^$third-party", "||widgets.com^$third-party");
        assertFalse(blocks(e, "https://static.example.com/a.js"));
        assertTrue(blocks(e, "https://widgets.com/a.js"));
        assertEquals("shop.co.uk", FilterEngine.site("www.shop.co.uk"));
        assertEquals("example.com", FilterEngine.site("a.b.example.com"));
        assertEquals("10.0.0.2", FilterEngine.site("10.0.0.2"));
    }

    @Test public void exceptionsWin() {
        FilterEngine e = with("||ads.net^", "@@||ads.net/player.js$script", "||x.com^", "@@||x.com^$domain=example.com");
        assertFalse(blocks(e, "https://ads.net/player.js"));
        assertTrue(blocks(e, "https://ads.net/other.js"));
        assertFalse(blocks(e, "https://x.com/1.js"));
        assertTrue(e.blocks("https://x.com/1.js", "other.org", FilterEngine.SCRIPT));
    }

    @Test public void pagesCanBeAllowed() {
        FilterEngine e = with("||ads.net^", "@@||example.com^$document");
        assertFalse(blocks(e, "https://ads.net/a.js"));
        assertTrue(e.blocks("https://ads.net/a.js", "other.org", FilterEngine.SCRIPT));
    }

    @Test public void patterns() {
        FilterEngine e = with("/banner/*/img^", "-ad-300x250.", "|https://start.com/ad", "/tail.js|", "||h.com/ads/");
        assertTrue(blocks(e, "https://a.com/banner/foo/img?x"));
        assertTrue(blocks(e, "https://a.com/banner/foo/img"));
        assertFalse(blocks(e, "https://a.com/banner/foo/images"));
        assertTrue(blocks(e, "https://a.com/big-ad-300x250.gif"));
        assertTrue(blocks(e, "https://start.com/ads.js"));
        assertFalse(blocks(e, "https://a.com/?u=https://start.com/ad"));
        assertTrue(blocks(e, "https://a.com/tail.js"));
        assertFalse(blocks(e, "https://a.com/tail.js?1"));
        assertTrue(blocks(e, "https://www.h.com/ads/1.js"));
        assertFalse(blocks(e, "https://a.com/www.h.com/ads/1.js"));
    }

    @Test public void typesAndDomains() {
        FilterEngine e = with("||img.net^$image", "/pixel.$~script", "/track/*$domain=example.com|~news.example.com", "/t2/*$domain=example.com");
        assertFalse(blocks(e, "https://img.net/a"));
        assertTrue(e.blocks("https://img.net/a", "example.com", FilterEngine.IMAGE));
        assertFalse(blocks(e, "https://a.com/pixel.x"));
        assertTrue(e.blocks("https://a.com/pixel.x", "example.com", FilterEngine.IMAGE));
        assertFalse(blocks(e, "https://a.com/track/1"));
        assertTrue(e.blocks("https://a.com/track/1", "www.example.com", FilterEngine.SCRIPT));
        assertTrue(blocks(e, "https://a.com/t2/1"));
        assertFalse(e.blocks("https://a.com/t2/1", "other.org", FilterEngine.SCRIPT));
    }

    @Test public void leavesOutWhatItCannotDo() {
        FilterEngine e = with("||pop.com^$popup", "||doc.com^$document", "||csp.com^$csp=script-src", "example.com##.ad",
                "! note", "[Adblock Plus 2.0]", "/regex[0-9]/", "||r.com^$redirect=noop.js");
        assertEquals(0, e.size());
    }

    @Test public void hostsFiles() {
        FilterEngine e = with("# comment", "0.0.0.0 bad.com", "127.0.0.1 localhost");
        assertTrue(blocks(e, "http://bad.com/"));
        assertEquals(1, e.size());
    }

    @Test public void matchPatterns() {
        assertTrue("https://www.youtube.com/watch?v=1".matches(UserScripts.matchPattern("*://*.youtube.com/watch*")));
        assertTrue("https://youtube.com/watch".matches(UserScripts.matchPattern("*://*.youtube.com/watch*")));
        assertFalse("https://notyoutube.com/watch".matches(UserScripts.matchPattern("*://*.youtube.com/watch*")));
        assertTrue("http://localhost:8099/gm?1".matches(UserScripts.matchPattern("http://localhost:8099/gm*")));
        assertTrue("http://box:81/".matches(UserScripts.matchPattern("http://box/*")));
    }

    private static byte[] saved(FilterEngine e, long stamp) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        e.save(new java.io.DataOutputStream(out), stamp);
        return out.toByteArray();
    }

    @Test public void preparedCopyAnswersTheSame() throws Exception {
        FilterEngine e = with("||ads.net^", "||widgets.com^$third-party", "@@||ads.net/player.js$script", "/banner/*/img^",
                "|https://start.com/ad", "/tail.js|", "||x.com^$domain=example.com|~shop.example.com", "@@||good.org^$document",
                "/w\u00e9rbung/", "*$image,domain=other.org");
        FilterEngine copy = FilterEngine.load(saved(e, 7), 7);
        assertEquals(e.toString(), copy.toString());
        assertEquals(e.slowRules(), copy.slowRules());
        String[] pages = {"news.example.com", "shop.example.com", "other.org", "good.org"};
        String[] urls = {"https://ads.net/a.js", "https://ads.net/player.js", "https://widgets.com/a", "https://a.com/banner/q/img",
                "https://start.com/ad", "https://a.com/tail.js", "https://a.com/tail.js?1", "https://x.com/1",
                "https://a.com/w\u00e9rbung/1", "https://fine.com/"};
        for (String page : pages) for (String url : urls) for (int type = 1; type < 256; type <<= 1) {
            assertEquals(url + " on " + page, e.blocks(url, page, type), copy.blocks(url, page, type));
        }
    }

    @Test public void unusablePreparedCopiesAreRefused() throws Exception {
        byte[] data = saved(with("||ads.net^", "/banner/*/img^$domain=a.com"), 7);
        org.junit.Assert.assertNull(FilterEngine.load(data, 8));
        for (int n = 0; n < data.length; n++) org.junit.Assert.assertNull(FilterEngine.load(java.util.Arrays.copyOf(data, n), 7));
    }
}
