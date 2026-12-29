package com.whiteyun.screenshot;

import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;

public final class EditorSettingsProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String order) {
        if (!Targets.SETTINGS.equals(uri)) throw new IllegalArgumentException("Unknown setting");
        MatrixCursor cursor = new MatrixCursor(new String[]{"component"}, 1);
        ComponentName target = Targets.get(getContext(), Targets.EDITOR);
        cursor.addRow(new Object[]{target == null ? "" : target.flattenToShortString()});
        return cursor;
    }

    @Override public String getType(Uri uri) { return "vnd.android.cursor.item/vnd.yassx.editor"; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] args) { throw new UnsupportedOperationException(); }
}
