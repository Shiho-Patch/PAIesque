package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.res.TypedArray;
import android.util.DisplayMetrics;

import androidx.core.content.ContextCompat;

import com.caverock.androidsvg.SVG;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import org.ojrandom.paiesque.data.AppConstants;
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

    private static final float ZONE_LINE_DARKNESS_FACTOR = 0.8f; // darker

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

        // Gap between charts - increased from 20px to 40px base
        this.gapSize = (int)(40 * zoomFactor);  // Doubled gap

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
                             List<ChartDataRepository.RollingScoreData> rollingScores,
                             List<ChartDataRepository.RollingTimeData> rollingTimes,
                             double maxRollingScore,
                             double maxRollingHours,
                             List<ChartDataRepository.MetricsDayData> acwrData,
                             List<ChartDataRepository.MetricsDayData> polarizedScoreData,
                             List<ChartDataRepository.MetricsDayData> polarizedLowData,
                             List<ChartDataRepository.MetricsDayData> polarizedLowModData,
                             List<ChartDataRepository.MetricsDayData> rollingPolarizedData,
                             List<ChartDataRepository.RhrDayData> rhrData,
                             List<ChartDataRepository.HrvDayData> hrvData,
                             double maxTrimpScore,
                             double maxAcwrValue,
                             double[] rhrRange,
                             double avgRhr,
                             double[] hrvRange,
                             double avgHrv,
                             int currentTrimpMethod,
                             boolean showPaiTimeLine,
                             LayerStates layerStates,
                             double targetLow,
                             double targetModerate,
                             double targetHigh) {

        AppLogger.d(TAG, "=== TrimpChartGenerator.generateChart START ===");

        if (allDates == null || allDates.isEmpty()) {
            AppLogger.d(TAG, "generateChart: No dates provided, showing empty chart");
            return generateEmptyChart();
        }

        AppLogger.d(TAG, "generateChart: Input parameters:");
        AppLogger.d(TAG, "  allDates size: " + allDates.size());
        AppLogger.d(TAG, "  trimpData: " + (trimpData != null ? trimpData.size() : "null"));
        AppLogger.d(TAG, "  rollingScores: " + (rollingScores != null ? rollingScores.size() : "null"));
        AppLogger.d(TAG, "  rollingTimes: " + (rollingTimes != null ? rollingTimes.size() : "null"));
        AppLogger.d(TAG, "  acwrData: " + (acwrData != null ? acwrData.size() : "null"));
        AppLogger.d(TAG, "  polarizedScoreData: " + (polarizedScoreData != null ? polarizedScoreData.size() : "null"));
        AppLogger.d(TAG, "  polarizedLowData: " + (polarizedLowData != null ? polarizedLowData.size() : "null"));
        AppLogger.d(TAG, "  polarizedLowModData: " + (polarizedLowModData != null ? polarizedLowModData.size() : "null"));
        AppLogger.d(TAG, "  rollingPolarizedData: " + (rollingPolarizedData != null ? rollingPolarizedData.size() : "null"));
        AppLogger.d(TAG, "  rhrData: " + (rhrData != null ? rhrData.size() : "null"));
        AppLogger.d(TAG, "  hrvData: " + (hrvData != null ? hrvData.size() : "null"));
        AppLogger.d(TAG, "  maxRollingScore: " + maxRollingScore);
        AppLogger.d(TAG, "  maxRollingHours: " + maxRollingHours);
        AppLogger.d(TAG, "  maxTrimpScore: " + maxTrimpScore);
        AppLogger.d(TAG, "  maxAcwrValue: " + maxAcwrValue);
        AppLogger.d(TAG, "  currentTrimpMethod: " + currentTrimpMethod);
        AppLogger.d(TAG, "  showPaiTimeLine: " + showPaiTimeLine);
        AppLogger.d(TAG, "  layerStates - showTrimp=" + layerStates.showTrimp +
                ", showAcwrPol=" + layerStates.showAcwrPol +
                ", show7day=" + layerStates.show7day +
                ", showRhr=" + layerStates.showRhr +
                ", showHrv=" + layerStates.showHrv);
        AppLogger.d(TAG, "  targets: low=" + targetLow + ", mod=" + targetModerate + ", high=" + targetHigh);

        // Log first few dates to verify
        StringBuilder dates = new StringBuilder("Dates: ");
        for (int i = 0; i < Math.min(3, allDates.size()); i++) {
            if (i > 0) dates.append(", ");
            dates.append(allDates.get(i));
        }
        if (allDates.size() > 3) dates.append("...");
        AppLogger.d(TAG, dates.toString());

        // Detailed logging for 7-day mode
        if (layerStates.show7day) {
            AppLogger.d(TAG, "=== 7-day mode detailed debug ===");
            AppLogger.d(TAG, "rollingScores null? " + (rollingScores == null));
            if (rollingScores != null) {
                AppLogger.d(TAG, "rollingScores size: " + rollingScores.size());
                if (!rollingScores.isEmpty()) {
                    // Log first 3 entries
                    for (int i = 0; i < Math.min(3, rollingScores.size()); i++) {
                        ChartDataRepository.RollingScoreData day = rollingScores.get(i);
                        AppLogger.d(TAG, String.format("rollingScores[%d]: date=%s, low=%.1f, mod=%.1f, high=%.1f, total=%.1f",
                                i, day.date, day.low, day.moderate, day.high, day.total));
                    }
                }
            }

            AppLogger.d(TAG, "rollingTimes null? " + (rollingTimes == null));
            if (rollingTimes != null) {
                AppLogger.d(TAG, "rollingTimes size: " + rollingTimes.size());
                if (!rollingTimes.isEmpty()) {
                    // Log first 3 entries
                    for (int i = 0; i < Math.min(3, rollingTimes.size()); i++) {
                        ChartDataRepository.RollingTimeData day = rollingTimes.get(i);
                        AppLogger.d(TAG, String.format("rollingTimes[%d]: date=%s, low=%.1f, mod=%.1f, high=%.1f, hours=%.1f",
                                i, day.date, day.lowSeconds, day.moderateSeconds, day.highSeconds, day.totalHours));
                    }
                }
            }
        }

        // Detailed logging for ACWR/POL mode
        if (layerStates.showAcwrPol) {
            AppLogger.d(TAG, "=== ACWR/POL mode detailed debug ===");
            AppLogger.d(TAG, "acwrData null? " + (acwrData == null));
            if (acwrData != null) {
                AppLogger.d(TAG, "acwrData size: " + acwrData.size());
                if (!acwrData.isEmpty()) {
                    ChartDataRepository.MetricsDayData first = acwrData.get(0);
                    AppLogger.d(TAG, "first acwr: date=" + first.date + ", value=" + first.value);
                }
            }

            if (layerStates.show7day) {
                AppLogger.d(TAG, "rollingPolarizedData null? " + (rollingPolarizedData == null));
                if (rollingPolarizedData != null) {
                    AppLogger.d(TAG, "rollingPolarizedData size: " + rollingPolarizedData.size());
                    if (!rollingPolarizedData.isEmpty()) {
                        ChartDataRepository.MetricsDayData first = rollingPolarizedData.get(0);
                        AppLogger.d(TAG, "first rollingPolarized: date=" + first.date + ", value=" + first.value);
                    }
                }
            } else {
                AppLogger.d(TAG, "polarizedScoreData null? " + (polarizedScoreData == null));
                if (polarizedScoreData != null) {
                    AppLogger.d(TAG, "polarizedScoreData size: " + polarizedScoreData.size());
                }
                AppLogger.d(TAG, "polarizedLowData null? " + (polarizedLowData == null));
                if (polarizedLowData != null) {
                    AppLogger.d(TAG, "polarizedLowData size: " + polarizedLowData.size());
                }
                AppLogger.d(TAG, "polarizedLowModData null? " + (polarizedLowModData == null));
                if (polarizedLowModData != null) {
                    AppLogger.d(TAG, "polarizedLowModData size: " + polarizedLowModData.size());
                }
            }
        }

        int numBars = allDates.size();
        float barWidth = (float) chartAreaWidth / numBars;
        float barSpacing = Math.max(2, barWidth * 0.1f);
        float actualBarWidth = barWidth - barSpacing;
        float pointSize = Math.max(4, actualBarWidth * 0.3f);
        int labelStep = calculateLabelStep(numBars, actualBarWidth + barSpacing);

        AppLogger.d(TAG, String.format("Layout: numBars=%d, barWidth=%.1f, barSpacing=%.1f, actualBarWidth=%.1f, pointSize=%.1f, labelStep=%d",
                numBars, barWidth, barSpacing, actualBarWidth, pointSize, labelStep));

        StringBuilder svg = new StringBuilder();
        svg.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        svg.append(String.format(Locale.US,
                "<svg width=\"%d\" height=\"%d\" xmlns=\"http://www.w3.org/2000/svg\">\n",
                chartWidth, chartHeight));

        svg.append("  <rect width=\"100%\" height=\"100%\" fill=\"transparent\"/>\n");

        // ========== LAYER 0: FRAMEWORK ==========
        AppLogger.d(TAG, "Drawing axis lines");
        drawAxisLines(svg);

        // ========== LAYER 1: MAIN CHART (TRIMP or ROLLING) ==========
        if (layerStates.showTrimp) {
            AppLogger.d(TAG, "Drawing TRIMP layers");
            // Top chart - TRIMP bars
            drawTopChartBars(svg, allDates, trimpData, maxTrimpScore,
                    topChartTop, topChartHeight,
                    actualBarWidth, barSpacing);

            // Bottom chart - time zones (now in minutes)
            drawBottomChartBars(svg, allDates, trimpData,
                    bottomChartTop, bottomChartHeight,
                    actualBarWidth, barSpacing);

            // Only show TRIMP grid lines and labels when RHR is OFF
            if (!layerStates.showRhr) {
                drawTopGrid(svg, maxTrimpScore);
            }
        } else if (layerStates.show7day) {
            AppLogger.d(TAG, "Drawing 7-day rolling layers");

            // Top chart - Rolling scores
            if (rollingScores != null && !rollingScores.isEmpty() && maxRollingScore > 0) {
                AppLogger.d(TAG, "Drawing rolling score layer with " + rollingScores.size() + " scores");
                drawRollingScoreLayer(svg, allDates, rollingScores, maxRollingScore,
                        topChartTop, topChartHeight,
                        actualBarWidth, barSpacing);
            } else {
                AppLogger.d(TAG, "Skipping rolling score layer - no data");
            }

            // Bottom chart - Rolling times
            if (rollingTimes != null && !rollingTimes.isEmpty() && maxRollingHours > 0) {
                AppLogger.d(TAG, "Drawing rolling time layer with " + rollingTimes.size() + " times");
                drawRollingTimeLayer(svg, allDates, rollingTimes, maxRollingHours,
                        bottomChartTop, bottomChartHeight,
                        actualBarWidth, barSpacing);
            } else {
                AppLogger.d(TAG, "Skipping rolling time layer - no data");
            }

            // Draw zone percentage lines (below blue line)
            if (layerStates.showAcwrPol && rollingTimes != null && !rollingTimes.isEmpty()) {
                AppLogger.d(TAG, "Drawing rolling zone percentage lines");
                drawRollingZonePercentageLines(svg, allDates, rollingTimes,
                        bottomChartTop, bottomChartHeight,
                        actualBarWidth, barSpacing, pointSize,
                        targetLow, targetModerate, targetHigh);
            }

            // Draw red 100 line only if PAI method is selected
            if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
                AppLogger.d(TAG, "Drawing 100% line for PAI method");
                draw100PercentLine(svg, maxRollingScore);

                // Draw PAI time correlation line if enabled
                if (showPaiTimeLine) {
                    double targetHours = calculatePaiTargetHours(rollingScores, rollingTimes);
                    if (targetHours > 0) {
                        AppLogger.d(TAG, "Drawing PAI time line with target=" + targetHours + "h");
                        drawPaiTimeLine(svg, targetHours, maxRollingHours);
                    }
                }
            }
        }

        // ========== LAYER 2: ACWR/POLARIZED LAYER ==========
        if (layerStates.showAcwrPol) {
            AppLogger.d(TAG, "Drawing ACWR/POLARIZED layers");

            if (acwrData != null && !acwrData.isEmpty()) {
                AppLogger.d(TAG, "Drawing ACWR zones and line with " + acwrData.size() + " points");
                drawAcwrZones(svg, topChartTop, topChartHeight);
                drawAcwrLine(svg, allDates, acwrData,
                        topChartTop, topChartHeight,
                        actualBarWidth, barSpacing, pointSize);
            } else {
                AppLogger.d(TAG, "No ACWR data to draw");
            }

            // Draw appropriate polarized lines based on which main layer is active
            if (layerStates.show7day) {
                // 7-day rolling mode: draw single polarized line from rolling times
                if (rollingPolarizedData != null && !rollingPolarizedData.isEmpty()) {
                    AppLogger.d(TAG, "Drawing rolling polarized line with " + rollingPolarizedData.size() + " points");
                    drawRollingPolarizedLine(svg, allDates, rollingPolarizedData,
                            bottomChartTop, bottomChartHeight,
                            actualBarWidth, barSpacing, pointSize);
                } else {
                    AppLogger.d(TAG, "No rolling polarized data to draw");
                }
            } else {
                // TRIMP mode: draw three polarized lines
                if (polarizedScoreData != null && !polarizedScoreData.isEmpty() &&
                        polarizedLowData != null && !polarizedLowData.isEmpty() &&
                        polarizedLowModData != null && !polarizedLowModData.isEmpty()) {

                    AppLogger.d(TAG, String.format("Drawing polarized lines: score=%d, low=%d, lowMod=%d",
                            polarizedScoreData.size(), polarizedLowData.size(), polarizedLowModData.size()));

                    drawPolarizedLine(svg, allDates,
                            polarizedScoreData,
                            polarizedLowData,
                            polarizedLowModData,
                            bottomChartTop, bottomChartHeight,
                            actualBarWidth, barSpacing, pointSize);
                } else {
                    AppLogger.d(TAG, "Missing polarized data for TRIMP mode");
                }
            }
        }

        // ========== LAYER 3: RHR LAYER ==========
        if (layerStates.showRhr && rhrData != null && !rhrData.isEmpty()) {
            AppLogger.d(TAG, "Drawing RHR line with " + rhrData.size() + " points");
            drawRhrLine(svg, allDates, rhrData,
                    topChartTop, topChartHeight,
                    actualBarWidth, barSpacing, pointSize,
                    rhrRange, avgRhr);
        }

        // ========== LAYER 4: HRV LAYER ==========
        if (layerStates.showHrv && hrvData != null && !hrvData.isEmpty()) {
            AppLogger.d(TAG, "Drawing HRV line with " + hrvData.size() + " points");
            drawHrvLine(svg, allDates, hrvData,
                    topChartTop, topChartHeight,
                    actualBarWidth, barSpacing, pointSize,
                    hrvRange, avgHrv);
        }

        // ========== DRAW LABELS ==========
        AppLogger.d(TAG, "Drawing labels");
        drawLabels(svg, allDates, trimpData, maxTrimpScore,
                rollingScores, maxRollingScore,
                rollingTimes, maxRollingHours,
                rhrData, hrvData,
                rhrRange, hrvRange,
                layerStates,
                actualBarWidth, barSpacing, labelStep);

        svg.append("</svg>");

        this.lastGeneratedSvgString = svg.toString();

        AppLogger.d(TAG, "SVG generated, length: " + svg.length() + " characters");
        AppLogger.d(TAG, "=== TrimpChartGenerator.generateChart END ===");

        try {
            return SVG.getFromString(lastGeneratedSvgString);
        } catch (Exception e) {
            AppLogger.e(TAG, "Error creating SVG", e);
            return null;
        }
    }

    private void drawRollingScoreLayer(StringBuilder svg,
                                       List<LocalDate> allDates,
                                       List<ChartDataRepository.RollingScoreData> rollingScores,
                                       double maxScore,
                                       int yOffset, int chartHeight,
                                       float barWidth, float barSpacing) {

        if (rollingScores == null || rollingScores.isEmpty() || maxScore <= 0) {
            AppLogger.d(TAG, "drawRollingScoreLayer: no data to draw - rollingScores=" +
                    (rollingScores != null ? rollingScores.size() : "null") +
                    ", maxScore=" + maxScore);
            return;
        }

        AppLogger.d(TAG, "drawRollingScoreLayer: drawing " + rollingScores.size() +
                " bars with maxScore=" + maxScore);

        // Create map for quick lookup
        Map<LocalDate, ChartDataRepository.RollingScoreData> scoreMap = new HashMap<>();
        for (ChartDataRepository.RollingScoreData day : rollingScores) {
            scoreMap.put(day.date, day);
        }

        float x = marginLeft + barSpacing/2;
        int yBottom = yOffset + chartHeight;

        int barsDrawn = 0;
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            ChartDataRepository.RollingScoreData day = scoreMap.get(date);
            if (day != null) {
                barsDrawn++;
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
        }

        AppLogger.d(TAG, "drawRollingScoreLayer: drew " + barsDrawn + " bars out of " + allDates.size() + " dates");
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

        float x = marginLeft + barSpacing/2;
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
     * Draw axis lines for both charts
     */
    private void drawAxisLines(StringBuilder svg) {
        int axisThickness = Math.max(1, (int)(2 * zoomFactor));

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
     * Draw the 80% line on bottom chart
     */
    private void draw80PercentLine(StringBuilder svg) {
        float y80 = bottomChartTop + (bottomChartHeight * 0.2f);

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
     * Draw the line at value 100 on top chart (ROLLING layer)
     * Thick red line at the 100 value position - only shown when PAI method is active
     */
    private void draw100PercentLine(StringBuilder svg, double maxRollingValue) {
        if (maxRollingValue <= 0) return;

        // Calculate y-position for value 100
        float y100 = topChartTop + (float)(topChartHeight * (1 - 100.0 / maxRollingValue));

        // Ensure within chart bounds
        y100 = Math.max(topChartTop, Math.min(topChartBottom, y100));

        // Very thick line: 8px base, scales with zoom
        int lineThickness = Math.max(6, (int)(8 * zoomFactor));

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
                    marginLeft - 8, y + fontSize/3, fontSize, colorText & 0xFFFFFF, value));
        }
    }

    /**
     * Draw ACWR zones
     */
    private void drawAcwrZones(StringBuilder svg, int yOffset, int chartHeight) {
        int yBottom = yOffset + chartHeight;

        float y0_8 = yBottom - (float)(chartHeight * (0.8 / ACWR_MAX_VALUE));
        float y1_3 = yBottom - (float)(chartHeight * (1.3 / ACWR_MAX_VALUE));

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

            // Solid boundary lines using ACWR line color
            int lineThickness = Math.max(2, (int)(2 * zoomFactor));

            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
                    marginLeft, topBoundary, chartWidth - marginRight, topBoundary,
                    colorSecondary & 0xFFFFFF, lineThickness));

            svg.append(String.format(Locale.US,
                    "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\"/>\n",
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
     * Draw ACWR line - now with double thickness (4px instead of 2)
     */
    private void drawAcwrLine(StringBuilder svg,
                              List<LocalDate> allDates,
                              List<ChartDataRepository.MetricsDayData> data,
                              int yOffset, int chartHeight,
                              float barWidth, float barSpacing,
                              float pointSize) {
        if (data.size() < 2) return;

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

        // Draw lines between points with DOUBLE thickness (4 instead of 2)
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y = yBottom - (float)(chartHeight * (value / ACWR_MAX_VALUE));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"4\"/>\n",
                                prevX, prevY, currentX, y, BLUE_COLOR));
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

        // Draw points (original size, unchanged)
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y = yBottom - (float)(chartHeight * (value / ACWR_MAX_VALUE));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, BLUE_COLOR));
            }
        }
    }

    /**
     * Draw Polarized lines - now draws three lines:
     * - Original polarized score (0-100)
     * - Low zone percentage (lowPct)
     * - Low+Moderate zone percentage (lowPct + modPct)
     * All scaled independently to their max values
     */
    private void drawPolarizedLine(StringBuilder svg,
                                   List<LocalDate> allDates,
                                   List<ChartDataRepository.MetricsDayData> polarizedData,
                                   List<ChartDataRepository.MetricsDayData> lowPctData,
                                   List<ChartDataRepository.MetricsDayData> lowModPctData,
                                   int yOffset, int chartHeight,
                                   float barWidth, float barSpacing,
                                   float pointSize) {

        // Draw each line with its own scaling
        drawPolarizedMetricLine(svg, allDates, polarizedData, yOffset, chartHeight,
                barWidth, barSpacing, pointSize, "score");
        drawPolarizedMetricLine(svg, allDates, lowPctData, yOffset, chartHeight,
                barWidth, barSpacing, pointSize, "low");
        drawPolarizedMetricLine(svg, allDates, lowModPctData, yOffset, chartHeight,
                barWidth, barSpacing, pointSize, "lowMod");
    }

    /**
     * Helper method to draw a single polarized metric line
     * For score line: uses fixed 0-100 scale, includes points (blue)
     * For low and low+mod lines: scaled to their own max, no points (colorSecondary)
     */
    private void drawPolarizedMetricLine(StringBuilder svg,
                                         List<LocalDate> allDates,
                                         List<ChartDataRepository.MetricsDayData> data,
                                         int yOffset, int chartHeight,
                                         float barWidth, float barSpacing,
                                         float pointSize,
                                         String metricName) {
        if (data == null || data.size() < 2) return;

        // Determine line color
        int lineColor = metricName.equals("score") ? BLUE_COLOR : (colorSecondary & 0xFFFFFF);

        // Find max value for scaling (only needed for low/lowMod lines)
        double maxValue = 0;
        if (!metricName.equals("score")) {
            for (ChartDataRepository.MetricsDayData day : data) {
                if (day.value > maxValue) maxValue = day.value;
            }
            if (maxValue <= 0) return;
        }

        // Create map for quick lookup
        Map<LocalDate, Double> valueMap = new HashMap<>();
        for (ChartDataRepository.MetricsDayData day : data) {
            valueMap.put(day.date, day.value);
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        // Draw lines between points
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y;
                if (metricName.equals("score")) {
                    // Score line: use fixed 0-100 scale (no scaling to max)
                    y = yBottom - (float)(chartHeight * (value / 100.0));
                } else {
                    // Low and low+mod lines: scale to their own max
                    y = yBottom - (float)(chartHeight * (value / maxValue));
                }
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"2\"/>\n",
                                prevX, prevY, currentX, y, lineColor));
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

        // Draw points only for the score line (in blue)
        if (metricName.equals("score")) {
            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                Double value = valueMap.get(date);
                if (value != null) {
                    float y = yBottom - (float)(chartHeight * (value / 100.0));
                    y = Math.max(yOffset, Math.min(yBottom, y));

                    svg.append(String.format(Locale.US,
                            "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                            currentX, y, pointSize, BLUE_COLOR));
                }
            }
        }

        AppLogger.d(TAG, "drawPolarizedMetricLine: " + metricName +
                (metricName.equals("score") ? " (blue, fixed 0-100 scale)" : " max=" + maxValue));
    }

    /**
     * Draw a single polarized line (0-100 scale) for 7-day rolling mode
     * Now with double thickness (4px instead of 2)
     */
    private void drawRollingPolarizedLine(StringBuilder svg,
                                          List<LocalDate> allDates,
                                          List<ChartDataRepository.MetricsDayData> data,
                                          int yOffset, int chartHeight,
                                          float barWidth, float barSpacing,
                                          float pointSize) {
        if (data == null || data.size() < 2) return;

        // Create map for quick lookup
        Map<LocalDate, Double> valueMap = new HashMap<>();
        for (ChartDataRepository.MetricsDayData day : data) {
            valueMap.put(day.date, day.value);
        }

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        // Draw lines between points with DOUBLE thickness (4 instead of 2)
        Float prevX = null;
        Float prevY = null;
        LocalDate prevDate = null;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                // Scale to fixed 0-100 range
                float y = yBottom - (float)(chartHeight * (value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                if (prevX != null && prevY != null && prevDate != null) {
                    if (date.minusDays(1).equals(prevDate)) {
                        svg.append(String.format(Locale.US,
                                "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"4\"/>\n",
                                prevX, prevY, currentX, y, BLUE_COLOR));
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

        // Draw points (original size, unchanged)
        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double value = valueMap.get(date);
            if (value != null) {
                float y = yBottom - (float)(chartHeight * (value / 100.0));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX, y, pointSize, BLUE_COLOR));
            }
        }
    }

    /**
     * Draw the PAI time correlation line on bottom chart
     * Shows how many hours are typically needed to reach 100 PAI
     * Red dashed line, no label
     */
    private void drawPaiTimeLine(StringBuilder svg, double targetHours, double maxHours) {
        if (targetHours <= 0 || maxHours <= 0) return;

        // Calculate y-position for target hours
        float yTarget = bottomChartTop + (float)(bottomChartHeight * (1 - targetHours / maxHours));

        // Ensure within chart bounds
        yTarget = Math.max(bottomChartTop, Math.min(bottomChartBottom, yTarget));

        // Medium thick line: 5px base, scales with zoom
        int lineThickness = Math.max(4, (int)(5 * zoomFactor));

        // Use red to match the top chart 100 line
        int lineColor = 0xFF0000;  // Pure red

        // Dashed line to indicate it's an estimate, not a hard threshold
        String dashPattern = "8,4";

        svg.append(String.format(Locale.US,
                "  <line x1=\"%d\" y1=\"%.1f\" x2=\"%d\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"%d\" stroke-dasharray=\"%s\"/>\n",
                marginLeft, yTarget, chartWidth - marginRight, yTarget,
                lineColor, lineThickness, dashPattern));

        // No label - just the line
    }

    /**
     * Draw RHR line with filled circles - using theme primary color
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
                rhrHrvColor & 0xFFFFFF));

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
                                prevX, prevY, currentX, y, rhrHrvColor & 0xFFFFFF));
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
                        currentX, y, pointSize, rhrHrvColor & 0xFFFFFF));
            }
        }
    }

    /**
     * Draw HRV line with filled squares - using text color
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
                colorText & 0xFFFFFF));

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
                                prevX, prevY, currentX, y, colorText & 0xFFFFFF));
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

        // Draw filled squares - using text color
        float squareSize = pointSize * 2;
        float halfSquare = squareSize / 2;

        for (int i = 0; i < allDates.size(); i++) {
            LocalDate date = allDates.get(i);
            float currentX = x + (i * (barWidth + barSpacing));

            Double hrvValue = hrvMap.get(date);
            if (hrvValue != null) {
                float y = yBottom - (float)(chartHeight * ((hrvValue - min) / range_));
                y = Math.max(yOffset, Math.min(yBottom, y));

                svg.append(String.format(Locale.US,
                        "  <rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#%06X\"/>\n",
                        currentX - halfSquare, y - halfSquare, squareSize, squareSize,
                        colorText & 0xFFFFFF));
            }
        }
    }

    /**
     * Draw three zone percentage lines (low%, moderate%, high%) for 7-day rolling mode
     * All scaled to show proportional closeness to target:
     * - Below target: displayed = (actual / target) * 100
     * - Above target: displayed = 100 - ((actual - target) / (100 - target)) * 100
     *
     * Visual properties:
     * - All lines: double thickness, dashed pattern "5,3", using dark zone colors
     * - All points: circles, 2/3 size, using same dark zone colors
     * - Dark colors ensure visibility on lighter colored bars underneath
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

        float x = marginLeft + barSpacing/2 + barWidth/2;
        int yBottom = yOffset + chartHeight;

        // Smaller points for zone lines (2/3 of original size)
        float zonePointSize = pointSize * 2/3;

        // Dash pattern for all zone lines (same pattern)
        String dashPattern = "5,3";

        // ========== FIRST PASS: Draw lines (dashed, double thickness, dark colors) ==========
        for (int zone = 0; zone < 3; zone++) {
            int lineColor;
            double targetForZone;
            String zoneName;

            switch (zone) {
                case 0:
                    // LOW zone: dark green line
                    lineColor = colorLowDark & 0xFFFFFF;
                    targetForZone = targetLow;
                    zoneName = "LOW";
                    break;
                case 1:
                    // MODERATE zone: dark yellow line
                    lineColor = colorModerateDark & 0xFFFFFF;
                    targetForZone = targetModerate;
                    zoneName = "MODERATE";
                    break;
                default:
                    // HIGH zone: dark red line
                    lineColor = colorHighDark & 0xFFFFFF;
                    targetForZone = targetHigh;
                    zoneName = "HIGH";
                    break;
            }

            // Draw lines between points
            Float prevX = null;
            Float prevY = null;
            LocalDate prevDate = null;
            int pointCount = 0;

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                ChartDataRepository.RollingTimeData day = timeMap.get(date);
                if (day != null) {
                    double totalSeconds = day.lowSeconds + day.moderateSeconds + day.highSeconds;
                    if (totalSeconds > 0) {
                        double actualPercentage = 0;
                        switch (zone) {
                            case 0: actualPercentage = (day.lowSeconds / totalSeconds) * 100; break;
                            case 1: actualPercentage = (day.moderateSeconds / totalSeconds) * 100; break;
                            case 2: actualPercentage = (day.highSeconds / totalSeconds) * 100; break;
                        }

                        // Bidirectional proportional scaling
                        double displayedValue;
                        if (actualPercentage <= targetForZone) {
                            // Below target: scale from 0 to target
                            displayedValue = (actualPercentage / targetForZone) * 100;
                        } else {
                            // Above target: scale from target to 100
                            double excess = actualPercentage - targetForZone;
                            double maxExcess = 100 - targetForZone;
                            displayedValue = 100 - (excess / maxExcess) * 100;
                        }
                        displayedValue = Math.max(0, Math.min(100, displayedValue));

                        // DEBUG: Log first few points for each zone
                        if (pointCount < 3) {
                            AppLogger.d(TAG, String.format("%s ZONE LINE - Date: %s, actual=%.1f%%, target=%.1f%%, displayed=%.1f%%",
                                    zoneName, date.toString(), actualPercentage, targetForZone, displayedValue));
                            pointCount++;
                        }

                        float y = yBottom - (float)(chartHeight * (displayedValue / 100.0));
                        y = Math.max(yOffset, Math.min(yBottom, y));

                        if (prevX != null && prevY != null && prevDate != null) {
                            if (date.minusDays(1).equals(prevDate)) {
                                // DOUBLE THICKNESS: stroke-width="4"
                                svg.append(String.format(Locale.US,
                                        "  <line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\" stroke=\"#%06X\" stroke-width=\"4\" stroke-dasharray=\"%s\"/>\n",
                                        prevX, prevY, currentX, y, lineColor, dashPattern));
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
                } else {
                    prevX = null;
                    prevY = null;
                    prevDate = null;
                }
            }
        }

        // ========== SECOND PASS: Draw points (circles, smaller, same dark colors) ==========
        for (int zone = 0; zone < 3; zone++) {
            int pointColor;
            double targetForZone;
            String zoneName;

            switch (zone) {
                case 0:
                    // LOW zone: dark green points
                    pointColor = colorLowDark & 0xFFFFFF;
                    targetForZone = targetLow;
                    zoneName = "LOW";
                    break;
                case 1:
                    // MODERATE zone: dark yellow points
                    pointColor = colorModerateDark & 0xFFFFFF;
                    targetForZone = targetModerate;
                    zoneName = "MODERATE";
                    break;
                default:
                    // HIGH zone: dark red points
                    pointColor = colorHighDark & 0xFFFFFF;
                    targetForZone = targetHigh;
                    zoneName = "HIGH";
                    break;
            }

            int pointCount = 0;

            for (int i = 0; i < allDates.size(); i++) {
                LocalDate date = allDates.get(i);
                float currentX = x + (i * (barWidth + barSpacing));

                ChartDataRepository.RollingTimeData day = timeMap.get(date);
                if (day != null) {
                    double totalSeconds = day.lowSeconds + day.moderateSeconds + day.highSeconds;
                    if (totalSeconds > 0) {
                        double actualPercentage = 0;
                        switch (zone) {
                            case 0: actualPercentage = (day.lowSeconds / totalSeconds) * 100; break;
                            case 1: actualPercentage = (day.moderateSeconds / totalSeconds) * 100; break;
                            case 2: actualPercentage = (day.highSeconds / totalSeconds) * 100; break;
                        }

                        // Bidirectional proportional scaling
                        double displayedValue;
                        if (actualPercentage <= targetForZone) {
                            // Below target: scale from 0 to target
                            displayedValue = (actualPercentage / targetForZone) * 100;
                        } else {
                            // Above target: scale from target to 100
                            double excess = actualPercentage - targetForZone;
                            double maxExcess = 100 - targetForZone;
                            displayedValue = 100 - (excess / maxExcess) * 100;
                        }
                        displayedValue = Math.max(0, Math.min(100, displayedValue));

                        // DEBUG: Log first few points for each zone
                        if (pointCount < 3) {
                            AppLogger.d(TAG, String.format("%s ZONE POINT - Date: %s, actual=%.1f%%, target=%.1f%%, displayed=%.1f%%",
                                    zoneName, date.toString(), actualPercentage, targetForZone, displayedValue));
                            pointCount++;
                        }

                        float y = yBottom - (float)(chartHeight * (displayedValue / 100.0));
                        y = Math.max(yOffset, Math.min(yBottom, y));

                        // Draw circle with dark zone color
                        svg.append(String.format(Locale.US,
                                "  <circle cx=\"%.1f\" cy=\"%.1f\" r=\"%.1f\" fill=\"#%06X\"/>\n",
                                currentX, y, zonePointSize, pointColor));
                    }
                }
            }
        }

        AppLogger.d(TAG, "=== drawRollingZonePercentageLines complete - targets: low=" +
                targetLow + ", mod=" + targetModerate + ", high=" + targetHigh);
    }

    /**
     * Darken a color by reducing its value/brightness
     * @param color The original color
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
     * Draw all labels based on layer states
     */
    private void drawLabels(StringBuilder svg,
                            List<LocalDate> allDates,
                            List<ChartDataRepository.TrimpDayData> trimpData,
                            double maxTrimpScore,
                            List<ChartDataRepository.RollingScoreData> rollingScores,
                            double maxRollingScore,
                            List<ChartDataRepository.RollingTimeData> rollingTimes,
                            double maxRollingHours,
                            List<ChartDataRepository.RhrDayData> rhrData,
                            List<ChartDataRepository.HrvDayData> hrvData,
                            double[] rhrRange,
                            double[] hrvRange,
                            LayerStates layerStates,
                            float barWidth, float barSpacing,
                            int labelStep) {

        int fontSize = Math.max(10, (int) (chartWidth / 30 * zoomFactor));

        // ========== TOP CHART LEFT SIDE LABELS ==========
        if (layerStates.showRhr) {
            // RHR takes priority - show only RHR labels
            drawRhrLabels(svg, rhrRange, fontSize);
        } else if (layerStates.show7day) {
            // ROLLING layer - show score labels
            drawRollingScoreLabels(svg, maxRollingScore, fontSize);
        } else if (layerStates.showTrimp) {
            // TRIMP layer - show TRIMP score labels
            drawTopGrid(svg, maxTrimpScore);
        }

        // ========== BOTTOM CHART LEFT SIDE LABELS ==========
        // Only show when RHR is OFF
        if (!layerStates.showRhr) {
            if (layerStates.showTrimp) {
                // TRIMP layer - show time labels in minutes
                drawTrimpTimeLabels(svg, trimpData, fontSize);
            } else if (layerStates.show7day) {
                // ROLLING layer - show time labels in hours
                drawRollingTimeLabels(svg, maxRollingHours, fontSize);
            }
        }

        // ========== RIGHT SIDE LABELS (HRV) ==========
        // HRV always shows when toggled on (independent of RHR)
        if (layerStates.showHrv) {
            drawHrvLabels(svg, hrvRange, fontSize);
        }

        // ========== DATE LABELS ==========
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

        drawVerticalDateLabels(svg, labelData, dateLabelsTop,
                barWidth, barSpacing, labelStep);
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
                    marginLeft - 8, y + fontSize/3, fontSize, colorText & 0xFFFFFF, hours));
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
                    marginLeft - 8, y + fontSize/3, fontSize, colorText & 0xFFFFFF, value));
        }
    }

    /**
     * Draw RHR labels on left side - using theme primary color
     */
    private void drawRhrLabels(StringBuilder svg, double[] range, int fontSize) {
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));

            if (value == 0 && min == 0) continue;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"end\">%d</text>\n",
                    marginLeft - 8, y + fontSize/3, fontSize, rhrHrvColor & 0xFFFFFF, value));
        }
    }

    /**
     * Draw HRV labels on right side - using text color
     */
    private void drawHrvLabels(StringBuilder svg, double[] range, int fontSize) {
        double min = range[0];
        double max = range[1];
        double range_ = max - min;

        if (range_ <= 0) return;

        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int) (min + (range_ * i / 4));

            if (value == 0 && min == 0) continue;

            svg.append(String.format(Locale.US,
                    "  <text x=\"%d\" y=\"%.1f\" font-size=\"%d\" fill=\"#%06X\" text-anchor=\"start\">%d</text>\n",
                    chartWidth - marginRight + 8, y + fontSize/3, fontSize, colorText & 0xFFFFFF, value));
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

        float x = marginLeft + barSpacing/2;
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

    /**
     * Calculate target hours for 100 PAI based on total sum correlation
     * @param rollingScores List of rolling score data (contains PAI values)
     * @param rollingTimes List of rolling time data (contains hours)
     * @return Target hours for 100 PAI, or 0 if cannot calculate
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