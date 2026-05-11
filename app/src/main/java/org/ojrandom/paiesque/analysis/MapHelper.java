package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.net.Uri;

import androidx.annotation.NonNull;

import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.OnMapReadyCallback;

import java.util.List;

public class MapHelper {

    private final Context ctx;
    private final MapView mapView;
    private MapLibreMap map = null;
    private boolean mapReady = false;

    // Helper instances (created after map is ready)
    private OnlineTileManager onlineManager;
    private OfflineTileRepository offlineRepo;
    private RouteRenderer routeRenderer;
    private TileCacheManager cacheManager;

    // Pending settings (applied when map becomes ready)
    private TileServerConfig pendingTileServer = null;
    private Uri pendingOfflineFolder = null;
    private boolean pendingOfflineMode = false;
    private boolean pendingOfflineModeSet = false;

    private boolean offlineOnly = false;
    private OfflineScanListener scanListener;

    public MapHelper(Context context, MapView view, boolean offline) {
        this.ctx = context;
        this.mapView = view;
        this.offlineOnly = offline;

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
                    onlineManager.setTileServer(null);
                }
            }
        });
    }

    public void setTileServer(@NonNull TileServerConfig config) {
        if (mapReady) {
            onlineManager.setTileServer(config);
        } else {
            pendingTileServer = config;
        }
    }

    public void setOfflineMode(boolean offline) {
        this.offlineOnly = offline;
        if (mapReady) {
            onlineManager.setOfflineMode(offline);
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

    public void downloadCurrentArea(int minZoom, int maxZoom, Object cb) {
        if (mapReady) cacheManager.downloadCurrentArea(minZoom, maxZoom, cb);
    }

    public void plotSamples(List<RecordSample> data, int[] zoneThresholds) {
        if (mapReady) routeRenderer.plotSamples(data, zoneThresholds[1], zoneThresholds[2]);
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
        // No direct need; AnalysisActivity uses updateMarkerToTime directly
    }

    public interface OnCursorChangeListener {
        void onCursorChange(float timeOffsetSec);
    }

    public double getCurrentZoom() {
        if (mapReady && map != null) {
            return map.getCameraPosition().zoom;
        }
        return 12.0;
    }
}