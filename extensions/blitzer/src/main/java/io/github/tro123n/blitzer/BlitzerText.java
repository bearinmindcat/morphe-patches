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
        Matcher t = Pattern.compile("[T ](\\d{2}):(\\d{2})").matcher(s);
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
            Calendar cal = Calendar.getInstance(BERLIN, Locale.ROOT);
            cal.setTimeInMillis(now + LEAD_MS);
            int lead = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            cal.setTimeInMillis(now);
            int t = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
            return within(t, dayFrom, dayUntil) || within(lead, dayFrom, dayUntil);
        }
        return true;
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
    static String delay(int seconds, boolean german) {
        if (seconds < 60) return "";
        return "+" + seconds / 60 + (german ? " Min." : " min");
    }
}
