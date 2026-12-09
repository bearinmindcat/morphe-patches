package com.oplus.inner.os.storage;

/**
 * Generated stand-in (.github/scripts/coloros-standins): names and signatures OnePlus My Files uses off ColorOS.
 * getPath() is hand-fixed (issue #284): the generator's default "absent" ("") hid every volume but Internal Storage
 * -- an SD card's path depends entirely on this wrapper, so it never appeared. Real volume path via
 * org.ungoogled.colorosmyfiles.ColorOS.
 */
public class StorageVolumeWrapper {
    public static java.lang.String getPath(android.os.storage.StorageVolume p0) {
        return org.ungoogled.colorosmyfiles.ColorOS.storageVolumePath(p0);
    }
    public static int getReadOnlyType(android.os.storage.StorageVolume p0) {
        return 0;
    }
}
