// HealthMetricsAnalyzer.java
package org.ojrandom.paiesque.pai;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.Log;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.SettingsManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

public class HealthMetricsAnalyzer {
    private static final String TAG = "HealthMetricsAnalyzer";

    public static class HealthInsights {
        public final int measuredRHR;
        public final int assumedRHR;
        public final int measuredMaxHR;
        public final int assumedMaxHR;
        public final String rhrInsight;
        public final String maxHrInsight;
        public final String educationalNote;

        public HealthInsights(int measuredRHR, int assumedRHR,
                              int measuredMaxHR, int assumedMaxHR,
                              SettingsManager settingsManager) {  // ADDED PARAMETER
            this.measuredRHR = measuredRHR;
            this.assumedRHR = assumedRHR;
            this.measuredMaxHR = measuredMaxHR;
            this.assumedMaxHR = assumedMaxHR;
            this.rhrInsight = generateRHRInsight(measuredRHR, assumedRHR);
            this.maxHrInsight = generateMaxHRInsight(measuredMaxHR, assumedMaxHR);
            this.educationalNote = generateEducationalNote(measuredMaxHR, assumedMaxHR, settingsManager);
        }

        public boolean hasAnyInsights() {
            return true; // Always show now
        }

        private String generateRHRInsight(int measured, int assumed) {
            if (measured <= 0) return "No RHR data measured yet";

            int diff = assumed - measured;
            if (diff == 0) {
                return String.format("Your RHR matches your assumption (%d bpm)", measured);
            } else if (diff > 0) {
                return String.format("Your RHR is %d bpm lower than assumed (%d vs %d)", diff, measured, assumed);
            } else {
                return String.format("Your RHR is %d bpm higher than assumed (%d vs %d)", -diff, measured, assumed);
            }
        }

        private String generateMaxHRInsight(int measured, int assumed) {
            if (measured <= 0) return "No max HR data measured yet";

            int diff = measured - assumed;
            if (diff == 0) {
                return String.format("Your max HR matches your assumption (%d bpm)", measured);
            } else if (diff > 0) {
                return String.format("Your max HR is %d bpm higher than assumed (%d vs %d)", diff, measured, assumed);
            } else {
                return String.format("Your max HR is %d bpm lower than assumed (%d vs %d)", -diff, measured, assumed);
            }
        }

        private String generateEducationalNote(int measuredMaxHR, int assumedMaxHR, SettingsManager settings) {
            boolean isManual = settings.isManualMaxHR();

            if (measuredMaxHR < assumedMaxHR - 5) {
                if (isManual) {
                    return "Your measured max HR is lower than your manual setting. Consider verifying with intense exercise testing.";
                } else {
                    return "Your measured max HR is lower than the formula estimate. You may not have reached your true maximum yet.";
                }
            } else if (measuredMaxHR > assumedMaxHR + 5) {
                if (isManual) {
                    return "Your measured max HR exceeds your manual setting! Your true maximum appears to be higher.";
                } else {
                    return "Your measured max HR exceeds the formula estimate! Age-based formulas are just averages.";
                }
            } else {
                if (isManual) {
                    return "Your measured max HR matches your manual setting. For precise measurement, consider clinical testing.";
                } else {
                    return "Your measured max HR aligns with age-based formulas. Individual variation is normal.";
                }
            }
        }
    }

    public HealthInsights analyzeHealthMetrics(TreeMap<LocalDate, Integer> historicalRHR,
                                               SettingsManager settingsManager,
                                               SQLiteDatabase database) {
        int assumedRHR = settingsManager.getRHR();
        int assumedMaxHR = settingsManager.getMaxHR();

        // Get measured values
        int measuredRHR = calculateMeasuredRHR(historicalRHR);
        int measuredMaxHR = calculateMeasuredMaxHR(database);

        Log.d(TAG, String.format("Health metrics - RHR: %d vs %d, MaxHR: %d vs %d",
                measuredRHR, assumedRHR, measuredMaxHR, assumedMaxHR));

        // CORRECTED: Pass all 5 parameters
        return new HealthInsights(
                measuredRHR,
                assumedRHR,
                measuredMaxHR,
                assumedMaxHR,
                settingsManager  // This was missing!
        );
    }

    private int calculateMeasuredRHR(TreeMap<LocalDate, Integer> historicalRHR) {
        if (historicalRHR == null || historicalRHR.isEmpty()) {
            return 0;
        }

        // Simple 30-day average
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(30);

        double sum = 0;
        int count = 0;

        for (java.util.Map.Entry<LocalDate, Integer> entry : historicalRHR.entrySet()) {
            LocalDate entryDate = entry.getKey();
            if (!entryDate.isBefore(startDate) && !entryDate.isAfter(today)) {
                sum += entry.getValue();
                count++;
            }
        }

        return count > 0 ? (int) Math.round(sum / count) : 0;
    }

    private int calculateMeasuredMaxHR(SQLiteDatabase database) {
        if (database == null || !database.isOpen()) {
            return 0;
        }

        try {
            // Get top 100 heart rates to calculate 95th percentile
            String sql = "SELECT HEART_RATE FROM " + AppConstants.PaiesqueTables.HEART_RATES +
                    " WHERE HEART_RATE > 100 ORDER BY HEART_RATE DESC LIMIT 100";

            List<Integer> topHRs = new ArrayList<>();
            try (Cursor cursor = database.rawQuery(sql, null)) {
                if (cursor != null) {
                    while (cursor.moveToNext()) {
                        topHRs.add(cursor.getInt(0));
                    }
                }
            }

            if (!topHRs.isEmpty()) {
                // Use 95th percentile (5th element from top 100) to exclude outliers
                int index = (int) (topHRs.size() * 0.05);
                int measuredMaxHR = topHRs.get(Math.max(0, index));
                Log.d(TAG, "Measured max HR (95th percentile): " + measuredMaxHR);
                return measuredMaxHR;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error calculating measured max HR", e);
        }

        return 0;
    }
}