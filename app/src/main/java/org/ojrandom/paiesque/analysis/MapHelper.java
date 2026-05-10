package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.graphics.Color;
import android.net.Uri;
import android.provider.DocumentsContract;

import androidx.annotation.NonNull;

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
import org.osmdroid.tileprovider.modules.MapTileFileArchiveProvider;

import java.util.*;

public class MapHelper {

    private final MapView mapView;
    private final Context ctx;
    private Marker marker;

    // Offline map folder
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

    /**
     * Switch to a different online tile server.
     * If offline files are active, the composite provider is rebuilt.
     */
    public void setTileServer(@NonNull TileServerConfig config) {
        this.currentServer = config;

        if (config.isDefault) {
            this.onlineTileSource = TileSourceFactory.MAPNIK;
            removeCustomHeaders();
        } else {
            this.onlineTileSource = config.createTileSource();
            applyCustomHeaders(config.customHeaders);
        }

        updateTileProvider();   // rebuild if offline files are present
    }

    /**
     * Toggle offline mode – stops/starts network requests.
     */
    public void setOfflineMode(boolean offline) {
        this.offlineOnly = offline;
        mapView.setUseDataConnection(!offline);
    }

    /**
     * Define the folder that contains offline map files.
     * If valid files are found, the composite provider is activated.
     */
    public void setOfflineFolder(Uri folderUri) {
        this.offlineFolderUri = folderUri;
        scanOfflineFolder();
        updateTileProvider();
    }

    /**
     * Returns the current list of offline tile sources (for UI display).
     */
    public List<ITileSource> getOfflineTileSources() {
        return new ArrayList<>(offlineTileSources);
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
            // Simple mode: use the default mapView.setTileSource()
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

        // 1. Offline archive modules (highest priority)
        for (ITileSource offline : offlineTileSources) {
            modules.add(new MapTileFileArchiveProvider(receiver, offline));
        }

        // 2. Standard tile cache
        modules.add(new MapTileFilesystemProvider(receiver, onlineTileSource));

        // 3. Online downloader (only if not offlineOnly)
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
    // Offline folder scanning (unchanged)
    // -------------------------------------------------------------------------

    private void scanOfflineFolder() {
        offlineTileSources.clear();
        if (offlineFolderUri == null) return;

        try {
            Uri childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                    offlineFolderUri, DocumentsContract.getTreeDocumentId(offlineFolderUri));
            android.database.Cursor cursor = ctx.getContentResolver().query(
                    childrenUri,
                    new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME},
                    null, null, null);

            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String docId = cursor.getString(0);
                    String name = cursor.getString(1);
                    if (name == null) continue;

                    String lower = name.toLowerCase();
                    if (lower.endsWith(".zip") || lower.endsWith(".mbtiles") || lower.endsWith(".gemf")) {
                        Uri fileUri = DocumentsContract.buildDocumentUriUsingTree(offlineFolderUri, docId);
                        try {
                            ITileSource src = FileBasedTileSource.getSource(fileUri.toString());
                            if (src != null) {
                                offlineTileSources.add(src);
                            }
                        } catch (Exception e) {
                            // invalid file, ignore
                        }
                    }
                }
                cursor.close();
            }
        } catch (Exception e) {
            // ignore scanning errors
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