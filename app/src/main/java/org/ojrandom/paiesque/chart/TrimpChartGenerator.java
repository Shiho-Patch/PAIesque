package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.DisplayMetrics;

import androidx.core.content.ContextCompat;

import com.caverock.androidsvg.SVG;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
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

    private static final double ACWR_MAX_VALUE = 2.5;

    // Base dimensions (at zoom factor 1.0)
    private final int baseChartWidth;
    private final int baseChartHeight;
    private final float zoomFactor;

    // Calculated dimensions (adjusted for zoom)
    private final int chartWidth;
    private final int chartHeight;
    private final int topChartHeight;
    private final int bottomChartHeight;
    private final int marginLeft;
    private final int marginRight;
    private final int marginTop;
    private final int marginBottom;
    private final int chartAreaWidth;

    // Colors from colors.xml and theme
    private final int colorLow;      // green
    private final int colorModerate; // yellow
    private final int colorHigh;     // red
    private final int colorText;
    private final int colorGrid;
    private final int colorSeparator;
    private final int colorSecondary; // For ACWR/POL line
    private final int colorError;     // For RHR/HRV lines (from theme)

    // Label constants
    private static final int MIN_LABEL_SPACING = 70;

    // Store last generated SVG string
    private String lastGeneratedSvgString;

    /**
     * Simple class to hold all layer toggle states
     */
    public static class LayerStates {
        public final boolean showTrimp;
        public final boolean showAcwrPol;
        public final boolean show7day;
        public final boolean showRhr;
        public final boolean showHrv;

        public LayerStates(boolean showTrimp, boolean showAcwrPol, boolean show7day,
                           boolean showRhr, boolean showHrv) {
            this.showTrimp = showTrimp;
            this.showAcwrPol = showAcwrPol;
            this.show7day = show7day;
            this.showRhr = showRhr;
            this.showHrv = showHrv;
        }
    }

    public TrimpChartGenerator(Context context, float zoomFactor) {
        this.zoomFactor = Math.max(0.6f, Math.min(1.8f, zoomFactor));

        DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
        this.baseChartWidth = displayMetrics.widthPixels;
        this.baseChartHeight = (int)(baseChartWidth * 1.3);

        this.chartWidth = baseChartWidth;
        this.chartHeight = baseChartHeight;

        this.marginLeft = (int) (baseChartWidth * 0.075 * zoomFactor);
        this.marginRight = (int) (baseChartWidth * 0.05 * zoomFactor);
        this.marginTop = (int) (baseChartWidth * 0.025 * zoomFactor);

        int baseBottomMargin = (int) (baseChartWidth * 0.075);
        int extraHeight = baseChartHeight - baseChartWidth;
        this.marginBottom = (int) ((baseBottomMargin + extraHeight) * zoomFactor);

        int availableHeight = chartHeight - marginTop - marginBottom;
        this.topChartHeight = availableHeight / 2;
        this.bottomChartHeight = availableHeight / 2;

        this.chartAreaWidth = chartWidth - marginLeft - marginRight;

        // Get colors from theme
        TypedArray ta = context.obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary,
                com.google.android.material.R.attr.colorSecondary,
                android.R.attr.colorError
        });

        colorText = ta.getColor(0, ContextCompat.getColor(context, R.color.text_primary));
        colorGrid = ta.getColor(1, ContextCompat.getColor(context, R.color.text_hint));
        colorSecondary = ta.getColor(2, ContextCompat.getColor(context, R.color.primaryColor));
        colorError = ta.getColor(3, ContextCompat.getColor(context, R.color.high_red));

        ta.recycle();

        colorLow = ContextCompat.getColor(context, R.color.green);
        colorModerate = ContextCompat.getColor(context, R.color.average_yellow);
        colorHigh = ContextCompat.getColor(context, R.color.high_red);
        colorSeparator = ContextCompat.getColor(context, R.color.text_secondary);

        AppLogger.d(TAG, "Chart generator created with zoom factor: " + zoomFactor);
    }

    /**
     * Get the last generated SVG as string
     */
    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    /**
     * Generate SVG with all layers
     */
    public SVG generateChart(List<LocalDate> allDates,
                             List<ChartDataRepository.TrimpDayData> trimpData,
                             List<ChartDataRepository.RollingDayData> rollingData,
                             double maxRollingValue,
                             List<ChartDataRepository.MetricsDayData> acwrData,
                             List<ChartDataRepository.MetricsDayData> polarizedData,
                             List<ChartDataRepository.RhrDayData> rhrData,
                             List<ChartDataRepository.HrvDayData> hrvData,
                             double maxTrimpScore,
                             double maxAcwrValue,
                             double[] rhrRange,
                             double avgRhr,
                             double[] hrvRange,
                             double avgHrv,
                             LayerStates layerStates) {
        if (allDates == null || allDates.isEmpty()) {
            AppLogger.d(TAG, "generateChart: No dates provided, showing empty chart");
            return generateEmptyChart();
        }

        AppLogger.d(TAG, "generateChart: Layer states - showTrimp=" + layerStates.showTrimp +
                ", showAcwrPol=" + layerStates.showAcwrPol +
                ", show7day=" + layerStates.show7day +
                ", showRhr=" + layerStates.showRhr +
                ", showHrv=" + layerStates.showHrv);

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
        drawSeparatorLine(svg);

        // ========== LAYER 1: MAIN CHART (TRIMP or ROLLING) ==========
        if (layerStates.showTrimp) {
            // Always try to draw TRIMP when toggled on - data availability handled inside methods
            drawTopChartBars(svg, allDates, trimpData, maxTrimpScore,
                    marginTop, topChartHeight,
                    actualBarWidth, barSpacing);
            drawBottomChartBars(svg, allDates, trimpData,
                    marginTop + topChartHeight, bottomChartHeight,
                    actualBarWidth, barSpacing);
            draw80PercentLine(svg);

            // Only show TRIMP grid lines and labels when RHR is OFF
            if (!layerStates.showRhr) {
                drawTopGrid(svg, maxTrimpScore);
            }
        } else if (layerStates.show7day) {
            // Always try to draw ROLLING when toggled on
            drawRollingLayer(svg, allDates, trimpData, rollingData, maxRollingValue,
                    marginTop, topChartHeight,
                    actualBarWidth, barSpacing);
            drawBottomChartBars(svg, allDates, trimpData,
                    marginTop + topChartHeight, bottomChartHeight,
                    actualBarWidth, barSpacing);
            draw80PercentLine(svg);

            // 7DAY grid lines and labels are handled in drawLabels()
        }

        // ========== LAYER 2: ACWR/POLARIZED LAYER ==========
        if (layerStates.showAcwrPol) {
            if (acwrData != null && !acwrData.isEmpty()) {
                drawAcwrZones(svg, marginTop, topChartHeight);
                drawAcwrLine(svg, allDates, acwrData,
                        marginTop, topChartHeight,
                        actualBarWidth, barSpacing, pointSize);
            }
            if (polarizedData != null && !polarizedData.isEmpty()) {
                drawPolarizedLine(svg, allDates, polarizedData,
                        marginTop + topChartHeight, bottomChartHeight,
                        actualBarWidth, barSpacing, pointSize);
            }
        }

        // ========== LAYER 3: RHR LAYER ==========
        if (layerStates.showRhr && rhrData != null && !rhrData.isEmpty()) {
            drawRhrLine(svg, allDates, rhrData,
                    marginTop, topChartHeight,
                    actualBarWidth, barSpacing, pointSize,
                    rhrRange, avgRhr);
        }

        // ========== LAYER 4: HRV LAYER ==========
        if (layerStates.showHrv && hrvData != null && !hrvData.isEmpty()) {
            drawHrvLine(svg, allDates, hrvData,
                    marginTop, topChartHeight,
                    actualBarWidth, barSpacing, pointSize,
                    hrvRange, avgHrv);
        }

        // ========== DRAW LABELS ==========
        drawLabels(svg, allDates, trimpData, maxTrimpScore, maxRollingValue,
                rollingData, rhrData, hrvData,
                rhrRange, hrvRange,
                layerStates,
                actualBarWidth, barSpacing, labelStep);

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
     * Draw axis lines for both charts (framework)
     */
    private void drawAxisLines(StringBuilder svg) {
        int axisThickness = Math.max(1, (int)(2 * zoomFactor));

        // Left axis line (top chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, marginTop,
                marginLeft - 1, marginTop + topChartHeight,
                colorText & 0xFFFFFF, axisThickness));

        // Right axis line (top chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                chartWidth - marginRight + 1, marginTop,
                chartWidth - marginRight + 1, marginTop + topChartHeight,
                colorText & 0xFFFFFF, axisThickness));

        // Left axis line (bottom chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, marginTop + topChartHeight,
                marginLeft - 1, marginTop + topChartHeight + bottomChartHeight,
                colorText & 0xFFFFFF, axisThickness));

        // Right axis line (bottom chart)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                chartWidth - marginRight + 1, marginTop + topChartHeight,
                chartWidth - marginRight + 1, marginTop + topChartHeight + bottomChartHeight,
                colorText & 0xFFFFFF, axisThickness));

        // Bottom axis line (x-axis)
        int xAxisY = marginTop + topChartHeight + bottomChartHeight;
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, xAxisY,
                chartWidth - marginRight + 1, xAxisY,
                colorText & 0xFFFFFF, axisThickness));
    }

    /**
     * Draw separator line between charts (framework)
     */
    private void drawSeparatorLine(StringBuilder svg) {
        int separatorY = marginTop + topChartHeight;
        int lineThickness = Math.max(3, (int)(5 * zoomFactor));

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%d\" x2=\"%d\" y2=\"%d\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                marginLeft - 1, separatorY,
                chartWidth - marginRight + 1, separatorY,
                colorSeparator & 0xFFFFFF, lineThickness));
    }

    /**
     * Draw top chart grid and labels (TRIMP layer)
     */
    private void drawTopGrid(StringBuilder svg, double maxTrimpScore) {
        int y0 = marginTop;
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        // Draw 4 grid lines (25%, 50%, 75%, 100%)
        for (int i = 1; i <= 4; i++) {
            float y = y0 + (topChartHeight * (4 - i) / 4f);
            int value = (int) (maxTrimpScore * i / 4);

            // Skip 0 line (already at bottom)
            if (value == 0) continue;

            // Draw grid line (light, dashed)
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"1\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, y, chartWidth - marginRight, y, colorGrid & 0xFFFFFF));

            // Draw value label
            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize/3, fontSize, colorText & 0xFFFFFF, value));
        }
    }

    /**
     * Draw the 80% line on bottom chart (TRIMP layer)
     */
    private void draw80PercentLine(StringBuilder svg) {
        int y0 = marginTop + topChartHeight;
        float y80 = y0 + (bottomChartHeight * 0.2f); // 80% from top = 20% from bottom

        int lineThickness = Math.max(3, (int)(4 * zoomFactor));
        String dashPattern = "10,5";

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"%s\"/>\n",
                marginLeft, y80, chartWidth - marginRight, y80,
                colorGrid & 0xFFFFFF, lineThickness, dashPattern));

        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));
        svg.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">80%%</text>\n",
                marginLeft - 8, y80 + fontSize/3, fontSize, colorText & 0xFFFFFF));
    }

    /**
     * Draw ACWR zones
     */
    private void drawAcwrZones(StringBuilder svg, int yOffset, int chartHeight) {
        int yBottom = yOffset + chartHeight;

        // Fixed thresholds relative to ACWR_MAX_VALUE (2.5)
        float y0_8 = yBottom - (float)(chartHeight * (0.8 / ACWR_MAX_VALUE));
        float y1_3 = yBottom - (float)(chartHeight * (1.3 / ACWR_MAX_VALUE));

        y0_8 = Math.max(yOffset, Math.min(yBottom, y0_8));
        y1_3 = Math.max(yOffset, Math.min(yBottom, y1_3));

        float topBoundary = Math.min(y0_8, y1_3);
        float bottomBoundary = Math.max(y0_8, y1_3);
        float zoneHeight = bottomBoundary - topBoundary;

        if (zoneHeight > 0) {
            // Green background (40% opacity)
            int greenBackground = (colorLow & 0xFFFFFF) | 0x66000000;
            svg.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%.1f\" width=\"%d\" height=\"%.1f\" fill=\"#%08X\"/>\n",
                    marginLeft, topBoundary, chartAreaWidth, zoneHeight,
                    greenBackground));

            // Boundary lines
            int lineThickness = Math.max(1, (int)(2 * zoomFactor));

            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, topBoundary, chartWidth - marginRight, topBoundary,
                    colorSecondary & 0xFFFFFF, lineThickness));

            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, bottomBoundary, chartWidth - marginRight, bottomBoundary,
                    colorSecondary & 0xFFFFFF, lineThickness));

            // Zone labels
            int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

            float upperZoneCenter = yOffset + (topBoundary - yOffset) / 2;
            float middleZoneCenter = topBoundary + zoneHeight / 2;
            float lowerZoneCenter = bottomBoundary + (yBottom - bottomBoundary) / 2;
            float textX = marginLeft + chartAreaWidth / 2;

            float textY = upperZoneCenter + fontSize/3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">high / injury risk</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));

            textY = middleZoneCenter + fontSize/3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">sweet spot</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));

            textY = lowerZoneCenter + fontSize/3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">low / under-training</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));
        }
    }

    /**
     * Draw ACWR line
     */
    private void drawAcwrLine(StringBuilder svg,
                              List<LocalDate> allDates,
                              List<ChartDataRepository.MetricsDayData> data,
                              int yOffset, int chartHeight,
                              float barWidth, float barSpacing,
                              float pointSize) {
        if (data.size() < 2) return;

        // Create map for quick lookup, capping values at ACWR_MAX_VALUE
        Map<LocalDate, Double> valueMap = new HashMap<>();
        for (ChartDataRepository.MetricsDayData day : data) {
            double cappedValue = Math.min(day.value, ACWR_MAX_VALUE);
            if (cappedValue != day.value) {
                AppLogger.d(TAG, "ACWR value capped from " + day.value + " to " + ACWR_MAX_VALUE +
                        " for date " + day.displayDate);
            }
            valueMap.put(day.date, cappedValue);
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                // Scale to ACWR_MAX_VALUE instead of 4.0
                float y = yBottom - (float)(chartHeight * (value / ACWR_MAX_VALUE));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                                prevX, prevY, currentX, y, colorSecondary & 0xFFFFFF));
                    }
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
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y = yBottom - (float)(chartHeight * (value / ACWR_MAX_VALUE));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, colorSecondary & 0xFFFFFF));
            }
        }
    }

    /**
     * Draw Polarized line
     */
    private void drawPolarizedLine(StringBuilder svg,
                                   List<LocalDate> allDates,
                                   List<ChartDataRepository.MetricsDayData> data,
                                   int yOffset, int chartHeight,
                                   float barWidth, float barSpacing,
                                   float pointSize) {
        if (data.size() < 2) return;

        // Create map for quick lookup
        Map<LocalDate, Double> valueMap = new HashMap<>();
        for (ChartDataRepository.MetricsDayData day : data) {
            valueMap.put(day.date, Math.max(0, Math.min(day.value, 100.0)));
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y = yBottom - (float)(chartHeight * (value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                                prevX, prevY, currentX, y, colorSecondary & 0xFFFFFF));
                    }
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
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y = yBottom - (float)(chartHeight * (value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, colorSecondary & 0xFFFFFF));
            }
        }
    }

    /**
     * Draw RHR line with filled circles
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

        // Create map for quick lookup
        Map<LocalDate, Integer> rhrMap = new HashMap<>();
        for (ChartDataRepository.RhrDayData day : rhrData) {
            rhrMap.put(day.date, day.rhrValue);
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Draw average line
        float avgY = yBottom - (float)(chartHeight * ((average - min) / range_));
        avgY = Math.max(yOffset, Math.min(yBottom, avgY));

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                marginLeft, avgY, chartWidth - marginRight, avgY,
                colorError & 0xFFFFFF));

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Integer rhrValue = rhrMap.get(date);
            if (rhrValue != null) {
                float y = yBottom - (float)(chartHeight * ((rhrValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                                prevX, prevY, currentX, y, colorError & 0xFFFFFF));
                    }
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
                float y = yBottom - (float)(chartHeight * ((rhrValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, colorError & 0xFFFFFF));
            }
        }
    }

    /**
     * Draw HRV line with unfilled circles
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

        // Create map for quick lookup
        Map<LocalDate, Double> hrvMap = new HashMap<>();
        for (ChartDataRepository.HrvDayData day : hrvData) {
            hrvMap.put(day.date, day.hrvValue);
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        // Draw average line
        float avgY = yBottom - (float)(chartHeight * ((average - min) / range_));
        avgY = Math.max(yOffset, Math.min(yBottom, avgY));

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                marginLeft, avgY, chartWidth - marginRight, avgY,
                colorError & 0xFFFFFF));

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double hrvValue = hrvMap.get(date);
            if (hrvValue != null) {
                float y = yBottom - (float)(chartHeight * ((hrvValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                                prevX, prevY, currentX, y, colorError & 0xFFFFFF));
                    }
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

        // Draw unfilled circles
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double hrvValue = hrvMap.get(date);
            if (hrvValue != null) {
                float y = yBottom - (float)(chartHeight * ((hrvValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\" fill=\"none\"/>\n",
                        currentX, y, pointSize, colorError & 0xFFFFFF));
            }
        }
    }

    /**
     * Draw ROLLING_7DAY_SUM layer with gray bar + colored zones on top
     */
    private void drawRollingLayer(StringBuilder svg,
                                  List<LocalDate> allDates,
                                  List<ChartDataRepository.TrimpDayData> trimpData,
                                  List<ChartDataRepository.RollingDayData> rollingData,
                                  double maxRollingValue,
                                  int yOffset, int chartHeight,
                                  float barWidth, float barSpacing) {

        if (rollingData == null || rollingData.isEmpty()) return;

        // Create maps for quick lookup
        Map<LocalDate, Double> rollingMap = new HashMap<>();
        for (ChartDataRepository.RollingDayData day : rollingData) {
            rollingMap.put(day.date, day.value);
        }

        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        if (trimpData != null) {
            for (ChartDataRepository.TrimpDayData day : trimpData) {
                trimpMap.put(day.date, day);
            }
        }

        float x = marginLeft + barSpacing/2;
        int yBottom = yOffset + chartHeight;

        // Use theme-aware gray color (colorGrid works well)
        int grayColor = colorGrid;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double rollingValue = rollingMap.get(date);
            if (rollingValue != null && maxRollingValue > 0) {
                // Calculate gray bar height
                float barHeight = (float) (chartHeight * (rollingValue / maxRollingValue));
                float yBarTop = yBottom - barHeight;

                // Draw gray background bar
                svg.append(String.format(Locale.US,
                        "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, yBarTop, barWidth, barHeight,
                        grayColor & 0xFFFFFF));

                // Draw colored zones on top if TRIMP data exists for this date
                ChartDataRepository.TrimpDayData trimpDay = trimpMap.get(date);
                if (trimpDay != null) {
                    float totalScore = (float) (trimpDay.scoreLow + trimpDay.scoreModerate + trimpDay.scoreHigh);
                    if (totalScore > 0 && maxRollingValue > 0) {
                        // Calculate zone heights proportional to rolling value
                        float lowHeight = (float) (chartHeight * (trimpDay.scoreLow / maxRollingValue));
                        float moderateHeight = (float) (chartHeight * (trimpDay.scoreModerate / maxRollingValue));
                        float highHeight = (float) (chartHeight * (trimpDay.scoreHigh / maxRollingValue));

                        // Stack zones from bottom of bar
                        float currentY = yBarTop + (barHeight - (lowHeight + moderateHeight + highHeight));

                        // HIGH zone (top) - red
                        if (highHeight > 0) {
                            svg.append(String.format(Locale.US,
                                    "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                                    currentX, currentY, barWidth, highHeight, colorHigh & 0xFFFFFF));
                            currentY += highHeight;
                        }

                        // MODERATE zone (middle) - yellow
                        if (moderateHeight > 0) {
                            svg.append(String.format(Locale.US,
                                    "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                                    currentX, currentY, barWidth, moderateHeight, colorModerate & 0xFFFFFF));
                            currentY += moderateHeight;
                        }

                        // LOW zone (bottom) - green
                        if (lowHeight > 0) {
                            svg.append(String.format(Locale.US,
                                    "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                                    currentX, currentY, barWidth, lowHeight, colorLow & 0xFFFFFF));
                        }
                    }
                }
            }
            // If no rolling data for this date, draw nothing (empty space)
        }
    }

    /**
     * Draw all labels based on layer states - toggle state determines what to show, regardless of data
     */
    private void drawLabels(StringBuilder svg,
                            List<LocalDate> allDates,
                            List<ChartDataRepository.TrimpDayData> trimpData,
                            double maxTrimpScore,
                            double maxRollingValue,
                            List<ChartDataRepository.RollingDayData> rollingData,
                            List<ChartDataRepository.RhrDayData> rhrData,
                            List<ChartDataRepository.HrvDayData> hrvData,
                            double[] rhrRange,
                            double[] hrvRange,
                            LayerStates layerStates,
                            float barWidth, float barSpacing,
                            int labelStep) {

        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        // ========== LEFT SIDE LABELS ==========
        // Toggle state determines what to show, regardless of whether data exists
        if (layerStates.showRhr) {
            // RHR takes priority when its toggle is on
            drawRhrLabels(svg, rhrRange, fontSize);
        } else if (layerStates.show7day) {
            // Rolling labels when 7DAY toggle is on and RHR is off
            drawRollingLabels(svg, rollingData, maxRollingValue, fontSize);
        } else if (layerStates.showTrimp) {
            // TRIMP labels when its toggle is on and no higher priority layers
            drawTopGrid(svg, maxTrimpScore);
        }
        // If no relevant layer is toggled on, show no left-side labels

        // ========== RIGHT SIDE LABELS (HRV) ==========
        // HRV labels show when its toggle is on, independent of other layers
        if (layerStates.showHrv) {
            drawHrvLabels(svg, hrvRange, fontSize);
        }

        // ========== DATE LABELS ==========
        // Date labels always show (using TRIMP data for display, but fallback to placeholders if needed)
        List<ChartDataRepository.TrimpDayData> labelData = new java.util.ArrayList<>();
        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        if (trimpData != null) {
            for (ChartDataRepository.TrimpDayData day : trimpData) {
                trimpMap.put(day.date, day);
            }
        }
        for (LocalDate date : allDates) {
            ChartDataRepository.TrimpDayData day = trimpMap.get(date);
            if (day != null) {
                labelData.add(day);
            } else {
                // Create a placeholder for dates without TRIMP data
                labelData.add(new ChartDataRepository.TrimpDayData(
                        date, 0, 0, 0, 0, 0, 0, 0));
            }
        }

        drawVerticalDateLabels(svg, labelData, marginTop + topChartHeight + bottomChartHeight,
                barWidth, barSpacing, labelStep);
    }

    /**
     * Draw RHR labels on left side of axis
     */
    private void drawRhrLabels(StringBuilder svg, double[] range, int fontSize) {
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        int y0 = marginTop;

        for (int i = 1; i <= 4; i++) {
            float y = y0 + (topChartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));

            if (value == 0) continue;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize/3, fontSize, colorError & 0xFFFFFF, value));
        }
    }

    /**
     * Draw HRV labels on right side of axis
     */
    private void drawHrvLabels(StringBuilder svg, double[] range, int fontSize) {
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        int y0 = marginTop;

        for (int i = 1; i <= 4; i++) {
            float y = y0 + (topChartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));

            if (value == 0) continue;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"start\">%d</text>\n",
                    chartWidth - marginRight + 8, y + fontSize/3, fontSize, colorError & 0xFFFFFF, value));
        }
    }

    /**
     * Draw labels for ROLLING_7DAY_SUM layer on left side
     */
    private void drawRollingLabels(StringBuilder svg,
                                   List<ChartDataRepository.RollingDayData> rollingData,
                                   double maxValue,
                                   int fontSize) {
        if (maxValue <= 0) return;

        int y0 = marginTop;

        for (int i = 1; i <= 4; i++) {
            float y = y0 + (topChartHeight * (4 - i) / 4f);
            int value = (int) (maxValue * i / 4);

            if (value == 0) continue;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize/3, fontSize, colorGrid & 0xFFFFFF, value));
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
        // Create map for quick lookup
        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing/2;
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

                    // HIGH zone (top) - red
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, highHeight, colorHigh & 0xFFFFFF));
                    currentY += highHeight;

                    // MODERATE zone (middle) - yellow
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, moderateHeight, colorModerate & 0xFFFFFF));
                    currentY += moderateHeight;

                    // LOW zone (bottom) - green
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, lowHeight, colorLow & 0xFFFFFF));
                }
            }
            // If no data for this date, draw nothing (empty space)

            x += barWidth + barSpacing;
        }
    }

    /**
     * Draw bottom chart bars (TRIMP layer)
     */
    private void drawBottomChartBars(StringBuilder svg,
                                     List<LocalDate> allDates,
                                     List<ChartDataRepository.TrimpDayData> trimpData,
                                     int yOffset, int chartHeight,
                                     float barWidth, float barSpacing) {
        // Create map for quick lookup
        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing/2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            ChartDataRepository.TrimpDayData day = trimpMap.get(date);

            if (day != null) {
                float totalTime = (float) (day.timeLowSeconds + day.timeModerateSeconds + day.timeHighSeconds);
                if (totalTime > 0) {
                    float lowHeight = chartHeight * (float) day.timeLowSeconds / totalTime;
                    float moderateHeight = chartHeight * (float) day.timeModerateSeconds / totalTime;
                    float highHeight = chartHeight * (float) day.timeHighSeconds / totalTime;

                    float currentY = yOffset;

                    // HIGH zone (top) - red
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, highHeight, colorHigh & 0xFFFFFF));
                    currentY += highHeight;

                    // MODERATE zone (middle) - yellow
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, moderateHeight, colorModerate & 0xFFFFFF));
                    currentY += moderateHeight;

                    // LOW zone (bottom) - green
                    svg.append(String.format(Locale.US,
                            "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                            x, currentY, barWidth, lowHeight, colorLow & 0xFFFFFF));
                }
            }
            // If no data for this date, draw nothing (empty space)

            x += barWidth + barSpacing;
        }
    }

    /**
     * Draw vertical date labels
     */
    private void drawVerticalDateLabels(StringBuilder svg,
                                        List<ChartDataRepository.TrimpDayData> data,
                                        int yOffset,
                                        float barWidth, float barSpacing,
                                        int labelStep) {
        float x = marginLeft + barSpacing/2 + barWidth/2;
        int y = yOffset + (int)(30 * zoomFactor);
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        for (int i = 0; i < data.size(); i++) {
            if (i == data.size() - 1 || i % labelStep == 0) {
                ChartDataRepository.TrimpDayData day = data.get(i);

                float adjustedX = x;
                if (i == data.size() - 1) {
                    float maxX = chartWidth - marginRight - fontSize;
                    adjustedX = Math.min(x, maxX);
                }

                svg.append(String.format(Locale.US,
                        "  <text x=\"%.1f\" y=\"%d\" font-size=\"%d\" fill=\"#%06X\" " +
                                "text-anchor=\"start\" transform=\"rotate(90,%.1f,%d)\">%s</text>\n",
                        adjustedX, y, fontSize, colorText & 0xFFFFFF,
                        adjustedX, y, day.displayDate));
            }
            x += barWidth + barSpacing;
        }
    }

    private int calculateLabelStep(int numBars, float barTotalWidth) {
        int minSpacing = (int) (MIN_LABEL_SPACING * zoomFactor);
        int maxLabels = chartAreaWidth / minSpacing;
        return Math.max(1, numBars / maxLabels);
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
                        chartWidth/2, chartHeight/2, fontSize, colorText & 0xFFFFFF) +
                "</svg>";

        this.lastGeneratedSvgString = svg;

        try {
            return SVG.getFromString(svg);
        } catch (Exception e) {
            return null;
        }
    }
}