package com.oplus.os;

/** Generated stand-in (.github/scripts/coloros-standins): names and signatures OnePlus Documents uses, answering "absent" off ColorOS (no OPPO code). */
public class OplusUsbEnvironment {
    public static java.lang.String getExternalPath(android.content.Context p0) {
        return org.ungoogled.colorosdocuments.ColorOS.externalSdPath(p0);
    }
    public static java.lang.String getInternalPath(android.content.Context p0) {
        return android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
    }
    public static java.util.List getOtgPath(android.content.Context p0) {
        return new java.util.ArrayList<>();
    }
}
