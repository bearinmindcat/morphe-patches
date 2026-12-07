package io.github.tro123n.blitzer;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * Blitzer.de warns in the background, in one of two ways:
 *
 *  - the screen-off guard (Pocket, [guard]): from the moment Maps is on the screen, so that switching the screen off
 *    changes nothing -- GPS, the downloads around you and the warnings go on, the phone stays awake while you drive,
 *    and cameras and police checks ahead vibrate in the guard's pattern. Standing still 10 minutes GPS slows down,
 *    after 3 hours the guard pauses; leaving Maps with the screen on ends it;
 *  - "keep warning in the background" (the setting): after leaving Maps, until 20 minutes without moving.
 *
 * Navigation keeps Maps running by itself; this is the rest. Stopped from its notification, too.
 */
public final class BlitzerService extends Service {
    private static final String STOP = "io.github.tro123n.blitzer.STOP";
    private static final String EXTRA_GUARD = "guard";
    private static final int NOTIFY_ID = 0x5B18, NOTIFY_PAUSED = 0x5B19;
    static volatile boolean running;
    /** Running as the screen-off guard (else as the background warnings). */
    static volatile boolean guard;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock awake;
    private long startedAt;
    private BroadcastReceiver screen;

    private final Runnable idle = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try {
                tick();
            } catch (Throwable t) {
                BlitzerDe.log("background: " + t);
            }
            if (running) handler.postDelayed(this, 60_000L);
        }
    };

    /** Once a minute: still moving? The notification's line; GPS slower, or a pause, after long standing. */
    private void tick() {
        // Crawling in a jam counts as moving (150 m on, however slowly).
        long still = SystemClock.elapsedRealtime() - Math.max(Math.max(BlitzerWarn.movedAt(), BlitzerWarn.gotOnAt()), startedAt);
        if (!guard) {
            if (still > 20 * 60_000L) {
                BlitzerDe.log("background: 20 minutes without moving, stopping");
                stopSelf();
                return;
            }
            if (Drive.on()) show();   // the drive mode's line, a minute old at most
            return;
        }
        if (still > Pocket.PAUSE_AFTER_MS && Gps.resumedCount() == 0) {
            BlitzerDe.log("guard: 3 hours without moving, pausing");
            notifyPaused();
            stopSelf();
            return;
        }
        boolean slow = still > Pocket.SLOW_AFTER_MS;
        Gps.slow(slow);
        keepAwake(!slow);
        show();
    }

    /** From the lifecycle and the settings: running as the guard ([guard]) or as the background warnings. */
    static void start(Context c, boolean guard) {
        if (running && BlitzerService.guard == guard) return;
        // Without location access the location service cannot go to the foreground -- and a service started for the
        // foreground that never gets there takes Maps down with it. Not started at all then.
        if (c.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            BlitzerDe.log("background: not started, no location access");
            return;
        }
        try {
            c.startForegroundService(new Intent(c, BlitzerService.class).putExtra(EXTRA_GUARD, guard));
        } catch (Throwable t) {
            BlitzerDe.log("background: not started, " + t);
        }
    }

    static void stop(Context c) {
        if (!running) return;
        try {
            c.stopService(new Intent(c, BlitzerService.class));
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        self = new java.lang.ref.WeakReference<>(this);
        // The screen going off while Maps is being left: the guard stays (the phone went into a pocket).
        screen = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (Intent.ACTION_SCREEN_OFF.equals(i.getAction())) Pocket.screenOff();
            }
        };
        try {
            registerReceiver(screen, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        } catch (Throwable t) {
            screen = null;
            BlitzerDe.log("guard: no screen receiver, " + t);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            BlitzerDe.log("background: stopped from its notification");
            // "Beenden" means it: the drive mode, which brought the background warnings back at each leaving of Maps, ends too.
            try {
                if (Drive.on()) Drive.stop(null, "notification");
            } catch (Throwable ignored) {
            }
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null && intent.hasExtra(EXTRA_GUARD)) guard = intent.getBooleanExtra(EXTRA_GUARD, false);
        if (!running) startedAt = SystemClock.elapsedRealtime();
        try {
            BlitzerVoice.channels(this);
            // The type is Android 10's; before it the two-argument call (the other one does not exist there: the
            // service would stop at once and Android end Maps for not having started it in the foreground).
            if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(NOTIFY_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(NOTIFY_ID, notification());
        } catch (Throwable t) {
            BlitzerDe.log("background: " + t);
            stopSelf();
            return START_NOT_STICKY;
        }
        boolean was = running;
        running = true;
        BlitzerDe.log(guard ? "guard: on" : "background: on");
        if (!was) Gps.relisten();
        Gps.slow(false);
        keepAwake(guard);
        handler.removeCallbacks(idle);
        handler.postDelayed(idle, 60_000L);
        return START_NOT_STICKY;
    }

    private Notification notification() {
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, BlitzerService.class).setAction(STOP),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, BlitzerVoice.CHANNEL_BACKGROUND)
                .setSmallIcon(android.R.drawable.ic_dialog_alert)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(BlitzerVoice.openMaps(this))
                .addAction(new Notification.Action.Builder(null, BlitzerDe.t("Beenden", "Stop"), stop).build());
        if (guard) {
            String line = Pocket.statusLine();
            b.setContentTitle(BlitzerDe.t("Blitzer-Wächter aktiv", "Camera guard on"))
                    .setContentText(line)
                    .setStyle(new Notification.BigTextStyle().bigText(BlitzerDe.t(
                            "Vibriert bei Blitzern und Polizeikontrollen vor dir – auch mit ausgeschaltetem Bildschirm.\n",
                            "Vibrates for cameras and police checks ahead -- with the screen off too.\n") + line));
        } else if (Drive.on()) {
            // The drive mode goes on behind another app: said so, with where it stands.
            b.setContentTitle("🚗 " + BlitzerDe.t("Fahrmodus – Blitzer.de warnt im Hintergrund", "Drive mode – Blitzer.de warns in the background"))
                    .setContentText(Drive.stateText() + muted());
        } else {
            b.setContentTitle(BlitzerDe.t("Blitzer.de warnt im Hintergrund", "Blitzer.de warns in the background"))
                    .setContentText(BlitzerDe.t("Tippen öffnet Maps", "Tap to open Maps") + muted());
        }
        return b.build();
    }

    private static volatile java.lang.ref.WeakReference<BlitzerService> self = new java.lang.ref.WeakReference<>(null);

    /** Running: its notification written again now (muted or not, say). Main thread. */
    static void refreshNotification(Context c) {
        BlitzerService s = self.get();
        if (s != null && running) s.show();
    }

    /** " · 🔇 stumm bis 14:05" while the warnings are muted for a while, else "". */
    private static String muted() {
        long until = BlitzerDe.MUTED_UNTIL;
        return until > System.currentTimeMillis() ? " · 🔇 " + BlitzerDe.t("stumm bis ", "muted until ") + BlitzerDe.clock(until) : "";
    }

    /** The notification again (its status line). */
    private void show() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIFY_ID, notification());
        } catch (Throwable ignored) {
        }
    }

    /** After 3 hours standing still: a note how to go on. */
    private void notifyPaused() {
        try {
            Notification n = new Notification.Builder(this, BlitzerVoice.CHANNEL_BACKGROUND)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(BlitzerDe.t("Blitzer-Wächter pausiert", "Camera guard paused"))
                    .setContentText(BlitzerDe.t("3 Stunden Stillstand – Maps öffnen, dann geht es weiter", "3 hours standing still -- open Maps to go on"))
                    .setContentIntent(BlitzerVoice.openMaps(this))
                    .setAutoCancel(true)
                    .build();
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIFY_PAUSED, n);
        } catch (Throwable ignored) {
        }
    }

    /** The phone kept awake while the guard is on and you move (timers and downloads go on with the screen off). */
    private void keepAwake(boolean on) {
        try {
            if (on) {
                if (awake == null) {
                    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                    if (pm == null) return;
                    awake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Blitzer:guard");
                    awake.setReferenceCounted(false);
                }
                // Renewed every minute while it is wanted: it can never stay on by mistake for long.
                awake.acquire(15 * 60_000L);
            } else if (awake != null && awake.isHeld()) {
                awake.release();
            }
        } catch (Throwable t) {
            BlitzerDe.log("guard: awake " + t);
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Maps swiped away: the guard ends with it, and the drive mode (you closed Maps: you are done).
        BlitzerDe.log("background: Maps closed, stopping");
        try {
            if (Drive.on()) Drive.stop(null, "Maps closed");
        } catch (Throwable ignored) {
        }
        stopSelf();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        running = false;
        guard = false;
        handler.removeCallbacks(idle);
        keepAwake(false);
        Gps.slow(false);
        if (screen != null) {
            try {
                unregisterReceiver(screen);
            } catch (Throwable ignored) {
            }
            screen = null;
        }
        Gps.relisten();
        BlitzerDe.log("background: off");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
