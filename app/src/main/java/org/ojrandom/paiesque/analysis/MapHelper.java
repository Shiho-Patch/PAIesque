package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.net.Uri;
import android.view.View;
import androidx.annotation.NonNull;
import androidx.documentfile.provider.DocumentFile;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.OnMapReadyCallback;
import org.maplibre.android.maps.Style;
import org.maplibre.android.offline.OfflineManager;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.mapsforge.core.model.BoundingBox;
import org.mapsforge.core.model.LatLong;

public class MapHelper {

    private static final String TAG = "MapHelper";
    private static final String KEY_SELECTED_MAP_FILENAME = "offline_map_filename";

    private final Context ctx;
    private final MapView onlineMapView;
    private final org.mapsforge.map.android.view.MapView offlineMapView;
    private MapLibreMap map = null;
    private boolean mapReady = false;

    private OnlineTileManager onlineManager;
    private MapsforgeOfflineRenderer offlineRenderer;
    private RouteRenderer routeRenderer;
    private TileCacheManager cacheManager;

    private TileServerConfig pendingTileServer = null;
    private Uri pendingOfflineFolder = null;
    private boolean pendingOfflineMode = false;
    private boolean pendingOfflineModeSet = false;

    private boolean offlineOnly = false;
    private SettingsManager settingsManager;

    private List<RecordSample> lastRouteSamples = null;
    private int[] lastZoneThresholds = null;
    private File selectedOfflineMapFile = null;

    private ScanListener scanListener;

    public interface ScanListener {
        void onScanComplete(int numMaps);
    }

