package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.widget.Toast;

import androidx.documentfile.provider.DocumentFile;

import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.FillLayer;
import org.maplibre.android.style.sources.VectorSource;
import org.ojrandom.paiesque.logging.AppLogger;

import java.io.*;
import java.util.*;

public class OfflineTileRepository {

    private static final String TAG = "OfflineTileRepository";
    private static final String OFFLINE_CACHE_SUBDIR = "offline_cache";

    private final Context ctx;
    private final MapLibreMap map;
    private Uri offlineFolderUri = null;
    private final List<ITileSource> offlineTileSources = new ArrayList<>();
    private final Map<ITileSource, String> sourceNames = new HashMap<>();
    private TileServerConfig currentTileServer = null;
    private boolean styleLoaded = false;
    private boolean pendingApply = false;

    public OfflineTileRepository(Context context, MapLibreMap map) {
        this.ctx = context;
        this.map = map;
    }

    public void setTileServer(TileServerConfig config) {
        this.currentTileServer = config;
    }

    public void setOfflineFolder(Uri folderUri) {
        this.offlineFolderUri = folderUri;
        scanAndCacheOfflineFiles();
    }

    public void refresh() {
        if (offlineFolderUri != null) scanAndCacheOfflineFiles();
    }

    public List<ITileSource> getTileSources() {
        return new ArrayList<>(offlineTileSources);
    }

    public String getDisplayName(ITileSource src) {
        String name = sourceNames.get(src);
        return name != null ? name : src.name();
    }

    public void removeFile(ITileSource source) {
        String name = getDisplayName(source);
        sourceNames.remove(source);
        offlineTileSources.remove(source);

        File cachedFile = new File(getOfflineCacheDir(), name);
        if (cachedFile.exists()) cachedFile.delete();

        if (offlineFolderUri != null) {
            DocumentFile root = DocumentFile.fromTreeUri(ctx, offlineFolderUri);
            if (root != null) {
                for (DocumentFile file : root.listFiles()) {
                    if (file.isFile() && name.equals(file.getName())) {
                        file.delete();
                        break;
                    }
                }
            }
        }
        applyOfflineSources();
    }

    public void applyOfflineSources() {
        Style style = map.getStyle();
        if (style == null || !style.isFullyLoaded()) {
            // Style not ready – wait for it
            pendingApply = true;
            map.getStyle(new Style.OnStyleLoaded() {
                @Override
                public void onStyleLoaded(Style s) {
                    styleLoaded = true;
                    pendingApply = false;
                    applyOfflineSourcesInternal(s);
                }
            });
            return;
        }
        styleLoaded = true;
        applyOfflineSourcesInternal(style);
    }

    // ---------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------

    private File getOfflineCacheDir() {
        File dir = new File(ctx.getExternalFilesDir(null), OFFLINE_CACHE_SUBDIR);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void scanAndCacheOfflineFiles() {
        offlineTileSources.clear();
        sourceNames.clear();
        if (offlineFolderUri == null) return;

        checkAndMovePendingDownloads();

        File cacheDir = getOfflineCacheDir();
        DocumentFile root = DocumentFile.fromTreeUri(ctx, offlineFolderUri);
        if (root == null || !root.exists()) return;

        for (DocumentFile file : root.listFiles()) {
            if (!file.isFile()) continue;
            String name = file.getName();
            if (name == null) continue;
            String lower = name.toLowerCase();
            if (!lower.endsWith(".mbtiles")) continue;

            try {
                File cachedFile = new File(cacheDir, name);
                long sourceLastModified = file.lastModified();
                boolean needsCopy = !cachedFile.exists() || cachedFile.lastModified() != sourceLastModified;

                if (needsCopy) {
                    try (InputStream in = ctx.getContentResolver().openInputStream(file.getUri());
                         OutputStream out = new FileOutputStream(cachedFile)) {
                        byte[] buf = new byte[65536];
                        int len;
                        while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                    }
                    cachedFile.setLastModified(sourceLastModified);
                }

                ITileSource src = new MBTilesTileSource(cachedFile);
                offlineTileSources.add(src);
                sourceNames.put(src, cachedFile.getName());
                ctx.getMainExecutor().execute(() ->
                        Toast.makeText(ctx, "Loaded offline map: " + name, Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                AppLogger.e(TAG, "Error processing " + name, e);
            }
        }
        applyOfflineSources();
    }

    private void checkAndMovePendingDownloads() {
        File downloadDir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (downloadDir == null || !downloadDir.exists()) return;
        File[] files = downloadDir.listFiles();
        if (files == null) return;
        DocumentFile targetFolder = null;
        if (offlineFolderUri != null) targetFolder = DocumentFile.fromTreeUri(ctx, offlineFolderUri);

        for (File file : files) {
            String name = file.getName();
            if (name == null) continue;
            String lower = name.toLowerCase();
            if (!lower.endsWith(".mbtiles")) continue;
            if (targetFolder == null) continue;

            try {
                DocumentFile newFile = targetFolder.createFile("application/octet-stream", name);
                if (newFile != null) {
                    try (InputStream in = new FileInputStream(file);
                         OutputStream out = ctx.getContentResolver().openOutputStream(newFile.getUri())) {
                        byte[] buf = new byte[65536];
                        int len;
                        while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                    }
                    file.delete();
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Error moving pending download " + name, e);
            }
        }
    }

    private void applyOfflineSourcesInternal(Style style) {
        // Remove previous MBTiles sources and layers
        for (ITileSource src : offlineTileSources) {
            String sourceId = "mbtiles-" + sourceNames.get(src);
            String layerId  = sourceId + "-layer";
            if (style.getSource(sourceId) != null) {
                style.removeLayer(layerId);
                style.removeSource(sourceId);
            }
        }

        // Add current MBTiles sources
        for (ITileSource src : offlineTileSources) {
            MBTilesTileSource mbtSrc = (MBTilesTileSource) src;
            String sourceId = "mbtiles-" + sourceNames.get(src);
            String layerId  = sourceId + "-layer";

            VectorSource vectorSource = new VectorSource(
                    sourceId,
                    "mbtiles://" + mbtSrc.file.getAbsolutePath()
            );
            style.addSource(vectorSource);

            FillLayer layer = new FillLayer(layerId, sourceId);
            layer.setSourceLayer("water");
            style.addLayer(layer);
        }
    }

    // ---------------------------------------------------------------
    // Adapter
    // ---------------------------------------------------------------

    private static class MBTilesTileSource implements ITileSource {
        private final File file;
        MBTilesTileSource(File file) { this.file = file; }
        @Override public String name() { return file.getName(); }
        @Override public int getMinimumZoomLevel() { return 0; }
        @Override public int getMaximumZoomLevel() { return 22; }
    }
}