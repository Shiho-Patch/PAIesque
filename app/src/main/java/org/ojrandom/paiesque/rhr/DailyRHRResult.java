package org.ojrandom.paiesque.rhr;

import java.time.LocalDate;

/**
 * Data class for daily RHR results with quality scoring
 */
public class DailyRHRResult {
    public final int rhr;
    public final double qualityScore;
    public final LocalDate date;

    public DailyRHRResult(int rhr, double qualityScore, LocalDate date) {
        this.rhr = rhr;
        this.qualityScore = qualityScore;
        this.date = date;
    }

    public boolean isValid() {
        return rhr != -1 && qualityScore > 0.1;
    }

    public double getQualityScore() {
        return qualityScore;
    }
}