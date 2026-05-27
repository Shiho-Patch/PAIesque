package org.ojrandom.paiesque.analysis;

import android.graphics.Color;
import android.util.Log;

import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.LineLayer;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.android.annotations.MarkerOptions;
import org.mapsforge.core.model.LatLong;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;

public class RouteRenderer {

    private static final String TAG = "RouteRenderer";

    private final MapLibreMap map;
    private final MapView mapView;
    private List<RecordSample> samples;
    private int lowBoundary = 120, highBoundary = 150;
    private int activityThresholdBpm = 46;
    private org.maplibre.android.annotations.Marker cursorMarker;
    private boolean styleReady = false;

    public RouteRenderer(MapLibreMap map, MapView mapView) {
        this.map = map;
        this.mapView = mapView;
    }

    public void plotSamples(List<RecordSample> data, int thresholdBpm, int lowBpm, int highBpm) {
        this.samples = data;
        this.activityThresholdBpm = thresholdBpm;
        lowBoundary = lowBpm;
        highBoundary = highBpm;

        if (samples == null || samples.isEmpty()) {
            return;
        }

        // Remove old layers and marker
        map.getStyle(style -> {
            removeOldLayers(style);
            addColoredRoute(style);
            createMarkerAtFirstValidCoordinate();
            styleReady = true;
        });
    }

    public void updateMarkerToTime(float offsetSec) {
        if (samples == null || samples.isEmpty()) {
            return;
        }

        long targetMs = samples.get(0).timestampUtcMillis + (long) (offsetSec * 1000);
        RecordSample best = null;
        long bestDiff = Long.MAX_VALUE;
        for (RecordSample s : samples) {
            long diff = Math.abs(s.timestampUtcMillis - targetMs);
            if (diff < bestDiff) {
                bestDiff = diff;
                best = s;
            }
        }

        if (best == null || (best.latitude == 0.0 && best.longitude == 0.0)) {
            return;
        }

        final double lat = best.latitude;
        final double lon = best.longitude;

        // Create marker if it doesn't exist (e.g., if plotSamples wasn't called yet)
        if (cursorMarker == null && styleReady) {
            createMarkerAtFirstValidCoordinate();
        }

        // Update marker position
        if (cursorMarker != null) {
            cursorMarker.setPosition(new LatLng(lat, lon));
        }

        // Animate camera – ensure map is ready
        mapView.post(() -> {
            if (map != null) {
                map.animateCamera(CameraUpdateFactory.newLatLng(new LatLng(lat, lon)));
            }
        });
    }

    private void createMarkerAtFirstValidCoordinate() {
        if (samples == null) return;
        RecordSample first = null;
        for (RecordSample s : samples) {
            if (s.latitude != 0.0 || s.longitude != 0.0) {
                first = s;
                break;
            }
        }
        if (first != null) {
            cursorMarker = map.addMarker(new MarkerOptions()
                    .position(new LatLng(first.latitude, first.longitude)));
        }
    }

    /**
     * Directly updates the online map position (marker + camera).
     * Called from MapHelper when the chart cursor moves.
     */
    public void updatePosition(LatLong position) {
        if (map == null || position == null) return;
        final double lat = position.latitude;
        final double lon = position.longitude;
        if (cursorMarker != null) {
            cursorMarker.setPosition(new LatLng(lat, lon));
        }
        mapView.post(() -> {
            if (map != null) {
                map.animateCamera(CameraUpdateFactory.newLatLng(new LatLng(lat, lon)));
            }
        });
    }

    private void removeOldLayers(Style style) {
        String[] names = {"route-sub", "route-low", "route-moderate", "route-high"};
        for (String name : names) {
            if (style.getLayer(name + "-layer") != null) {
                style.removeLayer(name + "-layer");
            }
            if (style.getSource(name) != null) {
                style.removeSource(name);
            }
        }
        if (cursorMarker != null) {
            map.removeMarker(cursorMarker);
            cursorMarker = null;
        }
    }

    private void addColoredRoute(Style style) {
        addColoredRoute(style, "route-sub", 3, Color.parseColor("#909090"));
        addColoredRoute(style, "route-low", 0, Color.parseColor("#4CAF50"));
        addColoredRoute(style, "route-moderate", 1, Color.parseColor("#FFC107"));
        addColoredRoute(style, "route-high", 2, Color.parseColor("#FF5252"));
    }

    private void addColoredRoute(Style style, String name, int zone, int color) {
        String geoJson = buildGeoJsonForZone(zone);
        if (geoJson == null || geoJson.isEmpty()) return;
        GeoJsonSource source = new GeoJsonSource(name, geoJson);
        style.addSource(source);
        LineLayer layer = new LineLayer(name + "-layer", name);
        layer.setProperties(
                PropertyFactory.lineColor(color),
                PropertyFactory.lineWidth(8f));
        style.addLayer(layer);
    }

    private String buildGeoJsonForZone(int zone) {
        if (samples == null) return null;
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

            if (!correctZone || gap) {
                if (currentCoords.size() > 1) {
                    features.add(makeFeature(currentCoords));
                }
                currentCoords = new JsonArray();

                if (!correctZone && hasLastCoord && !gap) {
                    JsonArray prevPoint = new JsonArray();
                    prevPoint.add(lastLon);
                    prevPoint.add(lastLat);
                    currentCoords.add(prevPoint);
                }
            }

            if (correctZone && !gap) {
                JsonArray point = new JsonArray();
                point.add(s.longitude);
                point.add(s.latitude);
                currentCoords.add(point);
            }

            if (!gap) {
                lastLat = s.latitude;
                lastLon = s.longitude;
                hasLastCoord = true;
            }
            lastTimestamp = s.timestampUtcMillis;
        }

        if (currentCoords.size() > 1) {
            features.add(makeFeature(currentCoords));
        }

        if (features.size() == 0) return null;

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
        if (hr < lowBoundary) return 0;
        if (hr < highBoundary) return 1;
        return 2;
    }
}