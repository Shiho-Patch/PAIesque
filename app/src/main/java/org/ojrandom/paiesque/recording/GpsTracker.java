package org.ojrandom.paiesque.recording;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.HandlerThread;
import android.os.Looper;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.concurrent.CopyOnWriteArrayList;

public class GpsTracker {

    private static final String TAG = "GpsTracker";

    private final Context appContext;
    private final LocationManager locationManager;
    private HandlerThread handlerThread;
    private android.location.LocationListener systemListener;
    private final CopyOnWriteArrayList<LocationListener> listeners = new CopyOnWriteArrayList<>();
    private Location lastLocation;
    private float smoothedSpeedKmh = 0f;
    private float totalDistanceMeters = 0f;

    // Speed smoothing
    private float speedSmoothingMultiplier = 1.0f;
    private boolean useLocationBasedSpeed = true;

    // Location‑based speed state
    private Location lastAcceptedLocation = null;
    private long lastAcceptedTimestampMs = 0L;

    // Stationary detection state
    private long lastSpeedUpdateTimestampMs = 0L;   // last time raw speed was > 0

    // NEW: GPS accuracy threshold (metres) – locations with worse accuracy are ignored entirely.
    private int accuracyThresholdMeters = 0;

    private long lastLocationTimestampMs = 0;

    // NEW: Movement threshold for distance accumulation (km/h)
    private static final float MOVEMENT_SPEED_THRESHOLD_KMH = 1.0f;

    public interface LocationListener {
        void onLocationChanged(Location location, float distanceMeters, float speedKmh);
    }

    public GpsTracker(Context context) {
        this.appContext = context.getApplicationContext();
        locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
    }

    /**
     * Set the minimum GPS accuracy threshold in metres.
     * Locations with accuracy worse than this are discarded (0 = accept all).
     */
    public void setAccuracyThresholdMeters(int meters) {
        this.accuracyThresholdMeters = meters;
    }

    public void start() {
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            AppLogger.w(TAG, "Location permission not granted, GPS will not work");
            return;
        }

        smoothedSpeedKmh = 0f;
        totalDistanceMeters = 0f;

        handlerThread = new HandlerThread("GpsThread");
        handlerThread.start();
        Looper looper = handlerThread.getLooper();

