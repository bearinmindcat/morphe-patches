package org.ungoogled.ui;

/**
 * Hide reviews' place-sheet half that needs more than a plain field read (issue #302): the
 * Reviews tab. {@code PlaceTabsBlueprintImpl.addAllTabsBasedOnPlacemark} builds one finished list
 * of tabs per place (one entry per group the server reported) before consulting the per-tab
 * module registry that decides what to show; filtering THAT list removes only the Reviews entry.
 *
 * <p>An earlier attempt instead emptied the per-group lookup's own {@code Optional} for the
 * Reviews kind. That lookup also feeds the same method's "nothing matched" fallback -- a
 * hardcoded list naming every tab kind, Reviews included -- so for a place whose only recognised
 * group was Reviews, emptying the Optional made the real (filtered) list empty too, and the
 * method silently swapped in that fallback and went on to probe the Reviews module anyway,
 * crashing on some businesses (a null review element reaching Guava's null-checked
 * {@code ImmutableList} builder deep inside the Reviews module). Filtering the finished list,
 * after that fallback decision has already been made from the server's real data, never touches
 * the decision that caused the crash.
 */
public final class HideReviews {
    private HideReviews() {}

    /** The finished per-place tab list, filtered: the Reviews entry dropped when hidden. */
    public static Object filterTabs(Object tabs) {
        if (!Shapes.HIDE_REVIEWS || !(tabs instanceof Iterable)) return tabs;
        try {
            java.util.List<Object> kept = new java.util.ArrayList<>();
            boolean removed = false;
            for (Object tab : (Iterable<?>) tabs) {
                if (tab instanceof Enum && "REVIEWS".equals(((Enum<?>) tab).name())) {
                    removed = true;
                } else {
                    kept.add(tab);
                }
            }
            if (!removed) return tabs;
            // com.google.common.collect.ImmutableList: a public Guava class, kept under its real
            // name even though the app's own classes are obfuscated -- safe to name directly.
            return Class.forName("com.google.common.collect.ImmutableList")
                    .getMethod("copyOf", java.util.Collection.class)
                    .invoke(null, kept);
        } catch (Throwable t) {
            android.util.Log.w("UA", "hide reviews: tab list filter", t);
            return tabs;
        }
    }
}
