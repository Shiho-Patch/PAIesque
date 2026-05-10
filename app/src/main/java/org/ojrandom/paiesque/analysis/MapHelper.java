package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.os.Environment;
import android.provider.DocumentsContract;
import android.os.Environment;

import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;

import org.ojrandom.paiesque.logging.AppLogger;
import org.osmdroid.tileprovider.IRegisterReceiver;
import org.osmdroid.tileprovider.MapTileProviderArray;
import org.osmdroid.tileprovider.modules.*;
import org.osmdroid.tileprovider.tilesource.FileBasedTileSource;
import org.osmdroid.tileprovider.tilesource.ITileSource;
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.tileprovider.cachemanager.CacheManager;
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

import java.io.*;
import java.util.*;

public class MapHelper {


    private static final String TAG = "MapHelper";

    private static final String OFFLINE_CACHE_SUBDIR = "offline_cache";
    private final MapView mapView;
    private final Context ctx;
    private Marker marker;

    // Offline map folder (SAF)
    private Uri offlineFolderUri = null;
    private List<ITileSource> offlineTileSources = new ArrayList<>();

    // Online tile server
    private OnlineTileSourceBase onlineTileSource = TileSourceFactory.MAPNIK;
    private TileServerConfig currentServer = null;
    private List<String> lastCustomHeaderKeys = new ArrayList<>();

    // Composite provider (only when offline files are active)
    private MapTileProviderArray compositeProvider = null;

    // Offline mode flag
    boolean offlineOnly = false;

    // Route data
    private List<RecordSample> samples;
    private int lowBoundary = 120, highBoundary = 150;

    public interface OnCursorChangeListener {
        void onCursorChange(float timeOffsetSec);
    }
    private OnCursorChangeListener cursorListener;

