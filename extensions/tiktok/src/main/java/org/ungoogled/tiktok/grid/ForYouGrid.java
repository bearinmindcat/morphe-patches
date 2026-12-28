package org.ungoogled.tiktok.grid;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * For You grid: a read-only grid of the videos For You already has, over the feed. Tap a thumbnail
 * to jump the feed's own pager to it; a Load more button asks the feed's own guarded pager
 * dispatcher for the next page.
 *
 * <p>The bytecode patch hooks three places and calls in here:
 * <ul>
 * <li>{@link #install}, once, from the host Application's onCreate -- the method names below were
 * found at patch time (they are R8-renamed and differ per build) and the one-time setup (tracking
 * the foreground Activity) happens here.</li>
 * <li>{@link #refreshed}, every time For You's own refresh delivery runs (cold start, pull to
 * refresh): the full, fresh list.</li>
 * <li>{@link #appended}, every time For You's own "load more" delivery runs.</li>
 * </ul>
 *
 * <p>Approach borrowed, with credit, from HushFeed (github.com/SysAdminDoc/HushFeed, GPL-3.0),
 * which found these same hook points first; this is an independent implementation with its own
 * fingerprints and its own extension code, calling none of HushFeed's classes.
 */
public final class ForYouGrid {
    private static final String TAG = "ForYouGrid";

    /** The panel's own (position, smooth) pager move, found by the bytecode patch. */
    private static volatile String moveMethodName;
    /** The panel's own guarded pager dispatcher (one String argument), found by the bytecode patch. */
    private static volatile String dispatcherMethodName;
    private static volatile boolean openOnStart;

    /** The For You panel object, from whichever of refreshed/appended last ran. */
    private static volatile WeakReference<Object> panelRef = new WeakReference<>(null);
    private static volatile boolean lastHasMore = true;

    private static volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);
    private static volatile WeakReference<View> gridButton = new WeakReference<>(null);
    private static volatile WeakReference<GridOverlay> overlay = new WeakReference<>(null);
    private static volatile boolean autoOpenedThisStart;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long LOAD_MORE_TIMEOUT_MS = 10_000L;
    private static volatile Runnable loadMoreTimeout;
    /**
     * How often {@link #MAINTAIN} re-checks whether the Grid button/overlay still belong on
     * screen. Nothing here needs faster than this to feel responsive, and a budget hold or the
     * For You tab losing focus has no delivery event of its own to hang a check on.
     */
    private static final long MAINTAIN_INTERVAL_MS = 1_000L;
    private static final Runnable MAINTAIN = new Runnable() {
        @Override public void run() {
            try {
                ensureButton();
                GridOverlay shown = overlay.get();
                Activity activity = currentActivity.get();
                if (shown != null && (activity == null || blockingPanelShowing(activity))) {
                    closeGrid();
                } else if (shown == null && openOnStart && !autoOpenedThisStart && activity != null
                        && panelRef.get() != null && panelIsForYouVisible(activity) && !blockingPanelShowing(activity)) {
                    // The first attempt (from the first refresh) can lose to a HushFeed wellbeing
                    // panel that has no delivery event of its own to retry on when it clears.
                    if (openGrid()) autoOpenedThisStart = true;
                }
            } catch (Throwable problem) {
                Log.e(TAG, "For You grid maintenance tick failed", problem);
            } finally {
                MAIN.postDelayed(this, MAINTAIN_INTERVAL_MS);
            }
        }
    };

    private ForYouGrid() {
    }

    /** Called once from the host Application's onCreate. */
    public static void install(Application app, String moveMethod, String dispatcherMethod, boolean openGridOnStart) {
        try {
            moveMethodName = moveMethod;
            dispatcherMethodName = dispatcherMethod;
            openOnStart = openGridOnStart;
            app.registerActivityLifecycleCallbacks(LIFECYCLE);
            MAIN.postDelayed(MAINTAIN, MAINTAIN_INTERVAL_MS);
            Log.i(TAG, "For You grid installed (move=" + moveMethod + ", loader=" + dispatcherMethod + ")");
        } catch (Throwable problem) {
            Log.e(TAG, "Could not install For You grid", problem);
        }
    }

    private static final Application.ActivityLifecycleCallbacks LIFECYCLE = new Application.ActivityLifecycleCallbacks() {
        @Override public void onActivityResumed(Activity activity) {
            currentActivity = new WeakReference<>(activity);
            ensureButton();
        }

        @Override public void onActivityPaused(Activity activity) {
            if (currentActivity.get() == activity) currentActivity = new WeakReference<>(null);
        }

        @Override public void onActivityDestroyed(Activity activity) {
            GridOverlay shown = overlay.get();
            if (shown != null && shown.ownerActivity() == activity) closeGrid();
            if (gridButton.get() != null && activityOf(gridButton.get()) == activity) gridButton = new WeakReference<>(null);
        }

        @Override public void onActivityCreated(Activity a, Bundle b) { }
        @Override public void onActivityStarted(Activity a) { }
        @Override public void onActivityStopped(Activity a) { }
        @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    };

    private static Activity activityOf(View view) {
        return view.getContext() instanceof Activity ? (Activity) view.getContext() : null;
    }

    /** Called on whatever thread For You's refresh delivery runs on, with the full fresh list. */
    public static void refreshed(Object panel, List<?> videos, boolean hasMore) {
        try {
            panelRef = new WeakReference<>(panel);
            lastHasMore = hasMore;
            int count = videos == null ? 0 : videos.size();
            Log.i(TAG, "For You refreshed: " + count + " items, hasMore=" + hasMore);
            MAIN.post(() -> {
                ensureButton();
                GridOverlay shown = overlay.get();
                if (shown != null) shown.setVideos(currentVideos(), lastHasMore);
                else if (openOnStart && !autoOpenedThisStart && openGrid()) {
                    autoOpenedThisStart = true;
                }
            });
        } catch (Throwable problem) {
            Log.e(TAG, "Could not handle a For You refresh", problem);
        }
    }

    /** Called on whatever thread For You's load-more delivery runs on. */
    public static void appended(Object panel, List<?> videos, boolean hasMore) {
        try {
            panelRef = new WeakReference<>(panel);
            lastHasMore = hasMore;
            int count = videos == null ? 0 : videos.size();
            Log.i(TAG, "For You appended: " + count + " new items, hasMore=" + hasMore);
            MAIN.post(() -> {
                ensureButton();
                cancelLoadMoreTimeout();
                GridOverlay shown = overlay.get();
                if (shown != null) shown.loadMoreFinished(currentVideos(), lastHasMore, null);
            });
        } catch (Throwable problem) {
            Log.e(TAG, "Could not handle a For You append", problem);
        }
    }

    /** The full, current list straight from the panel, not whatever a single delivery carried. */
    static List<Object> currentVideos() {
        Object panel = panelRef.get();
        List<Object> list = Reflect.list(Reflect.call(panel, "getAwemeList"));
        return list != null ? list : new ArrayList<>();
    }

    /** Jumps the feed's own pager to [index], the way a tap on its own cells does. */
    static boolean moveTo(int index) {
        Object panel = panelRef.get();
        String name = moveMethodName;
        if (panel == null || name == null) return false;
        try {
            panel.getClass().getMethod(name, int.class, boolean.class).invoke(panel, index, false);
            return true;
        } catch (ReflectiveOperationException | RuntimeException problem) {
            Log.e(TAG, "Could not move the feed's pager", problem);
            return false;
        }
    }

    /** Asks for the next page the way the feed's own pager does near the end of the list. */
    static boolean askForNextPage() {
        Object panel = panelRef.get();
        String name = dispatcherMethodName;
        if (panel == null || name == null) return false;
        try {
            panel.getClass().getMethod(name, String.class).invoke(panel, "default_prefetch");
            return true;
        } catch (ReflectiveOperationException | RuntimeException problem) {
            Log.e(TAG, "Could not ask for the next For You page", problem);
            return false;
        }
    }

    static void startLoadMoreTimeout(Runnable onTimeout) {
        cancelLoadMoreTimeout();
        Runnable timeout = () -> {
            loadMoreTimeout = null;
            onTimeout.run();
        };
        loadMoreTimeout = timeout;
        MAIN.postDelayed(timeout, LOAD_MORE_TIMEOUT_MS);
    }

    private static void cancelLoadMoreTimeout() {
        Runnable pending = loadMoreTimeout;
        if (pending != null) {
            MAIN.removeCallbacks(pending);
            loadMoreTimeout = null;
        }
    }

    /**
     * Whether the For You panel last heard from is the one actually on screen in [activity] right
     * now, as opposed to a stale reference left over from before the reader swiped to Following/
     * Friends, opened a profile/search, or followed a link into its own Activity.
     *
     * <p>{@code RecommendFeedFragmentPanel}'s ancestor keeps the real {@code androidx.fragment.app.
     * Fragment} it wraps in a public field named {@code fragment} and exposes the fragment's own
     * {@code isResumed()}/{@code getUserVisibleHint()} under those same names (ground-truthed
     * against 48.3.3's {@code BaseListFragmentPanel}/{@code LX/04tO}/{@code LX/04tK} smali) -- a
     * ViewPager-hosted fragment only has both true while it is the selected page of a resumed
     * Activity, which is exactly "the user is looking at this tab right now".
     */
    private static boolean panelIsForYouVisible(Activity activity) {
        Object panel = panelRef.get();
        if (panel == null) return false;
        Object fragment = Reflect.field(panel, "fragment");
        if (fragment == null) return false;
        if (Reflect.call(fragment, "getActivity") != activity) return false;
        boolean resumed = Reflect.boolValue(Reflect.call(panel, "isResumed"), false);
        boolean userVisible = Reflect.boolValue(Reflect.call(panel, "getUserVisibleHint"), false);
        return resumed && userVisible;
    }

    /**
     * Whether something that must not be covered -- HushFeed's Screen time lock / Pause before
     * feed panels, when applied together with this patch -- is up on [activity] right now.
     * Detected structurally (shape only, no HushFeed class ever named): both are a fullscreen,
     * touch-swallowing {@link LinearLayout} ({@code HoldPanel}) added straight to the same content
     * root this grid uses, visible, clickable (to swallow touches) and not focusable (so it is not
     * just some ordinary clickable row).
     */
    private static boolean blockingPanelShowing(Activity activity) {
        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) return false;
        int width = root.getWidth();
        int height = root.getHeight();
        if (width <= 0 || height <= 0) return false;
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            View child = root.getChildAt(i);
            if (!(child instanceof LinearLayout)) continue;
            if (child.getVisibility() != View.VISIBLE) continue;
            if (!child.isClickable() || child.isFocusable()) continue;
            if (child.getWidth() < width * 0.9f) continue;
            if (child.getHeight() < height * 0.5f) continue;
            return true;
        }
        return false;
    }

    /** Adds the small "Grid" button to the foreground activity while, and only while, the reader
     * is actually looking at the For You tab and nothing that must not be covered is up. */
    private static void ensureButton() {
        Activity activity = currentActivity.get();
        View existing = gridButton.get();
        boolean shouldShow = activity != null && !activity.isFinishing()
                && panelIsForYouVisible(activity) && !blockingPanelShowing(activity);
        if (!shouldShow) {
            if (existing != null) {
                ViewGroup parent = existing.getParent() instanceof ViewGroup ? (ViewGroup) existing.getParent() : null;
                if (parent != null) parent.removeView(existing);
                gridButton = new WeakReference<>(null);
            }
            return;
        }
        if (existing != null && existing.getParent() != null && activityOf(existing) == activity) return;

        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) return;
        TextView button = new TextView(activity);
        button.setText("▦ Grid");
        button.setContentDescription("Open the For You grid");
        button.setTextColor(0xFFFFFFFF);
        button.setBackgroundColor(0xB0000000);
        button.setGravity(Gravity.CENTER);
        int minTarget = Math.round(48 * activity.getResources().getDisplayMetrics().density);
        button.setMinWidth(minTarget);
        button.setMinHeight(minTarget);
        int pad = Math.round(10 * activity.getResources().getDisplayMetrics().density);
        button.setPadding(pad, pad / 2, pad, pad / 2);
        button.setOnClickListener(v -> openGrid());
        GridOverlay.markAsButton(button);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.TOP | Gravity.END;
        int margin = Math.round(16 * activity.getResources().getDisplayMetrics().density);
        params.topMargin = margin * 3;
        params.rightMargin = margin;
        try {
            root.addView(button, params);
            gridButton = new WeakReference<>(button);
        } catch (RuntimeException problem) {
            Log.e(TAG, "Could not add the Grid button", problem);
        }
    }

    /**
     * Opens the grid over the current foreground activity, if there is one, data to show, and
     * nothing that must not be covered (HushFeed's wellbeing panels) is up right now.
     *
     * @return whether the grid actually opened.
     */
    static boolean openGrid() {
        Activity activity = currentActivity.get();
        if (activity == null || activity.isFinishing()) return false;
        if (overlay.get() != null) return false;
        if (blockingPanelShowing(activity)) return false;
        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) return false;
        try {
            GridOverlay grid = new GridOverlay(activity, currentVideos(), lastHasMore);
            root.addView(grid, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            overlay = new WeakReference<>(grid);
            return true;
        } catch (Throwable problem) {
            Log.e(TAG, "Could not open the For You grid", problem);
            return false;
        }
    }

    static void closeGrid() {
        GridOverlay grid = overlay.get();
        overlay = new WeakReference<>(null);
        if (grid == null) return;
        ViewGroup parent = grid.getParent() instanceof ViewGroup ? (ViewGroup) grid.getParent() : null;
        if (parent != null) parent.removeView(grid);
    }
}
