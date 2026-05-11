package org.ojrandom.paiesque.analysis;

import android.content.Context;

import org.maplibre.android.offline.OfflineManager;
import org.maplibre.android.offline.OfflineRegion;
import org.maplibre.android.storage.FileSource;

import java.io.File;

public class TileCacheManager {

    private final Context ctx;
    private final org.maplibre.android.maps.MapLibreMap map;

    public TileCacheManager(Context context, org.maplibre.android.maps.MapLibreMap map) {
        this.ctx = context;
        this.map = map;
    }

    public long getCacheSizeBytes() {
        File cacheDir = new File(FileSource.getInternalCachePath(ctx));
        return cacheDir.exists() ? getFolderSize(cacheDir) : 0L;
    }

    public void clearCache() {
        File cacheDir = new File(FileSource.getInternalCachePath(ctx));
        if (cacheDir.exists()) {
            deleteRecursive(cacheDir);
            cacheDir.mkdirs();
        }
    }

    public void downloadCurrentArea(int minZoom, int maxZoom, Object callback) {
        // MapLibre's OfflineManager can be used here if needed.
        // For now, simply panning/zooming the map automatically caches tiles.
    }

    // ---------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------

    private long getFolderSize(File dir) {
        long size = 0;
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) size += getFolderSize(f);
        } else {
            size = dir.length();
        }
        return size;
    }

    private void deleteRecursive(File dir) {
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) for (File f : files) deleteRecursive(f);
        }
        dir.delete();
    }
}