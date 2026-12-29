package com.whiteyun.screenshot;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

public final class ViewResultActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Uri image = getIntent().getData();
        if (state == null && image != null && "content".equals(image.getScheme()) && "media".equals(image.getAuthority())) {
            ComponentName custom = Targets.get(this, Targets.VIEWER);
            boolean opened = Targets.available(this, custom) && open(Targets.viewIntent(image).setComponent(custom));
            if (!opened && !open(Targets.gallery(this, image))) {
                Toast.makeText(this, R.string.unavailable, Toast.LENGTH_LONG).show();
            }
        }
        finish();
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException ex) {
            return false;
        }
    }
}
