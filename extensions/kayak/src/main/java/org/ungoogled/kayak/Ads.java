package org.ungoogled.kayak;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Drops ad items (inline ads, sponsored results, sponsored destinations) from the result lists KAYAK's
 * search responses hand to the app. The "Hide ads" patch wraps each list getter of those responses with
 * {@link #strip}; every build renames the ad classes, so the patch writes their names into {@link #adClasses}.
 */
public final class Ads {
    private static volatile Set<String> ads;

    private Ads() {
    }

    /** The ad classes' names, separated by '|' (the patch replaces this body). */
    static String adClasses() {
        return "";
    }

    private static Set<String> ads() {
        Set<String> set = ads;
        if (set == null) {
            set = new HashSet<>(Arrays.asList(adClasses().split("\\|")));
            ads = set;
        }
        return set;
    }

    /** {@code list} without its ad items; the same list when it has none. */
    @SuppressWarnings("rawtypes")
    public static List strip(List list) {
        return without(list);
    }

    /** As {@link #strip(List)}, for lists typed ArrayList. */
    @SuppressWarnings("rawtypes")
    public static ArrayList strip(ArrayList list) {
        List kept = without(list);
        return kept == list ? list : (ArrayList) kept;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List without(List list) {
        if (list == null || list.isEmpty()) return list;
        Set<String> ads = ads();
        ArrayList kept = null;
        int index = 0;
        for (Object item : list) {
            boolean ad = item != null && ads.contains(item.getClass().getName());
            if (ad && kept == null) {
                kept = new ArrayList(list.size());
                kept.addAll(list.subList(0, index));
            } else if (!ad && kept != null) {
                kept.add(item);
            }
            index++;
        }
        return kept == null ? list : kept;
    }
}
