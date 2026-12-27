package org.ungoogled.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.InstallSourceInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.browse.MediaBrowser;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Media playing elsewhere (issue #78). Navigation's media controls take an app's session from its media browser,
 * which missed two kinds of app: those whose browser refuses Maps ("No root for client": Pocket Casts, TIDAL,
 * YouTube Music), left out of Default media app altogether, and those whose browser hands out a session other than
 * the one playing (Jellyfin's Android Auto library has its own player), which showed the library's suggestions
 * instead of the song. Android's list of active media sessions answers both; only an app with notification access
 * may read it ({@link MediaListener}), so without it everything stays as it was.
 */
public final class PlayingMedia {
    private static final String COMPAT_TOKEN = "android.support.v4.media.session.MediaSessionCompat$Token";
    /** The session Maps was last handed for each app: its browser's, the one followed, or a stand-in. */
    private static final Map<String, MediaSession.Token> CHOSEN = new ConcurrentHashMap<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Navigation's media panel while it is connected, and the app it shows. */
    private static WeakReference<Object> panel = new WeakReference<>(null);
    private static String panelPackage;
    private static long restarted;
    /** The browsers {@link #adopt} put a session in. */
    private static final Map<Object, Boolean> ADOPTED = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());
    /** Maps' stand-ins for apps that refuse Maps and have nothing playing ({@link #standIn}). */
    private static final Map<String, MediaSession> STAND_INS = new HashMap<>();
    private static MediaSessionManager.OnActiveSessionsChangedListener watching;
    private static final Map<MediaSession.Token, MediaController.Callback> WATCHED = new HashMap<>();

    private PlayingMedia() {}

    /** Rewritten by the patch: the panel's connect and disconnect methods. */
    static String connectMethod() { return ""; }
    static String disconnectMethod() { return ""; }
    /** Rewritten by the patch: the panel's loading flag, its connection, and the connection's browser (field names). */
    static String loadingFields() { return ""; }
    private static Field[] loading;

    /** Whether Maps may read the active sessions: its listener has notification access. */
    public static boolean allowed(Context c) {
        try {
            return c.getSystemService(NotificationManager.class)
                    .isNotificationListenerAccessGranted(new ComponentName(c, MediaListener.class));
        } catch (Throwable t) {
            return false;
        }
    }

    private static final String KEY_ASKED = "media_access_asked";
    private static final String ASK = "Allow notification access so the media panel can show what any app is playing";
    private static final String GREYED = "If it's greyed out: tap it once, then App info ⋮ > Allow restricted settings";
    private static boolean asking;

    /**
     * Navigation's media panel opening (with its button's Context) or the Default media app list (with its dialog):
     * once, while notification access is missing, ask for it. Android has no runtime prompt for it, only its own
     * settings page; "Not now" never asks again, Customization's row still leads there. A root mount install has no
     * listener to give it to, so it is never asked there.
     */
    public static void askAccess(Object from) {
        try {
            Dialog over = from instanceof Dialog ? (Dialog) from : null;
            Activity a = activityOf(over != null ? over.getContext() : (Context) from);
            if (a == null || asking || allowed(a) || !Screens.declared(a, MediaListener.class)) return;
            SharedPreferences prefs = a.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
            if (prefs.getBoolean(KEY_ASKED, false)) return;
            asking = true;
            MAIN.postDelayed(() -> ask(a, over, 0), 300);
        } catch (Throwable t) {
            asking = false;
            android.util.Log.w("UA", "media access", t);
        }
    }

    /** Over Maps' own dialog, once that shows (it is shown right after it is made). */
    private static void ask(Activity a, Dialog over, int tries) {
        if (a.isFinishing() || a.isDestroyed() || (over != null && !over.isShowing() && tries >= 10)) {
            asking = false;
            return;
        }
        if (over != null && !over.isShowing()) {
            MAIN.postDelayed(() -> ask(a, over, tries + 1), 200);
            return;
        }
        if (!choose(a, 0, NONE)) asking = false;
        android.util.Log.i("UA", "media: asked for notification access");
    }

    /** Customization's row: Android's page, or first what to do there while restricted settings may stand in the way. */
    static void requestAccess(Activity a, int theme) {
        if (!allowed(a) && restricted(a)) choose(a, theme, NONE);
        else openAccess(a);
    }

    /** Where {@link #choose} sent the user last: nowhere yet, the notification access page, App info. */
    private static final int NONE = 0, ACCESS = 1, APP_INFO = 2;

    /**
     * The question, and on the way back from Android's settings what is left. A sideloaded app's notification access
     * is greyed out (Android 13+ restricted settings) until it is tapped once and App info's menu allows it; back
     * from the access page that is App info next, back from App info the access page again.
     */
    private static boolean choose(Activity a, int theme, int back) {
        try {
            if (a.isFinishing() || a.isDestroyed()) return false;
            boolean restricted = restricted(a);
            String message = !restricted || back == APP_INFO ? ASK : back == ACCESS ? GREYED : ASK + "\n\n" + GREYED;
            SharedPreferences prefs = a.getSharedPreferences(Shapes.PREFS, Context.MODE_PRIVATE);
            android.content.DialogInterface.OnClickListener access = (x, w) -> {
                prefs.edit().putBoolean(KEY_ASKED, true).apply();
                if (restricted) away(a, theme, ACCESS);
                openAccess(a);
            };
            android.content.DialogInterface.OnClickListener appInfo = (x, w) -> {
                prefs.edit().putBoolean(KEY_ASKED, true).apply();
                away(a, theme, APP_INFO);
                openAppInfo(a);
            };
            AlertDialog.Builder b = theme == 0 ? new AlertDialog.Builder(a) : new AlertDialog.Builder(a, theme);
            b.setMessage(message)
                    .setNegativeButton("Not now", (x, w) -> prefs.edit().putBoolean(KEY_ASKED, true).apply())
                    .setOnCancelListener(x -> prefs.edit().putBoolean(KEY_ASKED, true).apply())
                    .setOnDismissListener(x -> asking = false);
            if (restricted && back == ACCESS) b.setPositiveButton("App info", appInfo).setNeutralButton("Allow", access);
            else if (restricted && back == NONE) b.setPositiveButton("Allow", access).setNeutralButton("App info", appInfo);
            else b.setPositiveButton("Allow", access);
            AlertDialog d = b.create();
            d.setCanceledOnTouchOutside(false);
            d.show();
            return true;
        } catch (Throwable t) {
            android.util.Log.w("UA", "media access", t);
            return false;
        }
    }

    /** Sent to Android's settings from {@link #choose}: when the screen shows again without access, the next step. */
    private static void away(Activity a, int theme, int to) {
        a.registerActivityLifecycleCallbacks(new android.app.Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityResumed(Activity x) {
                a.unregisterActivityLifecycleCallbacks(this);
                MAIN.postDelayed(() -> {
                    if (allowed(a)) return;
                    android.util.Log.i("UA", "media: back without notification access");
                    choose(a, theme, to);
                }, 400);
            }
            @Override public void onActivityCreated(Activity x, android.os.Bundle s) {}
            @Override public void onActivityStarted(Activity x) {}
            @Override public void onActivityPaused(Activity x) {}
            @Override public void onActivityStopped(Activity x) {}
            @Override public void onActivitySaveInstanceState(Activity x, android.os.Bundle s) {}
            @Override public void onActivityDestroyed(Activity x) {}
        });
    }

    private static String lastRestricted;

    /**
     * Whether Android 13+ "restricted settings" may grey out this app's notification access. Settings decides by the
     * app-op access_restricted_settings, which an app may not read (SecurityException without GET_APP_OPS_STATS), so
     * this goes by what guards it: an install the package installer marked as from a file or a download (the op is
     * set at install up to Android 15, decided from that source when asked with enhanced confirmation), and, once a
     * device names trusted installers, an installer that is neither one of them nor preinstalled. It still says yes
     * after the user allowed restricted settings, which is why the hint reads "if it's greyed out".
     */
    static boolean restricted(Context c) {
        if (Build.VERSION.SDK_INT < 33) return false;
        String why;
        boolean r;
        try {
            InstallSourceInfo source = c.getPackageManager().getInstallSourceInfo(c.getPackageName());
            why = "source " + source.getPackageSource() + ", installer " + source.getInstallingPackageName();
            r = restricted(c, source);
        } catch (Throwable t) {
            why = String.valueOf(t);
            r = false;
        }
        String seen = why + " -> " + r;
        if (!seen.equals(lastRestricted)) {
            lastRestricted = seen;
            android.util.Log.i("UA", "media: restricted settings " + seen);
        }
        return r;
    }

    private static boolean restricted(Context c, InstallSourceInfo source) throws PackageManager.NameNotFoundException {
        if ((c.getApplicationInfo().flags & ApplicationInfo.FLAG_SYSTEM) != 0) return false;
        int from = source.getPackageSource();
        if (from == PackageInstaller.PACKAGE_SOURCE_LOCAL_FILE || from == PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE) return true;
        if (Build.VERSION.SDK_INT < 35) return false;
        Map<String, List<String>> named = trustedInstallers();
        if (named.isEmpty()) return false;
        String installer = source.getInstallingPackageName();
        if (installer == null) return true;
        PackageManager pm = c.getPackageManager();
        if ((pm.getApplicationInfo(installer, 0).flags & ApplicationInfo.FLAG_SYSTEM) != 0) return false;
        for (String digest : named.getOrDefault(installer, java.util.Collections.emptyList())) {
            if (pm.hasSigningCertificate(installer, hex(digest), PackageManager.CERT_INPUT_SHA256)) return false;
        }
        return true;
    }

    /** The device's enhanced-confirmation-trusted-installer entries (package -> SHA-256 cert digests), from its sysconfig. */
    private static Map<String, List<String>> trusted;

    private static synchronized Map<String, List<String>> trustedInstallers() {
        if (trusted != null) return trusted;
        Map<String, List<String>> found = new HashMap<>();
        for (String part : new String[] {"/system", "/system_ext", "/product", "/vendor", "/odm", "/oem"}) {
            for (String dir : new String[] {"/etc/sysconfig", "/etc/permissions"}) {
                java.io.File[] files = new java.io.File(part + dir).listFiles((d, n) -> n.endsWith(".xml"));
                if (files == null) continue;
                for (java.io.File f : files) {
                    try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                        org.xmlpull.v1.XmlPullParser x = android.util.Xml.newPullParser();
                        x.setInput(in, null);
                        for (int e = x.next(); e != org.xmlpull.v1.XmlPullParser.END_DOCUMENT; e = x.next()) {
                            if (e != org.xmlpull.v1.XmlPullParser.START_TAG || !"enhanced-confirmation-trusted-installer".equals(x.getName())) continue;
                            String pkg = x.getAttributeValue(null, "package");
                            String digest = x.getAttributeValue(null, "sha256-cert-digest");
                            if (pkg != null && digest != null) found.computeIfAbsent(pkg, k -> new java.util.ArrayList<>()).add(digest);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        trusted = found;
        return found;
    }

    private static byte[] hex(String digest) {
        String s = digest.replace(":", "");
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }

    /** Android's notification access page for Maps' listener, else the page listing every app's. */
    static void openAccess(Context c) {
        ComponentName listener = new ComponentName(c, MediaListener.class);
        int flags = c instanceof Activity ? 0 : Intent.FLAG_ACTIVITY_NEW_TASK;
        try {
            c.startActivity(new Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
                    .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", listener.flattenToString())
                    .addFlags(flags));
        } catch (Throwable t) {
            try {
                c.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS").addFlags(flags));
            } catch (Throwable ignored) {
            }
        }
    }

    /** App info, whose menu has "Allow restricted settings". */
    private static void openAppInfo(Context c) {
        try {
            c.startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.fromParts("package", c.getPackageName(), null)));
        } catch (Throwable ignored) {
        }
    }

    private static Activity activityOf(Context c) {
        while (c instanceof ContextWrapper) {
            if (c instanceof Activity) return (Activity) c;
            c = ((ContextWrapper) c).getBaseContext();
        }
        return null;
    }

    /** Called when Maps has an app's session from its media browser: the app's playing session, when that is another. */
    public static Object follow(Object compat) {
        try {
            Context c = Shapes.appContext();
            Object own = frameworkToken(compat);
            if (c == null || !(own instanceof MediaSession.Token)) return compat;
            MediaController browsed = new MediaController(c, (MediaSession.Token) own);
            String pkg = browsed.getPackageName();
            CHOSEN.put(pkg, (MediaSession.Token) own);
            if (playing(browsed)) return compat;
            MediaController now = sessionOf(c, pkg, false);
            if (now == null || now.getSessionToken().equals(own)) return compat;
            android.util.Log.i("UA", "media: following " + pkg + "'s playing session");
            CHOSEN.put(pkg, now.getSessionToken());
            return compatToken(compat.getClass(), now.getSessionToken());
        } catch (Throwable t) {
            return compat;
        }
    }

    /**
     * Called when an app's media browser refuses Maps, with Maps' connection to it (which keeps the service it found
     * and the browser): true when the app's open session was put in as the browser's, so Maps goes on as though it
     * had connected. A browser that never connected does not name its service, hence the service from the connection.
     */
    public static boolean adopt(Object connection) {
        try {
            Context c = Shapes.appContext();
            Object impl = holderOf(connection, MediaBrowser.class);
            String pkg = servicePackage(connection);
            if (c == null || impl == null || pkg == null) return false;
            MediaController open = sessionOf(c, pkg, true);
            // Nothing open yet (issue #78: Pocket Casts and TIDAL were offered only while playing), or a session with
            // nothing in it (YouTube Music before it plays): a stand-in of Maps' own that shows the app with a play
            // button, so the panel neither spins nor ends in "Could not load content"; play wakes the app, and the
            // panel moves to the app's session once that plays.
            if (open != null && !playing(open) && (open.getMetadata() == null || open.getPlaybackState() == null)) open = null;
            MediaSession.Token chosen = open != null ? open.getSessionToken() : standIn(c, pkg);
            if (chosen == null) return false;
            Field token = fieldOf(impl.getClass(), Class.forName(COMPAT_TOKEN, false, impl.getClass().getClassLoader()));
            token.set(impl, compatToken(token.getType(), chosen));
            ADOPTED.put(impl, Boolean.TRUE);
            CHOSEN.put(pkg, chosen);
            android.util.Log.i("UA", "media: " + pkg + " refused Maps, using " + (open != null ? "its open session" : "a stand-in until it plays"));
            return true;
        } catch (Throwable t) {
            android.util.Log.w("UA", "media session", t);
            return false;
        }
    }

    /**
     * Maps' own session standing in for an app that refuses Maps and has nothing playing: the app's name and icon with
     * a play button. Inactive, so Android never sends it media buttons; only the panel controls it.
     */
    private static synchronized MediaSession.Token standIn(Context c, String pkg) {
        if (!allowed(c)) return null;
        MediaSession s = STAND_INS.get(pkg);
        if (s == null) {
            s = new MediaSession(c, "UA " + pkg);
            final MediaSession session = s;
            s.setCallback(new MediaSession.Callback() {
                @Override
                public void onPlay() {
                    wake(c, pkg, session);
                }

                @Override
                public void onPlayFromMediaId(String id, android.os.Bundle extras) {
                    wake(c, pkg, session);
                }
            }, MAIN);
            MediaMetadata.Builder meta = new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, label(c, pkg));
            android.graphics.Bitmap icon = icon(c, pkg);
            if (icon != null) meta.putBitmap(MediaMetadata.METADATA_KEY_ART, icon);
            s.setMetadata(meta.build());
            stopped(s);
            STAND_INS.put(pkg, s);
        }
        return s.getSessionToken();
    }

    private static void stopped(MediaSession s) {
        s.setPlaybackState(new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)
                .setState(PlaybackState.STATE_PAUSED, 0, 0f).build());
    }

    /**
     * Play on a stand-in: the app plays as from a headset's play button. An app with a session open is told to play
     * through it (Android lets it start playing for a controller in front); otherwise its media browser is kept bound
     * meanwhile -- an app bound by the app in front may start playing -- and its play button pressed. Once it plays,
     * the panel moves to its session ({@link #check}).
     */
    private static void wake(Context c, String pkg, MediaSession standIn) {
        try {
            standIn.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE)
                    .setState(PlaybackState.STATE_CONNECTING, 0, 0f).build());
            MAIN.postDelayed(() -> stopped(standIn), 15000);
            // Its session's callbacks can come late on a busy phone: look for it playing a few times meanwhile.
            for (long after : new long[] {1500, 4000, 8000, 12000}) MAIN.postDelayed(PlayingMedia::check, after);
            for (MediaController s : sessions(c)) {
                if (!pkg.equals(s.getPackageName())) continue;
                android.util.Log.i("UA", "media: play on " + pkg + "'s open session");
                s.getTransportControls().play();
                return;
            }
            Intent browser = new Intent("android.media.browse.MediaBrowserService").setPackage(pkg);
            List<android.content.pm.ResolveInfo> services = c.getPackageManager().queryIntentServices(browser, 0);
            if (!services.isEmpty()) {
                android.content.pm.ServiceInfo si = services.get(0).serviceInfo;
                android.content.ServiceConnection bound = new android.content.ServiceConnection() {
                    @Override public void onServiceConnected(ComponentName n, android.os.IBinder b) {}
                    @Override public void onServiceDisconnected(ComponentName n) {}
                };
                if (c.bindService(browser.setComponent(new ComponentName(si.packageName, si.name)), bound, Context.BIND_AUTO_CREATE)) {
                    MAIN.postDelayed(() -> {
                        try {
                            c.unbindService(bound);
                        } catch (Throwable ignored) {
                        }
                    }, 20000);
                }
            }
            List<android.content.pm.ResolveInfo> buttons = c.getPackageManager()
                    .queryBroadcastReceivers(new Intent(Intent.ACTION_MEDIA_BUTTON).setPackage(pkg), 0);
            android.util.Log.i("UA", "media: waking " + pkg + " (" + buttons.size() + " media button receivers)");
            for (android.content.pm.ResolveInfo r : buttons) {
                ComponentName to = new ComponentName(r.activityInfo.packageName, r.activityInfo.name);
                long at = android.os.SystemClock.uptimeMillis();
                for (int action : new int[] {android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP}) {
                    c.sendBroadcast(new Intent(Intent.ACTION_MEDIA_BUTTON).setComponent(to).putExtra(Intent.EXTRA_KEY_EVENT,
                            new android.view.KeyEvent(at, at, action, android.view.KeyEvent.KEYCODE_MEDIA_PLAY, 0)));
                }
                break;
            }
        } catch (Throwable t) {
            android.util.Log.w("UA", "media wake", t);
        }
    }

    private static String label(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return String.valueOf(pm.getApplicationInfo(pkg, 0).loadLabel(pm));
        } catch (Throwable t) {
            return pkg;
        }
    }

    private static android.graphics.Bitmap icon(Context c, String pkg) {
        try {
            android.graphics.drawable.Drawable d = c.getPackageManager().getApplicationIcon(pkg);
            int side = Math.round(96 * c.getResources().getDisplayMetrics().density);
            android.graphics.Bitmap b = android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, side, side);
            d.draw(new android.graphics.Canvas(b));
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The package the panel currently shows (issue #330): set whenever it connects, stand-in included. */
    public static String currentPackage() {
        return panelPackage;
    }

    /**
     * Reconnects the panel right now (issue #330), the same disconnect+connect a followed app playing elsewhere
     * already triggers (see {@link #check()}). Only reconnects to whatever app its connection object already
     * targets -- see {@link #switchTo} for actually changing the app.
     */
    public static void reconnectNow() {
        try {
            Object p = panel.get();
            if (p == null) return;
            invoke(p, disconnectMethod());
            invoke(p, connectMethod());
        } catch (Throwable t) {
            android.util.Log.w("UA", "media swipe reconnect", t);
        }
    }

    /**
     * Switches the panel to a specific app right now (issue #330). The panel's connection object is built once for
     * one {@link android.content.pm.ResolveInfo} and keeps it for its whole life -- {@link #servicePackage} reads
     * that ResolveInfo, and nothing on the connection ever changes it -- so {@link #reconnectNow}'s disconnect
     * then connect only re-binds to the SAME app. Switching means building a fresh connection object for the new
     * app's ResolveInfo (its constructor is {@code (Context, <its other dependency>, ResolveInfo)}, reusing the
     * other dependency from the live connection) and swapping it into the panel's connection field -- the same
     * object replacement Maps' own code does when the panel first connects -- before connecting it.
     */
    public static boolean switchTo(Context c, String targetPackage) {
        try {
            Object p = panel.get();
            if (p == null) return false;
            String[] names = loadingFields().split(",");
            Field connectionField = declared(p.getClass(), names[1], null);
            Object oldConnection = connectionField.get(p);
            if (oldConnection == null) return false;
            Class<?> connType = oldConnection.getClass();
            Constructor<?> ctor = null;
            for (Constructor<?> k : connType.getDeclaredConstructors()) {
                Class<?>[] params = k.getParameterTypes();
                if (params.length == 3 && params[0] == Context.class && params[2] == android.content.pm.ResolveInfo.class) {
                    ctor = k;
                    break;
                }
            }
            if (ctor == null) return false;
            android.content.Intent browser = new android.content.Intent("android.media.browse.MediaBrowserService").setPackage(targetPackage);
            android.content.pm.ResolveInfo resolveInfo = c.getPackageManager().resolveService(browser, 0);
            if (resolveInfo == null || resolveInfo.serviceInfo == null) return false;
            // R8 collapses the connection class's instance fields to plain Object (confirmed via baksmali: e.g.
            // `.field public final d:Ljava/lang/Object;` holding the ctor's interface-typed argument), so matching by
            // DECLARED field type (fieldOf) never finds them -- that was issue #330's silent failure. Match by the
            // field's live VALUE instead (instanceof the parameter's real type).
            Field ctxField = fieldOfValue(oldConnection, ctor.getParameterTypes()[0]);
            Object ctxValue = ctxField != null ? ctxField.get(oldConnection) : c.getApplicationContext();
            Field extraField = fieldOfValue(oldConnection, ctor.getParameterTypes()[1]);
            if (extraField == null) return false;
            Object extraValue = extraField.get(oldConnection);
            ctor.setAccessible(true);
            Object newConnection = ctor.newInstance(ctxValue, extraValue, resolveInfo);
            invoke(p, disconnectMethod());
            connectionField.set(p, newConnection);
            invoke(p, connectMethod());
            android.util.Log.i("UA", "media swipe: panel connection switched to " + targetPackage);
            return true;
        } catch (Throwable t) {
            android.util.Log.w("UA", "media swipe switch", t);
            return false;
        }
    }

    /**
     * Navigation's media panel connects to its app (called with the panel and its connection). While it stays
     * connected, the panel follows the app's sessions: when the one it controls is not playing and another of the
     * app's is (Jellyfin's player starting after navigation did, Pocket Casts starting from the stand-in), it
     * reconnects, which hands it the playing one.
     */
    public static void panel(Object panel, Object connection) {
        try {
            Context c = Shapes.appContext();
            String pkg = servicePackage(connection);
            if (c == null || pkg == null || !allowed(c)) return;
            PlayingMedia.panel = new WeakReference<>(panel);
            panelPackage = pkg;
            MAIN.removeCallbacks(UNBIND);
            MediaListener.want(c, true);
            watch(c);
        } catch (Throwable t) {
            android.util.Log.w("UA", "media panel", t);
        }
    }

    /** The panel disconnected. */
    public static void panelGone(Object panel) {
        if (PlayingMedia.panel.get() == panel) PlayingMedia.panel = new WeakReference<>(null);
        // Not at once: the panel disconnects to reconnect, too.
        MAIN.removeCallbacks(UNBIND);
        MAIN.postDelayed(UNBIND, 30000);
    }

    private static final Runnable UNBIND = () -> {
        Context c = Shapes.appContext();
        if (panel.get() == null && c != null) MediaListener.want(c, false);
    };

    /** The media notifications changed (the listener is bound while the panel is up). */
    static void notificationsChanged() {
        MAIN.post(() -> {
            Context c = Shapes.appContext();
            if (c == null || watching == null) return;
            try {
                sessionsChanged(c.getSystemService(MediaSessionManager.class).getActiveSessions(new ComponentName(c, MediaListener.class)));
            } catch (Throwable t) {
                android.util.Log.w("UA", "media follow", t);
            }
        });
    }

    /**
     * The sessions an app may be playing in: the active ones, and those its media notifications name -- an app can
     * play in a session it never makes active (Jellyfin's web player, issue #78), which only its notification shows.
     */
    private static List<MediaController> sessions(Context c, List<MediaController> active) {
        List<MediaController> out = new java.util.ArrayList<>();
        java.util.Set<MediaSession.Token> seen = new java.util.HashSet<>();
        if (active != null) for (MediaController s : active) if (seen.add(s.getSessionToken())) out.add(s);
        for (MediaSession.Token t : MediaListener.notified(null)) {
            if (seen.add(t)) {
                try {
                    out.add(new MediaController(c, t));
                } catch (Throwable ignored) {
                }
            }
        }
        return out;
    }

    private static List<MediaController> sessions(Context c) {
        List<MediaController> active = null;
        try {
            active = c.getSystemService(MediaSessionManager.class).getActiveSessions(new ComponentName(c, MediaListener.class));
        } catch (Throwable ignored) {
        }
        return sessions(c, active);
    }

    private static synchronized void watch(Context c) {
        MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
        if (watching == null) {
            watching = PlayingMedia::sessionsChanged;
            m.addOnActiveSessionsChangedListener(watching, new ComponentName(c, MediaListener.class), MAIN);
        }
        sessionsChanged(m.getActiveSessions(new ComponentName(c, MediaListener.class)));
    }

    /** Watches every open session's playback, so a session starting to play is seen. */
    private static synchronized void sessionsChanged(List<MediaController> active) {
        Map<MediaSession.Token, MediaController> now = new HashMap<>();
        Context c = Shapes.appContext();
        List<MediaController> sessions = c == null ? active : sessions(c, active);
        if (sessions != null) for (MediaController s : sessions) now.put(s.getSessionToken(), s);
        WATCHED.keySet().removeIf(t -> !now.containsKey(t));
        for (Map.Entry<MediaSession.Token, MediaController> e : now.entrySet()) {
            if (WATCHED.containsKey(e.getKey())) continue;
            MediaController.Callback cb = new MediaController.Callback() {
                @Override
                public void onPlaybackStateChanged(PlaybackState state) {
                    later();
                }
            };
            e.getValue().registerCallback(cb, MAIN);
            WATCHED.put(e.getKey(), cb);
        }
        later();
    }

    private static final Runnable CHECK = PlayingMedia::check;

    private static void later() {
        MAIN.removeCallbacks(CHECK);
        MAIN.postDelayed(CHECK, 700);
    }

    /** Reconnects the panel when its app plays in a session other than the one the panel controls. */
    private static void check() {
        try {
            Object p = panel.get();
            String pkg = panelPackage;
            Context c = Shapes.appContext();
            if (p == null || pkg == null || c == null) return;
            MediaSession.Token current = CHOSEN.get(pkg);
            MediaController play = null;
            for (MediaController s : sessions(c)) {
                if (!pkg.equals(s.getPackageName()) || !playing(s)) continue;
                if (s.getSessionToken().equals(current)) return;
                if (play == null) play = s;
            }
            if (play == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - restarted < 3000) {
                MAIN.postDelayed(CHECK, 3000);
                return;
            }
            restarted = now;
            android.util.Log.i("UA", "media: " + pkg + " plays elsewhere, reconnecting the panel");
            invoke(p, disconnectMethod());
            invoke(p, connectMethod());
        } catch (Throwable t) {
            android.util.Log.w("UA", "media follow", t);
        }
    }

    private static void invoke(Object o, String name) throws ReflectiveOperationException {
        for (Class<?> k = o.getClass(); k != null; k = k.getSuperclass()) {
            try {
                Method m = k.getDeclaredMethod(name);
                m.setAccessible(true);
                m.invoke(o);
                return;
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(o.getClass().getName() + "." + name + "()");
    }

    /**
     * The panel's "loading" getter (issue #78): its flag, raised whenever it (re)connects and lowered only by a
     * browse answer -- but false for a panel whose session {@link #adopt} put in, which has nothing to load. Followed
     * to its playing session while folded, such an app's list showed loading tiles for good.
     */
    public static Boolean loading(Object panel) {
        boolean flag = true;
        try {
            if (loading == null) {
                String[] names = loadingFields().split(",");
                Field flagField = declared(panel.getClass(), names[0], boolean.class);
                Field connection = declared(panel.getClass(), names[1], null);
                Field browser = declared(connection.getType(), names[2], Object.class);
                loading = new Field[] {flagField, connection, browser};
            }
            flag = loading[0].getBoolean(panel);
            if (!flag) return Boolean.FALSE;
            Object connection = loading[1].get(panel);
            return connection != null && adopted(loading[2].get(connection)) ? Boolean.FALSE : Boolean.TRUE;
        } catch (Throwable t) {
            return flag;
        }
    }

    /** The instance field of that name (and type, when given): obfuscated classes may reuse a name across types. */
    private static Field declared(Class<?> c, String name, Class<?> type) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (!f.getName().equals(name) || java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                if (type != null ? f.getType() != type : f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                return f;
            }
        }
        throw new NoSuchFieldException(c.getName() + "." + name);
    }

    /** True for a browser whose session {@link #adopt} put in: nothing of it is loading, nor ever will be. */
    public static boolean adopted(Object browser) {
        try {
            Object impl = holderOf(browser, MediaBrowser.class);
            return impl != null && ADOPTED.containsKey(impl);
        } catch (Throwable t) {
            return false;
        }
    }

    /** False for a browser that never connected (a session put in by {@link #adopt}): it has nothing to browse. */
    public static boolean browsable(Object browser) {
        try {
            Object impl = holderOf(browser, MediaBrowser.class);
            if (impl == null) return true;
            return ((MediaBrowser) fieldOf(impl.getClass(), MediaBrowser.class).get(impl)).isConnected();
        } catch (Throwable t) {
            return true;
        }
    }

    /** The packages with a media session open; none without notification access. */
    static java.util.Set<String> sessionPackages(Context c) {
        java.util.Set<String> out = new java.util.HashSet<>();
        try {
            for (MediaController s : c.getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(c, MediaListener.class))) {
                out.add(s.getPackageName());
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * The apps whose media is in use, most recent first: playing, then paused. Android lists the active sessions most
     * recently active first. None without notification access.
     */
    static List<String> inUse(Context c) {
        List<String> playing = new java.util.ArrayList<>(), paused = new java.util.ArrayList<>();
        try {
            for (MediaController s : c.getSystemService(MediaSessionManager.class)
                    .getActiveSessions(new ComponentName(c, MediaListener.class))) {
                String p = s.getPackageName();
                if (playing(s)) { if (!playing.contains(p)) playing.add(p); }
                else if (s.getPlaybackState() != null && s.getPlaybackState().getState() == PlaybackState.STATE_PAUSED && !paused.contains(p)) paused.add(p);
            }
        } catch (Throwable ignored) {
        }
        paused.removeAll(playing);
        playing.addAll(paused);
        return playing;
    }

    /** The app's playing session, or with {@code any} the first it has open; null without notification access. */
    private static MediaController sessionOf(Context c, String pkg, boolean any) {
        if (!allowed(c)) return null;
        List<MediaController> all = sessions(c);
        MediaController first = null;
        for (MediaController s : all) {
            if (!pkg.equals(s.getPackageName())) continue;
            if (playing(s)) return s;
            if (first == null) first = s;
        }
        return any ? first : null;
    }

    private static boolean playing(MediaController s) {
        PlaybackState p = s.getPlaybackState();
        if (p == null) return false;
        switch (p.getState()) {
            case PlaybackState.STATE_PLAYING:
            case PlaybackState.STATE_BUFFERING:
            case PlaybackState.STATE_CONNECTING:
            case PlaybackState.STATE_FAST_FORWARDING:
            case PlaybackState.STATE_REWINDING:
            case PlaybackState.STATE_SKIPPING_TO_NEXT:
            case PlaybackState.STATE_SKIPPING_TO_PREVIOUS:
            case PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM:
                return true;
            default:
                return false;
        }
    }

    /** The compat token's framework token. */
    private static Object frameworkToken(Object compat) throws IllegalAccessException {
        if (compat == null) return null;
        for (Field f : compat.getClass().getDeclaredFields()) {
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            f.setAccessible(true);
            Object v = f.get(compat);
            if (v instanceof MediaSession.Token) return v;
        }
        return null;
    }

    /** A compat token around a framework token, with no extra binder: Maps then talks to the framework session. */
    private static Object compatToken(Class<?> type, MediaSession.Token token) throws ReflectiveOperationException {
        for (Constructor<?> k : type.getDeclaredConstructors()) {
            Class<?>[] p = k.getParameterTypes();
            if (p.length == 2 && p[0] == Object.class && !p[1].isPrimitive()) {
                k.setAccessible(true);
                return k.newInstance(token, null);
            }
        }
        throw new NoSuchMethodException(type.getName() + "(Object, binder)");
    }

    /** The package of the service a connection was made for: the ResolveInfo it keeps. */
    static String servicePackage(Object connection) throws IllegalAccessException {
        for (Object v : values(connection)) {
            if (v instanceof android.content.pm.ResolveInfo && ((android.content.pm.ResolveInfo) v).serviceInfo != null) {
                return ((android.content.pm.ResolveInfo) v).serviceInfo.packageName;
            }
        }
        return null;
    }

    /** The object, or one it holds (two deep), with a field of the given type. */
    static Object holderOf(Object o, Class<?> type) throws IllegalAccessException {
        if (o == null) return null;
        if (fieldOf(o.getClass(), type) != null) return o;
        for (Object v : values(o)) {
            if (fieldOf(v.getClass(), type) != null) return v;
        }
        for (Object v : values(o)) {
            if (v.getClass().getName().startsWith("android.") || v.getClass().getName().startsWith("java.")) continue;
            for (Object w : values(v)) {
                if (fieldOf(w.getClass(), type) != null) return w;
            }
        }
        return null;
    }

    /** The non-null object fields of an object. */
    static List<Object> values(Object o) throws IllegalAccessException {
        List<Object> out = new java.util.ArrayList<>();
        for (Class<?> k = o.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) continue;
                f.setAccessible(true);
                Object v = f.get(o);
                if (v != null) out.add(v);
            }
        }
        return out;
    }

    static Field fieldOf(Class<?> c, Class<?> type) {
        for (Class<?> k = c; k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (f.getType() == type && !java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    f.setAccessible(true);
                    return f;
                }
            }
        }
        return null;
    }

    /**
     * The instance field currently holding a value of that type ({@link #switchTo}): unlike {@link #fieldOf}, matches
     * by the field's live VALUE, not its declared type -- some R8-merged classes (e.g. the media connection, issue
     * #330) collapse every instance field to plain {@code Object}, so a declared-type match never finds them.
     */
    private static Field fieldOfValue(Object owner, Class<?> type) {
        for (Class<?> k = owner.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                f.setAccessible(true);
                try {
                    Object v = f.get(owner);
                    if (v != null && type.isInstance(v)) return f;
                } catch (Throwable ignored) {
                }
            }
        }
        return null;
    }
}
