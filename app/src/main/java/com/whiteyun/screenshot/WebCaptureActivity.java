package com.whiteyun.screenshot;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.*;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class WebCaptureActivity extends Activity {
    private final ExecutorService writer = Executors.newSingleThreadExecutor();
    private WebView web;
    private EditText address;
    private Button start, save;
    private int startY;
    private boolean loading, failed, writing;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        WebView.enableSlowWholeDocumentDraw();
        LinearLayout page = Ui.page(this);
        LinearLayout bar = new LinearLayout(this);
        page.addView(bar);
        address = new EditText(this);
        address.setSingleLine();
        address.setTextSize(16);
        address.setHint(R.string.address);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        bar.addView(address, new LinearLayout.LayoutParams(0, -2, 1));
        Button go = Ui.button(this, R.string.go, 0, v -> navigate());
        bar.addView(go);
        address.setOnEditorActionListener((v, id, event) -> {
            if (id != EditorInfo.IME_ACTION_GO) return false;
            navigate();
            return true;
        });
        web = new WebView(this);
        page.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        WebSettings settings = web.getSettings();
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                return !"https".equalsIgnoreCase(request.getUrl().getScheme());
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap icon) {
                loading = true;
                failed = false;
                startY = 0;
                address.setText(url);
                updateButtons();
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) { failed = true; updateButtons(); }
            }
            @Override public void onPageFinished(WebView v, String url) {
                loading = false;
                updateButtons();
            }
        });
        LinearLayout actions = new LinearLayout(this);
        page.addView(actions);
        start = Ui.button(this, R.string.start, 0, v -> {
            startY = web.getScrollY();
            message(R.string.start_set);
        });
        save = Ui.button(this, R.string.web_save, 0, v -> capture());
        actions.addView(start, new LinearLayout.LayoutParams(0, -2, 1));
        actions.addView(save, new LinearLayout.LayoutParams(0, -2, 1));
        if (state != null) web.restoreState(state);
        updateButtons();
    }

    private void navigate() {
        String value = address.getText().toString().trim();
        if (value.isEmpty()) { address.setError(getString(R.string.bad_page)); return; }
        Uri typed = Uri.parse(value);
        Uri url;
        if (value.contains("://")) url = typed;
        else if (!value.contains(" ") && value.contains(".")) url = Uri.parse("https://" + value);
        else url = Uri.parse("https://www.google.com/search").buildUpon().appendQueryParameter("q", value).build();
        if (!"https".equalsIgnoreCase(url.getScheme()) || url.getHost() == null) {
            address.setError(getString(R.string.bad_page));
            return;
        }
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(), 0);
        web.requestFocus();
        web.loadUrl(url.toString());
    }

    private void updateButtons() {
        boolean ready = !writing && !loading && !failed && web.getUrl() != null;
        start.setEnabled(ready);
        save.setEnabled(ready);
    }

    private void capture() {
        int width = web.getWidth(), height = web.getHeight(), scroll = web.getScrollY();
        int document = Math.round(web.getContentHeight() * web.getScale());
        if (width <= 0 || height <= 0 || document <= 0) { message(R.string.loading); return; }
        int top = Math.min(startY, document - 1);
        int end = scroll > top ? Math.min(document, scroll + height) : document;
        int rows = end - top;
        long budget = Math.min(28_000_000L, Runtime.getRuntime().maxMemory() / 12L);
        if (rows <= 0 || rows > 32768 || (long) rows * width > budget) { message(R.string.too_large); return; }
        Bitmap result = null;
        int left = web.getLeft(), y = web.getTop();
        int wSpec = View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY);
        try {
            result = Bitmap.createBitmap(width, rows, Bitmap.Config.ARGB_8888);
            result.eraseColor(0xffffffff);
            web.scrollTo(0, 0);
            web.measure(wSpec, View.MeasureSpec.makeMeasureSpec(document, View.MeasureSpec.EXACTLY));
            web.layout(left, y, left + width, y + document);
            Canvas canvas = new Canvas(result);
            canvas.translate(0, -top);
            web.draw(canvas);
        } catch (RuntimeException | OutOfMemoryError e) {
            if (result != null) result.recycle();
            message(R.string.render_error);
            return;
        } finally {
            web.measure(wSpec, View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            web.layout(left, y, left + width, y + height);
            web.scrollTo(0, scroll);
            web.requestLayout();
        }
        writing = true;
        updateButtons();
        Bitmap captured = result;
        writer.execute(() -> {
            File job = null;
            int feedback = R.string.queued;
            try {
                job = ImageJobService.newJob(this);
                StreamingLongScreenshotStitcher.writeFramePng(captured, new File(job, "result.png"));
                ImageJobService.enqueueWeb(this, job);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                if (job != null && !new File(job, "request.json").exists()) ImageJobService.clear(job);
                feedback = R.string.failed;
            } finally {
                captured.recycle();
            }
            int status = feedback;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                writing = false;
                updateButtons();
                message(status);
            });
        });
    }

    private void message(int resource) { Toast.makeText(this, resource, Toast.LENGTH_SHORT).show(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        web.saveState(state);
    }
    @Override protected void onDestroy() {
        writer.shutdown();
        ((android.view.ViewGroup) web.getParent()).removeView(web);
        web.destroy();
        super.onDestroy();
    }
}
