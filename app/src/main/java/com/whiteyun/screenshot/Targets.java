package com.whiteyun.screenshot;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;

final class Targets {
    static final String EDITOR = "editor";
    static final String VIEWER = "viewer";
    static final Uri SETTINGS = Uri.parse("content://com.whiteyun.screenshot.settings/editor");

    private Targets() {}
    static SharedPreferences preferences(Context c) {
        return c.getSharedPreferences("open_with", Context.MODE_PRIVATE);
    }

    static ComponentName get(Context c, String key) {
        return ComponentName.unflattenFromString(preferences(c).getString(key, ""));
    }

    static boolean available(Context c, ComponentName component) {
        if (component == null || "com.whiteyun.screenshot".equals(component.getPackageName())) return false;
        try {
            ResolveInfo resolved = c.getPackageManager().resolveActivity(new Intent().setComponent(component), 0);
            if (resolved == null || resolved.activityInfo == null) return false;
            ActivityInfo info = resolved.activityInfo;
            return info.exported &&
                    (info.permission == null || c.getPackageManager().checkPermission(
                            info.permission, "com.whiteyun.screenshot") == PackageManager.PERMISSION_GRANTED);
        } catch (SecurityException ex) {
            return false;
        }
    }

    static Intent viewIntent(Uri image) {
        return new Intent(Intent.ACTION_VIEW).setDataAndType(image, "image/png")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    static Intent gallery(Context c, Uri image) {
        Intent view = viewIntent(image);
        Intent gallery = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY);
        PackageManager pm = c.getPackageManager();
        ResolveInfo target = pm.resolveActivity(gallery, 0);
        if (target != null && !"android".equals(target.activityInfo.packageName)) {
            view.setPackage(target.activityInfo.packageName);
            if (view.resolveActivity(pm) != null) return view;
            view.setPackage(null);
        }
        return view;
    }
}
