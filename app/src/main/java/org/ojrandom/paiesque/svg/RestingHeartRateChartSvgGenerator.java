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

        // Calculate date range
        String earliestDate = sortedData.get(0).get("date");
        String latestDate = sortedData.get(sortedData.size() - 1).get("date");

        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(latestDate);
            long daysBetween = (endDate.getTime() - startDate.getTime()) / (24 * 60 * 60 * 1000);

            if (daysBetween <= 90) {
                // Less than 3 months: show daily data with gaps filled
                return fillGapsInAllTimeData(data, latestDate);
            } else if (daysBetween <= 730) {
                // 3 months to 2 years: weekly aggregation
                return aggregateByWeeks(data, startDate, endDate);
            } else {
                // More than 2 years: monthly aggregation
                return aggregateByMonths(data, startDate, endDate);
            }
        } catch (ParseException e) {
            return fillGapsInAllTimeData(data, latestDate);
        }
    }

    private static List<Map<String, String>> aggregateByWeeks(List<Map<String, String>> data, Date startDate, Date endDate) {
        List<Map<String, String>> weeklyData = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat weekFormat = new SimpleDateFormat("yyyy-'W'ww", Locale.getDefault());

        // Group data by week
        Map<String, List<Integer>> weeklyValues = new HashMap<>();
        Map<String, String> weekStartDates = new HashMap<>();

        for (Map<String, String> entry : data) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                int value = Integer.parseInt(entry.get("resting_heart_rate"));
                if (value > 0) { // Ignore empty entries
                    String weekKey = weekFormat.format(entryDate);
                    weeklyValues.computeIfAbsent(weekKey, k -> new ArrayList<>()).add(value);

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
                }
            } catch (Exception e) {
                Log.e(TAG, "Error processing entry for weekly aggregation: " + e.getMessage());
            }
        }

        // Generate weekly aggregates using calendar weeks
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(startDate);
        // Set to first day of week (Sunday)
        calendar.set(Calendar.DAY_OF_WEEK, calendar.getFirstDayOfWeek());

        Calendar endCal = Calendar.getInstance();
        endCal.setTime(endDate);

        while (!calendar.after(endCal)) {
            String weekKey = weekFormat.format(calendar.getTime());
            List<Integer> weekValues = weeklyValues.get(weekKey);

            Map<String, String> weekEntry = new HashMap<>();
            String weekStartDate = weekStartDates.get(weekKey);
            if (weekStartDate != null) {
                weekEntry.put("date", weekStartDate);
            } else {
                weekEntry.put("date", dateFormat.format(calendar.getTime()));
            }

            if (weekValues != null && !weekValues.isEmpty()) {
                // Use minimum value (shows best recovery state)
                int minValue = Collections.min(weekValues);
                weekEntry.put("resting_heart_rate", String.valueOf(minValue));
                weekEntry.put("aggregated", "week");
                weekEntry.put("data_points", String.valueOf(weekValues.size()));
            } else {
                weekEntry.put("resting_heart_rate", "0"); // No data
            }

            weeklyData.add(weekEntry);

            // Move to next week
            calendar.add(Calendar.WEEK_OF_YEAR, 1);
        }

        return weeklyData;
    }

    private static List<Map<String, String>> aggregateByMonths(List<Map<String, String>> data, Date startDate, Date endDate) {
        List<Map<String, String>> monthlyData = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat monthFormat = new SimpleDateFormat("yyyy-MM", Locale.getDefault());

        // Group data by month
        Map<String, List<Integer>> monthlyValues = new HashMap<>();
        Map<String, String> monthStartDates = new HashMap<>();

        for (Map<String, String> entry : data) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                int value = Integer.parseInt(entry.get("resting_heart_rate"));
                if (value > 0) {
                    String monthKey = monthFormat.format(entryDate);
                    monthlyValues.computeIfAbsent(monthKey, k -> new ArrayList<>()).add(value);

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
                }
            } catch (Exception e) {
                Log.e(TAG, "Error processing entry for monthly aggregation: " + e.getMessage());
            }
        }

        // Generate monthly aggregates
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(startDate);
        calendar.set(Calendar.DAY_OF_MONTH, 1); // Start from first day of month

        Calendar endCal = Calendar.getInstance();
        endCal.setTime(endDate);

        while (!calendar.after(endCal)) {
            String monthKey = monthFormat.format(calendar.getTime());
            List<Integer> monthValues = monthlyValues.get(monthKey);

            Map<String, String> monthEntry = new HashMap<>();
            String monthStartDate = monthStartDates.get(monthKey);
            if (monthStartDate != null) {
                monthEntry.put("date", monthStartDate);
            } else {
                monthEntry.put("date", dateFormat.format(calendar.getTime()));
            }

            if (monthValues != null && !monthValues.isEmpty()) {
                // Use minimum value (shows best recovery state)
                int minValue = Collections.min(monthValues);
                monthEntry.put("resting_heart_rate", String.valueOf(minValue));
                monthEntry.put("aggregated", "month");
                monthEntry.put("data_points", String.valueOf(monthValues.size()));
            } else {
                monthEntry.put("resting_heart_rate", "0");
            }

            monthlyData.add(monthEntry);

            // Move to next month
            calendar.add(Calendar.MONTH, 1);
        }

        return monthlyData;
    }

    private static String generateSvgChart(List<Map<String, String>> data, int maxDays, String title, boolean is7DayChart, boolean isAllTimeChart) {
        if (data == null) {
            data = new ArrayList<>();
        }

        // Get data for time window with proper gap handling
        List<Map<String, String>> chartData = getDataForTimeWindow(data, maxDays, isAllTimeChart);

        if (chartData.isEmpty()) {
            return generateEmptyChart(title);
        }

        int maxValue = calculateMaxValue(chartData);
        int minValue = calculateMinValue(chartData);

        // Dynamic height adjustment based on value range
        int dynamicChartHeight = calculateDynamicHeight(minValue, maxValue);
        int chartAreaHeight = dynamicChartHeight - 2 * PADDING - 30;

        StringBuilder svgBuilder = new StringBuilder();

        // SVG header with dynamic height
        svgBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<svg xmlns=\"http://www.w3.org/2000/svg\" ")
                .append("width=\"").append(CHART_WIDTH).append("\" ")
                .append("height=\"").append(dynamicChartHeight).append("\">");

        // Background
        svgBuilder.append("<rect x=\"0\" y=\"0\" width=\"").append(CHART_WIDTH)
                .append("\" height=\"").append(dynamicChartHeight)
                .append("\" fill=\"").append(BACKGROUND_COLOR).append("\"/>");

        // Title
