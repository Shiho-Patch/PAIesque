package org.ojrandom.paiesque.analysis;

import android.app.Dialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;

import org.ojrandom.paiesque.R;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

public class RangeCalendarDialog extends DialogFragment {

    private static final String ARG_START_DATE = "start_date";
    private static final String ARG_END_DATE = "end_date";
    private static final String ARG_DATES_WITH_DATA = "dates_with_data";

    private LocalDate startDate;
    private LocalDate endDate;
    private Set<LocalDate> datesWithData;

    private DateRangeListener listener;

    private CalendarGridHelper startGridHelper;
    private CalendarGridHelper endGridHelper;
    private LinearLayout startGridContainer;
    private LinearLayout endGridContainer;
    private TextView tvStartMonthYear;
    private TextView tvEndMonthYear;
    private Button btnClear;
    private Button btnApply;

    public interface DateRangeListener {
        void onDateRangeSelected(LocalDate start, LocalDate end);
    }

    public static RangeCalendarDialog newInstance(LocalDate start, LocalDate end, Set<LocalDate> datesWithData) {
        RangeCalendarDialog dialog = new RangeCalendarDialog();
        Bundle args = new Bundle();
        args.putString(ARG_START_DATE, start != null ? start.toString() : null);
        args.putString(ARG_END_DATE, end != null ? end.toString() : null);
        if (datesWithData != null) {
            String[] array = datesWithData.stream().map(LocalDate::toString).toArray(String[]::new);
            args.putStringArray(ARG_DATES_WITH_DATA, array);
        }
        dialog.setArguments(args);
        return dialog;
    }

    public void setDateRangeListener(DateRangeListener listener) {
        this.listener = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Bundle args = getArguments();
        if (args != null) {
            String startStr = args.getString(ARG_START_DATE);
            startDate = startStr != null ? LocalDate.parse(startStr) : null;
            String endStr = args.getString(ARG_END_DATE);
            endDate = endStr != null ? LocalDate.parse(endStr) : null;
            String[] dateArray = args.getStringArray(ARG_DATES_WITH_DATA);
            if (dateArray != null) {
                datesWithData = new java.util.HashSet<>();
                for (String d : dateArray) datesWithData.add(LocalDate.parse(d));
            }
        }
        if (startDate == null) startDate = LocalDate.now();
        if (endDate == null) endDate = startDate;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        View view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_range_calendar, null);
        startGridContainer = view.findViewById(R.id.start_grid_container);
        endGridContainer = view.findViewById(R.id.end_grid_container);
        tvStartMonthYear = view.findViewById(R.id.tv_start_month_year);
        tvEndMonthYear = view.findViewById(R.id.tv_end_month_year);
        Button btnPrevStart = view.findViewById(R.id.btn_prev_start);
        Button btnNextStart = view.findViewById(R.id.btn_next_start);
        Button btnPrevEnd = view.findViewById(R.id.btn_prev_end);
        Button btnNextEnd = view.findViewById(R.id.btn_next_end);
        btnClear = view.findViewById(R.id.btn_clear);
        btnApply = view.findViewById(R.id.btn_apply);

        startGridHelper = new CalendarGridHelper(requireContext(), datesWithData, date -> {
            startDate = date;
            updateStartCalendarDisplay();
        });
        endGridHelper = new CalendarGridHelper(requireContext(), datesWithData, date -> {
            endDate = date;
            updateEndCalendarDisplay();
        });

        updateStartCalendarDisplay();
        updateEndCalendarDisplay();

        btnPrevStart.setOnClickListener(v -> {
            startGridHelper.previousMonth();
            updateStartCalendarDisplay();
        });
        btnNextStart.setOnClickListener(v -> {
            startGridHelper.nextMonth();
            updateStartCalendarDisplay();
        });
        btnPrevEnd.setOnClickListener(v -> {
            endGridHelper.previousMonth();
            updateEndCalendarDisplay();
        });
        btnNextEnd.setOnClickListener(v -> {
            endGridHelper.nextMonth();
            updateEndCalendarDisplay();
        });

        btnClear.setOnClickListener(v -> {
            if (datesWithData != null && !datesWithData.isEmpty()) {
                LocalDate latest = datesWithData.stream().max(LocalDate::compareTo).orElse(LocalDate.now());
                startDate = latest;
                endDate = latest;
            } else {
                startDate = LocalDate.now();
                endDate = LocalDate.now();
            }
            updateStartCalendarDisplay();
            updateEndCalendarDisplay();
        });

        btnApply.setOnClickListener(v -> {
            if (listener != null) {
                listener.onDateRangeSelected(startDate, endDate);
            }
            dismiss();
        });

        return new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle("Select date range")
                .setView(view)
                .create();
    }

    private void updateStartCalendarDisplay() {
        tvStartMonthYear.setText(startGridHelper.getCurrentMonthYear());
        startGridContainer.removeAllViews();
        startGridContainer.addView(startGridHelper.getCalendarGrid(startDate));
    }

    private void updateEndCalendarDisplay() {
        tvEndMonthYear.setText(endGridHelper.getCurrentMonthYear());
        endGridContainer.removeAllViews();
        endGridContainer.addView(endGridHelper.getCalendarGrid(endDate));
    }
}