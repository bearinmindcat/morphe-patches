package com.oneplus.inner.os.storage;

/** Generated stand-in (.github/scripts/coloros-standins): names and signatures OnePlus Launcher uses, answering "absent" off ColorOS (no OPPO code). */
public class StorageManagerWrapper {
    // getPhoneSize/getVolumeList used to hardcode 0 bytes / an empty list (the generator's generic "absent"
    // defaults), hiding real storage size and every volume from any launcher widget that reads them; Android's
    // own File and StorageManager answer both for real.
    public static long getPhoneSize(android.os.storage.StorageManager p0, java.lang.String p1, boolean p2) {
        if (p1 == null) return 0L;
        java.io.File f = new java.io.File(p1);
        return p2 ? f.getTotalSpace() : f.getUsableSpace();
    }
    public static android.os.storage.StorageVolume[] getVolumeList(android.os.storage.StorageManager p0) {
        return p0 == null ? new android.os.storage.StorageVolume[0] : p0.getStorageVolumes().toArray(new android.os.storage.StorageVolume[0]);
    }
    public static android.os.storage.StorageVolume[] getVolumeList(android.os.storage.StorageManager p0, int p1, int p2) {
        return p0 == null ? new android.os.storage.StorageVolume[0] : p0.getStorageVolumes().toArray(new android.os.storage.StorageVolume[0]);
    }
    public static java.lang.String getVolumeState(android.os.storage.StorageManager p0, java.lang.String p1) {
        return p1;
    }
    public static void registerListener(android.os.storage.StorageManager p0, com.oneplus.inner.os.storage.StorageEventListenerWrapper p1) {
    }
    public static void unregisterListener(android.os.storage.StorageManager p0, com.oneplus.inner.os.storage.StorageEventListenerWrapper p1) {
    }
}
