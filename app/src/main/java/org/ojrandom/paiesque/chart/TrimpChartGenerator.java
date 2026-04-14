package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.DisplayMetrics;

import androidx.core.content.ContextCompat;

import com.caverock.androidsvg.SVG;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.logging.AppLogger;

import org.ojrandom.paiesque.data.AppConstants;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SVG generator for TRIMP charts
 * Creates two stacked bar charts in one SVG with vertical date labels
 * Supports zoom factor for text size and margins
 */
public class TrimpChartGenerator {
    private static final String TAG = "TrimpChartGenerator";

    private static final int MAX_SAFE_WIDTH = 1350;

    private static final double ACWR_MAX_VALUE = 2.5;

    private static final float ZONE_LINE_DARKNESS_FACTOR = 0.8f; // darker

    // Line thickness constants
    private static final int THICKNESS_DAILY_VALUE = 2;
    private static final int THICKNESS_7D_EWMA = 5;
    private static final int THICKNESS_30D_EWMA = 5;
    private static final int ACWR_TRIMP_THICKNESS = 4;
    private static final int ACWR_RHR_HRV_THICKNESS = 4;
    private static final int THICKNESS_AVERAGE_LINE = 3;

    // Point size multiplier
    private static final float POINT_SIZE_MULTIPLIER = 1.0f;
    private static final float SQUARE_SIZE_MULTIPLIER = 2.0f;

    // Single source of truth for blue throughout the chart
    // Used for: ACWR line, polarized score line, ACWR background zone
    private static final int BLUE_COLOR = 0x0000FF;  // Pure blue
    private static final int ORANGE_COLOR = 0xFF7800;  // Orange for RHR/HRV ACWR

    // Dash pattern constants for consistent line styles
    private static final String DASH_PATTERN_SMALL = "2,4";    // for dotted lines
    private static final String DASH_PATTERN_MEDIUM = "5,3";   // for achievement lines
    private static final String DASH_PATTERN_LARGE = "8,6";    // for EWMA lines

    // Base dimensions (at zoom factor 1.0)
    private final int baseChartWidth;
    private final int baseChartHeight;
    private final float zoomFactor;

    // Calculated dimensions (adjusted for zoom)
    private final int chartWidth;
    private final int chartHeight;
    private final int topChartHeight;
    private final int bottomChartHeight;
    private final int gapSize;
    private final int marginLeft;
    private final int marginRight;
    private final int marginTop;
    private final int marginBottom;
    private final int chartAreaWidth;

    // Position constants
    private final int topChartTop;
    private final int topChartBottom;
    private final int bottomChartTop;
    private final int bottomChartBottom;
    private final int dateLabelsTop;

    // Colors as RGB strings (simple, consistent, SVG-ready)
    private final String colorLowRgb;           // green zone
    private final String colorModerateRgb;      // yellow zone
    private final String colorHighRgb;          // red zone
    private final String colorTextRgb;          // text color (theme-dependent)
    private final String colorGridRgb;          // grid lines (theme-dependent)
    private final String rhrHrvColorRgb;        // RHR/HRV primary color (theme-dependent)
    private final String blueColorRgb;          // ACWR and polarized lines (fixed)
    private final String orangeColorRgb;        // RHR/HRV ACWR lines (fixed)
    private final String colorSeparatorRgb;     // separator color (theme-dependent)

    // Darker versions for zone lines (for better visibility on colored bars)
    private final String colorLowDarkRgb;
    private final String colorModerateDarkRgb;
    private final String colorHighDarkRgb;

    private final String colorSurfaceRgb;  // Background color for point outlines

    // Label constants
    private static final int MIN_LABEL_SPACING = 70;

    // Store last generated SVG string
    private String lastGeneratedSvgString;

    // Simple inner class to replace MetricsDayData for polarized lines
    public static class PolarizedPoint {
        public final LocalDate date;
        public final double value;

        public PolarizedPoint(LocalDate date, double value) {
            this.date = date;
            this.value = value;
        }
    }

    public static class LayerStates {
        public final boolean showTrimp;
        public final boolean showAcwrPol;
        public final boolean show7day;
        public final boolean showRhrDaily;
        public final boolean showRhrTrends;
        public final boolean showHrvDaily;
        public final boolean showHrvTrends;

        public LayerStates(boolean showTrimp, boolean showAcwrPol, boolean show7day,
                           boolean showRhrDaily, boolean showRhrTrends,
                           boolean showHrvDaily, boolean showHrvTrends) {
            this.showTrimp = showTrimp;
            this.showAcwrPol = showAcwrPol;
            this.show7day = show7day;
            this.showRhrDaily = showRhrDaily;
            this.showRhrTrends = showRhrTrends;
            this.showHrvDaily = showHrvDaily;
            this.showHrvTrends = showHrvTrends;
        }
    }

