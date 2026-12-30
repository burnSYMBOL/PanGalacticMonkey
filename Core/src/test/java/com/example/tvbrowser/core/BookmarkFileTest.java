package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class BookmarkFileTest {
    private static final String CHROME = "<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<!-- This is an automatically generated file. -->\n"
            + "<TITLE>Bookmarks</TITLE>\n<H1>Bookmarks</H1>\n<DL><p>\n"
            + "    <DT><H3 ADD_DATE=\"1\" LAST_MODIFIED=\"2\" PERSONAL_TOOLBAR_FOLDER=\"true\">Bookmarks bar</H3>\n    <DL><p>\n"
            + "        <DT><A HREF=\"https://a.example/?x=1&amp;y=2\" ADD_DATE=\"1\" ICON=\"data:image/png;base64,AAAA\">Tom &amp; Jerry</A>\n"
            + "        <DT><H3 ADD_DATE=\"1\">Shopping</H3>\n        <DL><p>\n"
            + "            <DT><A HREF=\"https://shop.example/\">Shop</A>\n"
            + "            <DT><H3>Food</H3>\n            <DL><p>\n                <DT><A HREF=\"https://food.example/\">Food &quot;now&quot;</A>\n            </DL><p>\n"
            + "        </DL><p>\n        <DT><A HREF=\"javascript:alert(1)\">Script</A>\n    </DL><p>\n"
            + "    <DT><A HREF=\"https://loose.example/\">Loose</A>\n</DL><p>\n";

    @Test public void readsWhatChromeWrites() {
        List<Store.Link> l = BookmarkFile.read(CHROME);
        assertEquals(4, l.size());
        assertEquals("https://a.example/?x=1&y=2", l.get(0).url);
        assertEquals("Tom & Jerry", l.get(0).title);
        assertNull(l.get(0).folder);
        assertEquals("Shopping", l.get(1).folder);
        assertEquals("Shopping / Food", l.get(2).folder);
        assertEquals("Food \"now\"", l.get(2).title);
        assertNull(l.get(3).folder);
    }

    @Test public void whatItWritesComesBack() {
        List<Store.Link> l = new ArrayList<>();
        l.add(new Store.Link("A <b> & \"c\" &lt;", "https://a.example/?q=1&r=\"2\""));
        l.add(new Store.Link("In", "https://b.example/"));
        l.get(1).folder = "Shopping & <Food>";
        String text = BookmarkFile.write(l, Arrays.asList("Shopping & <Food>", "Empty"));
        List<Store.Link> back = BookmarkFile.read(text);
        assertEquals(2, back.size());
        assertEquals("Shopping & <Food>", back.get(0).folder);
        assertEquals(l.get(0).title, back.get(1).title);
        assertEquals(l.get(0).url, back.get(1).url);
    }

    private static String urls(String text) {
        StringBuilder s = new StringBuilder();
        for (Store.Link l : BookmarkFile.read(text)) s.append(l.title).append('=').append(l.url).append(' ');
        return s.toString().trim();
    }

    @Test public void readsSafariAndInternetExplorer() {
        List<Store.Link> l = BookmarkFile.read("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n<HTML>\n<Title>Bookmarks</Title>\n<H1>Bookmarks</H1>\n"
                + "<DT><H3 FOLDED>Favourites</H3>\n<DL><p>\n<DT><A HREF=\"https://apple.example/\">Apple</A>\n</DL><p>\n"
                + "<DT><H3 FOLDED id=\"com.apple.ReadingList\">Reading List</H3>\n<DL><p>\n</DL><p>\n<DT><A HREF=\"https://b.example/\">B</A>\n</HTML>");
        assertEquals(2, l.size());
        assertEquals("Favourites", l.get(0).folder);
        assertNull(l.get(1).folder);
        l = BookmarkFile.read("<!DOCTYPE NETSCAPE-Bookmark-file-1>\r\n<DL><p>\r\n    <DT><H3 FOLDED ADD_DATE=\"1\">News</H3>\r\n    <DL><p>\r\n"
                + "        <DT><A HREF=\"http://n.example/\" ADD_DATE=\"1\" ICON_URI=\"http://n.example/i.ico\" >N</A>\r\n    </DL><p>\r\n</DL><p>\r\n");
        assertEquals("News", l.get(0).folder);
        assertEquals("http://n.example/", l.get(0).url);
    }

    @Test public void readsPlainLists() {
        assertEquals("a.example=https://a.example/x b.example=http://www.b.example", urls("https://a.example/x\r\n\r\nhttp://www.b.example\n"));
        String three = "a.example=https://a.example b.example=https://b.example/1,2 c.example=https://c.example";
        assertEquals(three, urls("https://a.example,https://b.example/1,2, https://c.example"));
        assertEquals("a.example=https://a.example b.co.uk=https://www.b.co.uk/news", urls("a.example, www.b.co.uk/news"));
        assertEquals("My shop=https://a.example/", urls("My shop, https://a.example/"));
        assertEquals("My shop=https://a.example/", urls("\"https://a.example/\",\"My shop\""));
        assertEquals("a.example=https://a.example/", urls("[InternetShortcut]\r\nURL=https://a.example/\r\n"));
        assertEquals("", urls("Nothing to see here. Really, e.g. nothing"));
    }

    @Test public void readsZipsAndWideLetters() throws Exception {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(b)) {
            for (String n : new String[]{"History.json", "Safari/Bookmarks.html"}) {
                z.putNextEntry(new java.util.zip.ZipEntry(n));
                z.write((n.endsWith("json") ? "{}" : CHROME).getBytes("UTF-8"));
            }
        }
        assertEquals(CHROME, BookmarkFile.text(b.toByteArray()));
        assertEquals("https://a.example", BookmarkFile.text("https://a.example".getBytes("UTF-16")));
    }

    @Test public void manyLooseOnesGetAFolder() {
        StringBuilder s = new StringBuilder("<!DOCTYPE NETSCAPE-Bookmark-file-1><DL>");
        for (int i = 0; i < 2000; i++) s.append("<DT><A HREF=\"https://x.example/").append(i).append("\">").append(i).append("</A>\n");
        List<Store.Link> l = BookmarkFile.read(s + "</DL>");
        assertEquals(2000, l.size());
        assertEquals("Imported", l.get(1999).folder);
    }
}