//        svgBuilder.append("<text x=\"")
//                .append(CHART_WIDTH / 2)
//                .append("\" y=\"30\" text-anchor=\"middle\" fill=\"")
//                .append(TEXT_COLOR)
//                .append("\" font-size=\"16\" font-weight=\"bold\">")
//                .append(escapeXml(title))
//                .append("</text>");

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
            // For all-time charts, use only the actual data without adding empty entries for today
            if (data.isEmpty()) {
                // Only add today if there's absolutely no data at all
                result.add(createEmptyEntry(today));
            } else {
                // Use ONLY the actual data - don't add empty entries for missing dates
                result = new ArrayList<>(data);

                // DO NOT add today if it's not in the original data
                // This respects the actual data boundaries for each device
                Log.d(TAG, "All-time RHR chart: Using " + result.size() + " data points without extending to today");
            }
        } else {
            // For time-limited charts (7-day, 30-day), generate complete date range
            // This preserves the existing behavior for 7-day and 30-day charts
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

        // Sort the data by date to ensure chronological order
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

        // Find the earliest and latest dates in the data
        String earliestDate = sortedData.get(0).get("date");
        String latestDate = sortedData.get(sortedData.size() - 1).get("date");

        // Use today as the end date if it's later than the latest date in data
        try {
            Date todayDate = dateFormat.parse(today);
            Date latestDataDate = dateFormat.parse(latestDate);
            if (todayDate.after(latestDataDate)) {
                latestDate = today;
            }
        } catch (ParseException e) {
            // If parsing fails, use the latest date from data
        }

        // Create a map for quick lookup of existing data
        Map<String, Map<String, String>> dataMap = new HashMap<>();
        for (Map<String, String> entry : sortedData) {
            dataMap.put(entry.get("date"), entry);
        }

        // Generate a complete date range from earliest to latest date
        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(latestDate);

            long startTime = startDate.getTime();
            long endTime = endDate.getTime();
            long dayInMillis = 24 * 60 * 60 * 1000L;

            // Generate all dates in the range
            for (long time = startTime; time <= endTime; time += dayInMillis) {
                String currentDateStr = dateFormat.format(new Date(time));

                if (dataMap.containsKey(currentDateStr)) {
                    result.add(dataMap.get(currentDateStr));
                } else {
                    result.add(createEmptyEntry(currentDateStr));
                }
            }

            // Ensure today is included (in case it's before the earliest date)
            if (!dataMap.containsKey(today) && !latestDate.equals(today)) {
                result.add(createEmptyEntry(today));
            }

        } catch (ParseException e) {
            // If date parsing fails, fall back to using the original data
            result = sortedData;

            // Ensure today is included
            boolean hasToday = false;
            for (Map<String, String> entry : result) {
                if (today.equals(entry.get("date"))) {
                    hasToday = true;
                    break;
                }
            }
            if (!hasToday) {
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

        // Calculate bar width - for all-time charts, use minimum width and remove spacing if needed
        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = MIN_BAR_WIDTH;
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        int fontSize = calculateFontSize(barWidth);

        // Performance optimization: pre-calculate values
        List<BarData> barDataList = new ArrayList<>();
        for (int i = 0; i < totalBars; i++) {
            Map<String, String> entry = data.get(i);
            try {
                int value = Integer.parseInt(entry.get("resting_heart_rate"));

                if (value == 0) {
                    // Handle "no data" case
                    int barHeight = 5; // Small indicator for no data
                    int barX = x + i * (barWidth + actualBarSpacing);
                    int barY = y - barHeight;

                    barDataList.add(new BarData(barX, barY, barWidth, barHeight, TEXT_COLOR, -1, entry));
                } else {
                    int barHeight = (int) (((double) (value - minValue) / (maxValue - minValue)) * height);
                    int barX = x + i * (barWidth + actualBarSpacing);
                    int barY = y - barHeight;
                    String barColor = getBarColor(value);

                    barDataList.add(new BarData(barX, barY, barWidth, barHeight, barColor, value, entry));
                }
            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing resting heart rate value: " + e.getMessage());
            }
        }

        // Draw all bars in one go for better performance
        for (BarData barData : barDataList) {
            if (barData.value == -1) {
                // Draw "no data" indicator
                svgBuilder.append("<rect x=\"").append(barData.x).append("\" y=\"").append(barData.y)
                        .append("\" width=\"").append(barData.width).append("\" height=\"").append(barData.height)
                        .append("\" fill=\"").append(barData.color).append("\" opacity=\"0.5\" rx=\"1\"/>");
            } else {
                // Draw regular bar
                svgBuilder.append("<rect x=\"").append(barData.x).append("\" y=\"").append(barData.y)
                        .append("\" width=\"").append(barData.width).append("\" height=\"").append(barData.height)
                        .append("\" fill=\"").append(barData.color).append("\" rx=\"2\"/>");

                // Add aggregation indicator for weekly/monthly data
                String aggregated = barData.entry.get("aggregated");
                if (aggregated != null && barData.width > 15) {
                    String indicator = aggregated.equals("week") ? "W" : "M";
//                    svgBuilder.append("<text x=\"").append(barData.x + barData.width / 2).append("\" y=\"").append(barData.y - 8)
//                            .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
//                            .append("\" font-size=\"10\" font-weight=\"bold\">")
//                            .append(indicator).append("</text>");
                }

                // Draw value on top of bar for 7-day chart
                if (is7DayChart && barData.height > 1 && barData.width > 20) {
                    svgBuilder.append("<text x=\"").append(barData.x + barData.width / 2).append("\" y=\"").append(barData.y - 5)
                            .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                            .append("\" font-size=\"").append(fontSize).append("\" font-weight=\"bold\">")
                            .append(barData.value).append("</text>");
                }
            }
        }
    }

    private static class BarData {
        int x, y, width, height, value;
        String color;
        Map<String, String> entry;

        BarData(int x, int y, int width, int height, String color, int value, Map<String, String> entry) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.color = color;
            this.value = value;
            this.entry = entry;
        }
    }

    private static int calculateFontSize(int width) {
        int fontSize = (int) (width * 0.5);
        return Math.max(fontSize, 14); // Limit font size for readability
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
    }private static void drawDateLabels(StringBuilder svgBuilder, List<Map<String, String>> data,
                                        int width, int height, boolean is7DayChart, boolean isAllTimeChart) {
        int x = PADDING;
        int y = PADDING + height + LABEL_FONT_SIZE_DEFAULT;
        int totalBars = data.size();

        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = MIN_BAR_WIDTH;
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        // Adjust label interval based on data size
        int labelInterval;
        if (isAllTimeChart) {
            labelInterval = Math.max(1, totalBars / 10);
        } else {
            labelInterval = Math.max(1, totalBars / 7);
        }

        for (int i = 0; i < totalBars; i += labelInterval) {
            Map<String, String> entry = data.get(i);
            String dateStr = entry.get("date");
            String displayDate = formatDateForDisplay(dateStr, entry);  // Pass the entry instead of isAllTimeChart

            int labelX = x + i * (barWidth + actualBarSpacing) + barWidth / 2;

            svgBuilder.append("<text x=\"").append(labelX).append("\" y=\"").append(y)
                    .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                    .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT * 0.7).append("\" transform=\"rotate(45, ")
                    .append(labelX).append(", ").append(y).append(")\">")
                    .append(displayDate).append("</text>");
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