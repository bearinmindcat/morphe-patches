package org.ungoogled.samsungphone;

import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.RemoteException;
import android.provider.ContactsContract;
import android.util.Log;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Samsung's dialpad reads a contacts path only its own provider has to search by T9 (name) and number as you type,
 * and to list speed dial: "dialer_keypad/filter/<digits>" (and the Chinese pinyin variant,
 * "digit_name_lookup_chn/<digits>"), and "speeddial". Android's own contacts provider answers "Unknown URL" for all
 * three -- there being no column to learn and drop, ProviderCalls' usual fix does not apply. This plays T9/number
 * search itself, against Android's ordinary phone data (ContactsContract.CommonDataKinds.Phone), shaped to whatever
 * projection the caller asked for (ProviderCalls.shape leaves any column we did not fill in as null); speed dial
 * answers empty (nothing has been set through it here) instead of throwing.
 */
final class Dialpad {
    private static final String TAG = "UA";
    private static final String AUTHORITY = "com.android.contacts";

    private Dialpad() {
    }

    /** What ProviderCalls asks this to run the real phone-data query through (a ContentResolver or a client). */
    interface Query {
        Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) throws RemoteException;
    }

    private static final String[] PHONE_PROJECTION = {
            "contact_id", "display_name", "display_name_alt", "sort_key", "sort_key_alt", "starred", "photo_id",
            "lookup", "data1",
    };

    /**
     * The path segment naming one of these Samsung-only searches, or -1: "dialer_keypad" and "speeddial" hang off
     * Contacts.CONTENT_URI ("contacts/dialer_keypad/filter/<digits>", "contacts/speeddial"), so the keyword is the
     * SECOND segment, not the first; "digit_name_lookup_chn/<digits>" has no such prefix and is the first.
     */
    private static int keywordIndex(List<String> path) {
        for (int i = 0; i < path.size() && i < 2; i++) {
            String s = path.get(i);
            if ("dialer_keypad".equals(s) || "speeddial".equals(s) || "digit_name_lookup_chn".equals(s)) return i;
        }
        return -1;
    }

    /** Whether [uri] is one of these Samsung-only dialpad paths this answers itself. */
    static boolean handles(Uri uri) {
        if (uri == null || !AUTHORITY.equals(uri.getAuthority())) return false;
        return keywordIndex(uri.getPathSegments()) >= 0;
    }

    /** Samsung's T9 keypad digit for a letter (2=abc, 3=def, 4=ghi, 5=jkl, 6=mno, 7=pqrs, 8=tuv, 9=wxyz). */
    private static char digit(char c6) {
        switch (Character.toLowerCase(c6)) {
            case 'a': case 'b': case 'c': return '2';
            case 'd': case 'e': case 'f': return '3';
            case 'g': case 'h': case 'i': return '4';
            case 'j': case 'k': case 'l': return '5';
            case 'm': case 'n': case 'o': return '6';
            case 'p': case 'q': case 'r': case 's': return '7';
            case 't': case 'u': case 'v': return '8';
            case 'w': case 'x': case 'y': case 'z': return '9';
            default: return c6;
        }
    }

    /** [name] with its accents stripped and every letter run together as T9 digits (spaces, punctuation dropped). */
    private static String t9(String name) {
        if (name == null || name.isEmpty()) return "";
        String plain = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        StringBuilder out = new StringBuilder(plain.length());
        for (int i = 0; i < plain.length(); i++) {
            char c6 = plain.charAt(i);
            if (Character.isLetterOrDigit(c6)) out.append(digit(c6));
        }
        return out.toString();
    }

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

    /**
     * Whether [digits] matches [name]'s T9 key (the whole name run together, or any one word of it, so "Teste" alone
     * in "Teste Morphe" matches): a prefix normally, matching Samsung's "intermediate_name_search=false"; anywhere in
     * the key when [intermediate] (Samsung's "=true") is set.
     */
    private static boolean matchesName(String name, String digits, boolean intermediate) {
        if (name == null || name.isEmpty() || digits.isEmpty()) return false;
        if (matchesKey(t9(name), digits, intermediate)) return true;
        Matcher m = WORD.matcher(name);
        while (m.find()) {
            if (matchesKey(t9(m.group()), digits, intermediate)) return true;
        }
        return false;
    }

    private static boolean matchesKey(String key, String digits, boolean intermediate) {
        return intermediate ? key.contains(digits) : key.startsWith(digits);
    }

    /** Samsung's dialer_keypad/digit_name_lookup_chn T9+number search, or an empty speed-dial list. */
    static Cursor search(Query q, Uri uri, String[] projection) {
        String[] out = projection != null ? projection : PHONE_PROJECTION;
        List<String> path = uri.getPathSegments();
        int keyword = keywordIndex(path);
        if (keyword < 0 || "speeddial".equals(path.get(keyword))) return new MatrixCursor(out, 0);

        String digits = path.get(path.size() - 1);
        String numberDigits = digits.replaceAll("[^0-9*#+]", "");
        boolean intermediate = "true".equals(uri.getQueryParameter("intermediate_name_search"));
        int limit = 0;
        try {
            String l = uri.getQueryParameter("limit");
            if (l != null) limit = Integer.parseInt(l);
        } catch (NumberFormatException ignored) {
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        try (Cursor c6 = q.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, PHONE_PROJECTION, null, null, null)) {
            if (c6 != null) {
                int ciContactId = c6.getColumnIndex("contact_id");
                int ciName = c6.getColumnIndex("display_name");
                int ciNameAlt = c6.getColumnIndex("display_name_alt");
                int ciStarred = c6.getColumnIndex("starred");
                int ciPhotoId = c6.getColumnIndex("photo_id");
                int ciLookup = c6.getColumnIndex("lookup");
                int ciNumber = c6.getColumnIndex("data1");
                while (c6.moveToNext()) {
                    String name = ciName >= 0 ? c6.getString(ciName) : null;
                    String nameAlt = ciNameAlt >= 0 ? c6.getString(ciNameAlt) : null;
                    String number = ciNumber >= 0 ? c6.getString(ciNumber) : null;
                    String numberPlain = number == null ? "" : number.replaceAll("[^0-9*#+]", "");
                    boolean nameMatch = matchesName(name, digits, intermediate) || matchesName(nameAlt, digits, intermediate);
                    boolean numberMatch = !numberDigits.isEmpty() && numberPlain.contains(numberDigits);
                    if (!nameMatch && !numberMatch) continue;
                    rows.add(row(ciContactId >= 0 ? c6.getLong(ciContactId) : 0, name, nameAlt, number,
                            ciStarred >= 0 && c6.getInt(ciStarred) != 0, ciPhotoId >= 0 ? c6.getLong(ciPhotoId) : 0,
                            ciLookup >= 0 ? c6.getString(ciLookup) : null));
                }
            }
        } catch (RuntimeException | RemoteException e) {
            Log.w(TAG, "dialpad search failed: " + uri + ": " + e);
        }

        Collections.sort(rows, Comparator
                .comparing((Map<String, Object> r) -> !Boolean.TRUE.equals(r.get("starred")))
                .thenComparing(r -> String.valueOf(r.get("display_name")), String.CASE_INSENSITIVE_ORDER));
        if (limit > 0 && rows.size() > limit) rows = rows.subList(0, limit);

        MatrixCursor result = new MatrixCursor(out, rows.size());
        for (Map<String, Object> r : rows) {
            Object[] values = new Object[out.length];
            for (int i = 0; i < out.length; i++) values[i] = r.get(out[i]);
            result.addRow(values);
        }
        return result;
    }

    private static Map<String, Object> row(long contactId, String name, String nameAlt, String number,
            boolean starred, long photoId, String lookup) {
        Map<String, Object> r = new HashMap<>();
        r.put("contact_id", contactId);
        r.put("_id", contactId);
        r.put("display_name", name);
        r.put("display_name_alt", nameAlt != null ? nameAlt : name);
        r.put("sort_key", name);
        r.put("sort_key_alt", nameAlt != null ? nameAlt : name);
        r.put("starred", starred);
        r.put("photo_id", photoId);
        r.put("lookup", lookup);
        r.put("data1", number);
        r.put("number", number);
        r.put("action_code", number);
        r.put("action_code_alt", number);
        r.put("action_code_type", 0);
        return r;
    }
}
