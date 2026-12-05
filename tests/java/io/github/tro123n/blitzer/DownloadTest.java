package io.github.tro123n.blitzer;

import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.util.*;

public class DownloadTest {
    // Requests 20 ms apart and no request limit, unless a test sets one (BudgetTest).
    // Nothing goes online: every https request is answered by the fake server below (Conn), in every test.
    static {
        try {
            set("GAP_MS", 20L);
            set("BUDGET", 100_000);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        URL.setURLStreamHandlerFactory(p -> "https".equals(p) || "http".equals(p) ? new URLStreamHandler() {
            protected URLConnection openConnection(URL u) { return new Conn(u); }
        } : null);
    }
    /** The server cannot be reached: every request fails, what is kept stays as it is. */
    static volatile boolean OFFLINE;
    /** The next this many requests fail (a dead spot on the way). */
    static final java.util.concurrent.atomic.AtomicInteger FAIL_NEXT = new java.util.concurrent.atomic.AtomicInteger();

    static final List<String> URLS = Collections.synchronizedList(new ArrayList<>());
    static final List<Map<String, Object>> POINTS = Collections.synchronizedList(new ArrayList<>());
    static int LIMIT = 40;
    static volatile boolean TOO_MANY;

    static Map<String, Object> pt(String id, double lat, double lng, String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id); m.put("lat", String.valueOf(lat)); m.put("lng", String.valueOf(lng)); m.put("type", type); m.put("vmax", "50");
        return m;
    }

    static String answer(String url) {
        URLS.add(url);
        String q = url.substring(url.indexOf('?') + 1);
        Set<String> types = new HashSet<>(); double[] box = new double[4];
        for (String kv : q.split("&")) {
            String[] p = kv.split("=", 2);
            if (p[0].equals("type")) types.addAll(Arrays.asList(p[1].split(",")));
            if (p[0].equals("box")) { String[] b = p[1].split(","); for (int i = 0; i < 4; i++) box[i] = Double.parseDouble(b[i]); }
        }
        List<Map<String, Object>> sel = new ArrayList<>();
        synchronized (POINTS) {
            for (Map<String, Object> m : POINTS) {
                double lat = Double.parseDouble((String) m.get("lat")), lng = Double.parseDouble((String) m.get("lng"));
                if (types.contains(m.get("type")) && lat >= box[0] && lat <= box[2] && lng >= box[1] && lng <= box[3]) sel.add(m);
            }
        }
        StringBuilder b = new StringBuilder("{\"pois\":");
        if (sel.isEmpty()) return b.append("null}").toString();
        List<String> out = new ArrayList<>();
        if (sel.size() <= LIMIT) {
            for (Map<String, Object> m : sel) out.add(json(m));
        } else {
            int G = 6;
            Map<Integer, List<Map<String, Object>>> cells = new HashMap<>();
            for (Map<String, Object> m : sel) {
                double lat = Double.parseDouble((String) m.get("lat")), lng = Double.parseDouble((String) m.get("lng"));
                int cy = (int) Math.min(G - 1, (lat - box[0]) / (box[2] - box[0]) * G), cx = (int) Math.min(G - 1, (lng - box[1]) / (box[3] - box[1]) * G);
                cells.computeIfAbsent(cy * G + cx, k -> new ArrayList<>()).add(m);
            }
            for (List<Map<String, Object>> c : cells.values()) {
                if (c.size() < 3) { for (Map<String, Object> m : c) out.add(json(m)); continue; }
                double la = 0, ln = 0;
                for (Map<String, Object> m : c) { la += Double.parseDouble((String) m.get("lat")); ln += Double.parseDouble((String) m.get("lng")); }
                out.add("{\"id\":\"g\",\"type\":\"1000\",\"counter\":" + c.size() + ",\"lat\":\"" + la / c.size() + "\",\"lng\":\"" + ln / c.size() + "\"}");
            }
        }
        return b.append('[').append(String.join(",", out)).append("]}").toString();
    }

    static String json(Map<String, Object> m) {
        StringBuilder b = new StringBuilder("{");
        for (Map.Entry<String, Object> e : m.entrySet()) {
            if (b.length() > 1) b.append(',');
            b.append('"').append(e.getKey()).append("\":");
            Object v = e.getValue();
            if (v instanceof String) b.append('"').append(((String) v).replace("\"", "\\\"")).append('"'); else b.append(v);
        }
        return b.append('}').toString();
    }

