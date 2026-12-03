package io.github.tro123n.blitzer.bff;

import android.content.Context;
import android.os.BatteryManager;
import android.os.Build;
import android.preference.PreferenceManager;

import io.github.tro123n.blitzer.bff.ConnectRequest;
import io.github.tro123n.blitzer.bff.ConnectResponse;
import io.github.tro123n.blitzer.bff.PointAlert;
import io.github.tro123n.blitzer.bff.ServerUpdate;
import io.github.tro123n.blitzer.bff.UpdateClientRequest;

import io.grpc.ManagedChannel;
import io.grpc.Status;
import io.grpc.okhttp.OkHttpChannelBuilder;
import io.grpc.stub.StreamObserver;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import android.content.SharedPreferences;
import android.content.Context;

/**
 * Zweite Datenquelle: Blitzer.de App-BFF (gRPC).
 * Liefert PointAlerts MIT Fahrtrichtung (direction + maxDirectionDiff),
 * was die Web-API nicht hergibt.
 *
 * Ausfallsicherheit: Jeder Fehler läuft in onFailure() — der aufrufende
 * Patch-Code schaltet dann auf die Web-Quelle zurück. Diese Klasse
 * hält niemals die einzige Datenquelle besetzt.
 */
public final class BlitzerBffSource {

    // Testserver zuerst! Für Produktion auf "blitzerde-bff.atudo.org" umstellen.
    private static final String HOST    = "blitzerde-bff-beta.atudo.org";
    private static final int    PORT    = 443;
    private static final String APP_KEY = "BLXAH4DU7W39";
    private static final String APP_ID = "de.blitzer.plus";

    private static final long KEEPALIVE_SECONDS   = 20;
    private static final long LOCATION_SEND_MIN_MS = 10_000;  // höchstens alle 10 s senden

    /** Der Patch hängt sich hier ein. Beide Callbacks können von beliebigen Threads kommen. */
    public interface Listener {
        void onPointAlert(double lat, double lng, double directionDeg, double tolDeg,
                          int alertRadius, int alertLevel, int alertType,
                          int minSpeed, int vmaxUnknown /* spätere Anreicherung */);
        void onStateChanged(State newState);
    }

    public enum State { CONNECTING, CONNECTED, FAILED }

    private final Listener listener;
    private final Context appContext;

    private ManagedChannel channel;
    private volatile StreamObserver<UpdateClientRequest> sender;
    private final AtomicBoolean shuttingDown = new AtomicBoolean(false);

    private long lastLocationSentMs = 0;
    private double lastLat, lastLng, lastHeading;
    private boolean haveLocation = false;

    private int reconnectAttempt = 0;

    public BlitzerBffSource(Context ctx, Listener listener) {
        this.appContext = ctx.getApplicationContext();
        this.listener = listener;
    }

    // ------------------------------------------------------------------
    // Lebenzyklus
    // ------------------------------------------------------------------

    public void start() {
        shuttingDown.set(false);
        listener.onStateChanged(State.CONNECTING);
        connectAndStream();
    }

