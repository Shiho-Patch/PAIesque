package org.ojrandom.paiesque.rhr;

public class RhrResult {
    private final int rhrValue;
    private final String strategyUsed;
    private final int sampleSize;

    public RhrResult(int rhrValue, String strategyUsed, int sampleSize) {
        this.rhrValue = rhrValue;
        this.strategyUsed = strategyUsed;
        this.sampleSize = sampleSize;
    }

    // Getters
    public int getRhrValue() { return rhrValue; }
    public String getStrategyUsed() { return strategyUsed; }
    public int getSampleSize() { return sampleSize; }
}