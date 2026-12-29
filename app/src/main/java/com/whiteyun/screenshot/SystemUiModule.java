package com.whiteyun.screenshot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.os.UserHandle;
import android.util.Log;
import java.util.*;
import java.util.function.Consumer;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class SystemUiModule implements IXposedHookLoadPackage {
    static final String UI = "com.android.systemui", APP = "com.whiteyun.screenshot";
    static final String PREFIX = UI + ".screenshot.";
    private final Map<Uri, Boolean> keyImages = boundedMap();

    private static <K> Map<K, Boolean> boundedMap() {
        return Collections.synchronizedMap(new LinkedHashMap<K, Boolean>() {
            @Override protected boolean removeEldestEntry(Map.Entry<K, Boolean> eldest) { return size() > 96; }
        });
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam p) {
        if (!UI.equals(p.packageName) || !(UI.equals(p.processName) || (UI + ":screenshot").equals(p.processName))) return;
        try {
            Class<?> controller = type(p.classLoader, "ScreenshotController");
            Class<?> data = type(p.classLoader, "ScreenshotData");
            java.lang.reflect.Method save = named(controller, "saveScreenshotInBackground", data, UUID.class);
            java.lang.reflect.Method launch = named(type(p.classLoader, "ActionIntentExecutor"), "launchIntent", Intent.class, UserHandle.class);
            if (save.getParameterCount() != 4 || save.getParameterTypes()[3] != Consumer.class)
                throw new NoSuchMethodException("Screenshot result consumer");
            XposedBridge.hookMethod(save, new XC_MethodHook() {
                @SuppressWarnings("unchecked")
                @Override protected void beforeHookedMethod(MethodHookParam h) {
                    Object shot = h.args[0];
                    int source = XposedHelpers.getIntField(shot, "source");
                    Log.i("YASS-X", "SystemUI screenshot source=" + source);
                    if (source != 1 || !personal(shot) || !(h.args[3] instanceof Consumer)) return;
                    Consumer<Object> original = (Consumer<Object>) h.args[3];
                    h.args[3] = (Consumer<Object>) result -> {
                        try {
                            Uri uri = result == null ? null : (Uri) field(result, "uri");
                            if (uri != null) {
                                // SystemUI's exporter qualifies the owner, but its editor removes the user prefix.
                                Uri plain = (Uri) XposedHelpers.callStaticMethod(ContentProvider.class, "getUriWithoutUserId", uri);
                                keyImages.put(plain, true);
                            }
                        } catch (RuntimeException | LinkageError e) { Log.w("YASS-X", "Could not associate saved screenshot", e); }
                        original.accept(result);
                    };
                }
            });
            XposedBridge.hookMethod(launch, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam h) {
                    if (!(h.args[0] instanceof Intent) || (h.args[1] != null && !Process.myUserHandle().equals(h.args[1]))) return;
                    Intent original = (Intent) h.args[0];
                    if (!Intent.ACTION_EDIT.equals(original.getAction()) || !keyImages.containsKey(original.getData())) return;
                    Context context = (Context) field(h.thisObject, "context");
                    try (Cursor c = context.getContentResolver().query(Targets.SETTINGS, null, null, null, null)) {
                        if (c == null || !c.moveToFirst()) return;
                        ComponentName name = ComponentName.unflattenFromString(c.getString(0));
                        if (Targets.available(context, name)) {
                            h.args[0] = new Intent(original).setPackage(null).setComponent(name);
                            Log.i("YASS-X", "Routing hardware screenshot to the configured editor");
                        }
                    } catch (RuntimeException e) { Log.w("YASS-X", "Editor settings unavailable", e); }
                }
            });
            Log.i("YASS-X", "Pixel screenshot editor hooks installed in " + p.processName);
            PixelLongCapture.install(p.classLoader, controller, data);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w("YASS-X", "Unsupported SystemUI screenshot adapter", e);
        }
    }

    static boolean personal(Object shot) {
        return Process.myUserHandle().equals(field(shot, "userHandle"));
    }
    static Object field(Object object, String name) { return XposedHelpers.getObjectField(object, name); }
    static Class<?> type(ClassLoader loader, String name) throws ClassNotFoundException {
        return loader.loadClass(PREFIX + name);
    }
    static java.lang.reflect.Method named(Class<?> owner, String name, Class<?>... prefix) throws NoSuchMethodException {
        java.lang.reflect.Method found = null;
        for (java.lang.reflect.Method method : owner.getDeclaredMethods()) {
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