    public void shutdown() {
        shuttingDown.set(true);
        StreamObserver<UpdateClientRequest> s = sender;
        sender = null;
        if (s != null) try { s.onCompleted(); } catch (Exception ignored) {}
        if (channel != null) {
            channel.shutdown();
            try { channel.awaitTermination(2, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            channel = null;
        }
    }

    /**
     * Der Patch ruft das bei frischem GPS auf. Drosselt intern auf
     * LOCATION_SEND_MIN_MS, damit wir nie schneller senden als die echte App.
     */
    public void onNewLocation(double lat, double lng, double headingDeg) {
        lastLat = lat; lastLng = lng; lastHeading = headingDeg; haveLocation = true;
        long now = System.currentTimeMillis();
        StreamObserver<UpdateClientRequest> s = sender;
        if (s == null || now - lastLocationSentMs < LOCATION_SEND_MIN_MS) return;
        lastLocationSentMs = now;
        try {
            s.onNext(buildUpdateRequest(now));
        } catch (Exception e) {
            handleFailure("send: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Verbindung + Strom
    // ------------------------------------------------------------------

    private void connectAndStream() {
        channel = OkHttpChannelBuilder.forAddress(HOST, PORT)
                .keepAliveTime(KEEPALIVE_SECONDS, TimeUnit.SECONDS)
                .keepAliveWithoutCalls(true)
                .build();

        BlitzerdeBffGrpc.BlitzerdeBffBlockingStub blocking =
                BlitzerdeBffGrpc.newBlockingStub(channel);
        ConnectResponse resp;
        try {
            resp = blocking
                    .withDeadlineAfter(15, TimeUnit.SECONDS)
                    .connect(buildConnectRequest());
        } catch (Exception e) {
            handleFailure("connect: " + Status.fromThrowable(e).getCode());
            return;
        }
        // resp.getNews() kann Nutzinfos enthalten — fürs Lesen irrelevant.

        // Phase 2: bidirektionaler Dauerstrom
        StreamObserver<UpdateClientRequest> obs =
                BlitzerdeBffGrpc.newStub(channel).update(new StreamObserver<ServerUpdate>() {
                    @Override public void onNext(ServerUpdate u) {
                        reconnectAttempt = 0;                       // Erfolg: Backoff zurücksetzen
                        listener.onStateChanged(State.CONNECTED);
                        int publishInterval = u.getClientLocationPublishInterval();
                        long now = System.currentTimeMillis();
                        for (PointAlert a : u.getPointAlertsList()) {
                            double lat = a.getCenter().getLat();
                            double lng = a.getCenter().getLng();
                            double dir = a.getDirection().getDegrees();
                            double tol = a.getMaxDirectionDiff().getDegrees();
                            listener.onPointAlert(lat, lng, dir, tol,
                                    a.getRadius(), a.getAlertLevel(), a.getAlertType(),
                                    a.getMinSpeed(), 0);
                        }
                    }
                    @Override public void onError(Throwable t) {
                        handleFailure("stream: " + Status.fromThrowable(t).getCode());
                    }
                    @Override public void onCompleted() { /* Server schließt selten */ }
                });
        sender = obs;

        // Sofort erste Position schicken, falls vorhanden — sonst kommt
        // der erste Frame mit dem nächsten GPS-Punkt via onNewLocation().
        if (haveLocation) {
            try { obs.onNext(buildUpdateRequest(System.currentTimeMillis())); } catch (Exception ignored) {}
        }
    }

    private void handleFailure(String reason) {
        if (shuttingDown.get()) return;
        android.util.Log.w("BlitzerBff", "failure: " + reason);
        cleanupChannel();
        listener.onStateChanged(State.FAILED);
        scheduleReconnect();
    }

    private void scheduleReconnect() {
        long delaySec = backoffSeconds(reconnectAttempt++);
        android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        h.postDelayed(() -> {
            if (!shuttingDown.get()) connectAndStream();
        }, delaySec * 1000L);
    }

    /** 1. Versuch sofort, dann 5, 15, 45, 135 … Deckel 300 s. */
    private static long backoffSeconds(int attempt) {
        if (attempt <= 0) return 0;
        long s = 5;
        for (int i = 1; i < attempt && s < 300; i++) s *= 3;
        return Math.min(s, 300);
    }

    private void cleanupChannel() {
        StreamObserver<UpdateClientRequest> s = sender;
        sender = null;
        if (s != null) try { s.onError(Status.CANCELLED.asException()); } catch (Exception ignored) {}
        if (channel != null) try { channel.shutdownNow(); } catch (Exception ignored) {}
        channel = null;
    }

    // ------------------------------------------------------------------
    // Request-Bauer
    // ------------------------------------------------------------------

    private ConnectRequest buildConnectRequest() {
        long nowSec = System.currentTimeMillis() / 1000L;
        return ConnectRequest.newBuilder()
                .setKey(APP_KEY)
                .setAppInfo(appInfo(nowSec, 1))
                .setDeviceInfo(deviceInfo())
                .setFirstAppStart(!instanceIdExists())
                .setConnectionInfo(io.github.tro123n.blitzer.bff.ConnectionInfo.newBuilder()
                        .setFirstConnectionAttemptTimestampUtcSeconds(readFirstConnectTs(nowSec))
                        .setConnectionAttempts(1))
                .setCurrentLocation(haveLocation
                        ? locationMsg(lastLat, lastLng, lastHeading)
                        : io.github.tro123n.blitzer.bff.Location.getDefaultInstance())
                .build();
    }

    private UpdateClientRequest buildUpdateRequest(long nowSec) {
        return UpdateClientRequest.newBuilder()
                .setKey(APP_KEY)
                .setAppInfo(appInfo(nowSec, reconnectCount()))
                .setDeviceInfo(deviceInfo())
                .setLocation(locationMsg(lastLat, lastLng, lastHeading))
                .setTimestampUtcSeconds(nowSec)
                .setSessionId(sessionId())
                .setInstanceId(instanceId())
                .build();
    }

    private io.github.tro123n.blitzer.bff.AppInfo appInfo(long nowSec, int reconnects) {
        SharedPreferences p = prefs();
        return io.github.tro123n.blitzer.bff.AppInfo.newBuilder()
                .setSessionId(sessionId())
                .setInstanceId(instanceId())
                .setVersionName("4.6.53")
                .setApplicationId(APP_ID)
                .setVersionCode(45653)  // an echte VERSION_CODE des APK anpassen (BuildConfig-2.txt)
                .setOs("android")
                .setInBackground(false)
                .setReconnectCount(reconnects)
                .setSessionDurationSeconds((int)((nowSec - p.getLong("bff_session_start", nowSec)) ))
                .setLocale(Locale.getDefault().getLanguage())
                .setPremiumActive(false)
                .setSideLoaded(false)
                .build();
    }

    private io.github.tro123n.blitzer.bff.DeviceInfo deviceInfo() {
        BatteryManager bm = (BatteryManager) appContext.getSystemService(Context.BATTERY_SERVICE);
        int pct = bm != null ? bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) : -1;
        return io.github.tro123n.blitzer.bff.DeviceInfo.newBuilder()
                .setOsVersion(Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE)
                .setDeviceModel(Build.MODEL == null ? "" : Build.MODEL)
                .setBatteryChargePercent(Math.max(0, pct))
                .setCharging(pct >= 0 && pct >= 95) // grobe Näherung; exakter Ladestatus optional
                .setThermalState(0)
                .build();
    }

    private io.github.tro123n.blitzer.bff.Location locationMsg(double lat, double lng, double hdg) {
        return io.github.tro123n.blitzer.bff.Location.newBuilder()
                .setPosition(io.github.tro123n.blitzer.bff.Coordinate.newBuilder()
                        .setLat(lat).setLng(lng))
                .setHeading(io.github.tro123n.blitzer.bff.Heading.newBuilder().setDegrees(hdg))
                .build();
    }

    // Persistente IDs — einmal erzeugt, dann unverändert (verhält sich wie eine echte Installation)
    private SharedPreferences prefs() {
        return PreferenceManager.getDefaultSharedPreferences(appContext);
    }
    private boolean instanceIdExists() { return prefs().contains("bff_instance_id"); }
    private String instanceId() {
        SharedPreferences p = prefs();
        String v = p.getString("bff_instance_id", null);
        if (v == null) { v = UUID.randomUUID().toString();
                         p.edit().putString("bff_instance_id", v).apply(); }
        return v;
    }
    private String sessionId() {
        SharedPreferences p = prefs();
        long now = System.currentTimeMillis();
        String v = p.getString("bff_session_id", null);
        long ts = p.getLong("bff_session_ts", 0);
        if (v == null || now - ts > TimeUnit.HOURS.toMillis(6)) {  // alle 6 h neue "Sitzung"
            v = UUID.randomUUID().toString();
            p.edit().putString("bff_session_id", v).putLong("bff_session_ts", now)
                    .putLong("bff_session_start", now / 1000L).apply();
        }
        return v;
    }
    private long readFirstConnectTs(long nowSec) {
        SharedPreferences p = prefs();
        long ts = p.getLong("bff_first_connect", 0);
        if (ts == 0) { ts = nowSec; p.edit().putLong("bff_first_connect", ts).apply(); }
        return ts;
    }
    private int reconnectCount() { return reconnectAttempt; }
}