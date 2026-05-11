package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import androidx.annotation.NonNull;

import org.maplibre.android.offline.OfflineManager;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.File;

public class TileCacheManager {

    private static final String TAG = "TileCacheManager";

    private final Context ctx;
    private final OfflineManager offlineManager;

    public TileCacheManager(Context context, org.maplibre.android.maps.MapLibreMap map) {
        this.ctx = context;
        this.offlineManager = OfflineManager.getInstance(context);
    }

    /**
     * Returns the current size of the MapLibre ambient tile cache in bytes.
     * Scans all known MapLibre cache directories and database files.
     */
    public long getCacheSizeBytes() {
        long totalSize = 0;

        // 1. App's internal cache dir – MapLibre stores its SQLite cache here
        File cacheDir = ctx.getCacheDir();
        totalSize += scanDirectory(cacheDir, "mbgl-cache.db");
        totalSize += scanDirectory(cacheDir, "mbgl-offline.db");
        // Also scan the whole cache dir for any file starting with "mbgl"
        totalSize += scanDirectoryForPrefix(cacheDir, "mbgl");

        // 2. App's database dir – sometimes MapLibre uses this
        File dbDir = ctx.getDatabasePath("dummy").getParentFile();
        if (dbDir != null && dbDir.exists()) {
            totalSize += scanDirectoryForPrefix(dbDir, "mbgl");
        }

        AppLogger.i(TAG, "Total tile cache size: " + totalSize + " bytes (" +
                String.format("%.1f", totalSize / 1e6) + " MB)");
        return totalSize;
    }

    /**
     * Clears the ambient tile cache.
     */
    public void clearCache() {
        offlineManager.clearAmbientCache(new OfflineManager.FileSourceCallback() {
            @Override
            public void onSuccess() {
                new Handler(Looper.getMainLooper()).post(() ->
                        Toast.makeText(ctx, "Tile cache cleared", Toast.LENGTH_SHORT).show());
            }

            @Override
            public void onError(@NonNull String error) {
                new Handler(Looper.getMainLooper()).post(() ->
                        Toast.makeText(ctx, "Failed to clear cache: " + error,
                                Toast.LENGTH_LONG).show());
            }
        });
    }

    /**
     * No longer supports explicit area download.
     */
    public void downloadCurrentArea(int minZoom, int maxZoom, Object callback) {
        // no‑op
    }

    // ---------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------

    private long scanDirectory(File directory, String fileName) {
        File file = new File(directory, fileName);
        if (file.exists()) {
            long size = file.length();
            AppLogger.d(TAG, directory.getAbsolutePath() + "/" + fileName + ": " + size + " bytes");
            return size;
        }
        return 0;
    }

    private long scanDirectoryForPrefix(File directory, String prefix) {
        long total = 0;
        if (directory == null || !directory.exists()) return 0;
        File[] files = directory.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            if (f.getName().startsWith(prefix)) {
                if (f.isDirectory()) {
                    total += getFolderSize(f);
                } else {
                    total += f.length();
                    AppLogger.d(TAG, f.getAbsolutePath() + ": " + f.length() + " bytes");
                }
            }
        }
        return total;
    }

    private long getFolderSize(File dir) {
        long size = 0;
        if (dir.isDirectory()) {
            File[] files = dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    size += getFolderSize(f);
                }
            }
        } else {
            size = dir.length();
        }
        return size;
    }
}