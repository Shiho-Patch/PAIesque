package org.ojrandom.paiesque.calculation.recovery.models;

/**
 * Result of daily HRV calculation
 * Follows same pattern as RhrResult
 */
public class HrvResult {
    private final double hrvAvg;  // Average RMSSD during sleep window
    private final int sampleSize;  // Number of readings used

    public HrvResult(double hrvAvg, int sampleSize) {
        this.hrvAvg = hrvAvg;
        this.sampleSize = sampleSize;
    }

    public double getHrvAvg() {
        return hrvAvg;
    }

    public int getSampleSize() {
        return sampleSize;
    }

    @Override
    public String toString() {
        return String.format("HrvResult{hrvAvg=%.1f, sampleSize=%d}", hrvAvg, sampleSize);
    }
}