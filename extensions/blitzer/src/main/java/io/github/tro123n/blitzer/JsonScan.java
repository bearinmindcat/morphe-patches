package io.github.tro123n.blitzer;

import java.io.IOException;
import java.io.Reader;

/**
 * A small pull reader for JSON, one value at a time (no tree in memory): what Overpass sends for the roads can be
 * megabytes. Only well-formed input is expected; anything else throws an IOException.
 */
final class JsonScan {
    private final Reader in;
    private final char[] buf = new char[16384];
    private int pos, len;
    private final StringBuilder sb = new StringBuilder();

    JsonScan(Reader in) {
        this.in = in;
    }

    private int read() throws IOException {
        if (pos >= len) {
            len = in.read(buf, 0, buf.length);
            pos = 0;
            if (len <= 0) {
                len = 0;
                return -1;
            }
        }
        return buf[pos++];
    }

    /** The next character that is not white space, left unread; -1 at the end. */
    private int peek() throws IOException {
        while (true) {
            if (pos >= len) {
                len = in.read(buf, 0, buf.length);
                pos = 0;
                if (len <= 0) {
                    len = 0;
                    return -1;
                }
            }
            char c = buf[pos];
            if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
                pos++;
                continue;
            }
            return c;
        }
    }

    private void expect(char c) throws IOException {
        int got = peek();
        if (got != c) throw new IOException("JSON: '" + c + "' expected, got " + (got < 0 ? "the end" : "'" + (char) got + "'"));
        pos++;
    }

    void beginObject() throws IOException { expect('{'); }
    void endObject() throws IOException { expect('}'); }
    void beginArray() throws IOException { expect('['); }
    void endArray() throws IOException { expect(']'); }

    /** Another member or element follows (its comma read); false before the closing bracket. */
    boolean hasNext() throws IOException {
        int c = peek();
        if (c == ',') {
            pos++;
            return true;
        }
        if (c == '}' || c == ']') return false;
        if (c < 0) throw new IOException("JSON: unexpected end");
        return true;
    }

    String nextName() throws IOException {
        String s = nextString();
        expect(':');
        return s;
    }

    String nextString() throws IOException {
        expect('"');
        sb.setLength(0);
        while (true) {
            int c = read();
            if (c < 0) throw new IOException("JSON: unterminated string");
            if (c == '"') return sb.toString();
            if (c != '\\') {
                sb.append((char) c);
                continue;
            }
            int e = read();
            switch (e) {
                case 'n': sb.append('\n'); break;
                case 't': sb.append('\t'); break;
                case 'r': sb.append('\r'); break;
                case 'b': sb.append('\b'); break;
                case 'f': sb.append('\f'); break;
                case 'u': {
                    int v = 0;
                    for (int i = 0; i < 4; i++) {
                        int h = Character.digit(read(), 16);
                        if (h < 0) throw new IOException("JSON: bad \\u escape");
                        v = v * 16 + h;
                    }
                    sb.append((char) v);
                    break;
                }
                case -1: throw new IOException("JSON: unterminated string");
                default: sb.append((char) e);
            }
        }
    }

    /** A number, true, false or null as its text. */
    private String token() throws IOException {
        peek();
        sb.setLength(0);
        while (true) {
            if (pos >= len) {
                len = in.read(buf, 0, buf.length);
                pos = 0;
                if (len <= 0) {
                    len = 0;
                    break;
                }
            }
            char c = buf[pos];
            if ((c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '-' || c == '+' || c == '.') {
                sb.append(c);
                pos++;
            } else {
                break;
            }
        }
        if (sb.length() == 0) throw new IOException("JSON: value expected");
        return sb.toString();
    }

    double nextDouble() throws IOException {
        if (peek() == '"') return Double.parseDouble(nextString());
        return Double.parseDouble(token());
    }

    long nextLong() throws IOException {
        String t = peek() == '"' ? nextString() : token();
        try {
            return Long.parseLong(t);
        } catch (NumberFormatException e) {
            return (long) Double.parseDouble(t);
        }
    }

    /** A string, or the text of a number or of true / false / null. */
    String nextText() throws IOException {
        return peek() == '"' ? nextString() : token();
    }

    boolean nextIsArray() throws IOException { return peek() == '['; }
    boolean nextIsObject() throws IOException { return peek() == '{'; }

    void skipValue() throws IOException {
        int c = peek();
        if (c == '{') {
            beginObject();
            while (hasNext()) {
                nextName();
                skipValue();
            }
            endObject();
        } else if (c == '[') {
            beginArray();
            while (hasNext()) skipValue();
            endArray();
        } else if (c == '"') {
            nextString();
        } else {
            token();
        }
    }
}
