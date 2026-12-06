package io.github.tro123n.blitzer;

/**
 * An SVG path's data ("M479.5-267q72.5 0 121.5-49t49-121.5 ... Z") read into absolute moves, lines, curves and closes,
 * handed to a [Sink] -- for Glyph, which turns them into Android's Path. No Android here: tested on the JVM.
 *
 * Reads what Material Symbols use (M L H V Q T C S Z, each also relative), numbers as SVG writes them ("-.5.5" is
 * -0.5 and 0.5, "1e-3"), and repeated arguments after one command letter (after a move, further pairs are lines).
 * An arc (A) is drawn as a straight line to its end point: none of the card's symbols has one.
 */
final class SvgPath {
    private SvgPath() {}

    /** Where the path's pieces go, in absolute coordinates. */
    interface Sink {
        void moveTo(float x, float y);

        void lineTo(float x, float y);

        void quadTo(float x1, float y1, float x, float y);

        void cubicTo(float x1, float y1, float x2, float y2, float x, float y);

        void close();
    }

    /** Reads [d] into [sink]; false when something in it could not be read (what came before it is drawn). */
    static boolean parse(String d, Sink sink) {
        Reader r = new Reader(d == null ? "" : d);
        float x = 0, y = 0, startX = 0, startY = 0;
        // The last control point, for S and T (which mirror it); NaN when the command before was no curve of that kind.
        float cubicX = Float.NaN, cubicY = Float.NaN, quadX = Float.NaN, quadY = Float.NaN;
        char cmd = 0;
        while (true) {
            r.skipSpace();
            if (r.end()) return true;
            char c = r.peek();
            if (Character.isLetter(c)) {
                cmd = c;
                r.pos++;
                if (cmd == 'Z' || cmd == 'z') {
                    sink.close();
                    x = startX;
                    y = startY;
                    cubicX = quadX = Float.NaN;
                    continue;
                }
            } else if (cmd == 0) {
                return false;   // numbers before any command
            }
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? x : 0, oy = rel ? y : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M': {
                    float nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    sink.moveTo(nx, ny);
                    x = startX = nx;
                    y = startY = ny;
                    // Further pairs after a move are lines.
                    cmd = rel ? 'l' : 'L';
                    cubicX = quadX = Float.NaN;
                    break;
                }
                case 'L': {
                    float nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    sink.lineTo(nx, ny);
                    x = nx;
                    y = ny;
                    cubicX = quadX = Float.NaN;
                    break;
                }
                case 'H': {
                    float nx = r.number() + ox;
                    if (r.bad) return false;
                    sink.lineTo(nx, y);
                    x = nx;
                    cubicX = quadX = Float.NaN;
                    break;
                }
                case 'V': {
                    float ny = r.number() + oy;
                    if (r.bad) return false;
                    sink.lineTo(x, ny);
                    y = ny;
                    cubicX = quadX = Float.NaN;
                    break;
                }
                case 'Q': {
                    float x1 = r.number() + ox, y1 = r.number() + oy, nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    sink.quadTo(x1, y1, nx, ny);
                    quadX = x1;
                    quadY = y1;
                    cubicX = Float.NaN;
                    x = nx;
                    y = ny;
                    break;
                }
                case 'T': {
                    float nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    // The control point mirrored from the last quadratic one (none before: the current point).
                    float x1 = Float.isNaN(quadX) ? x : 2 * x - quadX, y1 = Float.isNaN(quadX) ? y : 2 * y - quadY;
                    sink.quadTo(x1, y1, nx, ny);
                    quadX = x1;
                    quadY = y1;
                    cubicX = Float.NaN;
                    x = nx;
                    y = ny;
                    break;
                }
                case 'C': {
                    float x1 = r.number() + ox, y1 = r.number() + oy, x2 = r.number() + ox, y2 = r.number() + oy;
                    float nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    sink.cubicTo(x1, y1, x2, y2, nx, ny);
                    cubicX = x2;
                    cubicY = y2;
                    quadX = Float.NaN;
                    x = nx;
                    y = ny;
                    break;
                }
                case 'S': {
                    float x2 = r.number() + ox, y2 = r.number() + oy, nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    float x1 = Float.isNaN(cubicX) ? x : 2 * x - cubicX, y1 = Float.isNaN(cubicX) ? y : 2 * y - cubicY;
                    sink.cubicTo(x1, y1, x2, y2, nx, ny);
                    cubicX = x2;
                    cubicY = y2;
                    quadX = Float.NaN;
                    x = nx;
                    y = ny;
                    break;
                }
                case 'A': {
                    // rx ry rotation large-arc sweep x y: the end point only (see above).
                    for (int i = 0; i < 5; i++) r.number();
                    float nx = r.number() + ox, ny = r.number() + oy;
                    if (r.bad) return false;
                    sink.lineTo(nx, ny);
                    x = nx;
                    y = ny;
                    cubicX = quadX = Float.NaN;
                    break;
                }
                default:
                    return false;
            }
        }
    }

    /** The path data, one number at a time. */
    private static final class Reader {
        final String s;
        int pos;
        boolean bad;

        Reader(String s) {
            this.s = s;
        }

        boolean end() {
            return pos >= s.length();
        }

        char peek() {
            return s.charAt(pos);
        }

        void skipSpace() {
            while (pos < s.length() && (Character.isWhitespace(s.charAt(pos)) || s.charAt(pos) == ',')) pos++;
        }

        /** The next number; on none, bad is set (and 0 returned). */
        float number() {
            skipSpace();
            int start = pos;
            if (pos < s.length() && (s.charAt(pos) == '-' || s.charAt(pos) == '+')) pos++;
            boolean dot = false, digits = false;
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c >= '0' && c <= '9') {
                    digits = true;
                    pos++;
                } else if (c == '.' && !dot) {
                    dot = true;
                    pos++;
                } else {
                    break;
                }
            }
            // An exponent: "1e-3", "2E+2".
            if (digits && pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                int save = pos;
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '-' || s.charAt(pos) == '+')) pos++;
                int expStart = pos;
                while (pos < s.length() && Character.isDigit(s.charAt(pos))) pos++;
                if (pos == expStart) pos = save;   // an "e" with no digits after it is not part of the number
            }
            if (!digits) {
                bad = true;
                return 0;
            }
            try {
                return Float.parseFloat(s.substring(start, pos));
            } catch (NumberFormatException e) {
                bad = true;
                return 0;
            }
        }
    }
}
