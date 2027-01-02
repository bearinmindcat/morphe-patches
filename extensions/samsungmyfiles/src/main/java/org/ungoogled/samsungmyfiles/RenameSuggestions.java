package org.ungoogled.samsungmyfiles;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Issue #351: Samsung's own rename-suggestion feature (file-name recommendations, added to My Files in a later One
 * UI than this port's 15.2.03.2) is not present in this build at all -- DialogManager.getRenameDialog /
 * EditTextDialogFragment is a plain EditText with no suggestion source whatsoever. This adds our own, entirely
 * on-device: no Galaxy AI, no Samsung account or servers, no device-identity spoofing.
 *
 * F6.w is the one place that both knows which file is being renamed and calls getRenameDialog; a patch there calls
 * {@link #setTarget(String)} with the file's path just before that call (see RenameSuggestionsPatch.kt). A second
 * patch makes EditTextDialogFragment.initLayout call {@link #populate(EditText)} once the field is inflated and its
 * starting text set; that reads the recorded path back (one-shot: cleared as soon as it is read, so a folder
 * rename, a compress-name dialog or any other use of the same fragment class simply finds nothing and shows no
 * chips) and, for a plain file, offers up to three tap-to-fill suggestions:
 *   - an APK's own app label and version, read with PackageManager.getPackageArchiveInfo -- exactly the
 *     "app-release.apk" -> "Real App Name 1.2.3.apk" case the issue asks for;
 *   - a photo or video's capture date (EXIF DateTimeOriginal/DateTime, falling back to the file's last-modified
 *     time) in camera-style "yyyyMMdd_HHmmss" form;
 *   - a cleaned-up version of the current name (underscores/dashes to spaces, each word capitalised).
 */
public final class RenameSuggestions {
    private static final String TAG = "UA";
    private static final int MAX_SUGGESTIONS = 3;

    private static final AtomicReference<String> PENDING_PATH = new AtomicReference<>();

    private RenameSuggestions() {
    }

    /**
     * Called from the patched rename-dialog handler with the live file item about to be renamed (its declared type
     * is this app's own, obfuscated and unavailable to the extension at compile time, so it arrives as a plain
     * Object and its path is read back by reflection through its public zero-argument path getter, "v").
     */
    public static void setTarget(Object fileItem) {
        String path = null;
        if (fileItem != null) {
            try {
                Object result = fileItem.getClass().getMethod("v").invoke(fileItem);
                if (result instanceof String) path = (String) result;
            } catch (Throwable t) {
                Log.w(TAG, "could not read the rename target's path", t);
            }
        }
        PENDING_PATH.set(path);
    }

    /** Called from the patched EditTextDialogFragment.initLayout once its EditText has its starting text. */
    public static void populate(EditText editText) {
        String path = PENDING_PATH.getAndSet(null);
        if (TextUtils.isEmpty(path)) return;
        try {
            File file = new File(path);
            if (!file.isFile()) return;
            List<String> suggestions = suggestionsFor(editText.getContext(), path, editText.getText().toString());
            if (!suggestions.isEmpty()) addChips(editText, suggestions);
        } catch (Throwable t) {
            // A suggestion row is a nicety, never worth the dialog itself over it.
            Log.w(TAG, "rename suggestions failed", t);
        }
    }

    private static List<String> suggestionsFor(Context context, String path, String currentName) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        String ext = extensionOf(path);

        if ("apk".equals(ext)) {
            addApkSuggestions(context, path, out);
        } else if (isImage(ext)) {
            Long when = exifDate(path);
            if (when == null) when = new File(path).lastModified();
            if (when > 0) add(out, dateName(when, ext));
        } else if (isVideo(ext)) {
            long when = new File(path).lastModified();
            if (when > 0) add(out, dateName(when, ext));
        }

        String cleaned = cleanedUp(currentName);
        if (cleaned != null) add(out, cleaned);

        out.remove(currentName);
        List<String> list = new ArrayList<>(out);
        if (list.size() > MAX_SUGGESTIONS) list = list.subList(0, MAX_SUGGESTIONS);
        return list;
    }

    private static void addApkSuggestions(Context context, String path, LinkedHashSet<String> out) {
        PackageManager pm = context.getPackageManager();
        PackageInfo info = pm.getPackageArchiveInfo(path, 0);
        if (info == null || info.applicationInfo == null) return;
        ApplicationInfo appInfo = info.applicationInfo;
        // Archive info alone does not point the label loader at the file; without these two, loadLabel() throws.
        appInfo.sourceDir = path;
        appInfo.publicSourceDir = path;
        CharSequence labelSeq;
        try {
            labelSeq = pm.getApplicationLabel(appInfo);
        } catch (Exception e) {
            labelSeq = appInfo.packageName;
        }
        String label = sanitize(labelSeq == null ? null : labelSeq.toString());
        if (TextUtils.isEmpty(label)) return;
        if (!TextUtils.isEmpty(info.versionName)) {
            add(out, label + " " + sanitize(info.versionName) + ".apk");
        }
        add(out, label + ".apk");
    }

    private static Long exifDate(String path) {
        try {
            android.media.ExifInterface exif = new android.media.ExifInterface(path);
            String dt = exif.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL);
            if (TextUtils.isEmpty(dt)) dt = exif.getAttribute(android.media.ExifInterface.TAG_DATETIME);
            if (TextUtils.isEmpty(dt)) return null;
            Date d = new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(dt);
            return d == null ? null : d.getTime();
        } catch (Exception e) {
            return null;
        }
    }

    private static String dateName(long epochMillis, String ext) {
        String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date(epochMillis));
        return TextUtils.isEmpty(ext) ? stamp : stamp + "." + ext;
    }

    private static String cleanedUp(String currentName) {
        if (TextUtils.isEmpty(currentName)) return null;
        int dot = currentName.lastIndexOf('.');
        String base = dot > 0 ? currentName.substring(0, dot) : currentName;
        String ext = dot > 0 ? currentName.substring(dot) : "";
        String spaced = base.replace('_', ' ').replace('-', ' ').trim().replaceAll("\\s+", " ");
        if (spaced.isEmpty() || spaced.equalsIgnoreCase(base)) return null;
        StringBuilder titled = new StringBuilder(spaced.length());
        boolean capitalizeNext = true;
        for (int i = 0; i < spaced.length(); i++) {
            char c = spaced.charAt(i);
            if (Character.isWhitespace(c)) {
                capitalizeNext = true;
                titled.append(c);
            } else if (capitalizeNext) {
                titled.append(Character.toUpperCase(c));
                capitalizeNext = false;
            } else {
                titled.append(c);
            }
        }
        return titled + ext;
    }

    private static String extensionOf(String path) {
        int slash = path.lastIndexOf(File.separatorChar);
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private static boolean isImage(String ext) {
        switch (ext) {
            case "jpg": case "jpeg": case "png": case "webp": case "heic": case "heif": case "gif": case "bmp":
                return true;
            default:
                return false;
        }
    }

    private static boolean isVideo(String ext) {
        switch (ext) {
            case "mp4": case "mov": case "3gp": case "3gpp": case "mkv": case "avi": case "webm": case "m4v":
                return true;
            default:
                return false;
        }
    }

    private static String sanitize(String name) {
        if (name == null) return null;
        // Characters Android's own filesystem check rejects, plus control characters.
        String cleaned = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", " ").trim().replaceAll("\\s+", " ");
        return cleaned.isEmpty() ? null : cleaned;
    }

    private static void add(LinkedHashSet<String> out, String suggestion) {
        if (!TextUtils.isEmpty(suggestion)) out.add(suggestion);
    }

    // -- UI: a row of tap-to-fill chips, built and styled entirely in code (no new drawables or layouts needed). --

    private static void addChips(EditText editText, List<String> suggestions) {
        // Material's TextInputLayout reparents the EditText into its own internal frame at runtime, so the field is
        // NOT a direct child of the dialog's layout the way the XML reads -- walking a fixed number of levels up
        // landed in the ConstraintLayout instead of the dialog's own vertical LinearLayout, and since ConstraintLayout
        // silently accepts a foreign LinearLayout.LayoutParams child by falling back to an UNCONSTRAINED one (pinned
        // at its top-left corner, not pushing the layout's height), the chip row was drawn on top of the field
        // instead of below it. Walk up to the first ancestor that really is a vertical LinearLayout instead of
        // assuming a level count, and insert as ITS direct child, right after the row the field is actually inside.
        View directChild = editText;
        ViewParent parent = editText.getParent();
        LinearLayout verticalContainer = null;
        while (parent instanceof View) {
            View pv = (View) parent;
            if (pv instanceof LinearLayout && ((LinearLayout) pv).getOrientation() == LinearLayout.VERTICAL) {
                verticalContainer = (LinearLayout) pv;
                break;
            }
            directChild = pv;
            parent = pv.getParent();
        }
        if (verticalContainer == null) return;

        Context context = editText.getContext();
        float density = context.getResources().getDisplayMetrics().density;

        LinearLayout chips = new LinearLayout(context);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (String suggestion : suggestions) {
            chips.addView(buildChip(context, editText, suggestion, density));
        }

        // A HorizontalScrollView never forces its parent wider than itself -- long chip text scrolls inside this
        // row instead of widening the dialog.
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(chips);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollParams.topMargin = Math.round(8 * density);
        scroll.setLayoutParams(scrollParams);

        verticalContainer.addView(scroll, verticalContainer.indexOfChild(directChild) + 1);
    }

    private static TextView buildChip(Context context, EditText editText, String suggestion, float density) {
        TextView chip = new TextView(context);
        chip.setText(suggestion);
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        chip.setGravity(Gravity.CENTER);
        int padH = Math.round(14 * density);
        int padV = Math.round(8 * density);
        chip.setPadding(padH, padV, padH, padV);
        TypedValue textColor = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.textColorPrimary, textColor, true);
        chip.setTextColor(textColor.resourceId != 0
            ? context.getResources().getColorStateList(textColor.resourceId, context.getTheme())
            : android.content.res.ColorStateList.valueOf(0xFF000000));
        chip.setTextSize(14);

        GradientDrawable outline = new GradientDrawable();
        outline.setShape(GradientDrawable.RECTANGLE);
        outline.setCornerRadius(20 * density);
        outline.setStroke(Math.round(density), 0x33808080);
        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            chip.setBackground(new RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x33808080), outline, outline));
        } else {
            chip.setBackground(outline);
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMarginEnd(Math.round(8 * density));
        chip.setLayoutParams(params);

        chip.setOnClickListener(v -> {
            editText.setText(suggestion);
            int dot = suggestion.lastIndexOf('.');
            int selectTo = dot > 0 ? dot : suggestion.length();
            editText.setSelection(0, selectTo);
        });
        return chip;
    }
}
