package com.example.tvbrowser.core;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

/**
 * Lets another app read one finished download, when the person opens it there. Not open to other apps by itself:
 * each address has to be handed over, and only files in the download folders have one.
 */
public final class FileShare extends ContentProvider {
    /** Set where downloads can go to a memory card or stick, which have a folder of this app too. */
    public static boolean sticks;

    static Uri address(Context c, File f) throws IOException {
        File file = f.getCanonicalFile();
        if (!shared(c, file)) throw new IOException("not a download");
        return new Uri.Builder().scheme("content").authority(c.getPackageName() + ".fileprovider")
                .path(file.getPath()).build();
    }

    private static boolean shared(Context c, File file) throws IOException {
        if (sticks) for (File own : c.getExternalFilesDirs(null)) if (own != null && inside(file, own)) return true;
        File own = c.getExternalFilesDir(null);
        return inside(file, Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS))
                || own != null && inside(file, own);
    }

    /** @param file without links or ".." in its path */
    static boolean inside(File file, File folder) throws IOException {
        return file.getPath().startsWith(folder.getCanonicalPath() + File.separator);
    }

    private File file(Uri u) throws FileNotFoundException {
        try {
            File f = new File(String.valueOf(u.getPath())).getCanonicalFile();
            if (shared(getContext(), f)) return f;
        } catch (IOException ignored) { }
        throw new FileNotFoundException("not a download");
    }

    @Override
    public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("read only");
        return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Cursor query(Uri u, String[] columns, String where, String[] args, String order) {
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor c = new MatrixCursor(columns, 1);
        try {
            File f = file(u);
            Object[] row = new Object[columns.length];
            for (int i = 0; i < row.length; i++) {
                if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) row[i] = f.getName();
                else if (OpenableColumns.SIZE.equals(columns[i])) row[i] = f.length();
            }
            c.addRow(row);
        } catch (FileNotFoundException ignored) { }
        return c;
    }

    @Override
    public String getType(Uri u) {
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(Urls.extension("https://x/" + u.getLastPathSegment()));
        return type != null ? type : "application/octet-stream";
    }

    @Override public boolean onCreate() { return true; }
    @Override public Uri insert(Uri u, ContentValues v) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri u, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