    public MapHelper(Context context, MapView onlineMapView, org.mapsforge.map.android.view.MapView offlineMapView, boolean offline) {
        this.ctx = context;
        this.onlineMapView = onlineMapView;
        this.offlineMapView = offlineMapView;
        this.offlineOnly = offline;
        this.settingsManager = ((PaiesqueApplication) ctx.getApplicationContext())
                .getDataManager().getSettingsManager();

        final long cacheBytes = getCacheSizeFromSettings();

        onlineMapView.getMapAsync(new OnMapReadyCallback() {
            @Override
            public void onMapReady(MapLibreMap map) {
                MapHelper.this.map = map;
                mapReady = true;

                onlineManager = new OnlineTileManager(ctx, onlineMapView, map);
                cacheManager = new TileCacheManager(ctx, map);

                OfflineManager.getInstance(ctx).setMaximumAmbientCacheSize(cacheBytes,
                        new OfflineManager.FileSourceCallback() {
                            @Override public void onSuccess() {
                                AppLogger.d(TAG, "Cache size set to " + cacheBytes);
                            }
                            @Override public void onError(@NonNull String error) {
                                AppLogger.w(TAG, "Failed to set cache size: " + error);
                            }
                        });

                offlineRenderer = new MapsforgeOfflineRenderer(offlineMapView);
                routeRenderer = new RouteRenderer(map);

                // Restore the previously selected offline map (if any)
                reloadSelectedMapFile();

                // Remove leftover internal copies that are no longer present in the external folder
                cleanupOrphanedOfflineMaps();

                // Safety: if offline mode was enabled but the map file is gone, force online
                if (offlineOnly && (selectedOfflineMapFile == null || !selectedOfflineMapFile.exists())) {
                    offlineOnly = false;
                    settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, false);
                }

                if (pendingTileServer != null) {
                    onlineManager.setTileServer(pendingTileServer);
                }
                if (pendingOfflineFolder != null) {
                    scanOfflineFolder(pendingOfflineFolder);
                    fireScanCompleted();
                }
                if (pendingOfflineModeSet) {
                    setOfflineMode(pendingOfflineMode);
                }

                if (pendingTileServer == null) {
                    onlineManager.setTileServer(null, () -> rePlotAfterStyleChange());
                }

                boolean savedOffline = settingsManager.getBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, false);
                if (savedOffline && !offlineOnly) {
                    setOfflineMode(true);
                }

                rePlotAfterStyleChange();
            }
        });
    }

    /**
     * Deletes any internal .map files that do not have a corresponding file in the
     * external offline maps folder.  Called once after the map is ready.
     */
    private void cleanupOrphanedOfflineMaps() {
        File internalDir = new File(ctx.getFilesDir(), "offline_maps");
        if (!internalDir.exists() || !internalDir.isDirectory()) return;

        // We can only clean up if we know which external folder to compare against
        if (pendingOfflineFolder == null) return;

        DocumentFile root = DocumentFile.fromTreeUri(ctx, pendingOfflineFolder);
        if (root == null || !root.exists()) return;

        // Build a set of valid filenames from the external folder
        Set<String> validNames = new HashSet<>();
        for (DocumentFile f : root.listFiles()) {
            if (f.isFile() && f.getName() != null && f.getName().toLowerCase().endsWith(".map")) {
                validNames.add(f.getName());
            }
        }

        // Delete internal files that are no longer present externally
        File[] internalFiles = internalDir.listFiles();
        if (internalFiles != null) {
            for (File f : internalFiles) {
                if (f.isFile() && f.getName().toLowerCase().endsWith(".map")) {
                    if (!validNames.contains(f.getName())) {
                        if (f.delete()) {
                            AppLogger.d(TAG, "Deleted orphaned offline map: " + f.getName());
                        }
                    }
                }
            }
        }
    }

    private long getCacheSizeFromSettings() {
        try {
            String val = settingsManager.getStringSetting(AppConstants.Settings.KEY_TILE_CACHE_MAX_BYTES, "262144000");
            return Long.parseLong(val);
        } catch (Exception e) {
            return 262144000L;
        }
    }

    public void setTileServer(@NonNull TileServerConfig config) {
        if (mapReady) {
            onlineManager.setTileServer(config, () -> rePlotAfterStyleChange());
        } else {
            pendingTileServer = config;
        }
    }

    public void setOfflineMode(boolean offline) {
        this.offlineOnly = offline;
        if (mapReady) {
            // If trying to go offline but no valid map is available, force online
            if (offline && (selectedOfflineMapFile == null || !selectedOfflineMapFile.exists())) {
                offlineOnly = false;
                Toast.makeText(ctx, "Selected offline map not found – switching to online",
                        Toast.LENGTH_SHORT).show();
            }

            onlineManager.setOfflineMode(offlineOnly, () -> {
                if (offlineOnly) {
                    onlineMapView.setVisibility(View.GONE);
                    offlineMapView.setVisibility(View.VISIBLE);
                    if (selectedOfflineMapFile != null && selectedOfflineMapFile.exists()) {
                        offlineRenderer.loadMapFile(selectedOfflineMapFile);
                    }
                    if (lastRouteSamples != null && lastZoneThresholds != null) {
                        offlineRenderer.drawTrack(lastRouteSamples, lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitBounds();
                    }
                } else {
                    offlineRenderer.clearTrack();
                    offlineMapView.setVisibility(View.GONE);
                    onlineMapView.setVisibility(View.VISIBLE);
                    onlineManager.setTileServer(currentTileServer(), () -> rePlotAfterStyleChange());
                    // Replot the track and zoom after switching back
                    if (lastRouteSamples != null && lastZoneThresholds != null) {
                        routeRenderer.plotSamples(lastRouteSamples, lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitBounds();
                    }
                }
                settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, offlineOnly);
            });
        } else {
            pendingOfflineMode = offline;
            pendingOfflineModeSet = true;
        }
    }

    public void setOfflineFolder(Uri folderUri) {
        this.pendingOfflineFolder = folderUri;
        if (mapReady) {
            scanOfflineFolder(folderUri);
            fireScanCompleted();
        }
    }

    public void refreshOfflineFolder() {
        if (pendingOfflineFolder != null) {
            scanOfflineFolder(pendingOfflineFolder);
            fireScanCompleted();
        }
    }

    public List<OfflineMapItem> getAvailableOfflineMaps() {
        List<OfflineMapItem> items = new ArrayList<>();
        if (pendingOfflineFolder == null) return items;

        DocumentFile root = DocumentFile.fromTreeUri(ctx, pendingOfflineFolder);
        if (root == null) return items;

        String selectedFilename = settingsManager.getStringSetting(KEY_SELECTED_MAP_FILENAME, "");

        for (DocumentFile file : root.listFiles()) {
            if (file.isFile() && file.getName() != null && file.getName().toLowerCase().endsWith(".map")) {
                String displayName = file.getName();

                String fancyName = ctx.getSharedPreferences("map_display", Context.MODE_PRIVATE)
                        .getString("map_display_" + file.getName(), null);
                if (fancyName != null) {
                    displayName = fancyName;
                } else {
                    String noExt = file.getName();
                    if (noExt.toLowerCase().endsWith(".map")) {
                        noExt = noExt.substring(0, noExt.length() - 4);
                    }
                    displayName = noExt.replace('_', ' ').trim();
                }

                boolean isSelected = file.getName().equals(selectedFilename);
                items.add(new OfflineMapItem(file.getName(), file.lastModified(), file.getUri(), displayName, isSelected));
            }
        }

        // If the currently selected map file no longer exists, clear it and switch to online
        if (selectedOfflineMapFile != null && !selectedOfflineMapFile.exists()) {
            selectedOfflineMapFile = null;
            settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
            if (offlineOnly && mapReady) {
                offlineRenderer.clearTrack();
                offlineRenderer.releaseResources();
                offlineMapView.setVisibility(View.GONE);
                onlineMapView.setVisibility(View.VISIBLE);
                offlineOnly = false;
                settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, false);
                if (lastRouteSamples != null && lastZoneThresholds != null) {
                    routeRenderer.plotSamples(lastRouteSamples, lastZoneThresholds[1], lastZoneThresholds[2]);
                    fitBounds();
                }
            }
        }

        return items;
    }

    /**
     * Verify the selected offline map file still exists in the external folder.
     * If not, delete the internal copy, clear the offline view, and switch back
     * to online mode. Called automatically when the activity resumes.
     */
    public void verifyOfflineMapStillExists() {
        if (offlineOnly && (selectedOfflineMapFile == null || !selectedOfflineMapFile.exists())) {
            setOfflineMode(false);
        }
    }

    public void selectOfflineMap(OfflineMapItem item) {
        if (item == null) return;

        // Immediately persist the filename so the dialog reflects the selection
        settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, item.name);

        try {
            File outFile = new File(ctx.getFilesDir(), "offline_maps/" + item.name);
            outFile.getParentFile().mkdirs();
            try (InputStream in = ctx.getContentResolver().openInputStream(item.uri);
                 FileOutputStream out = new FileOutputStream(outFile)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            }
            // Copy succeeded – keep the setting and set the active file
            selectedOfflineMapFile = outFile;
            if (offlineOnly && mapReady) {
                offlineRenderer.loadMapFile(outFile);
                if (lastRouteSamples != null) {
                    offlineRenderer.drawTrack(lastRouteSamples, lastZoneThresholds[1], lastZoneThresholds[2]);
                    fitBounds();
                }
            }
        } catch (Exception e) {
            // Copy failed – revert the setting and clear the internal file
            settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
            selectedOfflineMapFile = null;
            AppLogger.e(TAG, "Error copying offline map", e);
            android.os.Handler mainHandler = new android.os.Handler(ctx.getMainLooper());
            mainHandler.post(() -> android.widget.Toast.makeText(ctx,
                    "Failed to load offline map – check folder permissions",
                    android.widget.Toast.LENGTH_SHORT).show());
        }
    }

    public void removeOfflineMap(OfflineMapItem item) {
        if (item == null) return;
        File f = new File(ctx.getFilesDir(), "offline_maps/" + item.name);
        if (f.exists()) f.delete();

        if (selectedOfflineMapFile != null && selectedOfflineMapFile.getAbsolutePath().equals(f.getAbsolutePath())) {
            selectedOfflineMapFile = null;
            settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");

            // Clear the map view and switch back to online mode
            if (mapReady) {
                offlineRenderer.clearTrack();
                offlineRenderer.releaseResources();   // destroys tile cache
                offlineMapView.setVisibility(View.GONE);
                onlineMapView.setVisibility(View.VISIBLE);
                offlineOnly = false;
                settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, false);
                if (lastRouteSamples != null && lastZoneThresholds != null) {
                    routeRenderer.plotSamples(lastRouteSamples, lastZoneThresholds[1], lastZoneThresholds[2]);
                    fitBounds();
                }
            }
        }
    }

    public void plotSamples(List<RecordSample> data, int[] zoneThresholds) {
        lastRouteSamples = data;
        lastZoneThresholds = zoneThresholds;
        if (mapReady) {
            if (offlineOnly && selectedOfflineMapFile != null) {
                offlineRenderer.drawTrack(data, zoneThresholds[1], zoneThresholds[2]);
            } else if (!offlineOnly) {
                routeRenderer.plotSamples(data, zoneThresholds[1], zoneThresholds[2]);
            }
        }
    }

    public void updateMarkerToTime(float offsetSec) {
        if (mapReady) {
            if (offlineOnly && selectedOfflineMapFile != null) {
                RecordSample best = findSampleAtOffset(offsetSec);
                if (best != null) {
                    org.mapsforge.core.model.LatLong pos =
                            new org.mapsforge.core.model.LatLong(best.latitude, best.longitude);
                    offlineRenderer.updateCursor(pos);
                    offlineRenderer.setCenter(pos);
                }
            } else if (!offlineOnly) {
                routeRenderer.updateMarkerToTime(offsetSec);
            }
        }
    }
    public void goToStart() {
        if (mapReady) fitBounds();
    }

    public long getCacheSizeBytes() {
        return mapReady ? cacheManager.getCacheSizeBytes() : 0;
    }

    public void clearCache() {
        if (mapReady) cacheManager.clearCache();
    }

    public boolean isOfflineOnly() {
        return mapReady && offlineOnly;
    }

    public void setOfflineScanListener(ScanListener listener) {
        this.scanListener = listener;
    }

    public void onDestroy() {
        if (offlineRenderer != null) {
            offlineRenderer.releaseResources();
        }
        onlineMapView.onDestroy();
    }

    // ----- internal helpers -----

    private void reloadSelectedMapFile() {
        String filename = settingsManager.getStringSetting(KEY_SELECTED_MAP_FILENAME, "");
        if (!filename.isEmpty()) {
            File f = new File(ctx.getFilesDir(), "offline_maps/" + filename);
            if (f.exists()) {
                selectedOfflineMapFile = f;
            } else {
                settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
            }
        }
    }

    public boolean hasSelectedMap() {
        return selectedOfflineMapFile != null && selectedOfflineMapFile.exists();
    }

    public boolean isMapReady() {
        return mapReady;
    }

    public void setPendingTileServer(TileServerConfig config) {
        this.pendingTileServer = config;
    }

    private TileServerConfig currentTileServer() {
        List<TileServerConfig> servers = TileServerConfig.load(settingsManager);
        String selectedName = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER, "");
        for (TileServerConfig cfg : servers) {
            if (cfg.name.equals(selectedName)) return cfg;
        }
        return servers.isEmpty() ? null : servers.get(0);
    }

    private void scanOfflineFolder(Uri folderUri) {
        // actual scan happens in getAvailableOfflineMaps
    }

    private void fireScanCompleted() {
        if (scanListener != null) {
            int num = getAvailableOfflineMaps().size();
            scanListener.onScanComplete(num);
        }
    }

    private void rePlotAfterStyleChange() {
        if (mapReady && lastRouteSamples != null && lastZoneThresholds != null && !offlineOnly) {
            map.getStyle(new Style.OnStyleLoaded() {
                @Override
                public void onStyleLoaded(Style style) {
                    routeRenderer.plotSamples(lastRouteSamples, lastZoneThresholds[1], lastZoneThresholds[2]);
                    // Zoom to the track after the new style is applied
                    fitBounds();
                }
            });
        }
    }

    private RecordSample findSampleAtOffset(float offsetSec) {
        if (lastRouteSamples == null) return null;
        long targetMs = lastRouteSamples.get(0).timestampUtcMillis + (long)(offsetSec * 1000);
        RecordSample best = null;
        long bestDiff = Long.MAX_VALUE;
        for (RecordSample s : lastRouteSamples) {
            long diff = Math.abs(s.timestampUtcMillis - targetMs);
            if (diff < bestDiff) { bestDiff = diff; best = s; }
        }
        return best;
    }

    /** Zoom the currently visible map to fit all track points. */
    private void fitBounds() {
        if (lastRouteSamples == null || lastRouteSamples.isEmpty()) return;

        if (offlineOnly) {
            double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
            for (RecordSample s : lastRouteSamples) {
                if (s.latitude == 0 && s.longitude == 0) continue;
                if (s.latitude < minLat) minLat = s.latitude;
                if (s.latitude > maxLat) maxLat = s.latitude;
                if (s.longitude < minLon) minLon = s.longitude;
                if (s.longitude > maxLon) maxLon = s.longitude;
            }
            if (minLat < maxLat && minLon < maxLon) {
                final double fMinLat = minLat, fMaxLat = maxLat, fMinLon = minLon, fMaxLon = maxLon;
                // Wait for the offline view to have a size, then zoom once
                offlineMapView.getViewTreeObserver().addOnGlobalLayoutListener(
                        new ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override
                            public void onGlobalLayout() {
                                int w = offlineMapView.getWidth();
                                int h = offlineMapView.getHeight();
                                if (w > 0 && h > 0) {
                                    offlineMapView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                                    zoomToBoundingBox(fMinLat, fMinLon, fMaxLat, fMaxLon, w, h);
                                }
                            }
                        });
            }
        } else {
            // MapLibre – wait for the view to have a size, then animate once
            onlineMapView.getViewTreeObserver().addOnGlobalLayoutListener(
                    new ViewTreeObserver.OnGlobalLayoutListener() {
                        @Override
                        public void onGlobalLayout() {
                            if (onlineMapView.getWidth() > 0 && onlineMapView.getHeight() > 0) {
                                onlineMapView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                                animateMapLibreBounds();
                            }
                        }
                    });
        }
    }

    private void animateMapLibreBounds() {
        if (lastRouteSamples == null || lastRouteSamples.isEmpty()) return;
        org.maplibre.android.geometry.LatLngBounds.Builder builder =
                new org.maplibre.android.geometry.LatLngBounds.Builder();
        for (RecordSample s : lastRouteSamples) {
            if (s.latitude == 0 && s.longitude == 0) continue;
            builder.include(new org.maplibre.android.geometry.LatLng(s.latitude, s.longitude));
        }
        try {
            org.maplibre.android.geometry.LatLngBounds bounds = builder.build();
            if (bounds != null) {
                map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngBounds(bounds, 100));
            }
        } catch (Exception ignored) {}
    }

    /** Calculates zoom level to fit the given bounding box into a view of size (viewW, viewH). */
    private void zoomToBoundingBox(double minLat, double minLon, double maxLat, double maxLon,
                                   int viewW, int viewH) {
        if (viewW <= 0 || viewH <= 0) return;

        double centerLat = (minLat + maxLat) / 2.0;
        double centerLon = (minLon + maxLon) / 2.0;

        // Determine zoom level
        double latDiff = maxLat - minLat;
        double lonDiff = maxLon - minLon;
        if (latDiff == 0) latDiff = 0.001;
        if (lonDiff == 0) lonDiff = 0.001;

        // at zoom level z, one tile is 256 pixels, spans 360° lng and 180° lat
        double zoomLon = Math.log((360.0 / 256.0) * viewW / lonDiff) / Math.log(2);
        double zoomLat = Math.log((180.0 / 256.0) * viewH / latDiff) / Math.log(2);
        byte zoom = (byte) Math.floor(Math.min(zoomLon, zoomLat));
        zoom = (byte) Math.max(0, Math.min(20, zoom));

        offlineMapView.getModel().mapViewPosition.setCenter(
                new org.mapsforge.core.model.LatLong(centerLat, centerLon));
        offlineMapView.getModel().mapViewPosition.setZoomLevel(zoom);
    }

    // ----- data class -----

    public static class OfflineMapItem {
        public final String name;          // actual file name
        public final long lastModified;
        public final Uri uri;
        public final String displayName;   // human‑readable name for UI
        public final boolean selected;     // true if this is the currently active map

        public OfflineMapItem(String name, long lastModified, Uri uri, String displayName, boolean selected) {
            this.name = name;
            this.lastModified = lastModified;
            this.uri = uri;
            this.displayName = displayName;
            this.selected = selected;
        }
    }
}