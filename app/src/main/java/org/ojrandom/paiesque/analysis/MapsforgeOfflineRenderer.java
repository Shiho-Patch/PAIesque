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

    public MapsforgeOfflineRenderer(MapView mapView) {
        this.mapView = mapView;
        AndroidGraphicFactory.createInstance(mapView.getContext().getApplicationContext());
    }

    /**
     * Load a Mapsforge .map file and display it.
     */
    public void loadMapFile(File mapFile) {
        if (mapFile == null || !mapFile.exists()) return;

        // Remove previous layers
        mapView.getLayerManager().getLayers().clear();
        trackLines.clear();
        if (tileCache != null) {
            tileCache.destroy();
        }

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
            // File was deleted or renamed – clear map and inform user
            mapView.getLayerManager().getLayers().clear();
            android.widget.Toast.makeText(mapView.getContext(),
                    "Offline map file not found – please select another",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Draw the track in three zone colors.
     */
    public void drawTrack(List<RecordSample> samples, int lowBoundary, int highBoundary) {
        removeTrack();

        if (samples == null || samples.isEmpty()) return;

        Paint lowPaint = createPaint(Color.parseColor("#4CAF50"), 4f);
        Paint modPaint = createPaint(Color.parseColor("#FFC107"), 4f);
        Paint highPaint = createPaint(Color.parseColor("#FF5252"), 4f);

        Polyline currentLine = null;
        Paint currentPaint = null;
        LatLong firstPoint = null;

        for (RecordSample s : samples) {
            LatLong point = new LatLong(s.latitude, s.longitude);
            int zone = getZone(s.heartRate, lowBoundary, highBoundary);
            Paint paint = zone == 0 ? lowPaint : (zone == 1 ? modPaint : highPaint);

            if (firstPoint == null) firstPoint = point;

            if (currentLine == null || currentPaint != paint) {
                currentLine = new Polyline(paint, AndroidGraphicFactory.INSTANCE);
                currentPaint = paint;
                trackLines.add(currentLine);
                mapView.getLayerManager().getLayers().add(currentLine);
            }
            currentLine.getLatLongs().add(point);
        }

        if (firstPoint != null) {
            mapView.setCenter(firstPoint);
            mapView.setZoomLevel((byte) 14);
        }
    }

    private void removeTrack() {
        for (Polyline line : trackLines) {
            mapView.getLayerManager().getLayers().remove(line);
        }
        trackLines.clear();
    }

    public void setCenter(LatLong center) {
        mapView.setCenter(center);
    }

    public void clearTrack() {
        removeTrack();   // removes only the Polyline layers
    }

    public void releaseResources() {
        removeTrack();
        if (tileCache != null) {
            tileCache.destroy();
            tileCache = null;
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

    private int getZone(int hr, int lowBoundary, int highBoundary) {
        if (hr < lowBoundary) return 0;
        else if (hr < highBoundary) return 1;
        else return 2;
    }
}