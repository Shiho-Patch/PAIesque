package org.ojrandom.paiesque.recording;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;

/**
 * Pre‑recording altitude calibrator.
 * Collects up to 10 valid offsets (GPS altitude - barometric altitude).
 * Once at least 3 samples are collected, the median offset is used.
 */
public class AltitudeCalibrator {
    private static final String TAG = "AltitudeCalibrator";
    private static final int MAX_SAMPLES = 10;
    private static final int MIN_SAMPLES_FOR_CALIBRATION = 3;

    private final LinkedList<Double> offsets = new LinkedList<>();
    private Double medianOffset = null;
    private final int accuracyThresholdMeters;

    public AltitudeCalibrator(int accuracyThresholdMeters) {
        this.accuracyThresholdMeters = accuracyThresholdMeters;
    }

    /**
     * Add a new sample if GPS accuracy meets the threshold.
     * @param gpsAlt GPS altitude (meters)
     * @param baroAlt barometric altitude (meters)
     * @param accuracyMeters GPS horizontal accuracy (meters)
     * @return true if the sample was added, false if ignored due to poor accuracy
     */
    public boolean addSample(double gpsAlt, double baroAlt, float accuracyMeters) {
        if (accuracyMeters > accuracyThresholdMeters && accuracyThresholdMeters > 0) {
            AppLogger.v(TAG, String.format("Ignoring sample: accuracy %.1fm > threshold %dm",
                    accuracyMeters, accuracyThresholdMeters));
            return false;
        }

        double offset = gpsAlt - baroAlt;
        offsets.add(offset);
        if (offsets.size() > MAX_SAMPLES) {
            offsets.removeFirst();
        }

        // Recalculate median if we have enough samples
        if (offsets.size() >= MIN_SAMPLES_FOR_CALIBRATION) {
            List<Double> sorted = new ArrayList<>(offsets);
            Collections.sort(sorted);
            medianOffset = sorted.get(sorted.size() / 2);
            AppLogger.d(TAG, String.format("Calibration updated: median offset = %.2f m (based on %d samples)",
                    medianOffset, offsets.size()));
        } else {
            medianOffset = null;
        }

        return true;
    }

    /**
     * Returns the current calibration offset (median) or null if not enough samples.
     */
    public Double getOffset() {
        return medianOffset;
    }

    /**
     * Returns true if a valid calibration offset exists (at least 3 samples).
     */
    public boolean isCalibrated() {
        return medianOffset != null;
    }

    /**
     * Clears all collected samples and resets calibration.
     */
    public void reset() {
        offsets.clear();
        medianOffset = null;
        AppLogger.d(TAG, "Altitude calibration reset");
    }

    /**
     * Returns the number of collected offset samples.
     */
    public int getSampleCount() {
        return offsets.size();
    }

    /**
     * Manually set the calibration offset and mark as calibrated.
     * This is used after a successful recalibration during recording.
     */
    public void setCalibratedOffset(double offset) {
        this.medianOffset = offset;
        this.offsets.clear(); // Clear any collected samples
        AppLogger.d(TAG, "Calibration offset manually set to " + offset);
    }
}