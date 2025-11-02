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

public class PaiChartSvgGenerator {
    private static final String TAG = "PaiChartSvgGenerator";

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
    // PAI Color Coding based on NTNU research
    private static final String NO_PAI_COLOR = "#666666";       // Gray (0 PAI)
    private static final String LOW_PAI_COLOR = "#FF5252";      // Red (1-49 PAI) - "At Risk"
    private static final String MEDIUM_PAI_COLOR = "#FFA726";   // Orange (50-99 PAI) - "Moderate"
    private static final String HIGH_PAI_COLOR = "#4CAF50";     // Green (100+ PAI) - "Optimal"

    private static final String TARGET_LINE_COLOR = "#FF1744";  // Bright red for 100 PAI line

    public static String generate7DayPaiSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 7, "7-Day PAI Trend", true, false);
    }

    public static String generate30DayPaiSvg(List<Map<String, String>> data) {
        return generateSvgChart(data, 30, "30-Day PAI Trend", false, false);
    }

    public static String generateAllTimePaiSvg(List<Map<String, String>> data) {
        if (data == null || data.isEmpty()) {
            return generateSvgChart(Collections.emptyList(), -1, "All-Time PAI Trend", false, true);
        }

        // Aggregate data based on time range
        List<Map<String, String>> aggregatedData = aggregateAllTimeData(data);
        return generateSvgChart(aggregatedData, -1, "All-Time PAI Trend", false, true);
    }

    private static List<Map<String, String>> aggregateAllTimeData(List<Map<String, String>> data) {
        if (data.isEmpty()) return data;

        // Sort data chronologically (oldest first)
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        List<Map<String, String>> sortedData = new ArrayList<>(data);
        Collections.sort(sortedData, new Comparator<Map<String, String>>() {
            @Override
            public int compare(Map<String, String> o1, Map<String, String> o2) {
                try {
                    Date date1 = dateFormat.parse(o1.get("date"));
                    Date date2 = dateFormat.parse(o2.get("date"));
                    return date1.compareTo(date2); // Oldest first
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
                return fillGapsInAllTimeData(data, latestDate); // Returns oldest first
            } else if (daysBetween <= 730) {
                return aggregatePaiByWeeks(data, startDate, endDate); // Returns oldest first
            } else {
                return aggregatePaiByMonths(data, startDate, endDate); // Returns oldest first
            }

        } catch (ParseException e) {
            return fillGapsInAllTimeData(data, latestDate); // Returns oldest first
        }
    }

    private static List<Map<String, String>> aggregatePaiByWeeks(List<Map<String, String>> data, Date startDate, Date endDate) {
        List<Map<String, String>> weeklyData = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat weekFormat = new SimpleDateFormat("yyyy-'W'ww", Locale.getDefault());

        // Group data by week
        Map<String, List<Integer>> weeklyPaiValues = new HashMap<>();
        Map<String, List<Integer>> weeklyPaiGainedValues = new HashMap<>();
        Map<String, String> weekStartDates = new HashMap<>();

        for (Map<String, String> entry : data) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                int paiValue = Integer.parseInt(entry.get("pai_7_day"));
                int paiGained = Integer.parseInt(entry.get("pai_day"));

                String weekKey = weekFormat.format(entryDate);

                // Store PAI values
                weeklyPaiValues.computeIfAbsent(weekKey, k -> new ArrayList<>()).add(paiValue);
                weeklyPaiGainedValues.computeIfAbsent(weekKey, k -> new ArrayList<>()).add(paiGained);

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
                Log.e(TAG, "Error processing entry for weekly PAI aggregation: " + e.getMessage());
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
            List<Integer> weekPaiValues = weeklyPaiValues.get(weekKey);
            List<Integer> weekPaiGainedValues = weeklyPaiGainedValues.get(weekKey);

            Map<String, String> weekEntry = new HashMap<>();
            String weekStartDate = weekStartDates.get(weekKey);
            if (weekStartDate != null) {
                weekEntry.put("date", weekStartDate);
            } else {
                weekEntry.put("date", dateFormat.format(calendar.getTime()));
            }

            if (weekPaiValues != null && !weekPaiValues.isEmpty()) {
                // Use average PAI for the week (more meaningful than min/max for PAI)
                int avgPai = (int) weekPaiValues.stream().mapToInt(Integer::intValue).average().orElse(0);
                int totalPaiGained = weekPaiGainedValues.stream().mapToInt(Integer::intValue).sum();

                weekEntry.put("pai_7_day", String.valueOf(avgPai));
                weekEntry.put("pai_day", String.valueOf(totalPaiGained));
                weekEntry.put("aggregated", "week");
                weekEntry.put("data_points", String.valueOf(weekPaiValues.size()));
            } else {
                weekEntry.put("pai_7_day", "0");
                weekEntry.put("pai_day", "0");
                weekEntry.put("aggregated", "week");
            }

            weeklyData.add(weekEntry);

            // Move to next week
            calendar.add(Calendar.WEEK_OF_YEAR, 1);
        }

        return weeklyData;
    }

    private static List<Map<String, String>> aggregatePaiByMonths(List<Map<String, String>> data, Date startDate, Date endDate) {
        List<Map<String, String>> monthlyData = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
        SimpleDateFormat monthFormat = new SimpleDateFormat("yyyy-MM", Locale.getDefault());

        // Group data by month
        Map<String, List<Integer>> monthlyPaiValues = new HashMap<>();
        Map<String, List<Integer>> monthlyPaiGainedValues = new HashMap<>();
        Map<String, String> monthStartDates = new HashMap<>();

        for (Map<String, String> entry : data) {
            try {
                Date entryDate = dateFormat.parse(entry.get("date"));
                int paiValue = Integer.parseInt(entry.get("pai_7_day"));
                int paiGained = Integer.parseInt(entry.get("pai_day"));

                String monthKey = monthFormat.format(entryDate);

                monthlyPaiValues.computeIfAbsent(monthKey, k -> new ArrayList<>()).add(paiValue);
                monthlyPaiGainedValues.computeIfAbsent(monthKey, k -> new ArrayList<>()).add(paiGained);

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
                Log.e(TAG, "Error processing entry for monthly PAI aggregation: " + e.getMessage());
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
            List<Integer> monthPaiValues = monthlyPaiValues.get(monthKey);
            List<Integer> monthPaiGainedValues = monthlyPaiGainedValues.get(monthKey);

            Map<String, String> monthEntry = new HashMap<>();
            String monthStartDate = monthStartDates.get(monthKey);
            if (monthStartDate != null) {
                monthEntry.put("date", monthStartDate);
            } else {
                monthEntry.put("date", dateFormat.format(calendar.getTime()));
            }

            if (monthPaiValues != null && !monthPaiValues.isEmpty()) {
                // Use average PAI for the month
                int avgPai = (int) monthPaiValues.stream().mapToInt(Integer::intValue).average().orElse(0);
                int totalPaiGained = monthPaiGainedValues.stream().mapToInt(Integer::intValue).sum();

                monthEntry.put("pai_7_day", String.valueOf(avgPai));
                monthEntry.put("pai_day", String.valueOf(totalPaiGained));
                monthEntry.put("aggregated", "month");
                monthEntry.put("data_points", String.valueOf(monthPaiValues.size()));
            } else {
                monthEntry.put("pai_7_day", "0");
                monthEntry.put("pai_day", "0");
                monthEntry.put("aggregated", "month");
            }

            monthlyData.add(monthEntry);

            // Move to next month
            calendar.add(Calendar.MONTH, 1);
        }

        return monthlyData;
    }

    private static List<Map<String, String>> fillGapsInAllTimeData(List<Map<String, String>> data, String today) {
        List<Map<String, String>> result = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());

        if (data.isEmpty()) {
            Map<String, String> todayEntry = createEmptyPaiEntry(today);
            result.add(todayEntry);
            return result;
        }

        // Sort the data by date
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
        String latestDate = sortedData.get(sortedData.size() - 1).get("date");

        // Use today as the end date if it's later
        try {
            Date todayDate = dateFormat.parse(today);
            Date latestDataDate = dateFormat.parse(latestDate);
            if (todayDate.after(latestDataDate)) {
                latestDate = today;
            }
        } catch (ParseException e) {
            // Use latest date from data
        }

        // Create a map for quick lookup
        Map<String, Map<String, String>> dataMap = new HashMap<>();
        for (Map<String, String> entry : sortedData) {
            dataMap.put(entry.get("date"), entry);
        }

        // Generate complete date range
        try {
            Date startDate = dateFormat.parse(earliestDate);
            Date endDate = dateFormat.parse(latestDate);

            long startTime = startDate.getTime();
            long endTime = endDate.getTime();
            long dayInMillis = 24 * 60 * 60 * 1000L;

            for (long time = startTime; time <= endTime; time += dayInMillis) {
                String currentDateStr = dateFormat.format(new Date(time));

                if (dataMap.containsKey(currentDateStr)) {
                    result.add(dataMap.get(currentDateStr));
                } else {
                    result.add(createEmptyPaiEntry(currentDateStr));
                }
            }

            // Ensure today is included
            if (!dataMap.containsKey(today) && !latestDate.equals(today)) {
                result.add(createEmptyPaiEntry(today));
            }

        } catch (ParseException e) {
            result = sortedData;
            boolean hasToday = false;
            for (Map<String, String> entry : result) {
                if (today.equals(entry.get("date"))) {
                    hasToday = true;
                    break;
                }
            }
            if (!hasToday) {
                result.add(createEmptyPaiEntry(today));
            }
        }

        return result;
    }

    private static Map<String, String> createEmptyPaiEntry(String date) {
        Map<String, String> entry = new HashMap<>();
        entry.put("date", date);
        entry.put("pai_7_day", "0");
        entry.put("pai_day", "0");
        return entry;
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

        StringBuilder svgBuilder = new StringBuilder();

        // SVG header
        svgBuilder.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
                .append("<svg xmlns=\"http://www.w3.org/2000/svg\" ")
                .append("width=\"").append(CHART_WIDTH).append("\" ")
                .append("height=\"").append(CHART_HEIGHT).append("\">");

        // Background
        svgBuilder.append("<rect x=\"0\" y=\"0\" width=\"").append(CHART_WIDTH)
                .append("\" height=\"").append(CHART_HEIGHT)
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
        int chartAreaHeight = CHART_HEIGHT - 2 * PADDING - 30;

        drawAxes(svgBuilder, chartAreaWidth, chartAreaHeight, maxValue);
        drawBars(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, maxValue, is7DayChart, isAllTimeChart);
        drawGridLines(svgBuilder, chartAreaWidth, chartAreaHeight, maxValue);
        drawTargetLine(svgBuilder, chartAreaWidth, chartAreaHeight, maxValue);

        if (is7DayChart) {
            draw7DayDataLabels(svgBuilder, chartData, chartAreaWidth, chartAreaHeight);
        } else {
            drawDateLabels(svgBuilder, chartData, chartAreaWidth, chartAreaHeight, is7DayChart, isAllTimeChart);
        }

        svgBuilder.append("</svg>");

        return svgBuilder.toString();
    }

    private static List<Map<String, String>> getDataForTimeWindow(List<Map<String, String>> data, int maxDays, boolean isAllTimeChart) {
        List<Map<String, String>> result = new ArrayList<>();
        String today = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(new Date());

        if (isAllTimeChart) {
            // For all-time charts, we've already aggregated the data
            if (data.isEmpty()) {
                result.add(createEmptyPaiEntry(today));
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
                    // Add today as empty entry at the end (most recent)
                    result.add(createEmptyPaiEntry(today));
                }
            }
            // All-time data is already in correct order (oldest first, newest last)
        } else {
            // For time-limited charts (7-day, 30-day), generate complete date range
            result = generateCompleteDateRange(maxDays, data);
            // Result is already oldest first, newest last (today on right)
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
                result.add(createEmptyPaiEntry(dateStr));
            }
        }

        // Result is now: [oldest, ..., yesterday, today] - today on the right
        return result;
    }

    private static int calculateMaxValue(List<Map<String, String>> data) {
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

    private static void drawAxes(StringBuilder svgBuilder, int width, int height, int maxValue) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;

        // X-axis and Y-axis lines
        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(y)
                .append("\" x2=\"").append(x + width).append("\" y2=\"").append(y)
                .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\"/>");

        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(y)
                .append("\" x2=\"").append(x).append("\" y2=\"").append(y - height)
                .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\"/>");

        int step = calculateOptimalStep(height, maxValue);

        // Y-axis labels
        for (int value = 0; value <= maxValue; value += step) {
            int labelY = y - (int) ((double) value / maxValue * height);

            if (labelY >= (y - height) && labelY <= y) {
                svgBuilder.append("<text x=\"").append(x - 8).append("\" y=\"").append(labelY + 4)
                        .append("\" text-anchor=\"end\" fill=\"").append(TEXT_COLOR)
                        .append("\" font-size=\"").append(LABEL_FONT_SIZE_DEFAULT).append("\">").append(value).append("</text>");
            }
        }
    }

    private static void drawGridLines(StringBuilder svgBuilder, int width, int height, int maxValue) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;

        int step = calculateOptimalStep(height, maxValue);

        // Horizontal dashed lines at the same positions as Y-axis labels
        for (int value = step; value <= maxValue; value += step) {
            int gridY = y - (int) ((double) value / maxValue * height);

            if (gridY >= (y - height) && gridY <= y) {
                svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(gridY)
                        .append("\" x2=\"").append(x + width).append("\" y2=\"").append(gridY)
                        .append("\" stroke=\"").append(AXIS_COLOR).append("\" stroke-width=\"2\" stroke-dasharray=\"4,3\" opacity=\"0.8\"/>");
            }
        }
    }

    private static int calculateOptimalStep(int height, int maxValue) {
        // Calculate optimal step and round to clean multiples
        int maxLabels = Math.max(3, height / 40);
        int rawStep = (int) Math.ceil((double) maxValue / maxLabels);

        // Round to the nearest "clean" multiple (10, 20, 50, 100)
        int step;
        if (rawStep <= 15) {
            step = 10;
        } else if (rawStep <= 30) {
            step = 20;
        } else if (rawStep <= 75) {
            step = 50;
        } else {
            step = 100;
        }

        // Ensure we have at least 3 labels
        if (maxValue / step < 3) {
            step = Math.max(10, (int) Math.ceil(maxValue / 3.0));
            if (step <= 15) step = 10;
            else if (step <= 30) step = 20;
            else if (step <= 75) step = 50;
            else step = 100;
        }

        return step;
    }

    private static void drawTargetLine(StringBuilder svgBuilder, int width, int height, int maxValue) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;
        int targetY = y - (int) ((100.0 / maxValue) * height);

        // Very strong, prominent red line at value 100
        svgBuilder.append("<line x1=\"").append(x).append("\" y1=\"").append(targetY)
                .append("\" x2=\"").append(x + width).append("\" y2=\"").append(targetY)
                .append("\" stroke=\"").append(TARGET_LINE_COLOR).append("\" stroke-width=\"4\" opacity=\"0.9\"/>");
    }

    private static void drawBars(StringBuilder svgBuilder, List<Map<String, String>> data,
                                 int width, int height, int maxValue, boolean is7DayChart, boolean isAllTimeChart) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING;
        int totalBars = data.size();

        // Calculate bar width - for all-time charts, use minimum width
        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = MIN_BAR_WIDTH;
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        int fontSize = calculateFontSize(barWidth);

        for (int i = 0; i < totalBars; i++) {
            Map<String, String> entry = data.get(i);

            try {
                int value = Integer.parseInt(entry.get("pai_7_day"));
                int valueGained = Integer.parseInt(entry.get("pai_day"));
                int barHeight = (int) ((double) value / maxValue * height);

                int barX = x + i * (barWidth + actualBarSpacing);
                int barY = y - barHeight;

                String barColor = getBarColor(value);

                svgBuilder.append("<rect x=\"").append(barX).append("\" y=\"").append(barY)
                        .append("\" width=\"").append(barWidth).append("\" height=\"").append(barHeight)
                        .append("\" fill=\"").append(barColor).append("\" rx=\"3\"/>");

                // Add aggregation indicator for weekly/monthly data
                String aggregated = entry.get("aggregated");
                if (aggregated != null && barWidth > 15) {
                    String indicator = aggregated.equals("week") ? "W" : "M";
//                    svgBuilder.append("<text x=\"").append(barX + barWidth / 2).append("\" y=\"").append(barY - 8)
//                            .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
//                            .append("\" font-size=\"").append(fontSize).append("\" font-weight=\"bold\">")
//                            .append(indicator).append("</text>");
                }

                // Draw value on top of bar for 7-day chart
                if (is7DayChart && barHeight > 1 && barWidth > 20) {
                    svgBuilder.append("<text x=\"").append(barX + barWidth / 2).append("\" y=\"").append(barY - 5)
                            .append("\" text-anchor=\"middle\" fill=\"").append(TEXT_COLOR)
                            .append("\" font-size=\"").append(fontSize).append("\" font-weight=\"bold\">+").append(valueGained).append("</text>");
                }

            } catch (NumberFormatException e) {
                Log.e(TAG, "Error parsing PAI value: " + e.getMessage());
            }
        }
    }

    private static int calculateFontSize(int width) {
        int fontSize = (int) (width * 0.5);
        return Math.max(fontSize, 10);
    }

    private static String getBarColor(int paiValue) {
        if (paiValue == 0) {
            return NO_PAI_COLOR;        // No activity
        } else if (paiValue < 50) {
            return LOW_PAI_COLOR;       // Below target - increased health risk
        } else if (paiValue < 100) {
            return MEDIUM_PAI_COLOR;    // Getting closer to target
        } else {
            return HIGH_PAI_COLOR;      // Optimal - 100+ PAI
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

    private static void drawDateLabels(StringBuilder svgBuilder, List<Map<String, String>> data,
                                       int width, int height, boolean is7DayChart, boolean isAllTimeChart) {
        int x = PADDING;
        int y = CHART_HEIGHT - PADDING + LABEL_FONT_SIZE_DEFAULT;
        int totalBars = data.size();

        int barWidth;
        int actualBarSpacing = BAR_SPACING;

        if (isAllTimeChart && totalBars > 100) {
            barWidth = MIN_BAR_WIDTH;
            actualBarSpacing = totalBars > 200 ? 0 : 1;
        } else {
            barWidth = Math.max(MIN_BAR_WIDTH, (width - ((totalBars - 1) * actualBarSpacing)) / totalBars);
        }

        int labelInterval = Math.max(1, totalBars / (isAllTimeChart ? 10 : 7));

        for (int i = 0; i < totalBars; i += labelInterval) {
            Map<String, String> entry = data.get(i);
            String dateStr = entry.get("date");
            String displayDate = formatDateForDisplay(dateStr, entry);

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
                // Weekly data - show month abbreviation
                SimpleDateFormat outputFormat = new SimpleDateFormat("MMM ''yy", Locale.getDefault());
                return outputFormat.format(date);
            } else if ("month".equals(aggregationLevel)) {
                // Monthly data - show month and year
                SimpleDateFormat outputFormat = new SimpleDateFormat("MMM ''yy", Locale.getDefault());
                return outputFormat.format(date);
            } else {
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
                "\" font-size=\"14\">No PAI data available</text>" +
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