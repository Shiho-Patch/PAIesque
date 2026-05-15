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

public class RouteRenderer {

    private final MapLibreMap map;
    private List<RecordSample> samples;
    private int lowBoundary = 120, highBoundary = 150;
    private int activityThresholdBpm = 46;
    private org.maplibre.android.annotations.Marker cursorMarker;

    public RouteRenderer(MapLibreMap map) {
        this.map = map;
    }

    public void plotSamples(List<RecordSample> data, int thresholdBpm, int lowBpm, int highBpm) {
        this.samples = data;
        this.activityThresholdBpm = thresholdBpm;
        lowBoundary = lowBpm;
        highBoundary = highBpm;

        if (samples == null || samples.isEmpty()) return;

        map.getStyle(style -> {
            removeOldLayers(style);

            addColoredRoute(style, "route-sub",     3, Color.parseColor("#909090"));
            addColoredRoute(style, "route-low",     0, Color.parseColor("#4CAF50"));
            addColoredRoute(style, "route-moderate",1, Color.parseColor("#FFC107"));
            addColoredRoute(style, "route-high",    2, Color.parseColor("#FF5252"));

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

    // ---------------------------------------------------------------
    // Private helpers
    // ---------------------------------------------------------------

    private void removeOldLayers(Style style) {
        String[] names = {"route-sub", "route-low", "route-moderate", "route-high"};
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

    private String buildGeoJsonForZone(int zone) {
        JsonObject collection = new JsonObject();
        collection.addProperty("type", "FeatureCollection");
        JsonArray features = new JsonArray();

        JsonArray currentCoords = new JsonArray();
        long lastTimestamp = -1;
        final long GAP_MS = 90_000;
        double lastLat = 0, lastLon = 0;
        boolean hasLastCoord = false;

        for (RecordSample s : samples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) continue;

            int sampleZone = getZone(s.heartRate);
            boolean correctZone = (sampleZone == zone);
            boolean gap = (lastTimestamp > 0 && s.timestampUtcMillis - lastTimestamp > GAP_MS);

            // End current segment on zone change OR gap
            if (!correctZone || gap) {
                if (currentCoords.size() > 1) {
                    features.add(makeFeature(currentCoords));
                }
                currentCoords = new JsonArray();

                // If it's a zone change without a gap, bridge with the previous point
                if (!correctZone && hasLastCoord && !gap) {
                    JsonArray prevPoint = new JsonArray();
                    prevPoint.add(lastLon);
                    prevPoint.add(lastLat);
                    currentCoords.add(prevPoint);
                }
            }

            // Add the current point to the segment if it belongs to the zone and is not in a gap
            if (correctZone && !gap) {
                JsonArray point = new JsonArray();
                point.add(s.longitude);
                point.add(s.latitude);
                currentCoords.add(point);
            }

            // Remember the last valid coordinate and timestamp
            if (!gap) {
                lastLat = s.latitude;
                lastLon = s.longitude;
                hasLastCoord = true;
            }
            lastTimestamp = s.timestampUtcMillis;
        }

        // Add the final segment if it exists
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
        if (hr < activityThresholdBpm) return 3;
        if (hr < lowBoundary)           return 0;
        if (hr < highBoundary)          return 1;
        return 2;
    }
}