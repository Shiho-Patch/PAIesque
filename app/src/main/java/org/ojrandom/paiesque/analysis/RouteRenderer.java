package org.ojrandom.paiesque.analysis;

import android.graphics.Color;

import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.android.annotations.MarkerOptions;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;

import org.ojrandom.paiesque.data.AppConstants;

public class RouteRenderer {

    private final MapLibreMap map;
    private List<RecordSample> samples;
    private int lowBoundary = 120, highBoundary = 150;
    private org.maplibre.android.annotations.Marker cursorMarker;

    public RouteRenderer(MapLibreMap map) {
        this.map = map;
    }

    public void plotSamples(List<RecordSample> data, int lowBpm, int highBpm) {
        this.samples = data;
        lowBoundary = lowBpm;
        highBoundary = highBpm;

        if (samples == null || samples.isEmpty()) return;

        map.getStyle(style -> {
            // Remove all previous route layers and sources
            removeOldLayers(style);

            // Create GeoJSON for each zone with correct segmenting
            addColoredRoute(style, "route-low", 0, Color.parseColor("#4CAF50"));
            addColoredRoute(style, "route-moderate", 1, Color.parseColor("#FFC107"));
            addColoredRoute(style, "route-high", 2, Color.parseColor("#FF5252"));

            // Cursor marker at first valid point
            RecordSample first = null;
            for (RecordSample s : samples) {
                if (s.latitude != 0.0 || s.longitude != 0.0) { first = s; break; }
            }
            if (first != null) {
                cursorMarker = map.addMarker(new MarkerOptions()
                        .position(new LatLng(first.latitude, first.longitude)));
            }
        });
    }

    public void updateMarkerToTime(float offsetSec) {
        if (samples == null || cursorMarker == null || samples.isEmpty()) return;
        long targetMs = samples.get(0).timestampUtcMillis + (long)(offsetSec * 1000);
        RecordSample best = null;
        long bestDiff = Long.MAX_VALUE;
        for (RecordSample s : samples) {
            long d = Math.abs(s.timestampUtcMillis - targetMs);
            if (d < bestDiff) { bestDiff = d; best = s; }
        }
        if (best != null && (best.latitude != 0.0 || best.longitude != 0.0)) {
            cursorMarker.setPosition(new LatLng(best.latitude, best.longitude));
            map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory
                    .newLatLng(new LatLng(best.latitude, best.longitude)));
        }
    }

    public void goToStart() {
        if (samples == null || samples.isEmpty()) return;
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory
                        .newLatLngZoom(new LatLng(s.latitude, s.longitude), 12));
                return;
            }
        }
    }

    public void clearAllLayers() {
        map.getStyle(this::removeOldLayers);
    }

    // ---------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------

    private void removeOldLayers(Style style) {
        String[] names = {"route-low", "route-moderate", "route-high"};
        for (String name : names) {
            if (style.getLayer(name + "-layer") != null)
                style.removeLayer(name + "-layer");
            if (style.getSource(name) != null)
                style.removeSource(name);
        }
        if (cursorMarker != null) {
            map.removeMarker(cursorMarker);
            cursorMarker = null;
        }
    }

    /**
     * Add a coloured route for the given zone.
     */
    private void addColoredRoute(Style style, String name, int zone, int color) {
        String geoJson = buildGeoJsonForZone(zone);
        GeoJsonSource source = new GeoJsonSource(name, geoJson);
        style.addSource(source);

        LineLayer layer = new LineLayer(name + "-layer", name);
        layer.setProperties(
                PropertyFactory.lineColor(color),
                PropertyFactory.lineWidth(8f));
        style.addLayer(layer);
    }

    /**
     * Build a GeoJSON FeatureCollection with one LineString per continuous segment
     * of the given zone. Segments are broken on zone change and on gaps > 90 s.
     */
    private String buildGeoJsonForZone(int zone) {
        JsonObject collection = new JsonObject();
        collection.addProperty("type", "FeatureCollection");
        JsonArray features = new JsonArray();

        JsonArray currentCoords = new JsonArray();
        long lastTimestamp = -1;
        double lastLat = 0, lastLon = 0;
        boolean hasLastCoord = false;
        final long GAP_MS = (long)(AppConstants.MAX_RECORDING_INTERVAL_SEC * 1.5 * 1000);

        for (RecordSample s : samples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) continue;

            int sampleZone = getZone(s.heartRate);
            boolean correctZone = (sampleZone == zone);
            boolean gap = (lastTimestamp > 0 && s.timestampUtcMillis - lastTimestamp > GAP_MS);

            if (!correctZone || gap) {
                // finish current segment
                if (currentCoords.size() > 1) {
                    features.add(makeFeature(currentCoords));
                }
                currentCoords = new JsonArray();

                // Remember the last coordinate so the next segment can start from it
                // (handled below)
            }

            // Start a new segment if needed and this point belongs to the zone
            if (correctZone && !gap) {
                if (currentCoords.size() == 0 && hasLastCoord) {
                    // Start the segment from the last known coordinate to close any gap
                    JsonArray prevPoint = new JsonArray();
                    prevPoint.add(lastLon);
                    prevPoint.add(lastLat);
                    currentCoords.add(prevPoint);
                }
                JsonArray point = new JsonArray();
                point.add(s.longitude);
                point.add(s.latitude);
                currentCoords.add(point);
            }

            // Update last known coordinate and timestamp
            lastLat = s.latitude;
            lastLon = s.longitude;
            hasLastCoord = true;
            lastTimestamp = s.timestampUtcMillis;
        }

        // last segment
        if (currentCoords.size() > 1) {
            features.add(makeFeature(currentCoords));
        }

        collection.add("features", features);
        return collection.toString();
    }

    private JsonObject makeFeature(JsonArray coords) {
        JsonObject feature = new JsonObject();
        feature.addProperty("type", "Feature");
        JsonObject geometry = new JsonObject();
        geometry.addProperty("type", "LineString");
        geometry.add("coordinates", coords);
        feature.add("geometry", geometry);
        return feature;
    }

    private int getZone(int hr) {
        if (hr < lowBoundary) return 0;
        else if (hr < highBoundary) return 1;
        else return 2;
    }
}