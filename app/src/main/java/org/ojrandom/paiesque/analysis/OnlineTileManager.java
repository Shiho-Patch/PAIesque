package org.ojrandom.paiesque.analysis;

import android.os.Handler;
import android.os.Looper;
import android.content.Context;

import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.storage.FileSource;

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

    // OpenStreetMap raster tile URL (replaces demotiles.maplibre.org)
    private static final String OSM_RASTER_URL =
            "https://tile.openstreetmap.org/{z}/{x}/{y}.png";

    public OnlineTileManager(Context context, MapView mapView, MapLibreMap map) {
        this.ctx = context;
        this.mapView = mapView;
        this.map = map;
    }

    public void setTileServer(TileServerConfig config) {
        this.currentServer = config;
        lastCustomHeaders = config.customHeaders.isEmpty() ? null : config.customHeaders;
        configureCustomHeaders();
        applyStyle();
    }

    public void setOfflineMode(boolean offline) {
        this.offlineOnly = offline;
        applyStyle();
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
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    for (String[] pair : headers) {
                        conn.setRequestProperty(pair[0], pair[1]);
                    }
                } catch (Exception ignored) {
                }
                return url;
            });
        } else {
            FileSource.getInstance(ctx).setResourceTransform(null);
        }
    }

    /**
     * Build a minimal style JSON that uses a raster tile source.
     * This mimics the same OSM tiles we had with osmdroid.
     */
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

    private void applyStyle() {
        new Handler(Looper.getMainLooper()).post(() -> {
            if (offlineOnly) {
                map.setStyle(new Style.Builder().fromJson(
                        "{\"version\":8,\"sources\":{},\"layers\":[]}"));
                return;
            }

            if (currentServer == null || currentServer.isDefault) {
                // Use OpenStreetMap raster tiles (same as osmdroid / MAPNIK)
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
        });
    }
}