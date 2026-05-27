package org.ojrandom.paiesque.analysis;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.location.Location;
import android.net.Uri;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import org.maplibre.android.location.LocationComponentActivationOptions;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.OnMapReadyCallback;
import org.maplibre.android.maps.Style;
import org.mapsforge.core.model.LatLong;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class MapHelper {

    private static final String TAG = "MapHelper";
    private static final String KEY_SELECTED_MAP_FILENAME = "offline_map_filename";
    private static final String INTERNAL_MAP_DIR = "offline_maps";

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
    private boolean pendingOfflineMode = false;
    private boolean pendingOfflineModeSet = false;

    private boolean offlineOnly = false;
    private SettingsManager settingsManager;

    private List<RecordSample> lastRouteSamples = null;
    private int[] lastZoneThresholds = null;
    private File selectedOfflineMapFile = null;

    private ScanListener scanListener;

    private Location currentLocationForOffline;

    private long currentRangeStartMillis = 0;

    private boolean hasAppliedInitialBounds = false;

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

        onlineMapView.getMapAsync(new OnMapReadyCallback() {
            @Override
            public void onMapReady(MapLibreMap map) {
                MapHelper.this.map = map;
                mapReady = true;

                onlineManager = new OnlineTileManager(ctx, onlineMapView, map);
                cacheManager = new TileCacheManager(ctx, map);
                offlineRenderer = new MapsforgeOfflineRenderer(offlineMapView);
                routeRenderer = new RouteRenderer(map, onlineMapView);

                reloadSelectedMapFile();
                restoreCameraPosition();

                map.getStyle(new Style.OnStyleLoaded() {
                    @Override
                    public void onStyleLoaded(@NonNull Style style) {
                        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                                == PackageManager.PERMISSION_GRANTED) {
                            try {
                                LocationComponentActivationOptions options = LocationComponentActivationOptions.builder(ctx, style)
                                        .useDefaultLocationEngine(true)
                                        .build();
                                map.getLocationComponent().activateLocationComponent(options);
                                map.getLocationComponent().setLocationComponentEnabled(true);
                            } catch (Exception e) {
                                AppLogger.e("MapHelper", "Error activating location component", e);
                            }
                        }
                        // After style is loaded, try to apply initial bounds
                        if (!hasAppliedInitialBounds && lastRouteSamples != null && !lastRouteSamples.isEmpty()) {
                            applyInitialBounds();
                        }
                    }
                });

                if (pendingTileServer != null) {
                    onlineManager.setTileServer(pendingTileServer);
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

    private void reloadSelectedMapFile() {
        String filename = settingsManager.getStringSetting(KEY_SELECTED_MAP_FILENAME, "");
        if (!filename.isEmpty()) {
            File f = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR + "/" + filename);
            if (f.exists()) {
                selectedOfflineMapFile = f;
            } else {
                settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
            }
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
            onlineManager.setOfflineMode(offline, () -> {
                if (offline) {
                    onlineMapView.setVisibility(View.GONE);
                    offlineMapView.setVisibility(View.VISIBLE);
                    if (selectedOfflineMapFile != null && selectedOfflineMapFile.exists()) {
                        offlineRenderer.loadMapFile(selectedOfflineMapFile);
                    }
                    if (lastRouteSamples != null && lastZoneThresholds != null) {
                        offlineRenderer.drawTrack(lastRouteSamples,
                                lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitBounds();
                    }
                } else {
                    offlineRenderer.clearTrack();
                    offlineMapView.setVisibility(View.GONE);
                    onlineMapView.setVisibility(View.VISIBLE);
                    onlineManager.setTileServer(currentTileServer(), () -> rePlotAfterStyleChange());
                    if (lastRouteSamples != null && lastZoneThresholds != null) {
                        routeRenderer.plotSamples(lastRouteSamples,
                                lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitBounds();
                    }
                }
                settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, offline);
            });
        } else {
            pendingOfflineMode = offline;
            pendingOfflineModeSet = true;
        }
    }

    /** Copy a .map file from any URI into the internal offline directory, using the original file name. */
    public void importMapFile(Uri uri) {
        String displayName = null;
        Cursor cursor = ctx.getContentResolver().query(uri, null, null, null, null);
        if (cursor != null) {
            try {
                if (cursor.moveToFirst()) {
                    int nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                    if (nameIndex >= 0) {
                        displayName = cursor.getString(nameIndex);
                    }
                }
            } finally {
                cursor.close();
            }
        }
        if (displayName == null || displayName.isEmpty()) {
            displayName = "map_" + System.currentTimeMillis() + ".map";
        }

        File outFile = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR + "/" + displayName);
        if (outFile.exists()) {
            String base = displayName;
            String ext = "";
            int dot = base.lastIndexOf('.');
            if (dot > 0) {
                base = base.substring(0, dot);
                ext = base.substring(dot);
            }
            int counter = 1;
            while (outFile.exists()) {
                outFile = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR + "/" + base + " (" + counter + ")" + ext);
                counter++;
            }
        }
        outFile.getParentFile().mkdirs();
        try (InputStream in = ctx.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(outFile)) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error importing map file", e);
        }
        if (scanListener != null) scanListener.onScanComplete(getAvailableOfflineMaps().size());
    }

    public List<OfflineMapItem> getAvailableOfflineMaps() {
        List<OfflineMapItem> items = new ArrayList<>();
        File dir = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR);
        if (!dir.exists() || !dir.isDirectory()) return items;

        String selectedFilename = settingsManager.getStringSetting(KEY_SELECTED_MAP_FILENAME, "");

        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile() && file.getName().toLowerCase().endsWith(".map")) {
                    String displayName = file.getName();
                    if (displayName.toLowerCase().endsWith(".map")) {
                        displayName = displayName.substring(0, displayName.length() - 4);
                    }
                    displayName = displayName.replace('_', ' ').trim();
                    boolean isSelected = file.getName().equals(selectedFilename);
                    items.add(new OfflineMapItem(file.getName(), file.lastModified(), null, displayName, isSelected));
                }
            }
        }
        return items;
    }

    public void setCenter(double lat, double lon) {
        if (offlineOnly && selectedOfflineMapFile != null && offlineMapView != null) {
            offlineMapView.setCenter(new org.mapsforge.core.model.LatLong(lat, lon));
        } else if (!offlineOnly && map != null) {
            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLng(
                    new org.maplibre.android.geometry.LatLng(lat, lon)));
        }
    }

    public void zoomToCurrentLocation(Location location) {
        if (location == null) return;
        if (map != null) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) {
                android.location.Location lastLoc = map.getLocationComponent().getLastKnownLocation();
                if (lastLoc != null) {
                    map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                            new org.maplibre.android.geometry.LatLng(lastLoc.getLatitude(), lastLoc.getLongitude()), 15));
                    AppLogger.d("MapHelper", "Zoomed to online location");
                } else {
                    AppLogger.w("MapHelper", "No last known location");
                }
            }
        } else if (offlineMapView != null) {
            offlineMapView.setCenter(new org.mapsforge.core.model.LatLong(location.getLatitude(), location.getLongitude()));
            offlineMapView.setZoomLevel((byte) 15);
            AppLogger.d("MapHelper", "Zoomed to offline location");
        }
    }

    public void zoomToCurrentLocation() {
        if (map != null) {
            if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED) {
                android.location.Location lastLoc = map.getLocationComponent().getLastKnownLocation();
                if (lastLoc != null) {
                    map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                            new org.maplibre.android.geometry.LatLng(lastLoc.getLatitude(), lastLoc.getLongitude()), 15));
                }
            }
        } else if (offlineMapView != null && currentLocationForOffline != null) {
            offlineMapView.setCenter(new org.mapsforge.core.model.LatLong(currentLocationForOffline.getLatitude(), currentLocationForOffline.getLongitude()));
            offlineMapView.setZoomLevel((byte) 15);
        }
    }

    public void setCurrentLocationForOffline(Location location) {
        this.currentLocationForOffline = location;
    }

    public void selectOfflineMap(OfflineMapItem item) {
        if (item == null) return;

        settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, item.name);

        File outFile = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR + "/" + item.name);
        outFile.getParentFile().mkdirs();

        if (item.uri != null) {
            try (InputStream in = ctx.getContentResolver().openInputStream(item.uri);
                 FileOutputStream out = new FileOutputStream(outFile)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
                selectedOfflineMapFile = outFile;
                if (mapReady) {
                    offlineRenderer.loadMapFile(outFile);
                    setOfflineMode(true);
                    if (lastRouteSamples != null) {
                        offlineRenderer.drawTrack(lastRouteSamples,
                                lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitBounds();
                    }
                }
            } catch (Exception e) {
                settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
                selectedOfflineMapFile = null;
                AppLogger.e(TAG, "Error copying offline map", e);
                Toast.makeText(ctx, "Failed to load offline map – check folder permissions", Toast.LENGTH_SHORT).show();
            }
        } else {
            if (outFile.exists()) {
                selectedOfflineMapFile = outFile;
                if (mapReady) {
                    offlineRenderer.loadMapFile(outFile);
                    setOfflineMode(true);
                    if (lastRouteSamples != null) {
                        offlineRenderer.drawTrack(lastRouteSamples,
                                lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitBounds();
                    }
                }
            } else {
                settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
                selectedOfflineMapFile = null;
                AppLogger.w(TAG, "Selected offline map file does not exist: " + outFile.getAbsolutePath());
            }
        }
    }

    public void deleteOfflineMap(OfflineMapItem item) {
        if (item == null) return;
        File f = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR + "/" + item.name);
        if (f.exists()) f.delete();
        if (selectedOfflineMapFile != null && selectedOfflineMapFile.getAbsolutePath().equals(f.getAbsolutePath())) {
            selectedOfflineMapFile = null;
            settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
        }
    }

    public void plotSamples(List<RecordSample> data, int[] zoneThresholds) {
        if (zoneThresholds == null || zoneThresholds.length < 3) {
            AppLogger.w(TAG, "plotSamples called with invalid zoneThresholds");
            return;
        }
        lastRouteSamples = data;
        lastZoneThresholds = zoneThresholds;

        if (!mapReady) return;

        if (offlineOnly && selectedOfflineMapFile != null) {
            offlineRenderer.drawTrack(data, zoneThresholds[0], zoneThresholds[1], zoneThresholds[2]);
            fitBounds();
        } else if (!offlineOnly) {
            routeRenderer.plotSamples(data, zoneThresholds[0], zoneThresholds[1], zoneThresholds[2]);
            // Apply initial bounds after a short delay to ensure map is ready
            if (!hasAppliedInitialBounds) {
                applyInitialBounds();
            }
        }
    }

    private void applyInitialBounds() {
        if (lastRouteSamples == null || lastRouteSamples.isEmpty()) {
            return;
        }

        // Calculate bounding box
        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (RecordSample s : lastRouteSamples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) continue;
            minLat = Math.min(minLat, s.latitude);
            maxLat = Math.max(maxLat, s.latitude);
            minLon = Math.min(minLon, s.longitude);
            maxLon = Math.max(maxLon, s.longitude);
        }
        if (minLat > maxLat || minLon > maxLon) return;

        final double centerLat = (minLat + maxLat) / 2.0;
        final double centerLon = (minLon + maxLon) / 2.0;
        final double latSpan = maxLat - minLat;
        final double lonSpan = maxLon - minLon;
        final double maxSpan = Math.max(latSpan, lonSpan);

        // Post with a delay to ensure the map view has dimensions and is ready
        onlineMapView.postDelayed(() -> {
            if (map == null) return;
            int width = onlineMapView.getWidth();
            int height = onlineMapView.getHeight();
            if (width <= 0 || height <= 0) {
                // Retry once more after a short delay
                onlineMapView.postDelayed(() -> {
                    if (map != null && !hasAppliedInitialBounds) {
                        int w = onlineMapView.getWidth();
                        if (w <= 0) return;
                        double zoom = Math.log(360.0 / (maxSpan * 256.0 / w)) / Math.log(2.0);
                        zoom = Math.min(20, Math.max(1, zoom));
                        map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                                new org.maplibre.android.geometry.LatLng(centerLat, centerLon), zoom));
                        hasAppliedInitialBounds = true;
                        AppLogger.d(TAG, "Initial bounds applied (retry) – zoom=" + zoom);
                    }
                }, 300);
                return;
            }

            double zoom = Math.log(360.0 / (maxSpan * 256.0 / width)) / Math.log(2.0);
            zoom = Math.min(20, Math.max(1, zoom));
            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                    new org.maplibre.android.geometry.LatLng(centerLat, centerLon), zoom));
            hasAppliedInitialBounds = true;
            AppLogger.d(TAG, "Initial bounds applied – zoom=" + zoom);
        }, 200);
    }

    public void saveCameraPosition() {
        if (map != null) {
            org.maplibre.android.camera.CameraPosition pos = map.getCameraPosition();
            settingsManager.setLastMapLat(pos.target.getLatitude());
            settingsManager.setLastMapLon(pos.target.getLongitude());
            settingsManager.setLastMapZoom(pos.zoom);
        } else if (offlineMapView != null) {
            org.mapsforge.core.model.LatLong center = offlineMapView.getModel().mapViewPosition.getCenter();
            settingsManager.setLastMapLat(center.latitude);
            settingsManager.setLastMapLon(center.longitude);
            settingsManager.setLastMapZoom(offlineMapView.getModel().mapViewPosition.getZoomLevel());
        }
    }

    public void restoreCameraPosition() {
        double lat = settingsManager.getLastMapLat();
        double lon = settingsManager.getLastMapLon();
        double zoom = settingsManager.getLastMapZoom();
        if (lat != 0 && lon != 0) {
            if (map != null) {
                map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLngZoom(
                        new org.maplibre.android.geometry.LatLng(lat, lon), zoom));
            } else if (offlineMapView != null) {
                offlineMapView.setCenter(new org.mapsforge.core.model.LatLong(lat, lon));
                offlineMapView.setZoomLevel((byte) zoom);
            }
        }
    }

    public void updateMarkerToTime(float offsetSec) {
        if (!mapReady) return;

        RecordSample best = findSampleAtOffset(offsetSec);
        if (best == null || (best.latitude == 0.0 && best.longitude == 0.0)) return;

        LatLong position = new LatLong(best.latitude, best.longitude);

        if (offlineOnly && selectedOfflineMapFile != null) {
            offlineRenderer.updateCursor(position);
            offlineRenderer.setCenter(position);
        } else if (routeRenderer != null) {
            routeRenderer.updatePosition(position);
        }
    }

    public void setCurrentRangeStartMillis(long startMillis) {
        this.currentRangeStartMillis = startMillis;
    }

    public void goToStart() {
        if (mapReady) fitBounds();
    }

    public boolean isOfflineOnly() {
        return offlineOnly;
    }

    public void setOfflineScanListener(ScanListener listener) {
        this.scanListener = listener;
    }

    public boolean isMapReady() {
        return mapReady;
    }

    public void setPendingTileServer(TileServerConfig config) {
        this.pendingTileServer = config;
    }

    public void onDestroy() {
        if (offlineRenderer != null) offlineRenderer.releaseResources();
        onlineMapView.onDestroy();
    }

    public void updateOfflineCursor(double lat, double lon, float accuracyMeters) {
        if (offlineRenderer != null) {
            offlineRenderer.updateCursor(new org.mapsforge.core.model.LatLong(lat, lon), accuracyMeters);
        }
    }

    public void verifyOfflineMapStillExists() {
        String selectedFilename = settingsManager.getStringSetting(KEY_SELECTED_MAP_FILENAME, "");
        if (selectedFilename.isEmpty()) return;
        File f = new File(ctx.getFilesDir(), INTERNAL_MAP_DIR + "/" + selectedFilename);
        if (!f.exists()) {
            selectedOfflineMapFile = null;
            settingsManager.setStringSetting(KEY_SELECTED_MAP_FILENAME, "");
            if (offlineOnly) setOfflineMode(false);
        }
    }

    private TileServerConfig currentTileServer() {
        List<TileServerConfig> servers = TileServerConfig.load(settingsManager);
        String selectedName = settingsManager.getStringSetting(AppConstants.Settings.KEY_ANALYSIS_TILE_SERVER, "");
        for (TileServerConfig cfg : servers) {
            if (cfg.name.equals(selectedName)) return cfg;
        }
        return servers.isEmpty() ? null : servers.get(0);
    }

    private void rePlotAfterStyleChange() {
        if (mapReady && lastRouteSamples != null && lastZoneThresholds != null && !offlineOnly) {
            map.getStyle(new Style.OnStyleLoaded() {
                @Override
                public void onStyleLoaded(Style style) {
                    routeRenderer.plotSamples(lastRouteSamples,
                            lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
                }
            });
        }
    }

    private RecordSample findSampleAtOffset(float offsetSec) {
        if (lastRouteSamples == null || lastRouteSamples.isEmpty() || currentRangeStartMillis == 0) {
            return null;
        }
        long targetMs = currentRangeStartMillis + (long)(offsetSec * 1000);
        RecordSample best = null;
        long bestDiff = Long.MAX_VALUE;
        for (RecordSample s : lastRouteSamples) {
            long diff = Math.abs(s.timestampUtcMillis - targetMs);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = s;
            }
        }
        return best;
    }

    private void fitBounds() {
        if (lastRouteSamples == null || lastRouteSamples.isEmpty()) return;
        if (offlineOnly) {
            double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
            for (RecordSample s : lastRouteSamples) {
                if (s.latitude == 0 && s.longitude == 0) continue;
                minLat = Math.min(minLat, s.latitude);
                maxLat = Math.max(maxLat, s.latitude);
                minLon = Math.min(minLon, s.longitude);
                maxLon = Math.max(maxLon, s.longitude);
            }
            if (minLat < maxLat && minLon < maxLon) {
                final double fMinLat = minLat, fMaxLat = maxLat, fMinLon = minLon, fMaxLon = maxLon;
                offlineMapView.getViewTreeObserver().addOnGlobalLayoutListener(
                        new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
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
            // For online map, the initial bounds are applied via applyInitialBounds()
        }
    }

    private void zoomToBoundingBox(double minLat, double minLon, double maxLat, double maxLon, int viewW, int viewH) {
        if (viewW <= 0 || viewH <= 0) return;
        double centerLat = (minLat + maxLat) / 2.0;
        double centerLon = (minLon + maxLon) / 2.0;
        double latDiff = maxLat - minLat;
        double lonDiff = maxLon - minLon;
        if (latDiff == 0) latDiff = 0.001;
        if (lonDiff == 0) lonDiff = 0.001;
        double zoomLon = Math.log((360.0 / 256.0) * viewW / lonDiff) / Math.log(2);
        double zoomLat = Math.log((180.0 / 256.0) * viewH / latDiff) / Math.log(2);
        byte zoom = (byte) Math.floor(Math.min(zoomLon, zoomLat));
        zoom = (byte) Math.max(0, Math.min(20, zoom));
        offlineMapView.getModel().mapViewPosition.setCenter(new org.mapsforge.core.model.LatLong(centerLat, centerLon));
        offlineMapView.getModel().mapViewPosition.setZoomLevel(zoom);
    }

    public static class OfflineMapItem {
        public final String name;
        public final long lastModified;
        public final Uri uri;
        public final String displayName;
        public final boolean selected;

        public OfflineMapItem(String name, long lastModified, Uri uri, String displayName, boolean selected) {
            this.name = name;
            this.lastModified = lastModified;
            this.uri = uri;
            this.displayName = displayName;
            this.selected = selected;
        }
    }
}