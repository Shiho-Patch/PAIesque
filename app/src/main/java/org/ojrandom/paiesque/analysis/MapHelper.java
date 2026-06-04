package org.ojrandom.paiesque.analysis;

import static java.security.AccessController.getContext;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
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

    private boolean hasFittedForCurrentRoute = false;
    private boolean locationComponentActivated = false;
    private boolean pendingFitToTrack = false;
    private boolean offlineZoomScheduled = false;

    // Pending zoom fields – use Double to allow null checks
    private Double pendingZoomLat = null;
    private Double pendingZoomLon = null;
    private boolean hasZoomedToLiveLocation = false;
    private boolean hasCenteredOnce = false;
    private boolean autoCenterEnabled = true;
    private final Handler autoCenterHandler = new Handler(Looper.getMainLooper());
    private Runnable reenableAutoCenter;
    // For online map (MapLibre)
    private final List<org.maplibre.android.annotations.Marker> remoteMarkersOnline = new ArrayList<>();
    // For offline map (Mapsforge)
    // For offline map (Mapsforge)
    private final List<org.mapsforge.map.layer.overlay.Circle> remoteMarkersOffline = new ArrayList<>();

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
                        if (!locationComponentActivated && ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                                == PackageManager.PERMISSION_GRANTED) {

                            android.location.LocationManager locationManager = (android.location.LocationManager) ctx.getSystemService(Context.LOCATION_SERVICE);
                            if (locationManager != null) {
                                android.location.Location lastKnown = null;
                                try {
                                    lastKnown = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER);
                                    if (lastKnown == null) {
                                        lastKnown = locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
                                    }
                                } catch (SecurityException e) {
                                    // ignore
                                }
                                if (lastKnown != null) {
                                    activateLocationComponent(style);
                                } else {
                                    try {
                                        locationManager.requestSingleUpdate(LocationManager.GPS_PROVIDER, new android.location.LocationListener() {
                                            @Override
                                            public void onLocationChanged(@NonNull android.location.Location location) {
                                                activateLocationComponent(style);
                                            }
                                            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
                                            @Override public void onProviderEnabled(@NonNull String provider) {}
                                            @Override public void onProviderDisabled(@NonNull String provider) {}
                                        }, null);
                                    } catch (SecurityException e) {
                                        AppLogger.d(TAG, "GPS provider permission missing, trying network provider");
                                    } catch (IllegalArgumentException e) {
                                        try {
                                            locationManager.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, new android.location.LocationListener() {
                                                @Override
                                                public void onLocationChanged(@NonNull android.location.Location location) {
                                                    activateLocationComponent(style);
                                                }
                                                @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
                                                @Override public void onProviderEnabled(@NonNull String provider) {}
                                                @Override public void onProviderDisabled(@NonNull String provider) {}
                                            }, null);
                                        } catch (SecurityException ex) {
                                            AppLogger.d(TAG, "Network provider permission missing");
                                        }
                                    }
                                }
                            }
                        }

                        // Apply pending zoom only if we are using the online map.
                        // Offline maps use their own layout listener to apply pending coordinates.
                        if (!offlineOnly && pendingZoomLat != null && pendingZoomLon != null) {
                            map.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(pendingZoomLat, pendingZoomLon), 15));
                            pendingZoomLat = null;
                            pendingZoomLon = null;
                        }

                        if (pendingFitToTrack) {
                            pendingFitToTrack = false;
                            fitToTrack();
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

                // Apply any pending zoom now that the map is ready
                applyPendingZoomIfNeeded();
            }
        });
    }

    private void activateLocationComponent(Style style) {
        if (locationComponentActivated) return;

        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            AppLogger.d(TAG, "Location permission not granted – cannot activate location component");
            return;
        }

        locationComponentActivated = true;
        try {
            LocationComponentActivationOptions options =
                    LocationComponentActivationOptions.builder(ctx, style)
                            .useDefaultLocationEngine(true)
                            .build();
            map.getLocationComponent().activateLocationComponent(options);
            map.getLocationComponent().setLocationComponentEnabled(true);
            AppLogger.d(TAG, "Location component activated after first fix");
        } catch (Exception e) {
            AppLogger.d(TAG, "Could not activate location component: " + e.getMessage());
        }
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
                        scheduleZoomToTrackWhenReady();
                    }
                } else {
                    offlineRenderer.clearTrack();
                    offlineMapView.setVisibility(View.GONE);
                    onlineMapView.setVisibility(View.VISIBLE);
                    onlineManager.setTileServer(currentTileServer(), () -> rePlotAfterStyleChange());
                    if (lastRouteSamples != null && lastZoneThresholds != null) {
                        routeRenderer.plotSamples(lastRouteSamples,
                                lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
                        fitToTrack();
                    }
                }
                settingsManager.setBooleanSetting(AppConstants.Settings.KEY_OFFLINE_MODE, offline);
            });
        } else {
            pendingOfflineMode = offline;
            pendingOfflineModeSet = true;
        }
    }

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
                        fitToTrack();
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
                        fitToTrack();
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
        hasFittedForCurrentRoute = false;

        if (!mapReady) {
            pendingFitToTrack = true;
            return;
        }

        if (offlineOnly && selectedOfflineMapFile != null) {
            offlineRenderer.drawTrack(data, zoneThresholds[0], zoneThresholds[1], zoneThresholds[2]);
            if (!hasFittedForCurrentRoute) {
                offlineMapView.post(() -> {
                    fitToTrack();
                    hasFittedForCurrentRoute = true;
                });
            }
        } else if (!offlineOnly) {
            routeRenderer.plotSamples(data, zoneThresholds[0], zoneThresholds[1], zoneThresholds[2]);
            if (!hasFittedForCurrentRoute) {
                fitToTrack();
                hasFittedForCurrentRoute = true;
            }
        }
    }

    public void plotSamplesLive(List<RecordSample> data, int[] zoneThresholds) {
        if (zoneThresholds == null || zoneThresholds.length < 3) {
            AppLogger.w(TAG, "plotSamplesLive called with invalid zoneThresholds");
            return;
        }

        lastRouteSamples = data;
        lastZoneThresholds = zoneThresholds;

        if (!mapReady) {
            pendingFitToTrack = false;
            return;
        }

        if (offlineOnly && selectedOfflineMapFile != null) {
            offlineRenderer.drawTrack(data, zoneThresholds[0], zoneThresholds[1], zoneThresholds[2]);
            // First‑time zoom (only once)
            if (data != null && !hasZoomedToLiveLocation) {
                for (RecordSample s : data) {
                    if (s.latitude != 0.0 || s.longitude != 0.0) {
                        zoomToLocationWhenReady(s.latitude, s.longitude);
                        break;
                    }
                }
            }
            // Auto‑center when the latest point moves outside the visible area
            if (data != null && !data.isEmpty()) {
                RecordSample last = data.get(data.size() - 1);
                if (last.latitude != 0.0 && last.longitude != 0.0) {
                    if (!hasCenteredOnce || !isPointVisible(last.latitude, last.longitude)) {
                        offlineMapView.setCenter(new LatLong(last.latitude, last.longitude));
                        hasCenteredOnce = true;
                    }
                }
            }
        } else if (!offlineOnly) {
            routeRenderer.plotSamples(data, zoneThresholds[0], zoneThresholds[1], zoneThresholds[2]);
            // Zoom to first valid coordinate (once)
            if (data != null && !hasZoomedToLiveLocation) {
                for (RecordSample s : data) {
                    if (s.latitude != 0.0 || s.longitude != 0.0) {
                        zoomToLocationWhenReady(s.latitude, s.longitude);
                        break;
                    }
                }
            }
            // Center only if the last point is not visible (or if we haven't centered at all yet)
            if (data != null && !data.isEmpty()) {
                RecordSample last = data.get(data.size() - 1);
                if (last.latitude != 0.0 && last.longitude != 0.0) {
                    if (!hasCenteredOnce || !isPointVisible(last.latitude, last.longitude)) {
                        map.animateCamera(CameraUpdateFactory.newLatLng(new LatLng(last.latitude, last.longitude)));
                        hasCenteredOnce = true;
                    }
                }
            }
        }
    }

    public void fitToTrack() {
        AppLogger.d(TAG, "fitToTrack called, offlineOnly=" + offlineOnly + ", samples=" + (lastRouteSamples != null ? lastRouteSamples.size() : 0));
        if (lastRouteSamples == null || lastRouteSamples.isEmpty()) {
            AppLogger.d(TAG, "No samples to fit");
            return;
        }

        double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
        for (RecordSample s : lastRouteSamples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) continue;
            minLat = Math.min(minLat, s.latitude);
            maxLat = Math.max(maxLat, s.latitude);
            minLon = Math.min(minLon, s.longitude);
            maxLon = Math.max(maxLon, s.longitude);
        }
        if (minLat > maxLat || minLon > maxLon) return;

        double centerLat = (minLat + maxLat) / 2.0;
        double centerLon = (minLon + maxLon) / 2.0;
        double latSpan = maxLat - minLat;
        double lonSpan = maxLon - minLon;
        double maxSpan = Math.max(latSpan, lonSpan);

        if (offlineOnly && selectedOfflineMapFile != null) {
            offlineMapView.setCenter(new LatLong(centerLat, centerLon));
            int width = offlineMapView.getWidth();
            int height = offlineMapView.getHeight();
            if (width > 0 && height > 0) {
                double zoomLon = Math.log((360.0 / 256.0) * width / lonSpan) / Math.log(2);
                double zoomLat = Math.log((180.0 / 256.0) * height / latSpan) / Math.log(2);
                byte zoom = (byte) Math.floor(Math.min(zoomLon, zoomLat));
                zoom = (byte) Math.max(0, Math.min(20, zoom));
                offlineMapView.setZoomLevel(zoom);
            }
        } else {
            if (map == null) return;
            int width = onlineMapView.getWidth();
            if (width <= 0) {
                onlineMapView.post(() -> fitToTrack());
                return;
            }
            double zoom = Math.log(360.0 / (maxSpan * 256.0 / width)) / Math.log(2.0);
            zoom = Math.min(20, Math.max(1, zoom));
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(centerLat, centerLon), zoom));
        }
    }

    public void goToStart() {
        fitToTrack();
    }

    public void restoreCameraPosition() {
        double lat = settingsManager.getLastMapLat();
        double lon = settingsManager.getLastMapLon();
        double zoom = settingsManager.getLastMapZoom();
        if (lat != 0 && lon != 0) {
            if (map != null) {
                map.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lon), zoom));
            } else if (offlineMapView != null) {
                offlineMapView.setCenter(new LatLong(lat, lon));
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
            offlineRenderer.updateCursor(new LatLong(lat, lon), accuracyMeters);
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
            map.getStyle(style -> {
                routeRenderer.plotSamples(lastRouteSamples,
                        lastZoneThresholds[0], lastZoneThresholds[1], lastZoneThresholds[2]);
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

    // ------------------------------------------------------------------------
    // ZOOM HELPERS
    // ------------------------------------------------------------------------

    private void applyPendingZoomIfNeeded() {
        if (pendingZoomLat != null && pendingZoomLon != null) {
            AppLogger.d(TAG, "Applying pending zoom to " + pendingZoomLat + "," + pendingZoomLon);
            zoomToLocation(pendingZoomLat, pendingZoomLon);
        }
    }

    public void zoomToLocation(double lat, double lon) {
        if (offlineOnly && offlineMapView != null) {
            if (offlineMapView.getWidth() > 0 && offlineMapView.getHeight() > 0) {
                offlineMapView.setCenter(new LatLong(lat, lon));
                offlineMapView.setZoomLevel((byte) 15);
                AppLogger.d(TAG, "Zoomed offline map to location: " + lat + "," + lon);
                pendingZoomLat = null;
                pendingZoomLon = null;
            } else {
                pendingZoomLat = lat;
                pendingZoomLon = lon;
                AppLogger.d(TAG, "Offline map not ready, stored pending zoom");
            }
        } else if (map != null && mapReady) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lon), 15));
            AppLogger.d(TAG, "Zoomed online map to location: " + lat + "," + lon);
            pendingZoomLat = null;
            pendingZoomLon = null;
        } else {
            pendingZoomLat = lat;
            pendingZoomLon = lon;
            AppLogger.d(TAG, "Map not ready, stored pending zoom");
        }
    }

    public void setCurrentLocationForOffline(Location location) {
        this.currentLocationForOffline = location;
        AppLogger.d(TAG, "setCurrentLocationForOffline: " + (location != null ? location.getLatitude() + "," + location.getLongitude() : "null"));
    }

    public void scheduleZoomToTrackWhenReady() {
        AppLogger.d(TAG, "scheduleZoomToTrackWhenReady: offlineOnly=" + offlineOnly);
        if (!offlineOnly) {
            AppLogger.d(TAG, "Online map – zooming immediately");
            goToStart();
            return;
        }
        if (offlineMapView == null) {
            AppLogger.d(TAG, "offlineMapView is null");
            return;
        }
        int width = offlineMapView.getWidth();
        int height = offlineMapView.getHeight();
        AppLogger.d(TAG, "Offline map dimensions: width=" + width + ", height=" + height);
        if (width > 0 && height > 0) {
            AppLogger.d(TAG, "Offline map already laid out – zooming now");
            goToStart();
            applyPendingZoomIfNeeded();
            return;
        }
        if (offlineZoomScheduled) {
            AppLogger.d(TAG, "Offline zoom already scheduled – ignoring");
            return;
        }
        offlineZoomScheduled = true;
        AppLogger.d(TAG, "Scheduling offline zoom after layout");
        offlineMapView.getViewTreeObserver().addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                AppLogger.d(TAG, "Offline map layout completed – zooming");
                offlineMapView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                offlineZoomScheduled = false;
                goToStart();
                applyPendingZoomIfNeeded();
            }
        });
    }

    /**
     * Waits for the map (online or offline) to become ready and laid out,
     * then centers and zooms to the given location (zoom level 15).
     * Only the first call per helper instance will be honoured.
     */
    public void zoomToLocationWhenReady(double lat, double lon) {
        if (hasZoomedToLiveLocation) return;
        hasZoomedToLiveLocation = true;

        if (offlineOnly && offlineMapView != null) {
            if (offlineMapView.getWidth() > 0 && offlineMapView.getHeight() > 0) {
                offlineMapView.setCenter(new LatLong(lat, lon));
                offlineMapView.setZoomLevel((byte) 15);
                hasCenteredOnce = true;  // Mark as centered after zoom
            } else {
                pendingZoomLat = lat;
                pendingZoomLon = lon;
                offlineMapView.getViewTreeObserver().addOnGlobalLayoutListener(
                        new ViewTreeObserver.OnGlobalLayoutListener() {
                            @Override
                            public void onGlobalLayout() {
                                offlineMapView.getViewTreeObserver().removeOnGlobalLayoutListener(this);
                                if (pendingZoomLat != null && pendingZoomLon != null) {
                                    offlineMapView.setCenter(new LatLong(pendingZoomLat, pendingZoomLon));
                                    offlineMapView.setZoomLevel((byte) 15);
                                    hasCenteredOnce = true;
                                    pendingZoomLat = pendingZoomLon = null;
                                }
                            }
                        }
                );
            }
        } else if (map != null && mapReady) {
            map.animateCamera(CameraUpdateFactory.newLatLngZoom(new LatLng(lat, lon), 15));
            hasCenteredOnce = true;
        } else if (map != null) {
            pendingZoomLat = lat;
            pendingZoomLon = lon;
        }
    }

    /**
     * Checks if a given point is currently visible on the map (with a 20% margin).
     */
    private boolean isPointVisible(double lat, double lon) {
        if (offlineOnly && offlineMapView != null) {
            int width = offlineMapView.getWidth();
            int height = offlineMapView.getHeight();
            if (width <= 0 || height <= 0) return false;

            org.mapsforge.core.model.LatLong center = offlineMapView.getModel().mapViewPosition.getCenter();
            if (center == null) return false;
            byte zoom = offlineMapView.getModel().mapViewPosition.getZoomLevel();

            // Mercator projection: convert lat/lon to pixel coordinates
            double tileSize = 256.0 * Math.pow(2, zoom);
            double centerPixelX = (center.longitude + 180.0) / 360.0 * tileSize;
            double centerPixelY = (1.0 - Math.log(Math.tan(Math.toRadians(center.latitude)) + 1.0 / Math.cos(Math.toRadians(center.latitude))) / Math.PI) / 2.0 * tileSize;

            double pointPixelX = (lon + 180.0) / 360.0 * tileSize;
            double pointPixelY = (1.0 - Math.log(Math.tan(Math.toRadians(lat)) + 1.0 / Math.cos(Math.toRadians(lat))) / Math.PI) / 2.0 * tileSize;

            double dx = Math.abs(pointPixelX - centerPixelX);
            double dy = Math.abs(pointPixelY - centerPixelY);

            // 20% margin
            double marginPixelsX = width * 0.2;
            double marginPixelsY = height * 0.2;

            return dx <= width / 2.0 + marginPixelsX && dy <= height / 2.0 + marginPixelsY;
        } else if (map != null && mapReady) {
            org.maplibre.android.geometry.LatLngBounds visibleBounds =
                    map.getProjection().getVisibleRegion().latLngBounds;
            if (visibleBounds == null) return false;
            double latSpan = visibleBounds.getLatNorth() - visibleBounds.getLatSouth();
            double lonSpan = visibleBounds.getLonEast() - visibleBounds.getLonWest();
            double latMargin = latSpan * 0.2;
            double lonMargin = lonSpan * 0.2;
            org.maplibre.android.geometry.LatLngBounds expandedBounds =
                    new org.maplibre.android.geometry.LatLngBounds.Builder()
                            .include(new LatLng(visibleBounds.getLatSouth() - latMargin,
                                    visibleBounds.getLonWest() - lonMargin))
                            .include(new LatLng(visibleBounds.getLatNorth() + latMargin,
                                    visibleBounds.getLonEast() + lonMargin))
                            .build();
            return expandedBounds.contains(new LatLng(lat, lon));
        }
        return false;
    }

    /**
     * Returns the visible bounds of the currently active map.
     * outBounds = [minLat, maxLat, minLon, maxLon]
     */
    public void getVisibleBounds(@NonNull double[] outBounds) {
        if (offlineOnly && offlineMapView != null) {
            org.mapsforge.core.model.LatLong center = offlineMapView.getModel().mapViewPosition.getCenter();
            byte zoom = offlineMapView.getModel().mapViewPosition.getZoomLevel();
            int width = offlineMapView.getWidth();
            int height = offlineMapView.getHeight();
            if (width > 0 && height > 0) {
                double lonPerPixel = 360.0 / (256 * Math.pow(2, zoom));
                double latPerPixel = 180.0 / (256 * Math.pow(2, zoom));
                double halfWidthDeg = (width / 2.0) * lonPerPixel;
                double halfHeightDeg = (height / 2.0) * latPerPixel;
                outBounds[0] = center.latitude - halfHeightDeg;
                outBounds[1] = center.latitude + halfHeightDeg;
                outBounds[2] = center.longitude - halfWidthDeg;
                outBounds[3] = center.longitude + halfWidthDeg;
            } else {
                outBounds[0] = -90; outBounds[1] = 90;
                outBounds[2] = -180; outBounds[3] = 180;
            }
        } else if (map != null && mapReady) {
            org.maplibre.android.geometry.LatLngBounds bounds = map.getProjection().getVisibleRegion().latLngBounds;
            if (bounds != null) {
                outBounds[0] = bounds.getLatSouth();
                outBounds[1] = bounds.getLatNorth();
                outBounds[2] = bounds.getLonWest();
                outBounds[3] = bounds.getLonEast();
            } else {
                outBounds[0] = -90; outBounds[1] = 90;
                outBounds[2] = -180; outBounds[3] = 180;
            }
        } else {
            outBounds[0] = -90; outBounds[1] = 90;
            outBounds[2] = -180; outBounds[3] = 180;
        }
    }

    public boolean isPointWithinMargin(@NonNull org.mapsforge.core.model.LatLong point, double marginFraction) {
        if (offlineOnly && offlineMapView != null) {
            int width = offlineMapView.getWidth();
            int height = offlineMapView.getHeight();
            if (width <= 0 || height <= 0) return false;

            org.mapsforge.core.model.LatLong center = offlineMapView.getModel().mapViewPosition.getCenter();
            if (center == null) return false;
            byte zoom = offlineMapView.getModel().mapViewPosition.getZoomLevel();

            // Mercator projection: convert lat/lon to pixel coordinates
            double tileSize = 256.0 * Math.pow(2, zoom);
            double centerPixelX = (center.longitude + 180.0) / 360.0 * tileSize;
            double centerPixelY = (1.0 - Math.log(Math.tan(Math.toRadians(center.latitude)) + 1.0 / Math.cos(Math.toRadians(center.latitude))) / Math.PI) / 2.0 * tileSize;

            double pointPixelX = (point.longitude + 180.0) / 360.0 * tileSize;
            double pointPixelY = (1.0 - Math.log(Math.tan(Math.toRadians(point.latitude)) + 1.0 / Math.cos(Math.toRadians(point.latitude))) / Math.PI) / 2.0 * tileSize;

            double dx = Math.abs(pointPixelX - centerPixelX);
            double dy = Math.abs(pointPixelY - centerPixelY);

            double marginPixelsX = width * marginFraction;
            double marginPixelsY = height * marginFraction;

            return dx <= width / 2.0 + marginPixelsX && dy <= height / 2.0 + marginPixelsY;
        } else if (map != null && mapReady) {
            // Existing online implementation unchanged
            double[] bounds = new double[4];
            getVisibleBounds(bounds);
            double minLat = bounds[0], maxLat = bounds[1], minLon = bounds[2], maxLon = bounds[3];
            double latSpan = maxLat - minLat;
            double lonSpan = maxLon - minLon;
            double marginLat = latSpan * marginFraction;
            double marginLon = lonSpan * marginFraction;
            return (point.latitude >= minLat - marginLat && point.latitude <= maxLat + marginLat &&
                    point.longitude >= minLon - marginLon && point.longitude <= maxLon + marginLon);
        }
        return false;
    }

    public void centerOnLocation(@NonNull org.mapsforge.core.model.LatLong point) {
        if (offlineOnly && offlineMapView != null) {
            offlineMapView.setCenter(point);
        } else if (map != null && mapReady) {
            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory.newLatLng(
                    new org.maplibre.android.geometry.LatLng(point.latitude, point.longitude)));
        }
    }

    public void onMapTouched() {
        if (!autoCenterEnabled) return;
        autoCenterEnabled = false;
        if (reenableAutoCenter != null) autoCenterHandler.removeCallbacks(reenableAutoCenter);
        reenableAutoCenter = () -> autoCenterEnabled = true;
        autoCenterHandler.postDelayed(reenableAutoCenter, 5000);
    }

    /**
     * Handles live location updates during recording.
     * Zooms to the first valid location, then re-centers only when the marker
     * moves outside the visible screen area (margin = 0) for BOTH online and offline maps.
     */
    public void updateLiveLocation(double lat, double lon) {
        if (lat == 0.0 && lon == 0.0) return;

        org.mapsforge.core.model.LatLong point = new org.mapsforge.core.model.LatLong(lat, lon);

        // First valid location: zoom to it (only once)
        if (!hasZoomedToLiveLocation) {
            hasZoomedToLiveLocation = true;
            zoomToLocation(lat, lon);
            return;
        }

        // Apply margin-based centering to BOTH online and offline maps
        if (!isPointWithinMargin(point, 0.0)) {
            centerOnLocation(point);
        }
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

    /**
     * Clears all remote user markers and places new ones at the given coordinates.
     * Works with both MapLibre (online) and Mapsforge (offline).
     */
    public void updateRemoteMarkers(List<org.mapsforge.core.model.LatLong> positions) {
        if (isOfflineOnly()) {
            // --- Offline (Mapsforge) ---
            if (offlineMapView == null) return;

            // Remove existing remote markers
            for (org.mapsforge.map.layer.overlay.Circle circle : remoteMarkersOffline) {
                offlineMapView.getLayerManager().getLayers().remove(circle);
            }
            remoteMarkersOffline.clear();

            if (positions.isEmpty()) return;

            org.mapsforge.core.graphics.Paint fillPaint =
                    org.mapsforge.map.android.graphics.AndroidGraphicFactory.INSTANCE.createPaint();
            fillPaint.setColor(android.graphics.Color.RED);
            fillPaint.setStyle(org.mapsforge.core.graphics.Style.FILL);

            org.mapsforge.core.graphics.Paint strokePaint =
                    org.mapsforge.map.android.graphics.AndroidGraphicFactory.INSTANCE.createPaint();
            strokePaint.setColor(android.graphics.Color.DKGRAY);
            strokePaint.setStyle(org.mapsforge.core.graphics.Style.STROKE);
            strokePaint.setStrokeWidth(2);

            float radiusMeters = 15f;

            for (org.mapsforge.core.model.LatLong pos : positions) {
                org.mapsforge.map.layer.overlay.Circle circle =
                        new org.mapsforge.map.layer.overlay.Circle(pos, radiusMeters, fillPaint, strokePaint);
                offlineMapView.getLayerManager().getLayers().add(circle);
                remoteMarkersOffline.add(circle);
            }
            offlineMapView.invalidate();

        } else {
            // --- Online (MapLibre) ---
            if (onlineMapView == null || onlineMapView.isDestroyed()) return;

            // Clear old markers
            for (org.maplibre.android.annotations.Marker marker : remoteMarkersOnline) {
                marker.remove();
            }
            remoteMarkersOnline.clear();

            if (positions.isEmpty()) return;

            onlineMapView.getMapAsync(map -> {
                for (org.mapsforge.core.model.LatLong pos : positions) {
                    // Create the red dot bitmap (online)
                    int size = 24;
                    android.graphics.Bitmap androidBitmap = android.graphics.Bitmap.createBitmap(
                            size, size, android.graphics.Bitmap.Config.ARGB_8888);
                    android.graphics.Canvas canvas = new android.graphics.Canvas(androidBitmap);
                    android.graphics.Paint paint = new android.graphics.Paint();
                    paint.setColor(android.graphics.Color.RED);
                    paint.setAntiAlias(true);
                    paint.setStyle(android.graphics.Paint.Style.FILL);
                    canvas.drawCircle(size / 2f, size / 2f, size / 2f - 2, paint);

                    org.maplibre.android.annotations.Icon icon =
                            org.maplibre.android.annotations.IconFactory.getInstance(
                                    onlineMapView.getContext()).fromBitmap(androidBitmap);

                    org.maplibre.android.annotations.MarkerOptions options =
                            new org.maplibre.android.annotations.MarkerOptions()
                                    .position(new org.maplibre.android.geometry.LatLng(
                                            pos.latitude, pos.longitude))
                                    .title("Remote user")
                                    .setIcon(icon);
                    org.maplibre.android.annotations.Marker marker = map.addMarker(options);
                    remoteMarkersOnline.add(marker);
                }
            });
        }
    }
}