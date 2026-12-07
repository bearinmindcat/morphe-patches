package io.github.tro123n.blitzer;

import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reading Blitzer.de's words, without anything of Android (so it can be tested on its own):
 *
 *  - when a traffic message applies: the state traffic centres' messages ("vwd") say it only in their text,
 *    "... am 02.12.2026 von 07:00 Uhr bis 17:00 Uhr", "... bis 15.12.2026 18:00 Uhr", "... vom 01.12.2026 bis
 *    05.12.2026, jeweils von 20:00 Uhr bis 05:00 Uhr"; Blitzer.de's app shows one only while it applies;
 *  - a closure's dates ("2026-12-31");
 *  - the symbol a traffic message is about: an accident, a jam, roadworks, a closure ...
 */
final class BlitzerText {
    private BlitzerText() {}

    static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");
    /** A message shows this long before it applies. */
    static final long LEAD_MS = 30 * 60_000L;

    private static final Pattern TOKEN = Pattern.compile(
            "(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})"          // a date: 02.12.2026
            + "|(\\d{1,2}):(\\d{2})"                      // a time: 07:00
            + "|(?<![\\p{L}])(bis|jeweils|täglich|ab|vom|am)(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /**
     * When the text says its message applies: {from, until, dayFrom, dayUntil} -- from and until in ms (0: not
     * said), dayFrom and dayUntil a daily window in minutes after midnight (-1: none), Berlin time.
     */
    static long[] validity(String text) {
        long[] out = {0, 0, -1, -1};
        if (text == null || text.isEmpty()) return out;
        long fromDate = -1, untilDate = -1;
        int fromTime = -1, untilTime = -1, dayFrom = -1, dayUntil = -1;
        boolean bis = false, daily = false, dailyBis = false, ab = false, dayWord = false;
        Matcher m = TOKEN.matcher(text);
        while (m.find()) {
            if (m.group(1) != null) {
                long d = day(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(1)));
                if (d < 0) continue;
                if (daily) continue;   // "jeweils" comes after the dates; a date after it is not expected
                if (!bis) {
                    if (fromDate < 0) fromDate = d;
                    else if (untilDate < 0 && d > fromDate) untilDate = d;   // "01.12.2026 und 02.12.2026"
                } else {
                    untilDate = d;
                }
            } else if (m.group(4) != null) {
                int h = Integer.parseInt(m.group(4)), min = Integer.parseInt(m.group(5));
                if (h > 24 || min > 59) continue;
                int t = Math.min(24 * 60 - 1, h * 60 + min);
                if (daily) {
                    if (!dailyBis && dayFrom < 0) dayFrom = t;
                    else if (dailyBis && dayUntil < 0) dayUntil = t;
                } else if (!bis) {
                    if (fromTime < 0) fromTime = t;
                } else if (untilTime < 0) {
                    untilTime = t;
                }
            } else {
                String w = m.group(6).toLowerCase(Locale.ROOT);
                switch (w) {
                    case "bis":
                        if (daily) dailyBis = true;
                        else bis = true;
                        break;
                    case "jeweils":
                    case "täglich":
                        daily = true;
                        dailyBis = false;
                        break;
                    case "ab":
                        if (!bis && !daily) ab = true;
                        break;
                    case "am":
                        if (!bis && !daily) dayWord = true;
                        break;
                    default:
                        break;
                }
            }
        }
        if (daily && dayFrom >= 0 && dayUntil >= 0) {
            out[2] = dayFrom;
            out[3] = dayUntil;
        }
        if (fromDate < 0 && untilDate < 0) {
            // No date: "täglich von 20:00 Uhr bis 05:00 Uhr", or "von 07:00 Uhr bis 17:00 Uhr" for today.
            if (out[2] < 0 && fromTime >= 0 && untilTime >= 0) {
                out[2] = fromTime;
                out[3] = untilTime;
            }
            return out;
        }
        if (fromDate >= 0) out[0] = fromDate + (fromTime >= 0 ? fromTime : 0) * 60_000L;
        if (untilDate < 0 && fromDate >= 0 && untilTime >= 0) {
            // "am 02.12.2026 von 07:00 Uhr bis 17:00 Uhr": that day, past midnight into the next.
            untilDate = untilTime <= Math.max(0, fromTime) ? fromDate + 24 * 3600_000L : fromDate;
        }
        if (untilDate < 0 && fromDate >= 0 && !ab && (dayWord || !bis)) {
            // "am 02.12.2026", a day without times: all of it; "ab 01.12.2026": no end.
            untilDate = fromDate;
        }
        if (untilDate >= 0) {
            long until = untilDate + (untilTime >= 0 ? untilTime : 24 * 60 - 1) * 60_000L;
            if (out[0] > 0 && until <= out[0]) until = out[0] + 24 * 3600_000L - 60_000L;
            out[1] = until;
        }
        return out;
    }

