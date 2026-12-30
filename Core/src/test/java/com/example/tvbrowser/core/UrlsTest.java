package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class UrlsTest {
    @Test
    public void findsTheOriginalOfATranslatedPage() {
        assertEquals("https://de.wikipedia.org/wiki/A-B", Urls.untranslated("https://de-wikipedia-org.translate.goog/wiki/A-B?_x_tr_sl=auto&_x_tr_tl=en&_x_tr_hl=en-US"));
        assertEquals("https://my-site.example.com/a?q=1&r=2#x", Urls.untranslated("https://my--site-example-com.translate.goog/a?q=1&r=2&_x_tr_sl=auto&_x_tr_tl=en#x"));
        assertEquals("http://old.example.com/", Urls.untranslated("https://old-example-com.translate.goog/?_x_tr_sch=http&_x_tr_sl=auto&_x_tr_tl=en"));
        assertNull(Urls.untranslated("https://example.com/translate.goog"));
    }

    @Test
    public void keepsPrivatePlacesFromGoogle() {
        for (String url : new String[] {"http://192.168.1.5/", "http://localhost:80/", "http://nas/", "http://nas.local/x", "https://me:pw@example.com/",
                "https://example.com:8443/", "http://[::1]/", "about:blank", ""}) assertNull(url, Urls.translated(url, "en"));
    }
}
