package org.ojrandom.paiesque.data;
import android.util.Log;

import java.util.List;
import java.util.Map;

public class HeartRateCorrector {
    private static final String TAG = "HeartRateCorrector";

    /**
     * Corrects heart rate values that have rolled over due to signed byte storage.
     *
     * The 8-bit integer rollover issue:
     * - Original value 128 becomes -128 (128 - 256 = -128)
     * - Original value 129 becomes -127 (129 - 256 = -127)
     * - Original value 255 becomes -1 (255 - 256 = -1)
     *
     * Correction: negative values get +256 added
     */
    public void correctHeartRateRollover(List<Map<String, String>> heartRates) {
        int correctedCount = 0;

        for (Map<String, String> reading : heartRates) {
            String hrValueString = reading.get("HEART_RATE");
            if (hrValueString == null) continue;

            try {
                int originalValue = Integer.parseInt(hrValueString);

                if (originalValue < 0) {
                    // This is likely an 8-bit rollover issue
                    int correctedValue = originalValue + 256;

                    // Verify the correction makes physiological sense
                    if (correctedValue >= 128 && correctedValue <= 255) {
                        reading.put("HEART_RATE", String.valueOf(correctedValue));
                        correctedCount++;

                        if (correctedCount <= 5) { // Log first 5 corrections as examples
                            Log.i(TAG, "Corrected heart rate rollover: " +
                                    originalValue + " -> " + correctedValue);
                        }
                    } else {
                        Log.w(TAG, "Suspicious correction: " + originalValue + " -> " +
                                correctedValue + " (outside expected 128-255 range)");
                    }
                }
                // Note: Values between 0-30 might be invalid but we don't correct them here
                // They'll be filtered out later in filterValidHeartRates()

            } catch (NumberFormatException e) {
                Log.w(TAG, "Invalid heart rate value format: " + hrValueString);
            }
        }

        if (correctedCount > 0) {
            Log.i(TAG, "Corrected " + correctedCount + " heart rate rollover values");
        }
    }
}