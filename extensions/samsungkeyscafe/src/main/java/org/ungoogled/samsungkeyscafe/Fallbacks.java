package org.ungoogled.samsungkeyscafe;

import android.os.Process;

/** The One UI members Keys Cafe needs a real answer for off One UI, from Android's own public calls. */
final class Fallbacks {
    static final Object NONE = new Object();

    private Fallbacks() {
    }

    static Object call(Object receiver, String key, Object[] args) {
        switch (key) {
            case "Landroid/os/UserHandle;->semGetMyUserId()I":
                return Process.myUid() / 100000;
            case "Landroid/content/pm/PackageManager;->semQueryIntentActivitiesAsUser(Landroid/content/Intent;II)Ljava/util/List;":
                // Keys Cafe's own caller already catches NoSuchMethodError here and falls back to the plain
                // queryIntentActivities; a plain "absent" answer (null) would instead NPE on the next line, which
                // calls .size() on the result unchecked.
                throw new NoSuchMethodError(key);
        }
        return NONE;
    }

    static Object construct(String key, Object[] args) {
        return NONE;
    }

    static Object get(String key) {
        return NONE;
    }
}
