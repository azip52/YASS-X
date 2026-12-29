package com.whiteyun.screenshot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import java.io.*;

final class Album {
    private Album() {}
    static boolean isImageItem(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme()) || !"media".equals(uri.getHost())
                || uri.getQuery() != null || uri.getFragment() != null) return false;
        java.util.List<String> path = uri.getPathSegments();
        return path.size() == 4 && (MediaStore.VOLUME_EXTERNAL.equals(path.get(0))
                || MediaStore.VOLUME_EXTERNAL_PRIMARY.equals(path.get(0)))
                && "images".equals(path.get(1)) && "media".equals(path.get(2)) && path.get(3).matches("[0-9]+");
    }

    static Uri publish(Context context, File png, String name) throws IOException {
        ContentResolver r = context.getContentResolver();
        Uri images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String path = "Pictures/Screenshots/";
        Uri uri = null;
        try (Cursor rows = r.query(MediaStore.setIncludePending(images), new String[]{"_id", "is_pending"}, "relative_path=? AND _display_name=?",
                new String[]{path, name}, null)) {
            if (rows != null && rows.moveToFirst()) {
                uri = ContentUris.withAppendedId(images, rows.getLong(0));
                if (rows.getInt(1) == 0) return uri;
            }
        }
        ContentValues values = new ContentValues();
        if (uri == null) {
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, path);
            values.put(MediaStore.MediaColumns.MIME_TYPE, "image/png");
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            uri = r.insert(images, values);
        }
        if (uri == null) throw new IOException("MediaStore insert");
        try {
            try (InputStream input = new FileInputStream(png); OutputStream output = r.openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException("MediaStore output");
                byte[] buffer = new byte[65536];
                int n;
                while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (r.update(uri, values, null, null) != 1) throw new IOException("MediaStore publish");
            return uri;
        } catch (IOException | RuntimeException error) {
            try { r.delete(uri, null, null); } catch (RuntimeException ignored) { }
            throw error;
        }
    }
}
