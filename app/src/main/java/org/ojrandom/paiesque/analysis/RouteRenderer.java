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
    private GeoJsonSource lowSource, moderateSource, highSource;
    private org.maplibre.android.annotations.Marker cursorMarker;

    private List<RecordSample> samples;
    private int lowBoundary = 120, highBoundary = 150;

    public RouteRenderer(MapLibreMap map) {
        this.map = map;
    }

    public void plotSamples(List<RecordSample> data, int lowBpm, int highBpm) {
        this.samples = data;
        lowBoundary = lowBpm;
        highBoundary = highBpm;

        if (samples == null || samples.isEmpty()) return;

        map.getStyle(style -> {
            removeOldLayers(style);

            JsonObject lowGeoJson = createGeoJsonForZone(0);
            JsonObject modGeoJson = createGeoJsonForZone(1);
            JsonObject highGeoJson = createGeoJsonForZone(2);

            lowSource = new GeoJsonSource("route-low", lowGeoJson.toString());
            moderateSource = new GeoJsonSource("route-moderate", modGeoJson.toString());
            highSource = new GeoJsonSource("route-high", highGeoJson.toString());

            style.addSource(lowSource);
            style.addSource(moderateSource);
            style.addSource(highSource);

            LineLayer lowLayer = new LineLayer("route-low-layer", "route-low");
            lowLayer.setProperties(
                    PropertyFactory.lineColor(Color.parseColor("#4CAF50")),
                    PropertyFactory.lineWidth(3f));
            style.addLayer(lowLayer);

            LineLayer modLayer = new LineLayer("route-moderate-layer", "route-moderate");
            modLayer.setProperties(
                    PropertyFactory.lineColor(Color.parseColor("#FFC107")),
                    PropertyFactory.lineWidth(3f));
            style.addLayer(modLayer);

            LineLayer highLayer = new LineLayer("route-high-layer", "route-high");
            highLayer.setProperties(
                    PropertyFactory.lineColor(Color.parseColor("#FF5252")),
                    PropertyFactory.lineWidth(3f));
            style.addLayer(highLayer);

            // Cursor marker at first valid point
            RecordSample first = null;
            for (RecordSample s : samples) {
                if (s.latitude != 0.0 || s.longitude != 0.0) { first = s; break; }
            }
            if (first != null) {
                cursorMarker = map.addMarker(new MarkerOptions()
                        .position(new LatLng(first.latitude, first.longitude)));
                map.animateCamera(org.maplibre.android.camera.CameraUpdateFactory
                        .newLatLngZoom(new LatLng(first.latitude, first.longitude), 12));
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
        if (style.getLayer("route-low-layer") != null) style.removeLayer("route-low-layer");
        if (style.getLayer("route-moderate-layer") != null) style.removeLayer("route-moderate-layer");
        if (style.getLayer("route-high-layer") != null) style.removeLayer("route-high-layer");
        if (style.getSource("route-low") != null) style.removeSource("route-low");
        if (style.getSource("route-moderate") != null) style.removeSource("route-moderate");
        if (style.getSource("route-high") != null) style.removeSource("route-high");
        if (cursorMarker != null) {
            map.removeMarker(cursorMarker);
            cursorMarker = null;
        }
    }

    private JsonObject createGeoJsonForZone(int zone) {
        JsonObject featureCollection = new JsonObject();
        featureCollection.addProperty("type", "FeatureCollection");
        JsonArray features = new JsonArray();
        JsonObject feature = new JsonObject();
        feature.addProperty("type", "Feature");
        JsonObject geometry = new JsonObject();
        geometry.addProperty("type", "LineString");
        JsonArray coords = new JsonArray();
        for (RecordSample s : samples) {
            if (s.latitude == 0.0 && s.longitude == 0.0) continue;
            if (getZone(s.heartRate) == zone) {
                JsonArray point = new JsonArray();
                point.add(s.longitude);
                point.add(s.latitude);
                coords.add(point);
            }
        }
        geometry.add("coordinates", coords);
        feature.add("geometry", geometry);
        features.add(feature);
        featureCollection.add("features", features);
        return featureCollection;
    }

    private int getZone(int hr) {
        if (hr < lowBoundary) return 0;
        else if (hr < highBoundary) return 1;
        else return 2;
    }
}