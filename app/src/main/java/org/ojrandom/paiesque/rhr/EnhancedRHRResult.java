package org.ojrandom.paiesque.rhr;

public class EnhancedRHRResult {
    private final int rhrValue;
    private final String strategyUsed;
    private final double confidenceScore;
    private final int sampleSize;
    private final int measurementCount;
    private final int measurementQuality;

    // Constructor with all fields
    public EnhancedRHRResult(int rhrValue, String strategyUsed, double confidenceScore,
                             int sampleSize, int measurementCount, int measurementQuality) {
        this.rhrValue = rhrValue;
        this.strategyUsed = strategyUsed;
        this.confidenceScore = confidenceScore;
        this.sampleSize = sampleSize;
        this.measurementCount = measurementCount;
        this.measurementQuality = measurementQuality;
    }

    // Getters
    public int getRhrValue() { return rhrValue; }
    public String getStrategyUsed() { return strategyUsed; }
    public double getConfidenceScore() { return confidenceScore; }
    public int getSampleSize() { return sampleSize; }
    public int getMeasurementCount() { return measurementCount; }
    public int getMeasurementQuality() { return measurementQuality; }

    public boolean isValid() {
        return rhrValue > 0 && confidenceScore > 0;
    }
}