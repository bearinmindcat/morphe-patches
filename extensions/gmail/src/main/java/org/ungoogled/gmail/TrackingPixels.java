package org.ungoogled.gmail;

import android.net.Uri;
import android.util.Log;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.util.Locale;

/**
 * Block tracking pixels: once a message's images are shown, a request to a known email-tracker host gets this
 * 1x1 GIF instead of the real one. Separate from Block remote images (which defers every image, known tracker or
 * not, until "Show pictures" is tapped) -- this still lets ordinary images through.
 */
public final class TrackingPixels {
    private TrackingPixels() {}

    private static final String TAG = "UA";

    /**
     * Hosts used (almost) only by email open/click trackers -- deliberately short and conservative, so an ordinary
     * image never gets caught by it. Not a downloaded list: no network request of our own, same as the rest of
     * this extension.
     */
    private static final String[] TRACKER_HOSTS = {
            "list-manage.com",
            "mandrillapp.com",
            "mcsv.net",
            "t.yesware.com",
            "app.yesware.com",
            "track.getsidekick.com",
            "track.mixmax.com",
            "tracking.cirrusinsight.com",
            "go.toutapp.com",
            "via.intercom.io",
            "click.mailer.atlassian.com",
            "hubspotemail.net",
            "hs-analytics.net",
            "cl.exct.net",
            "mailtrack.io",
            "mailstat.us",
            "bananatag.com",
            "getbananatag.com",
    };

    /** A 1x1 transparent GIF, in place of a blocked tracker's real response. */
    private static final byte[] PIXEL = {
            0x47, 0x49, 0x46, 0x38, 0x39, 0x61, 1, 0, 1, 0, (byte) 0x80, 0, 0, 0, 0, 0, 0, 0, 0,
            0x21, (byte) 0xf9, 4, 1, 0, 0, 0, 0, 0x2c, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 0x44, 1, 0, 0x3b,
    };

    private static boolean trackerHost(String host) {
        for (String tracker : TRACKER_HOSTS) {
            if (host.equals(tracker) || host.endsWith("." + tracker)) return true;
        }
        return false;
    }

    /** A placeholder response for [request] if its host is a known tracker, or null to load it as usual. */
    public static WebResourceResponse blocked(WebResourceRequest request) {
        try {
            Uri uri = request.getUrl();
            String host = uri == null ? null : uri.getHost();
            if (host == null) return null;
            host = host.toLowerCase(Locale.ROOT);
            if (!trackerHost(host)) return null;
            Log.i(TAG, "gmail tracking pixel blocked: " + host);
            return new WebResourceResponse("image/gif", null, new ByteArrayInputStream(PIXEL));
        } catch (Throwable t) {
            return null;
        }
    }
}
