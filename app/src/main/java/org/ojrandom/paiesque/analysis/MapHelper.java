package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;

import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.OnMapReadyCallback;
import org.maplibre.android.maps.Style;
import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.managers.SettingsManager;

import java.util.List;

public class MapHelper {

    private final Context ctx;
    private final MapView mapView;
    private MapLibreMap map = null;
    private boolean mapReady = false;

    private OnlineTileManager onlineManager;
    private OfflineTileRepository offlineRepo;
    private RouteRenderer routeRenderer;
    private TileCacheManager cacheManager;

    private TileServerConfig pendingTileServer = null;
    private Uri pendingOfflineFolder = null;
    private boolean pendingOfflineMode = false;
    private boolean pendingOfflineModeSet = false;

    private boolean offlineOnly = false;
    private OfflineScanListener scanListener;
    private SettingsManager settingsManager;

    // Remember the last plotted route so we can re‑draw after a style change
    private List<RecordSample> lastRouteSamples = null;
    private int[] lastZoneThresholds = null;

    public MapHelper(Context context, MapView view, boolean offline) {
        this.ctx = context;
        this.mapView = view;
        this.offlineOnly = offline;
        this.settingsManager = ((PaiesqueApplication) ctx.getApplicationContext())
                .getDataManager().getSettingsManager();

        view.getMapAsync(new OnMapReadyCallback() {
            @Override
            public void onMapReady(MapLibreMap map) {
                MapHelper.this.map = map;
                mapReady = true;

                onlineManager = new OnlineTileManager(ctx, mapView, map);
                offlineRepo   = new OfflineTileRepository(ctx, map);
                routeRenderer = new RouteRenderer(map);
                cacheManager  = new TileCacheManager(ctx, map);

                // Apply any pending settings
                if (pendingTileServer != null) {
                    onlineManager.setTileServer(pendingTileServer);
                }
                if (pendingOfflineFolder != null) {
                    offlineRepo.setOfflineFolder(pendingOfflineFolder);
                    fireScanCompleted();
                }
                if (pendingOfflineModeSet) {
                    setOfflineMode(pendingOfflineMode);
                }

                // Default style if no custom server was set
                if (pendingTileServer == null) {
                    // Apply initial style, then replot
                    onlineManager.setTileServer(null, () -> rePlotAfterStyleChange());
                }

                // Restore persisted offline mode
                boolean savedOffline = settingsManager.getBooleanSetting(
                        AppConstants.Settings.KEY_OFFLINE_MODE, false);
                if (savedOffline && !offlineOnly) {
                    setOfflineMode(true);
                }

                // Re‑plot route if one was set before map became ready
                rePlotAfterStyleChange();
            }
        });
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
            onlineManager.setOfflineMode(offline, () -> rePlotAfterStyleChange());
        } else {
            pendingOfflineMode = offline;
            pendingOfflineModeSet = true;
        }
    }

    public void setOfflineFolder(Uri folderUri) {
        if (mapReady) {
            offlineRepo.setOfflineFolder(folderUri);
            fireScanCompleted();
        } else {
            pendingOfflineFolder = folderUri;
        }
    }

    public void refreshOfflineFolder() {
        if (mapReady) {
            offlineRepo.refresh();
            fireScanCompleted();
        }
    }

    public List<ITileSource> getOfflineTileSources() {
        return mapReady ? offlineRepo.getTileSources() : java.util.Collections.emptyList();
    }

    public String getOfflineSourceDisplayName(ITileSource src) {
        return mapReady ? offlineRepo.getDisplayName(src) : src.name();
    }

    public void removeOfflineFile(ITileSource source) {
        if (mapReady) offlineRepo.removeFile(source);
    }

    public long getCacheSizeBytes() {
        return mapReady ? cacheManager.getCacheSizeBytes() : 0L;
    }

    public void clearCache() {
        if (mapReady) cacheManager.clearCache();
    }

    public void plotSamples(List<RecordSample> data, int[] zoneThresholds) {
        lastRouteSamples = data;
        lastZoneThresholds = zoneThresholds;
        if (mapReady) {
            routeRenderer.plotSamples(data, zoneThresholds[1], zoneThresholds[2]);
        }
    }

    public void updateMarkerToTime(float offsetSec) {
        if (mapReady) routeRenderer.updateMarkerToTime(offsetSec);
    }

    public void goToStart() {
        if (mapReady) routeRenderer.goToStart();
    }

    public void onDestroy() {
        if (mapView != null) mapView.onDestroy();
    }

    public double getCurrentZoom() {
        if (mapReady && map != null) return map.getCameraPosition().zoom;
        return 12.0;
    }

    public boolean isOfflineOnly() {
        return mapReady && onlineManager.isOfflineOnly();
    }

    public void setOfflineScanListener(OfflineScanListener listener) {
        this.scanListener = listener;
    }

    public interface OfflineScanListener {
        void onScanComplete(int numSources);
    }

    private void fireScanCompleted() {
        if (scanListener != null) {
            int num = offlineRepo.getTileSources().size();
            scanListener.onScanComplete(num);
        }
    }

    public void setCursorChangeListener(OnCursorChangeListener listener) {
        // Not directly used; AnalysisActivity calls updateMarkerToTime
    }

    public interface OnCursorChangeListener {
        void onCursorChange(float timeOffsetSec);
    }

    // ---------------------------------------------------------------
    // Private helper: re‑plot route after a style reload
    // ---------------------------------------------------------------

    private void rePlotAfterStyleChange() {
        if (mapReady && lastRouteSamples != null && lastZoneThresholds != null) {
            map.getStyle(new Style.OnStyleLoaded() {
                @Override
                public void onStyleLoaded(Style style) {
                    routeRenderer.plotSamples(lastRouteSamples,
                            lastZoneThresholds[1], lastZoneThresholds[2]);
                }
            });
        }
    }
}