    static final class Conn extends HttpURLConnection {
        Conn(URL u) { super(u); }
        public void connect() {}
        public void disconnect() {}
        public boolean usingProxy() { return false; }
        public int getResponseCode() throws IOException {
            if (OFFLINE) throw new IOException("offline (test)");
            if (FAIL_NEXT.getAndUpdate(x -> x > 0 ? x - 1 : 0) > 0) throw new java.net.SocketTimeoutException("dropped (test)");
            if (TOO_MANY) { URLS.add(url.toString()); return 429; }
            return 200;
        }
        public String getHeaderField(String k) { return TOO_MANY && "Retry-After".equals(k) ? "90" : null; }
        public InputStream getInputStream() throws IOException { if (OFFLINE) throw new IOException("offline (test)"); return new ByteArrayInputStream(answer(url.toString()).getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }

    static Object get(String f) throws Exception { Field x = BlitzerDe.class.getDeclaredField(f); x.setAccessible(true); return x.get(null); }
    static void set(String f, Object v) throws Exception { Field x = BlitzerDe.class.getDeclaredField(f); x.setAccessible(true); x.set(null, v); }

    static void main(Runnable r) throws Exception {
        java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
        BlitzerDe.MAIN.post(() -> { try { r.run(); } finally { l.countDown(); } });
        l.await();
    }

    /** Waits until the queue is empty and the network thread idle. */
    static void settle() throws Exception {
        long t0 = System.currentTimeMillis();
        int quiet = 0;
        while (System.currentTimeMillis() - t0 < 300_000) {
            Thread.sleep(200);
            boolean draining; int q;
            Object QUEUE = get("QUEUE");
            synchronized (QUEUE) { draining = (Boolean) get("draining"); q = ((Collection<?>) QUEUE).size(); }
            if (!draining && q == 0) { if (++quiet >= 8) return; } else quiet = 0;
        }
        throw new RuntimeException("did not settle");
    }

    @SuppressWarnings("unchecked")
    static Set<String> stored(double s, double w, double n, double e) throws Exception {
        Set<String> ids = new TreeSet<>();
        for (String store : new String[]{"TILES", "HTILES"}) {
            Map<Long, List<BlitzerDe.Cam>> m = (Map<Long, List<BlitzerDe.Cam>>) get(store);
            for (List<BlitzerDe.Cam> l : m.values()) for (BlitzerDe.Cam c : l) {
                if (c.lat >= s && c.lat <= n && c.lng >= w && c.lng <= e) ids.add(c.code + ":" + Long.toString(c.id & ((1L << 62) - 1)));
            }
        }
        return ids;
    }

    static Set<String> truth(double s, double w, double n, double e, Set<String> types) {
        Set<String> ids = new TreeSet<>();
        synchronized (POINTS) {
            for (Map<String, Object> m : POINTS) {
                double lat = Double.parseDouble((String) m.get("lat")), lng = Double.parseDouble((String) m.get("lng"));
                if (types.contains(m.get("type")) && lat >= s && lat <= n && lng >= w && lng <= e) ids.add(m.get("type") + ":" + idOf((String) m.get("id")));
            }
        }
        return ids;
    }

    static String idOf(String raw) { try { return Long.toString(Long.parseLong(raw)); } catch (NumberFormatException e) { return Long.toString(((long) raw.hashCode()) & ((1L << 62) - 1)); } }
    static int fails = 0;
    static void check(String what, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + what); if (!ok) fails++; }

