package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.widget.LinearLayout;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.SettingsRepository;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Controls chart display and regeneration
 * Now with dynamic data grouping to maintain readable bar widths
 */
public class ChartViewController {
    private static final String TAG = "ChartViewController";

    // Minimum bar width in pixels - below this we group days
    private static final int MIN_BAR_WIDTH = 15;

    private final Context context;
    private final LinearLayout chartContainer;
    private final ChartDataRepository dataRepository;
    private final ChartDataProcessor dataProcessor;
    private final SettingsRepository settingsRepository;
    private int deviceId;

    private TrimpChartGenerator chartGenerator;
    private float currentZoomFactor;
    private int currentTrimpMethod;
    private int currentEndDate;
    private int currentDuration;

    private String lastGeneratedSvgString;

    // Chart dimensions (will be calculated when needed)
    private int chartAreaWidth;

    public ChartViewController(Context context, LinearLayout chartContainer,
                               ChartDataRepository dataRepository,
                               SettingsRepository settingsRepository,
                               int deviceId,
                               float initialZoomFactor,
                               int initialTrimpMethod,
                               int initialEndDate,
                               int initialDuration) {
        this.context = context;
        this.chartContainer = chartContainer;
        this.dataRepository = dataRepository;
        this.settingsRepository = settingsRepository;
        this.deviceId = deviceId;
        this.currentZoomFactor = initialZoomFactor;
        this.currentTrimpMethod = initialTrimpMethod;
        this.currentEndDate = initialEndDate;
        this.currentDuration = initialDuration;
        this.dataProcessor = new ChartDataProcessor();
        this.chartGenerator = new TrimpChartGenerator(context, currentZoomFactor);
    }

    public void updateDeviceId(int newDeviceId) {
        if (this.deviceId != newDeviceId) {
            AppLogger.d(TAG, "updateDeviceId: from " + this.deviceId + " to " + newDeviceId);
            this.deviceId = newDeviceId;
            regenerateChart();
        }
    }

    public void setZoomFactor(float zoomFactor) {
        if (zoomFactor != currentZoomFactor) {
            this.currentZoomFactor = zoomFactor;
            this.chartGenerator = new TrimpChartGenerator(context, currentZoomFactor);
            settingsRepository.saveChartZoomFactor(zoomFactor);
            regenerateChart();
        }
    }

    public float getZoomFactor() {
        return currentZoomFactor;
    }

    public void updateSettings(int trimpMethod, int endDate, int duration) {
        this.currentTrimpMethod = trimpMethod;
        this.currentEndDate = endDate;
        this.currentDuration = duration;
        regenerateChart();
    }

    public SettingsRepository.ChartSettings getCurrentSettings() {
        return settingsRepository.getChartSettings();
    }

    public void regenerateChart() {
        AppLogger.d(TAG, "=== regenerateChart START ===");

        // Clear the container first
        chartContainer.removeAllViews();

        if (currentDuration == 0) {
            AppLogger.d(TAG, "regenerateChart: invalid parameters - showing empty chart");
            showEmptyChart();
            return;
        }

        // Calculate chart area width
        calculateChartAreaWidth();

        // Get current polarized targets
        double targetLow = settingsRepository.getPolarizedTargetLow();
        double targetModerate = settingsRepository.getPolarizedTargetModerate();
        double targetHigh = settingsRepository.getPolarizedTargetHigh();

        // Translate endDate=0 (today) to actual date
        LocalDate endLocalDate;
        if (currentEndDate == 0) {
            endLocalDate = LocalDate.now();
        } else {
            endLocalDate = dataProcessor.intToLocalDate(currentEndDate);
        }

        // Calculate start date from end date and duration
        LocalDate startLocalDate = endLocalDate.minusDays(currentDuration - 1);
        int startDate = dataProcessor.localDateToInt(startLocalDate);
        int endDate = dataProcessor.localDateToInt(endLocalDate);

        // Create complete date list for the time span
        List<LocalDate> allDates = new ArrayList<>();
        LocalDate current = startLocalDate;
        while (!current.isAfter(endLocalDate)) {
            allDates.add(current);
            current = current.plusDays(1);
        }

        // Determine if we need to group data
        int groupSize = calculateGroupSize(allDates.size());

        AppLogger.d(TAG, "regenerateChart: totalDays=" + allDates.size() +
                ", groupSize=" + groupSize + ", chartAreaWidth=" + chartAreaWidth);

        // Get current settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        // ========== QUERY DATA ONCE ==========

        // TRIMP data (needed for TRIMP and ACWR/POL layers)
        List<ChartDataRepository.TrimpDayData> trimpData = null;
        if (settings.isLayerTrimp() || settings.isLayerAcwrPol()) {
            trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                    startDate, endDate);
        }

