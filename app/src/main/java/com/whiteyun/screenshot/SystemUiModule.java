package com.whiteyun.screenshot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import java.util.*;
import java.util.function.Consumer;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.CompletableFuture;
import io.github.libxposed.api.XposedModule;

public final class SystemUiModule extends XposedModule {
    static final String UI = "com.android.systemui", APP = "com.whiteyun.screenshot";
    static final String PREFIX = UI + ".screenshot.";
    private final Map<Uri, Boolean> keyImages = boundedMap();

    private static <K> Map<K, Boolean> boundedMap() {
        return Collections.synchronizedMap(new LinkedHashMap<K, Boolean>() {
            @Override protected boolean removeEldestEntry(Map.Entry<K, Boolean> eldest) { return size() > 96; }
        });
    }

    private String processName;
    private boolean installed;

    @Override public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
    }

    @Override public synchronized void onPackageReady(PackageReadyParam param) {
        if (Build.VERSION.SDK_INT != 37 || installed || !param.isFirstPackage() || !UI.equals(param.getPackageName())
                || !(UI.equals(processName) || (UI + ":screenshot").equals(processName))) return;
        ClassLoader loader = param.getClassLoader();
        try {
            Class<?> controller = type(loader, "ScreenshotController");
            Class<?> data = type(loader, "ScreenshotData");
            Method save = named(controller, "saveScreenshotInBackground", data, UUID.class);
            Method launch = named(type(loader, "ActionIntentExecutor"), "launchIntent", Intent.class, UserHandle.class);
            if (save.getParameterCount() != 4 || save.getParameterTypes()[3] != Consumer.class)
                throw new NoSuchMethodException("Screenshot result consumer");
            hook(save).intercept(this::onSaving);
            hook(launch).intercept(this::onLaunch);
            installed = true;
            PixelLongCapture.install(this, loader, controller, data);
            Log.i("YASS-X", "API 101 screenshot hooks installed in " + processName);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w("YASS-X", "Unsupported SystemUI screenshot adapter", e);
        }
    }

    @SuppressWarnings("unchecked")
    private Object onSaving(Chain chain) throws Throwable {
        Object shot = chain.getArg(0);
        int source = (int) field(shot, "source");
        Log.i("YASS-X", "SystemUI screenshot source=" + source);
        if (source != 1 || !personal(shot) || !(chain.getArg(3) instanceof Consumer)) return chain.proceed();
        Consumer<Object> original = (Consumer<Object>) chain.getArg(3);
        CompletableFuture<Uri> export = PixelLongCapture.exportFor(shot);
        Object[] args = chain.getArgs().toArray();
        args[3] = (Consumer<Object>) result -> {
            Uri saved = null;
            try {
                Uri uri = result == null ? null : (Uri) field(result, "uri");
                if (uri != null && "content".equals(uri.getScheme()) && "media".equals(uri.getHost())) {
                    // SystemUI strips its user qualifier before launching the editor.
                    Uri plain = uri.buildUpon().encodedAuthority(uri.getHost()).build();
                    keyImages.put(plain, true);
                    if (Album.isImageItem(plain)) saved = uri;
                }
            } catch (RuntimeException | LinkageError e) {
                Log.w("YASS-X", "Could not associate saved screenshot", e);
            } finally {
                if (export != null) export.complete(saved);
            }
            original.accept(result);
        };
        return chain.proceed(args);
    }

    private Object onLaunch(Chain chain) throws Throwable {
        Intent original = (Intent) chain.getArg(0);
        if (original == null || !Intent.ACTION_EDIT.equals(original.getAction()) || !keyImages.containsKey(original.getData())
                || chain.getArg(1) != null && !Process.myUserHandle().equals(chain.getArg(1))) return chain.proceed();
        Context context = (Context) field(chain.getThisObject(), "context");
        Intent replacement = null;
        try (Cursor c = context.getContentResolver().query(Targets.SETTINGS, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                ComponentName name = ComponentName.unflattenFromString(c.getString(0));
                if (Targets.available(context, name)) replacement = new Intent(original).setPackage(null).setComponent(name);
            }
        } catch (RuntimeException e) { Log.w("YASS-X", "Editor settings unavailable", e); }
        if (replacement == null) return chain.proceed();
        Object[] args = chain.getArgs().toArray();
        args[0] = replacement;
        Log.i("YASS-X", "Routing hardware screenshot to the configured editor");
        return chain.proceed(args);
    }

    static boolean personal(Object shot) {
        return Process.myUserHandle().equals(field(shot, "userHandle"));
    }

    static Object field(Object object, String name) {
        for (Class<?> owner = object.getClass(); owner != null; owner = owner.getSuperclass()) {
            try {
                Field field = owner.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(object);
            } catch (NoSuchFieldException ignored) {
                // Some ROMs inherit fields from the base controller or TaskInfo.
            } catch (IllegalAccessException e) { throw new IllegalStateException(name, e); }
        }
        throw new IllegalStateException("Missing " + object.getClass().getName() + "." + name);
    }
    static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return loader.loadClass(PREFIX + name);
    }
    static Method named(Class<?> owner, String name, Class<?>... prefix) throws NoSuchMethodException {
        Method found = null;
        for (Method method : owner.getDeclaredMethods()) {
            Class<?>[] args = method.getParameterTypes();
            if (!method.getName().equals(name) || args.length < prefix.length) continue;
            if (!Arrays.equals(prefix, Arrays.copyOf(args, prefix.length))) continue;
            if (found != null) throw new NoSuchMethodException("Ambiguous " + name);
            found = method;
        }
        if (found == null) throw new NoSuchMethodException(owner.getName() + "." + name);
        return found;
    }
}