    public static void main(String[] args) throws Exception {
        android.util.Log.QUIET = true;
        Random rnd = new Random(7);
        int id = 1000;
        // Spread over 51.25..51.75 x 6.5..7.0: fixed and mobile cameras, roadworks, jams; a dense spot near 51.47, 6.78.
        String[] camTypes = {"1", "7", "107", "110", "ts"}, hazTypes = {"26", "20", "closure", "22"};
        for (int i = 0; i < 160; i++) POINTS.add(pt(String.valueOf(id++), 51.25 + rnd.nextDouble() * 0.5, 6.5 + rnd.nextDouble() * 0.5, camTypes[rnd.nextInt(camTypes.length)]));
        for (int i = 0; i < 160; i++) POINTS.add(pt(String.valueOf(id++), 51.25 + rnd.nextDouble() * 0.5, 6.5 + rnd.nextDouble() * 0.5, hazTypes[rnd.nextInt(hazTypes.length)]));
        for (int i = 0; i < 150; i++) POINTS.add(pt(String.valueOf(id++), 51.47 + rnd.nextGaussian() * 0.004, 6.78 + rnd.nextGaussian() * 0.006, rnd.nextBoolean() ? "26" : "107"));
        // A traffic message for the day after tomorrow, at the view.
        Map<String, Object> vwd = pt("D NW LMS-1", 51.481, 6.781, "vwd");
        vwd.put("reason", "A42 Baustelle, 1 rechter Fahrstreifen gesperrt, am 02.12.2099 von 07:00 Uhr bis 17:00 Uhr");
        POINTS.add(vwd);

        set("ON", true); set("LIVE", true); set("FOLLOW", true); set("MAP", false);
        // The map looks at Duisburg-Nord, city zoom.
        double lat = 51.48, lng = 6.78; float zoom = 14;
        double world = 256 * Math.pow(2, zoom);
        double lngSpan = 411.0 / world * 360, latSpan = 914.0 / world * 360 * Math.cos(Math.toRadians(lat));
        set("view", new BlitzerDe.View(lat, lng, zoom, 0, 0, latSpan, lngSpan, android.os.SystemClock.uptimeMillis()));
        main(() -> BlitzerDe.located(lat + 0.01, lng + 0.01));
        long t0 = System.currentTimeMillis();
        // The view's own box is the first request, answered within seconds.
        while (URLS.isEmpty() && System.currentTimeMillis() - t0 < 10_000) Thread.sleep(50);
        String first = URLS.isEmpty() ? "" : URLS.get(0);
        System.out.println("first request: " + first.replaceAll(".*box=", "box="));
        double hs = latSpan * 0.6, hw = lngSpan * 0.6;
        Set<String> all = new HashSet<>(Arrays.asList("0,1,2,3,4,5,6,7,ts,101,102,103,104,105,106,107,108,109,110,111,112,113,114,115,117,20,21,22,23,24,25,26,29,closure,vwd".split(",")));
        Thread.sleep(3000);
        Set<String> inView = truth(lat - hs, lng - hw, lat + hs, lng + hw, all);
        check("view loaded within " + (System.currentTimeMillis() - t0) / 1000 + " s: " + inView.size() + " points", stored(lat - hs, lng - hw, lat + hs, lng + hw).containsAll(inView));
        settle();
        System.out.println("requests until settled: " + URLS.size());
        // Everything of the blocks around: the 2x2 squares of the view and around you.
        Set<String> blockTruth = truth(51.25, 6.5, 51.75, 7.0, all), blockStored = stored(51.25, 6.5, 51.75, 7.0);
        Set<String> missing = new TreeSet<>(blockTruth); missing.removeAll(blockStored);
        Set<String> extra = new TreeSet<>(blockStored); extra.removeAll(blockTruth);
        check("whole block: " + blockTruth.size() + " points, missing " + missing.size() + ", extra " + extra.size(), missing.isEmpty() && extra.isEmpty());
        if (!missing.isEmpty()) System.out.println("  missing: " + missing.stream().limit(10).collect(java.util.stream.Collectors.toList()));
        // The traffic message for 2099 is stored, but not shown.
        BlitzerDe.Cam msg = null;
        for (List<BlitzerDe.Cam> l : ((Map<Long, List<BlitzerDe.Cam>>) get("HTILES")).values()) for (BlitzerDe.Cam c : l) if ("vwd".equals(c.code)) msg = c;
        check("traffic message stored, not shown before it applies", msg != null && !BlitzerDe.shown(msg) && msg.from > 0);
        check("traffic message's name and symbol", msg != null && BlitzerDe.nameOf(msg).equals("Verkehrsmeldung") && BlitzerDe.emojiOf(msg).equals("🚧"));

        // Live: a mobile camera in view goes, a jam moves, a closure comes; one far away goes too (it must stay).
        Map<String, Object> goneCam = null, farCam = null, jam = null;
        synchronized (POINTS) {
            for (Map<String, Object> m : POINTS) {
                double la = Double.parseDouble((String) m.get("lat")), ln = Double.parseDouble((String) m.get("lng"));
                boolean in = Math.abs(la - lat) < hs * 0.8 && Math.abs(ln - lng) < hw * 0.8;
                if (in && goneCam == null && m.get("type").equals("1")) goneCam = m;
                if (!in && farCam == null && m.get("type").equals("1") && Math.abs(la - lat) > 0.15) farCam = m;
            }
        }
        if (goneCam == null) { goneCam = pt("777", lat + hs * 0.3, lng, "1"); POINTS.add(goneCam); main(BlitzerDe::refreshNow); settle(); }
        jam = pt("888", lat - hs * 0.5, lng + hw * 0.2, "20"); jam.put("info", "x"); POINTS.add(jam);
        main(BlitzerDe::refreshNow); settle();
        check("new jam shows", stored(lat - hs, lng - hw, lat + hs, lng + hw).contains("20:888"));
        POINTS.remove(goneCam);
        if (farCam != null) POINTS.remove(farCam);
        POINTS.remove(jam);
        Map<String, Object> jam2 = pt("889", lat + hs * 0.4, lng - hw * 0.3, "20"); POINTS.add(jam2);
        Map<String, Object> closure = pt("Duisburg_X_fwd", lat + hs * 0.1, lng + hw * 0.1, "closure"); POINTS.add(closure);
        int before = URLS.size();
        main(BlitzerDe::refreshNow); settle();
        Set<String> now = stored(lat - hs, lng - hw, lat + hs, lng + hw);
        // The button refreshes everything in view (fixed cameras and roadworks too), not only what comes and goes.
        check("refresh (everything in view) took " + (URLS.size() - before) + " requests", URLS.size() - before <= 30);
        check("gone camera removed", !now.contains("1:" + goneCam.get("id")));
        check("old jam removed, moved jam shows", !now.contains("20:888") && now.contains("20:889"));
        check("new closure shows", now.contains("closure:" + (long) ("Duisburg_X_fwd".hashCode())) || now.stream().anyMatch(x -> x.startsWith("closure:")));
        if (farCam != null) {
            double fl = Double.parseDouble((String) farCam.get("lat")), fg = Double.parseDouble((String) farCam.get("lng"));
            check("camera outside the refreshed boxes untouched", stored(fl - 1e-6, fg - 1e-6, fl + 1e-6, fg + 1e-6).contains("1:" + farCam.get("id")));
        }
        // The button's line.
        final String[] line = new String[1];
        main(() -> line[0] = BlitzerDe.loadLine());
        check("button line: " + line[0], line[0] != null && line[0].startsWith("✓"));
        final long[][] f = new long[1][];
        main(() -> f[0] = BlitzerDe.freshness());
        check("green \"aktuell\" right after a whole download", f[0][0] == BlitzerDe.FRESH_NOW);

        // Three minutes later, nothing new: no longer "aktuell", but the time of the oldest part.
        @SuppressWarnings("unchecked") Map<Long, Long> wholeAll = (Map<Long, Long>) get("WHOLE_ALL"), wholeLive = (Map<Long, Long>) get("WHOLE_LIVE");
        Map<Long, Long> keepAll = new HashMap<>(wholeAll), keepLive = new HashMap<>(wholeLive);
        for (Map.Entry<Long, Long> e : wholeAll.entrySet()) e.setValue(e.getValue() - 180_000L);
        for (Map.Entry<Long, Long> e : wholeLive.entrySet()) e.setValue(e.getValue() - 180_000L);
        main(() -> f[0] = BlitzerDe.freshness());
        check("three minutes old: \"Stand\", not \"aktuell\" (" + f[0][0] + ")", f[0][0] == BlitzerDe.FRESH_OLDER && System.currentTimeMillis() - f[0][1] >= 170_000L);
        // What comes and goes fresh, but everything else overdue: not "aktuell" either.
        for (Map.Entry<Long, Long> e : wholeLive.entrySet()) e.setValue(System.currentTimeMillis());
        for (Map.Entry<Long, Long> e : wholeAll.entrySet()) e.setValue(System.currentTimeMillis() - 30 * 60_000L);
        main(() -> f[0] = BlitzerDe.freshness());
        check("everything else overdue: not \"aktuell\" (" + f[0][0] + ")", f[0][0] != BlitzerDe.FRESH_NOW);
        // The refresh button then: everything is asked for again -- afterwards the time is the tap's, not half an hour ago.
        long tap = System.currentTimeMillis();
        main(BlitzerDe::refreshNow); settle();
        main(() -> f[0] = BlitzerDe.freshness());
        check("refreshed after half an hour: fresh, not the old time (" + f[0][0] + ", " + (f[0][1] - tap) + " ms)",
                (f[0][0] == BlitzerDe.FRESH_NOW || f[0][0] == BlitzerDe.FRESH_OLDER) && f[0][1] >= tap - 1000);
        wholeAll.clear(); wholeAll.putAll(keepAll); wholeLive.clear(); wholeLive.putAll(keepLive);

        // Offline: a refresh fails -- never "aktuell", and no "refreshed".
        OFFLINE = true;
        long tapped = System.currentTimeMillis();
        main(BlitzerDe::refreshNow);
        long t1 = System.currentTimeMillis();
        while (System.currentTimeMillis() - t1 < 15_000) {
            main(() -> f[0] = BlitzerDe.freshness());
            if (f[0][0] == BlitzerDe.FRESH_OFFLINE) break;
            Thread.sleep(100);
        }
        check("offline: says so (" + f[0][0] + ")", f[0][0] == BlitzerDe.FRESH_OFFLINE);
        final boolean[] refreshed = new boolean[1];
        main(() -> refreshed[0] = BlitzerDe.refreshedSince(tapped));
        check("offline: not refreshed", !refreshed[0]);
        OFFLINE = false;
        set("retryAt", 0L);

        // Too dense for Blitzer.de to list (groups left at the deepest box): "nicht alles geladen", never "aktuell".
        LIMIT = 1;
        for (int i = 0; i < 400; i++) POINTS.add(pt(String.valueOf(50_000 + i), lat + rnd.nextGaussian() * 0.002, lng + rnd.nextGaussian() * 0.002, "107"));
        wholeAll.clear(); wholeLive.clear();
        main(BlitzerDe::refreshNow); settle();
        main(() -> f[0] = BlitzerDe.freshness());
        check("groups left: not \"aktuell\" (" + f[0][0] + ")", f[0][0] != BlitzerDe.FRESH_NOW);

        // A dead spot on the way: two requests fail -- tried again in place, loaded anyway, never "offline".
        LIMIT = 40;
        FAIL_NEXT.set(2);
        Map<String, Object> late = pt("9901", lat + hs * 0.7, lng + hw * 0.7, "1");
        POINTS.add(late);
        long tap2 = System.currentTimeMillis();
        main(BlitzerDe::refreshNow); settle();
        main(() -> refreshed[0] = BlitzerDe.refreshedSince(tap2));
        check("two dropped requests: loaded anyway, refreshed, no failure left (failures " + get("failures") + ")",
                stored(lat - hs, lng - hw, lat + hs, lng + hw).contains("1:9901") && refreshed[0] && (Integer) get("failures") == 0 && FAIL_NEXT.get() == 0);

        // An empty answer where points were: kept once (a server hiccup must not wipe the pins), believed the second time.
        double bl = 52.52, bg = 13.40;
        set("view", new BlitzerDe.View(bl, bg, zoom, 0, 0, latSpan, lngSpan, android.os.SystemClock.uptimeMillis()));
        List<Map<String, Object>> four = new ArrayList<>();
        for (int i = 0; i < 4; i++) four.add(pt(String.valueOf(9800 + i), bl + (i - 1.5) * latSpan * 0.1, bg + (i - 1.5) * lngSpan * 0.1, "1"));
        POINTS.addAll(four);
        main(BlitzerDe::refreshNow); settle();
        double bs = latSpan * 0.5, bw = lngSpan * 0.5;
        check("four mobile cameras loaded", stored(bl - bs, bg - bw, bl + bs, bg + bw).containsAll(Arrays.asList("1:9800", "1:9801", "1:9802", "1:9803")));
        POINTS.removeAll(four);
        main(BlitzerDe::refreshNow); settle();
        check("answered empty once: they stay", stored(bl - bs, bg - bw, bl + bs, bg + bw).contains("1:9800"));
        main(BlitzerDe::refreshNow); settle();
        check("answered empty again: they go", !stored(bl - bs, bg - bw, bl + bs, bg + bw).contains("1:9800"));
        if (fails > 0) { String lt = BlitzerDe.logText(); System.out.println("LOG:\n" + lt.substring(Math.max(0, lt.length() - 6000))); System.out.println("in view: " + stored(lat - hs, lng - hw, lat + hs, lng + hw).contains("1:9901") + " refreshed " + refreshed[0]); for (String u : URLS.subList(Math.max(0, URLS.size() - 12), URLS.size())) System.out.println(u.replaceAll(".*type=[^&]*", "")); }
        System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
        System.exit(fails == 0 ? 0 : 1);
    }
}
