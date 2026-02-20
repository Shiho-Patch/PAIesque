package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.DisplayMetrics;

import androidx.core.content.ContextCompat;

import com.caverock.androidsvg.SVG;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.util.List;
import java.util.Locale;

/**
 * SVG generator for TRIMP charts
 * Creates two stacked bar charts in one SVG with vertical date labels
 * Supports zoom factor for text size and margins
 */
public class TrimpChartGenerator {
    private static final String TAG = "TrimpChartGenerator";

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

    // Colors from colors.xml
    private final int colorLow;      // green
    private final int colorModerate; // yellow
    private final int colorHigh;     // red
    private final int colorText;
    private final int colorGrid;
    private final int colorSeparator; // For separator line
    private final int colorSecondary; // For ACWR/POL line

    // Label constants
    private static final int MIN_LABEL_SPACING = 70; // Minimum pixels between labels

    // Store last generated SVG string for saving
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

        // Get screen width as base
        DisplayMetrics displayMetrics = context.getResources().getDisplayMetrics();
        this.baseChartWidth = displayMetrics.widthPixels;
        // Make chart taller - add 30% more height specifically for labels
        this.baseChartHeight = (int)(baseChartWidth * 1.3); // 30% taller

        // Apply zoom factor to dimensions
        this.chartWidth = baseChartWidth;
        this.chartHeight = baseChartHeight;

        // Calculate margins as percentage of width, multiplied by zoom factor
        this.marginLeft = (int) (baseChartWidth * 0.075 * zoomFactor);
        this.marginRight = (int) (baseChartWidth * 0.05 * zoomFactor);
        this.marginTop = (int) (baseChartWidth * 0.025 * zoomFactor);

        // Give extra height to bottom margin for labels
        int baseBottomMargin = (int) (baseChartWidth * 0.075);
        int extraHeight = baseChartHeight - baseChartWidth; // The 30% extra
        this.marginBottom = (int) ((baseBottomMargin + extraHeight) * zoomFactor);

        // Each chart gets half the height (minus margins)
        int availableHeight = chartHeight - marginTop - marginBottom;
        this.topChartHeight = availableHeight / 2;
        this.bottomChartHeight = availableHeight / 2;

        this.chartAreaWidth = chartWidth - marginLeft - marginRight;

