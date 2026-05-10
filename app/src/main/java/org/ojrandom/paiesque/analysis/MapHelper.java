package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.graphics.Color;

import androidx.annotation.NonNull;

import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.BoundingBox;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polyline;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MapHelper {

    private final MapView mapView;
    private final Context ctx;
    private Marker marker;
    private List<RecordSample> samples;
    private int lowBoundary = 120, highBoundary = 150;

    private boolean offlineOnly = false;

    private TileServerConfig currentServer = null;

    private List<String> lastCustomHeaderKeys = new ArrayList<>();

    public interface OnCursorChangeListener {
        void onCursorChange(float timeOffsetSec);
    }
    private OnCursorChangeListener cursorListener;

    public MapHelper(Context context, MapView view, boolean offline) {
        this.ctx = context;
        this.mapView = view;
        this.offlineOnly = offline;

        // Keep the standard OpenStreetMap tiles (light theme)
        mapView.setTileSource(org.osmdroid.tileprovider.tilesource.TileSourceFactory.MAPNIK);
        mapView.setMultiTouchControls(true);
        mapView.setUseDataConnection(!offlineOnly);
        mapView.getController().setZoom(12.0);
    }

    public void setTileServer(@NonNull TileServerConfig config) {
        this.currentServer = config;
        OnlineTileSourceBase onlineTileSource;

        if (config.isDefault) {
            // Use the built‑in source, no custom headers
            onlineTileSource = TileSourceFactory.MAPNIK;
            removeCustomHeaders();
        } else {
            onlineTileSource = config.createTileSource();
            applyCustomHeaders(config.customHeaders);
        }

        mapView.setTileSource(onlineTileSource);
        mapView.setUseDataConnection(!offlineOnly);
    }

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

    public void setOfflineMode(boolean offline) {
        this.offlineOnly = offline;
        mapView.setUseDataConnection(!offline);
    }

    public void setCursorChangeListener(OnCursorChangeListener listener) {
        this.cursorListener = listener;
    }

    /**
     * Draw the route using colour‑coded segments based on heart rate zone.
     * Points with latitude=0 and longitude=0 are skipped.
     */
    public void plotSamples(List<RecordSample> data, int[] zoneThresholds) {
        this.samples = data;
        lowBoundary = zoneThresholds[1];   // e.g. 120 bpm
        highBoundary = zoneThresholds[2];  // e.g. 150 bpm

        if (samples == null || samples.isEmpty()) return;

        // Clear old overlays
        mapView.getOverlays().clear();

        // Draw polyline segments per zone, skipping (0,0)
        Polyline currentLine = null;
        int currentZone = -1;
        GeoPoint lastPt = null;

        for (RecordSample s : samples) {
            // Skip invalid coordinates
            if (s.latitude == 0.0 && s.longitude == 0.0) {
                // End current line if any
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
                    // This shouldn't happen because we reset currentLine on gap,
                    // but just in case, start fresh segment
                    currentLine.addPoint(lastPt);
                }
                // When starting a new segment, do not connect to previous valid point;
                // we want a broken line after a gap.
            }
            currentLine.addPoint(gp);
            lastPt = gp;
        }

        // Add a marker at the first valid location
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

        // Zoom to fit valid points only
        BoundingBox bbox = BoundingBox.fromGeoPoints(getGeoPoints());
        if (bbox != null) {
            mapView.zoomToBoundingBox(bbox, true, 100);
        }

        mapView.invalidate();
    }

    /** Move the map marker to the sample closest to the given time offset (seconds from start) */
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
            if (best.latitude == 0.0 && best.longitude == 0.0) return; // skip invalid coordinates
            GeoPoint newPos = new GeoPoint(best.latitude, best.longitude);
            marker.setPosition(newPos);

            // Auto‑pan the map if the marker is outside the visible area
            BoundingBox visibleBox = mapView.getBoundingBox();
            if (visibleBox != null && !visibleBox.contains(newPos)) {
                mapView.getController().animateTo(newPos);
            }
            mapView.invalidate();
        }
    }

    /** Animate to the first valid recorded point */
    public void goToStart() {
        if (samples == null || samples.isEmpty()) return;
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                GeoPoint start = new GeoPoint(s.latitude, s.longitude);
                mapView.getController().animateTo(start);
                return;
            }
        }
    }

    public void onDestroy() {
        mapView.onDetach();
    }

    // ---- internal helpers ----

    private int getZone(int hr) {
        if (hr < lowBoundary) return 0;
        else if (hr < highBoundary) return 1;
        else return 2;
    }

    private int getZoneColor(int zone) {
        switch (zone) {
            case 0: return Color.parseColor("#4CAF50");   // green
            case 1: return Color.parseColor("#FFC107");   // yellow
            default: return Color.parseColor("#FF5252");  // red
        }
    }

    /** Build a list of GeoPoints from valid samples only (excluding 0,0) */
    private List<GeoPoint> getGeoPoints() {
        List<GeoPoint> pts = new ArrayList<>();
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                pts.add(new GeoPoint(s.latitude, s.longitude));
            }
        }
        return pts;
    }
}