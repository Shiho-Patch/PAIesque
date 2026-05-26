package org.ojrandom.paiesque.analysis;

import android.graphics.Color;

import org.mapsforge.core.graphics.Cap;
import org.mapsforge.core.graphics.Join;
import org.mapsforge.core.graphics.Paint;
import org.mapsforge.core.graphics.Style;
import org.mapsforge.core.model.LatLong;
import org.mapsforge.map.android.graphics.AndroidGraphicFactory;
import org.mapsforge.map.android.util.AndroidUtil;
import org.mapsforge.map.android.view.MapView;
import org.mapsforge.map.datastore.MapDataStore;
import org.mapsforge.map.layer.cache.TileCache;
import org.mapsforge.map.layer.overlay.Circle;
import org.mapsforge.map.layer.overlay.Marker;
import org.mapsforge.map.layer.overlay.Polyline;
import org.mapsforge.map.layer.renderer.TileRendererLayer;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes;

import org.ojrandom.paiesque.data.AppConstants;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.util.ArrayList;
import java.util.List;

public class MapsforgeOfflineRenderer {

    private final MapView mapView;
    private final List<Polyline> trackLines = new ArrayList<>();
    private TileCache tileCache;
    private TileRendererLayer tileLayer;
    private Marker cursorMarker;
    private Circle accuracyCircle;
    private org.mapsforge.core.graphics.Bitmap cursorBitmap;

    public MapsforgeOfflineRenderer(MapView mapView) {
        this.mapView = mapView;
        AndroidGraphicFactory.createInstance(mapView.getContext().getApplicationContext());
    }

