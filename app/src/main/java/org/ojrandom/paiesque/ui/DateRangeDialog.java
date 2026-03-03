package org.ojrandom.paiesque.ui;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.google.android.material.slider.Slider;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

/**
 * Dialog for selecting date range with two sliders:
 * - History slider: moves the entire window backward/forward (end date)
 * - Duration slider: controls how many days to display
 *
 * Special value: endDate = 0 means "today" (dynamic)
 *
 * Duration slider uses logarithmic scaling for easier fine-tuning of small values
 * when the total date range is large.
 */
public class DateRangeDialog extends DialogFragment {
    private static final String TAG = "DateRangeDialog";

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy");

    // Logarithmic scaling constants
    private static final double LOG_MIN = Math.log(1);
    private double logMax;
    private double logRange;

    private DateRangeListener listener;
    private int minDate;      // Earliest available date (YYYYMMDD)
    private int maxDate;      // Latest available date (today) (YYYYMMDD)
    private int currentEndDate;   // Current end date (YYYYMMDD), 0 = today
    private int currentDuration;   // Current duration in days
    private int maxDuration;       // Maximum possible duration

    public interface DateRangeListener {
        void onDateRangeSelected(int endDate, int duration);
    }

    public static DateRangeDialog newInstance(int minDate, int maxDate,
                                              int currentEndDate, int currentDuration) {
        DateRangeDialog dialog = new DateRangeDialog();
        Bundle args = new Bundle();
        args.putInt("minDate", minDate);
        args.putInt("maxDate", maxDate);
        args.putInt("currentEndDate", currentEndDate);
        args.putInt("currentDuration", currentDuration);
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        try {
            listener = (DateRangeListener) context;
            AppLogger.d(TAG, "Listener attached via context");
        } catch (ClassCastException e) {
            AppLogger.e(TAG, "Parent activity must implement DateRangeListener");
            throw new ClassCastException(context.toString() + " must implement DateRangeListener");
        }
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Bundle args = getArguments();
        if (args == null) {
            AppLogger.e(TAG, "No arguments provided");
            return super.onCreateDialog(savedInstanceState);
        }

        minDate = args.getInt("minDate");
        maxDate = args.getInt("maxDate");
        currentEndDate = args.getInt("currentEndDate");
        currentDuration = args.getInt("currentDuration");

        LocalDate today = LocalDate.now();
        int todayInt = localDateToInt(today);

        AppLogger.d(TAG, String.format("Dialog opened - minDate=%d (%s), maxDate=%d (%s), currentEndDate=%d (%s), currentDuration=%d, today=%d (%s)",
                minDate, intToLocalDate(minDate),
                maxDate, intToLocalDate(maxDate),
                currentEndDate, (currentEndDate == 0 ? "TODAY" : String.valueOf(intToLocalDate(currentEndDate))),
                currentDuration,
                todayInt, today));

        // IMPORTANT FIX: Do NOT convert currentEndDate=0 to maxDate
        // Keep the special value throughout the dialog
        if (currentEndDate == 0) {
            AppLogger.d(TAG, "currentEndDate is 0 (TODAY), will preserve this special value");
        }

        // If no current values, set defaults
        if (currentDuration == 0) {
            currentDuration = 30; // Default 30 days
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(requireActivity());
        builder.setTitle("Select Date Range");

        android.view.View view = getLayoutInflater().inflate(R.layout.dialog_date_range, null);
        builder.setView(view);

        // Initialize views
        Slider sliderHistory = view.findViewById(R.id.slider_history);
        Slider sliderDuration = view.findViewById(R.id.slider_duration);
        TextView tvRange = view.findViewById(R.id.tv_date_range);
        TextView tvHistoryLabel = view.findViewById(R.id.tv_history_label);
        TextView tvDurationLabel = view.findViewById(R.id.tv_duration_label);

        float totalDays = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate));

        AppLogger.d(TAG, "Total days between min and max: " + totalDays);

