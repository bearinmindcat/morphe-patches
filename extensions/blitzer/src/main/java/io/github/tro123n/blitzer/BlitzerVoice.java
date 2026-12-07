package io.github.tro123n.blitzer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * Blitzer.de's voice, vibration and notifications: Android's text-to-speech in German (or English), spoken as
 * navigation guidance so music ducks under it, and silent while Maps' navigation is muted; a short buzz; and a
 * heads-up notification for a warning while Maps is not on the screen.
 */
final class BlitzerVoice {
    private BlitzerVoice() {}

    static final String CHANNEL_WARN = "blitzer_de_warn", CHANNEL_BACKGROUND = "blitzer_de_background";
    private static final int NOTIFY_WARN = 0x5B17;

    private static TextToSpeech tts;
    private static boolean ready;
    private static String pending;
    private static volatile AudioFocusRequest focus;
    /** "No French voice" said once per start. */
    private static boolean frenchMissingTold;

    private static final AudioAttributes GUIDANCE = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();

    /** Main thread: says [text], replacing anything still being said. */
    /** [text] spoken after [delayMs] (the chime before it plays out first: they would talk over each other). */
    static void sayAfter(String text, long delayMs) {
        if (delayMs <= 0) {
            say(text);
            return;
        }
        BlitzerDe.MAIN.removeCallbacks(LATER);
        later = text;
        BlitzerDe.MAIN.postDelayed(LATER, delayMs);
    }

    private static volatile String later;
    private static final Runnable LATER = () -> {
        String t = later;
        later = null;
        // Muted meanwhile (the long press, the quick switch): not said after all.
        if (t != null && BlitzerDe.MUTED_UNTIL <= System.currentTimeMillis()) say(t);
    };

    /** Nothing more said: what is being said stops, what was to be said after the chime is dropped. Main thread. */
    static void quiet() {
        BlitzerDe.MAIN.removeCallbacks(LATER);
        later = null;
        pending = null;
        try {
            if (tts != null && ready) tts.stop();
        } catch (Throwable ignored) {
        }
        release();
    }

