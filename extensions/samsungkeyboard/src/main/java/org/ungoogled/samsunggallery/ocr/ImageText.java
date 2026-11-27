package org.ungoogled.samsunggallery.ocr;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Process;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Samsung Gallery's "Extract text" engine (PP-OCRv5 run by ncnn in libgallerynn.so), used by the keyboard's Scan text.
 * Ncnn, TextReader and Models in this package are the Gallery extension's files, unchanged (the library's JNI names
 * are bound to Ncnn's name): keep them in step with extensions/samsunggallery.
 */
public final class ImageText {
    /** Longest side the detector works at, as in Gallery. */
    private static final int READ_SIDE = 960;
    public static final int DOWNLOAD_MEGABYTES = Models.MEGABYTES;

    private static final Object ENGINE = new Object();
    private static TextReader reader;

    private ImageText() {
    }

    /** Whether the model files are downloaded and verified. */
    public static boolean ready(Context context) {
        return Models.ready(context);
    }

    /** Downloads the model files (SHA-256 checked); only after the user allowed it. Worker thread. */
    public static boolean download(Context context) {
        return Models.download(context);
    }

    /**
     * The text in a picture: lines top to bottom, lines side by side on one row joined by a space. Empty when none was
     * found. Worker thread.
     */
    public static String read(Context context, Bitmap picture) throws IOException {
        TextReader r = reader(context);
        int priority = Process.getThreadPriority(Process.myTid());
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
        try {
            return join(r.read(picture, READ_SIDE));
        } finally {
            Process.setThreadPriority(priority);
        }
    }

    private static TextReader reader(Context context) throws IOException {
        synchronized (ENGINE) {
            if (reader != null) return reader;
            String[] dictionary = new String(Files.readAllBytes(Models.file(context, Models.DICTIONARY).toPath()),
                    StandardCharsets.UTF_8).split("\n");
            long handle = Ncnn.open(path(context, Models.DET_PARAM), path(context, Models.DET_MODEL),
                    path(context, Models.REC_PARAM), path(context, Models.REC_MODEL), 0);
            if (handle == 0) throw new IOException("the text recognizer did not load");
            reader = new TextReader(handle, dictionary);
            return reader;
        }
    }

    private static String path(Context context, String name) {
        return Models.file(context, name).getAbsolutePath();
    }

    private static float top(float[] q) {
        return Math.min(Math.min(q[1], q[3]), Math.min(q[5], q[7]));
    }

    private static float bottom(float[] q) {
        return Math.max(Math.max(q[1], q[3]), Math.max(q[5], q[7]));
    }

    private static float left(float[] q) {
        return Math.min(Math.min(q[0], q[2]), Math.min(q[4], q[6]));
    }

    /** Rows: a line joins the row above when their middles are within half a line's height. */
    private static String join(List<TextReader.Line> lines) {
        List<TextReader.Line> sorted = new ArrayList<>(lines);
        Collections.sort(sorted, (a, b) -> Float.compare(top(a.quad) + bottom(a.quad), top(b.quad) + bottom(b.quad)));
        StringBuilder text = new StringBuilder();
        List<TextReader.Line> row = new ArrayList<>();
        float rowMiddle = 0;
        float rowHeight = 0;
        for (TextReader.Line line : sorted) {
            if (line.text.trim().isEmpty()) continue;
            float middle = (top(line.quad) + bottom(line.quad)) / 2;
            float height = bottom(line.quad) - top(line.quad);
            if (!row.isEmpty() && Math.abs(middle - rowMiddle) > Math.max(height, rowHeight) / 2) {
                append(text, row);
                row.clear();
            }
            if (row.isEmpty()) {
                rowMiddle = middle;
                rowHeight = height;
            }
            row.add(line);
        }
        append(text, row);
        return text.toString().trim();
    }

    private static void append(StringBuilder text, List<TextReader.Line> row) {
        if (row.isEmpty()) return;
        Collections.sort(row, (a, b) -> Float.compare(left(a.quad), left(b.quad)));
        StringBuilder line = new StringBuilder();
        for (TextReader.Line l : row) {
            if (line.length() > 0) line.append(' ');
            line.append(l.text.trim());
        }
        text.append(line).append('\n');
    }
}