        systemListener = new android.location.LocationListener() {
            @Override
            public void onLocationChanged(Location location) {
                // ---------- Evaluate accuracy (do not discard the location) ----------
                boolean accuracyOk = true;
                if (accuracyThresholdMeters > 0 && location.hasAccuracy()) {
                    float acc = location.getAccuracy();
                    if (acc > accuracyThresholdMeters) {
                        accuracyOk = false;
                    }
                }

                // -------- Always store the latest raw location and its timestamp --------
                // This lets RecordingService read the latest accuracy and detect staleness.
                // Save the previous location BEFORE updating, so distance can be calculated.
                Location previousLocation = lastLocation;
                lastLocation = location;
                lastLocationTimestampMs = System.currentTimeMillis();

                // -------- Speed calculation (unchanged) --------
                float rawKmh;
                if (useLocationBasedSpeed) {
                    rawKmh = 0f;
                    long nowMs = System.currentTimeMillis();
                    if (lastAcceptedLocation != null && (nowMs - lastAcceptedTimestampMs) >= 2000L) {
                        float distance = lastAcceptedLocation.distanceTo(location);
                        if (distance >= 4.0f) {
                            float timeSec = (nowMs - lastAcceptedTimestampMs) / 1000f;
                            rawKmh = (distance / timeSec) * 3.6f;
                        }
                    }
                    if (rawKmh > 0f) {
                        lastAcceptedLocation = location;
                        lastAcceptedTimestampMs = nowMs;
                    } else if (lastAcceptedLocation == null || (nowMs - lastAcceptedTimestampMs) >= 2000L) {
                        lastAcceptedLocation = location;
                        lastAcceptedTimestampMs = nowMs;
                    }
                } else {
                    rawKmh = location.hasSpeed() ? location.getSpeed() * 3.6f : 0f;
                }

                // -------- Dynamic alpha (unchanged) --------
                float alpha;
                if (useLocationBasedSpeed) {
                    float posAcc = location.getAccuracy();
                    if (posAcc <= 5f)       alpha = 0.20f;
                    else if (posAcc <= 20f) alpha = 0.12f;
                    else                    alpha = 0.06f;
                } else {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        float speedAcc = location.getSpeedAccuracyMetersPerSecond();
                        if (!Float.isNaN(speedAcc) && speedAcc > 0f) {
                            if (speedAcc < 1f)      alpha = 0.20f;
                            else if (speedAcc < 5f) alpha = 0.12f;
                            else                    alpha = 0.06f;
                        } else {
                            float posAcc = location.getAccuracy();
                            if (posAcc <= 5f)       alpha = 0.20f;
                            else if (posAcc <= 20f) alpha = 0.12f;
                            else                    alpha = 0.06f;
                        }
                    } else {
                        float posAcc = location.getAccuracy();
                        if (posAcc <= 5f)       alpha = 0.20f;
                        else if (posAcc <= 20f) alpha = 0.12f;
                        else                    alpha = 0.06f;
                    }
                }

                if (speedSmoothingMultiplier <= 0f) {
                    alpha = 1f;
                } else {
                    alpha *= speedSmoothingMultiplier;
                    if (alpha <= 0f) alpha = 0.01f;
                    if (alpha > 1f)  alpha = 1f;
                }

                // -------- Stationary detection (unchanged) --------
                boolean forceZero = false;
                if (useLocationBasedSpeed && rawKmh == 0f) {
                    long nowMs = System.currentTimeMillis();
                    if (lastSpeedUpdateTimestampMs > 0 && (nowMs - lastSpeedUpdateTimestampMs) >= 3000L) {
                        if (lastAcceptedLocation != null && location.distanceTo(lastAcceptedLocation) < 2.0f) {
                            forceZero = true;
                        }
                    }
                }
                if (rawKmh > 0f) {
                    lastSpeedUpdateTimestampMs = System.currentTimeMillis();
                }

                // -------- EWMA smoothing – only update when accuracy is good --------
                if (accuracyOk) {
                    if (smoothedSpeedKmh == 0f) {
                        smoothedSpeedKmh = rawKmh;
                    } else if (useLocationBasedSpeed && rawKmh == 0f && !forceZero) {
                        // keep previous smoothed speed (freeze)
                    } else {
                        smoothedSpeedKmh = alpha * rawKmh + (1f - alpha) * smoothedSpeedKmh;
                    }
                }

                // -------- Distance accumulation – only when accuracy is good AND speed > threshold --------
                if (accuracyOk && smoothedSpeedKmh >= MOVEMENT_SPEED_THRESHOLD_KMH) {
                    if (previousLocation != null) {
                        totalDistanceMeters += previousLocation.distanceTo(location);
                    }
                    // lastLocation has already been updated above; nothing else needed.
                }
                // If speed below threshold or accuracy poor, lastLocation was still updated,
                // but distance is not added.

                // -------- Notify listeners ALWAYS (so the UI gets the latest accuracy info) --------
                for (LocationListener l : listeners) {
                    l.onLocationChanged(location, totalDistanceMeters, rawKmh);
                }
            }

            @Override public void onStatusChanged(String provider, int status, Bundle extras) {}
            @Override public void onProviderEnabled(String provider) {}
            @Override public void onProviderDisabled(String provider) {}
        };

        try {
            boolean gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER);
            String provider = gpsEnabled ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            locationManager.requestLocationUpdates(provider, 1000, 0, systemListener, looper);
            AppLogger.d(TAG, "Requested location updates from " + provider);
        } catch (SecurityException e) {
            AppLogger.e(TAG, "SecurityException when requesting GPS updates", e);
        }
    }

    public void clearLastLocation() {
        lastLocation = null;
        lastAcceptedLocation = null;
        lastAcceptedTimestampMs = 0L;
        lastSpeedUpdateTimestampMs = 0L;
        smoothedSpeedKmh = 0f;
    }

    public void stop() {
        if (locationManager != null && systemListener != null) {
            locationManager.removeUpdates(systemListener);
            systemListener = null;
        }
        if (handlerThread != null) {
            handlerThread.quitSafely();
        }
    }

    public void addListener(LocationListener listener) {
        listeners.add(listener);
    }

    public void removeListener(LocationListener listener) {
        listeners.remove(listener);
    }

    public Location getLastLocation() {
        return lastLocation;
    }

    public float getTotalDistanceMeters() {
        return totalDistanceMeters;
    }

    public String getGpsStatus() {
        if (lastLocation == null) return "Searching...";
        return "GPS fix (±" + Math.round(lastLocation.getAccuracy()) + "m)";
    }

    public float getAccuracy() {
        return lastLocation != null ? lastLocation.getAccuracy() : 9999f;
    }

    public float getSmoothedSpeedKmh() {
        return smoothedSpeedKmh;
    }

    public void setSpeedSmoothingMultiplier(float mult) {
        this.speedSmoothingMultiplier = mult;
    }

    public void setUseLocationBasedSpeed(boolean useLocation) {
        this.useLocationBasedSpeed = useLocation;
    }

    public long getLastLocationTimestampMs() {
        return lastLocationTimestampMs;
    }
}