    /** A closure's date ("2026-12-31", or with a time) as ms, Berlin time; [end]: the end of that day. 0 when it does not read. */
    static long date(String s, boolean end) {
        if (s == null) return 0;
        s = s.trim();
        if (!s.matches("\\d{4}-\\d{2}-\\d{2}.*")) return 0;
        long d = day(Integer.parseInt(s.substring(0, 4)), Integer.parseInt(s.substring(5, 7)), Integer.parseInt(s.substring(8, 10)));
        if (d < 0) return 0;
        Matcher t = CLOCK.matcher(s);
        if (t.find()) {
            int min = Integer.parseInt(t.group(1)) * 60 + Integer.parseInt(t.group(2));
            if (min > 0 || !end) return d + min * 60_000L;
        }
        return end ? d + 24 * 3600_000L - 1000 : d;
    }

    /** Whether something with these times applies at [now] (or will within half an hour); what does not say, always. */
    static boolean applies(long from, long until, long dayFrom, long dayUntil, long now) {
        if (from > 0 && now < from - LEAD_MS) return false;
        if (until > 0 && now > until) return false;
        if (dayFrom >= 0 && dayUntil >= 0) {
            int lead = minuteOfDay(now + LEAD_MS), t = minuteOfDay(now);
            return within(t, dayFrom, dayUntil) || within(lead, dayFrom, dayUntil);
        }
        return true;
    }

    /**
     * The minute of the day (0 to 1439) in Berlin at [ms] -- what a Calendar in Berlin's zone says (summer time
     * included), without making one: this is asked for every closure and roadworks along a route, at every update.
     */
    static int minuteOfDay(long ms) {
        long local = ms + BERLIN.getOffset(ms);
        long minutes = local / 60_000L;
        if (local % 60_000L < 0) minutes--;   // before 1970: down, not towards 0
        long m = minutes % 1440L;
        return (int) (m < 0 ? m + 1440L : m);
    }

    private static boolean within(int t, long from, long until) {
        return from <= until ? t >= from && t <= until : t >= from || t <= until;   // past midnight: 20:00 to 05:00
    }

    /** Midnight of a day, Berlin time, in ms; -1 when it is no date. */
    private static long day(int year, int month, int day) {
        if (year < 2000 || year > 2100 || month < 1 || month > 12 || day < 1 || day > 31) return -1;
        Calendar cal = Calendar.getInstance(BERLIN, Locale.ROOT);
        cal.clear();
        cal.set(year, month - 1, day, 0, 0, 0);
        return cal.getTimeInMillis();
    }

    /**
     * The symbol of a traffic message, from what it is about: a wrong-way driver, an accident, a closure, a jam,
     * roadworks, something on the road, ice, fog, a broken-down vehicle; else a warning sign.
     */
    static String trafficSymbol(String text) {
        String s = text == null ? "" : text.toLowerCase(Locale.GERMAN);
        if (s.contains("falschfahrer") || s.contains("geisterfahrer")) return "⛔";
        if (s.contains("unfall")) return "💥";
        boolean lane = s.contains("fahrstreifen") || s.contains("verengt") || s.contains("spur");
        if (s.contains("vollsperrung") || s.contains("vollgesperrt") || (!lane && s.contains("gesperrt"))) return "⛔";
        if (s.contains("stau") || s.contains("stockend")) return "🚗";
        if (s.contains("baustelle") || s.contains("bauarbeiten") || s.contains("arbeiten") || lane) return "🚧";
        if (s.contains("gegenst") || s.contains("hindernis") || s.contains("tiere") || s.contains("personen")) return "⚠️";
        if (s.contains("glätte") || s.contains("glatteis") || s.contains("schnee")) return "🧊";
        if (s.contains("nebel") || s.contains("sicht")) return "🌫️";
        if (s.contains("liegengeblieben") || s.contains("panne")) return "🔧";
        return "⚠️";
    }

