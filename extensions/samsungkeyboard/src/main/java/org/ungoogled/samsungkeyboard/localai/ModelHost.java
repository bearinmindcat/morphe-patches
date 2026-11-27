package org.ungoogled.samsungkeyboard.localai;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import android.os.RemoteException;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.security.MessageDigest;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Client of Local Model Host (app.johninnl.modelhost, by JohninNL, Apache-2.0: gitlab.com/johninnld/local-model-host),
 * the separate app that runs a Gemma model on the phone for any app that asks; Dutch App Patches' Gboard uses the same
 * host, so both keyboards share one model. Its public interface is a bound service speaking JSON over Binder
 * (IModelHost / IModelSession / ITextResultCallback, protocol 1.x); this talks to it directly, without the host's SDK.
 *
 * Text goes to the host only after its signing certificate matched the official one. Nothing falls back to a server.
 */
final class ModelHost {
    static final String PACKAGE = "app.johninnl.modelhost";
    private static final ComponentName SERVICE = new ComponentName(PACKAGE, PACKAGE + ".service.ModelHostService");
    /** The official host's signing certificate (SHA-256), as its release descriptors and setup guide give it. */
    private static final String SIGNER = "1c45e972f387160e6994391954d0f1ebd983a2b0ab506e444645f4ca9f47bdc4";
    static final String RELEASES = "https://gitlab.com/johninnld/local-model-host/-/releases";
    private static final String TAG = "SBoardLocalAi";
    /**
     * Tests only: `adb shell setprop log.tag.SBoardTestHost VERBOSE` also accepts a host signed by another key (a test
     * stand-in). Only adb or root can set it.
     */
    private static final String TEST_HOST_TAG = "SBoardTestHost";

    // The AIDL interfaces: descriptor, then transaction codes in declaration order (FIRST_CALL_TRANSACTION = 1).
    private static final String HOST = "app.johninnl.modelhost.api.IModelHost";
    private static final int HOST_API_VERSION = 1;
    private static final int HOST_STATUS = 3;
    private static final int HOST_OPEN_SESSION = 4;
    private static final String SESSION = "app.johninnl.modelhost.api.IModelSession";
    private static final int SESSION_SUBMIT_TEXT = 2;
    private static final int SESSION_CANCEL = 4;
    private static final int SESSION_CLOSE = 5;
    private static final String RESULT = "app.johninnl.modelhost.api.ITextResultCallback";
    private static final String EVENTS = "app.johninnl.modelhost.api.IHostEvents";

    /** Why a request could not run; [code] is what Notice explains. */
    static final class Failure extends Exception {
        final String code;

        Failure(String code) {
            super(code);
            this.code = code;
        }
    }

    // Codes (the host's own where it gives one).
    static final String MISSING = "PROVIDER_MISSING";
    static final String UNSUPPORTED = "UNSUPPORTED_DEVICE";
    static final String UNTRUSTED = "UNTRUSTED_PROVIDER";
    static final String UNAVAILABLE = "PROVIDER_UNAVAILABLE";
    static final String OFF = "DISABLED";
    static final String NO_MODEL = "MODEL_MISSING";
    static final String LOADING = "LOADING";
    static final String MEMORY = "MEMORY_PAUSED";
    static final String ACCESS = "CLIENT_ACCESS_DENIED";
    static final String FAILED = "FAILED";

    private static final Executor CALLBACKS = Executors.newSingleThreadExecutor(r -> new Thread(r, "sboard-local-ai"));
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final long IDLE_MS = 3 * 60_000L;

    private static final Object LOCK = new Object();
    private static IBinder host;
    private static IBinder session;
    private static Context bound;
    private static ServiceConnection connection;
    private static final Runnable UNBIND = ModelHost::release;

    private ModelHost() {
    }

    /** Whether the official host can run on this phone (64-bit ARM, Android 11+). */
    static boolean supported() {
        if (Build.VERSION.SDK_INT < 30) return false;
        for (String abi : Build.SUPPORTED_64_BIT_ABIS) if ("arm64-v8a".equals(abi)) return true;
        return false;
    }

