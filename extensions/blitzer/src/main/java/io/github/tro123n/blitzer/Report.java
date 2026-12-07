package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.net.Uri;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Reporting a camera, a police check or a hazard to Blitzer.de -- without its app, the ways blitzer.de/melden names for
 * that: its traffic desk on WhatsApp or Telegram (cameras and checks only -- it takes no hazards; those go to
 * Blitzer.de's app or Maps' own report in navigation). Held on the map, "Hier melden" comes up there
 * (PinTaps); on the card, where you are. What it is, the limit and a note are picked in a sheet, and the message --
 * with a Maps link to the very spot -- opens in the messenger, ready to send with your own tap.
 *
 * Blitzer.de's server takes reports only from its own app: nothing here talks to it.
 */
final class Report {
    private Report() {}

    /** Blitzer.de's traffic desk (blitzer.de/melden): WhatsApp (messages only), Telegram -- for cameras alone. */
    static final String WHATSAPP = "491706000110", TELEGRAM = "blitzer_de";

    /** What can be reported: {symbol, German name, English name, sort} -- c camera, f fixed camera, p check, h hazard. */
    static final String[][] KINDS = {
            {"🚓", "Mobiler Blitzer", "Mobile speed trap", "c"},
            {"🚐", "Blitzer-Anhänger", "Speed camera trailer", "c"},
            {"📷", "Fester Blitzer", "Fixed speed camera", "f"},
            {"👮", "Polizeikontrolle", "Police check", "p"},
            {"💥", "Unfall", "Accident", "h"},
            {"🚗", "Stauende", "Tailback end", "h"},
            {"🔧", "Pannenfahrzeug", "Broken-down vehicle", "h"},
            {"⚠️", "Hindernis auf der Fahrbahn", "Obstacle on the road", "h"},
            {"🧊", "Glätte", "Slippery road", "h"},
            {"🌫️", "Sichtbehinderung", "Poor visibility", "h"},
            {"🚧", "Baustelle", "Roadworks", "h"},
            {"⛔", "Sperrung", "Closure", "h"},
    };
    /** The limits to pick (0: not known). */
    static final int[] LIMITS = {0, 30, 50, 60, 70, 80, 100, 120};

    private static final int ACCENT = 0xFFFF8A3D;

    // ---- the message ---------------------------------------------------------------------------------------

    /**
     * The message for Blitzer.de's traffic desk, in German whatever the app's language, with what blitzer.de/melden
     * asks for: what it is (camera or hazard), the exact place (a Maps link), the limit if known, the direction.
     */
    static String message(int kind, double lat, double lng, int limit, String direction, String note, String address) {
        String[] k = KINDS[Math.max(0, Math.min(KINDS.length - 1, kind))];
        StringBuilder b = new StringBuilder();
        b.append("h".equals(k[3]) ? "Gefahrenstelle: " + k[1] : k[1]).append('\n');
        b.append("Ort: ").append(mapsLink(lat, lng)).append('\n');
        if (address != null && !address.trim().isEmpty()) b.append("Bei: ").append(address.trim()).append('\n');
        if (limit > 0 && takesLimit(kind)) b.append("Tempolimit: ").append(limit).append(" km/h\n");
        if (direction != null && !direction.trim().isEmpty()) b.append("Fahrtrichtung: ").append(direction.trim()).append('\n');
        if (note != null && !note.trim().isEmpty()) b.append("Hinweis: ").append(note.trim().replace('\n', ' ')).append('\n');
        return b.toString().trim();
    }

    /** A link that opens the spot in Google Maps (what the traffic desk asks for). */
    static String mapsLink(double lat, double lng) {
        return String.format(Locale.ROOT, "https://maps.google.com/?q=%.5f,%.5f", lat, lng);
    }

    /** Cameras have a limit to tell; checks and hazards do not. */
    static boolean takesLimit(int kind) {
        String s = KINDS[kind][3];
        return "c".equals(s) || "f".equals(s);
    }

    /** "nach Nordosten": the way [bearing] (degrees from north) points, for the direction of travel. */
    static String compass(float bearing) {
        String[] names = {"Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten"};
        double b = ((bearing % 360) + 360) % 360;
        return "nach " + names[(int) Math.floor((b + 22.5) / 45) % 8];
    }

