package org.ungoogled.tiktok.grid;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The read-only grid itself: a top bar ("For You" + Close), a grid of covers, and a Load more
 * button. Back and Close both just remove this view and leave the feed exactly as it was.
 */
final class GridOverlay extends FrameLayout {
    /** TikTok marks a LIVE item this way; left out of the grid (it has no still cover anyway). */
    private static final int AWEME_TYPE_LIVE = 101;
    /** Below this width the grid is always 2 columns; at or above it, 3 or more (guide: "wider than 600dp"). */
    private static final int WIDE_BREAKPOINT_DP = 600;
    /** Minimum Android touch target, applied to Close, Load more and the Grid button. */
    private static final int MIN_TARGET_DP = 48;

    private final Activity activity;
    private final GridView gridView;
    private final Adapter adapter;
    private final Button loadMoreButton;
    private final TextView statusText;
    private final LinearLayout topBar;
    private final LinearLayout bottomBar;
    private final int basePad;
    private boolean loadingMore;
    private int currentColumns;

    GridOverlay(Activity activity, List<Object> videos, boolean hasMore) {
        super(activity);
        this.activity = activity;
        setBackgroundColor(0xDD000000);
        setClickable(true);
        setFocusableInTouchMode(true);

        LinearLayout column = new LinearLayout(activity);
        column.setOrientation(LinearLayout.VERTICAL);
        addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int pad = dp(12);
        basePad = pad;
        int minTarget = dp(MIN_TARGET_DP);

        topBar = new LinearLayout(activity);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(pad, pad, pad, pad);
        TextView title = new TextView(activity);
        title.setText("For You");
        title.setContentDescription("For You grid");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(title, titleParams);
        TextView close = new TextView(activity);
        close.setText("Close");
        close.setContentDescription("Close the For You grid");
        close.setTextColor(Color.WHITE);
        close.setGravity(Gravity.CENTER);
        close.setMinWidth(minTarget);
        close.setMinHeight(minTarget);
        close.setPadding(pad, pad / 2, pad, pad / 2);
        close.setOnClickListener(v -> ForYouGrid.closeGrid());
        markAsButton(close);
        topBar.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(topBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        gridView = new GridView(activity);
        currentColumns = columnsFor(activity.getResources().getDisplayMetrics().widthPixels);
        gridView.setNumColumns(currentColumns);
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setHorizontalSpacing(dp(4));
        gridView.setVerticalSpacing(dp(4));
        gridView.setPadding(pad, 0, pad, pad);
        gridView.setClipToPadding(false);
        adapter = new Adapter(activity);
        adapter.setVideos(videos);
        gridView.setAdapter(adapter);
        gridView.setOnItemClickListener(this::onTileTapped);
        column.addView(gridView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomBar = new LinearLayout(activity);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(pad, pad, pad, pad);
        statusText = new TextView(activity);
        statusText.setTextColor(Color.LTGRAY);
        statusText.setGravity(Gravity.CENTER);
        statusText.setVisibility(GONE);
        bottomBar.addView(statusText, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        loadMoreButton = new Button(activity);
        loadMoreButton.setText("Load more");
        loadMoreButton.setMinimumWidth(minTarget);
        loadMoreButton.setMinimumHeight(minTarget);
        loadMoreButton.setOnClickListener(v -> onLoadMoreTapped());
        bottomBar.addView(loadMoreButton, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(bottomBar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        updateLoadMoreVisibility(hasMore);

        setOnKeyListener((v, keyCode, event) -> {
            if (keyCode == KeyEvent.KEYCODE_BACK && event.getAction() == KeyEvent.ACTION_UP) {
                ForYouGrid.closeGrid();
                return true;
            }
            return false;
        });

        // The status bar and (on gesture/3-button nav) the bottom bar otherwise draw over the
        // title row and the Load more row, since this view is a plain sibling of TikTok's own
        // content added straight to the activity's content root, not something the system already
        // insets for us.
        applyWindowInsets(getRootWindowInsets());
        setOnApplyWindowInsetsListener((v, insets) -> {
            applyWindowInsets(insets);
            return insets;
        });
    }

    private void applyWindowInsets(WindowInsets insets) {
        int top = insets != null ? insets.getSystemWindowInsetTop() : 0;
        int bottom = insets != null ? insets.getSystemWindowInsetBottom() : 0;
        topBar.setPadding(topBar.getPaddingLeft(), basePad + top, topBar.getPaddingRight(), topBar.getPaddingBottom());
        bottomBar.setPadding(bottomBar.getPaddingLeft(), bottomBar.getPaddingTop(), bottomBar.getPaddingRight(), basePad + bottom);
    }

    /** 2 columns below the guide's 600dp breakpoint, 3 or more (one per ~200dp) at or above it. */
    private int columnsFor(int widthPx) {
        float widthDp = widthPx / activity.getResources().getDisplayMetrics().density;
        if (widthDp < WIDE_BREAKPOINT_DP) return 2;
        return Math.max(3, (int) (widthDp / 200f));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0) return;
        int columns = columnsFor(w);
        if (columns != currentColumns) {
            currentColumns = columns;
            gridView.setNumColumns(columns);
        }
    }

    /** Gives a plain TextView the role and announcement a real Button gets from TalkBack. */
    static void markAsButton(View view) {
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        });
    }

    Activity ownerActivity() {
        return activity;
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
    }

    /** A refresh landed while the grid is open: redraw with the fresh list. */
    void setVideos(List<Object> videos, boolean hasMore) {
        adapter.setVideos(videos);
        updateLoadMoreVisibility(hasMore);
    }

    /** The load-more we asked for came back (or timed out, with [error] set). */
    void loadMoreFinished(List<Object> videos, boolean hasMore, String error) {
        loadingMore = false;
        loadMoreButton.setEnabled(true);
        loadMoreButton.setText("Load more");
        if (error != null) {
            statusText.setVisibility(VISIBLE);
            statusText.setText(error);
        } else {
            statusText.setVisibility(GONE);
            adapter.setVideos(videos);
        }
        updateLoadMoreVisibility(hasMore);
    }

    private void updateLoadMoreVisibility(boolean hasMore) {
        loadMoreButton.setVisibility(hasMore ? VISIBLE : GONE);
    }

    private void onLoadMoreTapped() {
        if (loadingMore) return;
        loadingMore = true;
        loadMoreButton.setEnabled(false);
        loadMoreButton.setText("Loading…");
        statusText.setVisibility(GONE);
        if (!ForYouGrid.askForNextPage()) {
            loadMoreFinished(adapter.videos, true, "Couldn't ask For You for more videos.");
            return;
        }
        ForYouGrid.startLoadMoreTimeout(() -> {
            if (loadingMore) loadMoreFinished(adapter.videos, true, "Still waiting on more videos… try again.");
        });
    }

    private void onTileTapped(AdapterView<?> parent, View view, int position, long id) {
        Object tapped = adapter.getItem(position);
        String videoId = Reflect.string(Reflect.field(tapped, "aid"));
        if (videoId == null) {
            Toast.makeText(activity, "That video has no id to jump to.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<Object> fresh = ForYouGrid.currentVideos();
        int index = indexOfAweme(fresh, videoId);
        if (index < 0) {
            Toast.makeText(activity, "That video isn't in the feed any more. Refreshing the grid.", Toast.LENGTH_SHORT).show();
            adapter.setVideos(fresh);
            return;
        }
        if (ForYouGrid.moveTo(index)) {
            ForYouGrid.closeGrid();
        } else {
            Toast.makeText(activity, "Couldn't jump to that video.", Toast.LENGTH_SHORT).show();
        }
    }

    private static int indexOfAweme(List<Object> videos, String id) {
        for (int i = 0; i < videos.size(); i++) {
            if (id.equals(Reflect.string(Reflect.field(videos.get(i), "aid")))) return i;
        }
        return -1;
    }

    /** The grid's own tiles: cover only, for the videos the feed already has, LIVE left out. */
    private static final class Adapter extends BaseAdapter {
        private final Activity activity;
        final List<Object> videos = new ArrayList<>();

        Adapter(Activity activity) {
            this.activity = activity;
        }

        void setVideos(List<Object> fresh) {
            videos.clear();
            if (fresh != null) {
                for (Object video : fresh) {
                    int type = Reflect.intValue(Reflect.field(video, "awemeType"), -1);
                    if (type != AWEME_TYPE_LIVE) videos.add(video);
                }
            }
            notifyDataSetChanged();
        }

        @Override public int getCount() {
            return videos.size();
        }

        @Override public Object getItem(int position) {
            return videos.get(position);
        }

        @Override public long getItemId(int position) {
            return position;
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            Tile tile = convertView instanceof Tile ? (Tile) convertView : new Tile(activity);
            tile.bind(videos.get(position));
            return tile;
        }
    }

    /** One grid cell: a square cover image, with a small "Ad" chip for a promoted post. */
    private static final class Tile extends FrameLayout {
        private final ImageView cover;
        private final TextView adBadge;
        private String loadingUrl;

        Tile(Activity activity) {
            super(activity);
            int side = Math.round(140 * activity.getResources().getDisplayMetrics().density / 1.3f);
            setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, side));
            cover = new ImageView(activity);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            cover.setBackgroundColor(0xFF202020);
            addView(cover, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            adBadge = new TextView(activity);
            adBadge.setText("Ad");
            adBadge.setTextColor(Color.WHITE);
            adBadge.setBackgroundColor(0xA0000000);
            int pad = Math.round(4 * activity.getResources().getDisplayMetrics().density);
            adBadge.setPadding(pad, pad / 2, pad, pad / 2);
            adBadge.setVisibility(GONE);
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            badgeParams.gravity = Gravity.BOTTOM | Gravity.START;
            addView(adBadge, badgeParams);
        }

        void bind(Object video) {
            boolean ad = Reflect.boolValue(Reflect.call(video, "isAd"), false);
            adBadge.setVisibility(ad ? VISIBLE : GONE);
            setContentDescription(describe(video, ad));
            cover.setImageDrawable(null);
            cover.setTag(null);
            List<String> urls = CoverUrls.of(video);
            if (urls.isEmpty()) {
                loadingUrl = null;
                return;
            }
            String url = urls.get(0);
            loadingUrl = url;
            cover.setTag(url);
            CoverLoader.load(url, bitmap -> {
                if (url.equals(cover.getTag())) cover.setImageBitmap(bitmap);
            });
        }

        /** What TalkBack says for this tile: the caption and creator when there are any. */
        private static String describe(Object video, boolean ad) {
            String caption = Reflect.string(Reflect.field(video, "desc"));
            String creator = Reflect.string(Reflect.field(Reflect.field(video, "author"), "nickname"));
            StringBuilder label = new StringBuilder(ad ? "Sponsored video" : "Video");
            if (creator != null && !creator.isEmpty()) label.append(", by ").append(creator);
            if (caption != null && !caption.isEmpty()) label.append(": ").append(caption);
            return label.toString();
        }
    }

    /** The addresses of the still a grid tile should show, best mirror first; empty if none. */
    private static final class CoverUrls {
        private CoverUrls() {
        }

        @SuppressWarnings("unchecked")
        static List<String> of(Object aweme) {
            Object video = Reflect.field(aweme, "_video");
            if (video == null) return new ArrayList<>();
            for (String field : new String[]{"cover", "originCoverValue", "lowResCover"}) {
                Object urlModel = Reflect.field(video, field);
                Object rawUrls = Reflect.field(urlModel, "urlList");
                if (rawUrls instanceof List && !((List<?>) rawUrls).isEmpty()) {
                    List<String> urls = new ArrayList<>();
                    for (Object url : (List<?>) rawUrls) if (url instanceof String) urls.add((String) url);
                    if (!urls.isEmpty()) return urls;
                }
            }
            return new ArrayList<>();
        }
    }

    /** A tiny disk-free image loader: one thread pool, one memory cache, newest request wins. */
    private static final class CoverLoader {
        private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
        private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(
                (int) (Runtime.getRuntime().maxMemory() / 8)) {
            @Override protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
        private static final android.os.Handler MAIN = new android.os.Handler(android.os.Looper.getMainLooper());

        private CoverLoader() {
        }

        interface Callback {
            void onLoaded(Bitmap bitmap);
        }

        static void load(String url, Callback callback) {
            Bitmap cached = CACHE.get(url);
            if (cached != null) {
                callback.onLoaded(cached);
                return;
            }
            POOL.execute(() -> {
                Bitmap bitmap = fetch(url);
                if (bitmap != null) {
                    CACHE.put(url, bitmap);
                    MAIN.post(() -> callback.onLoaded(bitmap));
                }
            });
        }

        private static Bitmap fetch(String url) {
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setConnectTimeout(8000);
                connection.setReadTimeout(8000);
                try (InputStream in = connection.getInputStream()) {
                    return BitmapFactory.decodeStream(in);
                }
            } catch (Exception ignored) {
                return null;
            } finally {
                if (connection != null) connection.disconnect();
            }
        }
    }
}
