package io.github.tro123n.blitzer;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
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
            pal = palette(a);
            Trace.event("details: " + cam.code + " " + cam.id);
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 22), dp(a, 18), dp(a, 22), dp(a, 22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(pal.card);
            float r = dp(a, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            bg.setStroke(dp(a, 2), accent(cam));
            sheet.setBackground(bg);

            // What it is, with its symbol, and where.
            TextView kind = text(a, 13, true, accent(cam));
            kind.setText(Glyph.decorate(BlitzerDe.emojiOf(cam) + "  " + BlitzerDe.nameOf(cam).toUpperCase(java.util.Locale.GERMANY), false, pal.dark));
            sheet.addView(kind);
            String where = cam.where.isEmpty() ? BlitzerDe.t("Ort unbekannt", "Place unknown") : cam.where;
            TextView place = text(a, 22, true, pal.onSurface);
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
            String sure = BlitzerDe.trustLabel(cam);
            if (!sure.isEmpty()) facts.add(new String[]{BlitzerDe.t("Verlässlichkeit", "Reliability"), sure});
            String way = cam.hazard() ? "" : BlitzerText.local(BlitzerText.direction(cam.desc + " " + cam.note));
            if (!way.isEmpty()) facts.add(new String[]{BlitzerDe.t("Misst", "Measures"), way});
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
                TextView h = text(a, 15, true, pal.onSurface);
                h.setText(BlitzerDe.t("Beschreibung", "Description"));
                h.setPadding(0, dp(a, 14), 0, dp(a, 6));
                sheet.addView(h);
                TextView body = text(a, 15, false, pal.onSurface);
                body.setText(about);
                GradientDrawable bubble = new GradientDrawable();
                bubble.setColor(pal.cardHigh);
                bubble.setCornerRadius(dp(a, 16));
                body.setBackground(bubble);
                body.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
                sheet.addView(body);
            }

            TextView src = text(a, 12, false, pal.onSurfaceVariant);
            src.setText(BlitzerDe.t("Quelle: blitzer.de · Kommentare und Bestätigen gibt es in der Blitzer.de-App",
                    "Source: blitzer.de · comments and confirming are in the Blitzer.de app"));
            src.setPadding(0, dp(a, 14), 0, dp(a, 12));
            sheet.addView(src);

            LinearLayout buttons = new LinearLayout(a);
            buttons.setOrientation(LinearLayout.HORIZONTAL);
            boolean hasApp = BlitzerBanner.blitzerApp(a) != null;
            TextView app = button(a, hasApp ? BlitzerDe.t("In der Blitzer.de-App", "In the Blitzer.de app")
                    : BlitzerDe.t("Blitzer.de-Karte", "Blitzer.de map"), accent(cam), true);
            app.setOnClickListener(v -> {
                d.dismiss();
                BlitzerBanner.openAt(a, cam.lat, cam.lng);
            });
            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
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

    /**
     * The route's cameras and hazards ([route]: {cam, metres ahead}, nearest first) in the same dark sheet: each one's
     * symbol, what it is, how far and since when; a tap opens its details.
     */
    static void routeList(Activity a, java.util.List<Object[]> route) {
        list(a, BlitzerDe.t("Auf der Route", "On the route"), route, true);
    }

    /**
     * A list of cameras and hazards ([items]: {cam, metres}, nearest first) under [title], in the same dark sheet:
     * each one's symbol, what it is, how far ([ahead]: along the route, else from you) and since when; a tap opens its
     * details.
     */
    static void list(Activity a, String title, java.util.List<Object[]> route, boolean ahead) {
        if (a == null || route == null || route.isEmpty() || a.isFinishing()) return;
        try {
            pal = palette(a);
            Trace.event("list: " + title + ", " + route.size());
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 18), dp(a, 18), dp(a, 18), dp(a, 18));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(pal.card);
            float r = dp(a, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            sheet.setBackground(bg);
            TextView head = text(a, 20, true, pal.onSurface);
            head.setText(title + " (" + route.size() + ")");
            head.setPadding(dp(a, 4), 0, 0, dp(a, 10));
            sheet.addView(head);

            LinearLayout rows = new LinearLayout(a);
            rows.setOrientation(LinearLayout.VERTICAL);
            for (Object[] o : route) {
                BlitzerDe.Cam cam = (BlitzerDe.Cam) o[0];
                double metres = (Double) o[1];
                LinearLayout row = new LinearLayout(a);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(a, 4), dp(a, 10), dp(a, 4), dp(a, 10));
                TypedValue ripple = new TypedValue();
                if (a.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true) && ripple.resourceId != 0) {
                    row.setBackgroundResource(ripple.resourceId);
                }
                TextView icon = text(a, 22, false, pal.onSurface);
                icon.setText(Glyph.decorate(BlitzerDe.emojiOf(cam), true, pal.dark));   // Maps' symbol on its kind's disc, as in the card
                LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(dp(a, 40), ViewGroup.LayoutParams.WRAP_CONTENT);
                row.addView(icon, il);
                LinearLayout texts = new LinearLayout(a);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView what = text(a, 15, true, pal.onSurface);
                what.setText(BlitzerDe.title(cam));
                what.setMaxLines(2);
                texts.addView(what);
                String when = BlitzerDe.shortTime(cam);
                TextView more = text(a, 13, false, pal.onSurfaceVariant);
                String sure = BlitzerDe.trustLabel(cam);
                more.setText(BlitzerDe.distance(metres) + (ahead ? BlitzerDe.t(" voraus", " ahead") : BlitzerDe.t(" entfernt", " away"))
                        + (when.isEmpty() ? "" : " · " + when) + (sure.isEmpty() ? "" : " · " + sure)
                        + (cam.where.isEmpty() ? "" : " · " + cam.where));
                more.setMaxLines(2);
                texts.addView(more);
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                TextView go = text(a, 18, false, accent(cam));
                go.setText("›");
                go.setPadding(dp(a, 8), 0, 0, 0);
                row.addView(go);
                row.setOnClickListener(v -> {
                    d.dismiss();
                    show(a, cam);
                });
                rows.addView(row);
                View rule = new View(a);
                rule.setBackgroundColor(pal.outlineVariant);
                rows.addView(rule, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(a, 1))));
            }
            ScrollView list = new ScrollView(a);
            list.addView(rows);
            int most = Math.round(a.getResources().getDisplayMetrics().heightPixels * 0.55f);
            rows.measure(View.MeasureSpec.makeMeasureSpec(a.getResources().getDisplayMetrics().widthPixels - dp(a, 36), View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            sheet.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(most, rows.getMeasuredHeight())));

            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
            close.setOnClickListener(v -> d.dismiss());
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48));
            cl.topMargin = dp(a, 14);
            sheet.addView(close, cl);
            sheetWindow(d, sheet);
        } catch (Throwable t) {
            BlitzerDe.log("list: " + t);
        }
    }

    /** One of Waze's alerts, tapped on the map: what Waze says about it, in the same sheet, blue. */
    static void showWaze(Activity a, WazeAlerts.Alert w) {
        if (a == null || w == null || a.isFinishing()) return;
        try {
            pal = palette(a);
            Trace.event("details: waze " + w.kind + " " + w.id);
            Dialog d = new Dialog(a);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);
            LinearLayout sheet = new LinearLayout(a);
            sheet.setOrientation(LinearLayout.VERTICAL);
            sheet.setPadding(dp(a, 22), dp(a, 18), dp(a, 22), dp(a, 22));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(pal.card);
            float r = dp(a, 24);
            bg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            bg.setStroke(dp(a, 2), pal.primary);
            sheet.setBackground(bg);
            TextView kind = text(a, 13, true, pal.primary);
            kind.setText(WazeAlerts.emoji(w) + "  WAZE");
            sheet.addView(kind);
            String title = WazeAlerts.name(w);
            TextView place = text(a, 22, true, pal.onSurface);
            place.setText(title);
            place.setPadding(0, dp(a, 4), 0, dp(a, 10));
            sheet.addView(place);
            // What Waze itself says (its own words, in English).
            String own = w.title == null ? "" : w.title.trim(), desc = w.description == null ? "" : w.description.trim();
            String about = (own.equals(title) ? "" : own) + (desc.isEmpty() || desc.equals(own) ? "" : (own.isEmpty() || own.equals(title) ? "" : "\n") + desc);
            if (!about.trim().isEmpty()) {
                TextView body = text(a, 15, false, pal.onSurface);
                body.setText(about);
                GradientDrawable bubble = new GradientDrawable();
                bubble.setColor(pal.cardHigh);
                bubble.setCornerRadius(dp(a, 16));
                body.setBackground(bubble);
                body.setPadding(dp(a, 14), dp(a, 10), dp(a, 14), dp(a, 10));
                sheet.addView(body);
            }
            TextView src = text(a, 12, false, pal.onSurfaceVariant);
            src.setText(BlitzerDe.t("Quelle: Waze (über die Waze-App auf diesem Handy)", "Source: Waze (through the Waze app on this phone)"));
            src.setPadding(0, dp(a, 14), 0, dp(a, 12));
            sheet.addView(src);
            TextView close = button(a, BlitzerDe.t("Schließen", "Close"), pal.cardHighest, false);
            close.setOnClickListener(v -> d.dismiss());
            sheet.addView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(a, 48)));
            sheetWindow(d, sheet);
        } catch (Throwable t) {
            BlitzerDe.log("waze details: " + t);
        }
    }

    /** [d] shows [sheet] at the bottom of the screen, dimming the map a little. */
    private static void sheetWindow(Dialog d, View sheet) {
        d.setContentView(sheet);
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
    }

    /** The sheet's colour: red for closures, amber for other hazards, orange for mobile, blue for fixed. */
    /** The colour of [cam]'s kind, as the card draws it (red what comes and goes, amber fixed, blue hazards ...). */
    private static int accent(BlitzerDe.Cam cam) {
        int c = CardBrain.category(CardBrain.glyphOf(cam));
        return Look.categoryColor(c == Look.CAT_NONE ? Look.CAT_BLUE : c, pal.dark);
    }

    /** The sheets' colours: Maps' own, light or dark as Maps is now. */
    private static Look.Palette pal = Look.DARK;

    private static Look.Palette palette(Activity a) {
        // As Maps looks now: dark in its dark mode, and navigating at night (its navigation turns dark then).
        return Look.of(BlitzerBanner.mapsDark(a));
    }

    private static View fact(Activity a, String[] f) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, 0, dp(a, 8), dp(a, 12));
        TextView label = text(a, 13, false, pal.onSurfaceVariant);
        label.setText(f[0]);
        TextView value = text(a, 18, true, pal.onSurface);
        value.setText(f[1]);
        col.addView(label);
        col.addView(value);
        return col;
    }

    private static TextView button(Activity a, String label, int color, boolean strong) {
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
        // Google Sans from Maps, as the card and Maps' own sheets.
        t.setTypeface(bold ? Look.textMedium(a) : Look.text(a));
        return t;
    }

    private static int dp(Activity a, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics()));
    }
}
