package org.ungoogled.kayak;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.concurrent.ConcurrentHashMap;

/**
 * New searches start with the sort last picked in that vertical, cheapest first until one is picked. KAYAK
 * otherwise leaves the sort to its server's "Best" / "Recommended" ranking.
 *
 * Each vertical's sort is an enum whose constants carry a stable key ("price-cheapest", "best-valued", ...)
 * in one of their String fields; R8 renames the fields and some constants, so the key is what is stored.
 */
public final class Sort {
    private static final String PREFS = "ungoogled_sort";
    private static final String CHEAPEST = "price-cheapest";
    private static final ConcurrentHashMap<Class<?>, Field> KEY_FIELDS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, String> LAST = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Object[]> CONSTANTS = new ConcurrentHashMap<>();

    private Sort() {
    }

    /** Whether the last picked sort is kept (the patch replaces this body when it is not). */
    static boolean remember() {
        return true;
    }

    /** The flight sort enum (the patch replaces this body). */
    static Class<?> flightSortType() {
        return null;
    }

    /** The car sort enum (the patch replaces this body). */
    static Class<?> carSortType() {
        return null;
    }

    /** Flights: the request's sort, or the remembered / cheapest one. */
    public static Object flights(Object current) {
        return current != null ? current : constant(flightSortType(), wanted("flights"));
    }

    /** Flights: the sort a search asks KAYAK for (first page and every change). */
    public static void flightsPicked(Object sort) {
        picked("flights", sort);
    }

    /** Cars: the search's sort, or the remembered / cheapest one; a sort the search has is remembered. */
    public static Object cars(Object current) {
        if (current != null) {
            picked("cars", current);
            return current;
        }
        return constant(carSortType(), wanted("cars"));
    }

    /** Stays: the search's sorting (an object holding the sort enum), or one with the remembered / cheapest sort. */
    public static Object stays(Object sorting, Class<?> sortingType) {
        try {
            Constructor<?> make = null;
            for (Constructor<?> c : sortingType.getConstructors()) {
                Class<?>[] parameters = c.getParameterTypes();
                if (parameters.length == 1 && !parameters[0].isPrimitive() && constants(parameters[0]).length > 0) make = c;
            }
            if (make == null) return sorting;
            Class<?> type = make.getParameterTypes()[0];
            if (sorting != null) {
                for (Field f : sortingType.getDeclaredFields()) {
                    if (f.getType() == type && !Modifier.isStatic(f.getModifiers())) {
                        f.setAccessible(true);
                        picked("stays", f.get(sorting));
                    }
                }
                return sorting;
            }
            Object sort = constant(type, wanted("stays"));
            return sort == null ? null : make.newInstance(sort);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return sorting;
        }
    }

    private static String wanted(String vertical) {
        if (!remember()) return CHEAPEST;
        SharedPreferences prefs = prefs();
        return prefs == null ? CHEAPEST : prefs.getString(vertical, CHEAPEST);
    }

    private static void picked(String vertical, Object sort) {
        if (sort == null || !remember()) return;
        String key = key(sort.getClass(), sort);
        if (key == null || key.equals(LAST.get(vertical))) return;
        LAST.put(vertical, key);
        SharedPreferences prefs = prefs();
        if (prefs != null) prefs.edit().putString(vertical, key).apply();
    }

    /** The constants of an enum class: its static fields of its own type (R8 may drop the enum flag). */
    private static Object[] constants(Class<?> type) {
        if (type == null) return new Object[0];
        Object[] cached = CONSTANTS.get(type);
        if (cached != null) return cached;
        java.util.ArrayList<Object> all = new java.util.ArrayList<>();
        for (Field f : type.getDeclaredFields()) {
            if (f.getType() != type || !Modifier.isStatic(f.getModifiers())) continue;
            try {
                f.setAccessible(true);
                Object c = f.get(null);
                if (c != null && !all.contains(c)) all.add(c);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        cached = all.toArray();
        CONSTANTS.put(type, cached);
        return cached;
    }

    /** The constant of [type] whose key is [key], else the cheapest, else null. */
    private static Object constant(Class<?> type, String key) {
        Object cheapest = null;
        for (Object c : constants(type)) {
            String k = key(type, c);
            if (key.equals(k)) return c;
            if (CHEAPEST.equals(k)) cheapest = c;
        }
        return cheapest;
    }

    /** The key of an enum constant: the value of the String field that holds "price-cheapest" for one of them. */
    private static String key(Class<?> type, Object constant) {
        while (type != null && constants(type).length == 0) type = type.getSuperclass();
        if (type == null) return null;
        try {
            Field field = KEY_FIELDS.get(type);
            if (field == null) {
                for (Field f : type.getDeclaredFields()) {
                    if (f.getType() != String.class || Modifier.isStatic(f.getModifiers())) continue;
                    f.setAccessible(true);
                    for (Object c : constants(type)) {
                        if (CHEAPEST.equals(f.get(c))) field = f;
                    }
                }
                if (field == null) return null;
                KEY_FIELDS.put(type, field);
            }
            return (String) field.get(constant);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    @SuppressLint("PrivateApi")
    private static SharedPreferences prefs() {
        try {
            Context context = (Context) Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
            return context == null ? null : context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }
}
