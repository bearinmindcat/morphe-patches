package io.github.tro123n.blitzer;

import java.util.Calendar;

/** BlitzerText: when the state traffic centres' messages apply, closure dates, symbols and delays. */
public class TextTest {
    static long at(int y, int mo, int d, int h, int mi) {
        Calendar c = Calendar.getInstance(BlitzerText.BERLIN);
        c.clear();
        c.set(y, mo - 1, d, h, mi);
        return c.getTimeInMillis();
    }

    /**
     * Every text the extension shows through BlitzerDe.t / f has its French (Fr), with the same placeholders; and no t()
     * is handed a text put together at run time (it would have no French) -- Report's kinds aside, which are in Fr.
     */
    static void frenchComplete() {
        java.io.File dir = new java.io.File("extensions/blitzer/src/main/java/io/github/tro123n/blitzer");
        java.io.File[] files = dir.listFiles((d, n) -> n.endsWith(".java") && !n.equals("Fr.java"));
        if (files == null) {
            DownloadTest.check("French: the sources are there to check", false);
            return;
        }
        java.util.List<String> missing = new java.util.ArrayList<>(), placeholders = new java.util.ArrayList<>(), built = new java.util.ArrayList<>();
        int checked = 0;
        java.util.regex.Pattern call = java.util.regex.Pattern.compile("(?<![A-Za-z0-9_])([tf])\\(");
        for (java.io.File f : files) {
            String src;
            try {
                src = new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            } catch (java.io.IOException e) {
                DownloadTest.check("French: read " + f.getName(), false);
                continue;
            }
            java.util.regex.Matcher m = call.matcher(src);
            while (m.find()) {
                int[] end = new int[1];
                String de = literals(src, m.end(), end);
                int line = src.substring(0, m.start()).split("\n", -1).length;
                if (de == null) {
                    // Not a literal: fine for the declarations, Report's kinds and anything not a call of ours.
                    String head = src.substring(m.end(), Math.min(src.length(), m.end() + 40));
                    boolean ours = src.startsWith("BlitzerDe.", Math.max(0, m.start() - 10)) || f.getName().equals("BlitzerDe.java");
                    if (ours && !head.startsWith("String de") && !head.startsWith("KINDS[") && !head.startsWith("k[1]") && !head.startsWith(")")
                            && !head.startsWith("de, en") && !head.startsWith("pattern")) built.add(f.getName() + ":" + line + " " + head.trim());
                    continue;
                }
                int j = end[0];
                if (j >= src.length() || src.charAt(j) != ',') continue;
                String en = literals(src, j + 1, end);
                if (en == null) continue;
                checked++;
                String fr = Fr.get(de);
                if (fr == null) {
                    missing.add(f.getName() + ":" + line + " " + de);
                } else if (!placeholders(de).equals(placeholders(fr))) {
                    placeholders.add(de + " -> " + fr);
                }
            }
        }
        for (String[] k : Report.KINDS) if (Fr.get(k[1]) == null) missing.add("Report.KINDS " + k[1]);
        DownloadTest.check("French: " + checked + " texts checked, none without French" + (missing.isEmpty() ? "" : ": " + missing), missing.isEmpty() && checked > 600);
        DownloadTest.check("French: the same placeholders" + (placeholders.isEmpty() ? "" : ": " + placeholders), placeholders.isEmpty());
        DownloadTest.check("French: no text put together for t()" + (built.isEmpty() ? "" : ": " + built), built.isEmpty());
    }

    private static String placeholders(String s) {
        java.util.List<String> out = new java.util.ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("%(\\d\\$)?[sd]").matcher(s);
        while (m.find()) out.add(m.group());
        java.util.Collections.sort(out);
        return out.toString();
    }

    /** The string literals joined by + from [i] (Java escapes read), or null when something else comes; [end][0]: after them. */
    private static String literals(String s, int i, int[] end) {
        StringBuilder out = new StringBuilder();
        int j = i;
        while (true) {
            while (j < s.length() && Character.isWhitespace(s.charAt(j))) j++;
            if (j >= s.length() || s.charAt(j) != '"') return null;
            int k = j + 1;
            while (s.charAt(k) != '"') {
                char c = s.charAt(k);
                if (c == '\\') {
                    char e = s.charAt(k + 1);
                    if (e == 'n') out.append('\n');
                    else if (e == 't') out.append('\t');
                    else if (e == 'u') {
                        out.append((char) Integer.parseInt(s.substring(k + 2, k + 6), 16));
                        k += 4;
                    } else out.append(e);
                    k += 2;
                } else {
                    out.append(c);
                    k++;
                }
            }
            j = k + 1;
            int m = j;
            while (m < s.length() && Character.isWhitespace(s.charAt(m))) m++;
            if (m < s.length() && s.charAt(m) == '+') {
                j = m + 1;
                continue;
            }
            end[0] = m;
            return out.toString();
        }
    }