    public void loadMapFile(File mapFile) {
        if (mapFile == null || !mapFile.exists()) return;

        // Ensure cache directory exists
        File cacheDir = new File(mapView.getContext().getCacheDir(), "mapcache");
        if (!cacheDir.exists()) {
            cacheDir.mkdirs();
        }

        mapView.getLayerManager().getLayers().clear();
        trackLines.clear();
        removeCursorMarker();

        try {
            // Create a larger tile cache for better performance
            if (tileCache == null) {
                int tileSize = mapView.getModel().displayModel.getTileSize();
                float overdraw = (float) mapView.getModel().frameBufferModel.getOverdrawFactor();
                // Use the standard cache creation – it already uses a reasonable size.
                // But we can increase the file cache capacity via a separate call if needed.
                tileCache = AndroidUtil.createTileCache(
                        mapView.getContext(),
                        "mapcache",
                        tileSize,
                        1f,
                        overdraw
                );
                // Optional: increase in‑memory cache size (if supported by your version)
                // Not all versions expose setCapacity, so we skip.
            }

            MapDataStore mapDataStore = new MapFile(new FileInputStream(mapFile));
            tileLayer = new TileRendererLayer(
                    tileCache,
                    mapDataStore,
                    mapView.getModel().mapViewPosition,
                    AndroidGraphicFactory.INSTANCE
            );
            tileLayer.setXmlRenderTheme(MapsforgeThemes.DEFAULT);
            mapView.getLayerManager().getLayers().add(tileLayer);
            mapView.setZoomLevelMin((byte) 0);
            mapView.setZoomLevelMax((byte) 20);

        } catch (FileNotFoundException e) {
            mapView.getLayerManager().getLayers().clear();
            android.widget.Toast.makeText(mapView.getContext(),
                    "Offline map file not found – please select another",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    public void drawTrack(List<RecordSample> samples, int thresholdBpm, int lowBoundary, int highBoundary) {
        removeTrack();
        removeCursorMarker();

        if (samples == null || samples.isEmpty()) return;

        Paint outlinePaint = createPaint(Color.WHITE, 20f);
        Paint grayPaint   = createPaint(Color.parseColor("#909090"), 14f);
        Paint lowPaint    = createPaint(Color.parseColor("#4CAF50"), 14f);
        Paint modPaint    = createPaint(Color.parseColor("#FFC107"), 14f);
        Paint highPaint   = createPaint(Color.parseColor("#FF5252"), 14f);

        Polyline currentOutline = null;
        Polyline currentColor = null;
        int currentZone = -1;
        long lastTimestamp = -1;
        double lastLat = 0, lastLon = 0;
        boolean hasLastCoord = false;
        final long GAP_THRESHOLD_MS = (long)(AppConstants.MAX_RECORDING_INTERVAL_SEC * 1.5 * 1000);

        for (RecordSample s : samples) {
            if (s.latitude == 0 && s.longitude == 0) continue;
            LatLong point = new LatLong(s.latitude, s.longitude);
            int zone = getZone(s.heartRate, thresholdBpm, lowBoundary, highBoundary);
            Paint zonePaint = (zone == 3) ? grayPaint :
                    (zone == 0) ? lowPaint :
                            (zone == 1) ? modPaint : highPaint;

            boolean gap = (lastTimestamp > 0) && (s.timestampUtcMillis - lastTimestamp > GAP_THRESHOLD_MS);

            if (currentOutline == null || gap) {
                currentOutline = new Polyline(outlinePaint, AndroidGraphicFactory.INSTANCE);
                trackLines.add(currentOutline);
                mapView.getLayerManager().getLayers().add(currentOutline);
            }
            currentOutline.getLatLongs().add(point);

            if (currentColor == null || currentZone != zone || gap) {
                currentColor = new Polyline(zonePaint, AndroidGraphicFactory.INSTANCE);
                trackLines.add(currentColor);
                mapView.getLayerManager().getLayers().add(currentColor);

                if (hasLastCoord && !gap) {
                    currentColor.getLatLongs().add(new LatLong(lastLat, lastLon));
                }
                currentZone = zone;
            }
            currentColor.getLatLongs().add(point);

            lastTimestamp = s.timestampUtcMillis;
            lastLat = s.latitude;
            lastLon = s.longitude;
            hasLastCoord = true;
        }
    }

    private int getZone(int hr, int thresholdBpm, int lowBoundary, int highBoundary) {
        if (hr < thresholdBpm) return 3;
        if (hr < lowBoundary)   return 0;
        if (hr < highBoundary)  return 1;
        return 2;
    }

    private void removeTrack() {
        for (Polyline line : trackLines) {
            mapView.getLayerManager().getLayers().remove(line);
        }
        trackLines.clear();
    }

    public void clearTrack() {
        removeTrack();
    }

    public void updateCursor(LatLong center, float accuracyMeters) {
        if (center == null) return;

        if (cursorBitmap == null) {
            int size = 64;
            cursorBitmap = AndroidGraphicFactory.INSTANCE.createBitmap(size, size);
            org.mapsforge.core.graphics.Canvas canvas = AndroidGraphicFactory.INSTANCE.createCanvas();
            canvas.setBitmap(cursorBitmap);

            Paint whiteBorder = AndroidGraphicFactory.INSTANCE.createPaint();
            whiteBorder.setStyle(Style.STROKE);
            whiteBorder.setColor(Color.WHITE);
            whiteBorder.setStrokeWidth(5f);

            Paint redFill = AndroidGraphicFactory.INSTANCE.createPaint();
            redFill.setStyle(Style.FILL);
            redFill.setColor(Color.RED);

            int cx = size / 2;
            int cy = size / 2;
            int radius = cx - 6;

            canvas.drawCircle(cx, cy, radius, redFill);
            canvas.drawCircle(cx, cy, radius, whiteBorder);
        }

        if (cursorMarker == null) {
            cursorMarker = new Marker(center, cursorBitmap, 0, -cursorBitmap.getHeight() / 2);
            mapView.getLayerManager().getLayers().add(cursorMarker);
        } else {
            cursorMarker.setLatLong(center);
        }

        if (accuracyCircle != null) {
            mapView.getLayerManager().getLayers().remove(accuracyCircle);
            accuracyCircle = null;
        }
        if (accuracyMeters > 0) {
            int circleColor = Color.argb(80, 100, 100, 255);
            Paint fillPaint = AndroidGraphicFactory.INSTANCE.createPaint();
            fillPaint.setStyle(Style.FILL);
            fillPaint.setColor(circleColor);
            Paint strokePaint = AndroidGraphicFactory.INSTANCE.createPaint();
            strokePaint.setStyle(Style.STROKE);
            strokePaint.setColor(Color.BLUE);
            strokePaint.setStrokeWidth(2f);
            accuracyCircle = new Circle(center, accuracyMeters, fillPaint, strokePaint);
            mapView.getLayerManager().getLayers().add(accuracyCircle);
        }
    }

    public void updateCursor(LatLong center) {
        updateCursor(center, 0f);
    }

    private void removeCursorMarker() {
        if (cursorMarker != null) {
            mapView.getLayerManager().getLayers().remove(cursorMarker);
            cursorMarker = null;
        }
        if (accuracyCircle != null) {
            mapView.getLayerManager().getLayers().remove(accuracyCircle);
            accuracyCircle = null;
        }
    }

    public void setCenter(LatLong center) {
        mapView.setCenter(center);
    }

    public void releaseResources() {
        removeTrack();
        removeCursorMarker();
        if (tileCache != null) {
            tileCache.destroy();
            tileCache = null;
        }
        if (cursorBitmap != null) {
            cursorBitmap.decrementRefCount();
            cursorBitmap = null;
        }
    }

    private Paint createPaint(int color, float strokeWidth) {
        Paint paint = AndroidGraphicFactory.INSTANCE.createPaint();
        paint.setStyle(Style.STROKE);
        paint.setColor(color);
        paint.setStrokeWidth(strokeWidth);
        paint.setStrokeCap(Cap.ROUND);
        paint.setStrokeJoin(Join.ROUND);
        return paint;
    }
}