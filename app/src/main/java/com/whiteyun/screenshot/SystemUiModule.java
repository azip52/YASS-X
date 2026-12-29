package com.whiteyun.screenshot;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Process;
import android.util.Log;
import java.util.*;
import de.robv.android.xposed.*;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public final class SystemUiModule implements IXposedHookLoadPackage {
    static final String UI = "com.android.systemui", APP = "com.whiteyun.screenshot";
    static final String PREFIX = UI + ".screenshot.";
    private final Map<UUID, Boolean> keyRequests = boundedMap();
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
            Class<?> task = type(p.classLoader, "ImageExporter$Task");
            Class<?> creator = type(p.classLoader, "ActionIntentCreator");
            java.lang.reflect.Method save = named(controller, "saveScreenshotInBackground", data, UUID.class);
            java.lang.reflect.Method export = named(task, "execute");
            java.lang.reflect.Method edit = named(creator, "createEdit", Uri.class);
            XposedBridge.hookMethod(save, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam h) {
                    Object shot = h.args[0];
                    int source = XposedHelpers.getIntField(shot, "source");
                    Log.i("YASS-X", "SystemUI screenshot source=" + source);
                    if (source == 1 && personal(shot)) keyRequests.put((UUID) h.args[1], true);
                }
            });
            XposedBridge.hookMethod(export, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam h) {
                    Object result = h.getResult();
                    if (result == null) return;
                    UUID id = (UUID) field(result, "requestId");
                    Uri uri = (Uri) field(result, "uri");
                    if (keyRequests.remove(id) != null && uri != null) keyImages.put(uri, true);
                }
            });
            XposedBridge.hookMethod(edit, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam h) {
                    if (!(h.getResult() instanceof Intent)) return; // also called when the coroutine resumes
                    Intent original = (Intent) h.getResult();
                    if (!Intent.ACTION_EDIT.equals(original.getAction()) || !keyImages.containsKey(original.getData())) return;
                    Context context = (Context) field(h.thisObject, "context");
                    try (Cursor c = context.getContentResolver().query(Targets.SETTINGS, null, null, null, null)) {
                        if (c == null || !c.moveToFirst()) return;
                        ComponentName name = ComponentName.unflattenFromString(c.getString(0));
                        if (Targets.available(context, name))
                            h.setResult(new Intent(original).setPackage(null).setComponent(name));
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
