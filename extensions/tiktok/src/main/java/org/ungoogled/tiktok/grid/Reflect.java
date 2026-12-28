package org.ungoogled.tiktok.grid;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Small reflection helpers for reading TikTok's own model objects (Aweme, Video, UrlModel), whose
 * public fields and getters are not renamed by this build. The extension cannot compile against
 * TikTok's classes directly (they are not on its classpath), so every read goes through here.
 */
final class Reflect {
    private Reflect() {
    }

    /** The public field [name] of [target], or null if it is missing or not readable. */
    static Object field(Object target, String name) {
        if (target == null) return null;
        try {
            Field field = target.getClass().getField(name);
            return field.get(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    /** The no-argument public method [name] of [target] called, or null if it is missing or throws. */
    static Object call(Object target, String name) {
        if (target == null) return null;
        try {
            Method method = target.getClass().getMethod(name);
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static String string(Object value) {
        return value instanceof String ? (String) value : null;
    }

    static int intValue(Object value, int fallback) {
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    static boolean boolValue(Object value, boolean fallback) {
        return value instanceof Boolean ? (Boolean) value : fallback;
    }

    @SuppressWarnings("unchecked")
    static List<Object> list(Object value) {
        return value instanceof List ? (List<Object>) value : null;
    }
}
