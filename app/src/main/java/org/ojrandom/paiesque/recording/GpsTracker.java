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

    public interface LocationListener {
        void onLocationChanged(Location location, float distanceMeters, float speedKmh);
    }

    public GpsTracker(Context context) {
        this.appContext = context.getApplicationContext();
        locationManager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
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
                float rawKmh = location.hasSpeed() ? location.getSpeed() * 3.6f : 0f;

                // --- Dynamic EWMA alpha based on speed accuracy ---
                float alpha;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    float speedAccuracyMps = location.getSpeedAccuracyMetersPerSecond(); // may be NaN if unknown
                    if (Float.isNaN(speedAccuracyMps) || speedAccuracyMps > 5f) {
                        alpha = 0.1f;   // very poor confidence → smooth heavily
                    } else if (speedAccuracyMps < 1f) {
                        alpha = 0.4f;   // excellent confidence → agile
                    } else {
                        alpha = 0.2f;   // moderate confidence
                    }
                } else {
                    // Pre-Android 8 fallback
                    float accuracy = location.getAccuracy(); // position accuracy, not ideal but usable
                    alpha = (accuracy <= 5f) ? 0.4f : (accuracy <= 20f ? 0.2f : 0.1f);
                }

                if (smoothedSpeedKmh == 0f) {
                    smoothedSpeedKmh = rawKmh;
                } else {
                    smoothedSpeedKmh = alpha * rawKmh + (1f - alpha) * smoothedSpeedKmh;
                }

                if (lastLocation != null) {
                    totalDistanceMeters += lastLocation.distanceTo(location);
                }
                lastLocation = location;

                for (LocationListener l : listeners) {
                    l.onLocationChanged(location, totalDistanceMeters, rawKmh); // listeners still get raw speed
                }
            }

            @Override
            public void onStatusChanged(String provider, int status, Bundle extras) {}

            @Override
            public void onProviderEnabled(String provider) {}

            @Override
            public void onProviderDisabled(String provider) {}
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
}