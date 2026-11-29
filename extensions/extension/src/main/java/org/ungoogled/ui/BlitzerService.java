package org.ungoogled.ui;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

/**
 * Blitzer.de warns in the background: while Maps is not on the screen and not navigating (navigation keeps
 * Maps running by itself), this foreground service keeps the location coming, so the warnings -- chime,
 * voice, notification -- go on. Off unless switched on on the Blitzer.de page (it costs battery); it stops
 * when Maps comes back, from its notification, or after 20 minutes without moving.
 */
public final class BlitzerService extends Service {
    private static final String STOP = "org.ungoogled.ui.BlitzerService.STOP";
    private static final int NOTIFY_ID = 0x5B18;
    static volatile boolean running;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable idle = new Runnable() {
        @Override public void run() {
            if (!running) return;
            if (SystemClock.elapsedRealtime() - BlitzerWarn.movedAt() > 20 * 60_000L) {
                BlitzerDe.log("background: 20 minutes without moving, stopping");
                stopSelf();
                return;
            }
            handler.postDelayed(this, 60_000L);
        }
    };

    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, BlitzerService.class));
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
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            BlitzerVoice.channels(this);
            PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, BlitzerService.class).setAction(STOP),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            Notification n = new Notification.Builder(this, BlitzerVoice.CHANNEL_BACKGROUND)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(BlitzerDe.t("Blitzer.de warnt im Hintergrund", "Blitzer.de warns in the background"))
                    .setContentText(BlitzerDe.t("Tippen öffnet Maps", "Tap to open Maps"))
                    .setOngoing(true)
                    .setContentIntent(BlitzerVoice.openMaps(this))
                    .addAction(new Notification.Action.Builder(null, BlitzerDe.t("Beenden", "Stop"), stop).build())
                    .build();
            startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        } catch (Throwable t) {
            BlitzerDe.log("background: " + t);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        BlitzerDe.log("background: on");
        SpeedCameras.relisten();
        handler.removeCallbacks(idle);
        handler.postDelayed(idle, 60_000L);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        handler.removeCallbacks(idle);
        SpeedCameras.relisten();
        BlitzerDe.log("background: off");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
