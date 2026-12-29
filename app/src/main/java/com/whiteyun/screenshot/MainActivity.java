package com.whiteyun.screenshot;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.*;
import java.util.ArrayList;
import java.util.LinkedHashSet;

public final class MainActivity extends Activity {
    private static final int PICK = 10, NOTIFY = 11;
    private static final int WEB = 1, IMAGES = 2;
    private int pendingTool;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        pendingTool = state == null ? 0 : state.getInt("tool");
        LinearLayout root = Ui.page(this);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 22);
        content.setPadding(side, Ui.dp(this, 32), side, 0);
        root.addView(content);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(Ui.text(this, R.string.app_name, 34), new LinearLayout.LayoutParams(0, Ui.dp(this, 72), 1));
        ImageButton gear = new ImageButton(this);
        gear.setContentDescription(getString(R.string.settings));
        gear.setImageResource(R.drawable.ic_settings);
        TypedValue selectable = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, selectable, true);
        gear.setBackgroundResource(selectable.resourceId);
        gear.setOnClickListener(v -> showSettings());
        header.addView(gear, Ui.dp(this, 48), Ui.dp(this, 48));
        content.addView(header);
        addAction(content, R.string.web, R.drawable.ic_web, 26, () -> startTool(WEB));
        addAction(content, R.string.images, R.drawable.ic_images, 10, () -> startTool(IMAGES));
        ImageJobService.resumePending(this);
    }

    private void addAction(LinearLayout parent, int label, int icon, int gap, Runnable action) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Ui.dp(this, 58));
        p.topMargin = Ui.dp(this, gap);
        parent.addView(Ui.button(this, label, icon, v -> action.run()), p);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tool", pendingTool);
    }

    private void startTool(int tool) {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !Targets.preferences(this).getBoolean("asked_notify", false)) {
            Targets.preferences(this).edit().putBoolean("asked_notify", true).apply();
            pendingTool = tool;
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFY);
        } else {
            openTool(tool);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == NOTIFY && pendingTool != 0) {
            int tool = pendingTool;
            pendingTool = 0;
            openTool(tool);
        }
    }

    private void openTool(int tool) {
        if (tool == WEB) {
            startActivity(new Intent(this, WebCaptureActivity.class));
            return;
        }
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (Build.VERSION.SDK_INT >= 35) {
            Intent ordered = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*")
                    .putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
                    .putExtra(MediaStore.EXTRA_PICK_IMAGES_IN_ORDER, true);
            try { startActivityForResult(ordered, PICK); return; }
            catch (android.content.ActivityNotFoundException ignored) { }
        }
        try { startActivityForResult(pick, PICK); }
        catch (android.content.ActivityNotFoundException e) { Toast.makeText(this, R.string.unsupported, Toast.LENGTH_LONG).show(); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null) return;
        LinkedHashSet<Uri> items = new LinkedHashSet<>();
        ClipData list = data.getClipData();
        if (list != null) for (int i = 0; i < list.getItemCount(); i++) items.add(list.getItemAt(i).getUri());
        else if (data.getData() != null) items.add(data.getData());
        items.removeIf(uri -> uri == null || !"content".equals(uri.getScheme()));
        if (items.size() < 2) {
            Toast.makeText(this, R.string.choose_two, Toast.LENGTH_LONG).show();
            return;
        }
        try {
            ImageJobService.enqueueImages(this, new ArrayList<>(items));
            Toast.makeText(this, R.string.queued, Toast.LENGTH_SHORT).show();
        } catch (Exception ex) {
            Toast.makeText(this, getString(R.string.failed) + " · " + ex.getLocalizedMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showSettings() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout fields = new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(Ui.dp(this, 24), Ui.dp(this, 12), Ui.dp(this, 24), 0);
        scroll.addView(fields);
        fields.addView(Ui.text(this, R.string.routes_help, 14));
        EditText[] edit = group(fields, R.string.editor, Targets.EDITOR);
        EditText[] view = group(fields, R.string.viewer, Targets.VIEWER);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(R.string.routes).setView(scroll)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.save, null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            SharedPreferences.Editor update = Targets.preferences(this).edit();
            if (!readFields(edit, Targets.EDITOR, update) || !readFields(view, Targets.VIEWER, update)) return;
            update.apply();
            getContentResolver().notifyChange(Targets.SETTINGS, null);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private EditText[] group(LinearLayout fields, int title, String key) {
        TextView heading = Ui.text(this, title, 17);
        heading.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 4));
        fields.addView(heading);
        ComponentName value = Targets.get(this, key);
        return new EditText[]{field(fields, R.string.pkg, value == null ? "" : value.getPackageName()),
                field(fields, R.string.cls, value == null ? "" : value.getShortClassName())};
    }

    private EditText field(LinearLayout parent, int title, String value) {
        TextView label = Ui.text(this, title, 12);
        parent.addView(label);
        EditText input = new EditText(this);
        input.setId(android.view.View.generateViewId());
        label.setLabelFor(input.getId());
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextSize(15);
        input.setText(value);
        parent.addView(input);
        return input;
    }

    private boolean readFields(EditText[] group, String key, SharedPreferences.Editor values) {
        String pkg = group[0].getText().toString().trim();
        String cls = group[1].getText().toString().trim();
        if (pkg.isEmpty() && cls.isEmpty()) { values.remove(key); return true; }
        if (pkg.isEmpty() || cls.isEmpty()) {
            group[pkg.isEmpty() ? 0 : 1].setError(getString(R.string.both));
            return false;
        }
        ComponentName name = ComponentName.createRelative(pkg, cls);
        if (!Targets.available(this, name)) { group[1].setError(getString(R.string.invalid)); return false; }
        values.putString(key, name.flattenToShortString());
        return true;
    }
}
