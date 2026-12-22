package org.ungoogled.onepluslauncher;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * What OnePlus Launcher's ColorOS stand-ins answer through (generated from .github/scripts/coloros-standins/runtime):
 * the phone's own system properties for ColorOS's SystemProperties wrappers, the Android object a ColorOS graphics
 * wrapper (OplusCanvas, OplusPath, OplusOutline) was made around, and stand-ins of ColorOS's interfaces whose calls
 * answer "absent". On a ColorOS phone the framework's own classes load first, so none of this runs there.
 */
public final class ColorOS {
    private static Method get;
    private static final Map<Object, Object> WRAPPED = Collections.synchronizedMap(new WeakHashMap<>());

    private ColorOS() {
    }

    /** The phone's own value, or def where it has none (Android's hidden SystemProperties, by reflection). */
    public static String prop(String key, String def) {
        try {
            if (get == null) get = Class.forName("android.os.SystemProperties").getMethod("get", String.class, String.class);
            Object value = key == null ? null : get.invoke(null, key, "");
            return value == null || ((String) value).isEmpty() ? def : (String) value;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return def;
        }
    }

    public static int propInt(String key, int def) {
        try {
            String value = prop(key, null);
            return value == null ? def : Integer.decode(value.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static long propLong(String key, long def) {
        try {
            String value = prop(key, null);
            return value == null ? def : Long.decode(value.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    public static boolean propBoolean(String key, boolean def) {
        String value = prop(key, "");
        switch (value) {
            case "1": case "y": case "yes": case "on": case "true": return true;
            case "0": case "n": case "no": case "off": case "false": return false;
            default: return def;
        }
    }

    private static Method getDirectory, getPathFileHidden, getPathHidden;

    /**
     * The volume's real mount path, for the ColorOS StorageVolumeWrapper stand-in's getPath() (issue #284): the
     * generator's old default answer, "", left every volume but Internal Storage invisible to the app (an SD
     * card's listing depends entirely on this call). API 30+: the public
     * android.os.storage.StorageVolume.getDirectory(). Below that, StorageVolume has no public path accessor; try
     * its two older hidden methods by reflection (best effort -- a high targetSdk app may have them hidden-API-
     * blocked on some Android 10 builds, in which case this falls back to "", same as before).
     */
    public static String storageVolumePath(android.os.storage.StorageVolume volume) {
        if (volume == null) return "";
        try {
            if (getDirectory == null) {
                getDirectory = android.os.storage.StorageVolume.class.getMethod("getDirectory");
            }
            Object dir = getDirectory.invoke(volume);
            if (dir instanceof java.io.File) return ((java.io.File) dir).getPath();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // API < 30, or getDirectory() unavailable: fall through to the older accessors below.
        }
        try {
            if (getPathFileHidden == null) {
                getPathFileHidden = android.os.storage.StorageVolume.class.getMethod("getPathFile");
            }
            Object file = getPathFileHidden.invoke(volume);
            if (file instanceof java.io.File) return ((java.io.File) file).getPath();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // Not present, or hidden-API blocked: try the plain getPath() next.
        }
        try {
            if (getPathHidden == null) {
                getPathHidden = android.os.storage.StorageVolume.class.getMethod("getPath");
            }
            Object path = getPathHidden.invoke(volume);
            if (path != null) return path.toString();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // Hidden-API blocked on this build: no accessor left, answer as the generator did.
        }
        return "";
    }

    /**
     * The first removable volume Android's own StorageManager knows about (the real SD card, when there is one).
     * Used by the ColorOS USB-environment stand-ins' getExternalPath()/getExternalSdDirectory()/
     * isExternalSDRemoved() (issue #284, follow-up): their generator defaults hardcoded "no separate SD card
     * known" -- fine off ColorOS, but the same stand-in also answers for genuine OPPO/OnePlus/realme phones once
     * privateFrameworkClassesPatch (issue #155) routes their real classes through it too, so a real device with a
     * real SD card got "no SD card" even though StorageManager already lists it as a mounted, removable
     * StorageVolume.
     */
    public static android.os.storage.StorageVolume externalSdVolume(android.content.Context context) {
        if (context == null) return null;
        try {
            Object service = context.getSystemService(android.content.Context.STORAGE_SERVICE);
            if (!(service instanceof android.os.storage.StorageManager)) return null;
            for (android.os.storage.StorageVolume volume : ((android.os.storage.StorageManager) service).getStorageVolumes()) {
                if (volume.isRemovable()) return volume;
            }
        } catch (RuntimeException e) {
            // No storage service, or getStorageVolumes() failed.
        }
        return null;
    }

    /**
     * The first removable volume's real mount path (trying each removable volume in turn, in case one's path
     * does not resolve), or null exactly like the stand-in this replaces when none does.
     */
    public static String externalSdPath(android.content.Context context) {
        if (context == null) return null;
        try {
            Object service = context.getSystemService(android.content.Context.STORAGE_SERVICE);
            if (!(service instanceof android.os.storage.StorageManager)) return null;
            for (android.os.storage.StorageVolume volume : ((android.os.storage.StorageManager) service).getStorageVolumes()) {
                if (volume.isRemovable()) {
                    String path = storageVolumePath(volume);
                    if (!path.isEmpty()) return path;
                }
            }
        } catch (RuntimeException e) {
            // No storage service, or getStorageVolumes() failed: answer as the generator did.
        }
        return null;
    }

    /** The same volume as externalSdPath(), as a java.io.File, for getExternalSdDirectory(). */
    public static java.io.File externalSdDirectory(android.content.Context context) {
        String path = externalSdPath(context);
        return path == null ? null : new java.io.File(path);
    }

    /** Remembers the Android object a ColorOS wrapper stand-in was constructed around. */
    public static void wrap(Object wrapper, Object wrapped) {
        if (wrapper != null && wrapped != null) WRAPPED.put(wrapper, wrapped);
    }

    /** The Android object [wrapper] was constructed around, or null. */
    public static <T> T wrapped(Object wrapper, Class<T> type) {
        Object value = WRAPPED.get(wrapper);
        return type.isInstance(value) ? type.cast(value) : null;
    }

    /**
     * A broadcast receiver the app registers at run time without saying whether other apps may send to it (fine for
     * ColorOS's system apps; an installed app targeting Android 14+ gets a SecurityException): exported, as Android
     * registered it before Android 14 (patches/.../coloros/ColorOsReceivers.kt sends the calls here).
     */
    public static android.content.Intent registerReceiver(android.content.Context context,
            android.content.BroadcastReceiver receiver, android.content.IntentFilter filter) {
        return context.registerReceiver(receiver, filter, android.content.Context.RECEIVER_EXPORTED);
    }

    public static android.content.Intent registerReceiver(android.content.Context context,
            android.content.BroadcastReceiver receiver, android.content.IntentFilter filter, String permission,
            android.os.Handler handler) {
        return context.registerReceiver(receiver, filter, permission, handler, android.content.Context.RECEIVER_EXPORTED);
    }

    /** The same with flags: kept when they say exported or not, else exported. */
    public static android.content.Intent registerReceiver(android.content.Context context,
            android.content.BroadcastReceiver receiver, android.content.IntentFilter filter, int flags) {
        return context.registerReceiver(receiver, filter, exported(flags));
    }

    public static android.content.Intent registerReceiver(android.content.Context context,
            android.content.BroadcastReceiver receiver, android.content.IntentFilter filter, String permission,
            android.os.Handler handler, int flags) {
        return context.registerReceiver(receiver, filter, permission, handler, exported(flags));
    }

    private static int exported(int flags) {
        int either = android.content.Context.RECEIVER_EXPORTED | android.content.Context.RECEIVER_NOT_EXPORTED;
        return (flags & either) == 0 ? flags | android.content.Context.RECEIVER_EXPORTED : flags;
    }

    /**
     * A stand-in of a ColorOS interface (a system service's binder interface, ...) whose calls answer "absent"
     * (false / 0 / null), with Android's own answers for the few that have one.
     */
    public static <T> T absent(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
            switch (method.getName()) {
                case "getInitialDisplayDensity": return android.util.DisplayMetrics.DENSITY_DEVICE_STABLE;
                case "hasNavigationBar": return true;
                case "hashCode": return System.identityHashCode(proxy);
                case "equals": return args != null && args.length == 1 && proxy == args[0];
                case "toString": return type.getName() + " (absent off ColorOS)";
                default: break;
            }
            Class<?> r = method.getReturnType();
            if (r == boolean.class) return false;
            if (r == int.class) return 0;
            if (r == long.class) return 0L;
            if (r == float.class) return 0f;
            if (r == double.class) return 0d;
            if (r == short.class) return (short) 0;
            if (r == byte.class) return (byte) 0;
            if (r == char.class) return (char) 0;
            return null;
        }));
    }
}
