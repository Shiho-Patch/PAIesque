package org.ojrandom.paiesque.calculation.recovery;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.repositories.DailyHrvRepository;
import org.ojrandom.paiesque.data.repositories.RhrRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.TreeMap;

/**
 * Handles trend (EWMA / ACWR) recalculation for RHR and HRV.
 * Instantiated as needed by DataManager – no static state.
 */
public class RecoveryTrendCalculator {
    private static final String TAG = "RecoveryTrendCalculator";

    public void recalculateRhrTrends(TreeMap<LocalDate, Integer> dailyRhrValues,
                                     int deviceId,
                                     int acuteWindow,
                                     int chronicWindow,
                                     RhrRepository rhrRepo) {
        if (dailyRhrValues.isEmpty()) return;

        double lambdaAcute  = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        Double ewma7d = null;
        Double ewma30d = null;

        for (LocalDate date : dailyRhrValues.keySet()) {
            Integer rhr = dailyRhrValues.get(date);
            if (rhr != null) {
                if (ewma7d == null) {
                    ewma7d = (double) rhr;
                    ewma30d = (double) rhr;
                } else {
                    ewma7d = (rhr * lambdaAcute) + (ewma7d * (1 - lambdaAcute));
                    ewma30d = (rhr * lambdaChronic) + (ewma30d * (1 - lambdaChronic));
                }
            }
            if (ewma7d != null && ewma30d != null) {
                double acwr = (ewma30d > 0) ? ewma7d / ewma30d : 0;
                rhrRepo.updateRhrTrendData(deviceId, date, ewma7d, ewma30d, acwr);
            }
        }
        AppLogger.d(TAG, "RHR trends recalculated for device " + deviceId);
    }

    public void recalculateHrvTrends(TreeMap<LocalDate, Double> dailyHrvValues,
                                     int deviceId,
                                     int acuteWindow,
                                     int chronicWindow,
                                     DailyHrvRepository dailyHrvRepo) {
        if (dailyHrvValues.isEmpty()) return;

        double lambdaAcute  = 2.0 / (acuteWindow + 1.0);
        double lambdaChronic = 2.0 / (chronicWindow + 1.0);

        Double ewma7d = null;
        Double ewma30d = null;

        for (LocalDate date : dailyHrvValues.keySet()) {
            Double hrv = dailyHrvValues.get(date);
            if (hrv != null) {
                if (ewma7d == null) {
                    ewma7d = hrv;
                    ewma30d = hrv;
                } else {
                    ewma7d = (hrv * lambdaAcute) + (ewma7d * (1 - lambdaAcute));
                    ewma30d = (hrv * lambdaChronic) + (ewma30d * (1 - lambdaChronic));
                }
            }
            if (ewma7d != null && ewma30d != null) {
                double acwr = (ewma30d > 0) ? ewma7d / ewma30d : 0;
                dailyHrvRepo.updateHrvTrendData(deviceId, date, ewma7d, ewma30d, acwr);
            }
        }
        AppLogger.d(TAG, "HRV trends recalculated for device " + deviceId);
    }
}