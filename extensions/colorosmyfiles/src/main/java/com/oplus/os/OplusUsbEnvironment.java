package com.oplus.os;

/** Generated stand-in (.github/scripts/coloros-standins): names and signatures OnePlus My Files uses, answering "absent" off ColorOS (no OPPO code). */
public class OplusUsbEnvironment {
    // issue #284 (follow-up): the generator's "no separate SD card known" default hardcoded null here, but this
    // stand-in also runs on genuine OPPO/OnePlus/realme phones (privateFrameworkClassesPatch, issue #155), where a
    // real removable volume exists and android.os.storage.StorageManager already knows about it.
    public static java.lang.String getExternalPath(android.content.Context p0) {
        return org.ungoogled.colorosmyfiles.ColorOS.externalSdPath(p0);
    }
    public static java.lang.String getInternalPath(android.content.Context p0) {
        return android.os.Environment.getExternalStorageDirectory().getAbsolutePath();
    }
    public static java.io.File getInternalSdDirectory(android.content.Context p0) {
        return android.os.Environment.getExternalStorageDirectory();
    }
    public static java.lang.String getMultiappSdDirectory() {
        return "";
    }
    public static java.util.List getOtgPath(android.content.Context p0) {
        return new java.util.ArrayList<>();
    }
}