    public TrimpChartGenerator(Context context, float zoomFactor) {
        this.zoomFactor = Math.max(0.6f, Math.min(1.8f, zoomFactor));

        DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
        // Cap width to prevent software layer buffer overflow
        this.baseChartWidth = Math.min(displayMetrics.widthPixels, MAX_SAFE_WIDTH);
        this.baseChartHeight = (int) (baseChartWidth * 1.3);

        this.chartWidth = baseChartWidth;
        this.chartHeight = baseChartHeight;

        this.marginLeft = (int) (baseChartWidth * 0.075 * zoomFactor);
        this.marginRight = (int) (baseChartWidth * 0.05 * zoomFactor);
        this.marginTop = (int) (baseChartWidth * 0.025 * zoomFactor);

        int baseBottomMargin = (int) (baseChartWidth * 0.075);
        int extraHeight = baseChartHeight - baseChartWidth;
        this.marginBottom = (int) ((baseBottomMargin + extraHeight) * zoomFactor);

        // Gap between charts - increased from 20px to 40px base
        this.gapSize = (int) (40 * zoomFactor);

        // Available height after margins and gap
        int availableHeight = chartHeight - marginTop - marginBottom - gapSize;

        // Split remaining height equally (chart heights unchanged)
        this.topChartHeight = availableHeight / 2;
        this.bottomChartHeight = availableHeight / 2;

        // Calculate positions
        this.topChartTop = marginTop;
        this.topChartBottom = topChartTop + topChartHeight;
        this.bottomChartTop = topChartBottom + gapSize;
        this.bottomChartBottom = bottomChartTop + bottomChartHeight;

        // Date labels will be closer to bottom chart (automatically)
        this.dateLabelsTop = bottomChartBottom;

        this.chartAreaWidth = chartWidth - marginLeft - marginRight;

        // Get theme-dependent colors as integers first (necessary for theme support)
        TypedArray ta = context.obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary,
                com.google.android.material.R.attr.colorSecondary,
                com.google.android.material.R.attr.colorPrimary,
                com.google.android.material.R.attr.colorSurface  // ADDED: background/surface color
        });

        int colorTextInt = ta.getColor(0, ContextCompat.getColor(context, R.color.text_primary));
        int colorGridInt = ta.getColor(1, ContextCompat.getColor(context, R.color.text_hint));
        int colorSecondaryInt = ta.getColor(2, ContextCompat.getColor(context, R.color.primaryColor));
        int colorPrimaryInt = ta.getColor(3, ContextCompat.getColor(context, R.color.primaryColor));
        int colorSurfaceInt = ta.getColor(4, ContextCompat.getColor(context, android.R.color.white));
        int colorSeparatorInt = ContextCompat.getColor(context, R.color.text_secondary);

        ta.recycle();

        // Get fixed semantic colors from resources
        int colorLowInt = ContextCompat.getColor(context, R.color.green);
        int colorModerateInt = ContextCompat.getColor(context, R.color.average_yellow);
        int colorHighInt = ContextCompat.getColor(context, R.color.high_red);

        // Convert all colors to RGB strings once
        this.colorLowRgb = toRgbString(colorLowInt);
        this.colorModerateRgb = toRgbString(colorModerateInt);
        this.colorHighRgb = toRgbString(colorHighInt);
        this.colorTextRgb = toRgbString(colorTextInt);
        this.colorGridRgb = toRgbString(colorGridInt);
        this.colorSeparatorRgb = toRgbString(colorSeparatorInt);
        this.rhrHrvColorRgb = toRgbString(colorPrimaryInt);
        this.blueColorRgb = toRgbString(BLUE_COLOR);
        this.orangeColorRgb = toRgbString(ORANGE_COLOR);
        this.colorSurfaceRgb = toRgbString(colorSurfaceInt);
        AppLogger.d(TAG, "Orange RGB: " + orangeColorRgb + " from " + ORANGE_COLOR);

        // Create darker versions for zone lines
        this.colorLowDarkRgb = darkenRgb(colorLowRgb, ZONE_LINE_DARKNESS_FACTOR);
        this.colorModerateDarkRgb = darkenRgb(colorModerateRgb, ZONE_LINE_DARKNESS_FACTOR);
        this.colorHighDarkRgb = darkenRgb(colorHighRgb, ZONE_LINE_DARKNESS_FACTOR);

        AppLogger.d(TAG, "Chart generator created with zoom factor: " + zoomFactor +
                ", gapSize=" + gapSize + ", topChartHeight=" + topChartHeight +
                ", bottomChartHeight=" + bottomChartHeight);
    }

    // =========================================================================
    // COLOR HELPER METHODS
    // =========================================================================

    /**
     * Convert a color integer to an RGB string for SVG
     */
    private String toRgbString(int color) {
        int red = (color >> 16) & 0xFF;
        int green = (color >> 8) & 0xFF;
        int blue = color & 0xFF;
        return String.format(Locale.US, "rgb(%d,%d,%d)", red, green, blue);
    }

    /**
     * Darken an RGB string color
     * @param rgbColor Color in "rgb(r,g,b)" format
     * @param factor Darkening factor (0.0-1.0, lower = darker)
     * @return Darkened color as RGB string
     */
    private String darkenRgb(String rgbColor, float factor) {
        // Parse the RGB values
        String[] parts = rgbColor.replace("rgb(", "").replace(")", "").split(",");
        int red = Integer.parseInt(parts[0].trim());
        int green = Integer.parseInt(parts[1].trim());
        int blue = Integer.parseInt(parts[2].trim());

        // Convert to HSV, darken, convert back
        float[] hsv = new float[3];
        android.graphics.Color.RGBToHSV(red, green, blue, hsv);
        hsv[2] = hsv[2] * factor;  // Reduce value/brightness

        int darkened = android.graphics.Color.HSVToColor(hsv);
        return toRgbString(darkened);
    }

    /**
     * Helper to draw a styled line with consistent pattern handling
     */
    private void drawStyledLine(StringBuilder svg, float x1, float y1, float x2, float y2,
                                String colorRgb, int thickness, String dashPattern) {
        String dashAttr = dashPattern != null ?
                String.format(Locale.US, " stroke-dasharray=\"%s\"", dashPattern) : "";

        svg.append(String.format(Locale.US,
                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"%s\" stroke-width=\"%d\"%s/>\n",
                x1, y1, x2, y2, colorRgb, thickness, dashAttr));
    }

    // =========================================================================
    // MAIN GENERATE METHOD
    // =========================================================================

    public SVG generateChart(List<LocalDate> allDates,
                             List<ChartDataRepository.TrimpDayData> trimpData,
                             Map<LocalDate, double[]> trimpEwmaValues,
                             List<ChartDataRepository.RollingScoreData> rollingScores,
                             List<ChartDataRepository.RollingTimeData> rollingTimes,
                             double maxRollingScore,
                             double maxRollingHours,
                             List<PolarizedPoint> polarizedScoreData,
                             List<PolarizedPoint> polarizedLowData,
                             List<PolarizedPoint> polarizedLowModData,
                             List<PolarizedPoint> polarizedHighData,
                             List<PolarizedPoint> rollingPolarizedData,
                             List<ChartDataRepository.RhrDayData> rhrData,
                             List<ChartDataRepository.HrvDayData> hrvData,
                             Map<LocalDate, double[]> rhrTrendData,
                             Map<LocalDate, double[]> hrvTrendData,
                             double maxTrimpScore,
                             double maxAcwrValue,
                             double maxEwmaValue,
                             double[] rhrRange,
                             double avgRhr,
                             double[] hrvRange,
                             double avgHrv,
                             int currentTrimpMethod,
                             boolean showPaiTimeLine,
                             LayerStates layerStates,
                             Map<LocalDate, double[]> rollingZoneAchievements,
                             double targetLow,
                             double targetModerate,
                             double targetHigh) {

        if (allDates == null || allDates.isEmpty()) {
            AppLogger.d(TAG, "generateChart: No dates provided, showing empty chart");
            return generateEmptyChart();
        }

        AppLogger.d(TAG, "generateChart: Layer states - showTrimp=" + layerStates.showTrimp +
                ", showAcwrPol=" + layerStates.showAcwrPol +
                ", show7day=" + layerStates.show7day +
                ", showRhrDaily=" + layerStates.showRhrDaily +
                ", showRhrTrends=" + layerStates.showRhrTrends +
                ", showHrvDaily=" + layerStates.showHrvDaily +
                ", showHrvTrends=" + layerStates.showHrvTrends);

        int numBars = allDates.size();
        float barWidth = (float) chartAreaWidth / numBars;
        float barSpacing = Math.max(2, barWidth * 0.1f);
        float actualBarWidth = barWidth - barSpacing;
        float pointSize = Math.max(4, actualBarWidth * 0.3f);
        int labelStep = calculateLabelStep(numBars, actualBarWidth + barSpacing);

        StringBuilder svg = new StringBuilder();
        svg.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        svg.append(String.format(Locale.US,
                "<svg width=\"%d\" height=\"%d\" xmlns=\"http://www.w3.org/2000/svg\">\n",
                chartWidth, chartHeight));

        svg.append("  <rect width=\"100%\" height=\"100%\" fill=\"transparent\"/>\n");

        // ========== LAYER 0: FRAMEWORK ==========
        drawAxisLines(svg);

        // ========== LAYER 1: TRIMP CHART ==========
        if (layerStates.showTrimp) {
            if (trimpData != null && !trimpData.isEmpty() && maxTrimpScore > 0) {
                drawTopChartBars(svg, allDates, trimpData, maxTrimpScore,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing);
                drawBottomChartBars(svg, allDates, trimpData,
                        bottomChartTop, bottomChartHeight, actualBarWidth, barSpacing);

                if (!layerStates.showRhrDaily) {
                    drawTopGrid(svg, maxTrimpScore);
                }
                // Bottom chart labels always show when TRIMP layer is active
                drawTrimpTimeLabels(svg, trimpData,
                        Math.max(10, (int) (chartWidth / 30 * zoomFactor)));
            }
        }

        // ========== LAYER 2: 7-DAY ROLLING CHART ==========
        if (layerStates.show7day) {
            if (rollingScores != null && !rollingScores.isEmpty() && maxRollingScore > 0) {
                drawRollingScoreLayer(svg, allDates, rollingScores, maxRollingScore,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing);

                if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
                    draw100PercentLine(svg, maxRollingScore);
                }

                if (rollingTimes != null && !rollingTimes.isEmpty() && maxRollingHours > 0) {
                    drawRollingTimeLayer(svg, allDates, rollingTimes, maxRollingHours,
                            bottomChartTop, bottomChartHeight, actualBarWidth, barSpacing);

                    // Bottom chart labels always show when 7-day layer is active
                    drawRollingTimeLabels(svg, maxRollingHours,
                            Math.max(10, (int) (chartWidth / 30 * zoomFactor)));
                }

                if (showPaiTimeLine && currentTrimpMethod == AppConstants.TrimpMethods.PAI &&
                        rollingTimes != null && !rollingTimes.isEmpty()) {
                    double targetHours = calculatePaiTargetHours(rollingScores, rollingTimes);
                    if (targetHours > 0) {
                        drawPaiTimeLine(svg, targetHours, maxRollingHours);
                    }
                }

                if (!layerStates.showRhrDaily) {
                    drawRollingScoreLabels(svg, maxRollingScore,
                            Math.max(10, (int) (chartWidth / 30 * zoomFactor)));
                }
            }
        }

        // ========== Grid lines (always on) ==========
        drawFixedGridLines(svg);

        // ========== LAYER 3: ACWR/POLARIZED LAYER ==========
        if (layerStates.showAcwrPol) {
            // Draw ACWR zones in the background - ONLY for non-PAI methods
            if (currentTrimpMethod != AppConstants.TrimpMethods.PAI) {
                drawAcwrZones(svg, topChartTop, topChartHeight);
            }

            // Draw TRIMP EWMA lines (7d, 30d, ACWR) with correct scaling
            if (currentTrimpMethod != AppConstants.TrimpMethods.PAI &&
                    trimpEwmaValues != null && !trimpEwmaValues.isEmpty() && maxTrimpScore > 0) {
                drawTrimpEwmaLines(svg, allDates, trimpEwmaValues,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing,
                        pointSize, maxTrimpScore, maxEwmaValue,
                        layerStates);
            }

            // Draw appropriate lines based on which main layer is active
            if (layerStates.show7day) {
                // 7-day rolling mode: draw single polarized line from rolling times
                if (rollingPolarizedData != null && !rollingPolarizedData.isEmpty()) {
                    drawRollingPolarizedLine(svg, allDates, rollingPolarizedData,
                            bottomChartTop, bottomChartHeight, actualBarWidth, barSpacing, pointSize);
                }

                // Draw rolling zone achievement lines for 7-day mode
                if (rollingTimes != null && !rollingTimes.isEmpty()) {
                    drawRollingZoneAchievementLines(svg, allDates, rollingZoneAchievements,
                            bottomChartTop, bottomChartHeight,
                            actualBarWidth, barSpacing, pointSize,
                            targetLow, targetModerate, targetHigh);
                }
            } else {
                // TRIMP mode: draw four lines (blue polarized score + three daily achievement lines)
                if (polarizedScoreData != null && !polarizedScoreData.isEmpty()) {
                    drawPolarizedLine(svg, allDates,
                            polarizedScoreData,      // Blue - daily polarized score
                            polarizedLowData,        // Green - daily low achievement
                            polarizedLowModData,     // Yellow - daily moderate achievement
                            polarizedHighData,       // Red - daily high achievement
                            bottomChartTop, bottomChartHeight,
                            actualBarWidth, barSpacing, pointSize);
                }
            }
        }

        // ========== LAYER 4-7: RHR AND HRV CHARTS ==========
        if (layerStates.showRhrDaily) {
            if (rhrTrendData != null && !rhrTrendData.isEmpty() && rhrRange != null) {
                drawRhrDaily(svg, allDates, rhrTrendData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize, rhrRange);
            } else if (rhrData != null && !rhrData.isEmpty()) {
                drawRhrLine(svg, allDates, rhrData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize,
                        rhrRange, avgRhr);
            }
        }

        if (layerStates.showRhrTrends) {
            if (rhrTrendData != null && !rhrTrendData.isEmpty() && rhrRange != null) {
                drawRhrTrends(svg, allDates, rhrTrendData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize, rhrRange);
            }
        }

        if (layerStates.showHrvDaily) {
            if (hrvTrendData != null && !hrvTrendData.isEmpty() && hrvRange != null) {
                drawHrvDaily(svg, allDates, hrvTrendData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize, hrvRange);
            } else if (hrvData != null && !hrvData.isEmpty()) {
                drawHrvLine(svg, allDates, hrvData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize,
                        hrvRange, avgHrv);
            }
        }

        if (layerStates.showHrvTrends) {
            if (hrvTrendData != null && !hrvTrendData.isEmpty() && hrvRange != null) {
                drawHrvTrends(svg, allDates, hrvTrendData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize, hrvRange);
            }
        }

        // ========== DATE LABELS ==========
        if (!allDates.isEmpty()) {
            List<ChartDataRepository.TrimpDayData> labelData = new ArrayList<>();
            for (LocalDate date : allDates) {
                labelData.add(new ChartDataRepository.TrimpDayData(
                        date, 0, 0, 0, 0, 0, 0, 0));
            }
            drawVerticalDateLabels(svg, labelData, dateLabelsTop, actualBarWidth, barSpacing, labelStep);
        }

        svg.append("</svg>");

        this.lastGeneratedSvgString = svg.toString();

        try {
            return SVG.getFromString(lastGeneratedSvgString);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error creating SVG", e);
            return null;
        }
    }

    // =========================================================================
    // TREND LINE DRAWING
    // =========================================================================

    private void drawTrendLine(StringBuilder svg,
                               List<LocalDate> allDates,
                               Map<LocalDate, double[]> trendData,
                               int dataIndex,
                               int yOffset, int chartHeight,
                               float baseX, float barWidth, float barSpacing,
                               double range_, int yBottom, double min,
                               String colorRgb, int strokeWidth, String lineStyle,
                               double transform) {

        Float prevX = null;
        Float prevY = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = baseX + (i * (barWidth + barSpacing));

            double[] values = trendData.get(date);

            if (values != null && values.length > dataIndex) {
                double value = values[dataIndex];

                // Apply transformation if specified
                if (transform != 1.0) {
                    if (transform > 1.0) {
                        value = value + (transform - 1.0);
                    } else if (transform < 1.0 && transform > 0) {
                        value = value * transform;
                    }
                }

                if (value > 0 || dataIndex == 3) {
                    float y = yBottom - (float)(chartHeight * ((value - min) / range_));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    if (prevX != null && prevY != null) {
                        String dashPattern = null;
                        if ("dotted".equals(lineStyle)) {
                            dashPattern = DASH_PATTERN_SMALL;
                        } else if ("dashed".equals(lineStyle)) {
                            dashPattern = DASH_PATTERN_LARGE;
                        }
                        drawStyledLine(svg, prevX, prevY, currentX, y, colorRgb, strokeWidth, dashPattern);
                    }

                    prevX = currentX;
                    prevY = y;
                } else {
                    prevX = null;
                    prevY = null;
                }
            } else {
                prevX = null;
                prevY = null;
            }
        }
    }

    // =========================================================================
    // RHR DRAWING METHODS
    // =========================================================================

    private void drawRhrDaily(StringBuilder svg,
                              List<LocalDate> allDates,
                              Map<LocalDate, double[]> trendData,
                              int yOffset, int chartHeight,
                              float barWidth, float barSpacing,
                              float pointSize,
                              double[] range) {
        if (trendData == null || trendData.isEmpty()) return;

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        float[] yPositions = new float[5]; // indices 0-4

        for (int i = 0; i <= 4; i++) {
            float y = yOffset + (chartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));
            if (value == 0 && min == 0) continue;

            yPositions[i] = y;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, rhrHrvColorRgb, value));
        }

        // Add "bpm" label between highest (i=4) and second-highest (i=3)
        float yBetween = (yPositions[4] + yPositions[3]) / 2;
        svg.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">bpm</text>\n",
                marginLeft - 8, yBetween + fontSize / 3, fontSize, rhrHrvColorRgb));

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            double[] values = trendData.get(date);
            if (values != null && values.length > 0) {
                double dailyValue = values[0];
                if (dailyValue > 0) {
                    float y = yBottom - (float) (chartHeight * ((dailyValue - min) / range_));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    if (prevX != null && prevY != null && prevDate != null) {
                        drawStyledLine(svg, prevX, prevY, currentX, y, rhrHrvColorRgb,
                                THICKNESS_DAILY_VALUE, null);
                    }

                    prevX = currentX;
                    prevY = y;
                    prevDate = date;
                } else {
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                }
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw circles for daily values
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            double[] values = trendData.get(date);
            if (values != null && values.length > 0) {
                double dailyValue = values[0];
                if (dailyValue > 0) {
                    float y = yBottom - (float) (chartHeight * ((dailyValue - min) / range_));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    svg.append(String.format(Locale.US,
                            "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, y, pointSize * POINT_SIZE_MULTIPLIER, rhrHrvColorRgb));
                }
            }
        }
    }

    private void drawRhrTrends(StringBuilder svg,
                               List<LocalDate> allDates,
                               Map<LocalDate, double[]> trendData,
                               int yOffset, int chartHeight,
                               float barWidth, float barSpacing,
                               float pointSize,
                               double[] range) {
        if (trendData == null || trendData.isEmpty()) return;

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // 7d EWMA (dashed)
        drawTrendLine(svg, allDates, trendData, 1, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, orangeColorRgb, THICKNESS_30D_EWMA, "dashed", 1.0);

        // 30d EWMA (solid)
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, orangeColorRgb, THICKNESS_30D_EWMA, "solid", 1.0);

        // Threshold line (+5 bpm, dotted)
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, colorHighRgb, THICKNESS_30D_EWMA, "dotted", 6.0);
    }

    // =========================================================================
    // HRV DRAWING METHODS
    // =========================================================================

    private void drawHrvDaily(StringBuilder svg,
                              List<LocalDate> allDates,
                              Map<LocalDate, double[]> trendData,
                              int yOffset, int chartHeight,
                              float barWidth, float barSpacing,
                              float pointSize,
                              double[] range) {
        if (trendData == null || trendData.isEmpty()) return;

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        float[] yPositions = new float[5]; // indices 0-4

        for (int i = 0; i <= 4; i++) {
            float y = yOffset + (chartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));
            if (value == 0 && min == 0) continue;

            yPositions[i] = y;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"start\">%d</text>\n",
                    chartWidth - marginRight + 8, y + fontSize / 3, fontSize, colorTextRgb, value));
        }

        // Add "ms" label on right side between highest (i=4) and second-highest (i=3)
        float yBetween = (yPositions[4] + yPositions[3]) / 2;
        svg.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"start\">ms</text>\n",
                chartWidth - marginRight + 8, yBetween + fontSize / 3, fontSize, colorTextRgb));

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            double[] values = trendData.get(date);
            if (values != null && values.length > 0) {
                double dailyValue = values[0];
                if (dailyValue > 0) {
                    float y = yBottom - (float) (chartHeight * ((dailyValue - min) / range_));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    if (prevX != null && prevY != null && prevDate != null) {
                        drawStyledLine(svg, prevX, prevY, currentX, y, colorTextRgb,
                                THICKNESS_DAILY_VALUE, null);
                    }

                    prevX = currentX;
                    prevY = y;
                    prevDate = date;
                } else {
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                }
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw squares for daily values
        float squareSize = pointSize * SQUARE_SIZE_MULTIPLIER;
        float halfSquare = squareSize / 2;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            double[] values = trendData.get(date);
            if (values != null && values.length > 0) {
                double dailyValue = values[0];
                if (dailyValue > 0) {
                    float y = yBottom - (float) (chartHeight * ((dailyValue - min) / range_));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX - halfSquare, y - halfSquare, squareSize, squareSize,
                            colorTextRgb));
                }
            }
        }
    }

    private void drawHrvTrends(StringBuilder svg,
                               List<LocalDate> allDates,
                               Map<LocalDate, double[]> trendData,
                               int yOffset, int chartHeight,
                               float barWidth, float barSpacing,
                               float pointSize,
                               double[] range) {
        if (trendData == null || trendData.isEmpty()) return;

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Draw right side labels
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        float yHighest = 0;
        float ySecondHighest = 0;

        for (int i = 0; i <= 4; i++) {
            float y = yOffset + (chartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));
            if (value == 0 && min == 0) continue;

            if (i == 0) yHighest = y;
            if (i == 1) ySecondHighest = y;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"start\">%d</text>\n",
                    chartWidth - marginRight + 8, y + fontSize / 3, fontSize, colorTextRgb, value));
        }

        // Add "ms" label on right side between highest and second-highest tick
        if (yHighest > 0 && ySecondHighest > 0) {
            float yBetween = (yHighest + ySecondHighest) / 2;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"start\">ms</text>\n",
                    chartWidth - marginRight + 8, yBetween + fontSize / 3, fontSize, colorTextRgb));
        }

        // 7d EWMA (dashed)
        drawTrendLine(svg, allDates, trendData, 1, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, orangeColorRgb, THICKNESS_30D_EWMA, "dashed", 1.0);

        // 30d EWMA (solid)
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, orangeColorRgb, THICKNESS_30D_EWMA, "solid", 1.0);

        // Threshold line (-10%, dotted)
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, colorHighRgb, THICKNESS_30D_EWMA, "dotted", 0.9);
    }

    // =========================================================================
    // ROLLING SCORE LAYERS
    // =========================================================================

    private void drawRollingScoreLayer(StringBuilder svg,
                                       List<LocalDate> allDates,
                                       List<ChartDataRepository.RollingScoreData> rollingScores,
                                       double maxScore,
                                       int yOffset, int chartHeight,
                                       float barWidth, float barSpacing) {

        if (rollingScores == null || rollingScores.isEmpty() || maxScore <= 0) return;

        Map<LocalDate, ChartDataRepository.RollingScoreData> scoreMap = new HashMap<>();
        for (ChartDataRepository.RollingScoreData day : rollingScores) {
            scoreMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing / 2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            ChartDataRepository.RollingScoreData day = scoreMap.get(date);
            if (day != null) {
                float lowHeight = (float) (chartHeight * (day.low / maxScore));
                float moderateHeight = (float) (chartHeight * (day.moderate / maxScore));
                float highHeight = (float) (chartHeight * (day.high / maxScore));

                float currentY = yBottom;

                if (lowHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, currentY - lowHeight, barWidth, lowHeight,
                            colorLowRgb));
                }

                if (moderateHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight, barWidth, moderateHeight,
                            colorModerateRgb));
                }

                if (highHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight - highHeight, barWidth, highHeight,
                            colorHighRgb));
                }
            }
        }
    }

    private void drawRollingTimeLayer(StringBuilder svg,
                                      List<LocalDate> allDates,
                                      List<ChartDataRepository.RollingTimeData> rollingTimes,
                                      double maxHours,
                                      int yOffset, int chartHeight,
                                      float barWidth, float barSpacing) {

        if (rollingTimes == null || rollingTimes.isEmpty() || maxHours <= 0) return;

        Map<LocalDate, ChartDataRepository.RollingTimeData> timeMap = new HashMap<>();
        for (ChartDataRepository.RollingTimeData day : rollingTimes) {
            timeMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing / 2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            ChartDataRepository.RollingTimeData day = timeMap.get(date);
            if (day != null) {
                double lowHours = day.lowSeconds / 3600.0;
                double moderateHours = day.moderateSeconds / 3600.0;
                double highHours = day.highSeconds / 3600.0;

                float lowHeight = (float) (chartHeight * (lowHours / maxHours));
                float moderateHeight = (float) (chartHeight * (moderateHours / maxHours));
                float highHeight = (float) (chartHeight * (highHours / maxHours));

                float currentY = yBottom;

                if (lowHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, currentY - lowHeight, barWidth, lowHeight,
                            colorLowRgb));
                }

                if (moderateHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight, barWidth, moderateHeight,
                            colorModerateRgb));
                }

                if (highHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight - highHeight, barWidth, highHeight,
                            colorHighRgb));
                }
            }
        }
    }

    // =========================================================================
    // ACWR DRAWING METHODS
    // =========================================================================

    private void drawAcwrZones(StringBuilder svg, int yOffset, int chartHeight) {
        int yBottom = yOffset + chartHeight;

        float y0_8 = yBottom - (float) (chartHeight * (0.8 / ACWR_MAX_VALUE));
        float y1_3 = yBottom - (float) (chartHeight * (1.3 / ACWR_MAX_VALUE));

        y0_8 = Math.max(yOffset, Math.min(yBottom, y0_8));
        y1_3 = Math.max(yOffset, Math.min(yBottom, y1_3));

        float topBoundary = Math.min(y0_8, y1_3);
        float bottomBoundary = Math.max(y0_8, y1_3);
        float zoneHeight = bottomBoundary - topBoundary;

        if (zoneHeight > 0) {
            // Use 30% opacity for the background
            float opacity = 0.3f;

            svg.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%.1f\" width=\"%d\" height=\"%.1f\" fill=\"%s\" fill-opacity=\"%.1f\"/>\n",
                    marginLeft, topBoundary, chartAreaWidth, zoneHeight,
                    blueColorRgb, opacity));

            // Draw the boundary lines
            drawStyledLine(svg, marginLeft, topBoundary, chartWidth - marginRight, topBoundary,
                    blueColorRgb, ACWR_TRIMP_THICKNESS, null);
            drawStyledLine(svg, marginLeft, bottomBoundary, chartWidth - marginRight, bottomBoundary,
                    blueColorRgb, ACWR_TRIMP_THICKNESS, null);

            // Zone labels
            int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

            float upperZoneCenter = yOffset + (topBoundary - yOffset) / 2;
            float middleZoneCenter = topBoundary + zoneHeight / 2;
            float lowerZoneCenter = bottomBoundary + (yBottom - bottomBoundary) / 2;
            float textX = marginLeft + chartAreaWidth / 2;

            float textY = upperZoneCenter + fontSize / 3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"middle\">high / injury risk</text>\n",
                    textX, textY, fontSize, colorTextRgb));

            textY = middleZoneCenter + fontSize / 3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"middle\">sweet spot</text>\n",
                    textX, textY, fontSize, colorTextRgb));

            textY = lowerZoneCenter + fontSize / 3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"middle\">low / under-training</text>\n",
                    textX, textY, fontSize, colorTextRgb));
        }
    }

    private void drawAcwrLineFromEwma(StringBuilder svg,
                                      List<LocalDate> allDates,
                                      Map<LocalDate, double[]> ewmaValues,
                                      int yOffset, int chartHeight,
                                      float baseX, float barWidth, float barSpacing,
                                      int yBottom, float pointSize) {

        Map<LocalDate, Double> acwrMap = new HashMap<>();
        for (Map.Entry<LocalDate, double[]> entry : ewmaValues.entrySet()) {
            double[] values = entry.getValue();
            if (values != null && values.length > 2) {
                double acwr = values[2];
                if (acwr > 0) {
                    acwrMap.put(entry.getKey(), acwr);
                }
            }
        }

        if (acwrMap.isEmpty()) {
            return;
        }

        // Use fixed range from 0 to 2.5 to match background zones
        double minAcwr = 0.0;
        double maxAcwr = 2.5;
        double acwrRange = maxAcwr - minAcwr;

        // Draw line
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = baseX + (i * (barWidth + barSpacing));

            Double acwr = acwrMap.get(date);
            if (acwr != null) {
                float y = yBottom - (float) (chartHeight * ((acwr - minAcwr) / acwrRange));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    drawStyledLine(svg, prevX, prevY, currentX, y, blueColorRgb,
                            ACWR_TRIMP_THICKNESS, null);
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw points (circles) at each data point
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = baseX + (i * (barWidth + barSpacing));

            Double acwr = acwrMap.get(date);
            if (acwr != null) {
                float y = yBottom - (float) (chartHeight * ((acwr - minAcwr) / acwrRange));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\"/>\n",
                        currentX, y, pointSize, blueColorRgb));
            }
        }
    }

    // =========================================================================
    // EWMA LINES
    // =========================================================================

    private void drawTrimpEwmaLines(StringBuilder svg,
                                    List<LocalDate> allDates,
                                    Map<LocalDate, double[]> ewmaValues,
                                    int yOffset, int chartHeight,
                                    float barWidth, float barSpacing,
                                    float pointSize,
                                    double maxTrimpScore,
                                    double maxEwmaValue,
                                    LayerStates layerStates) {

        if (ewmaValues == null || ewmaValues.isEmpty()) {
            return;
        }

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Draw 30-day EWMA line (solid)
        drawEwmaLine(svg, allDates, ewmaValues, 1,
                yOffset, chartHeight, x, barWidth, barSpacing,
                yBottom, maxEwmaValue, colorTextRgb, THICKNESS_30D_EWMA, null, pointSize, false);

        // Draw 7-day EWMA line (dashed)
        drawEwmaLine(svg, allDates, ewmaValues, 0,
                yOffset, chartHeight, x, barWidth, barSpacing,
                yBottom, maxEwmaValue, colorTextRgb, THICKNESS_30D_EWMA, DASH_PATTERN_LARGE, pointSize, false);

        // Draw ACWR line
        drawAcwrLineFromEwma(svg, allDates, ewmaValues,
                yOffset, chartHeight, x, barWidth, barSpacing,
                yBottom, pointSize);
    }

    private void drawEwmaLine(StringBuilder svg,
                              List<LocalDate> allDates,
                              Map<LocalDate, double[]> ewmaValues,
                              int valueIndex,
                              int yOffset, int chartHeight,
                              float baseX, float barWidth, float barSpacing,
                              int yBottom, double maxValue,
                              String colorRgb, int strokeWidth, String dashPattern,
                              float pointSize, boolean drawPoints) {

        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = baseX + (i * (barWidth + barSpacing));

            double[] values = ewmaValues.get(date);
            if (values != null && values.length > valueIndex) {
                double value = values[valueIndex];
                if (value > 0) {
                    float y = yBottom - (float) (chartHeight * (value / maxValue));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    if (prevX != null && prevY != null && prevDate != null) {
                        drawStyledLine(svg, prevX, prevY, currentX, y, colorRgb, strokeWidth, dashPattern);
                    }

                    prevX = currentX;
                    prevY = y;
                    prevDate = date;

                    if (drawPoints) {
                        svg.append(String.format(Locale.US,
                                "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\"/>\n",
                                currentX, y, pointSize, colorRgb));
                    }
                } else {
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                }
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }
    }

    // =========================================================================
    // POLARIZED LINES
    // =========================================================================

    private void drawPolarizedLine(StringBuilder svg,
                                   List<LocalDate> allDates,
                                   List<PolarizedPoint> polarizedScoreData,
                                   List<PolarizedPoint> lowAchievementData,
                                   List<PolarizedPoint> moderateAchievementData,
                                   List<PolarizedPoint> highAchievementData,
                                   int yOffset, int chartHeight,
                                   float barWidth, float barSpacing,
                                   float pointSize) {

        drawPolarizedMetricLine(svg, allDates, polarizedScoreData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "score", true);

        drawPolarizedMetricLine(svg, allDates, lowAchievementData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "low", true);

        drawPolarizedMetricLine(svg, allDates, moderateAchievementData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "moderate", true);

        drawPolarizedMetricLine(svg, allDates, highAchievementData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "high", true);
    }

    private void drawPolarizedMetricLine(StringBuilder svg,
                                         List<LocalDate> allDates,
                                         List<PolarizedPoint> data,
                                         int yOffset, int chartHeight,
                                         float barWidth, float barSpacing,
                                         float pointSize,
                                         String lineType,
                                         boolean drawPoints) {
        if (data == null || data.size() < 2) return;

        String lineColor;
        if ("score".equals(lineType)) {
            lineColor = blueColorRgb;
        } else if ("low".equals(lineType)) {
            lineColor = colorLowRgb;
        } else if ("moderate".equals(lineType)) {
            lineColor = colorModerateRgb;
        } else {
            lineColor = colorHighRgb;
        }

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Draw lines
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            PolarizedPoint point = (i < data.size()) ? data.get(i) : null;

            if (point != null) {
                float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    String dashPattern = "score".equals(lineType) ? null : DASH_PATTERN_MEDIUM;
                    drawStyledLine(svg, prevX, prevY, currentX, y, lineColor, 2, dashPattern);
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw points
        if (drawPoints) {
            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float baseX = x + (i * (barWidth + barSpacing));

                // Apply horizontal offset for zone achievement lines (not for score line)
                float offsetX = 0;
                if (!"score".equals(lineType)) {
                    if ("low".equals(lineType)) {
                        offsetX = -pointSize;      // Low zone: shift left
                    } else if ("moderate".equals(lineType)) {
                        offsetX = 0;               // Moderate zone: centered
                    } else {
                        offsetX = pointSize;       // High zone: shift right
                    }
                }
                float currentX = baseX + offsetX;

                PolarizedPoint point = (i < data.size()) ? data.get(i) : null;
                if (point != null) {
                    float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    if ("score".equals(lineType)) {
                        // Blue score points: no stroke
                        svg.append(String.format(Locale.US,
                                "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\"/>\n",
                                currentX, y, pointSize, lineColor));
                    } else {
                        // Colored zone points: with background-colored stroke for visibility
                        svg.append(String.format(Locale.US,
                                "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\" stroke=\"%s\" stroke-width=\"2.5\"/>\n",
                                currentX, y, pointSize, lineColor, colorSurfaceRgb));
                    }
                }
            }
        }
    }

    private void drawRollingPolarizedLine(StringBuilder svg,
                                          List<LocalDate> allDates,
                                          List<PolarizedPoint> data,
                                          int yOffset, int chartHeight,
                                          float barWidth, float barSpacing,
                                          float pointSize) {
        if (data == null || data.size() < 2) return;

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            PolarizedPoint point = (i < data.size()) ? data.get(i) : null;

            if (point != null) {
                float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    drawStyledLine(svg, prevX, prevY, currentX, y, blueColorRgb, 4, null);
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            PolarizedPoint point = (i < data.size()) ? data.get(i) : null;
            if (point != null) {
                float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\"/>\n",
                        currentX, y, pointSize, blueColorRgb));
            }
        }
    }

    private void drawRollingZoneAchievementLines(StringBuilder svg,
                                                 List<LocalDate> allDates,
                                                 Map<LocalDate, double[]> rollingZoneAchievements,
                                                 int yOffset, int chartHeight,
                                                 float barWidth, float barSpacing,
                                                 float pointSize,
                                                 double targetLow,
                                                 double targetModerate,
                                                 double targetHigh) {

        if (rollingZoneAchievements == null || rollingZoneAchievements.isEmpty()) return;

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;
        float zonePointSize = pointSize;

        // Draw lines for each zone
        for (int zone = 0; zone < 3; zone++) {
            String lineColor;
            switch (zone) {
                case 0: lineColor = colorLowRgb; break;
                case 1: lineColor = colorModerateRgb; break;
                default: lineColor = colorHighRgb; break;
            }

            Float prevX = null;
            Float prevY = null;
            LocalDate prevDate = null;

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                double[] achievements = rollingZoneAchievements.get(date);

                if (achievements == null || achievements.length < 3) {
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                    continue;
                }

                double achievementValue = (zone == 0) ? achievements[0] :
                        (zone == 1) ? achievements[1] : achievements[2];

                float y = yBottom - (float) (chartHeight * (achievementValue / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    drawStyledLine(svg, prevX, prevY, currentX, y, lineColor, 4, DASH_PATTERN_MEDIUM);
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            }
        }

        // Draw points for each zone
        for (int zone = 0; zone < 3; zone++) {
            String pointColor;
            switch (zone) {
                case 0: pointColor = colorLowRgb; break;
                case 1: pointColor = colorModerateRgb; break;
                default: pointColor = colorHighRgb; break;
            }

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float baseX = x + (i * (barWidth + barSpacing));

                // Apply horizontal offset based on zone
                float offsetX;
                if (zone == 0) {
                    offsetX = -pointSize;      // Low zone: shift left
                } else if (zone == 1) {
                    offsetX = 0;               // Moderate zone: centered
                } else {
                    offsetX = pointSize;       // High zone: shift right
                }
                float currentX = baseX + offsetX;

                double[] achievements = rollingZoneAchievements.get(date);
                if (achievements == null || achievements.length < 3) continue;

                double achievementValue = (zone == 0) ? achievements[0] :
                        (zone == 1) ? achievements[1] : achievements[2];

                float y = yBottom - (float) (chartHeight * (achievementValue / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\" stroke=\"%s\" stroke-width=\"2.5\"/>\n",
                        currentX, y, zonePointSize, pointColor, colorSurfaceRgb));
            }
        }
    }

    // =========================================================================
    // AXIS AND GRID DRAWING
    // =========================================================================

    private void drawAxisLines(StringBuilder svg) {
        int axisThickness = Math.max(1, (int) (2 * zoomFactor));

        drawStyledLine(svg, marginLeft - 1, topChartTop, marginLeft - 1, topChartBottom,
                colorTextRgb, axisThickness, null);
        drawStyledLine(svg, chartWidth - marginRight + 1, topChartTop,
                chartWidth - marginRight + 1, topChartBottom,
                colorTextRgb, axisThickness, null);
        drawStyledLine(svg, marginLeft - 1, bottomChartTop, marginLeft - 1, bottomChartBottom,
                colorTextRgb, axisThickness, null);
        drawStyledLine(svg, chartWidth - marginRight + 1, bottomChartTop,
                chartWidth - marginRight + 1, bottomChartBottom,
                colorTextRgb, axisThickness, null);
        drawStyledLine(svg, marginLeft - 1, dateLabelsTop, chartWidth - marginRight + 1, dateLabelsTop,
                colorTextRgb, axisThickness, null);
    }

    private void drawFixedGridLines(StringBuilder svg) {
        for (int i = 1; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            drawStyledLine(svg, marginLeft, y, chartWidth - marginRight, y,
                    colorGridRgb, 1, DASH_PATTERN_MEDIUM);
        }

        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f);
            drawStyledLine(svg, marginLeft, y, chartWidth - marginRight, y,
                    colorGridRgb, 1, DASH_PATTERN_MEDIUM);
        }
    }

    private void drawTopGrid(StringBuilder svg, double maxTrimpScore) {
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int) (maxTrimpScore * i / 4);

            if (i > 0) {
                drawStyledLine(svg, marginLeft, y, chartWidth - marginRight, y,
                        colorGridRgb, 1, DASH_PATTERN_MEDIUM);
            }

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, colorTextRgb, value));
        }
    }

    // =========================================================================
    // LABEL DRAWING
    // =========================================================================

    private void drawTrimpTimeLabels(StringBuilder svg,
                                     List<ChartDataRepository.TrimpDayData> trimpData,
                                     int fontSize) {
        if (trimpData == null || trimpData.isEmpty()) return;

        double maxMinutes = 0;
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            double totalMinutes = (day.timeLowSeconds + day.timeModerateSeconds + day.timeHighSeconds) / 60.0;
            if (totalMinutes > maxMinutes) maxMinutes = totalMinutes;
        }

        if (maxMinutes <= 0) return;

        float yOffset = 15 * zoomFactor;
        float textBaselineOffset = fontSize / 3;

        float[] yPositions = new float[5]; // indices 1-4

        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f) + yOffset + textBaselineOffset;
            int minutes = (int) (maxMinutes * i / 4);
            yPositions[i] = y;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y, fontSize, colorTextRgb, minutes));
        }

        // Add "min" label between highest (i=4) and second-highest (i=3)
        float yBetween = (yPositions[4] + yPositions[3]) / 2;
        svg.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">min</text>\n",
                marginLeft - 8, yBetween, fontSize, colorTextRgb));
    }

    private void drawRollingTimeLabels(StringBuilder svg, double maxHours, int fontSize) {
        if (maxHours <= 0) return;

        float yOffset = 15 * zoomFactor;

        float[] yPositions = new float[5]; // indices 1-4

        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f) + yOffset;
            int hours = (int) (maxHours * i / 4);
            yPositions[i] = y;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, colorTextRgb, hours));
        }

        // Add "h" label between highest (i=4) and second-highest (i=3)
        float yBetween = (yPositions[4] + yPositions[3]) / 2;
        svg.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">h</text>\n",
                marginLeft - 8, yBetween + fontSize / 3, fontSize, colorTextRgb));
    }

    private void drawRollingScoreLabels(StringBuilder svg, double maxValue, int fontSize) {
        if (maxValue <= 0) return;

        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int) (maxValue * i / 4);

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"%s\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, colorTextRgb, value));
        }
    }

    private void drawVerticalDateLabels(StringBuilder svg,
                                        List<ChartDataRepository.TrimpDayData> data,
                                        int yOffset,
                                        float barWidth, float barSpacing,
                                        int labelStep) {
        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int y = yOffset + (int) (30 * zoomFactor);
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        List<Integer> labelIndices = new ArrayList<>();
        for (int i = 0; i < data.size(); i++) {
            if (i == data.size() - 1 || i % labelStep == 0) {
                labelIndices.add(i);
            }
        }

        if (labelIndices.size() >= 2) {
            int secondLastIndex = labelIndices.get(labelIndices.size() - 2);
            int lastIndex = labelIndices.get(labelIndices.size() - 1);

            float secondLastX = marginLeft + barSpacing / 2 + barWidth / 2 +
                    (secondLastIndex * (barWidth + barSpacing));
            float lastX = marginLeft + barSpacing / 2 + barWidth / 2 +
                    (lastIndex * (barWidth + barSpacing));

            float minSpacing = fontSize * 1.5f;

            if (lastX - secondLastX < minSpacing) {
                labelIndices.remove(labelIndices.size() - 2);
            }
        }

        for (int index : labelIndices) {
            float currentX = marginLeft + barSpacing / 2 + barWidth / 2 +
                    (index * (barWidth + barSpacing));
            ChartDataRepository.TrimpDayData day = data.get(index);

            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%d\" font-size=\"%d\" fill=\"%s\" " +
                            "text-anchor=\"start\" transform=\"rotate(90,%.1f,%d)\">%s</text>\n",
                    currentX, y, fontSize, colorTextRgb,
                    currentX, y, day.displayDate));
        }
    }

    // =========================================================================
    // BAR DRAWING METHODS
    // =========================================================================

    private void drawTopChartBars(StringBuilder svg,
                                  List<LocalDate> allDates,
                                  List<ChartDataRepository.TrimpDayData> trimpData,
                                  double maxTrimpScore,
                                  int yOffset, int chartHeight,
                                  float barWidth, float barSpacing) {
        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing / 2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            ChartDataRepository.TrimpDayData day = trimpMap.get(date);

            if (day != null) {
                float barHeight = (float) (chartHeight * day.totalTrimp / maxTrimpScore);
                float yBarTop = yBottom - barHeight;

                float totalScore = (float) (day.scoreLow + day.scoreModerate + day.scoreHigh);
                if (totalScore > 0) {
                    float lowHeight = barHeight * (float) day.scoreLow / totalScore;
                    float moderateHeight = barHeight * (float) day.scoreModerate / totalScore;
                    float highHeight = barHeight * (float) day.scoreHigh / totalScore;

                    float currentY = yBarTop;

                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            x, currentY, barWidth, highHeight, colorHighRgb));
                    currentY += highHeight;

                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            x, currentY, barWidth, moderateHeight, colorModerateRgb));
                    currentY += moderateHeight;

                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                            x, currentY, barWidth, lowHeight, colorLowRgb));
                }
            }

            x += barWidth + barSpacing;
        }
    }

    private void drawBottomChartBars(StringBuilder svg,
                                     List<LocalDate> allDates,
                                     List<ChartDataRepository.TrimpDayData> trimpData,
                                     int yOffset, int chartHeight,
                                     float barWidth, float barSpacing) {
        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        double maxMinutes = 0;
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            double totalMinutes = (day.timeLowSeconds + day.timeModerateSeconds + day.timeHighSeconds) / 60.0;
            if (totalMinutes > maxMinutes) maxMinutes = totalMinutes;
        }

        if (maxMinutes <= 0) return;

        float x = marginLeft + barSpacing / 2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            ChartDataRepository.TrimpDayData day = trimpMap.get(date);

            if (day != null) {
                double lowMinutes = day.timeLowSeconds / 60.0;
                double moderateMinutes = day.timeModerateSeconds / 60.0;
                double highMinutes = day.timeHighSeconds / 60.0;
                double totalMinutes = lowMinutes + moderateMinutes + highMinutes;

                if (totalMinutes > 0) {
                    float lowHeight = (float) (chartHeight * (lowMinutes / maxMinutes));
                    float moderateHeight = (float) (chartHeight * (moderateMinutes / maxMinutes));
                    float highHeight = (float) (chartHeight * (highMinutes / maxMinutes));

                    float currentY = yBottom;

                    if (lowHeight > 0) {
                        svg.append(String.format(Locale.US,
                                "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                                x, currentY - lowHeight, barWidth, lowHeight,
                                colorLowRgb));
                    }

                    if (moderateHeight > 0) {
                        svg.append(String.format(Locale.US,
                                "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                                x, currentY - lowHeight - moderateHeight, barWidth, moderateHeight,
                                colorModerateRgb));
                    }

                    if (highHeight > 0) {
                        svg.append(String.format(Locale.US,
                                "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                                x, currentY - lowHeight - moderateHeight - highHeight, barWidth, highHeight,
                                colorHighRgb));
                    }
                }
            }

            x += barWidth + barSpacing;
        }
    }

    private void drawRhrLine(StringBuilder svg,
                             List<LocalDate> allDates,
                             List<ChartDataRepository.RhrDayData> rhrData,
                             int yOffset, int chartHeight,
                             float barWidth, float barSpacing,
                             float pointSize,
                             double[] range,
                             double average) {
        if (rhrData == null || rhrData.isEmpty()) return;

        Map<LocalDate, Integer> rhrMap = new HashMap<>();
        for (ChartDataRepository.RhrDayData day : rhrData) {
            rhrMap.put(day.date, day.rhrValue);
        }

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Draw average line
        float avgY = yBottom - (float) (chartHeight * ((average - min) / range_));
        avgY = Math.max(yOffset, Math.min(yBottom, avgY));

        drawStyledLine(svg, marginLeft, avgY, chartWidth - marginRight, avgY,
                rhrHrvColorRgb, THICKNESS_AVERAGE_LINE, null);

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Integer rhrValue = rhrMap.get(date);
            if (rhrValue != null) {
                float y = yBottom - (float) (chartHeight * ((rhrValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    drawStyledLine(svg, prevX, prevY, currentX, y, rhrHrvColorRgb,
                            THICKNESS_DAILY_VALUE, null);
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw filled circles
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Integer rhrValue = rhrMap.get(date);
            if (rhrValue != null) {
                float y = yBottom - (float) (chartHeight * ((rhrValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"%s\"/>\n",
                        currentX, y, pointSize * POINT_SIZE_MULTIPLIER, rhrHrvColorRgb));
            }
        }
    }

    private void drawHrvLine(StringBuilder svg,
                             List<LocalDate> allDates,
                             List<ChartDataRepository.HrvDayData> hrvData,
                             int yOffset, int chartHeight,
                             float barWidth, float barSpacing,
                             float pointSize,
                             double[] range,
                             double average) {
        if (hrvData == null || hrvData.isEmpty()) return;

        Map<LocalDate, Double> hrvMap = new HashMap<>();
        for (ChartDataRepository.HrvDayData day : hrvData) {
            hrvMap.put(day.date, day.hrvValue);
        }

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Draw average line
        float avgY = yBottom - (float) (chartHeight * ((average - min) / range_));
        avgY = Math.max(yOffset, Math.min(yBottom, avgY));

        drawStyledLine(svg, marginLeft, avgY, chartWidth - marginRight, avgY,
                colorTextRgb, THICKNESS_AVERAGE_LINE, null);

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double hrvValue = hrvMap.get(date);
            if (hrvValue != null) {
                float y = yBottom - (float) (chartHeight * ((hrvValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    drawStyledLine(svg, prevX, prevY, currentX, y, colorTextRgb,
                            THICKNESS_DAILY_VALUE, null);
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            } else {
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw filled squares
        float squareSize = pointSize * SQUARE_SIZE_MULTIPLIER;
        float halfSquare = squareSize / 2;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double hrvValue = hrvMap.get(date);
            if (hrvValue != null) {
                float y = yBottom - (float) (chartHeight * ((hrvValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"%s\"/>\n",
                        currentX - halfSquare, y - halfSquare, squareSize, squareSize,
                        colorTextRgb));
            }
        }
    }

    private void draw100PercentLine(StringBuilder svg, double maxRollingValue) {
        if (maxRollingValue <= 0) return;

        if (100 > maxRollingValue) {
            return;
        }

        float y100 = topChartTop + (float) (topChartHeight * (1 - 100.0 / maxRollingValue));
        y100 = Math.max(topChartTop, Math.min(topChartBottom, y100));

        int lineThickness = Math.max(6, (int) (8 * zoomFactor));
        String redColor = "rgb(255,0,0)";

        drawStyledLine(svg, marginLeft, y100, chartWidth - marginRight, y100,
                redColor, lineThickness, null);
    }

    private void drawPaiTimeLine(StringBuilder svg, double targetHours, double maxHours) {
        if (targetHours <= 0 || maxHours <= 0) return;

        if (targetHours > maxHours) return;

        float yTarget = bottomChartTop + (float) (bottomChartHeight * (1 - targetHours / maxHours));
        yTarget = Math.max(bottomChartTop, Math.min(bottomChartBottom, yTarget));

        int lineThickness = Math.max(4, (int) (5 * zoomFactor));
        String redColor = "rgb(255,0,0)";

        drawStyledLine(svg, marginLeft, yTarget, chartWidth - marginRight, yTarget,
                redColor, lineThickness, DASH_PATTERN_LARGE);
    }

    // =========================================================================
    // UTILITY METHODS
    // =========================================================================

    private int calculateLabelStep(int numBars, float barTotalWidth) {
        int minSpacing = (int) (MIN_LABEL_SPACING * zoomFactor);
        int maxLabels = chartAreaWidth / minSpacing;
        return Math.max(1, numBars / maxLabels);
    }

    private double calculatePaiTargetHours(List<ChartDataRepository.RollingScoreData> rollingScores,
                                           List<ChartDataRepository.RollingTimeData> rollingTimes) {
        if (rollingScores == null || rollingTimes == null ||
                rollingScores.isEmpty() || rollingTimes.isEmpty()) {
            return 0;
        }

        Map<LocalDate, Double> scoreMap = new HashMap<>();
        for (ChartDataRepository.RollingScoreData day : rollingScores) {
            scoreMap.put(day.date, day.total);
        }

        Map<LocalDate, Double> timeMap = new HashMap<>();
        for (ChartDataRepository.RollingTimeData day : rollingTimes) {
            timeMap.put(day.date, day.totalHours);
        }

        double totalPai = 0;
        double totalHours = 0;
        int daysWithBoth = 0;

        for (LocalDate date : scoreMap.keySet()) {
            Double hours = timeMap.get(date);
            Double pai = scoreMap.get(date);
            if (hours != null && pai != null && hours > 0 && pai > 0) {
                totalPai += pai;
                totalHours += hours;
                daysWithBoth++;
            }
        }

        if (daysWithBoth == 0 || totalHours == 0) {
            return 0;
        }

        double avgPaiPerHour = totalPai / totalHours;
        return 100.0 / avgPaiPerHour;
    }

    private SVG generateEmptyChart() {
        int fontSize = Math.max(14, (int) (chartWidth / 20 * zoomFactor));

        String svg = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                String.format(Locale.US,
                        "<svg width=\"%d\" height=\"%d\" xmlns=\"http://www.w3.org/2000/svg\">\n",
                        chartWidth, chartHeight) +
                "  <rect width=\"100%\" height=\"100%\" fill=\"transparent\"/>\n" +
                String.format(Locale.US,
                        "  <text x=\"%d\" y=\"%d\" font-size=\"%d\" fill=\"%s\" text-anchor=\"middle\">No data available</text>\n",
                        chartWidth / 2, chartHeight / 2, fontSize, colorTextRgb) +
                "</svg>";

        this.lastGeneratedSvgString = svg;

        try {
            return SVG.getFromString(svg);
        } catch (Exception e) {
            return null;
        }
    }

    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    public int getChartWidth() {
        return baseChartWidth;
    }
}