package org.ojrandom.paiesque.calculation;

import org.ojrandom.paiesque.data.DailyHeartRates;
import org.ojrandom.paiesque.rhr.CalculationResult;
import org.ojrandom.paiesque.rhr.RhrResult;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public interface CalculationProgressListener {
    void onProgressUpdate(int step, int totalSteps, String status);

    // Updated method signature - accept the new data structure
    void onHeartRatesLoaded(Map<LocalDate, DailyHeartRates> dailyHeartRates);

    void onPaiCalculated(List<Map<String, String>> rollingPAI);
    void onHrStored();
    void onRhrCalculated(RhrResult rhrResult);
    void onStorageComplete();
    void onAllCalculationsComplete(CalculationResult finalResult);
    void onError(String errorMessage);
    void onBatchProgress(int currentBatch, int totalBatches, String batchType);
}