    static void say(String text) {
        if (Mute.muted()) return;
        Context c = App.context();
        if (c == null) return;
        try {
            if (tts == null) {
                pending = text;
                tts = new TextToSpeech(c.getApplicationContext(), status -> {
                    ready = status == TextToSpeech.SUCCESS;
                    if (!ready) {
                        BlitzerDe.log("voice: text-to-speech not available (" + status + ")");
                        // Tried again at the next warning (the engine may be updating, or installed meanwhile).
                        BlitzerDe.MAIN.post(() -> {
                            try {
                                if (tts != null) tts.shutdown();
                            } catch (Throwable ignored) {
                            }
                            tts = null;
                        });
                        return;
                    }
                    language();
                    tts.setAudioAttributes(GUIDANCE);
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override public void onStart(String id) {}
                        @Override public void onDone(String id) { release(); }
                        @Override public void onError(String id) { release(); }
                        // Cut off by the next one (QUEUE_FLUSH): its focus goes too, or music would stay low.
                        @Override public void onStop(String id, boolean interrupted) { release(); }
                    });
                    String p = pending;
                    pending = null;
                    if (p != null) speak(p);
                });
                return;
            }
            if (!ready) {
                pending = text;
                return;
            }
            language();
            speak(text);
        } catch (Throwable t) {
            BlitzerDe.log("voice: " + t);
        }
    }

    /** The voice's language: French with "Français" (German's voice when the phone has no French one), else German or English. */
    private static void language() {
        if (Fr.ON) {
            int r = tts.setLanguage(Locale.FRANCE);
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
                BlitzerDe.log("voice: no French voice installed");
                // As said above: the German voice then (whatever the engine had last could be any language).
                tts.setLanguage(Locale.GERMANY);
                if (!frenchMissingTold) {
                    frenchMissingTold = true;
                    Context c = App.context();
                    if (c != null) BlitzerDe.MAIN.post(() -> android.widget.Toast.makeText(c,
                            "Aucune voix française installée – Réglages Android › Synthèse vocale", android.widget.Toast.LENGTH_LONG).show());
                }
            }
            return;
        }
        tts.setLanguage(BlitzerDe.GERMAN ? Locale.GERMANY : Locale.UK);
    }

    private static void speak(String text) {
        Context c = App.context();
        if (c == null || tts == null) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            AudioFocusRequest old = focus;
            if (old != null) am.abandonAudioFocusRequest(old);   // one request at a time: the last one is let go
            focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(GUIDANCE).build();
            am.requestAudioFocus(focus);
        }
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, BlitzerDe.VOLUME_PERCENT[BlitzerDe.VOLUME] / 100f);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, "blitzer");
    }

    private static void release() {
        Context c = App.context();
        AudioFocusRequest f = focus;
        focus = null;
        if (c == null || f == null) return;
        AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) am.abandonAudioFocusRequest(f);
    }

    /** A buzz: two long ones for a warning, one short one for the second warning. */
    static void vibrate(boolean shortOne) {
        Context c = App.context();
        if (c == null) return;
        try {
            Vibrator v = (Vibrator) c.getSystemService(Context.VIBRATOR_SERVICE);
            if (v == null || !v.hasVibrator()) return;
            long[] pattern = shortOne ? new long[]{0, 120} : new long[]{0, 250, 150, 250};
            // As an alarm's: Android drops other vibrations from an app in the background or with the screen off,
            // and where touch vibration is turned down -- the warnings came only now and then.
            android.media.AudioAttributes alarm = new android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
            v.vibrate(VibrationEffect.createWaveform(pattern, -1), alarm);
        } catch (Throwable t) {
            BlitzerDe.log("vibrate: " + t);
        }
    }

    /** The channels: warnings (heads-up) and the background service's quiet one. */
    static void channels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        String warnName = "Blitzer.de " + BlitzerDe.t("Warnungen", "warnings"), backName = "Blitzer.de " + BlitzerDe.t("im Hintergrund", "in the background");
        NotificationChannel had = nm.getNotificationChannel(CHANNEL_WARN);
        if (had == null) {
            NotificationChannel warn = new NotificationChannel(CHANNEL_WARN, warnName, NotificationManager.IMPORTANCE_HIGH);
            warn.setSound(null, null);   // the chime and the voice are ours
            warn.enableVibration(false);
            nm.createNotificationChannel(warn);
        } else if (!warnName.contentEquals(had.getName())) {
            // Another language chosen: the name follows (creating it again changes only the name; the user's choices stay).
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_WARN, warnName, had.getImportance()));
        }
        NotificationChannel back = nm.getNotificationChannel(CHANNEL_BACKGROUND);
        if (back == null || !backName.contentEquals(back.getName())) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL_BACKGROUND, backName,
                    back != null ? back.getImportance() : NotificationManager.IMPORTANCE_LOW));
        }
    }

    /** Opens Maps. */
    static PendingIntent openMaps(Context c) {
        Intent open = c.getPackageManager().getLaunchIntentForPackage(c.getPackageName());
        if (open == null) open = new Intent();
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** The language the channels were last made in (by their name's word), null: not yet in this run. */
    private static volatile String channelsFor;

    /** What the warning notification is about now (a camera's id), 0: none. */
    private static long notified;

    /** A warning ([key]: the camera's id) while Maps is not on the screen. */
    static void notify(long key, String title, String text) {
        Context c = App.context();
        if (c == null) return;
        try {
            // The channels once per language (not at every fix the warning is written anew: two calls into Android each).
            String lang = BlitzerDe.t("Warnungen", "warnings");
            if (!lang.equals(channelsFor)) {
                channels(c);
                channelsFor = lang;
            }
            // The same warning comes again with each fix (the metres): quietly. Another camera straight after it: the
            // old one goes first, so the new one pops up and sounds as its own (alert-once would keep it silent).
            if (key != notified) {
                NotificationManager old = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (notified != 0 && old != null) old.cancel(NOTIFY_WARN);
                notified = key;
            }
            Notification n = new Notification.Builder(c, CHANNEL_WARN)
                    .setSmallIcon(android.R.drawable.ic_dialog_alert)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setCategory(Notification.CATEGORY_NAVIGATION)
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
                    .setContentIntent(openMaps(c))
                    .build();
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIFY_WARN, n);
            posted = true;
        } catch (Throwable t) {
            BlitzerDe.log("notification: " + t);
        }
    }

    /** A warning's notification posted and not taken back yet (true at the start: one may be left from before). */
    private static volatile boolean posted = true;

    static void cancel() {
        // Nothing posted since the last cancel: no call into Android (this comes at every fix while nothing is ahead).
        if (!posted) return;
        posted = false;
        notified = 0;
        Context c = App.context();
        if (c == null) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIFY_WARN);
        } catch (Throwable ignored) {
        }
    }
}