    static boolean installed(Context context) {
        try {
            context.getPackageManager().getPackageInfo(PACKAGE, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** The host's state before anything is sent: null when it is ready (or getting ready), else a Failure code. */
    static String check(Context context) {
        try {
            trust(context);
            JSONObject status = status(connect(context));
            return problem(status, false);
        } catch (Failure f) {
            return f.code;
        }
    }

    /**
     * Runs one text operation (proofread, translate ...) and returns the host's final text. Blocks: never call it on
     * the main thread.
     */
    static String text(Context context, String operation, String text, String languageHint, long timeoutMs) throws Failure {
        long deadline = System.currentTimeMillis() + timeoutMs;
        trust(context);
        IBinder host = connect(context);
        String problem = problem(status(host), false);
        if (problem != null) throw new Failure(problem);
        IBinder session = session(context, host);
        // An on-demand host loads its model for the session just opened.
        while (true) {
            problem = problem(status(host), true);
            if (problem == null) break;
            if (!LOADING.equals(problem) || System.currentTimeMillis() > deadline - 5_000) throw new Failure(problem);
            sleep(500);
        }
        JSONObject request = new JSONObject();
        try {
            request.put("schema", 1).put("clientRequestId", UUID.randomUUID().toString()).put("operation", operation)
                    .put("text", text).put("maxOutputTokens", 512)
                    .put("timeoutMillis", Math.max(1_000, Math.min(120_000, deadline - System.currentTimeMillis())));
            if (languageHint != null) request.put("languageHint", languageHint);
        } catch (JSONException e) {
            throw new Failure(FAILED);
        }
        String[] result = {null};
        CountDownLatch done = new CountDownLatch(1);
        Binder callback = new Binder() {
            @Override
            protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
                if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, data, reply, flags);
                data.enforceInterface(RESULT);
                String json = data.readString();
                try {
                    if (json != null && new JSONObject(json).optBoolean("terminal")) {
                        result[0] = json;
                        done.countDown();
                    }
                } catch (JSONException e) {
                    result[0] = "{}";
                    done.countDown();
                }
                return true;
            }
        };
        callback.attachInterface(null, RESULT);
        long id;
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SESSION);
            data.writeString(request.toString());
            data.writeStrongBinder(callback);
            session.transact(SESSION_SUBMIT_TEXT, data, reply, 0);
            reply.readException();
            id = reply.readLong();
        } catch (RemoteException | RuntimeException e) {
            forget();
            throw new Failure(e instanceof SecurityException ? ACCESS : UNAVAILABLE);
        } finally {
            data.recycle();
            reply.recycle();
        }
        try {
            if (!done.await(Math.max(1, deadline - System.currentTimeMillis()), TimeUnit.MILLISECONDS)) {
                cancel(session, id);
                throw new Failure("TIMEOUT");
            }
        } catch (InterruptedException e) {
            cancel(session, id);
            Thread.currentThread().interrupt();
            throw new Failure("CANCELLED");
        }
        try {
            JSONObject answer = new JSONObject(result[0]);
            if ("ok".equals(answer.optString("status"))) return answer.optString("text");
            throw new Failure(answer.optString("code", FAILED));
        } catch (JSONException e) {
            throw new Failure(FAILED);
        }
    }

    /** The official host only (see TEST_HOST_TAG). */
    private static void trust(Context context) throws Failure {
        PackageInfo info;
        try {
            info = context.getPackageManager().getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES);
        } catch (PackageManager.NameNotFoundException e) {
            throw new Failure(supported() ? MISSING : UNSUPPORTED);
        }
        Signature[] signers = info.signingInfo == null ? null
                : info.signingInfo.hasMultipleSigners() ? info.signingInfo.getApkContentsSigners()
                : info.signingInfo.getSigningCertificateHistory();
        if (signers != null) {
            for (Signature signer : signers) if (SIGNER.equals(sha256(signer.toByteArray()))) return;
        }
        if (Log.isLoggable(TEST_HOST_TAG, Log.VERBOSE)) {
            Log.w(TAG, "accepting a host that is not the official one (" + TEST_HOST_TAG + " is set)");
            return;
        }
        throw new Failure(UNTRUSTED);
    }

    private static String sha256(byte[] bytes) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            return "";
        }
    }

    /** Problem code for a host status; null when requests can go (READY/BUSY, or still loading unless [waitingForLoad]). */
    private static String problem(JSONObject status, boolean waitingForLoad) {
        if (!status.optBoolean("enabled", false)) return OFF;
        if (!status.optBoolean("textEnabled", true)) return OFF;
        String state = status.optString("state", FAILED);
        switch (state) {
            case "READY":
            case "BUSY":
                return null;
            case "DISABLED":
                return OFF;
            case "MODEL_MISSING":
                return NO_MODEL;
            case "MEMORY_PAUSED":
                return MEMORY;
            case "LOADING":
            case "PREPARING":
            case "RECOVERING":
            case "DOWNLOADING":
                return waitingForLoad ? LOADING : null;
            default:
                return FAILED;
        }
    }

    private static JSONObject status(IBinder host) throws Failure {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(HOST);
            host.transact(HOST_STATUS, data, reply, 0);
            reply.readException();
            return new JSONObject(String.valueOf(reply.readString()));
        } catch (RemoteException | RuntimeException | JSONException e) {
            forget();
            throw new Failure(e instanceof SecurityException ? ACCESS : UNAVAILABLE);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    /** Binds the host (kept for a few idle minutes) and checks its protocol: major version 1. */
    private static IBinder connect(Context context) throws Failure {
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        CountDownLatch connected;
        synchronized (LOCK) {
            MAIN.removeCallbacks(UNBIND);
            MAIN.postDelayed(UNBIND, IDLE_MS);
            if (host != null && host.isBinderAlive()) return host;
            release();
            connected = new CountDownLatch(1);
            CountDownLatch signal = connected;
            ServiceConnection c = new ServiceConnection() {
                @Override
                public void onServiceConnected(ComponentName name, IBinder binder) {
                    synchronized (LOCK) {
                        if (connection == this) host = binder;
                    }
                    signal.countDown();
                }

                @Override
                public void onServiceDisconnected(ComponentName name) {
                    synchronized (LOCK) {
                        if (connection == this) {
                            host = null;
                            session = null;
                        }
                    }
                }

                @Override
                public void onNullBinding(ComponentName name) {
                    signal.countDown();
                }
            };
            boolean ok;
            try {
                ok = app.bindService(new Intent().setComponent(SERVICE), Context.BIND_AUTO_CREATE, CALLBACKS, c);
            } catch (RuntimeException e) {
                ok = false;
            }
            if (!ok) {
                try {
                    app.unbindService(c);
                } catch (RuntimeException ignored) {
                }
                throw new Failure(UNAVAILABLE);
            }
            bound = app;
            connection = c;
        }
        try {
            connected.await(8, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        IBinder binder;
        synchronized (LOCK) {
            binder = host;
        }
        if (binder == null) throw new Failure(UNAVAILABLE);
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(HOST);
            binder.transact(HOST_API_VERSION, data, reply, 0);
            reply.readException();
            if (reply.readInt() / 10000 != 1) throw new Failure("INCOMPATIBLE_PROTOCOL");
        } catch (RemoteException | RuntimeException e) {
            forget();
            throw new Failure(e instanceof SecurityException ? ACCESS : UNAVAILABLE);
        } finally {
            data.recycle();
            reply.recycle();
        }
        return binder;
    }

    /** One private session per keyboard process (the host keeps the model loaded for it in on-demand mode). */
    private static IBinder session(Context context, IBinder binder) throws Failure {
        synchronized (LOCK) {
            if (session != null && session.isBinderAlive()) return session;
        }
        Binder events = new Binder() {
            @Override
            protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
                if (code == FIRST_CALL_TRANSACTION) return true;
                return super.onTransact(code, data, reply, flags);
            }
        };
        events.attachInterface(null, EVENTS);
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(HOST);
            data.writeString("{\"schema\":1,\"clientLabel\":\"SBoard\",\"contextTokens\":2048,\"retention\":\"session\"}");
            data.writeStrongBinder(events);
            binder.transact(HOST_OPEN_SESSION, data, reply, 0);
            reply.readException();
            IBinder opened = reply.readStrongBinder();
            if (opened == null) throw new Failure(UNAVAILABLE);
            synchronized (LOCK) {
                session = opened;
            }
            return opened;
        } catch (SecurityException e) {
            throw new Failure(ACCESS);
        } catch (RemoteException | RuntimeException e) {
            String message = String.valueOf(e.getMessage());
            throw new Failure(message.contains(ACCESS) ? ACCESS : UNAVAILABLE);
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static void cancel(IBinder session, long id) {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(SESSION);
            data.writeLong(id);
            session.transact(SESSION_CANCEL, data, reply, 0);
        } catch (RemoteException | RuntimeException ignored) {
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static void forget() {
        synchronized (LOCK) {
            session = null;
            if (host != null && !host.isBinderAlive()) host = null;
        }
    }

    /** Closes the session and unbinds after a few idle minutes, so the host can unload the model. */
    private static void release() {
        IBinder s;
        Context c;
        ServiceConnection conn;
        synchronized (LOCK) {
            s = session;
            c = bound;
            conn = connection;
            session = null;
            host = null;
            bound = null;
            connection = null;
        }
        if (s != null) {
            CALLBACKS.execute(() -> {
                Parcel data = Parcel.obtain();
                Parcel reply = Parcel.obtain();
                try {
                    data.writeInterfaceToken(SESSION);
                    s.transact(SESSION_CLOSE, data, reply, 0);
                } catch (RemoteException | RuntimeException ignored) {
                } finally {
                    data.recycle();
                    reply.recycle();
                }
            });
        }
        if (c != null && conn != null) {
            try {
                c.unbindService(conn);
            } catch (RuntimeException ignored) {
            }
        }
    }

    private static void sleep(long ms) throws Failure {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Failure("CANCELLED");
        }
    }

    /** Opens the host app (its Local AI setup), from the keyboard. */
    static boolean open(Context context) {
        Intent launch = context.getPackageManager().getLaunchIntentForPackage(PACKAGE);
        if (launch == null) return false;
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(launch);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }
}