    /** "+12 Min." for a jam's delay in seconds (whole minutes, as Blitzer.de's app shows it); "" under a minute. */
    /** "Richtung Zentrum", "Fahrtrichtung Köln", "stadteinwärts", "in beide Richtungen" in a camera's description. */
    private static final Pattern CLOCK = Pattern.compile("[T ](\\d{2}):(\\d{2})");
    private static final Pattern DIRECTION = Pattern.compile(
            "(?<![\\p{L}])(?:fahrt)?richtung:?\\s+([^,;.()\\n]{2,40})"
            + "|(?<![\\p{L}])(stadt|orts|land)(ein|aus)w(?:ä|ae)rts(?![\\p{L}])"
            + "|(?<![\\p{L}])(?:in\\s+)?beide(?:n)?\\s+richtungen(?![\\p{L}])",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    /** The small words of a place's name ("Frankfurt am Main"), and runs of blanks: compiled once. */
    private static final Pattern SMALL_WORD = Pattern.compile("am|an|der|im|ob|a\\.|d\\.|i\\.");
    private static final Pattern BLANKS = Pattern.compile("\\s+");

    /**
     * Which way a camera measures, as Blitzer.de's description says it: "Richtung Zentrum", "stadteinwärts", "beide
     * Richtungen"; "" when it says nothing (Blitzer.de gives no direction otherwise: no warning is left out for it).
     */
    static String direction(String text) {
        if (text == null || text.isEmpty()) return "";
        Matcher m = DIRECTION.matcher(text);
        if (!m.find()) return "";
        if (m.group(1) != null) {
            String where = BLANKS.matcher(m.group(1).trim()).replaceAll(" ");
            // The place's name only, up to 4 words: "Richtung Zentrum hinter der Brücke" -> "Richtung Zentrum",
            // "Richtung Frankfurt am Main" whole.
            String[] words = where.split(" ");
            java.util.List<String> kept = new java.util.ArrayList<>();
            for (int i = 0; i < words.length && kept.size() < 5; i++) {
                String w = words[i];
                if (w.isEmpty()) continue;
                // Small words of a place's name ("Frankfurt am Main", "Halle an der Saale", "Freiburg im Breisgau").
                boolean small = SMALL_WORD.matcher(w).matches();
                if (i > 0 && Character.isLowerCase(w.charAt(0)) && !small) break;
                kept.add(w);
            }
            while (!kept.isEmpty() && SMALL_WORD.matcher(kept.get(kept.size() - 1)).matches()) kept.remove(kept.size() - 1);
            return kept.isEmpty() ? "" : "Richtung " + String.join(" ", kept);
        }
        if (m.group(2) != null) {
            String place = m.group(2).toLowerCase(Locale.ROOT);
            return place + m.group(3).toLowerCase(Locale.ROOT) + "wärts";
        }
        return "beide Richtungen";
    }

    static String delay(int seconds, boolean german) {
        if (seconds < 60) return "";
        return "+" + seconds / 60 + (german && !Fr.ON ? " Min." : " min");
    }

    /** [way] (from direction(), German) in the language chosen: French reads "Direction Köln", "les deux sens", ... */
    static String local(String way) {
        if (way == null || way.isEmpty()) return way;
        if (!Fr.ON && !BlitzerDe.GERMAN) {
            // English: not the German words of Blitzer.de's description.
            if (way.startsWith("Richtung ")) return "towards " + way.substring(9);
            switch (way) {
                case "beide Richtungen": return "both directions";
                case "stadteinwärts": case "orteinwärts": case "ortseinwärts": return "into town";
                case "stadtauswärts": case "ortsauswärts": return "out of town";
                case "landeinwärts": return "inland";
                case "landauswärts": return "outwards";
                default: return way;
            }
        }
        if (!Fr.ON) return way;
        if (way.startsWith("Richtung ")) return "direction " + way.substring(9);
        switch (way) {
            case "beide Richtungen": return "les deux sens";
            case "stadteinwärts": return "vers le centre-ville";
            case "stadtauswärts": return "vers l’extérieur de la ville";
            case "orteinwärts": case "ortseinwärts": return "vers le centre de la localité";
            case "ortsauswärts": return "vers la sortie de la localité";
            case "landeinwärts": return "vers l’intérieur du pays";
            case "landauswärts": return "vers l’extérieur du pays";
            default: return way;
        }
    }
}
