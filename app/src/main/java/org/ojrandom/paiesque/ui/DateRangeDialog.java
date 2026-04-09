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
 *   Features rate-dependent scaling for precise navigation across large ranges
 * - Duration slider: controls how many days to display
 *   Uses logarithmic scaling for easier fine-tuning of small values
 * <p>
 * Special value: endDate = 0 means "today" (dynamic)
 */
public class DateRangeDialog extends DialogFragment {
    private static final String TAG = "DateRangeDialog";

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy");

    // Logarithmic scaling constants for duration slider
    private static final double LOG_MIN = Math.log(1);
    private double logMax;

    // Rate-dependent scaling constants for history slider
    private static final int VELOCITY_SAMPLES = 3;
    private static final long VELOCITY_TIMEOUT_MS = 100; // Reset if no movement for 100ms
    private static final float VELOCITY_VERY_FAST = 800;  // px/s
    private static final float VELOCITY_FAST = 400;       // px/s
    private static final float VELOCITY_NORMAL = 150;     // px/s
    private static final float VELOCITY_SLOW = 50;        // px/s

    private float[] lastPositions = new float[VELOCITY_SAMPLES];
    private long[] lastTimes = new long[VELOCITY_SAMPLES];
    private int sampleIndex = 0;
    private boolean isDragging = false;
    private float currentStepSize = 1.0f;

    private DateRangeListener listener;
    private int minDate;      // Earliest available date (YYYYMMDD)
    private int maxDate;      // Latest available date (today) (YYYYMMDD)
    private int currentEndDate;   // Current end date (YYYYMMDD), 0 = today
    private int currentDuration;   // Current duration in days
    private int maxDuration;       // Maximum possible duration
    private float totalDays;       // Total days between min and max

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

