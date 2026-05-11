package org.ojrandom.paiesque.analysis;

import android.os.Handler;
import android.os.Looper;
import android.content.Context;

import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.storage.FileSource;
import org.maplibre.android.offline.OfflineManager;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

public class OnlineTileManager {

    private static final String TAG = "OnlineTileManager";

    private final MapView mapView;
    private final MapLibreMap map;
    private final Context ctx;
    private TileServerConfig currentServer = null;
    private List<String[]> lastCustomHeaders = null;
    private boolean offlineOnly = false;

    private static final String OSM_RASTER_URL =
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png";

    public OnlineTileManager(Context context, MapView mapView, MapLibreMap map) {
        this.ctx = context;
        this.mapView = mapView;
        this.map = map;
    }

    /**
     * Public methods now accept an optional callback that is invoked
     * AFTER the new style has been applied.
     */
    public void setTileServer(TileServerConfig config, Runnable onStyleApplied) {
        this.currentServer = config;
        lastCustomHeaders = config != null && !config.customHeaders.isEmpty()
                ? config.customHeaders : null;
        configureCustomHeaders();
        applyStyle(onStyleApplied);
    }

    public void setTileServer(TileServerConfig config) {
        setTileServer(config, null);
    }

    public void setOfflineMode(boolean offline, Runnable onStyleApplied) {
        this.offlineOnly = offline;
        applyStyle(onStyleApplied);
    }

    public void setOfflineMode(boolean offline) {
        setOfflineMode(offline, null);
    }

    public boolean isOfflineOnly() {
        return offlineOnly;
    }

    public void setCacheMaxBytes(long maxBytes) {
        OfflineManager.getInstance(ctx).setMaximumAmbientCacheSize(
                maxBytes,
                new OfflineManager.FileSourceCallback() {
                    @Override public void onSuccess() { }
                    @Override public void onError(String error) { }
                });
    }

    public void destroy() {
        // No explicit cleanup needed
    }

    // ---------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------

    private void configureCustomHeaders() {
        final List<String[]> headers = lastCustomHeaders;
        if (headers != null && !headers.isEmpty()) {
            FileSource.getInstance(ctx).setResourceTransform((kind, url) -> {
                try {
                    HttpURLConnection conn =
                            (HttpURLConnection) new URL(url).openConnection();
                    for (String[] pair : headers) {
                        conn.setRequestProperty(pair[0], pair[1]);
                    }
                } catch (Exception ignored) {}
                return url;
            });
        } else {
            FileSource.getInstance(ctx).setResourceTransform(null);
        }
    }

    private void applyStyle(Runnable onStyleApplied) {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (offlineOnly) {
                map.setStyle(new Style.Builder().fromJson(
                        "{\"version\":8,\"sources\":{},\"layers\":[]}"));
                if (onStyleApplied != null) {
                    // Post after the style is set to give MapLibre a chance to load it
                    new Handler(Looper.getMainLooper()).post(onStyleApplied);
                }
                return;
            }

            if (currentServer == null || currentServer.isDefault) {
                String styleJson = buildRasterStyleJson(OSM_RASTER_URL);
                map.setStyle(new Style.Builder().fromJson(styleJson));
            } else {
                String tileUrl = currentServer.getEffectiveUrl()
                        .replace("{z}", "{z}")
                        .replace("{x}", "{x}")
                        .replace("{y}", "{y}");
                String styleJson = buildRasterStyleJson(tileUrl);
                map.setStyle(new Style.Builder().fromJson(styleJson));
            }

            if (onStyleApplied != null) {
                new Handler(Looper.getMainLooper()).post(onStyleApplied);
            }
        });
    }

    private String buildRasterStyleJson(String tileUrl) {
        return "{"
                + "\"version\":8,"
                + "\"name\":\"Raster OSM\","
                + "\"sources\":{\"osm-raster\":{"
                + "\"type\":\"raster\","
                + "\"tiles\":[\"" + tileUrl + "\"],"
                + "\"tileSize\":256,"
                + "\"attribution\":\"© OpenStreetMap contributors\""
                + "}},"
                + "\"layers\":[{"
                + "\"id\":\"osm-raster-layer\","
                + "\"type\":\"raster\","
                + "\"source\":\"osm-raster\","
                + "\"minzoom\":0,"
                + "\"maxzoom\":22"
                + "}]}";
    }
}