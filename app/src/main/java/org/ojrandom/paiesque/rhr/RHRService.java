package org.ojrandom.paiesque.rhr;

import android.content.Context;
import android.util.Log;

import org.ojrandom.paiesque.data.DailyHeartRates;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public class RHRService {
    private static final String TAG = "RHRService";

    private final Context context;
    private final List<Map<String, String>> heartRates;
    private final Map<LocalDate, Integer> historicalRHR;
    private final SleepSettingsProvider sleepSettingsProvider;

    public RHRService(Context context, Map<LocalDate, Integer> historicalRHR) {
        this.context = context;
        this.heartRates = null; // We don't need raw data in new architecture
        this.historicalRHR = historicalRHR;
        this.sleepSettingsProvider = new DefaultSleepSettingsProvider(context);
    }

    public Map<LocalDate, RhrResult> calculateEnhancedDailyRHR(
            Map<LocalDate, DailyHeartRates> dailyData) {

        Log.d(TAG, "Calculating enhanced daily RHR for " + dailyData.size() + " pre-filtered days");

        Map<LocalDate, RhrResult> dailyEnhancedRHR = new TreeMap<>();
        RHRCalculator rhrCalculator = new RHRCalculator(context, historicalRHR);

        // REMOVE THE FILTER - data is already filtered by loadDailyHeartRatesForRHR()
        // Just convert to grouped format (all data passed is already new/unprocessed)
        Map<LocalDate, List<Map<String, String>>> groupedNewData = dailyData.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> {
                            DailyHeartRates dailyRates = entry.getValue();
                            if (dailyRates.size() < 50) {
                                Log.d(TAG, "Skipping " + entry.getKey() + " - insufficient data: " + dailyRates.size());
                                return new ArrayList<>(); // Will be filtered out later
                            }
                            return dailyRates.toLegacyFormat();
                        }
                ));

        // Remove empty entries (where we had insufficient data)
        groupedNewData.entrySet().removeIf(entry -> entry.getValue().isEmpty());

        Log.d(TAG, "Processing " + groupedNewData.size() + " days of pre-filtered data");

        // Use the optimized method that accepts pre-grouped data
        Map<LocalDate, RhrResult> results = rhrCalculator.calculateEnhancedDailyRHRFromGroupedData(
                groupedNewData);

        dailyEnhancedRHR.putAll(results);

        Log.d(TAG, "Enhanced daily RHR calculation completed: " + dailyEnhancedRHR.size() + " valid days");
        return dailyEnhancedRHR;
    }
}