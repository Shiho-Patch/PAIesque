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
    private static final int THICKNESS_DAILY_VALUE = 2;        // Was 1
    private static final int THICKNESS_7D_EWMA = 5;            // Was 3
    private static final int THICKNESS_30D_EWMA = 5;           // Was 3
    private static final int ACWR_TRIMP_THICKNESS = 4;           // Original thickness for TRIMP
    private static final int ACWR_RHR_HRV_THICKNESS = 4;         // Thicker for RHR/HRV
    private static final int THICKNESS_AVERAGE_LINE = 3;       // Was 2

    // Point size multiplier
    private static final float POINT_SIZE_MULTIPLIER = 1.0f;   // 50% larger
    private static final float SQUARE_SIZE_MULTIPLIER = 2.0f;  // Was 2.0f

    // ACWR color
    private static final int ACWR_TRIMP_COLOR = 0x0000FF;  // Blue for TRIMP ACWR
    private static final int ACWR_RHR_HRV_COLOR = 0xFFA500;  // Orange for RHR/HRV ACWR

    // Base dimensions (at zoom factor 1.0)
    private final int baseChartWidth;
    private final int baseChartHeight;
    private final float zoomFactor;
    // Fixed blue color for ACWR and POLARIZED score lines
    private static final int BLUE_COLOR = 0x0000FF; // 0x2196F3;  // Material Blue 500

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

    // Colors from colors.xml and theme
    private final int colorLow;      // green
    private final int colorModerate; // yellow
    private final int colorHigh;     // red
    private final int colorText;
    private final int colorGrid;
    private final int colorSeparator;
    private final int colorSecondary; // For ACWR/POL line
    private final int rhrHrvColor;    // Theme primary color for RHR

    // Darker versions for zone lines (for better visibility on colored bars)
    private final int colorLowDark;
    private final int colorModerateDark;
    private final int colorHighDark;

    // Label constants
    private static final int MIN_LABEL_SPACING = 70;

    // Store last generated SVG string
    private String lastGeneratedSvgString;

    // Simple inner class to replace MetricsDayData for polarized lines
    // MADE PUBLIC for access from ChartViewController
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
        this.gapSize = (int) (40 * zoomFactor);  // Doubled gap

        // Available height after margins and gap
        int availableHeight = chartHeight - marginTop - marginBottom - gapSize;

        // Split remaining height equally (chart heights unchanged)
        this.topChartHeight = availableHeight / 2;
        this.bottomChartHeight = availableHeight / 2;

        // Calculate positions
        this.topChartTop = marginTop;
        this.topChartBottom = topChartTop + topChartHeight;
        this.bottomChartTop = topChartBottom + gapSize;  // Gap here
        this.bottomChartBottom = bottomChartTop + bottomChartHeight;

        // Date labels will be closer to bottom chart (automatically)
        this.dateLabelsTop = bottomChartBottom;

        this.chartAreaWidth = chartWidth - marginLeft - marginRight;

        // Get colors from theme
        TypedArray ta = context.obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary,
                com.google.android.material.R.attr.colorSecondary,
                com.google.android.material.R.attr.colorPrimary
        });

        colorText = ta.getColor(0, ContextCompat.getColor(context, R.color.text_primary));
        colorGrid = ta.getColor(1, ContextCompat.getColor(context, R.color.text_hint));
        colorSecondary = ta.getColor(2, ContextCompat.getColor(context, R.color.primaryColor));
        int colorPrimary = ta.getColor(3, ContextCompat.getColor(context, R.color.primaryColor));

        ta.recycle();

        colorLow = ContextCompat.getColor(context, R.color.green);
        colorModerate = ContextCompat.getColor(context, R.color.average_yellow);
        colorHigh = ContextCompat.getColor(context, R.color.high_red);
        colorSeparator = ContextCompat.getColor(context, R.color.text_secondary);

        // Create darker versions for better visibility on colored bars (60% darker)
        colorLowDark = darkenColor(colorLow, ZONE_LINE_DARKNESS_FACTOR);      // of original brightness
        colorModerateDark = darkenColor(colorModerate, ZONE_LINE_DARKNESS_FACTOR);
        colorHighDark = darkenColor(colorHigh, ZONE_LINE_DARKNESS_FACTOR);

        // Use primary color for RHR
        this.rhrHrvColor = colorPrimary;

        AppLogger.d(TAG, "Chart generator created with zoom factor: " + zoomFactor +
                ", gapSize=" + gapSize + ", topChartHeight=" + topChartHeight +
                ", bottomChartHeight=" + bottomChartHeight);
    }

    /**
     * Generate SVG with all layers
     */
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
            // Top chart - TRIMP bars
            if (trimpData != null && !trimpData.isEmpty() && maxTrimpScore > 0) {
                drawTopChartBars(svg, allDates, trimpData, maxTrimpScore,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing);

                // Bottom chart - time zones (in minutes)
                drawBottomChartBars(svg, allDates, trimpData,
                        bottomChartTop, bottomChartHeight, actualBarWidth, barSpacing);

                // Only draw TRIMP labels if RHR daily is NOT showing
                if (!layerStates.showRhrDaily) {
                    // Grid lines and labels
                    drawTopGrid(svg, maxTrimpScore);
                    drawTrimpTimeLabels(svg, trimpData,
                            Math.max(10, (int) (chartWidth / 30 * zoomFactor)));
                }
            }
        }

        // ========== LAYER 2: 7-DAY ROLLING CHART ==========
        if (layerStates.show7day) {
            if (rollingScores != null && !rollingScores.isEmpty() && maxRollingScore > 0) {
                // Top chart - Rolling scores
                drawRollingScoreLayer(svg, allDates, rollingScores, maxRollingScore,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing);

                // Draw 100% line if PAI method is selected (UPPER CHART - stays at top)
                if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
                    draw100PercentLine(svg, maxRollingScore);
                }

                // Bottom chart - Rolling times (in hours) - drawn FIRST in bottom chart
                if (rollingTimes != null && !rollingTimes.isEmpty() && maxRollingHours > 0) {
                    drawRollingTimeLayer(svg, allDates, rollingTimes, maxRollingHours,
                            bottomChartTop, bottomChartHeight, actualBarWidth, barSpacing);

                    // Only draw rolling time labels if RHR daily is NOT showing
                    if (!layerStates.showRhrDaily) {
                        drawRollingTimeLabels(svg, maxRollingHours,
                                Math.max(10, (int) (chartWidth / 30 * zoomFactor)));
                    }
                }

                // Draw PAI time correlation line AFTER the rolling time layer
                if (showPaiTimeLine && currentTrimpMethod == AppConstants.TrimpMethods.PAI &&
                        rollingTimes != null && !rollingTimes.isEmpty()) {
                    double targetHours = calculatePaiTargetHours(rollingScores, rollingTimes);
                    if (targetHours > 0) {
                        drawPaiTimeLine(svg, targetHours, maxRollingHours);
                    }
                }

                // Only draw score labels if RHR daily is NOT showing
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
            } else if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
                AppLogger.d(TAG, "Skipping EWMA lines for PAI method (PAI uses simple sum, not EWMA)");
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

        // ========== LAYER 4: RHR DAILY CHART ==========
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

        // ========== LAYER 5: RHR TRENDS CHART ==========
        if (layerStates.showRhrTrends) {
            if (rhrTrendData != null && !rhrTrendData.isEmpty() && rhrRange != null) {
                drawRhrTrends(svg, allDates, rhrTrendData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize, rhrRange);
            }
        }

        // ========== LAYER 6: HRV DAILY CHART ==========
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

        // ========== LAYER 7: HRV TRENDS CHART ==========
        if (layerStates.showHrvTrends) {
            if (hrvTrendData != null && !hrvTrendData.isEmpty() && hrvRange != null) {
                drawHrvTrends(svg, allDates, hrvTrendData,
                        topChartTop, topChartHeight, actualBarWidth, barSpacing, pointSize, hrvRange);
            }
        }

        // ========== DATE LABELS (drawn once per chart) ==========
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

    /**
     * Helper method to draw a single trend line
     * @param dataIndex 0=daily, 1=7d EWMA, 2=30d EWMA, 3=ACWR
     * @param transform Transformation to apply to the value
     */
    private void drawTrendLine(StringBuilder svg,
                               List<LocalDate> allDates,
                               Map<LocalDate, double[]> trendData,
                               int dataIndex,
                               int yOffset, int chartHeight,
                               float baseX, float barWidth, float barSpacing,
                               double range_, int yBottom, double min,
                               int color, int strokeWidth, String lineStyle,
                               double transform) {

        Float prevX = null;
        Float prevY = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = baseX + (i * (barWidth + barSpacing));

            double[] values = trendData.get(date);

            // Check if values exist and dataIndex is valid
            if (values != null && values.length > dataIndex) {
                double value = values[dataIndex];

                // Apply transformation if specified
                if (transform != 1.0) {
                    if (transform > 1.0) {
                        // Addition (e.g., +5 bpm for RHR)
                        value = value + (transform - 1.0);
                    } else if (transform < 1.0 && transform > 0) {
                        // Multiplication (e.g., *0.9 for HRV 10% below)
                        value = value * transform;
                    }
                }

                // Only draw if value exists and is valid
                if (value > 0 || dataIndex == 3) { // ACWR can be <1 but >0
                    float y = yBottom - (float)(chartHeight * ((value - min) / range_));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    // Draw line if we have previous point
                    // For grouped data, we want to connect all points regardless of date gaps
                    if (prevX != null && prevY != null) {
                        String dashPattern = "";
                        if ("dotted".equals(lineStyle)) {
                            dashPattern = " stroke-dasharray=\"2,4\"";
                        } else if ("dashed".equals(lineStyle)) {
                            dashPattern = " stroke-dasharray=\"8,6\"";
                        }

                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"%s/>\n",
                                prevX, prevY, currentX, y, color & 0xFFFFFF, strokeWidth, dashPattern));
                    }

                    prevX = currentX;
                    prevY = y;
                } else {
                    // Value exists but is invalid - break the line
                    prevX = null;
                    prevY = null;
                }
            } else {
                // No data for this date - break the line (creates gap)
                prevX = null;
                prevY = null;
            }
        }
    }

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

        // Draw left side labels (only for daily charts)
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));
        for (int i = 0; i <= 4; i++) {
            float y = yOffset + (chartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));
            if (value == 0 && min == 0) continue;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, rhrHrvColor & 0xFFFFFF, value));
        }

        // Draw lines between points (thin solid line)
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
                        // REMOVE THE CONSECUTIVE-DAY CHECK
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                                prevX, prevY, currentX, y, rhrHrvColor & 0xFFFFFF, THICKNESS_DAILY_VALUE));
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

        // Draw circles for daily values (unchanged)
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
                            "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, y, pointSize * POINT_SIZE_MULTIPLIER, rhrHrvColor & 0xFFFFFF));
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

        // DEBUG: Log sample of trend data
        AppLogger.d(TAG, "=== RHR Trend Data Sample ===");
        int sampleCount = 0;
        for (Map.Entry<LocalDate, double[]> entry : trendData.entrySet()) {
            if (sampleCount < 5) {
                double[] values = entry.getValue();
                if (values != null) {
                    AppLogger.d(TAG, String.format("%s: daily=%.1f, 7d=%.1f, 30d=%.1f, acwr=%.2f",
                            entry.getKey(),
                            values.length > 0 ? values[0] : -1,
                            values.length > 1 ? values[1] : -1,
                            values.length > 2 ? values[2] : -1,
                            values.length > 3 ? values[3] : -1));
                } else {
                    AppLogger.d(TAG, entry.getKey() + ": null");
                }
                sampleCount++;
            } else {
                break;
            }
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Index 1: 7d EWMA (thick dotted)
        drawTrendLine(svg, allDates, trendData, 1, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, ACWR_RHR_HRV_COLOR, THICKNESS_30D_EWMA, "dashed", 1.0);

        // Index 2: 30d EWMA (thick dashed) - the baseline
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, ACWR_RHR_HRV_COLOR, THICKNESS_30D_EWMA, "solid", 1.0);

        // Threshold line at 30d EWMA + 5 bpm (using same data index 2)
        // transform = 6.0 means: value + (6.0 - 1.0) = value + 5
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, colorHigh, THICKNESS_30D_EWMA, "dotted", 6.0);
    }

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

        // Draw right side labels (only for daily charts)
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));
        for (int i = 0; i <= 4; i++) {
            float y = yOffset + (chartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));
            if (value == 0 && min == 0) continue;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"start\">%d</text>\n",
                    chartWidth - marginRight + 8, y + fontSize / 3, fontSize, colorText & 0xFFFFFF, value));
        }

        // Draw lines between points (thin solid line)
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
                        // REMOVE THE CONSECUTIVE-DAY CHECK
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                                prevX, prevY, currentX, y, colorText & 0xFFFFFF, THICKNESS_DAILY_VALUE));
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

        // Draw squares for daily values (unchanged)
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
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX - halfSquare, y - halfSquare, squareSize, squareSize,
                            colorText & 0xFFFFFF));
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

        // DEBUG: Log sample of trend data
        AppLogger.d(TAG, "=== HRV Trend Data Sample ===");
        int sampleCount = 0;
        for (Map.Entry<LocalDate, double[]> entry : trendData.entrySet()) {
            if (sampleCount < 5) {
                double[] values = entry.getValue();
                if (values != null) {
                    AppLogger.d(TAG, String.format("%s: daily=%.1f, 7d=%.1f, 30d=%.1f, acwr=%.2f",
                            entry.getKey(),
                            values.length > 0 ? values[0] : -1,
                            values.length > 1 ? values[1] : -1,
                            values.length > 2 ? values[2] : -1,
                            values.length > 3 ? values[3] : -1));
                } else {
                    AppLogger.d(TAG, entry.getKey() + ": null");
                }
                sampleCount++;
            } else {
                break;
            }
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Index 1: 7d EWMA (thick dotted)
        drawTrendLine(svg, allDates, trendData, 1, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, ACWR_RHR_HRV_COLOR, THICKNESS_30D_EWMA, "dashed", 1.0);

        // Index 2: 30d EWMA (thick dashed) - the baseline
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, ACWR_RHR_HRV_COLOR, THICKNESS_30D_EWMA, "solid", 1.0);

        // Threshold line at 30d EWMA * 0.9 (10% below)
        // transform = 0.9 means: value * 0.9
        drawTrendLine(svg, allDates, trendData, 2, yOffset, chartHeight, x, barWidth, barSpacing,
                range_, yBottom, min, colorHigh, THICKNESS_30D_EWMA, "dotted", 0.9);
    }

    /**
     * Draw ROLLING score layer (upper chart) - colored zones only, no gray bar
     */
    private void drawRollingScoreLayer(StringBuilder svg,
                                       List<LocalDate> allDates,
                                       List<ChartDataRepository.RollingScoreData> rollingScores,
                                       double maxScore,
                                       int yOffset, int chartHeight,
                                       float barWidth, float barSpacing) {

        if (rollingScores == null || rollingScores.isEmpty() || maxScore <= 0) return;

        // Create map for quick lookup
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
                // Calculate zone heights (stacked from bottom)
                float lowHeight = (float) (chartHeight * (day.low / maxScore));
                float moderateHeight = (float) (chartHeight * (day.moderate / maxScore));
                float highHeight = (float) (chartHeight * (day.high / maxScore));

                // Start from bottom
                float currentY = yBottom;

                // LOW zone (bottom) - green
                if (lowHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, currentY - lowHeight, barWidth, lowHeight,
                            colorLow & 0xFFFFFF));
                }

                // MODERATE zone (middle) - yellow
                if (moderateHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight, barWidth, moderateHeight,
                            colorModerate & 0xFFFFFF));
                }

                // HIGH zone (top) - red
                if (highHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight - highHeight, barWidth, highHeight,
                            colorHigh & 0xFFFFFF));
                }
            }
            // If no data for this date, draw nothing (empty space)
        }
    }

    /**
     * Draw TRIMP time labels on left side (minutes) - for bottom chart
     * Shows 4 labels at 25%, 50%, 75%, and 100% of max minutes
     * 0 is not shown (matches top chart behavior)
     */
    private void drawTrimpTimeLabels(StringBuilder svg,
                                     List<ChartDataRepository.TrimpDayData> trimpData,
                                     int fontSize) {
        if (trimpData == null || trimpData.isEmpty()) return;

        // Find max total minutes in the dataset
        double maxMinutes = 0;
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            double totalMinutes = (day.timeLowSeconds + day.timeModerateSeconds + day.timeHighSeconds) / 60.0;
            if (totalMinutes > maxMinutes) maxMinutes = totalMinutes;
        }

        if (maxMinutes <= 0) return;

        AppLogger.d(TAG, "drawTrimpTimeLabels: maxMinutes=" + maxMinutes);

        // Add offset to move labels down (15 pixels at zoom 1.0) - same as rolling time labels
        float yOffset = 15 * zoomFactor;

        // Small offset for text baseline
        float textBaselineOffset = fontSize / 3;

        // Show 4 labels at 25%, 50%, 75%, 100%
        for (int i = 1; i <= 4; i++) {
            // Calculate y-position: i=4 at top, i=1 near bottom
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f) + yOffset + textBaselineOffset;

            // Calculate minutes as percentage of max
            int minutes = (int) (maxMinutes * i / 4);

            AppLogger.d(TAG, "drawTrimpTimeLabels: label=" + minutes);

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y, fontSize, colorText & 0xFFFFFF, minutes));
        }
    }

    /**
     * Draw ROLLING time layer (bottom chart) - time in hours
     */
    private void drawRollingTimeLayer(StringBuilder svg,
                                      List<LocalDate> allDates,
                                      List<ChartDataRepository.RollingTimeData> rollingTimes,
                                      double maxHours,
                                      int yOffset, int chartHeight,
                                      float barWidth, float barSpacing) {

        if (rollingTimes == null || rollingTimes.isEmpty() || maxHours <= 0) return;

        // Create map for quick lookup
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
                // Convert seconds to hours for height calculation
                double lowHours = day.lowSeconds / 3600.0;
                double moderateHours = day.moderateSeconds / 3600.0;
                double highHours = day.highSeconds / 3600.0;

                // Calculate zone heights
                float lowHeight = (float) (chartHeight * (lowHours / maxHours));
                float moderateHeight = (float) (chartHeight * (moderateHours / maxHours));
                float highHeight = (float) (chartHeight * (highHours / maxHours));

                // Start from bottom
                float currentY = yBottom;

                // LOW zone (bottom) - green
                if (lowHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, currentY - lowHeight, barWidth, lowHeight,
                            colorLow & 0xFFFFFF));
                }

                // MODERATE zone (middle) - yellow
                if (moderateHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight, barWidth, moderateHeight,
                            colorModerate & 0xFFFFFF));
                }

                // HIGH zone (top) - red
                if (highHeight > 0) {
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, currentY - lowHeight - moderateHeight - highHeight, barWidth, highHeight,
                            colorHigh & 0xFFFFFF));
                }
            }
            // If no data for this date, draw nothing (empty space)
        }
    }

    /**
     * Draw three zone percentage lines (low%, moderate%, high%) for 7-day rolling mode
     * Now with proper gap handling:
     * - If day has no data (day == null) -> break ALL lines (create gap)
     * - If day has data -> draw points for all zones (even if 0%)
     */
    private void drawRollingZonePercentageLines(StringBuilder svg,
                                                List<LocalDate> allDates,
                                                List<ChartDataRepository.RollingTimeData> rollingTimes,
                                                int yOffset, int chartHeight,
                                                float barWidth, float barSpacing,
                                                float pointSize,
                                                double targetLow,
                                                double targetModerate,
                                                double targetHigh) {
        if (rollingTimes == null || rollingTimes.isEmpty()) return;

        AppLogger.d(TAG, "=== drawRollingZonePercentageLines: targets - low=" + targetLow +
                ", mod=" + targetModerate + ", high=" + targetHigh);

        // Create map for quick lookup
        Map<LocalDate, ChartDataRepository.RollingTimeData> timeMap = new HashMap<>();
        for (ChartDataRepository.RollingTimeData day : rollingTimes) {
            timeMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Smaller points for zone lines (2/3 of original size)
        float zonePointSize = pointSize * 2 / 3;

        // Dash pattern for all zone lines (same pattern)
        String dashPattern = "5,3";

        // ========== FIRST PASS: Draw lines (dashed, double thickness, dark colors) ==========
        for (int zone = 0; zone < 3; zone++) {
            int lineColor;
            double targetForZone;
            String zoneName;

            switch (zone) {
                case 0:
                    lineColor = colorLowDark & 0xFFFFFF;
                    targetForZone = targetLow;
                    zoneName = "LOW";
                    break;
                case 1:
                    lineColor = colorModerateDark & 0xFFFFFF;
                    targetForZone = targetModerate;
                    zoneName = "MODERATE";
                    break;
                default:
                    lineColor = colorHighDark & 0xFFFFFF;
                    targetForZone = targetHigh;
                    zoneName = "HIGH";
                    break;
            }

            Float prevX = null;
            Float prevY = null;
            LocalDate prevDate = null;

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                ChartDataRepository.RollingTimeData day = timeMap.get(date);

                // CRITICAL FIX: Check if day has ANY data
                if (day == null) {
                    // No data for this date - break ALL lines
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                    continue;
                }

                double totalSeconds = day.lowSeconds + day.moderateSeconds + day.highSeconds;
                if (totalSeconds > 0) {
                    double actualPercentage = 0;
                    switch (zone) {
                        case 0:
                            actualPercentage = (day.lowSeconds / totalSeconds) * 100;
                            break;
                        case 1:
                            actualPercentage = (day.moderateSeconds / totalSeconds) * 100;
                            break;
                        case 2:
                            actualPercentage = (day.highSeconds / totalSeconds) * 100;
                            break;
                    }

                    // Bidirectional proportional scaling
                    double displayedValue;
                    if (actualPercentage <= targetForZone) {
                        displayedValue = (actualPercentage / targetForZone) * 100;
                    } else {
                        double excess = actualPercentage - targetForZone;
                        double maxExcess = 100 - targetForZone;
                        displayedValue = 100 - (excess / maxExcess) * 100;
                    }
                    displayedValue = Math.max(0, Math.min(100, displayedValue));

                    float y = yBottom - (float) (chartHeight * (displayedValue / 100.0));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    if (prevX != null && prevY != null && prevDate != null) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"4\" stroke-dasharray=\"%s\"/>\n",
                                prevX, prevY, currentX, y, lineColor, dashPattern));
                    }

                    prevX = currentX;
                    prevY = y;
                    prevDate = date;
                } else {
                    // Total seconds = 0 - break the line
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                }
            }
        }

        // ========== SECOND PASS: Draw points (unchanged) ==========
        for (int zone = 0; zone < 3; zone++) {
            int pointColor;
            double targetForZone;

            switch (zone) {
                case 0:
                    pointColor = colorLowDark & 0xFFFFFF;
                    targetForZone = targetLow;
                    break;
                case 1:
                    pointColor = colorModerateDark & 0xFFFFFF;
                    targetForZone = targetModerate;
                    break;
                default:
                    pointColor = colorHighDark & 0xFFFFFF;
                    targetForZone = targetHigh;
                    break;
            }

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                ChartDataRepository.RollingTimeData day = timeMap.get(date);
                if (day == null) continue; // Skip if no data

                double totalSeconds = day.lowSeconds + day.moderateSeconds + day.highSeconds;
                if (totalSeconds > 0) {
                    double actualPercentage = 0;
                    switch (zone) {
                        case 0:
                            actualPercentage = (day.lowSeconds / totalSeconds) * 100;
                            break;
                        case 1:
                            actualPercentage = (day.moderateSeconds / totalSeconds) * 100;
                            break;
                        case 2:
                            actualPercentage = (day.highSeconds / totalSeconds) * 100;
                            break;
                    }

                    double displayedValue;
                    if (actualPercentage <= targetForZone) {
                        displayedValue = (actualPercentage / targetForZone) * 100;
                    } else {
                        double excess = actualPercentage - targetForZone;
                        double maxExcess = 100 - targetForZone;
                        displayedValue = 100 - (excess / maxExcess) * 100;
                    }
                    displayedValue = Math.max(0, Math.min(100, displayedValue));

                    float y = yBottom - (float) (chartHeight * (displayedValue / 100.0));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    svg.append(String.format(Locale.US,
                            "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, y, zonePointSize, pointColor));
                }
            }
        }
    }

    /**
     * Draw axis lines for both charts
     */
    private void drawAxisLines(StringBuilder svg) {
        int axisThickness = Math.max(1, (int) (2 * zoomFactor));

        // Left axis line (top chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, topChartTop,
                marginLeft - 1, topChartBottom,
                colorText & 0xFFFFFF, axisThickness));

        // Right axis line (top chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                chartWidth - marginRight + 1, topChartTop,
                chartWidth - marginRight + 1, topChartBottom,
                colorText & 0xFFFFFF, axisThickness));

        // Left axis line (bottom chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, bottomChartTop,
                marginLeft - 1, bottomChartBottom,
                colorText & 0xFFFFFF, axisThickness));

        // Right axis line (bottom chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                chartWidth - marginRight + 1, bottomChartTop,
                chartWidth - marginRight + 1, bottomChartBottom,
                colorText & 0xFFFFFF, axisThickness));

        // Bottom axis line (x-axis)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, dateLabelsTop,
                chartWidth - marginRight + 1, dateLabelsTop,
                colorText & 0xFFFFFF, axisThickness));
    }

    /**
     * Draw the line at value 100 on top chart (ROLLING layer)
     * Only drawn if 100 is within the visible range of the y-axis
     */
    private void draw100PercentLine(StringBuilder svg, double maxRollingValue) {
        if (maxRollingValue <= 0) return;

        // Only draw if 100 is within the visible range
        if (100 > maxRollingValue) {
            AppLogger.d(TAG, "100% line not drawn - target above max value (" + maxRollingValue + ")");
            return;
        }

        // Calculate y-position for value 100
        float y100 = topChartTop + (float) (topChartHeight * (1 - 100.0 / maxRollingValue));

        // Ensure within chart bounds (though we already know it's within range)
        y100 = Math.max(topChartTop, Math.min(topChartBottom, y100));

        // Very thick line: 8px base, scales with zoom
        int lineThickness = Math.max(6, (int) (8 * zoomFactor));

        // Use bright red for maximum visibility
        int lineColor = 0xFF0000;  // Pure red

        // Simple solid line (no dash) for maximum visibility
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft, y100, chartWidth - marginRight, y100,
                lineColor, lineThickness));
    }

    /**
     * Draw top chart grid and labels (TRIMP layer)
     */
    private void drawTopGrid(StringBuilder svg, double maxTrimpScore) {
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        // Show all 5 positions including 0
        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int) (maxTrimpScore * i / 4);

            // Draw grid line for all except 0 to avoid cluttering the axis line
            if (i > 0) {
                svg.append(String.format(Locale.US,
                        "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"1\" stroke-dasharray=\"5,3\"/>\n",
                        marginLeft, y, chartWidth - marginRight, y, colorGrid & 0xFFFFFF));
            }

            // Draw label for all values
            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, colorText & 0xFFFFFF, value));
        }
    }

    /**
     * Draw ACWR zones
     */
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
            // Semi-transparent green background (40% opacity)
            int greenBackground = (colorLow & 0xFFFFFF) | 0x66000000;
            svg.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%.1f\" width=\"%d\" height=\"%.1f\" fill=\"#%08X\"/>\n",
                    marginLeft, topBoundary, chartAreaWidth, zoneHeight,
                    greenBackground));

            // Draw the boundary lines in blue with same thickness as ACWR line
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                    marginLeft, topBoundary, chartWidth - marginRight, topBoundary,
                    BLUE_COLOR, ACWR_TRIMP_THICKNESS));

            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                    marginLeft, bottomBoundary, chartWidth - marginRight, bottomBoundary,
                    BLUE_COLOR, ACWR_TRIMP_THICKNESS));

            // Zone labels
            int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

            float upperZoneCenter = yOffset + (topBoundary - yOffset) / 2;
            float middleZoneCenter = topBoundary + zoneHeight / 2;
            float lowerZoneCenter = bottomBoundary + (yBottom - bottomBoundary) / 2;
            float textX = marginLeft + chartAreaWidth / 2;

            float textY = upperZoneCenter + fontSize / 3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">high / injury risk</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));

            textY = middleZoneCenter + fontSize / 3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">sweet spot</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));

            textY = lowerZoneCenter + fontSize / 3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">low / under-training</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));
        }
    }

    /**
     * Draw TRIMP EWMA lines (7d, 30d, ACWR) on the top chart
     */
    private void drawTrimpEwmaLines(StringBuilder svg,
                                    List<LocalDate> allDates,
                                    Map<LocalDate, double[]> ewmaValues,
                                    int yOffset, int chartHeight,
                                    float barWidth, float barSpacing,
                                    float pointSize,
                                    double maxTrimpScore,
                                    double maxEwmaValue,  // Renamed for clarity, but parameter name can stay as maxRollingScore
                                    LayerStates layerStates) {
        // FIX: Remove the maxTrimpScore check - just check if we have data
        if (ewmaValues == null || ewmaValues.isEmpty()) return;

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Debug: Log the max values being used for scaling
        if (maxEwmaValue > 0) {
            // Find actual max 7d and 30d values in the dataset for verification
            double max7d = 0;
            double max30d = 0;
            for (double[] values : ewmaValues.values()) {
                if (values != null) {
                    if (values.length > 0 && values[0] > max7d) max7d = values[0];
                    if (values.length > 1 && values[1] > max30d) max30d = values[1];
                }
            }
            AppLogger.d(TAG, String.format("EWMA scaling - maxEwmaValue=%.2f, actual max 7d=%.2f, actual max 30d=%.2f",
                    maxEwmaValue, max7d, max30d));
        }

        // Draw 30-day EWMA line (solid white, thickness 4) - use maxEwmaValue for scaling
        drawEwmaLine(svg, allDates, ewmaValues, 1, // index 1 = 30d EWMA
                yOffset, chartHeight, x, barWidth, barSpacing,
                yBottom, maxEwmaValue, colorText, THICKNESS_30D_EWMA, "solid", pointSize, false);

        // Draw 7-day EWMA line (dashed white, thickness 4) - use maxEwmaValue for scaling
        drawEwmaLine(svg, allDates, ewmaValues, 0, // index 0 = 7d EWMA
                yOffset, chartHeight, x, barWidth, barSpacing,
                yBottom, maxEwmaValue, colorText, THICKNESS_30D_EWMA, "dashed", pointSize, false);

        // Draw ACWR line with dynamic scaling (unchanged)
        drawAcwrLineFromEwma(svg, allDates, ewmaValues,
                yOffset, chartHeight, x, barWidth, barSpacing,
                yBottom, pointSize);
    }

    /**
     * Draw ACWR line with dynamic scaling
     */
    private void drawAcwrLineFromEwma(StringBuilder svg,
                                      List<LocalDate> allDates,
                                      Map<LocalDate, double[]> ewmaValues,
                                      int yOffset, int chartHeight,
                                      float baseX, float barWidth, float barSpacing,
                                      int yBottom, float pointSize) {

        // Extract ACWR values and calculate dynamic range
        List<Double> acwrValues = new ArrayList<>();
        Map<LocalDate, Double> acwrMap = new HashMap<>();

        for (Map.Entry<LocalDate, double[]> entry : ewmaValues.entrySet()) {
            double[] values = entry.getValue();
            if (values != null && values.length > 2) {
                double acwr = values[2];
                if (acwr > 0) {
                    acwrValues.add(acwr);
                    acwrMap.put(entry.getKey(), acwr);
                }
            }
        }

        if (acwrValues.isEmpty()) return;

        // Calculate min/max with padding
        double minAcwr = Collections.min(acwrValues);
        double maxAcwr = Collections.max(acwrValues);

        // Add 20% padding
        double padding = (maxAcwr - minAcwr) * 0.2;
        minAcwr = Math.max(0.5, minAcwr - padding);
        maxAcwr = maxAcwr + padding;

        // Ensure minimum range
        if (maxAcwr - minAcwr < 0.5) {
            double center = (minAcwr + maxAcwr) / 2;
            minAcwr = center - 0.25;
            maxAcwr = center + 0.25;
        }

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
                    // REMOVE THE CONSECUTIVE-DAY CHECK
                    svg.append(String.format(Locale.US,
                            "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                            prevX, prevY, currentX, y, ACWR_TRIMP_COLOR, ACWR_TRIMP_THICKNESS));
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

        // Draw points (unchanged)
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = baseX + (i * (barWidth + barSpacing));

            Double acwr = acwrMap.get(date);
            if (acwr != null) {
                float y = yBottom - (float) (chartHeight * ((acwr - minAcwr) / acwrRange));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, ACWR_TRIMP_COLOR));
            }
        }
    }

    /**
     * Helper to draw a single EWMA line
     */
    private void drawEwmaLine(StringBuilder svg,
                              List<LocalDate> allDates,
                              Map<LocalDate, double[]> ewmaValues,
                              int valueIndex,
                              int yOffset, int chartHeight,
                              float baseX, float barWidth, float barSpacing,
                              int yBottom, double maxValue,
                              int color, int strokeWidth, String lineStyle,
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
                        String dashPattern = "";
                        if ("dashed".equals(lineStyle)) {
                            dashPattern = " stroke-dasharray=\"8,6\"";
                        }

                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"%s/>\n",
                                prevX, prevY, currentX, y, color & 0xFFFFFF, strokeWidth, dashPattern));
                    }

                    prevX = currentX;
                    prevY = y;
                    prevDate = date;

                    if (drawPoints) {
                        svg.append(String.format(Locale.US,
                                "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                                currentX, y, pointSize, color & 0xFFFFFF));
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

    /**
     * Draw polarized lines for TRIMP mode - now shows:
     * - Blue: Daily polarized score (with points)
     * - Green: Daily low zone achievement (with points)
     * - Yellow: Daily moderate zone achievement (with points)
     * - Red: Daily high zone achievement (with points)
     */
    private void drawPolarizedLine(StringBuilder svg,
                                   List<LocalDate> allDates,
                                   List<PolarizedPoint> polarizedScoreData,
                                   List<PolarizedPoint> lowAchievementData,
                                   List<PolarizedPoint> moderateAchievementData,
                                   List<PolarizedPoint> highAchievementData,
                                   int yOffset, int chartHeight,
                                   float barWidth, float barSpacing,
                                   float pointSize) {

        // Draw blue line (polarized score) - with points
        drawPolarizedMetricLine(svg, allDates, polarizedScoreData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "score", true);

        // Draw green line (low achievement) - with points
        drawPolarizedMetricLine(svg, allDates, lowAchievementData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "low", true);

        // Draw yellow line (moderate achievement) - with points
        drawPolarizedMetricLine(svg, allDates, moderateAchievementData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "moderate", true);

        // Draw red line (high achievement) - with points
        drawPolarizedMetricLine(svg, allDates, highAchievementData,
                yOffset, chartHeight, barWidth, barSpacing, pointSize, "high", true);
    }

    /**
     * Helper method to draw a single polarized metric line with points
     */
    private void drawPolarizedMetricLine(StringBuilder svg,
                                         List<LocalDate> allDates,
                                         List<PolarizedPoint> data,
                                         int yOffset, int chartHeight,
                                         float barWidth, float barSpacing,
                                         float pointSize,
                                         String lineType,
                                         boolean drawPoints) {
        if (data == null || data.size() < 2) return;

        // Determine line color based on lineType
        int lineColor;
        if ("score".equals(lineType)) {
            lineColor = BLUE_COLOR;  // Blue for polarized score
        } else if ("low".equals(lineType)) {
            lineColor = colorLowDark & 0xFFFFFF;  // Green for low
        } else if ("moderate".equals(lineType)) {
            lineColor = colorModerateDark & 0xFFFFFF;  // Yellow for moderate
        } else {
            lineColor = colorHighDark & 0xFFFFFF;  // Red for high
        }

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            PolarizedPoint point = (i < data.size()) ? data.get(i) : null;

            if (point != null) {
                // All lines use fixed 0-100 scale
                float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    String dashPattern = "";
                    if (!"score".equals(lineType)) {
                        dashPattern = " stroke-dasharray=\"5,3\"";  // Dashed for achievement lines
                    }
                    svg.append(String.format(Locale.US,
                            "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"%s/>\n",
                            prevX, prevY, currentX, y, lineColor, dashPattern));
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

        // Draw points for all lines (when drawPoints is true)
        if (drawPoints) {
            float pointSizeMultiplier;
            if ("score".equals(lineType)) {
                pointSizeMultiplier = POINT_SIZE_MULTIPLIER;  // Normal size for blue line (1.0f)
            } else {
                pointSizeMultiplier = 0.5f;  // Half size for achievement lines
            }

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                PolarizedPoint point = (i < data.size()) ? data.get(i) : null;
                if (point != null) {
                    float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    svg.append(String.format(Locale.US,
                            "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, y, pointSize * pointSizeMultiplier, lineColor));
                }
            }
        }
    }

    /**
     * Draw a single polarized line (0-100 scale) for 7-day rolling mode
     * Now with proper null handling:
     * - If point is null -> break the line (gap)
     * - If point has value -> draw point and connect line
     */
    private void drawRollingPolarizedLine(StringBuilder svg,
                                          List<LocalDate> allDates,
                                          List<PolarizedPoint> data,
                                          int yOffset, int chartHeight,
                                          float barWidth, float barSpacing,
                                          float pointSize) {
        if (data == null || data.size() < 2) return;

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            // Get the point for this index (may be null)
            PolarizedPoint point = (i < data.size()) ? data.get(i) : null;

            if (point != null) {
                // Scale to fixed 0-100 range
                float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    // Draw line between consecutive non-null points
                    svg.append(String.format(Locale.US,
                            "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"4\"/>\n",
                            prevX, prevY, currentX, y, BLUE_COLOR));
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            } else {
                // Null point - break the line (creates gap)
                prevX = null;
                prevY = null;
                prevDate = null;
            }
        }

        // Draw points (only where data exists)
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            PolarizedPoint point = (i < data.size()) ? data.get(i) : null;
            if (point != null) {
                float y = yBottom - (float) (chartHeight * (point.value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, BLUE_COLOR));
            }
        }
    }

    /**
     * Draw three zone achievement lines (low%, moderate%, high%) for 7-day rolling mode
     * Shows 7-day rolling average of zone target achievement (capped at 100%)
     */
    private void drawRollingZoneAchievementLines(StringBuilder svg,
                                                 List<LocalDate> allDates,
                                                 Map<LocalDate, double[]> rollingZoneAchievements,
                                                 int yOffset, int chartHeight,
                                                 float barWidth, float barSpacing,
                                                 float pointSize,
                                                 double targetLow,
                                                 double targetModerate,
                                                 double targetHigh) {

        if (rollingZoneAchievements == null || rollingZoneAchievements.isEmpty()) {
            AppLogger.d(TAG, "No rolling zone achievements data available");
            return;
        }

        AppLogger.d(TAG, "drawRollingZoneAchievementLines: targets - low=" + targetLow +
                ", mod=" + targetModerate + ", high=" + targetHigh);

        float x = marginLeft + barSpacing / 2 + barWidth / 2;
        int yBottom = yOffset + chartHeight;

        // Smaller points for zone lines
        float zonePointSize = pointSize * 2 / 3;

        // Dash pattern for all zone lines
        String dashPattern = "5,3";

        // ========== FIRST PASS: Draw lines ==========
        for (int zone = 0; zone < 3; zone++) {
            int lineColor;

            switch (zone) {
                case 0:
                    lineColor = colorLowDark & 0xFFFFFF;
                    break;
                case 1:
                    lineColor = colorModerateDark & 0xFFFFFF;
                    break;
                default:
                    lineColor = colorHighDark & 0xFFFFFF;
                    break;
            }

            Float prevX = null;
            Float prevY = null;
            LocalDate prevDate = null;

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                double[] achievements = rollingZoneAchievements.get(date);

                if (achievements == null || achievements.length < 3) {
                    // No data for this date - break the line
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                    continue;
                }

                double achievementValue = (zone == 0) ? achievements[0] :
                        (zone == 1) ? achievements[1] : achievements[2];

                // Direct display of achievement percentage (0-100 scale)
                float y = yBottom - (float) (chartHeight * (achievementValue / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                // Draw line segment if we have previous point
                if (prevX != null && prevY != null && prevDate != null) {
                    svg.append(String.format(Locale.US,
                            "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"4\" stroke-dasharray=\"%s\"/>\n",
                            prevX, prevY, currentX, y, lineColor, dashPattern));
                }

                prevX = currentX;
                prevY = y;
                prevDate = date;
            }
        }

        // ========== SECOND PASS: Draw points ==========
        for (int zone = 0; zone < 3; zone++) {
            int pointColor;

            switch (zone) {
                case 0:
                    pointColor = colorLowDark & 0xFFFFFF;
                    break;
                case 1:
                    pointColor = colorModerateDark & 0xFFFFFF;
                    break;
                default:
                    pointColor = colorHighDark & 0xFFFFFF;
                    break;
            }

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                double[] achievements = rollingZoneAchievements.get(date);
                if (achievements == null || achievements.length < 3) continue;

                double achievementValue = (zone == 0) ? achievements[0] :
                        (zone == 1) ? achievements[1] : achievements[2];

                float y = yBottom - (float) (chartHeight * (achievementValue / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, zonePointSize, pointColor));
            }
        }
    }

    /**
     * Draw the PAI time correlation line on bottom chart
     * Shows how many hours are typically needed to reach 100 PAI
     * Only drawn if targetHours is within the visible range of the y-axis
     * Red dashed line, no label
     */
    private void drawPaiTimeLine(StringBuilder svg, double targetHours, double maxHours) {
        if (targetHours <= 0 || maxHours <= 0) return;

        // Only draw if targetHours is within the visible range
        if (targetHours > maxHours) {
            AppLogger.d(TAG, "PAI time line not drawn - target hours (" + targetHours +
                    ") above max hours (" + maxHours + ")");
            return;
        }

        // Calculate y-position for target hours
        float yTarget = bottomChartTop + (float) (bottomChartHeight * (1 - targetHours / maxHours));

        // Ensure within chart bounds (though we already know it's within range)
        yTarget = Math.max(bottomChartTop, Math.min(bottomChartBottom, yTarget));

        // Medium thick line: 5px base, scales with zoom
        int lineThickness = Math.max(4, (int) (5 * zoomFactor));

        // Use red to match the top chart 100 line
        int lineColor = 0xFF0000;  // Pure red

        // Dashed line to indicate it's an estimate, not a hard threshold
        String dashPattern = "8,4";

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"%s\"/>\n",
                marginLeft, yTarget, chartWidth - marginRight, yTarget,
                lineColor, lineThickness, dashPattern));
    }

    /**
     * Draw RHR line with filled circles - larger points
     */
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

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft, avgY, chartWidth - marginRight, avgY,
                rhrHrvColor & 0xFFFFFF, THICKNESS_AVERAGE_LINE));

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
                    // ALWAYS draw line between consecutive grouped points
                    svg.append(String.format(Locale.US,
                            "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                            prevX, prevY, currentX, y, rhrHrvColor & 0xFFFFFF, THICKNESS_DAILY_VALUE));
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

        // Draw filled circles - using constant multiplier
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Integer rhrValue = rhrMap.get(date);
            if (rhrValue != null) {
                float y = yBottom - (float) (chartHeight * ((rhrValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize * POINT_SIZE_MULTIPLIER, rhrHrvColor & 0xFFFFFF));
                AppLogger.d(TAG, "Circle drawn at x=" + currentX + ", y=" + y + ", r=" + (pointSize * POINT_SIZE_MULTIPLIER));
            }
        }
    }

    /**
     * Draw HRV line with filled squares - larger
     */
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

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft, avgY, chartWidth - marginRight, avgY,
                colorText & 0xFFFFFF, THICKNESS_AVERAGE_LINE));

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
                    // ALWAYS draw line between consecutive grouped points
                    svg.append(String.format(Locale.US,
                            "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                            prevX, prevY, currentX, y, colorText & 0xFFFFFF, THICKNESS_DAILY_VALUE));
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

        // Draw filled squares - using constant multiplier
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
                        "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX - halfSquare, y - halfSquare, squareSize, squareSize,
                        colorText & 0xFFFFFF));
            }
        }
    }

    /**
     * Darken a color by reducing its value/brightness
     *
     * @param color  The original color
     * @param factor Multiplication factor for value (0.0 - 1.0, lower = darker)
     * @return Darkened color
     */
    private int darkenColor(int color, float factor) {
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(color, hsv);
        hsv[2] = hsv[2] * factor;  // Reduce value/brightness
        return android.graphics.Color.HSVToColor(hsv);
    }

    /**
     * Draw ROLLING time labels on left side (hours) - shifted down to avoid overlap
     */
    private void drawRollingTimeLabels(StringBuilder svg, double maxHours, int fontSize) {
        if (maxHours <= 0) return;

        // Add offset to move labels down (15 pixels at zoom 1.0)
        float yOffset = 15 * zoomFactor;

        for (int i = 0; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f) + yOffset;
            int hours = (int) (maxHours * i / 4);

            if (hours == 0) continue;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%dh</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, colorText & 0xFFFFFF, hours));
        }
    }

    /**
     * Draw ROLLING score labels on left side (raw score values)
     */
    private void drawRollingScoreLabels(StringBuilder svg, double maxValue, int fontSize) {
        if (maxValue <= 0) return;

        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int) (maxValue * i / 4);

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize / 3, fontSize, colorText & 0xFFFFFF, value));
        }
    }

    /**
     * Draw top chart bars (TRIMP layer)
     */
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
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, highHeight, colorHigh & 0xFFFFFF));
                    currentY += highHeight;

                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, moderateHeight, colorModerate & 0xFFFFFF));
                    currentY += moderateHeight;

                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, lowHeight, colorLow & 0xFFFFFF));
                }
            }

            x += barWidth + barSpacing;
        }
    }

    /**
     * Draw bottom chart bars (TRIMP layer) - shows time in minutes, scaled to max
     * Zones stacked: low (green) at bottom, moderate (yellow) in middle, high (red) at top
     */
    private void drawBottomChartBars(StringBuilder svg,
                                     List<LocalDate> allDates,
                                     List<ChartDataRepository.TrimpDayData> trimpData,
                                     int yOffset, int chartHeight,
                                     float barWidth, float barSpacing) {
        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        // Find max total minutes in the dataset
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
                // Convert seconds to minutes
                double lowMinutes = day.timeLowSeconds / 60.0;
                double moderateMinutes = day.timeModerateSeconds / 60.0;
                double highMinutes = day.timeHighSeconds / 60.0;
                double totalMinutes = lowMinutes + moderateMinutes + highMinutes;

                if (totalMinutes > 0) {
                    // Scale heights to maxMinutes
                    float lowHeight = (float) (chartHeight * (lowMinutes / maxMinutes));
                    float moderateHeight = (float) (chartHeight * (moderateMinutes / maxMinutes));
                    float highHeight = (float) (chartHeight * (highMinutes / maxMinutes));

                    // Start from bottom
                    float currentY = yBottom;

                    // LOW zone (bottom) - green
                    if (lowHeight > 0) {
                        svg.append(String.format(Locale.US,
                                "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                                x, currentY - lowHeight, barWidth, lowHeight,
                                colorLow & 0xFFFFFF));
                    }

                    // MODERATE zone (middle) - yellow
                    if (moderateHeight > 0) {
                        svg.append(String.format(Locale.US,
                                "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                                x, currentY - lowHeight - moderateHeight, barWidth, moderateHeight,
                                colorModerate & 0xFFFFFF));
                    }

                    // HIGH zone (top) - red
                    if (highHeight > 0) {
                        svg.append(String.format(Locale.US,
                                "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                                x, currentY - lowHeight - moderateHeight - highHeight, barWidth, highHeight,
                                colorHigh & 0xFFFFFF));
                    }
                }
            }

            x += barWidth + barSpacing;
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

        // First, collect all positions that would normally get labels
        List<Integer> labelIndices = new ArrayList<>();
        for (int i = 0; i < data.size(); i++) {
            if (i == data.size() - 1 || i % labelStep == 0) {
                labelIndices.add(i);
            }
        }

        // If we have at least 2 labels, check if the second-to-last overlaps with the last
        if (labelIndices.size() >= 2) {
            int secondLastIndex = labelIndices.get(labelIndices.size() - 2);
            int lastIndex = labelIndices.get(labelIndices.size() - 1);

            // Calculate positions
            float secondLastX = marginLeft + barSpacing / 2 + barWidth / 2 +
                    (secondLastIndex * (barWidth + barSpacing));
            float lastX = marginLeft + barSpacing / 2 + barWidth / 2 +
                    (lastIndex * (barWidth + barSpacing));

            // Minimum spacing needed between labels (font size * 1.5)
            float minSpacing = fontSize * 1.5f;

            // If they would overlap, remove the second-to-last from the list
            if (lastX - secondLastX < minSpacing) {
                AppLogger.d(TAG, "Removing second-to-last date label to prevent overlap with last label");
                labelIndices.remove(labelIndices.size() - 2);
            }
        }

        // Now draw the labels at the remaining indices
        for (int index : labelIndices) {
            float currentX = marginLeft + barSpacing / 2 + barWidth / 2 +
                    (index * (barWidth + barSpacing));
            ChartDataRepository.TrimpDayData day = data.get(index);

            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%d\" font-size=\"%d\" fill=\"#%06X\" " +
                            "text-anchor=\"start\" transform=\"rotate(90,%.1f,%d)\">%s</text>\n",
                    currentX, y, fontSize, colorText & 0xFFFFFF,
                    currentX, y, day.displayDate));
        }
    }

    private int calculateLabelStep(int numBars, float barTotalWidth) {
        int minSpacing = (int) (MIN_LABEL_SPACING * zoomFactor);
        int maxLabels = chartAreaWidth / minSpacing;
        return Math.max(1, numBars / maxLabels);
    }

    /**
     * Calculate target hours for 100 PAI based on total sum correlation
     */
    private double calculatePaiTargetHours(List<ChartDataRepository.RollingScoreData> rollingScores,
                                           List<ChartDataRepository.RollingTimeData> rollingTimes) {
        if (rollingScores == null || rollingTimes == null ||
                rollingScores.isEmpty() || rollingTimes.isEmpty()) {
            return 0;
        }

        // Create maps for O(1) lookup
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

        // Find dates that have both score and time data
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
            AppLogger.d(TAG, "calculatePaiTargetHours: insufficient data");
            return 0;
        }

        double avgPaiPerHour = totalPai / totalHours;
        double targetHours = 100.0 / avgPaiPerHour;

        AppLogger.d(TAG, String.format("calculatePaiTargetHours: totalPai=%.1f, totalHours=%.1f, avg=%.2f, target=%.1fh",
                totalPai, totalHours, avgPaiPerHour, targetHours));

        return targetHours;
    }

    private SVG generateEmptyChart() {
        int fontSize = Math.max(14, (int) (chartWidth / 20 * zoomFactor));

        String svg = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                String.format(Locale.US,
                        "<svg width=\"%d\" height=\"%d\" xmlns=\"http://www.w3.org/2000/svg\">\n",
                        chartWidth, chartHeight) +
                "  <rect width=\"100%\" height=\"100%\" fill=\"transparent\"/>\n" +
                String.format(Locale.US,
                        "  <text x=\"%d\" y=\"%d\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">No data available</text>\n",
                        chartWidth / 2, chartHeight / 2, fontSize, colorText & 0xFFFFFF) +
                "</svg>";

        this.lastGeneratedSvgString = svg;

        try {
            return SVG.getFromString(svg);
        } catch (Exception e) {
            return null;
        }
    }

    // Add this method to TrimpChartGenerator.java
    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    /**
     * Draw fixed grid lines for both charts at 25%, 50%, 75%, and 100% of chart height
     * These are drawn last so they appear above all data layers
     */
    private void drawFixedGridLines(StringBuilder svg) {
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        // ===== TOP CHART GRID LINES =====
        for (int i = 1; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);

            // Grid line (dashed)
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"1\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, y, chartWidth - marginRight, y, colorGrid & 0xFFFFFF));
        }

        // ===== BOTTOM CHART GRID LINES =====
        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f);

            // Grid line (dashed)
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"1\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, y, chartWidth - marginRight, y, colorGrid & 0xFFFFFF));
        }
    }

    /**
     * Get the actual chart width after capping
     */
    public int getChartWidth() {
        return baseChartWidth;
    }
}