        // ========== TRIMP EWMA VALUES ==========
        Map<LocalDate, double[]> trimpEwmaValues = null;
        double maxAcwrValue = 0;

        if (settings.isLayerAcwrPol()) {
            trimpEwmaValues = dataRepository.getTrimpEwmaValues(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (trimpEwmaValues != null && !trimpEwmaValues.isEmpty()) {
                // Calculate maxAcwrValue from the loaded data
                for (double[] values : trimpEwmaValues.values()) {
                    if (values != null && values.length > 2) {
                        double acwr = values[2]; // Index 2 is ACWR
                        if (acwr > maxAcwrValue) {
                            maxAcwrValue = acwr;
                        }
                    }
                }

                // Add some padding
                if (maxAcwrValue > 0) {
                    maxAcwrValue = maxAcwrValue * 1.2; // 20% padding
                    if (maxAcwrValue < 2.0) maxAcwrValue = 2.0; // Minimum 2.0
                }
            }
        }

        // ========== ROLLING SCORES WITH ZONE BREAKDOWN ==========
        List<ChartDataRepository.RollingScoreData> rollingScores = null;
        double maxRollingScore = 100.0;
        if (settings.isLayer7day()) {
            rollingScores = dataRepository.getRollingScoreZones(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (rollingScores != null && !rollingScores.isEmpty()) {
                maxRollingScore = dataRepository.getMaxRollingScore(rollingScores);
            }
        }

        // ========== ROLLING TIME DATA ==========
        List<ChartDataRepository.RollingTimeData> rollingTimes = null;
        double maxRollingHours = 24.0;
        if (settings.isLayer7day()) {
            rollingTimes = dataRepository.getRollingTimeSums(deviceId,
                    currentTrimpMethod, startDate, endDate);
            if (rollingTimes != null && !rollingTimes.isEmpty()) {
                double maxSeconds = 0;
                for (ChartDataRepository.RollingTimeData rt : rollingTimes) {
                    double totalSeconds = rt.lowSeconds + rt.moderateSeconds + rt.highSeconds;
                    if (totalSeconds > maxSeconds) maxSeconds = totalSeconds;
                }
                maxRollingHours = maxSeconds / 3600.0;
            }
        }

        // ========== POLARIZED SCORES ==========
        List<TrimpChartGenerator.PolarizedPoint> polarizedScoreData = null;
        List<TrimpChartGenerator.PolarizedPoint> polarizedLowData = null;
        List<TrimpChartGenerator.PolarizedPoint> polarizedLowModData = null;
        List<TrimpChartGenerator.PolarizedPoint> rollingPolarizedData = null;

        if (settings.isLayerAcwrPol()) {
            Map<LocalDate, double[]> polarizedScores = dataRepository.getPolarizedScores(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (polarizedScores != null && !polarizedScores.isEmpty()) {
                polarizedScoreData = new ArrayList<>();
                for (Map.Entry<LocalDate, double[]> entry : polarizedScores.entrySet()) {
                    polarizedScoreData.add(new TrimpChartGenerator.PolarizedPoint(
                            entry.getKey(), entry.getValue()[0]));
                }

                // Get zone percentages for low and low+mod lines
                Map<LocalDate, double[]> zonePcts = dataRepository.getZonePercentages(
                        deviceId, currentTrimpMethod, startDate, endDate);

                if (zonePcts != null) {
                    polarizedLowData = new ArrayList<>();
                    polarizedLowModData = new ArrayList<>();
                    for (Map.Entry<LocalDate, double[]> entry : zonePcts.entrySet()) {
                        double[] values = entry.getValue();
                        polarizedLowData.add(new TrimpChartGenerator.PolarizedPoint(
                                entry.getKey(), values[0])); // low %
                        polarizedLowModData.add(new TrimpChartGenerator.PolarizedPoint(
                                entry.getKey(), values[3])); // low+mod %
                    }
                }

                // Get rolling polarized scores
                if (settings.isLayer7day() && polarizedScores != null) {
                    rollingPolarizedData = new ArrayList<>();
                    for (Map.Entry<LocalDate, double[]> entry : polarizedScores.entrySet()) {
                        if (entry.getValue().length > 1 && entry.getValue()[1] > 0) {
                            rollingPolarizedData.add(new TrimpChartGenerator.PolarizedPoint(
                                    entry.getKey(), entry.getValue()[1])); // rolling polarized score
                        }
                    }
                }
            }
        }

        // ========== RHR TREND DATA ==========
        Map<LocalDate, double[]> rhrTrendData = null;
        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;
        if (settings.isLayerRhrDaily() || settings.isLayerRhrTrends()) {
            rhrTrendData = dataRepository.getRhrTrendData(deviceId, startDate, endDate);
            if (rhrTrendData != null && !rhrTrendData.isEmpty()) {
                // Calculate range from daily values (index 0)
                double min = Double.MAX_VALUE;
                double max = 0;
                double sum = 0;
                int count = 0;
                for (double[] values : rhrTrendData.values()) {
                    double val = values[0];
                    if (val > 0) {
                        min = Math.min(min, val);
                        max = Math.max(max, val);
                        sum += val;
                        count++;
                    }
                }
                if (count > 0) {
                    rhrRange = new double[]{min, max};
                    avgRhr = sum / count;
                }
            }
        }

        // ========== HRV TREND DATA ==========
        Map<LocalDate, double[]> hrvTrendData = null;
        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;
        if (settings.isLayerHrvDaily() || settings.isLayerHrvTrends()) {
            hrvTrendData = dataRepository.getHrvTrendData(deviceId, startDate, endDate);

            if (hrvTrendData != null && !hrvTrendData.isEmpty()) {
                double min = Double.MAX_VALUE;
                double max = 0;
                double sum = 0;
                int count = 0;

                for (Map.Entry<LocalDate, double[]> entry : hrvTrendData.entrySet()) {
                    double val = entry.getValue()[0];
                    if (val > 0) {
                        if (val < min) min = val;
                        if (val > max) max = val;
                        sum += val;
                        count++;
                    }
                }

                if (count > 0) {
                    hrvRange = new double[]{min, max};
                    avgHrv = sum / count;
                }
            }
        }

        // ========== APPLY GROUPING IF NEEDED ==========
        if (groupSize > 1) {
            AppLogger.d(TAG, "Applying grouping with size " + groupSize);

            // Group allDates first (this becomes our new timeline)
            List<LocalDate> groupedDates = groupDates(allDates, groupSize);

            // Group each data type using the same grouping factor
            trimpData = groupTrimpData(trimpData, groupSize);
            trimpEwmaValues = groupEwmaMap(trimpEwmaValues, groupSize);
            rollingScores = groupRollingScores(rollingScores, groupSize);
            rollingTimes = groupRollingTimes(rollingTimes, groupSize);
            polarizedScoreData = groupPolarizedPoints(polarizedScoreData, groupSize);
            polarizedLowData = groupPolarizedPoints(polarizedLowData, groupSize);
            polarizedLowModData = groupPolarizedPoints(polarizedLowModData, groupSize);
            rollingPolarizedData = groupPolarizedPoints(rollingPolarizedData, groupSize);
            rhrTrendData = groupTrendMap(rhrTrendData, groupSize);
            hrvTrendData = groupTrendMap(hrvTrendData, groupSize);

            // Replace allDates with groupedDates
            allDates = groupedDates;

            AppLogger.d(TAG, "Grouping complete: " + allDates.size() + " groups created");
        }

        // ========== CREATE COMBINED LAYER STATE ==========
        TrimpChartGenerator.LayerStates combinedState = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),           // showTrimp
                settings.isLayerAcwrPol(),         // showAcwrPol
                settings.isLayer7day(),             // show7day
                settings.isLayerRhrDaily(),         // showRhrDaily
                settings.isLayerRhrTrends(),        // showRhrTrends
                settings.isLayerHrvDaily(),         // showHrvDaily
                settings.isLayerHrvTrends()         // showHrvTrends
        );

        // ========== GENERATE SINGLE CHART WITH ALL ENABLED LAYERS ==========
        double maxTrimp = (trimpData != null && !trimpData.isEmpty()) ?
                dataRepository.getMaxTrimpScore(trimpData) : 0;

        SVG svg = chartGenerator.generateChart(
                allDates,
                trimpData,
                trimpEwmaValues,
                rollingScores,
                rollingTimes,
                maxRollingScore,
                maxRollingHours,
                polarizedScoreData,
                polarizedLowData,
                polarizedLowModData,
                rollingPolarizedData,
                null,  // rhrData (old format)
                null,  // hrvData (old format)
                rhrTrendData,
                hrvTrendData,
                maxTrimp,
                maxAcwrValue,
                rhrRange,
                avgRhr,
                hrvRange,
                avgHrv,
                currentTrimpMethod,
                settings.isShowPaiTimeLine(),
                combinedState,
                targetLow,
                targetModerate,
                targetHigh
        );

        // ========== ADD SINGLE CHART TO CONTAINER ==========
        if (svg != null) {
            addChartToContainer(svg);
        } else {
            showEmptyChart();
        }

        AppLogger.d(TAG, "=== regenerateChart END ===");
    }

