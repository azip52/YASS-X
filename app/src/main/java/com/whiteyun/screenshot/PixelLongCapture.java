package com.whiteyun.screenshot;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.hardware.input.InputManager;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.lang.reflect.Method;
import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import de.robv.android.xposed.*;
import static com.whiteyun.screenshot.SystemUiModule.*;

/** Adapter for the Pixel screenshot shelf and its policy-processed per-request callback. */
final class PixelLongCapture {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Map<IBinder, CompletableFuture<Object>> pending = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int CHIP = -19090;
    private static Offer offer;
    private static volatile Session active;

    static void install(ClassLoader loader, Class<?> controller, Class<?> data) throws ReflectiveOperationException {
        Method handle = named(controller, "handleScreenshot", data);
        if (handle.getParameterCount() != 3 || !Consumer.class.isAssignableFrom(handle.getParameterTypes()[1]))
            throw new NoSuchMethodException("Screenshot callback");
        handle.getParameterTypes()[2].getDeclaredField("mReplyTo");
        Class<?> binder = type(loader, "ui.binder.ScreenshotShelfViewBinder");
        Method update = named(binder, "updateActions", List.class);
        Method scroll = named(controller, "requestScrollCapture", UUID.class, UserHandle.class);
        Class<?> appearance = type(loader, "ui.viewmodel.ActionButtonAppearance");
        Class<?> onClick = loader.loadClass("kotlin.jvm.functions.Function0");
        Constructor<?> style = appearance.getConstructor(Drawable.class, CharSequence.class, CharSequence.class, boolean.class);
        Constructor<?> model = type(loader, "ui.viewmodel.ActionButtonViewModel").getConstructor(appearance, int.class, boolean.class, onClick);
        Object unit = loader.loadClass("kotlin.Unit").getField("INSTANCE").get(null);
        XposedBridge.hookMethod(handle, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                Messenger reply = (Messenger) field(p.args[2], "mReplyTo");
                CompletableFuture<Object> frame = reply == null ? null : pending.remove(reply.getBinder());
                if (frame != null) {
                    p.setResult(null);
                    frame.complete(p.args[0]);
                    // Release the original executor's completion bookkeeping for this private request.
                    ((Consumer<?>) p.args[1]).accept(null);
                    try { reply.send(Message.obtain(null, 2)); } catch (RemoteException ignored) { }
                    return;
                }
                if (offer != null) offer.release();
                if (active != null) {
                    active.stop = true;
                    active.returnCallbackToShelf();
                }
                Object shot = p.args[0];
                if (XposedHelpers.getIntField(shot, "source") != 1 || !personal(shot) ||
                        XposedHelpers.getIntField(shot, "displayId") != Display.DEFAULT_DISPLAY ||
                        XposedHelpers.getBooleanField(shot, "suppressLongScreenshot") || field(shot, "bitmap") == null) return;
                Object proxy = field(p.thisObject, "viewProxy");
                Offer current = new Offer((Context) field(p.thisObject, "context"), (View) field(proxy, "view"),
                        proxy, shot, p.thisObject, p.args[2]);
                Context theme = current.shelf.getContext();
                int icon = theme.getResources().getIdentifier("ic_screenshot_scroll", "drawable", UI);
                if (icon == 0) return;
                try {
                    Object surface = style.newInstance(theme.getDrawable(icon), "", label(theme, "长截图", "Long screenshot"), true);
                    Object click = Proxy.newProxyInstance(loader, new Class<?>[]{onClick}, (self, method, args) -> {
                        switch (method.getName()) {
                            case "invoke": begin(current); return unit;
                            case "equals": return self == args[0];
                            case "hashCode": return System.identityHashCode(self);
                            default: return "YASS-X long screenshot";
                        }
                    });
                    current.chip = model.newInstance(surface, CHIP, true, click);
                } catch (ReflectiveOperationException e) {
                    Log.w("YASS-X", "Native screenshot action unavailable", e);
                    return;
                }
                offer = current;
                offer.shelf.addOnAttachStateChangeListener(offer);
            }
        });
        XposedBridge.hookMethod(update, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                if (offer == null || offer.shelf != p.args[1] || active != null) return;
                List<?> nativeActions = (List<?>) p.args[0];
                if (nativeActions.isEmpty()) return;
                ArrayList<Object> actions = new ArrayList<>(nativeActions);
                actions.add(offer.chip);
                p.args[0] = actions;
            }
        });
        XposedBridge.hookMethod(scroll, new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam h) {
                if (offer != null && offer.shot == field(h.thisObject, "screenshotData")) h.setResult(null);
            }
        });
        Log.i("YASS-X", "Pixel long screenshot hooks installed");
    }

    private static final class Offer implements View.OnAttachStateChangeListener {
        final Context context;
        final View shelf;
        final Object proxy, shot, controller, callback;
        Object chip;
        Offer(Context c, View shelf, Object proxy, Object shot, Object controller, Object callback) {
            this.context = c; this.shelf = shelf; this.proxy = proxy; this.shot = shot;
            this.controller = controller; this.callback = callback;
        }
        void release() {
            shelf.removeOnAttachStateChangeListener(this);
            if (offer == this) {
                removeChip(shelf);
                offer = null;
            }
        }
        @Override public void onViewAttachedToWindow(View v) { }
        @Override public void onViewDetachedFromWindow(View v) { release(); }
    }

    private static void removeChip(View view) {
        View button = view.findViewWithTag(CHIP);
        if (button != null && button.getParent() instanceof LinearLayout) ((LinearLayout) button.getParent()).removeView(button);
    }

    private static String label(Context c, String zh, String en) {
        return "zh".equals(c.getResources().getConfiguration().getLocales().get(0).getLanguage()) ? zh : en;
    }

    private static void begin(Offer o) {
        if (active != null || offer != o) return;
        try {
            Session session = new Session(o);
            session.checkTarget();
            Object reason = XposedHelpers.getStaticObjectField(type(o.context.getClassLoader(), "ScreenshotEvent"), "SCREENSHOT_DISMISSED_OTHER");
            session.holdNativeRequest();
            try {
                active = session;
                XposedHelpers.callMethod(o.proxy, "requestDismissal", reason, null);
                o.release();
                new Thread(session, "YASS-X long capture").start();
            } catch (RuntimeException | Error e) {
                active = null;
                session.returnCallbackToShelf();
                throw e;
            }
        } catch (Exception | LinkageError e) {
            Log.w("YASS-X", "Cannot start long screenshot", e);
            Toast.makeText(o.context, label(o.context, "当前窗口无法启动长截图", "Cannot capture this window"), Toast.LENGTH_SHORT).show();
        }
    }

    private static final class Session implements Runnable {
        final Offer origin;
        final Context context;
        final ActivityManager am;
        final WindowManager windows;
        final ComponentName component;
        final int task, uid, userId, rotation, width, height;
        final Insets bars;
        final Class<?> requestBuilder;
        final InputManager input;
        final Method inject;
        final CompletableFuture<Messenger> service = new CompletableFuture<>();
        volatile boolean stop;
        // Main thread only. The platform screenshot helper keeps its foreground binding
        // until this request reports PROCESS_COMPLETE. Private frame requests use separate messengers.
        private boolean holdingRequest;
        Button done;
        String id;
        int count;
        boolean reverse;
        final ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName n, IBinder remote) { service.complete(new Messenger(remote)); }
            @Override public void onServiceDisconnected(ComponentName n) { stop = true; }
        };

        Session(Offer offer) throws Exception {
            origin = offer;
            context = offer.context;
            windows = context.getSystemService(WindowManager.class);
            am = context.getSystemService(ActivityManager.class);
            ActivityManager.RunningTaskInfo foreground = top();
            component = foreground.topActivity;
            if (component == null || !component.equals(field(offer.shot, "topComponent"))) throw new IOException("Foreground changed");
            task = foreground.taskId;
            uid = context.getPackageManager().getApplicationInfo(component.getPackageName(), 0).uid;
            userId = (Integer) XposedHelpers.callMethod(android.os.Process.myUserHandle(), "getIdentifier");
            rotation = context.getDisplay().getRotation();
            WindowMetrics metrics = windows.getMaximumWindowMetrics();
            width = metrics.getBounds().width();
            height = metrics.getBounds().height();
            bars = metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            requestBuilder = context.getClassLoader().loadClass("com.android.internal.util.ScreenshotRequest$Builder");
            input = context.getSystemService(InputManager.class);
            inject = XposedHelpers.findMethodExact(InputManager.class, "injectInputEvent", InputEvent.class, int.class, int.class);
        }

        ActivityManager.RunningTaskInfo top() throws IOException {
            List<ActivityManager.RunningTaskInfo> tasks = am.getRunningTasks(1);
            if (tasks.isEmpty()) throw new IOException("No foreground task");
            return tasks.get(0);
        }

        @SuppressWarnings("unchecked")
        private List<Object> callbacks() {
            return (List<Object>) field(origin.controller, "currentRequestCallbacks");
        }

        void holdNativeRequest() throws IOException {
            List<Object> callbacks = callbacks();
            if (callbacks.size() != 1 || callbacks.get(0) != origin.callback) throw new IOException("Concurrent screenshot");
            callbacks.remove(0);
            holdingRequest = true;
        }

        void returnCallbackToShelf() {
            if (holdingRequest) {
                callbacks().add(origin.callback);
                holdingRequest = false;
            }
        }

        void completeNativeRequest() {
            if (!holdingRequest) return;
            holdingRequest = false;
            try { ((Messenger) field(origin.callback, "mReplyTo")).send(Message.obtain(null, 2)); }
            catch (RemoteException e) { Log.w("YASS-X", "Screenshot requester disconnected", e); }
        }

        void checkTarget() throws IOException {
            ActivityManager.RunningTaskInfo now = top();
            if (context.getSystemService(KeyguardManager.class).isKeyguardLocked() ||
                    !context.getSystemService(PowerManager.class).isInteractive() ||
                    now.taskId != task || !component.equals(now.topActivity) ||
                    XposedHelpers.getIntField(now, "displayId") != Display.DEFAULT_DISPLAY ||
                    XposedHelpers.getIntField(now, "userId") != userId ||
                    ((Integer) XposedHelpers.callMethod(now, "getWindowingMode")) != 1 ||
                    context.getDisplay().getRotation() != rotation) throw new IOException("Target changed");
        }

        @Override public void run() {
            Bitmap previous = null;
            boolean bound = false;
            try {
                Intent intent = new Intent().setClassName(UI, PREFIX + "TakeScreenshotService");
                bound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE);
                if (!bound) throw new IOException("Screenshot service unavailable");
                service.get(4, TimeUnit.SECONDS);
                for (int i = 0; i < 40 && ui(() -> origin.shelf.isAttachedToWindow()); i++) Thread.sleep(50);
                if (ui(() -> origin.shelf.isAttachedToWindow())) throw new IOException("Screenshot shelf still visible");
                checkTarget();
                id = context.getContentResolver().call(CaptureFramesProvider.ROOT, "begin", null, null).getString("id");
                previous = crop(origin.shot);
                write(previous);
                ui(() -> { showStop(); return true; });
                int retries = 0;
                while (!stop && count < CaptureFramesProvider.LIMIT) {
                    checkTarget();
                    if (!drag()) break;
                    Thread.sleep(320);
                    ui(() -> { done.setVisibility(View.INVISIBLE); return true; });
                    Thread.sleep(180);
                    if (stop) break;
                    checkTarget();
                    Object shot = requestFrame();
                    checkTarget();
                    if (stop) break;
                    Bitmap next = crop(shot);
                    try {
                        if (LongScreenshotStitcher.isNearDuplicate(previous, next)) {
                            if (count != 1 || retries++ >= 2) break;
                            reverse = true;
                        } else {
                            write(next);
                            previous.recycle();
                            previous = next;
                            next = null;
                        }
                    } finally {
                        if (next != null) next.recycle();
                    }
                    ui(() -> { done.setVisibility(View.VISIBLE); return true; });
                }
            } catch (Exception | OutOfMemoryError | LinkageError e) { Log.w("YASS-X", "Long capture stopped", e); }
            finally {
                if (previous != null) previous.recycle();
                if (bound) {
                    try { context.unbindService(connection); }
                    catch (IllegalArgumentException e) { Log.w("YASS-X", "Screenshot service already disconnected", e); }
                }
                try {
                    if (id != null && count >= 2) {
                        Bundle request = new Bundle();
                        request.putInt("count", count);
                        request.putBoolean("reverse", reverse);
                        context.getContentResolver().call(CaptureFramesProvider.ROOT, "finish", id, request);
                        context.startForegroundService(new Intent().setClassName(APP, APP + ".ImageJobService"));
                        Log.i("YASS-X", "Queued long screenshot with " + count + " frames");
                    } else if (id != null) context.getContentResolver().call(CaptureFramesProvider.ROOT, "discard", id, null);
                } catch (RuntimeException e) { Log.w("YASS-X", "Could not queue long screenshot", e); }
                MAIN.post(() -> {
                    try {
                        if (done != null && done.isAttachedToWindow()) windows.removeViewImmediate(done);
                    } finally {
                        active = null;
                        completeNativeRequest();
                    }
                    if (count < 2) Toast.makeText(context, label(context, "没有取得可拼接的后续画面", "No additional scroll frame captured"), Toast.LENGTH_SHORT).show();
                });
            }
        }

        private static <T> T ui(Callable<T> action) throws Exception {
            FutureTask<T> result = new FutureTask<>(action);
            MAIN.post(result);
            return result.get(4, TimeUnit.SECONDS);
        }

        private void showStop() {
            done = new Button(context);
            done.setAllCaps(false);
            done.setText(label(context, "结束", "Finish"));
            done.setOnClickListener(v -> stop = true);
            Object window = field(origin.proxy, "window");
            WindowManager.LayoutParams original = (WindowManager.LayoutParams) field(window, "params");
            WindowManager.LayoutParams p = new WindowManager.LayoutParams(-2, -2, original.type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            p.gravity = Gravity.TOP | Gravity.END;
            p.setTitle("YASS-X");
            windows.addView(done, p);
        }

        private Object requestFrame() throws Exception {
            CompletableFuture<Object> result = new CompletableFuture<>();
            Messenger reply = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
                if (msg.what == 1) result.completeExceptionally(new IOException("System screenshot refused"));
                return true;
            }));
            Object builder = XposedHelpers.newInstance(requestBuilder, 1, 5); // Fullscreen, SCREENSHOT_OTHER.
            XposedHelpers.callMethod(builder, "setDisplayId", Display.DEFAULT_DISPLAY);
            Message msg = Message.obtain(null, 0, XposedHelpers.callMethod(builder, "build"));
            msg.replyTo = reply;
            pending.put(reply.getBinder(), result);
            service.get().send(msg);
            return result.get(6, TimeUnit.SECONDS);
        }

        private Bitmap crop(Object shot) throws IOException {
            if (!personal(shot) || !component.equals(field(shot, "topComponent")) ||
                    XposedHelpers.getIntField(shot, "displayId") != Display.DEFAULT_DISPLAY ||
                    XposedHelpers.getBooleanField(shot, "suppressLongScreenshot"))
                throw new IOException("Screenshot target changed");
            Bitmap nativeFrame = (Bitmap) field(shot, "bitmap");
            if (nativeFrame == null || nativeFrame.getWidth() != width || nativeFrame.getHeight() != height)
                throw new IOException("Unexpected frame dimensions");
            Bitmap software = nativeFrame.copy(Bitmap.Config.ARGB_8888, false);
            if (software == null) throw new IOException("No frame pixels");
            try {
                Bitmap region = Bitmap.createBitmap(software, bars.left, bars.top,
                        width - bars.left - bars.right, height - bars.top - bars.bottom);
                if (region != software) software.recycle();
                return region;
            } catch (RuntimeException | Error e) { software.recycle(); throw e; }
        }

        private void write(Bitmap bitmap) throws IOException {
            Uri uri = CaptureFramesProvider.ROOT.buildUpon().appendPath(id).appendPath(String.valueOf(count)).build();
            try (OutputStream out = context.getContentResolver().openOutputStream(uri, "w")) {
                if (out == null || !bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Frame write failed");
            }
            count++;
        }

        private boolean drag() throws Exception {
            float from = height * (reverse ? 0.50f : 0.78f), mid = height * (reverse ? 0.78f : 0.50f);
            float end = mid + (reverse ? 12f : -12f);
            long down = SystemClock.uptimeMillis();
            float y = from;
            boolean pressed = event(down, MotionEvent.ACTION_DOWN, y);
            if (!pressed) throw new IOException("Target refused input");
            try {
                int period = Math.max(5, Math.min(17, Math.round(1000f / context.getDisplay().getRefreshRate())));
                long lastCheck = down;
                while (!stop) {
                    long now = SystemClock.uptimeMillis();
                    if (now - lastCheck >= 100) { checkTarget(); lastCheck = now; }
                    long t = Math.min(600, now - down);
                    y = t <= 280 ? from + (mid - from) * t / 280f : mid + (end - mid) * (t - 280) / 320f;
                    if (!event(down, MotionEvent.ACTION_MOVE, y)) throw new IOException("Target refused move");
                    if (t == 600) {
                        if (!event(down, MotionEvent.ACTION_UP, end)) throw new IOException("Target refused release");
                        pressed = false;
                        return true;
                    }
                    Thread.sleep(Math.min(period, (t < 280 ? 280 : 600) - t));
                }
                return false;
            } finally { if (pressed) event(down, MotionEvent.ACTION_CANCEL, y); }
        }

        private boolean event(long down, int action, float y) throws Exception {
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, width * .5f, y, 0);
            try {
                event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                XposedHelpers.callMethod(event, "setDisplayId", Display.DEFAULT_DISPLAY);
                return (Boolean) inject.invoke(input, event, 1, uid); // WAIT_FOR_RESULT, target UID only.
            } finally { event.recycle(); }
        }
    }
}