        // Get text colors from theme attributes
        TypedArray ta = context.obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,
                android.R.attr.textColorSecondary,
                com.google.android.material.R.attr.colorSecondary
        });

        colorText = ta.getColor(0, ContextCompat.getColor(context, R.color.text_primary));
        colorGrid = ta.getColor(1, ContextCompat.getColor(context, R.color.text_hint));
        colorSecondary = ta.getColor(2, ContextCompat.getColor(context, R.color.primaryColor));

        ta.recycle();

        // Use colors from colors.xml for the zones
        colorLow = ContextCompat.getColor(context, R.color.green);
        colorModerate = ContextCompat.getColor(context, R.color.average_yellow);
        colorHigh = ContextCompat.getColor(context, R.color.high_red);
        colorSeparator = ContextCompat.getColor(context, R.color.text_secondary);

        AppLogger.d(TAG, "Chart generator created with zoom factor: " + zoomFactor);
    }

    /**
     * Get the last generated SVG as string (for saving)
     */
    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    /**
     * Generate SVG for TRIMP data with layer toggles
     * Drawing order (bottom to top):
     * 1. Framework (always): axis lines, separator, date labels
     * 2. TRIMP layer (if enabled): bars, top labels, 80% line
     * 3. ACWR/POL layer (if enabled): lines and points on both charts
     * 4. Future layers will be added here
     */
    public SVG generateChart(List<ChartDataRepository.TrimpDayData> trimpData,
                             List<ChartDataRepository.MetricsDayData> acwrData,
                             List<ChartDataRepository.MetricsDayData> polarizedData,
                             double maxTrimpScore,
                             double maxAcwrValue,
                             LayerStates layerStates) {
        if (trimpData == null || trimpData.isEmpty()) {
            AppLogger.d(TAG, "generateChart: No data provided, showing empty chart");
            return generateEmptyChart();
        }

        // DEBUG: Log layer states and data sizes
        AppLogger.d(TAG, "generateChart: Layer states received - showTrimp=" + layerStates.showTrimp +
                ", showAcwrPol=" + layerStates.showAcwrPol +
                ", show7day=" + layerStates.show7day +
                ", showRhr=" + layerStates.showRhr +
                ", showHrv=" + layerStates.showHrv);

        AppLogger.d(TAG, "generateChart: ACWR data size=" + (acwrData != null ? acwrData.size() : 0) +
                ", polarizedData size=" + (polarizedData != null ? polarizedData.size() : 0));

        AppLogger.d(TAG, "generateChart: Generating chart with " + trimpData.size() +
                " days, max TRIMP: " + maxTrimpScore + ", max ACWR: " + maxAcwrValue +
                ", zoom: " + zoomFactor);

        int numBars = trimpData.size();
        float barWidth = (float) chartAreaWidth / numBars;
        float barSpacing = Math.max(2, barWidth * 0.1f); // 10% spacing, min 2px
        float actualBarWidth = barWidth - barSpacing;

        // Calculate point size based on bar width (30% of bar width, min 4px)
        float pointSize = Math.max(4, actualBarWidth * 0.3f);

        // Calculate label frequency based on available space and zoom factor
        int labelStep = calculateLabelStep(numBars, actualBarWidth + barSpacing);

        StringBuilder svg = new StringBuilder();
        svg.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        svg.append(String.format(Locale.US,
                "<svg width=\"%d\" height=\"%d\" xmlns=\"http://www.w3.org/2000/svg\">\n",
                chartWidth, chartHeight));

        // Add background
        svg.append("  <rect width=\"100%\" height=\"100%\" fill=\"transparent\"/>\n");

        // ========== LAYER 0: FRAMEWORK (always drawn, bottommost) ==========

        // Draw axis lines (both charts)
        drawAxisLines(svg);

        // Draw separator line between charts
        drawSeparatorLine(svg);

        // ========== LAYER 1: TRIMP LAYER (if enabled) ==========

        if (layerStates.showTrimp) {
            AppLogger.d(TAG, "generateChart: Drawing TRIMP layer");
            // Draw top chart bars (TRIMP scores)
            drawTopChartBars(svg, trimpData, maxTrimpScore,
                    marginTop, topChartHeight,
                    actualBarWidth, barSpacing);

            // Draw top chart grid and labels (on top of bars)
            drawTopGrid(svg, maxTrimpScore);

            // Draw bottom chart bars (time zones)
            drawBottomChartBars(svg, trimpData,
                    marginTop + topChartHeight, bottomChartHeight,
                    actualBarWidth, barSpacing);

            // Draw 80% line on bottom chart (on top of bars)
            draw80PercentLine(svg);
        } else {
            AppLogger.d(TAG, "generateChart: TRIMP layer disabled");
        }

        // ========== LAYER 2: ACWR/POLARIZED LAYER (if enabled) ==========
        // This layer draws ON TOP of TRIMP layer

        if (layerStates.showAcwrPol) {
            AppLogger.d(TAG, "generateChart: Drawing ACWR/POL layer");

            // Draw ACWR line and zones on TOP CHART (above separator)
            if (acwrData != null && !acwrData.isEmpty()) {
                AppLogger.d(TAG, "generateChart: Drawing ACWR zones and line with " + acwrData.size() + " data points");
                // First draw zones (background), then line and points (foreground)
                drawAcwrZones(svg, marginTop, topChartHeight);
                drawAcwrLine(svg, acwrData,
                        marginTop, topChartHeight,
                        actualBarWidth, barSpacing, pointSize);
            } else {
                AppLogger.d(TAG, "generateChart: No ACWR data available to draw");
            }

            // Draw Polarized line on BOTTOM CHART (below separator)
            if (polarizedData != null && !polarizedData.isEmpty()) {
                AppLogger.d(TAG, "generateChart: Drawing Polarized line with " + polarizedData.size() + " data points");
                drawPolarizedLine(svg, polarizedData,
                        marginTop + topChartHeight, bottomChartHeight,
                        actualBarWidth, barSpacing, pointSize);
            } else {
                AppLogger.d(TAG, "generateChart: No Polarized data available to draw");
            }
        } else {
            AppLogger.d(TAG, "generateChart: ACWR/POL layer disabled");
        }

        // ========== LAYER 3+: Future layers will be added here ==========

        // Draw date labels (always on top of everything)
        drawVerticalDateLabels(svg, trimpData, marginTop + topChartHeight + bottomChartHeight,
                actualBarWidth, barSpacing, labelStep);

        svg.append("</svg>");

        // Store for saving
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

        // Line thickness: 4px base, scales with zoom
        int lineThickness = Math.max(3, (int)(4 * zoomFactor));

        // Strong dash pattern: 10px line, 5px gap
        String dashPattern = "10,5";

        // Draw the line (full width, over the bars)
        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"%s\"/>\n",
                marginLeft, y80, chartWidth - marginRight, y80,
                colorGrid & 0xFFFFFF, lineThickness, dashPattern));

        // Draw "80%" label on the left
        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));
        svg.append(String.format(Locale.US,
                "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">80%%</text>\n",
                marginLeft - 8, y80 + fontSize/3, fontSize, colorText & 0xFFFFFF));
    }

    /**
     * Draw ACWR line and points on top chart
     * Values are capped at 4.0 for safety
     */
    private void drawAcwrLine(StringBuilder svg,
                              List<ChartDataRepository.MetricsDayData> data,
                              int yOffset, int chartHeight,
                              float barWidth, float barSpacing,
                              float pointSize) {
        if (data.size() < 2) return;

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        // First draw the zone backgrounds (fixed to 4.0 scale)
        drawAcwrZones(svg, yOffset, chartHeight);

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;

        for (int i = 0; i < data.size(); i++) {
            ChartDataRepository.MetricsDayData day = data.get(i);

            // Cap value at 4.0 for safety
            double cappedValue = Math.min(day.value, 4.0);
            if (cappedValue != day.value) {
                AppLogger.d(TAG, "ACWR value capped from " + day.value + " to 4.0 for date " + day.displayDate);
            }

            float y = yBottom - (float)(chartHeight * (cappedValue / 4.0));
            float currentX = x + (i * (barWidth + barSpacing));

            // Ensure y is within chart bounds
            y = Math.max(yOffset, Math.min(yBottom, y));

            // Draw line segment
            if (prevX != null && prevY != null) {
                svg.append(String.format(Locale.US,
                        "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                        prevX, prevY, currentX, y, colorSecondary & 0xFFFFFF));
            }

            prevX = currentX;
            prevY = y;
        }

        // Draw points (on top of lines)
        for (int i = 0; i < data.size(); i++) {
            ChartDataRepository.MetricsDayData day = data.get(i);

            // Cap value at 4.0 for safety
            double cappedValue = Math.min(day.value, 4.0);
            float y = yBottom - (float)(chartHeight * (cappedValue / 4.0));
            float currentX = x + (i * (barWidth + barSpacing));

            // Ensure y is within chart bounds
            y = Math.max(yOffset, Math.min(yBottom, y));

            // Draw point
            svg.append(String.format(Locale.US,
                    "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                    currentX, y, pointSize, colorSecondary & 0xFFFFFF));
        }
    }

    /**
     * Draw ACWR zone: green background between 0.8 and 1.3 with boundary lines
     * and zone labels
     */
    private void drawAcwrZones(StringBuilder svg, int yOffset, int chartHeight) {
        int yBottom = yOffset + chartHeight;

        // Fixed thresholds relative to 4.0 max
        float y0_8 = yBottom - (float)(chartHeight * (0.8 / 4.0));
        float y1_3 = yBottom - (float)(chartHeight * (1.3 / 4.0));

        // Ensure positions are within chart bounds
        y0_8 = Math.max(yOffset, Math.min(yBottom, y0_8));
        y1_3 = Math.max(yOffset, Math.min(yBottom, y1_3));

        // Make sure boundaries are in correct order (0.8 above 1.3)
        float topBoundary = Math.min(y0_8, y1_3);
        float bottomBoundary = Math.max(y0_8, y1_3);
        float zoneHeight = bottomBoundary - topBoundary;

        if (zoneHeight > 0) {
            // ========== GREEN BACKGROUND (40% opacity) ==========
            int greenBackground = (colorLow & 0xFFFFFF) | 0x66000000;

            svg.append(String.format(Locale.US,
                    "  <rect x=\"%d\" y=\"%.1f\" width=\"%d\" height=\"%.1f\" fill=\"#%08X\"/>\n",
                    marginLeft, topBoundary, chartAreaWidth, zoneHeight,
                    greenBackground));

            // ========== BOUNDARY LINES ==========
            int lineThickness = Math.max(1, (int)(2 * zoomFactor));

            // Line at 0.8 (top boundary)
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, topBoundary, chartWidth - marginRight, topBoundary,
                    colorSecondary & 0xFFFFFF, lineThickness));

            // Line at 1.3 (bottom boundary)
            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"5,3\"/>\n",
                    marginLeft, bottomBoundary, chartWidth - marginRight, bottomBoundary,
                    colorSecondary & 0xFFFFFF, lineThickness));

            // ========== ZONE LABELS ==========
            // Use same font size as date labels
            int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

            // Calculate vertical centers for each zone with CORRECT variable names
            float upperZoneCenter = yOffset + (topBoundary - yOffset) / 2;        // Zone ABOVE green (>1.3)
            float middleZoneCenter = topBoundary + zoneHeight / 2;                // Green zone (0.8-1.3)
            float lowerZoneCenter = bottomBoundary + (yBottom - bottomBoundary) / 2; // Zone BELOW green (<0.8)

            // Horizontal center of chart
            float textX = marginLeft + chartAreaWidth / 2;

            // Draw zone labels
            // UPPER zone (>1.3): "high / injury risk" (top of chart)
            float textY = upperZoneCenter + fontSize/3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">high / injury risk</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));

            // MIDDLE zone (0.8-1.3): "sweet spot"
            textY = middleZoneCenter + fontSize/3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">sweet spot</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));

            // LOWER zone (<0.8): "low / under-training" (bottom of chart)
            textY = lowerZoneCenter + fontSize/3;
            svg.append(String.format(Locale.US,
                    "  <text x=\"%.1f\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"middle\">low / under-training</text>\n",
                    textX, textY, fontSize, colorText & 0xFFFFFF));
        }
    }

    /**
     * Draw Polarized line and points on bottom chart
     * Values are capped at 0-100% for safety
     */
    private void drawPolarizedLine(StringBuilder svg,
                                   List<ChartDataRepository.MetricsDayData> data,
                                   int yOffset, int chartHeight,
                                   float barWidth, float barSpacing,
                                   float pointSize) {
        if (data.size() < 2) return;

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;

        for (int i = 0; i < data.size(); i++) {
            ChartDataRepository.MetricsDayData day = data.get(i);

            // Cap value between 0 and 100
            double cappedValue = Math.max(0, Math.min(day.value, 100.0));
            if (cappedValue != day.value) {
                AppLogger.d(TAG, "Polarized value capped from " + day.value + " to " + cappedValue +
                        "% for date " + day.displayDate);
            }

            float y = yBottom - (float)(chartHeight * (cappedValue / 100.0));
            float currentX = x + (i * (barWidth + barSpacing));

            // Ensure y is within chart bounds
            y = Math.max(yOffset, Math.min(yBottom, y));

            // Draw line segment
            if (prevX != null && prevY != null) {
                svg.append(String.format(Locale.US,
                        "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                        prevX, prevY, currentX, y, colorSecondary & 0xFFFFFF));
            }

            prevX = currentX;
            prevY = y;
        }

        // Draw points (on top of lines)
        for (int i = 0; i < data.size(); i++) {
            ChartDataRepository.MetricsDayData day = data.get(i);

            // Cap value between 0 and 100
            double cappedValue = Math.max(0, Math.min(day.value, 100.0));
            float y = yBottom - (float)(chartHeight * (cappedValue / 100.0));
            float currentX = x + (i * (barWidth + barSpacing));

            // Ensure y is within chart bounds
            y = Math.max(yOffset, Math.min(yBottom, y));

            // Draw point
            svg.append(String.format(Locale.US,
                    "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                    currentX, y, pointSize, colorSecondary & 0xFFFFFF));
        }
    }

    private int calculateLabelStep(int numBars, float barTotalWidth) {
        // Increase minimum spacing proportionally to zoom factor
        int minSpacing = (int) (MIN_LABEL_SPACING * zoomFactor);
        int maxLabels = chartAreaWidth / minSpacing;
        int step = Math.max(1, numBars / maxLabels);
        return step;
    }

    private void drawTopChartBars(StringBuilder svg,
                                  List<ChartDataRepository.TrimpDayData> data,
                                  double maxTrimpScore,
                                  int yOffset, int chartHeight,
                                  float barWidth, float barSpacing) {
        float x = marginLeft + barSpacing/2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < data.size(); i++) {
            ChartDataRepository.TrimpDayData day = data.get(i);

            float barHeight = (float) (chartHeight * day.totalTrimp / maxTrimpScore);
            float yBarTop = yBottom - barHeight;

            // Calculate segment heights (proportional to scores)
            float totalScore = (float) (day.scoreLow + day.scoreModerate + day.scoreHigh);
            if (totalScore > 0) {
                float lowHeight = barHeight * (float) day.scoreLow / totalScore;
                float moderateHeight = barHeight * (float) day.scoreModerate / totalScore;
                float highHeight = barHeight * (float) day.scoreHigh / totalScore;

                // Start from the TOP of the bar and draw segments downward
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

            x += barWidth + barSpacing;
        }
    }

    private void drawBottomChartBars(StringBuilder svg,
                                     List<ChartDataRepository.TrimpDayData> data,
                                     int yOffset, int chartHeight,
                                     float barWidth, float barSpacing) {
        float x = marginLeft + barSpacing/2;
        int yBottom = yOffset + chartHeight;

        for (int i = 0; i < data.size(); i++) {
            ChartDataRepository.TrimpDayData day = data.get(i);

            float totalTime = (float) (day.timeLowSeconds + day.timeModerateSeconds + day.timeHighSeconds);
            if (totalTime > 0) {
                float lowHeight = chartHeight * (float) day.timeLowSeconds / totalTime;
                float moderateHeight = chartHeight * (float) day.timeModerateSeconds / totalTime;
                float highHeight = chartHeight * (float) day.timeHighSeconds / totalTime;

                // Start from the TOP of the chart area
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

            x += barWidth + barSpacing;
        }
    }

    /**
     * Draw vertical date labels to prevent overlap (ALWAYS shown, topmost)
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
            // Always draw the last label, otherwise draw every nth label
            if (i == data.size() - 1 || i % labelStep == 0) {
                ChartDataRepository.TrimpDayData day = data.get(i);

                // For the last label, ensure it's within bounds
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