    // ========== NEW GROUPING METHODS ==========

    /**
     * Calculate the chart area width
     */
    private void calculateChartAreaWidth() {
        // Get container width
        int containerWidth = chartContainer.getWidth();
        if (containerWidth == 0) {
            // Fallback to screen width if container not measured yet
            containerWidth = context.getResources().getDisplayMetrics().widthPixels;
        }

        // Calculate chart area width (container minus margins)
        // Use same margins as TrimpChartGenerator
        this.chartAreaWidth = (int)(containerWidth * (1 - 0.075 - 0.05)); // marginLeft + marginRight
    }

    /**
     * Calculate how many days to group together based on available width
     */
    private int calculateGroupSize(int totalDays) {
        if (chartAreaWidth <= 0) {
            calculateChartAreaWidth();
        }

        // How many bars can we fit at minimum width?
        int maxBarsThatFit = Math.max(1, chartAreaWidth / MIN_BAR_WIDTH);

        // If we can fit all days, no grouping needed
        if (totalDays <= maxBarsThatFit) {
            return 1;
        }

        // Calculate how many days we need to group to fit
        return (int) Math.ceil((double) totalDays / maxBarsThatFit);
    }

    /**
     * Group dates - take the first date of each group
     */
    private List<LocalDate> groupDates(List<LocalDate> dates, int groupSize) {
        if (dates == null || dates.isEmpty() || groupSize <= 1) {
            return dates;
        }

        List<LocalDate> grouped = new ArrayList<>();
        for (int i = 0; i < dates.size(); i += groupSize) {
            grouped.add(dates.get(i));
        }
        return grouped;
    }

