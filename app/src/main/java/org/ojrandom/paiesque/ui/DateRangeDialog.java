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
 */
public class DateRangeDialog extends DialogFragment {
    private static final String TAG = "DateRangeDialog";

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private DateRangeListener listener;
    private int minDate;      // Earliest available date (YYYYMMDD)
    private int maxDate;      // Latest available date (today) (YYYYMMDD)
    private int currentEndDate;   // Current end date (YYYYMMDD), 0 = today
    private int currentDuration;   // Current duration in days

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

        AppLogger.d(TAG, String.format("Dialog opened - minDate=%d, maxDate=%d, currentEndDate=%d, currentDuration=%d",
                minDate, maxDate, currentEndDate, currentDuration));

        // Handle "today" special value (0)
        if (currentEndDate == 0) {
            currentEndDate = maxDate;
            AppLogger.d(TAG, "currentEndDate was 0, using maxDate=" + maxDate);
        }

        // If no current values, set defaults
        if (currentEndDate == 0) {
            currentEndDate = maxDate; // Today
        }
        if (currentDuration == 0) {
            currentDuration = 30; // Default 30 days
        }

        // Ensure duration doesn't exceed available days
        int maxPossibleDuration = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate)) + 1;
        if (currentDuration > maxPossibleDuration) {
            currentDuration = maxPossibleDuration;
            AppLogger.d(TAG, "Adjusted duration to max possible: " + maxPossibleDuration);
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

        if (totalDays == 0) {
            // Only one day available - disable sliders but set valid ranges
            AppLogger.d(TAG, "Only one day available, disabling sliders");

            sliderHistory.setValueFrom(0);
            sliderHistory.setValueTo(1);
            sliderHistory.setValue(0);
            sliderHistory.setEnabled(false);
            sliderHistory.setLabelFormatter(value -> intToLocalDate(minDate).format(DATE_FORMATTER));

            sliderDuration.setValueFrom(0);
            sliderDuration.setValueTo(1);
            sliderDuration.setValue(1);
            sliderDuration.setEnabled(false);
            sliderDuration.setLabelFormatter(value -> "1 day");

            currentDuration = 1;
            currentEndDate = maxDate;
        } else {
            // Multiple days available - normal configuration
            sliderHistory.setValueFrom(0);
            sliderHistory.setValueTo(totalDays);

            // Calculate current history value (handle currentEndDate=0 specially)
            float currentHistoryValue;
            if (currentEndDate == 0) {
                currentHistoryValue = totalDays; // Today = max position
            } else {
                currentHistoryValue = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate));
            }
            sliderHistory.setValue(currentHistoryValue);
            AppLogger.d(TAG, "History slider: totalDays=" + totalDays + ", currentValue=" + currentHistoryValue);

            sliderHistory.setLabelFormatter(value -> {
                LocalDate date = intToLocalDate(minDate).plusDays((long) value);
                return date.format(DATE_FORMATTER);
            });

            // Configure duration slider
            int maxDuration = (int) totalDays + 1;
            sliderDuration.setValueFrom(1);
            sliderDuration.setValueTo(maxDuration);
            sliderDuration.setValue(currentDuration);
            AppLogger.d(TAG, "Duration slider: maxDuration=" + maxDuration + ", currentValue=" + currentDuration);

            sliderDuration.setLabelFormatter(value -> String.format("%d days", (int) value));
        }

        // Update initial display
        updateRangeText(tvRange, currentEndDate, currentDuration);
        updateHistoryLabel(tvHistoryLabel, currentEndDate);
        updateDurationLabel(tvDurationLabel, currentDuration);

        // Only add listeners if we have multiple days
        if (totalDays > 0) {
            // History slider listener - FIXED to handle "today" specially
            sliderHistory.addOnChangeListener((slider, value, fromUser) -> {
                if (fromUser) {
                    // Check if we're at the maximum position (today)
                    if (Math.abs(value - totalDays) < 0.1) {
                        currentEndDate = 0; // Special value for "today"
                        AppLogger.d(TAG, "History slider set to TODAY (endDate=0)");
                    } else {
                        LocalDate newEndLocalDate = intToLocalDate(minDate).plusDays((long) value);
                        currentEndDate = localDateToInt(newEndLocalDate);
                        AppLogger.d(TAG, "History slider changed to: " + currentEndDate);
                    }

                    // Adjust duration if it would exceed available data
                    if (currentEndDate != 0) {
                        LocalDate startDate = intToLocalDate(currentEndDate).minusDays(currentDuration - 1);
                        if (startDate.isBefore(intToLocalDate(minDate))) {
                            // Duration too long for this end date, reduce it
                            int availableDays = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate)) + 1;
                            currentDuration = availableDays;
                            sliderDuration.setValue(currentDuration);
                            updateDurationLabel(tvDurationLabel, currentDuration);
                            AppLogger.d(TAG, "Adjusted duration to " + currentDuration + " due to min date limit");
                        }
                    }

                    updateRangeText(tvRange, currentEndDate, currentDuration);
                    updateHistoryLabel(tvHistoryLabel, currentEndDate);
                }
            });

            // Duration slider listener
            sliderDuration.addOnChangeListener((slider, value, fromUser) -> {
                if (fromUser) {
                    currentDuration = (int) value;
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

                            AppLogger.d(TAG, "Adjusted end date to " + currentEndDate + " due to duration");
                        }
                    }

                    updateRangeText(tvRange, currentEndDate, currentDuration);
                    updateDurationLabel(tvDurationLabel, currentDuration);
                }
            });
        }

        builder.setPositiveButton("Apply", (dialog, which) -> {
            AppLogger.d(TAG, "Apply button clicked - endDate=" + currentEndDate + ", duration=" + currentDuration);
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