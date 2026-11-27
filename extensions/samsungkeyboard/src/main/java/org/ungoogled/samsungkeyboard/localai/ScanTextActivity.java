package org.ungoogled.samsungkeyboard.localai;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Log;
import android.view.ContextThemeWrapper;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import org.ungoogled.samsunggallery.ocr.ImageText;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Scan text (the keyboard's "Text scan" button): pick a picture or screenshot with Android's photo picker, read its
 * text on the phone with Samsung Gallery's Extract text engine (PP-OCRv5, ImageText), review or edit it, and insert it
 * where you were typing. The engine's model files (about 11 MB) are downloaded once, after the user allowed it. Nothing
 * else leaves the phone. Translucent: only the picker and the dialogs show.
 */
public final class ScanTextActivity extends Activity {
    private static final String TAG = "SBoardScanText";
    private static final int PICK = 1;
    /** Pictures are read at most this large (longest side), which keeps memory low and is plenty for the reader. */
    private static final int MAX_SIDE = 2400;
    private static final String PREFS = "sboard_scan_text";
    private static final String CONSENT = "consent";
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor(r -> new Thread(r, "sboard-scan-text"));

    private final Handler main = new Handler(Looper.getMainLooper());
    private AlertDialog dialog;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) return;
        Intent pick = new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*");
        try {
            startActivityForResult(pick, PICK);
        } catch (RuntimeException e) {
            try {
                startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
                        .addCategory(Intent.CATEGORY_OPENABLE), PICK);
            } catch (RuntimeException e2) {
                Toast.makeText(this, "No app to choose a picture with.", Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri picture = result == RESULT_OK && data != null ? data.getData() : null;
        if (request != PICK || picture == null) {
            finish();
            return;
        }
        if (ImageText.ready(this)) {
            read(picture);
            return;
        }
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        if ("allowed".equals(prefs.getString(CONSENT, null))) {
            download(picture);
            return;
        }
        dialog = new AlertDialog.Builder(themed())
                .setTitle("Scan text")
                .setMessage("Scan text reads text on the phone. It needs a one-time download of a text-recognition model (about "
                        + ImageText.DOWNLOAD_MEGABYTES + " MB).")
                .setPositiveButton("Allow", (d, w) -> {
                    prefs.edit().putString(CONSENT, "allowed").apply();
                    download(picture);
                })
                .setNegativeButton("Don't allow", (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    private Context themed() {
        return new ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_DayNight);
    }

    private void busy(String title) {
        ProgressBar progress = new ProgressBar(themed());
        progress.setIndeterminate(true);
        FrameLayout frame = new FrameLayout(themed());
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        frame.setPadding(pad, pad, pad, pad);
        frame.addView(progress);
        dialog = new AlertDialog.Builder(themed()).setTitle(title).setView(frame).setCancelable(false).show();
    }

    private void download(Uri picture) {
        busy("Downloading the text-recognition model");
        WORK.execute(() -> {
            boolean ok = ImageText.download(getApplicationContext());
            main.post(() -> {
                dismiss();
                if (isFinishing()) return;
                if (!ok) {
                    Toast.makeText(this, "Couldn't download the text-recognition model.", Toast.LENGTH_LONG).show();
                    finish();
                    return;
                }
                read(picture);
            });
        });
    }

    private void read(Uri picture) {
        busy("Reading text");
        Context app = getApplicationContext();
        WORK.execute(() -> {
            String text;
            try {
                Bitmap bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), picture),
                        (decoder, info, source) -> {
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                            if (side > MAX_SIDE) {
                                float scale = MAX_SIDE / (float) side;
                                decoder.setTargetSize(Math.round(info.getSize().getWidth() * scale),
                                        Math.round(info.getSize().getHeight() * scale));
                            }
                        });
                long start = System.currentTimeMillis();
                text = ImageText.read(app, bitmap);
                Log.i(TAG, "read " + text.length() + " characters in " + (System.currentTimeMillis() - start) + " ms ("
                        + bitmap.getWidth() + "x" + bitmap.getHeight() + ")");
                bitmap.recycle();
            } catch (IOException | RuntimeException | LinkageError e) {
                Log.w(TAG, "scan text failed", e);
                text = null;
            }
            String found = text;
            main.post(() -> {
                dismiss();
                if (isFinishing()) return;
                if (found == null) {
                    Toast.makeText(this, "Couldn't read this picture.", Toast.LENGTH_SHORT).show();
                    finish();
                } else if (found.isEmpty()) {
                    Toast.makeText(this, "No text found.", Toast.LENGTH_SHORT).show();
                    finish();
                } else {
                    review(found);
                }
            });
        });
    }

    /** The text, editable, then Insert puts it where the user was typing (ScanText.insertWhenBack). */
    private void review(String text) {
        EditText field = new EditText(themed());
        field.setText(text);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        field.setMaxLines(12);
        field.setTextIsSelectable(true);
        FrameLayout frame = new FrameLayout(themed());
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(field);
        dialog = new AlertDialog.Builder(themed())
                .setTitle("Scan text")
                .setView(frame)
                .setPositiveButton("Insert", (d, w) -> {
                    ScanText.insertWhenBack(field.getText().toString());
                    finish();
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> finish())
                .setOnCancelListener(d -> finish())
                .show();
    }

    private void dismiss() {
        if (dialog != null && dialog.isShowing()) dialog.dismiss();
        dialog = null;
    }

    @Override
    protected void onDestroy() {
        dismiss();
        super.onDestroy();
    }
}
