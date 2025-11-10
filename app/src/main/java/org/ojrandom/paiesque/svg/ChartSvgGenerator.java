package org.ojrandom.paiesque.svg;

import android.util.Log;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ChartSvgGenerator {
    private static final String TAG = "ChartSvgGenerator";

    // Use fixed dimensions - SAME FOR BOTH CHART TYPES
    private static final int CHART_WIDTH = 800;
    private static final int CHART_HEIGHT = 400;
    private static final int PADDING = 70;
    private static final int BAR_SPACING = 3;
    private static final int LABEL_FONT_SIZE_DEFAULT = 36;
    private static final int MIN_BAR_WIDTH = 2;

    // Colors - COMMON
    private static final String BACKGROUND_COLOR = "#000000";
    private static final String AXIS_COLOR = "#444444";
    private static final String TEXT_COLOR = "#CCCCCC";
    private static final String GRID_LINE_COLOR = "#333333";

    // PAI Colors
    private static final String NO_PAI_COLOR = "#666666";
    private static final String LOW_PAI_COLOR = "#FF5252";
    private static final String MEDIUM_PAI_COLOR = "#FFA726";
    private static final String HIGH_PAI_COLOR = "#4CAF50";
    private static final String TARGET_LINE_COLOR = "#FF1744";

    // RHR Colors - Updated to match color guide exactly (Solution 1)
    private static final String ATHLETE_RHR_COLOR = "#4FC3F7";      // <50: Blue (Athlete)
    private static final String EXCELLENT_RHR_COLOR = "#4DB6AC";    // 50-59: Teal (Excellent)
    private static final String IDEAL_RHR_COLOR = "#4CAF50";        // 60-69: Green (Ideal)
    private static final String AVERAGE_RHR_COLOR = "#FFC107";      // 70-79: Yellow (Average)
    private static final String ELEVATED_RHR_COLOR = "#FF9800";     // 80-89: Orange (Elevated)
    private static final String HIGH_RISK_RHR_COLOR = "#FF5252";    // ≥90: Red (High Risk)

    // RHR zones - Updated naming to match categories
    private static final int ATHLETE_MAX = 50;       // <50
    private static final int EXCELLENT_MAX = 60;     // 50-59
    private static final int IDEAL_MAX = 70;         // 60-69
    private static final int AVERAGE_MAX = 80;       // 70-79
    private static final int ELEVATED_MAX = 90;      // 80-89
// ≥90: HIGH_RISK_RHR_COLOR

    public enum ChartType {
        PAI,
        RESTING_HEART_RATE
    }

    // Public API - maintains same method signatures for easy migration
    public static String generate7DayPaiSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 7, "7-Day PAI Trend", true, false, ChartType.PAI);
    }

    public static String generate30DayPaiSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 30, "30-Day PAI Trend", false, false, ChartType.PAI);
    }

    public static String generateAllTimePaiSvg(List<Map<String, String>> data) {
        if (data == null || data.isEmpty()) {
            return generateSvgChart(Collections.emptyList(), -1, "All-Time PAI Trend", false, true, ChartType.PAI);
        }
        List<Map<String, String>> aggregatedData = aggregateAllTimeData(data, ChartType.PAI);
        return generateSvgChart(aggregatedData, -1, "All-Time PAI Trend", false, true, ChartType.PAI);
    }

    public static String generate7DayRhrSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 7, "7-Day Resting Heart Rate", true, false, ChartType.RESTING_HEART_RATE);
    }

    public static String generate30DayRhrSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 30, "30-Day Resting Heart Rate", false, false, ChartType.RESTING_HEART_RATE);
    }

    public static String generateAllTimeRhrSvg(List<Map<String, String>> data) {
        if (data == null || data.isEmpty()) {
            return generateSvgChart(Collections.emptyList(), -1, "All-Time Resting Heart Rate", false, true, ChartType.RESTING_HEART_RATE);
        }
        List<Map<String, String>> aggregatedData = aggregateAllTimeData(data, ChartType.RESTING_HEART_RATE);
        return generateSvgChart(aggregatedData, -1, "All-Time Resting Heart Rate", false, true, ChartType.RESTING_HEART_RATE);
    }

    // Unified aggregation logic - SAME FOR BOTH CHART TYPES
    private static List<Map<String, String>> aggregateAllTimeData(List<Map<String, String>> data, ChartType chartType) {
        if (data.isEmpty()) return data;

        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        List<Map<String, String>> sortedData = new ArrayList<>(data);
        Collections.sort(sortedData, new Comparator<Map<String, String>>() {
            @Override
            public int compare(Map<String, String> o1, Map<String, String> o2) {
                try {
                    Date date1 = dateFormat.parse(o1.get("date"));
                    Date date2 = dateFormat.parse(o2.get("date"));
                    return date1.compareTo(date2);
                } catch (ParseException e) {
                    return 0;
                }
            }
        });

        String earliestDate = sortedData.get(0).get("date");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(today);
            long daysBetween = (endDate.getTime() - startDate.getTime()) / (24 * 60 * 60 * 1000);

            // UNIFIED AGGREGATION THRESHOLDS - SAME FOR BOTH
            if (daysBetween <= 90) {
                return fillGapsInAllTimeData(data, today, chartType);
            } else if (daysBetween <= 730) {
                return aggregateByWeeks(data, startDate, endDate, chartType);
            } else {
                return aggregateByMonths(data, startDate, endDate, chartType);
            }
        } catch (ParseException e) {
            return fillGapsInAllTimeData(data, today, chartType);
        }
    }

    private static List<Map<String, String>> aggregateByWeeks(List<Map<String, String>> data, Date startDate, Date endDate, ChartType chartType) {
        List<Map<String, String>> weeklyData = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat weekFormat = new SimpleDateFormat("yyyy-'W'ww", Locale.getDefault());

        // Group data by week
        Map<String, List<Integer>> weeklyValues = new HashMap<>();
        Map<String, String> weekStartDates = new HashMap<>();

        for (Map<String, String> entry : data) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                String weekKey = weekFormat.format(entryDate);

                if (chartType == ChartType.PAI) {
                    int paiValue = Integer.parseInt(entry.get("pai_7_day"));
                    weeklyValues.computeIfAbsent(weekKey, k -> new ArrayList<>()).add(paiValue);
                } else {
                    String valueStr = entry.get("resting_heart_rate");
                    int value = Integer.parseInt(valueStr);
                    if (value > 0) {
                        weeklyValues.computeIfAbsent(weekKey, k -> new ArrayList<>()).add(value);
                    }
                }

                // Store the earliest date in the week as representative date
                if (!weekStartDates.containsKey(weekKey)) {
                    weekStartDates.put(weekKey, entry.get("date"));
                } else {
                    String currentStart = weekStartDates.get(weekKey);
                    Date currentStartDate = dateFormat.parse(currentStart);
                    if (entryDate.before(currentStartDate)) {
                        weekStartDates.put(weekKey, entry.get("date"));
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error processing entry for weekly aggregation: " + e.getMessage());
            }
        }

        // Generate weekly aggregates using calendar weeks
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(startDate);
        calendar.set(Calendar.DAY_OF_WEEK, calendar.getFirstDayOfWeek());

        Calendar endCal = Calendar.getInstance();
        endCal.setTime(endDate);

        while (!calendar.after(endCal)) {
            String weekKey = weekFormat.format(calendar.getTime());
            Map<String, String> weekEntry = new HashMap<>();
            String weekStartDate = weekStartDates.get(weekKey);
            if (weekStartDate != null) {
                weekEntry.put("date", weekStartDate);
            } else {
                weekEntry.put("date", dateFormat.format(calendar.getTime()));
            }

            List<Integer> weekValues = weeklyValues.get(weekKey);
            if (weekValues != null && !weekValues.isEmpty()) {
                if (chartType == ChartType.PAI) {
                    int avgValue = (int) weekValues.stream().mapToInt(Integer::intValue).average().orElse(0);
                    weekEntry.put("pai_7_day", String.valueOf(avgValue));
                    weekEntry.put("pai_day", "0"); // Not used in aggregated view
                } else {
                    // For RHR, use minimum value (best RHR of the week)
                    int minValue = weekValues.stream().mapToInt(Integer::intValue).min().orElse(0);
                    weekEntry.put("resting_heart_rate", String.valueOf(minValue));
                }
                weekEntry.put("aggregated", "week");
                weekEntry.put("data_points", String.valueOf(weekValues.size()));
            } else {
                if (chartType == ChartType.PAI) {
                    weekEntry.put("pai_7_day", "0");
                    weekEntry.put("pai_day", "0");
                } else {
                    weekEntry.put("resting_heart_rate", "0");
                }
                weekEntry.put("aggregated", "week");
            }

            weeklyData.add(weekEntry);
            calendar.add(Calendar.WEEK_OF_YEAR, 1);
        }

        return weeklyData;
    }

    private static List<Map<String, String>> aggregateByMonths(List<Map<String, String>> data, Date startDate, Date endDate, ChartType chartType) {
        List<Map<String, String>> monthlyData = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat monthFormat = new SimpleDateFormat("yyyy-MM", Locale.getDefault());

        // Group data by month
        Map<String, List<Integer>> monthlyValues = new HashMap<>();
        Map<String, String> monthStartDates = new HashMap<>();

        for (Map<String, String> entry : data) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                String monthKey = monthFormat.format(entryDate);

                if (chartType == ChartType.PAI) {
                    int paiValue = Integer.parseInt(entry.get("pai_7_day"));
                    monthlyValues.computeIfAbsent(monthKey, k -> new ArrayList<>()).add(paiValue);
                } else {
                    String valueStr = entry.get("resting_heart_rate");
                    int value = Integer.parseInt(valueStr);
                    if (value > 0) {
                        monthlyValues.computeIfAbsent(monthKey, k -> new ArrayList<>()).add(value);
                    }
                }

                // Store the earliest date in the month as representative date
                if (!monthStartDates.containsKey(monthKey)) {
                    monthStartDates.put(monthKey, entry.get("date"));
                } else {
                    String currentStart = monthStartDates.get(monthKey);
                    Date currentStartDate = dateFormat.parse(currentStart);
                    if (entryDate.before(currentStartDate)) {
                        monthStartDates.put(monthKey, entry.get("date"));
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Error processing entry for monthly aggregation: " + e.getMessage());
            }
        }

        // Generate monthly aggregates
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(startDate);
        calendar.set(Calendar.DAY_OF_MONTH, 1);

        Calendar endCal = Calendar.getInstance();
        endCal.setTime(endDate);

        while (!calendar.after(endCal)) {
            String monthKey = monthFormat.format(calendar.getTime());
            Map<String, String> monthEntry = new HashMap<>();
            String monthStartDate = monthStartDates.get(monthKey);
            if (monthStartDate != null) {
                monthEntry.put("date", monthStartDate);
            } else {
                monthEntry.put("date", dateFormat.format(calendar.getTime()));
            }

            List<Integer> monthValues = monthlyValues.get(monthKey);
            if (monthValues != null && !monthValues.isEmpty()) {
                if (chartType == ChartType.PAI) {
                    int avgValue = (int) monthValues.stream().mapToInt(Integer::intValue).average().orElse(0);
                    monthEntry.put("pai_7_day", String.valueOf(avgValue));
                    monthEntry.put("pai_day", "0");
                } else {
                    // For RHR, use minimum value (best RHR of the month)
                    int minValue = monthValues.stream().mapToInt(Integer::intValue).min().orElse(0);
                    monthEntry.put("resting_heart_rate", String.valueOf(minValue));
                }
                monthEntry.put("aggregated", "month");
                monthEntry.put("data_points", String.valueOf(monthValues.size()));
            } else {
                if (chartType == ChartType.PAI) {
                    monthEntry.put("pai_7_day", "0");
                    monthEntry.put("pai_day", "0");
                } else {
                    monthEntry.put("resting_heart_rate", "0");
                }
                monthEntry.put("aggregated", "month");
            }

            monthlyData.add(monthEntry);
            calendar.add(Calendar.MONTH, 1);
        }

        return monthlyData;
    }

    // Unified gap filling - SAME LOGIC, DIFFERENT VALUE HANDLING
    private static List<Map<String, String>> fillGapsInAllTimeData(List<Map<String, String>> data, String today, ChartType chartType) {
        List<Map<String, String>> result = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());

        if (data.isEmpty()) {
            result.add(createEmptyEntry(today, chartType));
            return result;
        }

        // Create lookup map
        Map<String, Map<String, String>> dataMap = new HashMap<>();
        for (Map<String, String> entry : data) {
            dataMap.put(entry.get("date"), entry);
        }

        // Find date range
        String earliestDate = data.get(0).get("date");
        for (Map<String, String> entry : data) {
            if (entry.get("date").compareTo(earliestDate) < 0) {
                earliestDate = entry.get("date");
            }
        }

        // Generate ALL days from earliest to today - SAME DATE RANGE FOR BOTH
        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(today);

            long startTime = startDate.getTime();
            long endTime = endDate.getTime();
            long dayInMillis = 24 * 60 * 60 * 1000L;

            for (long time = startTime; time <= endTime; time += dayInMillis) {
                String currentDateStr = dateFormat.format(new Date(time));

                if (dataMap.containsKey(currentDateStr)) {
                    result.add(dataMap.get(currentDateStr));
                } else {
                    result.add(createEmptyEntry(currentDateStr, chartType));
                }
            }

        } catch (ParseException e) {
            // Fallback
            result = new ArrayList<>(data);
            if (!dataMap.containsKey(today)) {
                result.add(createEmptyEntry(today, chartType));
            }
        }

        return result;
    }

    private static Map<String, String> createEmptyEntry(String date, ChartType chartType) {
        Map<String, String> entry = new HashMap<>();
        entry.put("date", date);

        if (chartType == ChartType.PAI) {
            entry.put("pai_7_day", "0");
            entry.put("pai_day", "0");
        } else {
            entry.put("resting_heart_rate", "0");
        }

        return entry;
    }

    // Core SVG generation - UNIFIED
    private static String generateSvgChart(List<Map<String, String>> data, int maxDays, String title,
                                           boolean is7DayChart, boolean isAllTimeChart, ChartType chartType) {
        if (data == null) data = new ArrayList<>();

        List<Map<String, String>> chartData = getDataForTimeWindow(data, maxDays, isAllTimeChart, chartType);

        if (chartData.isEmpty()) {
            return generateEmptyChart(title, chartType);
        }

        // Calculate values based on chart type
        int maxValue, minValue = 0;
        if (chartType == ChartType.PAI) {
            maxValue = calculateMaxValuePai(chartData);
        } else {
            maxValue = calculateMaxValueRhr(chartData);
            minValue = calculateMinValueRhr(chartData);
        }

        int chartAreaHeight = CHART_HEIGHT - 2 * PADDING - 30;
        int chartAreaWidth = CHART_WIDTH - 2 * PADDING;

        StringBuilder svgBuilder = new StringBuilder();

        // SVG header - SAME FOR BOTH
        svgBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<svg xmlns=\"http://www.w3.org/2000/svg\" ")
                .append("width=\"").append(CHART_WIDTH).append("\" ")
                .append("height=\"").append(CHART_HEIGHT).append("\">");

        // Background
        svgBuilder.append("<rect x=\"0\" y=\"0\" width=\"").append(CHART_WIDTH)
                .append("\" height=\"").append(CHART_HEIGHT)
                .append("\" fill=\"").append(BACKGROUND_COLOR).append("\"/>");

        // Draw chart elements based on type
        if (chartType == ChartType.PAI) {
            drawAxes(svgBuilder, chartAreaWidth, chartAreaHeight, maxValue);
            drawBars(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, maxValue, 0, is7DayChart, isAllTimeChart, chartType);
            drawGridLines(svgBuilder, chartAreaWidth, chartAreaHeight, maxValue);
            drawTargetLine(svgBuilder, chartAreaWidth, chartAreaHeight, maxValue);
        } else {
            drawAxes(svgBuilder, chartAreaWidth, chartAreaHeight, minValue, maxValue);
            drawBars(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, minValue, maxValue, is7DayChart, isAllTimeChart, chartType);
            drawGridLines(svgBuilder, chartAreaWidth, chartAreaHeight, minValue, maxValue);
        }

        // Labels - SAME FOR BOTH
        if (is7DayChart) {
            draw7DayDataLabels(svgBuilder, chartData, chartAreaWidth, chartAreaHeight);
        } else {
            drawDateLabels(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, is7DayChart, isAllTimeChart);
        }

        svgBuilder.append("</svg>");
        return svgBuilder.toString();
    }

    private static List<Map<String, String>> getDataForTimeWindow(List<Map<String, String>> data, int maxDays, boolean isAllTimeChart, ChartType chartType) {
        List<Map<String, String>> result = new ArrayList<>();
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        if (isAllTimeChart) {
            // For all-time charts, we've already aggregated the data
            if (data.isEmpty()) {
                result.add(createEmptyEntry(today, chartType));
            } else {
                result = new ArrayList<>(data);

                // Check if today exists in the data
                boolean hasToday = false;
                for (Map<String, String> entry : result) {
                    if (today.equals(entry.get("date"))) {
                        hasToday = true;
                        break;
                    }
                }

                if (!hasToday) {
                    result.add(createEmptyEntry(today, chartType));
                }
            }
        } else {
            // For time-limited charts (7-day, 30-day), generate complete date range
            result = generateCompleteDateRange(maxDays, data, chartType);
        }

        return result;
    }

    private static List<Map<String, String>> generateCompleteDateRange(int maxDays, List<Map<String, String>> existingData, ChartType chartType) {
        List<Map<String, String>> result = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());

        // Create a map for quick lookup of existing data
        Map<String, Map<String, String>> dataMap = new HashMap<>();
        for (Map<String, String> entry : existingData) {
            dataMap.put(entry.get("date"), entry);
        }

        // Generate dates from oldest to newest (today on the right)
        for (int i = maxDays - 1; i >= 0; i--) {
            Date date = new Date(System.currentTimeMillis() - (i * 24 * 60 * 60 * 1000L));
            String dateStr = dateFormat.format(date);

            if (dataMap.containsKey(dateStr)) {
                result.add(dataMap.get(dateStr));
            } else {
                result.add(createEmptyEntry(dateStr, chartType));
            }
        }

        return result;
    }

    // UNIFIED bar drawing with consistent positioning
    private static void drawBars(StringBuilder svgBuilder, List<Map<String, String>> data,
                                 int width, int height, int value1, int value2,
                                 boolean is7DayChart, boolean isAllTimeChart, ChartType chartType) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;
        int totalBars = data.size();

        // UNIFIED bar width calculation - SAME FOR BOTH
        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = MIN_BAR_WIDTH;
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        // UNIFIED positioning calculation - SAME FOR BOTH
        int totalBarsWidth = totalBars * barWidth + (totalBars - 1) * actualBarSpacing;
        int startOffset = (width - totalBarsWidth) / 2;

        int fontSize = calculateFontSize(barWidth);

        for (int i = 0; i < totalBars; i++) {
            Map<String, String> entry = data.get(i);

            try {
                int value, barHeight, barX, barY;
                String barColor;

                if (chartType == ChartType.PAI) {
                    value = Integer.parseInt(entry.get("pai_7_day"));
                    int maxValue = value1;
                    barHeight = (int) ((double) value / maxValue * height);
                    barColor = getPaiBarColor(value);
                } else {
                    value = Integer.parseInt(entry.get("resting_heart_rate"));
                    int minValue = value1;
                    int maxValue = value2;
                    barHeight = (int) (((double) (value - minValue) / (maxValue - minValue)) * height);
                    barColor = getRhrBarColor(value);
                }

                barX = x + startOffset + i * (barWidth + actualBarSpacing);
                barY = y - barHeight;

                if (value > 0 || chartType == ChartType.PAI) { // PAI shows 0 bars, RHR only shows > 0
                    svgBuilder.append("<rect x=\"").append(barX).append("\" y=\"").append(barY)
                            .append("\" width=\"").append(barWidth).append("\" height=\"").append(barHeight)
                            .append("\" fill=\"").append(barColor).append("\"")
                            .append(chartType == ChartType.PAI ? " rx=\"3\"" : "").append("/>");

                    // Show value on top of bar for 7-day charts when there's enough space
                    if (is7DayChart && barHeight > 1 && barWidth > 20) {
                        int textY = barY - 5; // Position text slightly above the bar
                        if (chartType == ChartType.PAI) {
                            value = replacePAIvalue(entry);
                        }
                        String displayValue = String.valueOf(value);

                        svgBuilder.append("<text x=\"").append(barX + barWidth / 2).append("\" y=\"").append(textY)
                                .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                                .append("\" font-size=\"").append(fontSize).append("\" font-weight=\"bold\">")
                                .append(displayValue).append("</text>");
                    }
                }

            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing value: " + e.getMessage());
            }
        }
    }

    private static int replacePAIvalue(Map<String, String> entry){
        int value = Integer.parseInt(entry.get("pai_day"));
        return value;
    }

    private static int calculateFontSize(int width) {
        int fontSize = (int) (width * 0.5);
        return Math.max(fontSize, 10);
    }

    // UNIFIED label positioning - SAME FOR BOTH
    private static void drawDateLabels(StringBuilder svgBuilder, List<Map<String, String>> data,
                                       int width, int height, boolean is7DayChart, boolean isAllTimeChart) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING + LABEL_FONT_SIZE_DEFAULT;
        int totalBars = data.size();

        // SAME bar width calculation as in drawBars
        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = MIN_BAR_WIDTH;
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        // SAME positioning calculation as in drawBars
        int totalBarsWidth = totalBars * barWidth + (totalBars - 1) * actualBarSpacing;
        int startOffset = (width - totalBarsWidth) / 2;

        // SAME label interval for both chart types
        int labelInterval = isAllTimeChart ? Math.max(1, totalBars / 12) : Math.max(1, totalBars / 7);

        for (int i = 0; i < totalBars; i += labelInterval) {
            Map<String, String> entry = data.get(i);
            String dateStr = entry.get("date");
            String displayDate = formatDateForDisplay(dateStr, entry);

            // SAME positioning as bars
            int labelX = x + startOffset + i * (barWidth + actualBarSpacing) + barWidth / 2;

            svgBuilder.append("<text x=\"").append(labelX).append("\" y=\"").append(y)
                    .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                    .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT * 0.7).append("\" transform=\"rotate(45, ")
                    .append(labelX).append(", ").append(y).append(")\">")
                    .append(displayDate).append("</text>");
        }
    }

    private static void draw7DayDataLabels(StringBuilder svgBuilder, List<Map<String, String>> data,
                                           int width, int height) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING + LABEL_FONT_SIZE_DEFAULT;
        int totalBars = data.size();
        int barWidth = (width - ((totalBars - 1) * BAR_SPACING)) / totalBars;

        for (int i = 0; i < totalBars; i++) {
            Map<String, String> entry = data.get(i);
            String dateStr = entry.get("date");
            String dayAbbreviation = getDayAbbreviationFromDate(dateStr);

            int labelX = x + i * (barWidth + BAR_SPACING) + barWidth / 2;

            svgBuilder.append("<text x=\"").append(labelX).append("\" y=\"").append(y)
                    .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                    .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT).append("\">")
                    .append(dayAbbreviation).append("</text>");
        }
    }

    private static String getDayAbbreviationFromDate(String dateStr) {
        try {
            SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            SimpleDateFormat outputFormat = new SimpleDateFormat("E", Locale.getDefault());
            Date date = inputFormat.parse(dateStr);
            return outputFormat.format(date).substring(0, 2);
        } catch (Exception e) {
            return "??";
        }
    }

    private static String formatDateForDisplay(String dateStr, Map<String, String> entry) {
        try {
            SimpleDateFormat inputFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            Date date = inputFormat.parse(dateStr);

            String aggregationLevel = entry.get("aggregated");

            if (aggregationLevel == null) {
                // Daily data - show day and month
                SimpleDateFormat outputFormat = new SimpleDateFormat("dd MM", Locale.getDefault());
                return outputFormat.format(date);
            } else if ("week".equals(aggregationLevel)) {
                // Weekly data - show start date of the week in dd.mm.yyyy format
                SimpleDateFormat outputFormat = new SimpleDateFormat("dd MM", Locale.getDefault());
                return outputFormat.format(date);
            } else if ("month".equals(aggregationLevel)) {
                // Monthly data - show first day of month in dd.mm.yyyy format
                SimpleDateFormat outputFormat = new SimpleDateFormat("dd MM", Locale.getDefault());
                return outputFormat.format(date);
            } else {
                // Fallback
                SimpleDateFormat outputFormat = new SimpleDateFormat("dd MM", Locale.getDefault());
                return outputFormat.format(date);
            }
        } catch (Exception e) {
            return dateStr.length() > 7 ? dateStr.substring(5) : dateStr;
        }
    }

    private static void drawAxes(StringBuilder svgBuilder, int width, int height, int maxValue) {
        drawAxes(svgBuilder, width, height, 0, maxValue);
    }

    private static void drawAxes(StringBuilder svgBuilder, int width, int height, int minValue, int maxValue) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;

        // X-axis and Y-axis lines
        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(y)
                .append("\" x2=\"").append(x + width).append("\" y2=\"").append(y)
                .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\"/>");

        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(y)
                .append("\" x2=\"").append(x).append("\" y2=\"").append(y - height)
                .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\"/>");

        int step = calculateOptimalStep(height, maxValue - minValue);

        // Y-axis labels
        for (int value = minValue; value <= maxValue; value += step) {
            int labelY = y - (int) (((double) (value - minValue) / (maxValue - minValue)) * height);

            if (labelY >= (y - height) && labelY <= y) {
                svgBuilder.append("<text x=\"").append(x - 8).append("\" y=\"").append(labelY + 4)
                        .append("\" text-anchor=\"end\" fill=\"").append(TEXT_COLOR)
                        .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT).append("\">").append(value).append("</text>");
            }
        }
    }

    private static void drawGridLines(StringBuilder svgBuilder, int width, int height, int maxValue) {
        drawGridLines(svgBuilder, width, height, 0, maxValue);
    }

    private static void drawGridLines(StringBuilder svgBuilder, int width, int height, int minValue, int maxValue) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;

        int step = calculateOptimalStep(height, maxValue - minValue);

        // Horizontal grid lines at the same positions as Y-axis labels
        for (int value = minValue + step; value <= maxValue; value += step) {
            int gridY = y - (int) (((double) (value - minValue) / (maxValue - minValue)) * height);

            if (gridY >= (y - height) && gridY <= y) {
                svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(gridY)
                        .append("\" x2=\"").append(x + width).append("\" y2=\"").append(gridY)
                        .append("\" stroke=\"").append(GRID_LINE_COLOR).append("\" stroke-width=\"1\" stroke-dasharray=\"2,2\" opacity=\"0.6\"/>");
            }
        }
    }

    private static void drawTargetLine(StringBuilder svgBuilder, int width, int height, int maxValue) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;
        int targetY = y - (int) ((100.0 / maxValue) * height);

        // Target line at value 100 for PAI
        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(targetY)
                .append("\" x2=\"").append(x + width).append("\" y2=\"").append(targetY)
                .append("\" stroke=\"").append(TARGET_LINE_COLOR).append("\" stroke-width=\"4\" opacity=\"0.9\"/>");
    }

    private static int calculateOptimalStep(int height, int range) {
        if (range == 0) return 10;

        int maxLabels = Math.max(3, height / 40);
        int rawStep = (int) Math.ceil((double) range / maxLabels);

        // Round to the nearest "clean" multiple
        int step;
        if (rawStep <= 7) {
            step = 5;
        } else if (rawStep <= 15) {
            step = 10;
        } else if (rawStep <= 30) {
            step = 20;
        } else if (rawStep <= 75) {
            step = 50;
        } else {
            step = 100;
        }

        // Ensure we have at least 3 labels
        if (range / step < 3) {
            step = Math.max(5, (int) Math.ceil(range / 3.0));
            if (step <= 7) step = 5;
            else if (step <= 15) step = 10;
            else if (step <= 30) step = 20;
            else if (step <= 75) step = 50;
            else step = 100;
        }

        return step;
    }

    private static int calculateMaxValuePai(List<Map<String, String>> data) {
        int max = 100;
        for (Map<String, String> entry : data) {
            try {
                int value = Integer.parseInt(entry.get("pai_7_day"));
                if (value > max) max = value;
            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing PAI value: " + e.getMessage());
            }
        }
        return Math.max(max + 20, 120);
    }

    private static int calculateMaxValueRhr(List<Map<String, String>> data) {
        int max = 60;
        for (Map<String, String> entry : data) {
            try {
                int value = Integer.parseInt(entry.get("resting_heart_rate"));
                if (value > 0 && value > max) max = value;
            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing RHR value: " + e.getMessage());
            }
        }
        return Math.max(max + 5, 65);
    }

    private static int calculateMinValueRhr(List<Map<String, String>> data) {
        int min = 100;
        boolean hasValidData = false;

        for (Map<String, String> entry : data) {
            try {
                int value = Integer.parseInt(entry.get("resting_heart_rate"));
                if (value > 0) {
                    if (value < min) min = value;
                    hasValidData = true;
                }
            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing RHR value: " + e.getMessage());
            }
        }

        if (!hasValidData) {
            return 40;
        }

        return Math.max(min - 5, 35);
    }

    // Color getters
    private static String getPaiBarColor(int paiValue) {
        if (paiValue == 0) return NO_PAI_COLOR;
        else if (paiValue < 50) return LOW_PAI_COLOR;
        else if (paiValue < 100) return MEDIUM_PAI_COLOR;
        else return HIGH_PAI_COLOR;
    }

    private static String getRhrBarColor(int restingHeartRate) {
        if (restingHeartRate <= ATHLETE_MAX) return ATHLETE_RHR_COLOR;
        else if (restingHeartRate <= EXCELLENT_MAX) return EXCELLENT_RHR_COLOR;
        else if (restingHeartRate <= IDEAL_MAX) return IDEAL_RHR_COLOR;
        else if (restingHeartRate <= AVERAGE_MAX) return AVERAGE_RHR_COLOR;
        else if (restingHeartRate <= ELEVATED_MAX) return ELEVATED_RHR_COLOR;
        else return HIGH_RISK_RHR_COLOR;
    }

    private static String generateEmptyChart(String title, ChartType chartType) {
        String message = chartType == ChartType.PAI ? "No PAI data available" : "No resting heart rate data available";

        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + CHART_WIDTH +
                "\" height=\"" + CHART_HEIGHT + "\">" +
                "<rect x=\"0\" y=\"0\" width=\"" + CHART_WIDTH + "\" height=\"" + CHART_HEIGHT +
                "\" fill=\"" + BACKGROUND_COLOR + "\"/>" +
                "<text x=\"" + (CHART_WIDTH / 2) + "\" y=\"" + (CHART_HEIGHT / 2) +
                "\" text-anchor=\"middle\" fill=\"" + TEXT_COLOR +
                "\" font-size=\"14\">" + message + "</text>" +
                "</svg>";
    }

    private static String escapeXml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    // Keep existing public methods for backward compatibility
    public static List<Map<String, String>> getAggregatedAllTimeData(List<Map<String, String>> data, ChartType chartType) {
        if (data == null || data.isEmpty()) {
            return Collections.emptyList();
        }
        return aggregateAllTimeData(data, chartType);
    }
}