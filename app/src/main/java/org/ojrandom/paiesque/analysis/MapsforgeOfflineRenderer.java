package org.ojrandom.paiesque.analysis;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.PorterDuff;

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
import org.mapsforge.map.layer.overlay.Marker;
import org.mapsforge.map.layer.overlay.Polyline;
import org.mapsforge.map.layer.renderer.TileRendererLayer;
import org.mapsforge.map.reader.MapFile;
import org.mapsforge.map.rendertheme.internal.MapsforgeThemes;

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
    private org.mapsforge.core.graphics.Bitmap cursorBitmap;

    public MapsforgeOfflineRenderer(MapView mapView) {
        this.mapView = mapView;
        AndroidGraphicFactory.createInstance(mapView.getContext().getApplicationContext());
    }

    /**
     * Load a Mapsforge .map file and display it.
     */
    public void loadMapFile(File mapFile) {
        if (mapFile == null || !mapFile.exists()) return;

        mapView.getLayerManager().getLayers().clear();
        trackLines.clear();
        if (tileCache != null) {
            tileCache.destroy();
        }
        removeCursorMarker();

        try {
            tileCache = AndroidUtil.createTileCache(
                    mapView.getContext(),
                    "mapcache",
                    mapView.getModel().displayModel.getTileSize(),
                    1f,
                    mapView.getModel().frameBufferModel.getOverdrawFactor()
            );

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

    /**
     * Draw the track with ultra-thick white outlines and strong colors.
     */
    public void drawTrack(List<RecordSample> samples, int lowBoundary, int highBoundary) {
        removeTrack();
        removeCursorMarker();

        if (samples == null || samples.isEmpty()) return;

        Paint outlinePaint = createPaint(Color.WHITE, 20f);
        Paint lowPaint    = createPaint(Color.parseColor("#4CAF50"), 14f);
        Paint modPaint    = createPaint(Color.parseColor("#FFC107"), 14f);
        Paint highPaint   = createPaint(Color.parseColor("#FF5252"), 14f);

        Polyline currentOutline = null;
        Polyline currentColor = null;
        Paint currentColorPaint = null;
        LatLong firstPoint = null;

        for (RecordSample s : samples) {
            LatLong point = new LatLong(s.latitude, s.longitude);
            int zone = getZone(s.heartRate, lowBoundary, highBoundary);
            Paint zonePaint = zone == 0 ? lowPaint : (zone == 1 ? modPaint : highPaint);

            if (firstPoint == null) firstPoint = point;

            if (currentOutline == null || currentColorPaint != zonePaint) {
                currentOutline = new Polyline(outlinePaint, AndroidGraphicFactory.INSTANCE);
                trackLines.add(currentOutline);
                mapView.getLayerManager().getLayers().add(currentOutline);

                currentColor = new Polyline(zonePaint, AndroidGraphicFactory.INSTANCE);
                trackLines.add(currentColor);
                mapView.getLayerManager().getLayers().add(currentColor);

                currentColorPaint = zonePaint;
            }
            currentOutline.getLatLongs().add(point);
            currentColor.getLatLongs().add(point);
        }

        if (firstPoint != null) {
            mapView.setCenter(firstPoint);
            mapView.setZoomLevel((byte) 14);
        }
    }

    /**
     * Remove all track polylines from the map.
     */
    private void removeTrack() {
        for (Polyline line : trackLines) {
            mapView.getLayerManager().getLayers().remove(line);
        }
        trackLines.clear();
    }

    /** Removes only the track (polylines). */
    public void clearTrack() {
        removeTrack();
    }

    /**
     * Move the cursor marker to the given position.
     * Uses a fixed-size bitmap marker that does not scale with zoom.
     */
    public void updateCursor(LatLong center) {
        removeCursorMarker();
        if (center == null) return;

        // Pre‑draw a fixed‑size marker (now doubled)
        if (cursorBitmap == null) {
            int size = 48;                     // doubled from 24
            cursorBitmap = AndroidGraphicFactory.INSTANCE.createBitmap(size, size);
            org.mapsforge.core.graphics.Canvas canvas = AndroidGraphicFactory.INSTANCE.createCanvas();
            canvas.setBitmap(cursorBitmap);

            Paint whiteBorder = AndroidGraphicFactory.INSTANCE.createPaint();
            whiteBorder.setStyle(Style.STROKE);
            whiteBorder.setColor(Color.WHITE);
            whiteBorder.setStrokeWidth(5f);   // slightly thicker border

            Paint redFill = AndroidGraphicFactory.INSTANCE.createPaint();
            redFill.setStyle(Style.FILL);
            redFill.setColor(Color.RED);

            int cx = size / 2;
            int cy = size / 2;
            int radius = cx - 6;              // room for border

            canvas.drawCircle(cx, cy, radius, redFill);
            canvas.drawCircle(cx, cy, radius, whiteBorder);
        }

        Marker marker = new Marker(center, cursorBitmap, 0, -cursorBitmap.getHeight() / 2);
        cursorMarker = marker;
        mapView.getLayerManager().getLayers().add(cursorMarker);
    }

    private void removeCursorMarker() {
        if (cursorMarker != null) {
            mapView.getLayerManager().getLayers().remove(cursorMarker);
            cursorMarker = null;
        }
    }

    /** Move the map to the given coordinate. */
    public void setCenter(LatLong center) {
        mapView.setCenter(center);
    }

    /** Releases heavy resources; safe to call when switching away from offline mode. */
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

    // ---------- paint helpers ----------

    private Paint createPaint(int color, float strokeWidth) {
        Paint paint = AndroidGraphicFactory.INSTANCE.createPaint();
        paint.setStyle(Style.STROKE);
        paint.setColor(color);
        paint.setStrokeWidth(strokeWidth);
        paint.setStrokeCap(Cap.ROUND);
        paint.setStrokeJoin(Join.ROUND);
        return paint;
    }

    private int getZone(int hr, int lowBoundary, int highBoundary) {
        if (hr < lowBoundary) return 0;
        else if (hr < highBoundary) return 1;
        else return 2;
    }
}