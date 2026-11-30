package android.text;
public final class TextUtils {
    public static String join(CharSequence d, Iterable<?> tokens) { StringBuilder b = new StringBuilder(); for (Object o : tokens) { if (b.length() > 0) b.append(d); b.append(o); } return b.toString(); }
    public static String join(CharSequence d, Object[] tokens) { return join(d, java.util.Arrays.asList(tokens)); }
    public static boolean isEmpty(CharSequence s) { return s == null || s.length() == 0; }
}
