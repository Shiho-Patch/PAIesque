package org.ojrandom.paiesque.data;
import android.util.Log;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

public class DateUtils {
    private final String TAG = "DateUtils";
    private final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE;

    public String getMostRecentDateMinusDays(List<Map<String, String>> data, int days) {
        if (data == null) {
            Log.w(TAG, "data list is null");
            return null;
        }

        if (data.isEmpty()) {
            Log.w(TAG, "data list is empty");
            return null;
        }

        Log.i(TAG, "Processing data list with " + data.size() + " entries");

        try {
            LocalDate mostRecentDate = null;
            int processedEntries = 0;
            int skippedEntries = 0;

            for (int i = 0; i < data.size(); i++) {
                Map<String, String> entry = data.get(i);
                String dateStr = entry.get("date");

                if (dateStr == null || dateStr.trim().isEmpty()) {
                    Log.w(TAG, "Entry at index " + i + " has null or empty date string");
                    skippedEntries++;
                    continue;
                }

                try {
                    LocalDate currentDate = LocalDate.parse(dateStr, DATE_FORMATTER);
                    processedEntries++;

                    if (mostRecentDate == null || currentDate.isAfter(mostRecentDate)) {
                        Log.d(TAG, "New most recent date found: " + dateStr);
                        mostRecentDate = currentDate;
                    }

                } catch (DateTimeParseException e) {
                    Log.w(TAG, "Failed to parse date string: '" + dateStr + "' at index " + i);
                    skippedEntries++;
                }
            }

            Log.i(TAG, "Processed " + processedEntries + " entries, skipped " + skippedEntries + " entries");

            if (mostRecentDate == null) {
                Log.e(TAG, "No valid dates found in the data list");
                return null;
            }

            LocalDate dateMinus8Days = mostRecentDate.minusDays(days);
            String result = dateMinus8Days.format(DATE_FORMATTER);

            Log.i(TAG, "Most recent date: " + mostRecentDate + ", minus 8 days: " + result);

            return result;

        } catch (Exception e) {
            Log.e(TAG, "Unexpected error while processing dates", e);
            return null;
        }
    }

    public int dateToTimestamp(String dateString) {
        //String dateString = "2025-09-03";

        if(dateString == null) {
            return 0;
        }

        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd");
            sdf.setTimeZone(TimeZone.getDefault()); // Use system timezone

            Date date = sdf.parse(dateString);
            long timestampMs = date.getTime();
            // ← CONVERT TO SECONDS

            return (int) (timestampMs / 1000L);
        } catch (ParseException e) {
            Log.e(TAG, "Unexpected error while processing date string", e);
            return 0;
        }
    }
}
