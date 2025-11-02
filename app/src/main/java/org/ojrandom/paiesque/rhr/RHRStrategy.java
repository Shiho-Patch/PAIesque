package org.ojrandom.paiesque.rhr;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface RHRStrategy {
    int calculateRHR(List<Map<String, String>> data, LocalDate date, HistoricalBaseline baseline);
    String getStrategyName();
    boolean isEnabled(RHRCalculator calculator);

    // calculateQuality() REMOVED - No longer needed!
}