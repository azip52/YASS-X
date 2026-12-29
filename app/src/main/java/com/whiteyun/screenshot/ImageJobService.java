package com.whiteyun.screenshot;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ImageJobService extends Service {
    static final String FINISH_CAPTURE = "com.whiteyun.screenshot.FINISH_CAPTURE";
    private static final String QUEUE = "processing", RESULTS = "results";
    private static final int ACTIVE = 11;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    static File root(Context context) { return new File(context.getFilesDir(), "image-jobs"); }
    static File newJob(Context context) throws IOException {
        File dir = new File(root(context), UUID.randomUUID().toString());
        if (!dir.mkdirs()) throw new IOException("Cannot create image job");
        return dir;
    }

    static synchronized void enqueueImages(Context c, List<Uri> images) throws IOException, JSONException {
        File job = newJob(c);
        JSONArray list = new JSONArray();
        for (Uri image : images) list.put(image.toString());
        try {
            for (Uri image : images) {
                try { c.getContentResolver().takePersistableUriPermission(image, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (SecurityException ignored) { /* The picker may issue a session-only grant. */ }
            }
            submit(c, job, new JSONObject().put("images", list));
        } catch (IOException | RuntimeException e) {
            releaseGrants(c, job, list);
            clear(job);
            throw e;
        }
    }

    static void enqueueWeb(Context c, File dir) throws IOException {
        submit(c, dir, new JSONObject());
    }

    private static void submit(Context c, File dir, JSONObject request) throws IOException {
        writeRequest(dir, request);
        c.startForegroundService(new Intent(c, ImageJobService.class));
    }

    static void writeRequest(File dir, JSONObject request) throws IOException {
        File part = new File(dir, "request.tmp");
        Files.write(part.toPath(), request.toString().getBytes(StandardCharsets.UTF_8));
        if (!part.renameTo(new File(dir, "request.json"))) throw new IOException("Cannot queue image");
    }

    static void resumePending(Context c) {
        File[] abandoned = root(c).listFiles(f -> new File(f, "capturing").isFile()
                && !new File(f, "request.json").exists() && System.currentTimeMillis() - f.lastModified() > 86_400_000L);
        if (abandoned != null) for (File job : abandoned) clear(job);
        File[] jobs = root(c).listFiles(f -> new File(f, "request.json").isFile());
        if (jobs != null && jobs.length > 0) c.startForegroundService(new Intent(c, ImageJobService.class));
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager n = getSystemService(NotificationManager.class);
        n.createNotificationChannel(new NotificationChannel(QUEUE, getString(R.string.channel_work), NotificationManager.IMPORTANCE_LOW));
        n.createNotificationChannel(new NotificationChannel(RESULTS, getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT));
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Notification ongoing = new Notification.Builder(this, QUEUE).setSmallIcon(R.drawable.ic_capture)
                .setContentTitle(getString(R.string.working)).setOngoing(true).setOnlyAlertOnce(true)
                .setProgress(0, 0, true).build();
        startForeground(ACTIVE, ongoing, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        worker.execute(() -> {
            if (intent != null && FINISH_CAPTURE.equals(intent.getAction())) {
                try { acceptCapture(intent); }
                catch (Exception e) { Log.e("YASS-X", "Cannot queue captured frames", e); }
            }
            if (intent != null && "retry".equals(intent.getAction()) && intent.getData() != null) {
                Uri id = intent.getData();
                String name = id.getSchemeSpecificPart();
                if ("yassx".equals(id.getScheme()) && name != null &&
                        name.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) {
                    File dir = new File(root(this), name);
                    File retry = new File(dir, "retry.json");
                    if (retry.isFile() && !retry.renameTo(new File(dir, "request.json")))
                        showResult(dir, null, R.string.failed, getString(R.string.retry_job));
                }
            }
            File[] jobs = root(this).listFiles(f -> new File(f, "request.json").isFile());
            if (jobs != null) {
                Arrays.sort(jobs, Comparator.comparingLong(File::lastModified));
                for (File job : jobs) process(job);
            }
            new Handler(Looper.getMainLooper()).post(() -> stopSelfResult(startId));
        });
        return START_REDELIVER_INTENT;
    }

    @Override public void onDestroy() {
        worker.shutdownNow();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onTimeout(int startId, int fgsType) { stopSelf(); }

    private void acceptCapture(Intent intent) throws IOException, JSONException {
        String id = intent.getStringExtra("id");
        if (id == null || !UUID.fromString(id).toString().equals(id)) throw new IOException("Invalid capture ID");
        File job = new File(root(this), id);
        File capturing = new File(job, "capturing");
        // A redelivered start may arrive after queueing, publishing or a retryable failure.
        if (!capturing.isFile() || new File(job, "request.json").exists() || new File(job, "retry.json").exists()) return;
        int count = intent.getIntExtra("count", 0);
        if (count < 2 || count > CaptureFramesProvider.LIMIT) throw new IOException("Invalid frame count");
        for (int i = 0; i < count; i++) {
            if (new File(job, "frame-" + i + ".png").length() <= 0) throw new IOException("Missing frame " + i);
        }
        JSONObject request = new JSONObject().put("count", count).put("reverse", intent.getBooleanExtra("reverse", false));
        Uri original = intent.getData();
        boolean persisted = false;
        if (Album.isImageItem(original)) {
            request.put("original", original.toString());
            try {
                getContentResolver().takePersistableUriPermission(original, Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                persisted = true;
            } catch (SecurityException e) {
                Log.w("YASS-X", "Original screenshot grant is limited to this service start", e);
            }
        }
        try { writeRequest(job, request); }
        catch (IOException e) {
            if (persisted) releaseOriginal(original);
            throw e;
        }
        capturing.delete();
    }

    private void releaseOriginal(Uri original) {
        try { getContentResolver().releasePersistableUriPermission(original, Intent.FLAG_GRANT_WRITE_URI_PERMISSION); }
        catch (SecurityException ignored) { /* Temporary grants end with the service. */ }
    }

    private boolean removeOriginal(JSONObject request, Uri published) {
        Uri original = Uri.parse(request.optString("original"));
        if (!Album.isImageItem(original)) return false;
        try {
            if (original.getLastPathSegment().equals(published.getLastPathSegment())) return false;
            int removed = getContentResolver().delete(original, null, null);
            Log.i("YASS-X", "Original screenshot cleanup: rows=" + removed);
            return removed == 1;
        } catch (RuntimeException e) {
            Log.w("YASS-X", "Long screenshot published; could not delete its original", e);
            return false;
        } finally { releaseOriginal(original); }
    }

    private static JSONObject read(File dir) throws IOException, JSONException {
        byte[] bytes = Files.readAllBytes(new File(dir, "request.json").toPath());
        return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
    }

    private void process(File job) {
        JSONArray items = null;
        try {
            JSONObject request = read(job);
            items = request.optJSONArray("images");
            File result = new File(job, "result.png");
            boolean review = false;
            boolean longShot = items != null || request.has("count");
            if (longShot) {
                ArrayList<File> frames = new ArrayList<>();
                int count = items == null ? request.getInt("count") : items.length();
                for (int i = 0; i < count; i++) {
                    if (Thread.currentThread().isInterrupted()) return;
                    File frame = new File(job, "frame-" + i + ".png");
                    if (!frame.isFile() && items != null) normalize(Uri.parse(items.getString(i)), frame);
                    frames.add(frame);
                }
                if (request.optBoolean("reverse")) Collections.reverse(frames);
                StreamingLongScreenshotStitcher.Result stitched = StreamingLongScreenshotStitcher.stitch(
                        frames, null, result, null, null);
                review = stitched.plan.needsManualAdjustment();
            }
            if (!result.isFile() || result.length() == 0) throw new IOException("No PNG");
            Uri image = Album.publish(this, result, "Screenshot_" + job.getName() + ".png");
            int message = review ? R.string.review : R.string.tap_view;
            if (request.has("count") && !removeOriginal(request, image)) message = R.string.original_retained;
            showResult(job, image, longShot ? R.string.long_saved : R.string.finished, getString(message));
        } catch (Exception | OutOfMemoryError error) {
            if (Thread.currentThread().isInterrupted()) return;
            Log.e("YASS-X", "Image job failed", error);
            // Retain the request and any complete frames for an explicit retry.
            File request = new File(job, "request.json");
            if (request.renameTo(new File(job, "retry.json"))) {
                showResult(job, null, R.string.failed, getString(R.string.retry_job));
                return;
            }
            showResult(job, null, R.string.failed, error.getClass().getSimpleName());
        }
        releaseGrants(this, job, items);
        clear(job);
    }

    private void normalize(Uri uri, File file) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(getContentResolver(), uri);
        Bitmap bitmap = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            long pixels = (long) info.getSize().getWidth() * info.getSize().getHeight();
            if (pixels > 40000000L) throw new IllegalArgumentException("Image exceeds 40 MP");
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
            decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB));
        });
        File partial = new File(file.getPath() + ".tmp");
        try {
            StreamingLongScreenshotStitcher.writeFramePng(bitmap, partial);
            if (!partial.renameTo(file)) throw new IOException("Frame write");
        } finally {
            bitmap.recycle();
            partial.delete();
        }
    }

    private static synchronized void releaseGrants(Context c, File current, JSONArray list) {
        if (list == null) return;
        Set<String> shared = new HashSet<>();
        File[] jobs = root(c).listFiles();
        if (jobs != null) for (File job : jobs) {
            if (job.equals(current)) continue;
            for (String file : new String[]{"request.json", "retry.json"}) {
                File manifest = new File(job, file);
                if (!manifest.isFile()) continue;
                try {
                    JSONArray images = new JSONObject(new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.UTF_8)).optJSONArray("images");
                    if (images != null) for (int i = 0; i < images.length(); i++) shared.add(images.optString(i));
                } catch (Exception ignored) { return; }
            }
        }
        for (int i = 0; i < list.length(); i++) if (!shared.contains(list.optString(i))) {
            try { c.getContentResolver().releasePersistableUriPermission(Uri.parse(list.optString(i)), Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException ignored) { }
        }
    }

    static void clear(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File file : files) file.delete();
        dir.delete();
    }

    private void showResult(File job, Uri uri, int title, String text) {
        Intent target;
        if (uri != null) {
            target = new Intent(this, ViewResultActivity.class).setData(uri);
        } else {
            target = new Intent(this, ImageJobService.class).setAction("retry")
                    .setData(Uri.fromParts("yassx", job.getName(), null));
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        PendingIntent click = uri == null ? PendingIntent.getForegroundService(this, 0, target, flags)
                : PendingIntent.getActivity(this, 0, target, flags);
        Notification notification = new Notification.Builder(this, RESULTS).setSmallIcon(R.drawable.ic_capture)
                .setContentTitle(getString(title)).setContentText(text).setContentIntent(click)
                .setAutoCancel(true).build();
        try { getSystemService(NotificationManager.class).notify(job.getName(), 1, notification); }
        catch (SecurityException ignored) { /* Saving is independent of notification permission. */ }
    }
}