    public static void main(String[] args) {
        long[] v = BlitzerText.validity("A42 Baustelle, 1 rechter Fahrstreifen gesperrt, am 02.12.2099 von 07:00 Uhr bis 17:00 Uhr");
        DownloadTest.check("one day, 07:00 to 17:00: from", v[0] == at(2099, 12, 2, 7, 0));
        DownloadTest.check("one day, 07:00 to 17:00: until", v[1] == at(2099, 12, 2, 17, 0));
        DownloadTest.check("not yet on 2 Dec 2099 06:00", !BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 6, 0)));
        DownloadTest.check("shows 30 min ahead (06:40)", BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 6, 40)));
        DownloadTest.check("applies at noon", BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 12, 0)));
        DownloadTest.check("over at 17:30", !BlitzerText.applies(v[0], v[1], v[2], v[3], at(2099, 12, 2, 17, 30)));

        long[] nightly = BlitzerText.validity("vom 01.12.2099 bis 05.12.2099, jeweils von 20:00 Uhr bis 05:00 Uhr");
        DownloadTest.check("nightly: a window over midnight", nightly[2] == 20 * 60 && nightly[3] == 5 * 60);
        DownloadTest.check("nightly: on at 23:00", BlitzerText.applies(nightly[0], nightly[1], nightly[2], nightly[3], at(2099, 12, 3, 23, 0)));
        DownloadTest.check("nightly: off at noon", !BlitzerText.applies(nightly[0], nightly[1], nightly[2], nightly[3], at(2099, 12, 3, 12, 0)));

        long[] until = BlitzerText.validity("Sperrung bis 15.12.2099 18:00 Uhr");
        DownloadTest.check("until a date and time", until[0] == 0 && until[1] == at(2099, 12, 15, 18, 0));
        long[] none = BlitzerText.validity("Vollgesperrt");
        DownloadTest.check("no dates: always", none[0] == 0 && none[1] == 0 && none[2] == -1 && BlitzerText.applies(none[0], none[1], none[2], none[3], at(2099, 1, 1, 0, 0)));

        DownloadTest.check("closure date, end of day", BlitzerText.date("2099-12-31", true) > BlitzerText.date("2099-12-31", false));
        DownloadTest.check("delay: 762 s is +12 Min. (whole minutes), under a minute nothing", BlitzerText.delay(762, true).equals("+12 Min.") && BlitzerText.delay(40, true).isEmpty());
        // French everywhere (menu, card, buttons, warnings, voice): every text translated.
        DownloadTest.check("French: all texts", Fr.size() >= 480 && "Langue".equals(Fr.get("Sprache")));
        frenchComplete();
        boolean german = BlitzerDe.GERMAN;
        BlitzerDe.GERMAN = true;
        Fr.ON = true;
        DownloadTest.check("French chosen: French", BlitzerDe.t("Sprache", "Language").equals("Langue"));
        DownloadTest.check("French: the voice says metres and 'Noch' in French", BlitzerDe.f("%s Metern", "%s metres", 400).equals("400 mètres")
                && BlitzerDe.t("Noch ", "").equals("Encore "));
        DownloadTest.check("French: the way a camera measures", BlitzerText.local("Richtung Köln").equals("direction Köln")
                && BlitzerText.local("beide Richtungen").equals("les deux sens") && BlitzerText.local("stadteinwärts").startsWith("vers "));
        DownloadTest.check("French: a jam's delay in minutes", BlitzerText.delay(762, true).equals("+12 min"));
        Fr.ON = false;
        DownloadTest.check("French not chosen: German", BlitzerDe.t("Sprache", "Language").equals("Sprache")
                && BlitzerText.local("Richtung Köln").equals("Richtung Köln") && BlitzerText.delay(762, true).equals("+12 Min."));
        BlitzerDe.GERMAN = false;
        DownloadTest.check("English: the way a camera measures in English", BlitzerText.local("Richtung Köln").equals("towards Köln")
                && BlitzerText.local("beide Richtungen").equals("both directions") && BlitzerText.local("stadtauswärts").equals("out of town"));
        BlitzerDe.GERMAN = german;
        System.out.println(DownloadTest.fails == 0 ? "ALL PASSED" : DownloadTest.fails + " FAILED");
        System.exit(DownloadTest.fails == 0 ? 0 : 1);
    }
}
