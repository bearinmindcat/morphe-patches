package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Everything Blitzer.de gives about one camera or hazard, in a sheet at the bottom of the screen: what and where, the
 * limit, when it was reported and last confirmed (and how often), the description, a jam's delay and length, a
 * closure's days -- and a button to Blitzer.de's own app (comments and confirming are only there).
 */
final class Details {
    private Details() {}

    static void show(Activity a, BlitzerDe.Cam cam) {
        if (a == null || cam == null || a.isFinishing()) return;
        try {
            Trace.event("details: " + cam.code + " " + cam.id);
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 22), dp(a, 18), dp(a, 22), dp(a, 22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(0xFF202124);
            float r = dp(a, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            bg.setStroke(dp(a, 2), accent(cam));
            sheet.setBackground(bg);

            // What it is, with its symbol, and where.
            TextView kind = text(a, 13, true, accent(cam));
            kind.setText(BlitzerDe.emojiOf(cam) + "  " + BlitzerDe.nameOf(cam).toUpperCase(java.util.Locale.GERMANY));
            sheet.addView(kind);
            String where = cam.where.isEmpty() ? BlitzerDe.t("Ort unbekannt", "Place unknown") : cam.where;
            TextView place = text(a, 22, true, 0xFFFFFFFF);
            place.setText(where);
            place.setPadding(0, dp(a, 4), 0, dp(a, 14));
            sheet.addView(place);

            // The facts, two to a row.
            LinearLayout grid = new LinearLayout(a);
            grid.setOrientation(LinearLayout.VERTICAL);
            java.util.List<String[]> facts = new java.util.ArrayList<>();
            if (cam.vmax > 0 && !cam.hazard()) facts.add(new String[]{BlitzerDe.t("Tempo", "Limit"), cam.vmax + " km/h"});
            if (BlitzerDe.fixed(cam)) facts.add(new String[]{BlitzerDe.t("Art", "Kind"), BlitzerDe.t("fest installiert", "fixed")});
            else if (cam.reported > 0) facts.add(new String[]{BlitzerDe.t("Gemeldet", "Reported"), BlitzerDe.stamp(cam.reported) + BlitzerDe.t(" Uhr", "")});
            if (cam.confirmedAt > 0 && !BlitzerDe.fixed(cam)) {
                facts.add(new String[]{BlitzerDe.t("Zuletzt bestätigt", "Last confirmed"), BlitzerDe.stamp(cam.confirmedAt) + BlitzerDe.t(" Uhr", "")});
            } else if (!BlitzerDe.fixed(cam) && !cam.hazard()) {
                facts.add(new String[]{BlitzerDe.t("Bestätigt", "Confirmed"), cam.confirmed ? BlitzerDe.t("ja", "yes") : BlitzerDe.t("noch nicht", "not yet")});
            }
            if (cam.confirmations > 0) facts.add(new String[]{BlitzerDe.t("Bestätigungen", "Confirmations"), String.valueOf(cam.confirmations)});
            if (cam.delay >= 60) facts.add(new String[]{BlitzerDe.t("Verzögerung", "Delay"), BlitzerText.delay(cam.delay, BlitzerDe.GERMAN)});
            if (cam.km > 0) facts.add(new String[]{BlitzerDe.t("Länge", "Length"), BlitzerDe.distance(cam.km * 1000)});
            if ("closure".equals(cam.code) && cam.from > 0) facts.add(new String[]{BlitzerDe.t("Gesperrt seit", "Closed since"), BlitzerDe.calendarDate("d.M.yyyy", cam.from)});
            if ("closure".equals(cam.code) && cam.until > 0) facts.add(new String[]{BlitzerDe.t("Bis", "Until"), BlitzerDe.calendarDate("d.M.yyyy", cam.until)});
            for (int i = 0; i < facts.size(); i += 2) {
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.addView(fact(a, facts.get(i)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (i + 1 < facts.size()) row.addView(fact(a, facts.get(i + 1)), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                else row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1f));
                grid.addView(row);
            }
            sheet.addView(grid);

            // What Blitzer.de says about it.
            String about = (cam.desc + (cam.note.isEmpty() || cam.note.equals(cam.desc) ? "" : (cam.desc.isEmpty() ? "" : "\n") + cam.note)).trim();
            if (!about.isEmpty()) {
                TextView h = text(a, 15, true, 0xFFFFFFFF);
                h.setText(BlitzerDe.t("Beschreibung", "Description"));
                h.setPadding(0, dp(a, 14), 0, dp(a, 6));
                sheet.addView(h);
                TextView body = text(a, 15, false, 0xFFE8EAED);
                body.setText(about);
                GradientDrawable bubble = new GradientDrawable();
                bubble.setColor(0xFF303134);
                bubble.setCornerRadius(dp(a, 16));
                body.setBackground(bubble);
                body.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
                sheet.addView(body);
            }

            TextView src = text(a, 12, false, 0xFF9AA0A6);
            src.setText(BlitzerDe.t("Quelle: blitzer.de · Kommentare und Bestätigen gibt es in der Blitzer.de-App",
                    "Source: blitzer.de · comments and confirming are in the Blitzer.de app"));
            src.setPadding(0, dp(a, 14), 0, dp(a, 12));
            sheet.addView(src);

            LinearLayout buttons = new LinearLayout(a);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            TextView app = button(a, BlitzerDe.t("In Blitzer.de öffnen", "Open in Blitzer.de"), accent(cam), true);
            app.setOnClickListener(v -> {
                d.dismiss();
                BlitzerBanner.report(a);
            });
            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), 0xFF3C4043, false);
            close.setOnClickListener(v -> d.dismiss());
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, dp(a, 48), 1f);
            bl.rightMargin = dp(a, 10);
            buttons.addView(app, bl);
            buttons.addView(close, new LinearLayout.LayoutParams(0, dp(a, 48), 1f));
            sheet.addView(buttons);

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
            }
            d.show();
        } catch (Throwable t) {
            BlitzerDe.log("details: " + t);
        }
    }

    /** The sheet's colour: red for closures, amber for other hazards, orange for mobile, blue for fixed. */
    private static int accent(BlitzerDe.Cam cam) {
        if ("closure".equals(cam.code)) return 0xFFEA4335;
        if (cam.hazard()) return 0xFFFBBC04;
        return BlitzerDe.fixed(cam) ? 0xFF8AB4F8 : 0xFFFF8A3D;
    }

    private static View fact(Activity a, String[] f) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(a, 8), dp(a, 12));
        TextView label = text(a, 13, false, 0xFF9AA0A6);
        label.setText(f[0]);
        TextView value = text(a, 18, true, 0xFFFFFFFF);
        value.setText(f[1]);
        col.addView(label);
        col.addView(value);
        return col;
    }

    private static TextView button(Activity a, String label, int color, boolean strong) {
        TextView b = text(a, 15, true, strong ? 0xFF202124 : 0xFFFFFFFF);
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
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private static int dp(Activity a, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }
}
