package org.ojrandom.paiesque.calculation.recovery.models;

public class RhrResult {
    private final int rhrValue;
    private final int sampleSize;

    public RhrResult(int rhrValue, int sampleSize) {
        this.rhrValue = rhrValue;
        this.sampleSize = sampleSize;
    }

    // Getters
    public int getRhrValue() { return rhrValue; }
    public int getSampleSize() { return sampleSize; }
}