        this.totalDays = daysBetween(intToLocalDate(minDate), intToLocalDate(maxDate));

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
            setupHistorySlider(sliderHistory);
            setupDurationSlider(sliderDuration);
        }

        // Update initial display
        updateRangeText(tvRange, currentEndDate, currentDuration);
        updateHistoryLabel(tvHistoryLabel, currentEndDate);
        updateDurationLabel(tvDurationLabel, currentDuration);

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
     * Set up the history slider with rate-dependent scaling
     */
    private void setupHistorySlider(Slider sliderHistory) {
        sliderHistory.setValueFrom(0);
        sliderHistory.setValueTo(totalDays);
        sliderHistory.setStepSize(1.0f); // Base step is 1 day, but we'll override in listener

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
            // Show "Today" when at or very near the maximum
            if (value >= totalDays - 0.5f) {
                return "Today";
            }
            LocalDate date = intToLocalDate(minDate).plusDays((long) value);
            return date.format(DATE_FORMATTER);
        });

        // Add listener with rate-dependent scaling
        sliderHistory.addOnChangeListener(new Slider.OnChangeListener() {
            private float lastValue = sliderHistory.getValue();

            @Override
            public void onValueChange(@NonNull Slider slider, float value, boolean fromUser) {
                if (!fromUser) return;

                long currentTime = System.currentTimeMillis();

                // Detect start of drag
                if (!isDragging) {
                    isDragging = true;
                    resetVelocitySamples();
                    addVelocitySample(value, currentTime);
                    lastValue = value;
                    return;
                }

                // Add current sample
                addVelocitySample(value, currentTime);

                // Calculate current velocity
                float velocity = calculateVelocity();

                // Determine step size based on velocity and total range
                float stepSize = determineStepSize(velocity, totalDays);

                // Calculate the actual movement
                float delta = value - lastValue;

                // Apply step size to movement
                float steppedDelta;
                if (Math.abs(delta) < stepSize) {
                    steppedDelta = 0;
                } else {
                    steppedDelta = Math.round(delta / stepSize) * stepSize;
                }

                // Calculate new value
                float newValue = lastValue + steppedDelta;

                // Clamp to valid range
                newValue = Math.max(0, Math.min(totalDays, newValue));

                // Update if changed
                if (Math.abs(newValue - lastValue) > 0.01f) {
                    lastValue = newValue;
                    slider.setValue(newValue);

                    // ========== HANDLE FAR LEFT (FIRST DAY) ==========
                    if (Math.abs(newValue) < 0.1) {
                        LocalDate newEndLocalDate = intToLocalDate(minDate);
                        currentEndDate = localDateToInt(newEndLocalDate);

                        // Force duration to 1 day at the earliest date
                        if (currentDuration != 1) {
                            currentDuration = 1;

                            Dialog dialog = getDialog();
                            if (dialog != null) {
                                Slider durationSlider = dialog.findViewById(R.id.slider_duration);
                                if (durationSlider != null) {
                                    double currentLog = Math.log(currentDuration);
                                    durationSlider.setValue((float) currentLog);
                                }

                                TextView tvDurationLabel = dialog.findViewById(R.id.tv_duration_label);
                                if (tvDurationLabel != null) {
                                    updateDurationLabel(tvDurationLabel, currentDuration);
                                }
                            }
                        }
                    }
                    // ========== HANDLE NORMAL POSITIONS (not at far right) ==========
                    else if (newValue < totalDays - 0.5f) {
                        LocalDate newEndLocalDate = intToLocalDate(minDate).plusDays((long) newValue);
                        currentEndDate = localDateToInt(newEndLocalDate);
                    }

                    // ========== ADJUST DURATION IF NEEDED ==========
                    if (currentEndDate != 0 && Math.abs(newValue) >= 0.1 && newValue < totalDays - 0.5f) {
                        LocalDate startDate = intToLocalDate(currentEndDate).minusDays(currentDuration - 1);
                        if (startDate.isBefore(intToLocalDate(minDate))) {
                            int availableDays = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate)) + 1;

                            if (availableDays != currentDuration) {
                                currentDuration = availableDays;

                                Dialog dialog = getDialog();
                                if (dialog != null) {
                                    Slider durationSlider = dialog.findViewById(R.id.slider_duration);
                                    if (durationSlider != null) {
                                        double currentLog = Math.log(currentDuration);
                                        durationSlider.setValue((float) currentLog);
                                    }

                                    TextView tvDurationLabel = dialog.findViewById(R.id.tv_duration_label);
                                    if (tvDurationLabel != null) {
                                        updateDurationLabel(tvDurationLabel, currentDuration);
                                    }
                                }
                            }
                        }
                    }

                    // Update UI
                    Dialog dialog = getDialog();
                    if (dialog != null) {
                        TextView tvRange = dialog.findViewById(R.id.tv_date_range);
                        TextView tvHistoryLabel = dialog.findViewById(R.id.tv_history_label);

                        if (tvRange != null) {
                            updateRangeText(tvRange, currentEndDate, currentDuration);
                        }
                        if (tvHistoryLabel != null) {
                            updateHistoryLabel(tvHistoryLabel, currentEndDate);
                        }
                    }
                }
            }
        });

        // Detect end of drag - SNAP TO TODAY if near the right edge
        sliderHistory.addOnSliderTouchListener(new Slider.OnSliderTouchListener() {
            @Override
            public void onStartTrackingTouch(@NonNull Slider slider) {
                isDragging = true;
                resetVelocitySamples();
            }

            @Override
            public void onStopTrackingTouch(@NonNull Slider slider) {
                isDragging = false;

                float value = slider.getValue();

                // SNAP TO TODAY: If the slider is near the right edge, snap to "today"
                if (value >= slider.getValueTo() - 0.5f) {
                    // Snap the slider to the maximum position
                    slider.setValue(slider.getValueTo());
                    currentEndDate = 0; // Special value for "today"

                    // Adjust duration if it exceeds available data
                    LocalDate today = LocalDate.now();
                    LocalDate startDate = today.minusDays(currentDuration - 1);
                    LocalDate minLocalDate = intToLocalDate(minDate);

                    if (startDate.isBefore(minLocalDate)) {
                        int availableDays = daysBetween(minLocalDate, today) + 1;

                        if (availableDays != currentDuration) {
                            currentDuration = availableDays;

                            Dialog dialog = getDialog();
                            if (dialog != null) {
                                Slider durationSlider = dialog.findViewById(R.id.slider_duration);
                                if (durationSlider != null) {
                                    double currentLog = Math.log(currentDuration);
                                    durationSlider.setValue((float) currentLog);
                                }

                                TextView tvDurationLabel = dialog.findViewById(R.id.tv_duration_label);
                                if (tvDurationLabel != null) {
                                    updateDurationLabel(tvDurationLabel, currentDuration);
                                }
                            }
                        }
                    }

                    // Update UI labels
                    Dialog dialog = getDialog();
                    if (dialog != null) {
                        TextView tvRange = dialog.findViewById(R.id.tv_date_range);
                        TextView tvHistoryLabel = dialog.findViewById(R.id.tv_history_label);

                        if (tvRange != null) {
                            updateRangeText(tvRange, currentEndDate, currentDuration);
                        }
                        if (tvHistoryLabel != null) {
                            updateHistoryLabel(tvHistoryLabel, currentEndDate);
                        }
                    }
                }
            }
        });
    }

    /**
     * Determine step size based on velocity and total range
     */
    private float determineStepSize(float velocity, float totalDays) {
        // Base step is 1% of total range (minimum 1 day)
        float baseStep = Math.max(1, Math.round(totalDays * 0.01f));

        if (velocity > VELOCITY_VERY_FAST) {
            // Very fast: 5% of range
            return Math.max(1, baseStep * 5);
        } else if (velocity > VELOCITY_FAST) {
            // Fast: 2% of range
            return Math.max(1, baseStep * 2);
        } else if (velocity > VELOCITY_NORMAL) {
            // Normal: 1% of range
            return baseStep;
        } else if (velocity > VELOCITY_SLOW) {
            // Slow: 0.2% of range (minimum 1 day)
            return Math.max(1, Math.round(baseStep * 0.2f));
        } else {
            // Very slow: day by day
            return 1;
        }
    }

    /**
     * Add a velocity sample for rate-dependent scaling
     */
    private void addVelocitySample(float position, long time) {
        lastPositions[sampleIndex] = position;
        lastTimes[sampleIndex] = time;
        sampleIndex = (sampleIndex + 1) % VELOCITY_SAMPLES;
    }

    /**
     * Reset velocity samples (call at start of drag)
     */
    private void resetVelocitySamples() {
        for (int i = 0; i < VELOCITY_SAMPLES; i++) {
            lastPositions[i] = 0;
            lastTimes[i] = 0;
        }
        sampleIndex = 0;
    }

    /**
     * Calculate current drag velocity in px/s
     * Uses moving average of last samples
     */
    private float calculateVelocity() {
        // Need at least 2 samples
        int validSamples = 0;
        float totalVelocity = 0;

        for (int i = 0; i < VELOCITY_SAMPLES - 1; i++) {
            int current = (sampleIndex - 1 - i + VELOCITY_SAMPLES) % VELOCITY_SAMPLES;
            int prev = (current - 1 + VELOCITY_SAMPLES) % VELOCITY_SAMPLES;

            if (lastTimes[current] > 0 && lastTimes[prev] > 0) {
                long timeDiff = lastTimes[current] - lastTimes[prev];
                if (timeDiff > 0 && timeDiff < VELOCITY_TIMEOUT_MS) {
                    float posDiff = Math.abs(lastPositions[current] - lastPositions[prev]);
                    float velocity = (posDiff / timeDiff) * 1000; // Convert to px/s
                    totalVelocity += velocity;
                    validSamples++;
                }
            }
        }

        return validSamples > 0 ? totalVelocity / validSamples : 0;
    }

    /**
     * Set up the duration slider with logarithmic scaling
     */
    private void setupDurationSlider(Slider sliderDuration) {
        this.maxDuration = (int) totalDays + 1;
        this.logMax = Math.log(maxDuration);

        // Set slider range in log space
        sliderDuration.setValueFrom((float) LOG_MIN);
        sliderDuration.setValueTo((float) logMax);

        // CRITICAL: Set stepSize to 0 for logarithmic scale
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

        // Duration slider listener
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
                            Slider historySlider = getDialog().findViewById(R.id.slider_history);
                            float newHistoryValue = daysBetween(intToLocalDate(minDate), intToLocalDate(currentEndDate));
                            historySlider.setValue(newHistoryValue);

                            TextView tvHistoryLabel = getDialog().findViewById(R.id.tv_history_label);
                            updateHistoryLabel(tvHistoryLabel, currentEndDate);

                            AppLogger.d(TAG, "Adjusted end date to " + currentEndDate +
                                    " (" + newEndDate.format(DATE_FORMATTER) + ") due to duration");
                        }
                    }

                    TextView tvRange = getDialog().findViewById(R.id.tv_date_range);
                    TextView tvDurationLabel = getDialog().findViewById(R.id.tv_duration_label);
                    updateRangeText(tvRange, currentEndDate, currentDuration);
                    updateDurationLabel(tvDurationLabel, currentDuration);
                }
            }
        });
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