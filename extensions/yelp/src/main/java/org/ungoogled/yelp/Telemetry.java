package org.ungoogled.yelp;

import android.content.Context;
import android.util.Log;

/** Remove telemetry: the parts that run when Yelp starts. */
public final class Telemetry {
    private static final String TAG = "UY";

    private Telemetry() {
    }

    /**
     * Called right after Yelp's Application.onCreate: puts Braze (marketing messages and their analytics)
     * offline. The patch holds Braze's switch on offline, so Yelp cannot turn it back on.
     */
    public static void start(Context context) {
        try {
            Class<?> braze = Class.forName("com.braze.Braze");
            Object companion = braze.getField("Companion").get(null);
            companion.getClass().getMethod("setOutboundNetworkRequestsOffline", boolean.class).invoke(companion, true);
        } catch (Throwable t) {
            Log.w(TAG, "braze offline: " + t);
        }
    }
}
