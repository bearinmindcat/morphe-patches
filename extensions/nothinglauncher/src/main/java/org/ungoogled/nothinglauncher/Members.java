package org.ungoogled.nothinglauncher;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Android members Nothing Launcher uses that an installed app may not (hidden API) or that Android no longer has,
 * used where the phone allows it and answered as "not there" where it does not: a skipped call, 0 / false / null, or
 * for a call that returns its own object (a builder) that object. The patch sends every such call and field access
 * in the app here, through a small generated method per member; the key names the member as dex does:
 * "Lowner;->name(params)return" or "Lowner;->name:type".
 */
public final class Members {
    private static final String TAG = "UA";
    private static final Object MISSING = new Object();
    private static final ConcurrentHashMap<String, Object> MEMBERS = new ConcurrentHashMap<>();

    private Members() {
    }

    private static Class<?> type(String descriptor) throws ClassNotFoundException {
        switch (descriptor) {
            case "V": return void.class;
            case "Z": return boolean.class;
            case "B": return byte.class;
            case "S": return short.class;
            case "C": return char.class;
            case "I": return int.class;
            case "J": return long.class;
            case "F": return float.class;
            case "D": return double.class;
        }
        String name = descriptor.startsWith("[") ? descriptor.replace('/', '.')
                : descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
        return Class.forName(name, false, Members.class.getClassLoader());
    }

    private static List<String> parameters(String list) {
        List<String> out = new ArrayList<>();
        int i = 0;
        while (i < list.length()) {
            int start = i;
            while (list.charAt(i) == '[') i++;
            if (list.charAt(i) == 'L') i = list.indexOf(';', i);
            i++;
            out.add(list.substring(start, i));
        }
        return out;
    }

    /** The member a key names, or MISSING where this phone does not have it. */
    private static Object member(String key) {
        Object found = MEMBERS.get(key);
        if (found != null) return found;
        try {
            int arrow = key.indexOf("->");
            Class<?> owner = type(key.substring(0, arrow));
            String rest = key.substring(arrow + 2);
            int paren = rest.indexOf('(');
            if (paren < 0) {
                Field field = owner.getField(rest.substring(0, rest.indexOf(':')));
                field.setAccessible(true);
                found = field;
            } else {
                List<String> list = parameters(rest.substring(paren + 1, rest.indexOf(')')));
                Class<?>[] types = new Class<?>[list.size()];
                for (int i = 0; i < types.length; i++) types[i] = type(list.get(i));
                Method method = owner.getMethod(rest.substring(0, paren), types);
                method.setAccessible(true);
                found = method;
            }
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            found = MISSING;
            if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "Member missing: " + key);
        }
        MEMBERS.put(key, found);
        return found;
    }

    /**
     * What a missing member answers: nothing, zero, false, an empty collection, null, or for a builder-style call its
     * own object.
     */
    private static Object absent(Object receiver, String key) {
        String type = key.substring(key.lastIndexOf(key.indexOf('(') < 0 ? ':' : ')') + 1);
        switch (type) {
            case "V": return null;
            case "Z": return Boolean.FALSE;
            case "B": return (byte) 0;
            case "S": return (short) 0;
            case "C": return (char) 0;
            case "I": return 0;
            case "J": return 0L;
            case "F": return 0f;
            case "D": return 0d;
        }
        switch (type) {
            case "Ljava/util/List;":
            case "Ljava/util/Collection;":
            case "Ljava/util/ArrayList;":
                return new ArrayList<>();
            case "Ljava/util/Map;":
                return new java.util.HashMap<>();
            case "Ljava/util/Set;":
                return new java.util.HashSet<>();
        }
        try {
            if (receiver != null && type(type).isInstance(receiver)) return receiver;
        } catch (ReflectiveOperationException | LinkageError e) {
            // The return type itself is missing.
        }
        return null;
    }

    private static RuntimeException rethrow(InvocationTargetException e) {
        Throwable cause = e.getCause();
        if (cause instanceof RuntimeException) return (RuntimeException) cause;
        if (cause instanceof Error) throw (Error) cause;
        return new RuntimeException(cause);
    }

    public static Object call(Object receiver, String key, Object[] args) {
        Object m = member(key);
        if (m == MISSING) {
            Object answer = Fallbacks.call(receiver, key, args);
            return answer != Fallbacks.NONE ? answer : absent(receiver, key);
        }
        try {
            return ((Method) m).invoke(receiver, args);
        } catch (InvocationTargetException e) {
            // A call only the system may make (a system service's permission check): "not there" as well.
            if (e.getCause() instanceof SecurityException) return absent(receiver, key);
            throw rethrow(e);
        } catch (IllegalAccessException e) {
            return absent(receiver, key);
        } catch (IllegalArgumentException e) {
            // The method resolved by signature (member() above), but an argument does not fit it: an object rebased
            // off a hidden base (see rebaseSubclasses -- CompositionSamplingListener, WindowlessWindowManager, ...) no
            // longer satisfies the real parameter type. This stayed harmless while the member itself was refused to
            // reflection (member() returned MISSING); once a platform build makes it answerable, invoke() throws this
            // instead. "Not there" as well -- a rebased object was never going to be usable here.
            return absent(receiver, key);
        }
    }

    /** A super call cannot be made from here; where it is missing there is no super method to call anyway. */
    public static Object callSuper(Object receiver, String key, Object[] args) {
        return absent(receiver, key);
    }

    public static Object get(Object receiver, String key) {
        Object f = member(key);
        if (f == MISSING) {
            Object answer = Fallbacks.get(key);
            return answer != Fallbacks.NONE ? answer : absent(receiver, key);
        }
        try {
            return ((Field) f).get(receiver);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            return absent(receiver, key);
        }
    }

    /**
     * An object of an Android class whose constructor an installed app may not call (or the phone lacks): the port's
     * own answer (Fallbacks.construct), else the constructor by reflection where Android allows it, else null.
     */
    public static Object construct(String key, Object[] args) {
        Object answer = Fallbacks.construct(key, args);
        if (answer != Fallbacks.NONE) return answer;
        try {
            int arrow = key.indexOf("->");
            Class<?> owner = type(key.substring(0, arrow));
            String rest = key.substring(arrow + 2);
            List<String> list = parameters(rest.substring(rest.indexOf('(') + 1, rest.indexOf(')')));
            Class<?>[] types = new Class<?>[list.size()];
            for (int i = 0; i < types.length; i++) types[i] = type(list.get(i));
            java.lang.reflect.Constructor<?> constructor = owner.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(args);
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, "Constructor refused: " + key + ": " + e);
            return null;
        }
    }

    public static void set(Object receiver, String key, Object value) {
        Object f = member(key);
        if (f == MISSING) return;
        try {
            ((Field) f).set(receiver, value);
        } catch (IllegalAccessException | IllegalArgumentException e) {
            // Left as it is.
        }
    }
}
