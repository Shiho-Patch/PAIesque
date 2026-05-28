package org.ojrandom.paiesque.recording;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.Location;

import org.ojrandom.paiesque.PaiesqueApplication;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.List;

public class BarometerCalibrationHelper implements SensorEventListener {
    private static final String TAG = "BarometerCalibration";
    private static final float EWMA_ALPHA = 0.2f;
    private static final int MAX_OFFSET_SAMPLES = 20;
    private static final long STALE_OFFSET_MS = 3600_000; // 1 hour

    private final SensorManager sensorManager;
    private final Sensor barometerSensor;
    private final Context context;

    private float rawPressure = 0.0f;
    private float filteredPressure = 0.0f;
    private boolean hasPressure = false;
    private double currentOffset = 0.0;
    private long lastOffsetUpdate = 0;
    private final List<OffsetSample> offsetSamples = new ArrayList<>();
    private boolean isActive = false;

    private static class OffsetSample {
        double offset;
        double weight;
        long timestamp;
        OffsetSample(double offset, double weight, long timestamp) {
            this.offset = offset;
            this.weight = weight;
            this.timestamp = timestamp;
        }
    }

    public BarometerCalibrationHelper(Context context) {
        this.context = context.getApplicationContext();
        this.sensorManager = (SensorManager) context.getSystemService(Context.SENSOR_SERVICE);
        this.barometerSensor = sensorManager != null ?
                sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE) : null;
    }

    public boolean isBarometerAvailable() {
        return barometerSensor != null;
    }

    public void start() {
        if (!isBarometerAvailable()) {
            AppLogger.d(TAG, "Barometer not available, calibration disabled");
            return;
        }
        isActive = true;
        sensorManager.registerListener(this, barometerSensor, SensorManager.SENSOR_DELAY_UI);
        AppLogger.d(TAG, "Barometer calibration started");
    }

    public void stop() {
        if (!isBarometerAvailable()) return;
        isActive = false;
        sensorManager.unregisterListener(this);
        if (currentOffset != 0.0) {
            saveOffsetToPreferences(currentOffset);
        }
        AppLogger.d(TAG, "Barometer calibration stopped, saved offset: " + currentOffset);
    }

    public double getCurrentOffset() { return currentOffset; }
    public float getRawPressure() { return rawPressure; }
    public float getFilteredPressure() { return filteredPressure; }
    public boolean hasPressure() { return hasPressure; }

    public void onGpsLocation(Location location) {
        if (!isActive || !hasPressure) return;
        int threshold = getGpsAccuracyThreshold();
        if (location.hasAccuracy() && location.getAccuracy() <= threshold) {
            double gpsAlt = location.getAltitude();
            double baroAlt = pressureToAltitude(filteredPressure);
            double instantOffset = gpsAlt - baroAlt;
            double weight = 1.0 / (location.getAccuracy() * location.getAccuracy());
            synchronized (offsetSamples) {
                offsetSamples.add(new OffsetSample(instantOffset, weight, System.currentTimeMillis()));
                while (offsetSamples.size() > MAX_OFFSET_SAMPLES) {
                    offsetSamples.remove(0);
                }
                double totalWeight = 0;
                double weightedSum = 0;
                for (OffsetSample s : offsetSamples) {
                    totalWeight += s.weight;
                    weightedSum += s.offset * s.weight;
                }
                if (totalWeight > 0) {
                    currentOffset = weightedSum / totalWeight;
                    lastOffsetUpdate = System.currentTimeMillis();
                    AppLogger.d(TAG, String.format("Calibration offset updated: %.2f m (based on %d samples)", currentOffset, offsetSamples.size()));
                }
            }
        }
    }

    public void loadSavedOffset() {
        SharedPreferences prefs = context.getSharedPreferences("barometer_calib", Context.MODE_PRIVATE);
        long savedTime = prefs.getLong("offset_timestamp", 0);
        if (System.currentTimeMillis() - savedTime < STALE_OFFSET_MS) {
            currentOffset = prefs.getFloat("offset", 0.0f);
            AppLogger.d(TAG, "Loaded saved offset: " + currentOffset + " m (age: " + ((System.currentTimeMillis() - savedTime)/1000) + " s)");
        } else {
            AppLogger.d(TAG, "Saved offset is stale, ignoring");
            currentOffset = 0.0;
        }
    }

    private void saveOffsetToPreferences(double offset) {
        context.getSharedPreferences("barometer_calib", Context.MODE_PRIVATE)
                .edit()
                .putFloat("offset", (float) offset)
                .putLong("offset_timestamp", System.currentTimeMillis())
                .apply();
        AppLogger.d(TAG, "Persisted offset: " + offset);
    }

    private int getGpsAccuracyThreshold() {
        try {
            return ((PaiesqueApplication) context.getApplicationContext())
                    .getDataManager().getSettingsManager().getRecordingGpsAccuracyThreshold();
        } catch (Exception e) {
            return 50;
        }
    }

    private double pressureToAltitude(float pressure) {
        return 44330.0 * (1.0 - Math.pow(pressure / 1013.25, 0.190284));
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_PRESSURE && isActive) {
            rawPressure = event.values[0];
            if (!hasPressure) {
                filteredPressure = rawPressure;
                hasPressure = true;
            } else {
                filteredPressure = EWMA_ALPHA * rawPressure + (1 - EWMA_ALPHA) * filteredPressure;
            }
            AppLogger.v(TAG, String.format("Pressure: raw=%.2f, filtered=%.2f", rawPressure, filteredPressure));
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}