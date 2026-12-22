package com.oplus.util;

/** Generated stand-in (.github/scripts/coloros-standins): names and signatures OnePlus My Files uses, answering "absent" off ColorOS (no OPPO code). */
public class OplusChangeTextUtil {
    // issue #317: the generator's generic "absent" default for an unrecognised float-returning method is 0, which
    // is right for a count or a flag but not for a font SIZE -- g7.k.f/g/h (TextSizeUtil) passes this through to
    // TextView.setTextSize(PX, result) on EVERY TextView it caps for large-font accessibility (the rename / create
    // folder / compress-name dialog's EditText among them), so 0 made that text zero pixels tall: present in the
    // Editable (onTextChanged still fires with the real length) but invisible. p0 is the view's own already-set
    // size; answering it unchanged skips ColorOS's extra accessibility cap instead of zeroing the text out.
    public static float getSuitableFontSize(float p0, float p1, int p2) {
        return p0;
    }
}