    /**
     * Group TrimpDayData - average values within each group
     */
    private List<ChartDataRepository.TrimpDayData> groupTrimpData(
            List<ChartDataRepository.TrimpDayData> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) {
            return data;
        }

        List<ChartDataRepository.TrimpDayData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.TrimpDayData> chunk = data.subList(i, end);

            double totalTrimp = 0;
            double scoreLow = 0;
            double scoreModerate = 0;
            double scoreHigh = 0;
            double timeLow = 0;
            double timeModerate = 0;
            double timeHigh = 0;
            int count = 0;

            for (ChartDataRepository.TrimpDayData day : chunk) {
                if (day != null) {
                    totalTrimp += day.totalTrimp;
                    scoreLow += day.scoreLow;
                    scoreModerate += day.scoreModerate;
                    scoreHigh += day.scoreHigh;
                    timeLow += day.timeLowSeconds;
                    timeModerate += day.timeModerateSeconds;
                    timeHigh += day.timeHighSeconds;
                    count++;
                }
            }

            if (count > 0) {
                ChartDataRepository.TrimpDayData avgDay = new ChartDataRepository.TrimpDayData(
                        chunk.get(0).date,  // Use first date in group
                        totalTrimp / count,
                        scoreLow / count,
                        scoreModerate / count,
                        scoreHigh / count,
                        timeLow / count,
                        timeModerate / count,
                        timeHigh / count
                );
                grouped.add(avgDay);
            }
        }

        return grouped;
    }

    /**
     * Group EWMA map data (where values are double arrays)
     */
    private Map<LocalDate, double[]> groupEwmaMap(
            Map<LocalDate, double[]> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) {
            return data;
        }

        // Convert to list for easier grouping
        List<Map.Entry<LocalDate, double[]>> entries = new ArrayList<>(data.entrySet());
        entries.sort(Map.Entry.comparingByKey());

        Map<LocalDate, double[]> grouped = new HashMap<>();

        for (int i = 0; i < entries.size(); i += groupSize) {
            int end = Math.min(i + groupSize, entries.size());
            List<Map.Entry<LocalDate, double[]>> chunk = entries.subList(i, end);

            // Average the arrays
            double[] sum = null;
            int count = 0;

            for (Map.Entry<LocalDate, double[]> entry : chunk) {
                double[] values = entry.getValue();
                if (values != null) {
                    if (sum == null) {
                        sum = new double[values.length];
                    }
                    for (int j = 0; j < values.length; j++) {
                        sum[j] += values[j];
                    }
                    count++;
                }
            }

            if (count > 0 && sum != null) {
                double[] avg = new double[sum.length];
                for (int j = 0; j < sum.length; j++) {
                    avg[j] = sum[j] / count;
                }
                grouped.put(chunk.get(0).getKey(), avg);
            }
        }

        return grouped;
    }

    /**
     * Group RollingScoreData
     */
    private List<ChartDataRepository.RollingScoreData> groupRollingScores(
            List<ChartDataRepository.RollingScoreData> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) {
            return data;
        }

        List<ChartDataRepository.RollingScoreData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.RollingScoreData> chunk = data.subList(i, end);

            double lowSum = 0;
            double modSum = 0;
            double highSum = 0;
            int count = 0;

            for (ChartDataRepository.RollingScoreData day : chunk) {
                if (day != null) {
                    lowSum += day.low;
                    modSum += day.moderate;
                    highSum += day.high;
                    count++;
                }
            }

            if (count > 0) {
                grouped.add(new ChartDataRepository.RollingScoreData(
                        chunk.get(0).date,
                        lowSum / count,
                        modSum / count,
                        highSum / count
                ));
            }
        }

        return grouped;
    }

    /**
     * Group RollingTimeData
     */
    private List<ChartDataRepository.RollingTimeData> groupRollingTimes(
            List<ChartDataRepository.RollingTimeData> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) {
            return data;
        }

        List<ChartDataRepository.RollingTimeData> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartDataRepository.RollingTimeData> chunk = data.subList(i, end);

            double lowSum = 0;
            double modSum = 0;
            double highSum = 0;
            int count = 0;

            for (ChartDataRepository.RollingTimeData day : chunk) {
                if (day != null) {
                    lowSum += day.lowSeconds;
                    modSum += day.moderateSeconds;
                    highSum += day.highSeconds;
                    count++;
                }
            }

            if (count > 0) {
                grouped.add(new ChartDataRepository.RollingTimeData(
                        chunk.get(0).date,
                        lowSum / count,
                        modSum / count,
                        highSum / count
                ));
            }
        }

        return grouped;
    }

    /**
     * Group PolarizedPoint list
     */
    private List<TrimpChartGenerator.PolarizedPoint> groupPolarizedPoints(
            List<TrimpChartGenerator.PolarizedPoint> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) {
            return data;
        }

        // Sort by date
        data.sort((a, b) -> a.date.compareTo(b.date));

        List<TrimpChartGenerator.PolarizedPoint> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<TrimpChartGenerator.PolarizedPoint> chunk = data.subList(i, end);

            double sum = 0;
            int count = 0;

            for (TrimpChartGenerator.PolarizedPoint point : chunk) {
                if (point != null) {
                    sum += point.value;
                    count++;
                }
            }

            if (count > 0) {
                grouped.add(new TrimpChartGenerator.PolarizedPoint(
                        chunk.get(0).date,
                        sum / count
                ));
            }
        }

        return grouped;
    }

    /**
     * Group trend map (RHR or HRV) where values are double arrays
     */
    private Map<LocalDate, double[]> groupTrendMap(
            Map<LocalDate, double[]> data, int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) {
            return data;
        }

        // Convert to list for easier grouping
        List<Map.Entry<LocalDate, double[]>> entries = new ArrayList<>(data.entrySet());
        entries.sort(Map.Entry.comparingByKey());

        Map<LocalDate, double[]> grouped = new HashMap<>();

        for (int i = 0; i < entries.size(); i += groupSize) {
            int end = Math.min(i + groupSize, entries.size());
            List<Map.Entry<LocalDate, double[]>> chunk = entries.subList(i, end);

            // Average the arrays
            double[] sum = null;
            int count = 0;

            for (Map.Entry<LocalDate, double[]> entry : chunk) {
                double[] values = entry.getValue();
                if (values != null) {
                    if (sum == null) {
                        sum = new double[values.length];
                    }
                    for (int j = 0; j < values.length; j++) {
                        sum[j] += values[j];
                    }
                    count++;
                }
            }

            if (count > 0 && sum != null) {
                double[] avg = new double[sum.length];
                for (int j = 0; j < sum.length; j++) {
                    avg[j] = sum[j] / count;
                }
                grouped.put(chunk.get(0).getKey(), avg);
            }
        }

        return grouped;
    }

    // ========== EXISTING METHODS (unchanged) ==========

    private void addChartToContainer(SVG svg) {
        if (svg == null) return;

        com.caverock.androidsvg.SVGImageView imageView =
                new com.caverock.androidsvg.SVGImageView(context);
        imageView.setSVG(svg);

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int chartHeight = (int)(screenWidth * 1.3);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                screenWidth, chartHeight));

        chartContainer.addView(imageView);
    }

    private void displayChart(SVG svg) {
        chartContainer.removeAllViews();

        SVGImageView imageView = new SVGImageView(context);
        imageView.setSVG(svg);

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int chartHeight = (int)(screenWidth * 1.3);
        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                screenWidth, chartHeight));

        chartContainer.addView(imageView);
    }

    private void showEmptyChart() {
        TrimpChartGenerator.LayerStates emptyLayers = new TrimpChartGenerator.LayerStates(
                false, false, false, false, false, false, false
        );

        // Create empty trend data maps
        Map<LocalDate, double[]> emptyTrendData = new HashMap<>();

        // Create empty TRIMP EWMA map
        Map<LocalDate, double[]> emptyTrimpEwma = new HashMap<>();

        SVG svg = chartGenerator.generateChart(
                null,                    // allDates
                null,                    // trimpData
                emptyTrimpEwma,           // TRIMP EWMA values
                null,                    // rollingScores
                null,                    // rollingTimes
                0.0,                     // maxRollingScore
                0.0,                     // maxRollingHours
                null,                    // polarizedScoreData
                null,                    // polarizedLowData
                null,                    // polarizedLowModData
                null,                    // rollingPolarizedData
                null,                    // rhrData
                null,                    // hrvData
                emptyTrendData,           // rhrTrendData
                emptyTrendData,           // hrvTrendData
                0.0,                     // maxTrimpScore
                0.0,                     // maxAcwrValue
                new double[]{0,100},     // rhrRange
                0.0,                     // avgRhr
                new double[]{0,100},     // hrvRange
                0.0,                     // avgHrv
                AppConstants.TrimpMethods.CHENG,  // currentTrimpMethod
                false,                   // showPaiTimeLine
                emptyLayers,              // layerStates
                70.0, 10.0, 20.0);       // default polarized targets

        if (svg != null) {
            addChartToContainer(svg);
        }
    }

    public void onConfigurationChanged() {
        this.chartGenerator = new TrimpChartGenerator(context, currentZoomFactor);
        regenerateChart();
    }

    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    public boolean hasData() {
        return lastGeneratedSvgString != null && !lastGeneratedSvgString.contains("No data available");
    }
}