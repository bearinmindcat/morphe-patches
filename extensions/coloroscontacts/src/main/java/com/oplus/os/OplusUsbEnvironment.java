package com.oplus.os;

/** Generated stand-in (.github/scripts/coloros-standins): names and signatures OnePlus Contacts uses, answering "absent" off ColorOS (no OPPO code). */
public class OplusUsbEnvironment {
    public static java.lang.String getExternalPath(android.content.Context p0) {
        return org.ungoogled.coloroscontacts.ColorOS.externalSdPath(p0);
    }
    public static java.lang.String getInternalPath(android.content.Context p0) {
        return android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
    }
}
