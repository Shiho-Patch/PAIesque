package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;

import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

public class CalendarGridHelper {

    private final Context context;
    private final Set<LocalDate> datesWithData;
    private final OnDateSelectedListener listener;
    private YearMonth currentMonth;

    private static final DateTimeFormatter MONTH_YEAR_FORMATTER =
            DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault());

    public interface OnDateSelectedListener {
        void onDateSelected(LocalDate date);
    }

    public CalendarGridHelper(Context context, Set<LocalDate> datesWithData, OnDateSelectedListener listener) {
        this.context = context;
        this.datesWithData = datesWithData;
        this.listener = listener;
        this.currentMonth = YearMonth.now();
    }

    public void setMonth(YearMonth month) {
        this.currentMonth = month;
    }

    public void previousMonth() {
        currentMonth = currentMonth.minusMonths(1);
    }

    public void nextMonth() {
        currentMonth = currentMonth.plusMonths(1);
    }

    public String getCurrentMonthYear() {
        return currentMonth.format(MONTH_YEAR_FORMATTER);
    }

    public View getCalendarGrid(LocalDate selectedDate) {
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] dayNames = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        for (String day : dayNames) {
            TextView tv = new TextView(context);
            tv.setText(day);
            tv.setGravity(Gravity.CENTER);
            tv.setTextSize(12);
            tv.setTextColor(ContextCompat.getColor(context, R.color.text_hint));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tv.setLayoutParams(params);
            headerRow.addView(tv);
        }
        grid.addView(headerRow);

        LocalDate firstOfMonth = currentMonth.atDay(1);
        int firstDayOfWeek = firstOfMonth.getDayOfWeek().getValue();
        int offset = firstDayOfWeek - 1;

        int daysInMonth = currentMonth.lengthOfMonth();
        int totalCells = offset + daysInMonth;
        int rows = (int) Math.ceil(totalCells / 7.0);

        LocalDate today = LocalDate.now();
        int cellIndex = 0;

        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(context);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            for (int c = 0; c < 7; c++) {
                cellIndex++;
                if (cellIndex <= offset || cellIndex > offset + daysInMonth) {
                    View empty = new View(context);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dpToPx(44), 1f);
                    empty.setLayoutParams(params);
                    row.addView(empty);
                } else {
                    int day = cellIndex - offset;
                    LocalDate date = currentMonth.atDay(day);
                    boolean isFuture = date.isAfter(today);

                    LinearLayout cellLayout = new LinearLayout(context);
                    cellLayout.setOrientation(LinearLayout.VERTICAL);
                    cellLayout.setGravity(Gravity.CENTER);
                    cellLayout.setClickable(!isFuture);
                    cellLayout.setFocusable(!isFuture);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    cellLayout.setLayoutParams(params);

                    TextView dayView = new TextView(context);
                    dayView.setText(String.valueOf(day));
                    dayView.setGravity(Gravity.CENTER);
                    dayView.setTextSize(16);
                    int textColor;
                    if (isFuture) {
                        textColor = Color.argb(102, 255, 255, 255);
                    } else {
                        textColor = ContextCompat.getColor(context, R.color.text_primary);
                    }
                    dayView.setTextColor(textColor);
                    cellLayout.addView(dayView);

                    if (datesWithData != null && datesWithData.contains(date)) {
                        View dot = new View(context);
                        dot.setBackgroundResource(R.drawable.date_dot);
                        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dpToPx(8), dpToPx(8));
                        dotParams.gravity = Gravity.CENTER;
                        dot.setLayoutParams(dotParams);
                        if (isFuture) dot.setAlpha(0.4f);
                        cellLayout.addView(dot);
                    } else {
                        View spacer = new View(context);
                        LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(dpToPx(8), dpToPx(8));
                        spacer.setLayoutParams(spacerParams);
                        cellLayout.addView(spacer);
                    }

                    if (date.equals(selectedDate)) {
                        cellLayout.setBackgroundColor(ContextCompat.getColor(context, R.color.primaryColor));
                        dayView.setTextColor(Color.WHITE);
                    } else if (!isFuture) {
                        TypedValue bg = new TypedValue();
                        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, bg, true);
                        cellLayout.setBackgroundResource(bg.resourceId);
                    }

                    if (!isFuture) {
                        LocalDate finalDate = date;
                        cellLayout.setOnClickListener(v -> {
                            if (listener != null) listener.onDateSelected(finalDate);
                        });
                    }

                    row.addView(cellLayout);
                }
            }
            grid.addView(row);
        }
        return grid;
    }

    private int dpToPx(int dp) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }
}