    public MapHelper(Context context, MapView view, boolean offline) {
        this.ctx = context;
        this.mapView = view;
        this.offlineOnly = offline;

        mapView.setTileSource(TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.setUseDataConnection(!offlineOnly);
        mapView.getController().setZoom(12.0);
    }

    // -------------------------------------------------------------------------
    // Tile server & offline mode
    // -------------------------------------------------------------------------

    public void setTileServer(@NonNull TileServerConfig config) {
        this.currentServer = config;

        if (config.isDefault) {
            this.onlineTileSource = TileSourceFactory.MAPNIK;
            removeCustomHeaders();
        } else {
            this.onlineTileSource = config.createTileSource();
            applyCustomHeaders(config.customHeaders);
        }

        updateTileProvider();
    }

    public void setOfflineMode(boolean offline) {
        this.offlineOnly = offline;
        mapView.setUseDataConnection(!offline);
    }

    /**
     * Define the SAF folder that contains offline map files.
     * The folder is scanned and valid map files are cached locally.
     */
    public void setOfflineFolder(Uri folderUri) {
        this.offlineFolderUri = folderUri;
        scanAndCacheOfflineFiles();
        updateTileProvider();
    }

    /**
     * Re-scans the offline folder (useful after a new download was moved in).
     */
    public void refreshOfflineFolder() {
        if (offlineFolderUri != null) {
            scanAndCacheOfflineFiles();
            updateTileProvider();
        }
    }

    /**
     * Returns the current list of offline tile sources (for UI display).
     */
    public List<ITileSource> getOfflineTileSources() {
        return new ArrayList<>(offlineTileSources);
    }

    // -------------------------------------------------------------------------
    // SAF offline caching
    // -------------------------------------------------------------------------

    private File getOfflineCacheDir() {
        File dir = new File(ctx.getExternalFilesDir(null), OFFLINE_CACHE_SUBDIR);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void scanAndCacheOfflineFiles() {
        // First, move any pending downloads into the offline folder
        checkAndMovePendingDownloads();

        offlineTileSources.clear();
        if (offlineFolderUri == null) {
            AppLogger.d(TAG, "scanAndCacheOfflineFiles: offlineFolderUri is null, nothing to scan");
            return;
        }

        File cacheDir = getOfflineCacheDir();
        DocumentFile root = DocumentFile.fromTreeUri(ctx, offlineFolderUri);
        if (root == null || !root.exists()) {
            AppLogger.w(TAG, "scanAndCacheOfflineFiles: root DocumentFile is null or does not exist");
            return;
        }

        AppLogger.d(TAG, "scanAndCacheOfflineFiles: scanning SAF folder " + offlineFolderUri);
        int found = 0, cached = 0, errors = 0;

        for (DocumentFile file : root.listFiles()) {
            if (!file.isFile()) continue;
            String name = file.getName();
            if (name == null) continue;
            String lower = name.toLowerCase();
            if (!lower.endsWith(".zip") && !lower.endsWith(".mbtiles") && !lower.endsWith(".gemf")) {
                AppLogger.v(TAG, "  Skipping non‑map file: " + name);
                continue;
            }

            found++;
            try {
                File cachedFile = new File(cacheDir, file.getName());
                long sourceLastModified = file.lastModified();
                if (!cachedFile.exists() || cachedFile.lastModified() != sourceLastModified) {
                    AppLogger.d(TAG, "  Caching: " + name + " -> " + cachedFile.getAbsolutePath());
                    try (InputStream in = ctx.getContentResolver().openInputStream(file.getUri());
                         OutputStream out = new FileOutputStream(cachedFile)) {
                        if (in != null) {
                            byte[] buf = new byte[65536];
                            int len;
                            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                        }
                    }
                    cachedFile.setLastModified(sourceLastModified);
                } else {
                    AppLogger.d(TAG, "  Already cached (up‑to‑date): " + name);
                }

                ITileSource src = FileBasedTileSource.getSource(cachedFile.getAbsolutePath());
                if (src != null) {
                    offlineTileSources.add(src);
                    cached++;
                    AppLogger.i(TAG, "  Successfully loaded offline tile source: " + name);
                } else {
                    AppLogger.w(TAG, "  Could not create tile source for cached file: " + name);
                }
            } catch (Exception e) {
                errors++;
                AppLogger.e(TAG, "  Error processing " + name, e);
            }
        }

        AppLogger.i(TAG, String.format("scanAndCacheOfflineFiles: found %d files, cached/loaded %d, errors %d",
                found, cached, errors));
    }

    private void checkAndMovePendingDownloads() {
        File downloadDir = ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (downloadDir == null || !downloadDir.exists()) return;

        File[] files = downloadDir.listFiles();
        if (files == null) return;

        DocumentFile targetFolder = null;
        if (offlineFolderUri != null) {
            targetFolder = DocumentFile.fromTreeUri(ctx, offlineFolderUri);
        }

        for (File file : files) {
            String name = file.getName();
            if (name == null) continue;
            String lower = name.toLowerCase();
            if (!lower.endsWith(".zip") && !lower.endsWith(".mbtiles") && !lower.endsWith(".gemf")) {
                continue;
            }

            if (targetFolder == null) {
                AppLogger.w(TAG, "Pending download found but no offline folder selected, skipping: " + name);
                continue;
            }

            try {
                DocumentFile newFile = targetFolder.createFile("application/octet-stream", name);
                if (newFile != null) {
                    try (InputStream in = new FileInputStream(file);
                         OutputStream out = ctx.getContentResolver().openOutputStream(newFile.getUri())) {
                        byte[] buf = new byte[65536];
                        int len;
                        long total = 0;
                        while ((len = in.read(buf)) > 0) {
                            out.write(buf, 0, len);
                            total += len;
                        }
                        out.flush();
                        AppLogger.i(TAG, String.format("Moved pending download %s to offline folder (%d bytes)",
                                name, total));
                    }
                    file.delete(); // remove from private downloads after successful move
                }
            } catch (Exception e) {
                AppLogger.e(TAG, "Error moving pending download " + name, e);
            }
        }
    }


    // -------------------------------------------------------------------------
    // Provider management
    // -------------------------------------------------------------------------

    private boolean hasOfflineFiles() {
        return !offlineTileSources.isEmpty();
    }

    private void updateTileProvider() {
        if (hasOfflineFiles()) {
            buildCompositeProvider();
        } else {
            if (compositeProvider != null) {
                compositeProvider.detach();
                compositeProvider = null;
            }
            mapView.setTileSource(onlineTileSource);
            mapView.setUseDataConnection(!offlineOnly);
        }
    }

    private void buildCompositeProvider() {
        IRegisterReceiver receiver = new SimpleRegisterReceiver(ctx);
        INetworkAvailablityCheck networkCheck = new NetworkAvailabliltyCheck(ctx);
        IFilesystemCache tileWriter = new TileWriter();

        List<MapTileModuleProviderBase> modules = new ArrayList<>();

        // Offline file modules (highest priority)
        for (ITileSource offline : offlineTileSources) {
            modules.add(new MapTileFileArchiveProvider(receiver, offline));
        }

        // Standard tile cache
        modules.add(new MapTileFilesystemProvider(receiver, onlineTileSource));

        // Online (only if not offlineOnly)
        if (!offlineOnly) {
            modules.add(new MapTileDownloader(onlineTileSource, tileWriter, networkCheck));
        }

        MapTileModuleProviderBase[] moduleArray = modules.toArray(new MapTileModuleProviderBase[0]);
        compositeProvider = new MapTileProviderArray(onlineTileSource, null, moduleArray);
        mapView.setTileProvider(compositeProvider);
        mapView.setUseDataConnection(!offlineOnly);
    }

    // -------------------------------------------------------------------------
    // Custom header management
    // -------------------------------------------------------------------------

    private void removeCustomHeaders() {
        Map<String, String> headers = org.osmdroid.config.Configuration.getInstance()
                .getAdditionalHttpRequestProperties();
        for (String key : lastCustomHeaderKeys) {
            headers.remove(key);
        }
        lastCustomHeaderKeys.clear();
    }

    private void applyCustomHeaders(List<String[]> newHeaders) {
        Map<String, String> headers = org.osmdroid.config.Configuration.getInstance()
                .getAdditionalHttpRequestProperties();
        for (String[] header : newHeaders) {
            headers.put(header[0], header[1]);
            lastCustomHeaderKeys.add(header[0]);
        }
    }

    // -------------------------------------------------------------------------
    // Cache management (unchanged)
    // -------------------------------------------------------------------------

    public long getCacheSizeBytes() {
        java.io.File cacheDir = org.osmdroid.config.Configuration.getInstance()
                .getOsmdroidTileCache();
        if (cacheDir == null) return 0;
        return getFolderSize(cacheDir);
    }

    public void clearCache() {
        java.io.File cacheDir = org.osmdroid.config.Configuration.getInstance()
                .getOsmdroidTileCache();
        if (cacheDir == null) return;
        deleteRecursive(cacheDir);
    }

    public void downloadCurrentArea(int minZoom, int maxZoom, CacheManager.CacheManagerCallback callback) {
        CacheManager cacheManager = new CacheManager(mapView);
        BoundingBox box = mapView.getBoundingBox();
        cacheManager.downloadAreaAsync(ctx, box, minZoom, maxZoom, callback);
    }

    private long getFolderSize(java.io.File dir) {
        long size = 0;
        if (dir.isDirectory()) {
            for (java.io.File f : dir.listFiles()) {
                size += getFolderSize(f);
            }
        } else {
            size = dir.length();
        }
        return size;
    }

    private void deleteRecursive(java.io.File dir) {
        if (dir.isDirectory()) {
            for (java.io.File f : dir.listFiles()) {
                deleteRecursive(f);
            }
        }
        dir.delete();
    }

    // -------------------------------------------------------------------------
    // Route plotting & cursor sync (unchanged)
    // -------------------------------------------------------------------------

    public void plotSamples(List<RecordSample> data, int[] zoneThresholds) {
        this.samples = data;
        lowBoundary = zoneThresholds[1];
        highBoundary = zoneThresholds[2];

        if (samples == null || samples.isEmpty()) return;
        mapView.getOverlays().clear();

        Polyline currentLine = null;
        int currentZone = -1;
        GeoPoint lastPt = null;

        for (RecordSample s : samples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) {
                currentLine = null;
                continue;
            }

            int zone = getZone(s.heartRate);
            GeoPoint gp = new GeoPoint(s.latitude, s.longitude);

            if (currentLine == null || zone != currentZone) {
                currentLine = new Polyline();
                currentLine.getOutlinePaint().setStrokeWidth(8f);
                currentLine.setColor(getZoneColor(zone));
                mapView.getOverlays().add(currentLine);
                currentZone = zone;
                if (lastPt != null) {
                    currentLine.addPoint(lastPt);
                }
            }
            currentLine.addPoint(gp);
            lastPt = gp;
        }

        RecordSample firstValid = null;
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                firstValid = s;
                break;
            }
        }
        if (firstValid != null) {
            marker = new Marker(mapView);
            marker.setPosition(new GeoPoint(firstValid.latitude, firstValid.longitude));
            marker.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM);
            mapView.getOverlays().add(marker);
        }

        BoundingBox bbox = BoundingBox.fromGeoPoints(getGeoPoints());
        if (bbox != null) {
            mapView.zoomToBoundingBox(bbox, true, 100);
        }
        mapView.invalidate();
    }

    public void updateMarkerToTime(float offsetSec) {
        if (samples == null || marker == null || samples.isEmpty()) return;
        long targetMs = samples.get(0).timestampUtcMillis + (long)(offsetSec * 1000);
        RecordSample best = null;
        long bestDiff = Long.MAX_VALUE;
        for (RecordSample s : samples) {
            long d = Math.abs(s.timestampUtcMillis - targetMs);
            if (d < bestDiff) { bestDiff = d; best = s; }
        }
        if (best != null) {
            if (best.latitude == 0.0 && best.longitude == 0.0) return;
            GeoPoint newPos = new GeoPoint(best.latitude, best.longitude);
            marker.setPosition(newPos);
            BoundingBox visibleBox = mapView.getBoundingBox();
            if (visibleBox != null && !visibleBox.contains(newPos)) {
                mapView.getController().animateTo(newPos);
            }
            mapView.invalidate();
        }
    }

    public void goToStart() {
        if (samples == null || samples.isEmpty()) return;
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                mapView.getController().animateTo(new GeoPoint(s.latitude, s.longitude));
                return;
            }
        }
    }

    public void onDestroy() {
        mapView.onDetach();
    }

    private int getZone(int hr) {
        if (hr < lowBoundary) return 0;
        else if (hr < highBoundary) return 1;
        else return 2;
    }

    private int getZoneColor(int zone) {
        switch (zone) {
            case 0: return Color.parseColor("#4CAF50");
            case 1: return Color.parseColor("#FFC107");
            default: return Color.parseColor("#FF5252");
        }
    }

    private List<GeoPoint> getGeoPoints() {
        List<GeoPoint> pts = new ArrayList<>();
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                pts.add(new GeoPoint(s.latitude, s.longitude));
            }
        }
        return pts;
    }

    public void setCursorChangeListener(OnCursorChangeListener listener) {
        this.cursorListener = listener;
    }
}