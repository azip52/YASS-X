package com.whiteyun.screenshot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.*;
import org.json.*;

/** Private frame spool shared only with the privileged screenshot component. */
public final class CaptureFramesProvider extends ContentProvider {
    static final Uri ROOT = Uri.parse("content://com.whiteyun.screenshot.frames");
    static final int LIMIT = 48;
    private static final String PERMISSION = "android.permission.STATUS_BAR_SERVICE";
    @Override public boolean onCreate() { return true; }

    private File active(String id) {
        if (id == null || !UUID.fromString(id).toString().equals(id)) throw new IllegalArgumentException("Invalid session");
        File dir = new File(ImageJobService.root(getContext()), id);
        if (!new File(dir, "capturing").isFile()) throw new IllegalStateException("Closed session");
        return dir;
    }

    @Override public synchronized Bundle call(String method, String id, Bundle extras) {
        getContext().enforceCallingOrSelfPermission(PERMISSION, "System UI required");
        Bundle response = new Bundle();
        try {
            if ("begin".equals(method)) {
                File dir = ImageJobService.newJob(getContext());
                if (!new File(dir, "capturing").createNewFile()) throw new IOException("Frame spool");
                response.putString("id", dir.getName());
                return response;
            }
            File dir = active(id);
            if ("discard".equals(method)) ImageJobService.clear(dir);
            else if ("finish".equals(method)) {
                int count = extras.getInt("count");
                if (count < 2 || count > LIMIT) throw new IllegalArgumentException("Frame count");
                for (int i = 0; i < count; i++) {
                    if (new File(dir, "frame-" + i + ".png").length() <= 0) throw new IOException("Missing frame");
                }
                ImageJobService.writeRequest(dir, new JSONObject().put("count", count).put("reverse", extras.getBoolean("reverse")));
                new File(dir, "capturing").delete();
            } else throw new IllegalArgumentException("Unknown action");
            return response;
        } catch (IOException | JSONException e) { throw new IllegalStateException(e); }
    }

    @Override public synchronized ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 2 || !"w".equals(mode)) throw new IllegalArgumentException("Invalid frame");
        File dir = active(parts.get(0));
        int index = Integer.parseInt(parts.get(1));
        if (index < 0 || index >= LIMIT) throw new IllegalArgumentException("Frame index");
        return ParcelFileDescriptor.open(new File(dir, "frame-" + index + ".png"),
                ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE | ParcelFileDescriptor.MODE_WRITE_ONLY);
    }
    @Override public String getType(Uri uri) { return "image/png"; }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) { throw new UnsupportedOperationException(); }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException(); }
}
