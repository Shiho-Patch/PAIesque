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

public class RestingHeartRateChartSvgGenerator {
    private static final String TAG = "RestingHeartRateChartSvgGenerator";

    // Use fixed dimensions
    private static final int CHART_WIDTH = 800;
    private static final int CHART_HEIGHT = 400;
    private static final int PADDING = 70;
    private static final int BAR_SPACING = 3;
    private static final int LABEL_FONT_SIZE_DEFAULT = 36;
    private static final int MIN_BAR_WIDTH = 2; // Minimum bar width for all-time charts

    // Colors
    private static final String BACKGROUND_COLOR = "#000000";
    private static final String AXIS_COLOR = "#444444";
    private static final String TEXT_COLOR = "#CCCCCC";
    private static final String GRID_LINE_COLOR = "#333333";

    // Resting Heart Rate Color Scheme - Cool colors for RHR
    private static final String EXCELLENT_RHR_COLOR = "#4FC3F7";      // Light blue (excellent RHR)
    private static final String GOOD_RHR_COLOR = "#4DB6AC";           // Teal (good RHR)
    private static final String AVERAGE_RHR_COLOR = "#81C784";        // Light green (average RHR)
    private static final String BELOW_AVERAGE_RHR_COLOR = "#DCE775";  // Light lime (below average)
    private static final String HIGH_RHR_COLOR = "#FFB74D";           // Orange (high RHR)
    private static final String VERY_HIGH_RHR_COLOR = "#FF8A65";      // Coral (very high RHR)

    // Resting Heart Rate zones (typical ranges for adults)
    private static final int EXCELLENT_MAX = 50;    // Athlete level
    private static final int GOOD_MAX = 60;         // Very good
    private static final int AVERAGE_MAX = 70;      // Average healthy
    private static final int BELOW_AVERAGE_MAX = 80; // Below average
    private static final int HIGH_MAX = 90;         // High