        if (totalDays == 0) {
            // Only one day available - disable sliders but set valid ranges
            AppLogger.d(TAG, "Only one day available, disabling sliders");

            sliderHistory.setValueFrom(0);
            sliderHistory.setValueTo(1);
            sliderHistory.setValue(0);
            sliderHistory.setEnabled(false);
            sliderHistory.setStepSize(1.0f);
            sliderHistory.setLabelFormatter(value -> intToLocalDate(minDate).format(DATE_FORMATTER));

            sliderDuration.setValueFrom(0);
            sliderDuration.setValueTo(1);
            sliderDuration.setValue(1);
            sliderDuration.setEnabled(false);
            sliderDuration.setStepSize(1.0f);
            sliderDuration.setLabelFormatter(value -> "1 day");

            currentDuration = 1;
            // If only one day, that day IS today/maxDate
            currentEndDate = 0; // Special value for today
        } else {
            // Multiple days available - normal configuration
            sliderHistory.setValueFrom(0);
            sliderHistory.setValueTo(totalDays);
            sliderHistory.setStepSize(1.0f); // History slider uses integer steps (1 day per step)

            // Calculate current history value (handle currentEndDate=0 specially)
            float currentHistoryValue;
            if (currentEndDate == 0) {
                currentHistoryValue = totalDays; // Today = max position
                AppLogger.d(TAG, "currentEndDate=0 (TODAY), setting history slider to max: " + totalDays);
            } else {
                currentHistoryValue = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate));
                AppLogger.d(TAG, "currentEndDate=" + currentEndDate +
                        ", setting history slider to: " + currentHistoryValue);
            }
            sliderHistory.setValue(currentHistoryValue);

            sliderHistory.setLabelFormatter(value -> {
                LocalDate date = intToLocalDate(minDate).plusDays((long) value);
                return date.format(DATE_FORMATTER);
            });

            // ========== LOGARITHMIC DURATION SLIDER ==========
            this.maxDuration = (int) totalDays + 1;
            this.logMax = Math.log(maxDuration);
            this.logRange = logMax - LOG_MIN;

            // Set slider range in log space
            sliderDuration.setValueFrom((float) LOG_MIN);
            sliderDuration.setValueTo((float) logMax);

            // CRITICAL FIX: Set stepSize to 0 for logarithmic scale
            // This allows any float value within the range
            sliderDuration.setStepSize(0.0f);

            // Convert current duration to log scale
            double currentLog = Math.log(currentDuration);
            sliderDuration.setValue((float) currentLog);

            AppLogger.d(TAG, "Duration slider (logarithmic): maxDuration=" + maxDuration +
                    ", logMax=" + logMax + ", currentLog=" + currentLog +
                    ", currentValue=" + currentDuration);

            // Custom label formatter that converts back to linear scale
            sliderDuration.setLabelFormatter(value -> {
                int days = (int) Math.round(Math.exp(value));
                return String.format("%d days", days);
            });
        }

        // Update initial display
        updateRangeText(tvRange, currentEndDate, currentDuration);
        updateHistoryLabel(tvHistoryLabel, currentEndDate);
        updateDurationLabel(tvDurationLabel, currentDuration);

        // Only add listeners if we have multiple days
        if (totalDays > 0) {
            // History slider listener - FIXED to handle "today" correctly
            sliderHistory.addOnChangeListener((slider, value, fromUser) -> {
                if (fromUser) {
                    // Check if we're at the maximum position (today)
                    if (Math.abs(value - totalDays) < 0.1) { // totalDays is the max value
                        currentEndDate = 0; // Special value for "today"
                        AppLogger.d(TAG, "History slider set to TODAY (endDate=0) - today's actual date: " +
                                LocalDate.now().format(DATE_FORMATTER));
                    } else {
                        LocalDate newEndLocalDate = intToLocalDate(minDate).plusDays((long) value);
                        currentEndDate = localDateToInt(newEndLocalDate);
                        AppLogger.d(TAG, "History slider changed to: " + currentEndDate +
                                " (" + newEndLocalDate.format(DATE_FORMATTER) + ")");
                    }

                    // Adjust duration if it would exceed available data
                    if (currentEndDate != 0) {
                        LocalDate startDate = intToLocalDate(currentEndDate).minusDays(currentDuration - 1);
                        if (startDate.isBefore(intToLocalDate(minDate))) {
                            int availableDays = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate)) + 1;
                            currentDuration = availableDays;
                            updateDurationSliderPosition(sliderDuration);
                            updateDurationLabel(tvDurationLabel, currentDuration);
                            AppLogger.d(TAG, "Adjusted duration to " + currentDuration + " due to min date limit");
                        }
                    }

                    updateRangeText(tvRange, currentEndDate, currentDuration);
                    updateHistoryLabel(tvHistoryLabel, currentEndDate);
                }
            });

            // Duration slider listener - with logarithmic to linear conversion
            sliderDuration.addOnChangeListener((slider, value, fromUser) -> {
                if (fromUser) {
                    // Convert from log back to linear
                    int newDuration = (int) Math.round(Math.exp(value));

                    // Ensure we don't exceed max or go below 1
                    newDuration = Math.max(1, Math.min(maxDuration, newDuration));

                    // Only update if changed (prevents rounding flicker)
                    if (newDuration != currentDuration) {
                        currentDuration = newDuration;
                        AppLogger.d(TAG, "Duration slider changed to: " + currentDuration);

                        // Ensure we don't go before min date
                        if (currentEndDate != 0) {
                            LocalDate startDate = intToLocalDate(currentEndDate).minusDays(currentDuration - 1);
                            if (startDate.isBefore(intToLocalDate(minDate))) {
                                // Move end date forward to accommodate duration
                                long daysNeeded = currentDuration - 1;
                                LocalDate newEndDate = intToLocalDate(minDate).plusDays(daysNeeded);
                                currentEndDate = localDateToInt(newEndDate);

                                // Update history slider
                                float newHistoryValue = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate));
                                sliderHistory.setValue(newHistoryValue);
                                updateHistoryLabel(tvHistoryLabel, currentEndDate);

                                AppLogger.d(TAG, "Adjusted end date to " + currentEndDate +
                                        " (" + newEndDate.format(DATE_FORMATTER) + ") due to duration");
                            }
                        }

                        updateRangeText(tvRange, currentEndDate, currentDuration);
                        updateDurationLabel(tvDurationLabel, currentDuration);
                    }
                }
            });
        }

        builder.setPositiveButton("Apply", (dialog, which) -> {
            AppLogger.d(TAG, "Apply button clicked - endDate=" + currentEndDate +
                    (currentEndDate == 0 ? " (TODAY = " + LocalDate.now().format(DATE_FORMATTER) + ")" :
                            " (" + intToLocalDate(currentEndDate).format(DATE_FORMATTER) + ")") +
                    ", duration=" + currentDuration);

            // Log stack trace to confirm this is the ONLY place calling back
            StackTraceElement[] stackTrace = Thread.currentThread().getStackTrace();
            StringBuilder sb = new StringBuilder();
            sb.append("DateRangeDialog calling onDateRangeSelected() with endDate=").append(currentEndDate);
            if (currentEndDate == 0) {
                sb.append(" (TODAY)");
            }
            sb.append("\nCall stack:");
            for (int i = 3; i < Math.min(stackTrace.length, 8); i++) {
                sb.append("\n  at ").append(stackTrace[i].getClassName())
                        .append(".").append(stackTrace[i].getMethodName())
                        .append("(").append(stackTrace[i].getFileName())
                        .append(":").append(stackTrace[i].getLineNumber()).append(")");
            }
            AppLogger.d(TAG, sb.toString());

            if (listener != null) {
                listener.onDateRangeSelected(currentEndDate, currentDuration);
            } else {
                AppLogger.e(TAG, "Listener is null when Apply clicked!");
            }
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> {
            AppLogger.d(TAG, "Cancel button clicked");
        });

        return builder.create();
    }

    /**
     * Update the duration slider position based on current duration
     * Converts linear duration to logarithmic scale
     */
    private void updateDurationSliderPosition(Slider sliderDuration) {
        double currentLog = Math.log(currentDuration);
        // Clamp to slider range
        currentLog = Math.max(LOG_MIN, Math.min(logMax, currentLog));
        sliderDuration.setValue((float) currentLog);
    }

    private void updateRangeText(TextView tv, int endDate, int duration) {
        LocalDate end;
        if (endDate == 0) {
            end = LocalDate.now(); // Today
        } else {
            end = intToLocalDate(endDate);
        }
        LocalDate start = end.minusDays(duration - 1);

        String text = String.format("From %s to %s (%d days)",
                start.format(DATE_FORMATTER),
                end.format(DATE_FORMATTER),
                duration);

        tv.setText(text);
        AppLogger.d(TAG, "Range text updated: " + text);
    }

    private void updateHistoryLabel(TextView tv, int endDate) {
        LocalDate end;
        if (endDate == 0) {
            end = LocalDate.now();
        } else {
            end = intToLocalDate(endDate);
        }
        String text = "End date: " + end.format(DATE_FORMATTER);
        tv.setText(text);
    }

    private void updateDurationLabel(TextView tv, int duration) {
        String text = "Days: " + duration;
        tv.setText(text);
    }

    private LocalDate intToLocalDate(int dateInt) {
        try {
            int year = dateInt / 10000;
            int month = (dateInt % 10000) / 100;
            int day = dateInt % 100;
            return LocalDate.of(year, month, day);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error parsing date: " + dateInt, e);
            return LocalDate.now();
        }
    }

    private int localDateToInt(LocalDate date) {
        return date.getYear() * 10000 + date.getMonthValue() * 100 + date.getDayOfMonth();
    }

    private int daysBetween(LocalDate start, LocalDate end) {
        return (int) ChronoUnit.DAYS.between(start, end);
    }
}