    /** [s] for a link's query: every character but letters, digits and -_.~ as %XX of its UTF-8 bytes (a space %20). */
    static String encode(String s) {
        StringBuilder b = new StringBuilder();
        byte[] bytes = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        for (byte x : bytes) {
            int c = x & 0xff;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~') {
                b.append((char) c);
            } else {
                b.append('%').append(Character.toUpperCase(Character.forDigit(c >> 4, 16))).append(Character.toUpperCase(Character.forDigit(c & 15, 16)));
            }
        }
        return b.toString();
    }

    static String whatsAppLink(String text) {
        return "whatsapp://send?phone=" + WHATSAPP + "&text=" + encode(text);
    }

    static String telegramLink(String text) {
        return "tg://resolve?domain=" + TELEGRAM + "&text=" + encode(text);
    }

    // ---- Maps' dropped pin: is it still there? --------------------------------------------------------------

    /** "51.466427,6.803058", "51,4664273, 6,8030577" -- a pair of decimal degrees, as Maps writes a dropped pin's place. */
    private static final java.util.regex.Pattern DECIMAL = java.util.regex.Pattern.compile(
            "(-?\\d{1,2}[.,]\\d{3,})\\s*[,;]?\\s*(-?\\d{1,3}[.,]\\d{3,})");
    /** 51°27'59.1"N 6°48'10.9"E -- degrees, minutes, seconds. */
    private static final java.util.regex.Pattern DMS = java.util.regex.Pattern.compile(
            "(\\d{1,2})°\\s*(\\d{1,2})['′’]\\s*(\\d{1,2}(?:[.,]\\d+)?)[\"″”]\\s*([NS])\\s*,?\\s*"
                    + "(\\d{1,3})°\\s*(\\d{1,2})['′’]\\s*(\\d{1,2}(?:[.,]\\d+)?)[\"″”]\\s*([EWO])");

    /** Every place written in [text] as Maps writes a dropped pin's: {lat, lng} pairs (none: empty). */
    static java.util.List<double[]> placesIn(CharSequence text) {
        java.util.List<double[]> out = new java.util.ArrayList<>();
        if (text == null || text.length() < 7 || text.length() > 400) return out;
        String s = text.toString();
        java.util.regex.Matcher m = DECIMAL.matcher(s);
        while (m.find()) {
            try {
                double lat = Double.parseDouble(m.group(1).replace(',', '.')), lng = Double.parseDouble(m.group(2).replace(',', '.'));
                if (Math.abs(lat) <= 90 && Math.abs(lng) <= 180) out.add(new double[]{lat, lng});
            } catch (NumberFormatException ignored) {
                // Not a number after all.
            }
        }
        m = DMS.matcher(s);
        while (m.find()) {
            try {
                double lat = Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(2)) / 60.0 + Double.parseDouble(m.group(3).replace(',', '.')) / 3600.0;
                double lng = Integer.parseInt(m.group(5)) + Integer.parseInt(m.group(6)) / 60.0 + Double.parseDouble(m.group(7).replace(',', '.')) / 3600.0;
                if ("S".equals(m.group(4))) lat = -lat;
                if ("W".equals(m.group(8))) lng = -lng;
                if (Math.abs(lat) <= 90 && Math.abs(lng) <= 180) out.add(new double[]{lat, lng});
            } catch (NumberFormatException ignored) {
                // Not a place after all.
            }
        }
        return out;
    }

    /** Whether [text] names a place within [tolerance] metres of [lat], [lng] (Maps' dropped pin there). */
    static boolean names(CharSequence text, double lat, double lng, double tolerance) {
        for (double[] p : placesIn(text)) {
            if (Math.abs(p[0] - lat) < 0.05 && BlitzerDe.metres(p[0], p[1], lat, lng) <= tolerance) return true;
        }
        return false;
    }

    // ---- where on the map the finger is ------------------------------------------------------------------------

    /** For [invert]: where a point of the map is on the screen, in pixels; false when it is not (behind the camera). */
    interface Projector {
        boolean at(double lat, double lng, double[] out);
    }

    /**
     * The map's point drawn at screen point [tx], [ty] by [p], from a first guess [lat0], [lng0] (a point on the screen):
     * Newton's way, the slopes measured [h] degrees apart, each step halved while it would end off the map or no nearer.
     * {lat, lng} within a fifth of a pixel (two pixels after many steps), or null.
     */
    static double[] invert(Projector p, double tx, double ty, double lat0, double lng0, double h) {
        double lat = lat0, lng = lng0;
        double[] o = new double[2], ox = new double[2], oy = new double[2], n = new double[2];
        if (!p.at(lat, lng, o)) return null;
        for (int i = 0; i < 40; i++) {
            double ex = tx - o[0], ey = ty - o[1], e2 = ex * ex + ey * ey;
            if (e2 < 0.04) return new double[]{lat, lng};
            double hl = h, hg = h;
            if (!p.at(lat + hl, lng, ox)) {
                hl = -h;
                if (!p.at(lat + hl, lng, ox)) return null;
            }
            if (!p.at(lat, lng + hg, oy)) {
                hg = -h;
                if (!p.at(lat, lng + hg, oy)) return null;
            }
            double a = (ox[0] - o[0]) / hl, c = (ox[1] - o[1]) / hl;   // pixels per degree of latitude
            double b = (oy[0] - o[0]) / hg, d = (oy[1] - o[1]) / hg;   // ... and of longitude
            double det = a * d - b * c;
            if (!(Math.abs(det) > 1e-18)) return null;
            double dLat = (d * ex - b * ey) / det, dLng = (a * ey - c * ex) / det;
            boolean moved = false;
            double step = 1;
            for (int k = 0; k < 20 && !moved; k++, step /= 2) {
                double nl = Math.max(-85, Math.min(85, lat + dLat * step)), ng = lng + dLng * step;
                if (ng > 180) ng -= 360;
                else if (ng < -180) ng += 360;
                if (!p.at(nl, ng, n)) continue;
                double nx = tx - n[0], ny = ty - n[1];
                if (nx * nx + ny * ny < e2) {
                    lat = nl;
                    lng = ng;
                    o[0] = n[0];
                    o[1] = n[1];
                    moved = true;
                }
            }
            if (!moved) break;
        }
        double ex = tx - o[0], ey = ty - o[1];
        return ex * ex + ey * ey < 4 ? new double[]{lat, lng} : null;
    }

    /**
     * The overlay's thread (Maps' camera may be asked there, never on the main thread): the map's point under window
     * point [x], [y] -- the map's surface at [left], [top], [sw] x [sh] in the window -- by Maps' own projection,
     * inverted; null when not known.
     */
    static double[] world(int left, int top, int sw, int sh, float x, float y) {
        Object cam = NavPins.cameraNow();
        final Object proj = cam == null ? null : Pins.projection(cam);
        if (proj == null || sw <= 0 || sh <= 0) return null;
        int[] sizes = new int[2];
        Pins.sizes(proj, sizes);
        float a = sizes[0], b = sizes[1];
        if (a <= 0 || b <= 0) return null;
        // Which of the projection's two sizes is the width: the pair with the surface's shape (as PinTaps and NavPins).
        double shape = (double) sw / sh;
        float pw, ph;
        if (Math.abs(a / b - shape) <= Math.abs(b / a - shape)) {
            pw = a;
            ph = b;
        } else {
            pw = b;
            ph = a;
        }
        final double sx = sw / pw, sy = sh / ph;
        final float[] pt = new float[2];
        Projector on = (lat, lng, out) -> {
            if (!Pins.screen(proj, lat, lng, pt) || Float.isNaN(pt[0]) || Float.isNaN(pt[1])) return false;
            out[0] = left + pt[0] * sx;
            out[1] = top + pt[1] * sy;
            return true;
        };
        // First guesses: the middle of the map's view, then where you are.
        BlitzerDe.View v = BlitzerDe.lastView();
        if (v != null) {
            double h = Math.max(1e-7, Math.min(1e-3, v.latSpan / 2000));
            double[] r = invert(on, x, y, v.lat, v.lng, h);
            if (r != null) return r;
        }
        Location l = Gps.lastLocation();
        return l == null ? null : invert(on, x, y, l.getLatitude(), l.getLongitude(), 1e-5);
    }

    // ---- "Hier melden" where the map was held -----------------------------------------------------------------

    private static WeakReference<PopupWindow> chip = new WeakReference<>(null);
    private static final Runnable CHIP_END = Report::dismissChip;

    /** Main thread: "📣 Hier melden" just above screen point [rawX], [rawY] for a few seconds; a tap opens the sheet there. */
    static void chip(Activity a, float rawX, float rawY, double lat, double lng) {
        dismissChip();
        if (a == null || a.isFinishing()) return;
        try {
            pal = palette(a);
            TextView t = text(a, 15, true, pal.onSurface);
            t.setText(Glyph.decorate("📣 " + BlitzerDe.t("Hier melden", "Report here"), false, pal.dark));
            t.setPadding(dp(a, 18), dp(a, 11), dp(a, 18), dp(a, 11));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Look.alpha(pal.card, 0.95f));   // Maps' card colour, as the card
            bg.setCornerRadius(dp(a, 24));
            bg.setStroke(dp(a, 2), ACCENT);
            t.setBackground(bg);
            t.setElevation(dp(a, 6));
            PopupWindow p = new PopupWindow(t, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false);
            p.setOutsideTouchable(true);   // a touch elsewhere closes it (and still reaches the map)
            p.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            p.setAnimationStyle(android.R.style.Animation_Toast);
            t.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
            int w = t.getMeasuredWidth(), h = t.getMeasuredHeight();
            int screenW = a.getResources().getDisplayMetrics().widthPixels;
            int x = Math.max(dp(a, 8), Math.min(screenW - w - dp(a, 8), Math.round(rawX) - w / 2));
            // Above the finger, so it is not under it; at the top of the screen, below it.
            int y = Math.round(rawY) - h - dp(a, 64);
            if (y < dp(a, 32)) y = Math.round(rawY) + dp(a, 48);
            t.setOnClickListener(v -> {
                dismissChip();
                at(a, lat, lng, false);
            });
            p.showAtLocation(a.getWindow().getDecorView(), Gravity.NO_GRAVITY, x, y);
            chip = new WeakReference<>(p);
            BlitzerDe.MAIN.postDelayed(CHIP_END, 6000);
            Trace.event(String.format(Locale.ROOT, "report: held on the map at %.5f,%.5f", lat, lng));
        } catch (Throwable t) {
            BlitzerDe.log("report chip: " + t);
        }
    }

    static void dismissChip() {
        BlitzerDe.MAIN.removeCallbacks(CHIP_END);
        PopupWindow p = chip.get();
        chip = new WeakReference<>(null);
        if (p == null) return;
        try {
            p.dismiss();
        } catch (Throwable ignored) {
            // Its window went with Maps' screen already.
        }
    }

    // ---- the sheet ---------------------------------------------------------------------------------------------

    /** From the card: a report where you are (GPS), else at the middle of the map. */
    static void here(Activity a) {
        Location l = Gps.lastLocation();
        // Fresh (by the phone's own clock since boot: a GPS's time can be off) and precise enough to be "here".
        boolean fresh = l != null && android.os.SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() < 3 * 60_000_000_000L;
        if (fresh && (!l.hasAccuracy() || l.getAccuracy() <= 150f)) {
            at(a, l.getLatitude(), l.getLongitude(), true);
            return;
        }
        BlitzerDe.View v = BlitzerDe.lastView();
        if (v != null) {
            toast(a, BlitzerDe.t("Kein aktueller Standort – gemeldet wird die Kartenmitte", "No current location: the middle of the map is reported"));
            at(a, v.lat, v.lng, false);
            return;
        }
        toast(a, BlitzerDe.t("Kein Standort – halte auf der Karte an der Stelle gedrückt", "No location: hold the map at the spot"));
    }

    /** The sheet for a report at [lat], [lng] ([mine]: where you are, with your direction of travel). */
    static void at(Activity a, double lat, double lng, boolean mine) {
        if (a == null || a.isFinishing()) return;
        try {
            new Sheet(a, lat, lng, mine).show();
        } catch (Throwable t) {
            BlitzerDe.log("report: " + t);
        }
    }

    private static final class Sheet {
        final Activity a;
        final Dialog d;
        final double lat, lng;
        final boolean mine;
        /** Your direction of travel, when reported where you are and moving; "" else. */
        final String direction;
        /** What changes from step to step: the kinds, then the details. */
        final LinearLayout body;
        TextView place, preview;
        int kind = -1, limit;
        String note = "", address = "";

        Sheet(Activity a, double lat, double lng, boolean mine) {
            this.a = a;
            this.lat = lat;
            this.lng = lng;
            this.mine = mine;
            Location l = mine ? Gps.lastLocation() : null;
            this.direction = l != null && l.hasBearing() && l.hasSpeed() && l.getSpeed() >= 3f ? compass(l.getBearing()) : "";
            this.d = new Dialog(a);
            this.body = new LinearLayout(a);
        }

        void show() {
            pal = palette(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 20), dp(a, 18), dp(a, 20), dp(a, 18));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(pal.card);
            float r = dp(a, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            bg.setStroke(dp(a, 2), ACCENT);
            sheet.setBackground(bg);

            TextView head = text(a, 13, true, ACCENT);
            head.setText("📣  " + BlitzerDe.t("BEI BLITZER.DE MELDEN", "REPORT TO BLITZER.DE"));
            sheet.addView(head);
            place = text(a, 18, true, pal.onSurface);
            place.setPadding(0, dp(a, 4), 0, dp(a, 12));
            sheet.addView(place);
            showPlace();
            lookUpAddress();

            body.setOrientation(LinearLayout.VERTICAL);
            sheet.addView(body);
            kinds();

            TextView foot = text(a, 12, false, pal.onSurfaceVariant);
            foot.setText(BlitzerDe.t("Geht an die Verkehrsredaktion von Blitzer.de, wie auf blitzer.de/melden beschrieben – ohne die Blitzer.de-App. "
                            + "Abschicken tippst du im Messenger selbst.",
                    "Goes to Blitzer.de's traffic desk, as blitzer.de/melden describes -- no Blitzer.de app needed. "
                            + "You send it yourself in the messenger."));
            foot.setPadding(0, dp(a, 14), 0, 0);
            sheet.addView(foot);

            ScrollView scroll = new ScrollView(a);
            scroll.addView(sheet);
            d.setContentView(scroll);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                w.setGravity(Gravity.BOTTOM);
                w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                w.setDimAmount(0.3f);
                w.setWindowAnimations(android.R.style.Animation_InputMethod);
                w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
            }
            d.show();
            Trace.event(String.format(Locale.ROOT, "report: sheet at %.5f,%.5f%s", lat, lng, mine ? " (where you are)" : ""));
        }

        /** Where: the address once known, else the point; how far from you. */
        void showPlace() {
            String where = !address.isEmpty() ? address
                    : mine ? BlitzerDe.t("Wo du gerade bist", "Where you are")
                    : String.format(Locale.ROOT, "%.5f, %.5f", lat, lng);
            String far = "";
            Location l = mine ? null : Gps.lastLocation();
            if (l != null) {
                float[] m = new float[1];
                Location.distanceBetween(l.getLatitude(), l.getLongitude(), lat, lng, m);
                far = "\n" + BlitzerDe.distance(m[0]) + BlitzerDe.t(" von dir", " from you");
            }
            place.setText(where + far);
        }

        /** The address of the spot (Android's geocoder, off the main thread), for the sheet and the message. */
        void lookUpAddress() {
            final Context c = a.getApplicationContext();
            Thread t = new Thread(() -> {
                final String found = describe(address(c, lat, lng), Roads.roadAt(lat, lng));
                if (found.isEmpty()) return;
                BlitzerDe.MAIN.post(() -> {
                    address = found;
                    showPlace();
                    updatePreview();
                });
            }, "blitzer-report-address");
            t.setDaemon(true);
            t.start();
        }

        /** First: what is there. */
        void kinds() {
            body.removeAllViews();
            TextView h = text(a, 15, true, pal.onSurface);
            h.setText(BlitzerDe.t("Was ist da?", "What is there?"));
            h.setPadding(0, 0, 0, dp(a, 8));
            body.addView(h);
            // Where you are: a guess from how you drove just now (hard braking, standing after a fast drive).
            Object[] guess = mine ? BlitzerWarn.guess(BlitzerWarn.speeds(90_000)) : null;
            if (guess != null) {
                final int k = (Integer) guess[0];
                TextView tip = text(a, 14, true, pal.onSurface);
                tip.setText(BlitzerDe.t("Vorschlag: ", "Suggestion: ") + KINDS[k][0] + " " + BlitzerDe.t(KINDS[k][1], KINDS[k][2])
                        + "\n" + guess[1]);
                tip.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
                GradientDrawable tb = new GradientDrawable();
                tb.setColor(Look.mix(pal.card, ACCENT, 0.16f));
                tb.setStroke(dp(a, 2), ACCENT);
                tb.setCornerRadius(dp(a, 16));
                tip.setBackground(tb);
                tip.setClickable(true);
                tip.setOnClickListener(v -> {
                    kind = k;
                    limit = 0;
                    details();
                });
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tl.bottomMargin = dp(a, 10);
                body.addView(tip, tl);
            }
            LinearLayout row = null;
            for (int i = 0; i < KINDS.length; i++) {
                if (i % 3 == 0) {
                    row = new LinearLayout(a);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    body.addView(row);
                }
                final int k = i;
                LinearLayout tile = new LinearLayout(a);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setPadding(dp(a, 4), dp(a, 8), dp(a, 4), dp(a, 8));
                GradientDrawable tb = new GradientDrawable();
                tb.setColor(pal.cardHigh);
                tb.setCornerRadius(dp(a, 16));
                tile.setBackground(tb);
                tile.setClickable(true);
                TextView icon = text(a, 26, false, pal.onSurface);
                icon.setText(KINDS[i][0]);
                icon.setGravity(Gravity.CENTER);
                TextView name = text(a, 12, true, pal.onSurface);
                name.setText(BlitzerDe.t(KINDS[i][1], KINDS[i][2]));
                name.setGravity(Gravity.CENTER);
                name.setMaxLines(2);
                tile.addView(icon);
                tile.addView(name);
                tile.setOnClickListener(v -> {
                    kind = k;
                    limit = 0;
                    details();
                });
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, dp(a, 84), 1f);
                tl.setMargins(dp(a, 3), dp(a, 3), dp(a, 3), dp(a, 3));
                row.addView(tile, tl);
            }
        }

        /** Then: the limit, a note, what goes out, and how. */
        void details() {
            body.removeAllViews();
            String[] k = KINDS[kind];

            // What was picked, with a way back.
            LinearLayout chosen = new LinearLayout(a);
            chosen.setOrientation(LinearLayout.HORIZONTAL);
            chosen.setGravity(Gravity.CENTER_VERTICAL);
            TextView what = text(a, 17, true, pal.onSurface);
            what.setText(k[0] + "  " + BlitzerDe.t(k[1], k[2]));
            chosen.addView(what, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView change = text(a, 14, true, ACCENT);
            change.setText(BlitzerDe.t("ändern", "change"));
            change.setPadding(dp(a, 12), dp(a, 8), 0, dp(a, 8));
            change.setOnClickListener(v -> kinds());
            chosen.addView(change);
            body.addView(chosen);
            if ("h".equals(k[3])) {
                hazardWays();
                return;
            }

            if (takesLimit(kind)) {
                TextView lh = text(a, 13, false, pal.onSurfaceVariant);
                lh.setText(BlitzerDe.t("Tempolimit (wenn bekannt)", "Speed limit (if known)"));
                lh.setPadding(0, dp(a, 10), 0, dp(a, 6));
                body.addView(lh);
                LinearLayout chips = new LinearLayout(a);
                chips.setOrientation(LinearLayout.HORIZONTAL);
                final TextView[] all = new TextView[LIMITS.length];
                for (int i = 0; i < LIMITS.length; i++) {
                    final int value = LIMITS[i];
                    TextView c = text(a, 15, true, pal.onSurface);
                    c.setText(value == 0 ? "?" : String.valueOf(value));
                    c.setGravity(Gravity.CENTER);
                    c.setMinWidth(dp(a, 44));
                    c.setPadding(dp(a, 10), dp(a, 8), dp(a, 10), dp(a, 8));
                    c.setClickable(true);
                    c.setOnClickListener(v -> {
                        limit = value;
                        paintChips(all);
                        updatePreview();
                    });
                    all[i] = c;
                    LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    cl.rightMargin = dp(a, 6);
                    chips.addView(c, cl);
                }
                paintChips(all);
                HorizontalScrollView hs = new HorizontalScrollView(a);
                hs.setHorizontalScrollBarEnabled(false);
                hs.addView(chips);
                body.addView(hs);
            }

            // A note (the direction for a fixed camera, as the desk asks).
            EditText field = new EditText(a);
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE);
            field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            field.setTextColor(pal.onSurface);
            field.setHintTextColor(pal.onSurfaceVariant);
            field.setHint("f".equals(k[3])
                    ? BlitzerDe.t("Fahrtrichtung, z. B. Richtung Zentrum (wenn bekannt)", "Direction, e.g. towards the centre (if known)")
                    : BlitzerDe.t("Hinweis (freiwillig), z. B. hinter der Brücke", "Note (optional), e.g. past the bridge"));
            GradientDrawable fb = new GradientDrawable();
            fb.setColor(pal.cardHigh);
            fb.setCornerRadius(dp(a, 14));
            field.setBackground(fb);
            field.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
            field.setText(note);
            field.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable s) {
                    note = s.length() > 160 ? s.subSequence(0, 160).toString() : s.toString();
                    updatePreview();
                }
            });
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            fl.topMargin = dp(a, 12);
            body.addView(field, fl);

            // Exactly what goes out.
            TextView ph = text(a, 13, false, pal.onSurfaceVariant);
            ph.setText(BlitzerDe.t("Diese Nachricht geht raus:", "This message goes out:"));
            ph.setPadding(0, dp(a, 12), 0, dp(a, 6));
            body.addView(ph);
            preview = text(a, 13, false, pal.onSurface);
            GradientDrawable pb = new GradientDrawable();
            pb.setColor(pal.cardHigh);
            pb.setCornerRadius(dp(a, 14));
            preview.setBackground(pb);
            preview.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
            body.addView(preview);
            updatePreview();

            // How it goes out. The chosen messenger (settings) is the one big button; "ask each time" shows both.
            boolean wa = installed(a, "com.whatsapp") || installed(a, "com.whatsapp.w4b");
            boolean tg = installed(a, "org.telegram.messenger") || installed(a, "org.telegram.messenger.web")
                    || installed(a, "org.thunderdog.challegram");
            int channel = BlitzerDe.REPORT_CHANNEL;
            LinearLayout.LayoutParams r1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            r1.topMargin = dp(a, 14);
            if (channel == 1 || channel == 2) {
                // One messenger chosen: it alone, full width.
                boolean whats = channel == 1;
                TextView one = button(a, whats ? "WhatsApp" : "Telegram", whats ? 0xFF25D366 : 0xFF2AABEE, true);
                one.setOnClickListener(v -> send(whats ? 0 : 1));
                LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48));
                ol.topMargin = dp(a, 14);
                body.addView(one, ol);
            } else {
                LinearLayout row1 = new LinearLayout(a);
                row1.setOrientation(LinearLayout.HORIZONTAL);
                TextView bw = button(a, "WhatsApp", wa || !tg ? 0xFF25D366 : pal.cardHighest, wa || !tg);
                bw.setOnClickListener(v -> send(0));
                TextView bt = button(a, "Telegram", tg || !wa ? 0xFF2AABEE : pal.cardHighest, tg || !wa);
                bt.setOnClickListener(v -> send(1));
                LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(a, 48), 1f);
                l1.rightMargin = dp(a, 10);
                row1.addView(bw, l1);
                row1.addView(bt, new LinearLayout.LayoutParams(0, dp(a, 48), 1f));
                body.addView(row1, r1);
            }
            TextView bk = button(a, BlitzerDe.t("Text kopieren", "Copy text"), pal.cardHighest, false);
            bk.setOnClickListener(v -> send(3));
            LinearLayout.LayoutParams r2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 44));
            r2.topMargin = dp(a, 10);
            body.addView(bk, r2);
        }

        /**
         * A hazard: Blitzer.de's traffic desk takes only cameras (it answers anything else with a form reply), so the
         * ways that reach others: Blitzer.de's app, and Maps' own report while navigating (others in Maps see it).
         */
        void hazardWays() {
            TextView why = text(a, 13, false, pal.onSurfaceVariant);
            why.setText(BlitzerDe.t("Die Verkehrsredaktion von Blitzer.de nimmt per WhatsApp nur Blitzer an. Gefahren meldest du hier:",
                    "Blitzer.de's traffic desk takes only speed cameras by WhatsApp. Report hazards here:"));
            why.setPadding(0, dp(a, 10), 0, dp(a, 4));
            body.addView(why);

            boolean app = BlitzerBanner.blitzerApp(a) != null;
            TextView inApp = button(a, "📱 " + (app ? BlitzerDe.t("In der Blitzer.de-App melden", "Report in the Blitzer.de app")
                    : BlitzerDe.t("Blitzer.de-App holen", "Get the Blitzer.de app")), ACCENT, true);
            inApp.setOnClickListener(v -> {
                BlitzerDe.log("report: " + KINDS[kind][1] + " via the Blitzer.de app");
                d.dismiss();
                if (BlitzerBanner.launchApp(a)) {
                    toast(a, BlitzerDe.t("In der App: Plus-Knopf unten rechts → ", "In the app: plus button at the bottom right → ")
                            + BlitzerDe.t(KINDS[kind][1], KINDS[kind][2]));
                } else if (!open(a, "market://details?id=de.blitzer")) {
                    open(a, "https://play.google.com/store/apps/details?id=de.blitzer");
                }
            });
            LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48));
            l1.topMargin = dp(a, 12);
            body.addView(inApp, l1);

            boolean nav = Gps.navigatingNow();
            TextView inMaps = button(a, "🗺️ " + BlitzerDe.t("In Google Maps melden", "Report in Google Maps"), nav ? 0xFF1A73E8 : pal.cardHighest, nav);
            inMaps.setOnClickListener(v -> {
                if (!nav) {
                    toast(a, BlitzerDe.t("Google Maps nimmt Meldungen nur während einer Navigation an", "Google Maps takes reports only while navigating"));
                    return;
                }
                BlitzerDe.log("report: " + KINDS[kind][1] + " via Maps");
                d.dismiss();
                toast(a, BlitzerDe.t("Tippe in der Navigation auf Maps' Melden-Knopf (Sprechblase mit +)", "Tap Maps' report button in the navigation (speech bubble with +)"));
            });
            LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48));
            l2.topMargin = dp(a, 10);
            body.addView(inMaps, l2);
            if (!nav) {
                TextView hint = text(a, 12, false, pal.onSurfaceVariant);
                hint.setText(BlitzerDe.t("Nur während einer Navigation – dann sehen es auch andere in Maps", "Only while navigating -- then others in Maps see it too"));
                hint.setPadding(0, dp(a, 6), 0, 0);
                body.addView(hint);
            }
        }

        void paintChips(TextView[] all) {
            for (int i = 0; i < all.length; i++) {
                boolean on = LIMITS[i] == limit;
                GradientDrawable g = new GradientDrawable();
                g.setColor(on ? ACCENT : pal.cardHigh);
                g.setCornerRadius(dp(a, 18));
                all[i].setBackground(g);
                all[i].setTextColor(on ? Look.on(ACCENT) : pal.onSurface);
            }
        }

        String composed() {
            return message(kind, lat, lng, limit, takesLimit(kind) || "p".equals(KINDS[kind][3]) ? direction : "", note, address);
        }

        void updatePreview() {
            if (preview != null && kind >= 0) preview.setText(composed());
        }

        /** 0 WhatsApp, 1 Telegram, 3 the text to the clipboard. */
        void send(int how) {
            String msg = composed();
            String[] names = {"WhatsApp", "Telegram", "", "clipboard"};
            Trace.event("report: " + names[how] + ", " + KINDS[kind][1]);
            BlitzerDe.log("report: " + KINDS[kind][1] + " via " + names[how]);
            switch (how) {
                case 0:
                case 1: {
                    if (open(a, how == 0 ? whatsAppLink(msg) : telegramLink(msg))) {
                        d.dismiss();
                    } else {
                        copy(a, msg);
                        toast(a, (how == 0 ? "WhatsApp" : "Telegram")
                                + BlitzerDe.t(" ist nicht installiert – der Text ist kopiert", " is not installed: the text is copied"));
                    }
                    return;
                }
                default:
                    copy(a, msg);
                    toast(a, BlitzerDe.t("Text kopiert", "Text copied"));
            }
        }
    }

    /** Opens [uri] in the app for it; false when there is none. */
    private static boolean open(Activity a, String uri) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(uri)));
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (Throwable t) {
            BlitzerDe.log("report: " + t);
            return false;
        }
    }

    /** Whether [pkg] is on the phone (Maps sees the messengers its manifest names; the patch adds the rest). */
    private static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void copy(Context c, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Blitzer.de", text));
        } catch (Throwable t) {
            BlitzerDe.log("report copy: " + t);
        }
    }

    /**
     * Where the spot is, for the traffic desk: on a motorway or a trunk road its number -- "A 59, Höhe Wolframstraße,
     * 47167 Duisburg" (the geocoder alone named the house beside the motorway, as if the camera stood in that street);
     * else the address, or the road's name where the geocoder knew none.
     */
    static String describe(String address, String[] road) {
        if (road == null) return address;
        String kind = road[0], ref = road[1].replace(";", " / ").trim(), name = road[2].trim();
        boolean fast = kind.startsWith("motorway") || kind.startsWith("trunk");
        if (!fast) return address.isEmpty() ? name : address;
        String road1 = !ref.isEmpty() ? ref : name;
        if (road1.isEmpty()) return address;
        if (kind.endsWith("_link")) road1 = road1 + BlitzerDe.t(" (Auf-/Abfahrt)", " (slip road)");
        // Beside it: the street and town, without the house number (it is not at that house).
        String near = address.replaceFirst("^([^,\\d]+?)\\s+\\d+[a-zA-Z]?\\s*,", "$1,").trim();
        return near.isEmpty() ? road1 : road1 + BlitzerDe.t(", Höhe ", ", near ") + near;
    }

    /** The address nearest [lat], [lng] by Android's geocoder ("Marienplatz 1, 80331 München"); "" when none. */
    @SuppressWarnings("deprecation")
    private static String address(Context c, double lat, double lng) {
        try {
            if (!android.location.Geocoder.isPresent()) return "";
            java.util.List<android.location.Address> list = new android.location.Geocoder(c, Locale.GERMANY).getFromLocation(lat, lng, 1);
            if (list == null || list.isEmpty()) return "";
            android.location.Address ad = list.get(0);
            String line = ad.getMaxAddressLineIndex() >= 0 ? ad.getAddressLine(0) : null;
            if (line == null || line.trim().isEmpty()) {
                StringBuilder b = new StringBuilder();
                if (ad.getThoroughfare() != null) b.append(ad.getThoroughfare());
                if (ad.getSubThoroughfare() != null) b.append(' ').append(ad.getSubThoroughfare());
                if (ad.getLocality() != null) {
                    if (b.length() > 0) b.append(", ");
                    if (ad.getPostalCode() != null) b.append(ad.getPostalCode()).append(' ');
                    b.append(ad.getLocality());
                }
                line = b.toString();
            }
            return line.replaceAll(",\\s*(Deutschland|Germany)\\s*$", "").trim();
        } catch (Throwable t) {
            return "";
        }
    }

    private static void toast(Context c, String text) {
        try {
            Toast.makeText(c.getApplicationContext(), text, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    private static TextView button(Activity a, String label, int color, boolean strong) {
        // On a coloured button the words that read on it (dark on WhatsApp's green, white on Maps' blue).
        TextView b = text(a, 15, true, strong ? Look.on(color) : pal.onSurface);
        b.setText(label);
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(a, 24));
        b.setBackground(g);
        b.setClickable(true);
        return b;
    }

    private static TextView text(Activity a, float sp, boolean bold, int color) {
        TextView t = new TextView(a);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(bold ? Look.textMedium(a) : Look.text(a));
        return t;
    }

    /** The sheet's colours: Maps' own, light or dark as Maps is now. */
    private static Look.Palette pal = Look.DARK;

    private static Look.Palette palette(Activity a) {
        // As Maps looks now: dark in its dark mode, and navigating at night (its navigation turns dark then).
        return Look.of(BlitzerBanner.mapsDark(a));
    }

    private static int dp(Context a, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }
}