    public static String generate7DayRhrSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 7, "7-Day Resting Heart Rate", true, false);
    }

    public static String generate30DayRhrSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 30, "30-Day Resting Heart Rate", false, false);
    }

    public static String generateAllTimeRhrSvg(List<Map<String, String>> data) {
        if (data == null || data.isEmpty()) {
            return generateSvgChart(Collections.emptyList(), -1, "All-Time Resting Heart Rate", false, true);
        }

        // Aggregate data based on time range
        List<Map<String, String>> aggregatedData = aggregateAllTimeData(data);
        return generateSvgChart(aggregatedData, -1, "All-Time Resting Heart Rate", false, true);
    }

    private static List<Map<String, String>> aggregateAllTimeData(List<Map<String, String>> data) {
        if (data.isEmpty()) return data;

        // Sort data chronologically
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

        // Calculate date range - use TODAY as end date
        String earliestDate = sortedData.get(0).get("date");
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(today);
            long daysBetween = (endDate.getTime() - startDate.getTime()) / (24 * 60 * 60 * 1000);

            Log.d(TAG, "All-time aggregation: " + daysBetween + " days from " + earliestDate + " to " + today);

            // FIX: Use correct thresholds - 106 days should use DAILY view
            if (daysBetween <= 90) {
                // ≤90 days: Daily view with gap filling
                Log.d(TAG, "Using DAILY view for all-time chart");
                return fillGapsInAllTimeData(data, today);
            } else if (daysBetween <= 730) {
                // 91-730 days (3 months to 2 years): Weekly aggregation
                Log.d(TAG, "Using WEEKLY view for all-time chart");
                return generateAllWeeksInRange(startDate, endDate, data);
            } else {
                // >730 days (more than 2 years): Monthly aggregation
                Log.d(TAG, "Using MONTHLY view for all-time chart");
                return generateAllMonthsInRange(startDate, endDate, data);
            }
        } catch (ParseException e) {
            Log.e(TAG, "Error parsing dates, using daily view as fallback");
            return fillGapsInAllTimeData(data, today);
        }
    }
    private static List<Map<String, String>> generateAllWeeksInRange(Date startDate, Date endDate, List<Map<String, String>> originalData) {
        List<Map<String, String>> result = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat weekFormat = new SimpleDateFormat("yyyy-'W'ww", Locale.getDefault());

        // Group ALL data by week
        Map<String, List<Integer>> weeklyValues = new HashMap<>();
        for (Map<String, String> entry : originalData) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                String valueStr = entry.get("resting_heart_rate");
                int value = Integer.parseInt(valueStr);

                String weekKey = weekFormat.format(entryDate);
                weeklyValues.computeIfAbsent(weekKey, k -> new ArrayList<>()).add(value);

            } catch (Exception e) {
                Log.e(TAG, "Error processing entry for weekly aggregation: " + e.getMessage());
            }
        }

        // FIX: Start from the beginning of the week that contains the first data
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(startDate);
        calendar.set(Calendar.DAY_OF_WEEK, calendar.getFirstDayOfWeek()); // Start of week

        // FIX: End at the end of the week that contains today
        Calendar endCal = Calendar.getInstance();
        endCal.setTime(endDate);
        endCal.set(Calendar.DAY_OF_WEEK, endCal.getFirstDayOfWeek());
        endCal.add(Calendar.WEEK_OF_YEAR, 1); // Include the current week

        int totalWeeks = 0;
        int weeksWithData = 0;

        Log.d(TAG, "Weekly range: " + dateFormat.format(calendar.getTime()) + " to " + dateFormat.format(endCal.getTime()));

        while (calendar.before(endCal)) {
            String weekKey = weekFormat.format(calendar.getTime());
            Map<String, String> weekEntry = new HashMap<>();
            weekEntry.put("date", dateFormat.format(calendar.getTime()));
            weekEntry.put("aggregated", "week");

            List<Integer> weekData = weeklyValues.get(weekKey);
            if (weekData != null && !weekData.isEmpty()) {
                // Find the minimum NON-ZERO value for the week
                int minValue = -1;
                for (int value : weekData) {
                    if (value > 0) {
                        if (minValue == -1 || value < minValue) {
                            minValue = value;
                        }
                    }
                }

                if (minValue != -1) {
                    weekEntry.put("resting_heart_rate", String.valueOf(minValue));
                    weekEntry.put("data_points", String.valueOf(weekData.size()));
                    weeksWithData++;
                    Log.d(TAG, "Week " + weekKey + ": min RHR = " + minValue + " from " + weekData.size() + " data points");
                } else {
                    weekEntry.put("resting_heart_rate", "0");
                    weekEntry.put("data_points", "0");
                    Log.d(TAG, "Week " + weekKey + ": no valid RHR data");
                }
            } else {
                weekEntry.put("resting_heart_rate", "0");
                weekEntry.put("data_points", "0");
                Log.d(TAG, "Week " + weekKey + ": no data at all");
            }

            result.add(weekEntry);
            calendar.add(Calendar.WEEK_OF_YEAR, 1);
            totalWeeks++;
        }

        Log.d(TAG, "Weekly all-time: " + totalWeeks + " total weeks, " + weeksWithData + " with valid RHR data");
        return result;
    }

    private static List<Map<String, String>> generateAllMonthsInRange(Date startDate, Date endDate, List<Map<String, String>> originalData) {
        List<Map<String, String>> result = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat monthFormat = new SimpleDateFormat("yyyy-MM", Locale.getDefault());

        // Group data by month
        Map<String, List<Integer>> monthlyValues = new HashMap<>();
        for (Map<String, String> entry : originalData) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                String valueStr = entry.get("resting_heart_rate");
                int value = Integer.parseInt(valueStr);

                String monthKey = monthFormat.format(entryDate);
                monthlyValues.computeIfAbsent(monthKey, k -> new ArrayList<>()).add(value);

            } catch (Exception e) {
                Log.e(TAG, "Error processing entry for monthly aggregation: " + e.getMessage());
            }
        }

        // FIX: Generate ALL months from start to end date, ensuring we include current month
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(startDate);
        calendar.set(Calendar.DAY_OF_MONTH, 1); // First day of month

        Calendar endCal = Calendar.getInstance();
        endCal.setTime(endDate);
        endCal.set(Calendar.DAY_OF_MONTH, 1);

        int validMonths = 0;
        int totalMonths = 0;

        Log.d(TAG, "Monthly range: " + dateFormat.format(calendar.getTime()) + " to " + dateFormat.format(endCal.getTime()));

        while (!calendar.after(endCal)) {
            String monthKey = monthFormat.format(calendar.getTime());
            Map<String, String> monthEntry = new HashMap<>();
            monthEntry.put("date", dateFormat.format(calendar.getTime()));
            monthEntry.put("aggregated", "month");

            List<Integer> monthData = monthlyValues.get(monthKey);
            if (monthData != null && !monthData.isEmpty()) {
                // Find the minimum NON-ZERO value for the month
                int minValue = -1;
                for (int value : monthData) {
                    if (value > 0) {
                        if (minValue == -1 || value < minValue) {
                            minValue = value;
                        }
                    }
                }

                if (minValue != -1) {
                    monthEntry.put("resting_heart_rate", String.valueOf(minValue));
                    monthEntry.put("data_points", String.valueOf(monthData.size()));
                    validMonths++;
                    Log.d(TAG, "Month " + monthKey + ": min RHR = " + minValue + " from " + monthData.size() + " data points");
                } else {
                    monthEntry.put("resting_heart_rate", "0");
                    monthEntry.put("data_points", "0");
                    Log.d(TAG, "Month " + monthKey + ": no valid RHR data");
                }
            } else {
                monthEntry.put("resting_heart_rate", "0");
                monthEntry.put("data_points", "0");
                Log.d(TAG, "Month " + monthKey + ": no data at all");
            }

            result.add(monthEntry);
            calendar.add(Calendar.MONTH, 1);
            totalMonths++;
        }

        Log.d(TAG, "Monthly all-time: " + totalMonths + " total months, " + validMonths + " with valid RHR data");
        return result;
    }

    private static String generateSvgChart(List<Map<String, String>> data, int maxDays, String title, boolean is7DayChart, boolean isAllTimeChart) {
        if (data == null) {
            data = new ArrayList<>();
        }

        // Get data for time window with proper gap handling
        List<Map<String, String>> chartData = getDataForTimeWindow(data, maxDays, isAllTimeChart);

        // DEBUG: Log the date range
        if (!chartData.isEmpty()) {
            Log.d(TAG, "Chart data range: " + chartData.get(0).get("date") + " to " +
                    chartData.get(chartData.size() - 1).get("date") + " (" + chartData.size() + " points)");
        }

        if (chartData.isEmpty()) {
            return generateEmptyChart(title);
        }

        int maxValue = calculateMaxValue(chartData);
        int minValue = calculateMinValue(chartData);

        // Dynamic height adjustment based on value range
        int dynamicChartHeight = calculateDynamicHeight(minValue, maxValue);

        // FIX: Add extra height for labels
        int chartAreaHeight = dynamicChartHeight - 2 * PADDING - 50; // Reduced to make room for labels
        int totalSvgHeight = dynamicChartHeight + 30; // Add space for labels

        StringBuilder svgBuilder = new StringBuilder();

        // SVG header with adjusted height for labels
        svgBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<svg xmlns=\"http://www.w3.org/2000/svg\" ")
                .append("width=\"").append(CHART_WIDTH).append("\" ")
                .append("height=\"").append(totalSvgHeight).append("\">"); // Use total height

        // Background
        svgBuilder.append("<rect x=\"0\" y=\"0\" width=\"").append(CHART_WIDTH)
                .append("\" height=\"").append(totalSvgHeight)
                .append("\" fill=\"").append(BACKGROUND_COLOR).append("\"/>");

        int chartAreaWidth = CHART_WIDTH - 2 * PADDING;

        drawAxes(svgBuilder, chartAreaWidth, chartAreaHeight, minValue, maxValue);
        drawBars(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, minValue, maxValue, is7DayChart, isAllTimeChart);
        drawGridLines(svgBuilder, chartAreaWidth, chartAreaHeight, minValue, maxValue);

        if (is7DayChart) {
            draw7DayDataLabels(svgBuilder, chartData, chartAreaWidth, chartAreaHeight);
        } else {
            drawDateLabels(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, is7DayChart, isAllTimeChart);
        }

        svgBuilder.append("</svg>");

        return svgBuilder.toString();
    }

    private static int calculateDynamicHeight(int minValue, int maxValue) {
        int range = maxValue - minValue;
        // Base height + additional height for larger ranges
        int additionalHeight = Math.min(range * 2, 200); // Cap additional height
        return CHART_HEIGHT + additionalHeight;
    }

    private static List<Map<String, String>> getDataForTimeWindow(List<Map<String, String>> data, int maxDays, boolean isAllTimeChart) {
        List<Map<String, String>> result = new ArrayList<>();
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        if (isAllTimeChart) {
            if (data.isEmpty()) {
                result.add(createEmptyEntry(today));
            } else {
                // FIX: Check if data is already aggregated (weekly/monthly)
                boolean isAggregated = false;
                for (Map<String, String> entry : data) {
                    if (entry.containsKey("aggregated")) {
                        isAggregated = true;
                        break;
                    }
                }

                if (isAggregated) {
                    // Data is already aggregated (weekly/monthly) - use it as-is
                    Log.d(TAG, "Using pre-aggregated data for all-time chart: " + data.size() + " points");
                    result = data;

                    // Ensure we include today if it's missing
                    boolean hasToday = false;
                    for (Map<String, String> entry : result) {
                        if (today.equals(entry.get("date"))) {
                            hasToday = true;
                            break;
                        }
                    }
                    if (!hasToday) {
                        // Add today with 0 value to maintain the time range
                        Map<String, String> todayEntry = new HashMap<>();
                        todayEntry.put("date", today);
                        todayEntry.put("resting_heart_rate", "0");
                        if (!result.isEmpty() && result.get(0).containsKey("aggregated")) {
                            todayEntry.put("aggregated", result.get(0).get("aggregated"));
                        }
                        result.add(todayEntry);
                    }
                } else {
                    // Data is daily - apply gap filling
                    result = fillGapsInAllTimeData(data, today);
                    Log.d(TAG, "All-time RHR chart: Gap-filled data, showing " + result.size() + " data points from " +
                            result.get(0).get("date") + " to " + result.get(result.size() - 1).get("date"));
                }
            }
        } else {
            // For time-limited charts (7-day, 30-day), generate complete date range
            result = generateCompleteDateRange(maxDays, data);
            Log.d(TAG, "Time-limited chart (" + maxDays + " days): Generated " + result.size() + " data points with complete date range");
        }

        return result;
    }

    private static List<Map<String, String>> fillGapsInAllTimeData(List<Map<String, String>> data, String today) {
        List<Map<String, String>> result = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());

        if (data.isEmpty()) {
            result.add(createEmptyEntry(today));
            return result;
        }

        // Create a map for quick lookup of existing data
        Map<String, Map<String, String>> dataMap = new HashMap<>();
        for (Map<String, String> entry : data) {
            dataMap.put(entry.get("date"), entry);
        }

        // Find the earliest date in the data
        String earliestDate = data.get(0).get("date");
        for (Map<String, String> entry : data) {
            if (entry.get("date").compareTo(earliestDate) < 0) {
                earliestDate = entry.get("date");
            }
        }

        // Generate ALL days from earliest date to TODAY
        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(today);

            long startTime = startDate.getTime();
            long endTime = endDate.getTime();
            long dayInMillis = 24 * 60 * 60 * 1000L;

            int validDataCount = 0;
            // Generate every single day in the range
            for (long time = startTime; time <= endTime; time += dayInMillis) {
                String currentDateStr = dateFormat.format(new Date(time));

                if (dataMap.containsKey(currentDateStr)) {
                    Map<String, String> existingEntry = dataMap.get(currentDateStr);
                    result.add(existingEntry);
                    if (!"0".equals(existingEntry.get("resting_heart_rate"))) {
                        validDataCount++;
                    }
                } else {
                    result.add(createEmptyEntry(currentDateStr));
                }
            }

            Log.d(TAG, "Daily all-time: " + result.size() + " days, " + validDataCount + " valid data points");

        } catch (ParseException e) {
            Log.e(TAG, "Error in daily gap filling", e);
            // Fallback: use original data but ensure today is included
            result = new ArrayList<>(data);
            if (!dataMap.containsKey(today)) {
                result.add(createEmptyEntry(today));
            }
        }

        return result;
    }

    private static List<Map<String, String>> generateCompleteDateRange(int maxDays, List<Map<String, String>> existingData) {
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
                result.add(createEmptyEntry(dateStr));
            }
        }

        // Result is now: [oldest, ..., yesterday, today] - today on the right
        return result;
    }

    private static Map<String, String> createEmptyEntry(String date) {
        Map<String, String> entry = new HashMap<>();
        entry.put("date", date);
        entry.put("resting_heart_rate", "0"); // 0 indicates no data
        return entry;
    }

    private static int calculateMaxValue(List<Map<String, String>> data) {
        int max = 60; // Lower default for better scaling
        for (Map<String, String> entry : data) {
            try {
                int value = Integer.parseInt(entry.get("resting_heart_rate"));
                if (value > 0 && value > max) max = value; // Ignore 0 values (no data)
            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing resting heart rate value: " + e.getMessage());
            }
        }
        // Add some padding, but keep reasonable for RHR
        return Math.max(max + 5, 65);
    }

    private static int calculateMinValue(List<Map<String, String>> data) {
        int min = 100; // Start high and find actual min
        boolean hasValidData = false;

        for (Map<String, String> entry : data) {
            try {
                int value = Integer.parseInt(entry.get("resting_heart_rate"));
                if (value > 0) { // Ignore 0 values (no data)
                    if (value < min) min = value;
                    hasValidData = true;
                }
            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing resting heart rate value: " + e.getMessage());
            }
        }

        if (!hasValidData) {
            return 40; // Default if no valid data
        }

        // Add some padding
        return Math.max(min - 5, 35);
    }

    private static void drawAxes(StringBuilder svgBuilder, int width, int height, int minValue, int maxValue) {
        int x = PADDING;
        int y = PADDING + height; // Adjusted for dynamic height

        // X-axis and Y-axis lines
        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(y)
                .append("\" x2=\"").append(x + width).append("\" y2=\"").append(y)
                .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\"/>");

        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(y)
                .append("\" x2=\"").append(x).append("\" y2=\"").append(PADDING)
                .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\"/>");

        int step = calculateOptimalStep(height, maxValue - minValue);

        // Y-axis labels and grid lines
        for (int value = minValue; value <= maxValue; value += step) {
            int labelY = y - (int) (((double) (value - minValue) / (maxValue - minValue)) * height);

            if (labelY >= PADDING && labelY <= y) {
                // Y-axis label
                svgBuilder.append("<text x=\"").append(x - 8).append("\" y=\"").append(labelY + 4)
                        .append("\" text-anchor=\"end\" fill=\"").append(TEXT_COLOR)
                        .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT).append("\">").append(value).append("</text>");
            }
        }
    }

    private static void drawGridLines(StringBuilder svgBuilder, int width, int height, int minValue, int maxValue) {
        int x = PADDING;
        int y = PADDING + height;

        int step = calculateOptimalStep(height, maxValue - minValue);

        // Horizontal grid lines at the same positions as Y-axis labels
        for (int value = minValue; value <= maxValue; value += step) {
            int gridY = y - (int) (((double) (value - minValue) / (maxValue - minValue)) * height);

            if (gridY >= PADDING && gridY <= y) {
                svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(gridY)
                        .append("\" x2=\"").append(x + width).append("\" y2=\"").append(gridY)
                        .append("\" stroke=\"").append(GRID_LINE_COLOR).append("\" stroke-width=\"1\" stroke-dasharray=\"2,2\" opacity=\"0.6\"/>");
            }
        }
    }

    private static int calculateOptimalStep(int height, int range) {
        // Calculate optimal step based on available height
        int maxLabels = Math.max(3, height / 40);
        int rawStep = (int) Math.ceil((double) range / maxLabels);

        // Round to the nearest "clean" multiple (5, 10)
        int step;
        if (rawStep <= 7) {
            step = 5;
        } else {
            step = 10;
        }

        // Ensure we have at least 3 labels
        if (range / step < 3) {
            step = Math.max(5, (int) Math.ceil(range / 3.0));
            if (step <= 7) step = 5;
            else step = 10;
        }

        return step;
    }

    private static void drawBars(StringBuilder svgBuilder, List<Map<String, String>> data,
                                 int width, int height, int minValue, int maxValue,
                                 boolean is7DayChart, boolean isAllTimeChart) {
        int x = PADDING;
        int y = PADDING + height;
        int totalBars = data.size();

        // Calculate bar width - ONLY CHANGE ALL-TIME CHARTS
        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart) {
            // FIX 1: Use much larger minimum width for all-time charts only
            int minBarWidth = 15; // Increased from 5 to 15px
            barWidth = Math.max(minBarWidth, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);

            // Remove spacing for dense charts to maximize bar width
            if (totalBars > 50) {
                actualBarSpacing = 1;
            }
            if (totalBars > 100) {
                actualBarSpacing = 0;
            }
        } else {
            // KEEP EXISTING: 7-day and 30-day charts work fine
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        Log.d(TAG, "Drawing " + totalBars + " bars, width: " + barWidth);

        // Rest of the method remains exactly the same...
        for (int i = 0; i < totalBars; i++) {
            Map<String, String> entry = data.get(i);
            String valueStr = entry.get("resting_heart_rate");
            String dateStr = entry.get("date");

            try {
                int value = Integer.parseInt(valueStr);
                int barX = x + i * (barWidth + actualBarSpacing);

                if (value > 0) {
                    int barHeight = (int) (((double) (value - minValue) / (maxValue - minValue)) * height);
                    int barY = y - barHeight;
                    String barColor = getBarColor(value);

                    svgBuilder.append("<rect x=\"").append(barX)
                            .append("\" y=\"").append(barY)
                            .append("\" width=\"").append(barWidth)
                            .append("\" height=\"").append(barHeight)
                            .append("\" fill=\"").append(barColor).append("\"/>");
                }
            } catch (NumberFormatException e) {
                // Handle error
            }
        }
    }

    private static String getBarColor(int restingHeartRate) {
        if (restingHeartRate <= EXCELLENT_MAX) {
            return EXCELLENT_RHR_COLOR;        // Excellent (athlete level)
        } else if (restingHeartRate <= GOOD_MAX) {
            return GOOD_RHR_COLOR;             // Very good
        } else if (restingHeartRate <= AVERAGE_MAX) {
            return AVERAGE_RHR_COLOR;          // Average healthy
        } else if (restingHeartRate <= BELOW_AVERAGE_MAX) {
            return BELOW_AVERAGE_RHR_COLOR;    // Below average
        } else if (restingHeartRate <= HIGH_MAX) {
            return HIGH_RHR_COLOR;             // High
        } else {
            return VERY_HIGH_RHR_COLOR;        // Very high
        }
    }

    private static void draw7DayDataLabels(StringBuilder svgBuilder, List<Map<String, String>> data,
                                           int width, int height) {
        int x = PADDING;
        int y = PADDING + height + LABEL_FONT_SIZE_DEFAULT;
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

    private static void drawDateLabels(StringBuilder svgBuilder, List<Map<String, String>> data,
                                       int width, int height, boolean is7DayChart, boolean isAllTimeChart) {
        int x = PADDING;
        int y = PADDING + height + LABEL_FONT_SIZE_DEFAULT;
        int totalBars = data.size();

        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = Math.max(15, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        // Adjust label interval based on data size
        int labelInterval;
        if (isAllTimeChart) {
            labelInterval = Math.max(1, totalBars / 8); // Show more labels for all-time
        } else {
            labelInterval = Math.max(1, totalBars / 7);
        }

        for (int i = 0; i < totalBars; i += labelInterval) {
            Map<String, String> entry = data.get(i);
            String dateStr = entry.get("date");
            String displayDate = formatDateForDisplay(dateStr, entry);

            int labelX = x + i * (barWidth + actualBarSpacing) + barWidth / 2;

            // FIX: Add rotation for all-time chart labels to match other charts
            if (isAllTimeChart) {
                // Use rotated labels for all-time chart (same as 30-day chart)
                svgBuilder.append("<text x=\"").append(labelX).append("\" y=\"").append(y)
                        .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                        .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT * 0.7).append("\" transform=\"rotate(45, ")
                        .append(labelX).append(", ").append(y).append(")\">")
                        .append(displayDate).append("</text>");
            } else {
                // Keep existing logic for 30-day chart
                svgBuilder.append("<text x=\"").append(labelX).append("\" y=\"").append(y)
                        .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                        .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT * 0.7).append("\" transform=\"rotate(45, ")
                        .append(labelX).append(", ").append(y).append(")\">")
                        .append(displayDate).append("</text>");
            }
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
                // Weekly data - show week range or month abbreviation
                SimpleDateFormat outputFormat = new SimpleDateFormat("MMM ''yy", Locale.getDefault());
                return outputFormat.format(date);
            } else if ("month".equals(aggregationLevel)) {
                // Monthly data - show month and year
                SimpleDateFormat outputFormat = new SimpleDateFormat("MMM ''yy", Locale.getDefault());
                return outputFormat.format(date);
            } else {
                // Fallback
                SimpleDateFormat outputFormat = new SimpleDateFormat("dd MMM", Locale.getDefault());
                return outputFormat.format(date);
            }
        } catch (Exception e) {
            return dateStr.length() > 7 ? dateStr.substring(5) : dateStr;
        }
    }

    private static String escapeXml(String input) {
        if (input == null) return "";
        return input.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }

    private static String generateEmptyChart(String title) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"" + CHART_WIDTH +
                "\" height=\"" + CHART_HEIGHT + "\">" +
                "<rect x=\"0\" y=\"0\" width=\"" + CHART_WIDTH + "\" height=\"" + CHART_HEIGHT +
                "\" fill=\"" + BACKGROUND_COLOR + "\"/>" +
                "<text x=\"" + (CHART_WIDTH / 2) + "\" y=\"" + (CHART_HEIGHT / 2) +
                "\" text-anchor=\"middle\" fill=\"" + TEXT_COLOR +
                "\" font-size=\"14\">No resting heart rate data available</text>" +
                "<text x=\"" + (CHART_WIDTH / 2) + "\" y=\"30\" text-anchor=\"middle\" fill=\"" +
                TEXT_COLOR + "\" font-size=\"16\" font-weight=\"bold\">" +
                escapeXml(title) + "</text>" +
                "</svg>";
    }

    public static List<Map<String, String>> getAggregatedAllTimeData(List<Map<String, String>> data) {
        if (data == null || data.isEmpty()) {
            return Collections.emptyList();
        }
        return aggregateAllTimeData(data);
    }
}