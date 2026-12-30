package com.example.tvbrowser.core;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PasswordFileTest {
    private static String read(String text) throws Exception {
        StringBuilder s = new StringBuilder();
        for (PasswordFile.Login l : PasswordFile.read(text)) s.append(l.site).append('|').append(l.user).append('|').append(l.password).append(' ');
        return s.toString().trim();
    }

    private static final String WANT = "https://www.amazon.com|me@example.com|pa,ss\"1";

    @Test public void readsEveryAppsTable() throws Exception {
        String[] files = {
            /* Chrome, Edge, Brave, Opera */ "name,url,username,password,note\r\namazon.com,https://www.amazon.com/ap/signin,me@example.com,\"pa,ss\"\"1\",\r\n",
            /* Firefox */ "\"url\",\"username\",\"password\",\"httpRealm\",\"formActionOrigin\",\"guid\",\"timeCreated\",\"timeLastUsed\",\"timePasswordChanged\"\r\n"
                + "\"https://www.amazon.com\",\"me@example.com\",\"pa,ss\"\"1\",,\"https://www.amazon.com\",\"{1}\",\"1\",\"1\",\"1\"\r\n",
            /* Apple */ "Title,URL,Username,Password,Notes,OTPAuth\nAmazon,https://www.amazon.com/,me@example.com,\"pa,ss\"\"1\",\"two\nlines, here\",\n",
            /* Bitwarden */ "folder,favorite,type,name,notes,fields,reprompt,login_uri,login_username,login_password,login_totp\n"
                + ",,note,Secret note,hello,,0,,,,\n,1,login,Amazon,,,0,https://www.amazon.com,me@example.com,\"pa,ss\"\"1\",\n",
            /* LastPass */ "url,username,password,totp,extra,name,grouping,fav\nhttps://www.amazon.com/x,me@example.com,\"pa,ss\"\"1\",,,Amazon,,0\n",
            /* 1Password */ "Title,Url,Username,Password,OTPAuth,Favorite,Archived,Tags,Notes\nAmazon,www.amazon.com,me@example.com,\"pa,ss\"\"1\",,false,false,,\n",
            /* Dashlane */ "username,username2,username3,title,password,note,url,category,otpSecret\nme@example.com,,,Amazon,\"pa,ss\"\"1\",,https://www.amazon.com,,\n",
            /* KeePassXC */ "\"Group\",\"Title\",\"Username\",\"Password\",\"URL\",\"Notes\"\n\"Root\",\"Amazon\",\"me@example.com\",\"pa,ss\"\"1\",\"https://www.amazon.com\",\"\"\n",
            /* Proton Pass */ "type,name,url,email,username,password,note,totp\nlogin,Amazon,https://www.amazon.com,me@example.com,,\"pa,ss\"\"1\",,\n",
            /* with a mark in front */ "\uFEFFurl;username;password\nhttps://www.amazon.com;me@example.com;\"pa,ss\"\"1\""};
        for (String f : files) assertEquals(f, WANT, read(f));
    }

    @Test public void leavesOutWhatNoPageCanUse() throws Exception {
        assertEquals("", read("name,url,username,password\nApp,android://abc@com.example/,me,pw\nEmpty,https://a.example,me,\nNone,,me,pw\n"));
        assertEquals("", read("one,two\n1,2\n"));
        assertEquals("https://a.example|me|1 https://b.example|me|1",
                read("login_uri,login_username,login_password\n\"https://a.example,https://b.example/x\",me,1\nhttps://a.example,me,1\n"));
    }

    @Test public void onlyFitsItsOwnSite() {
        String a = "https://amazon.com", w = "https://www.amazon.com";
        assertEquals(PasswordFile.SAME, PasswordFile.fits(a, w));
        assertEquals(PasswordFile.SAME, PasswordFile.fits(w, a));
        assertEquals(PasswordFile.SAME, PasswordFile.fits("http://www.amazon.com", w));
        assertEquals(PasswordFile.BELOW, PasswordFile.fits(w, "https://login.amazon.com"));
        for (String no : new String[]{"http://www.amazon.com", "https://www.amazon.com.evil.example", "https://notamazon.com", "https://amazon.com:8443",
                "https://www.amazon.co", ""}) assertEquals(no, PasswordFile.NO, PasswordFile.fits(w, no));
        assertEquals(PasswordFile.NO, PasswordFile.fits("https://login.amazon.com", w));
        assertEquals(PasswordFile.SAME, PasswordFile.fits("http://localhost:1", "http://localhost:1"));
    }
}
