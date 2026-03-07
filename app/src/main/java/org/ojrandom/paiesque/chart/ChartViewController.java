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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Controls chart display and regeneration
 * Now with data filling to ensure all layers align with complete date range
 */
public class ChartViewController {
    private static final String TAG = "ChartViewController";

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
        this.lastGeneratedSvgString = null;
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

        // Calculate available chart width and determine if grouping is needed
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int marginLeft = (int) (screenWidth * 0.075);
        int marginRight = (int) (screenWidth * 0.05);
        int chartAreaWidth = screenWidth - marginLeft - marginRight;

        int maxBars = dataProcessor.calculateMaxBars(context);
        int groupSize = dataProcessor.determineGroupSize(allDates.size(), maxBars, chartAreaWidth);

        AppLogger.d(TAG, "regenerateChart: totalDays=" + allDates.size() +
                ", groupSize=" + groupSize + ", chartAreaWidth=" + chartAreaWidth);

        // Get current settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        // ========== DETERMINE EFFECTIVE DEVICE ID FOR RHR/HRV BASED ON SETTING ==========
        String recoverySource = settingsRepository.getRecoveryDataSource();
        int rhrHrvDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            rhrHrvDeviceId = -1; // Always use merged device for RHR/HRV
            AppLogger.d(TAG, "Recovery source = ALWAYS_ALL, using deviceId = -1 for RHR/HRV queries (original deviceId=" + deviceId + ")");
        } else {
            rhrHrvDeviceId = deviceId; // Same as training device
            AppLogger.d(TAG, "Recovery source = SAME_AS_TRAINING, using deviceId = " + deviceId + " for RHR/HRV queries");
        }

        // ========== QUERY DATA ONCE ==========

        // TRIMP data (needed for TRIMP and ACWR/POL layers) - ALWAYS uses original deviceId
        List<ChartDataRepository.TrimpDayData> trimpData = null;
        if (settings.isLayerTrimp() || settings.isLayerAcwrPol()) {
            trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                    startDate, endDate);
        }

        // ========== TRIMP EWMA VALUES ==========
        Map<LocalDate, double[]> trimpEwmaValues = null;
        double maxAcwrValue = 0;
        double maxEwmaValue = 0; // For scaling both 7d and 30d EWMA lines

        if (settings.isLayerAcwrPol()) {
            trimpEwmaValues = dataRepository.getTrimpEwmaValues(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (trimpEwmaValues != null && !trimpEwmaValues.isEmpty()) {
                AppLogger.d(TAG, "regenerateChart: loaded " + trimpEwmaValues.size() +
                        " TRIMP EWMA values for method " + currentTrimpMethod);

                // Calculate maxAcwrValue and maxEwmaValue from the loaded data
                for (double[] values : trimpEwmaValues.values()) {
                    if (values != null) {
                        // ACWR is at index 2
                        if (values.length > 2) {
                            double acwr = values[2];
                            if (acwr > maxAcwrValue) {
                                maxAcwrValue = acwr;
                            }
                        }

                        // Find max of 7d (index 0) and 30d (index 1) for EWMA scaling
                        if (values.length > 0 && values[0] > maxEwmaValue) {
                            maxEwmaValue = values[0];
                        }
                        if (values.length > 1 && values[1] > maxEwmaValue) {
                            maxEwmaValue = values[1];
                        }
                    }
                }

                // Add some padding to ACWR (unchanged)
                if (maxAcwrValue > 0) {
                    maxAcwrValue = maxAcwrValue * 1.2; // 20% padding
                    if (maxAcwrValue < 2.0) maxAcwrValue = 2.0; // Minimum 2.0
                }

                // No padding for EWMA - use actual max value
                if (maxEwmaValue <= 0) {
                    maxEwmaValue = 1.0; // Fallback to avoid division by zero
                }

                AppLogger.d(TAG, "regenerateChart: calculated maxAcwrValue=" + maxAcwrValue +
                        ", maxEwmaValue=" + maxEwmaValue);
            }
        }

        // ========== ROLLING SCORES WITH ZONE BREAKDOWN ==========
        List<ChartDataRepository.RollingScoreData> rollingScores = null;
        double maxRollingScore = 100.0;
        if (settings.isLayer7day()) {
            if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
                // For PAI method: use simple sum (official definition)
                rollingScores = dataRepository.getRollingScoreZones(deviceId, currentTrimpMethod,
                        startDate, endDate);
                AppLogger.d(TAG, "Using simple sum rolling scores for PAI method");
            } else {
                // For other methods: use EWMA with user-defined window
                rollingScores = dataRepository.getRollingScoreEWMA(deviceId, currentTrimpMethod,
                        startDate, endDate);
                AppLogger.d(TAG, "Using EWMA rolling scores for method " + currentTrimpMethod);
            }
        }

        // ========== ROLLING TIME DATA ==========
        List<ChartDataRepository.RollingTimeData> rollingTimes = null;
        double maxRollingHours = 24.0;
        if (settings.isLayer7day()) {
            rollingTimes = dataRepository.getRollingTimeSums(deviceId,
                    currentTrimpMethod, startDate, endDate);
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
                    // entry.getValue()[0] is polarized score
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
        // Uses rhrHrvDeviceId which respects the recovery data source setting
        Map<LocalDate, double[]> rhrTrendData = null;
        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;
        if (settings.isLayerRhrDaily() || settings.isLayerRhrTrends()) {
            rhrTrendData = dataRepository.getRhrTrendData(rhrHrvDeviceId, startDate, endDate);
        }

        // ========== HRV TREND DATA ==========
        // Uses rhrHrvDeviceId which respects the recovery data source setting
        Map<LocalDate, double[]> hrvTrendData = null;
        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;
        if (settings.isLayerHrvDaily() || settings.isLayerHrvTrends()) {
            hrvTrendData = dataRepository.getHrvTrendData(rhrHrvDeviceId, startDate, endDate);
        }

        // ========== FILL ALL DATA TO MATCH COMPLETE DATE RANGE ==========

        // Fill TRIMP data
        if (trimpData != null) {
            trimpData = fillTrimpData(trimpData, allDates);
        }

        // Fill rolling scores
        if (rollingScores != null) {
            rollingScores = fillRollingScoreData(rollingScores, allDates);
        }

        // Fill rolling times
        if (rollingTimes != null) {
            rollingTimes = fillRollingTimeData(rollingTimes, allDates);
        }

        // Fill RHR trend data
        if (rhrTrendData != null) {
            rhrTrendData = fillTrendData(rhrTrendData, allDates);
        }

        // Fill HRV trend data
        if (hrvTrendData != null) {
            hrvTrendData = fillTrendData(hrvTrendData, allDates);
        }

        // Fill polarized data
        if (polarizedScoreData != null) {
            polarizedScoreData = fillPolarizedData(polarizedScoreData, allDates);
        }
        if (polarizedLowData != null) {
            polarizedLowData = fillPolarizedData(polarizedLowData, allDates);
        }
        if (polarizedLowModData != null) {
            polarizedLowModData = fillPolarizedData(polarizedLowModData, allDates);
        }
        if (rollingPolarizedData != null) {
            rollingPolarizedData = fillPolarizedData(rollingPolarizedData, allDates);
        }

        // Fill TRIMP EWMA values (these are already maps, but need to ensure they align)
        if (trimpEwmaValues != null) {
            trimpEwmaValues = fillTrendData(trimpEwmaValues, allDates);
        }

        // ========== APPLY GROUPING IF NEEDED ==========
        if (groupSize > 1) {
            AppLogger.d(TAG, "Applying grouping with size " + groupSize);

            // Group all data types
            if (trimpData != null) {
                trimpData = dataProcessor.groupTrimpData(trimpData, groupSize);
            }

            if (rollingScores != null) {
                rollingScores = dataProcessor.groupRollingScoreData(rollingScores, groupSize);
            }

            if (rollingTimes != null) {
                rollingTimes = dataProcessor.groupRollingTimeData(rollingTimes, groupSize);
            }

            if (rhrTrendData != null) {
                rhrTrendData = groupTrendData(rhrTrendData, groupSize);
            }

            if (hrvTrendData != null) {
                hrvTrendData = groupTrendData(hrvTrendData, groupSize);
            }

            if (trimpEwmaValues != null) {
                trimpEwmaValues = groupTrendData(trimpEwmaValues, groupSize);
            }

            // Group all polarized data using the NULL-if-any-missing rule
            if (polarizedScoreData != null) {
                polarizedScoreData = groupPolarizedData(polarizedScoreData, allDates, groupSize);
            }

            if (polarizedLowData != null) {
                polarizedLowData = groupPolarizedData(polarizedLowData, allDates, groupSize);
            }

            if (polarizedLowModData != null) {
                polarizedLowModData = groupPolarizedData(polarizedLowModData, allDates, groupSize);
            }

            if (rollingPolarizedData != null) {
                rollingPolarizedData = groupPolarizedData(rollingPolarizedData, allDates, groupSize);
            }

            // Also group allDates for the chart generator
            allDates = groupDates(allDates, groupSize);

            AppLogger.d(TAG, "Grouping complete: " + allDates.size() + " groups created");
        }

        // ========== RECALCULATE MAX VALUES AFTER GROUPING ==========

        if (rollingScores != null && !rollingScores.isEmpty()) {
            maxRollingScore = dataRepository.getMaxRollingScore(rollingScores);
            AppLogger.d(TAG, "After grouping, rolling scores max=" + maxRollingScore);
        }

        if (rollingTimes != null && !rollingTimes.isEmpty()) {
            double maxSeconds = 0;
            for (ChartDataRepository.RollingTimeData rt : rollingTimes) {
                double totalSeconds = rt.lowSeconds + rt.moderateSeconds + rt.highSeconds;
                if (totalSeconds > maxSeconds) maxSeconds = totalSeconds;
            }
            maxRollingHours = maxSeconds / 3600.0;
            AppLogger.d(TAG, "After grouping, maxRollingHours=" + maxRollingHours);
        }

        if (rhrTrendData != null && !rhrTrendData.isEmpty()) {
            double min = Double.MAX_VALUE;
            double max = 0;
            double sum = 0;
            int count = 0;
            for (Map.Entry<LocalDate, double[]> entry : rhrTrendData.entrySet()) {
                double[] values = entry.getValue();
                if (values != null && values.length > 0) {
                    double val = values[0];
                    if (val > 0) {
                        min = Math.min(min, val);
                        max = Math.max(max, val);
                        sum += val;
                        count++;
                    }
                }
            }
            if (count > 0) {
                rhrRange = new double[]{min, max};
                avgRhr = sum / count;
            }
        }

        if (hrvTrendData != null && !hrvTrendData.isEmpty()) {
            double min = Double.MAX_VALUE;
            double max = 0;
            double sum = 0;
            int count = 0;
            for (Map.Entry<LocalDate, double[]> entry : hrvTrendData.entrySet()) {
                double[] values = entry.getValue();
                if (values != null && values.length > 0) {
                    double val = values[0];
                    if (val > 0) {
                        min = Math.min(min, val);
                        max = Math.max(max, val);
                        sum += val;
                        count++;
                    }
                }
            }
            if (count > 0) {
                hrvRange = new double[]{min, max};
                avgHrv = sum / count;
            }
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
                maxEwmaValue,           // Pass the EWMA max value without padding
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

        // ========== STORE SVG STRING FOR SAVING ==========
        // Use the generator's string directly - this is guaranteed to be valid XML
        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        // If generator's string is null but we have an SVG object, try to get it as fallback
        if (this.lastGeneratedSvgString == null && svg != null) {
            try {
                this.lastGeneratedSvgString = svg.toString();
                AppLogger.w(TAG, "Falling back to SVG.toString() - this may cause PNG issues");
            } catch (Exception e) {
                AppLogger.e(TAG, "Error converting SVG to string", e);
            }
        }

        // ========== ADD SINGLE CHART TO CONTAINER ==========
        if (svg != null) {
            addChartToContainer(svg);
        } else {
            showEmptyChart();
        }

        AppLogger.d(TAG, "=== regenerateChart END ===");
    }

    /**
     * Create a complete list of TrimpDayData with zeros for missing dates
     */
    private List<ChartDataRepository.TrimpDayData> fillTrimpData(
            List<ChartDataRepository.TrimpDayData> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        // Create map for O(1) lookup
        Map<LocalDate, ChartDataRepository.TrimpDayData> dataMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : originalData) {
            dataMap.put(day.date, day);
        }

        // Create complete list with zeros for missing dates
        List<ChartDataRepository.TrimpDayData> filled = new ArrayList<>();
        for (LocalDate date : allDates) {
            ChartDataRepository.TrimpDayData existing = dataMap.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                // Add zero data for missing date
                filled.add(new ChartDataRepository.TrimpDayData(
                        date, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0));
            }
        }

        AppLogger.d(TAG, "fillTrimpData: original=" + originalData.size() +
                ", filled=" + filled.size() + ", allDates=" + allDates.size());
        return filled;
    }

    /**
     * Create a complete list of RollingScoreData with zeros for missing dates
     */
    private List<ChartDataRepository.RollingScoreData> fillRollingScoreData(
            List<ChartDataRepository.RollingScoreData> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        Map<LocalDate, ChartDataRepository.RollingScoreData> dataMap = new HashMap<>();
        for (ChartDataRepository.RollingScoreData day : originalData) {
            dataMap.put(day.date, day);
        }

        List<ChartDataRepository.RollingScoreData> filled = new ArrayList<>();
        for (LocalDate date : allDates) {
            ChartDataRepository.RollingScoreData existing = dataMap.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                filled.add(new ChartDataRepository.RollingScoreData(date, 0.0, 0.0, 0.0));
            }
        }

        AppLogger.d(TAG, "fillRollingScoreData: original=" + originalData.size() +
                ", filled=" + filled.size());
        return filled;
    }

    /**
     * Create a complete list of RollingTimeData with zeros for missing dates
     */
    private List<ChartDataRepository.RollingTimeData> fillRollingTimeData(
            List<ChartDataRepository.RollingTimeData> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        Map<LocalDate, ChartDataRepository.RollingTimeData> dataMap = new HashMap<>();
        for (ChartDataRepository.RollingTimeData day : originalData) {
            dataMap.put(day.date, day);
        }

        List<ChartDataRepository.RollingTimeData> filled = new ArrayList<>();
        for (LocalDate date : allDates) {
            ChartDataRepository.RollingTimeData existing = dataMap.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                filled.add(new ChartDataRepository.RollingTimeData(date, 0.0, 0.0, 0.0));
            }
        }

        AppLogger.d(TAG, "fillRollingTimeData: original=" + originalData.size() +
                ", filled=" + filled.size());
        return filled;
    }

    /**
     * Create a complete map of trend data with nulls for missing dates
     * This preserves the ability to distinguish between "no data" (null) and "zero value" (0.0)
     */
    private Map<LocalDate, double[]> fillTrendData(
            Map<LocalDate, double[]> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        Map<LocalDate, double[]> filled = new LinkedHashMap<>();
        for (LocalDate date : allDates) {
            double[] existing = originalData.get(date);
            if (existing != null) {
                filled.put(date, existing);
            } else {
                // IMPORTANT: Use null for missing data, not an array of zeros
                // This allows the chart generator to distinguish between:
                // - No data at all (null) -> creates gaps in lines
                // - Zero values (actual 0.0) -> shows as zero on the chart
                filled.put(date, null);
            }
        }

        AppLogger.d(TAG, "fillTrendData: original=" + originalData.size() +
                ", filled=" + filled.size());
        return filled;
    }

    /**
     * Create a complete list of PolarizedPoint with NULL for missing dates
     * This preserves the ability to distinguish between "no data" (null) and "zero value" (0.0)
     */
    private List<TrimpChartGenerator.PolarizedPoint> fillPolarizedData(
            List<TrimpChartGenerator.PolarizedPoint> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        // Create map for O(1) lookup
        Map<LocalDate, Double> dataMap = new HashMap<>();
        for (TrimpChartGenerator.PolarizedPoint point : originalData) {
            dataMap.put(point.date, point.value);
        }

        // Create complete list with nulls for missing dates
        List<TrimpChartGenerator.PolarizedPoint> filled = new ArrayList<>();
        for (LocalDate date : allDates) {
            Double value = dataMap.get(date);
            if (value != null) {
                filled.add(new TrimpChartGenerator.PolarizedPoint(date, value));
            } else {
                // IMPORTANT: Use null for missing data, not 0.0
                // This allows the chart generator to show gaps
                filled.add(null);
            }
        }

        AppLogger.d(TAG, "fillPolarizedData: original=" + originalData.size() +
                ", filled=" + filled.size() + " (with nulls for missing dates)");
        return filled;
    }

    private void addChartToContainer(SVG svg) {
        if (svg == null) return;

        com.caverock.androidsvg.SVGImageView imageView =
                new com.caverock.androidsvg.SVGImageView(context);
        imageView.setSVG(svg);

        // Use the chart's actual width instead of screen width
        int chartWidth = getChartWidth();
        int chartHeight = (int)(chartWidth * 1.3);

        imageView.setLayoutParams(new LinearLayout.LayoutParams(
                chartWidth, chartHeight));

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
                0.0,                     // NEW: maxEwmaValue
                new double[]{0,100},     // rhrRange
                0.0,                     // avgRhr
                new double[]{0,100},     // hrvRange
                0.0,                     // avgHrv
                AppConstants.TrimpMethods.CHENG,  // currentTrimpMethod
                false,                   // showPaiTimeLine
                emptyLayers,              // layerStates
                70.0, 10.0, 20.0);       // default polarized targets

        // ========== STORE SVG STRING FOR SAVING ==========
        if (svg != null) {
            this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();
            if (this.lastGeneratedSvgString == null) {
                try {
                    this.lastGeneratedSvgString = svg.toString();
                    AppLogger.w(TAG, "Falling back to SVG.toString() for empty chart");
                } catch (Exception e) {
                    AppLogger.e(TAG, "Error converting empty SVG to string", e);
                }
            }
            addChartToContainer(svg);
        } else {
            this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();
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

    /**
     * Group trend data map by averaging values within each group
     * Preserves all array elements including EWMA values (indices 0-3)
     * and maintains nulls for missing data
     */
    private Map<LocalDate, double[]> groupTrendData(Map<LocalDate, double[]> data, int groupSize) {
        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<Map.Entry<LocalDate, double[]>> entries = new ArrayList<>(data.entrySet());
        Map<LocalDate, double[]> grouped = new LinkedHashMap<>();

        for (int i = 0; i < entries.size(); i += groupSize) {
            int end = Math.min(i + groupSize, entries.size());
            List<Map.Entry<LocalDate, double[]>> chunk = entries.subList(i, end);

            // Use the first date in the group as the key
            LocalDate groupDate = chunk.get(0).getKey();

            // Count how many non-null entries we have
            int validCount = 0;
            Double[] sums = null;
            int arrayLength = -1;

            for (Map.Entry<LocalDate, double[]> entry : chunk) {
                double[] values = entry.getValue();
                if (values != null) {
                    if (sums == null) {
                        arrayLength = values.length;
                        sums = new Double[arrayLength];
                        for (int j = 0; j < arrayLength; j++) {
                            sums[j] = 0.0;
                        }
                    }
                    for (int j = 0; j < values.length; j++) {
                        sums[j] += values[j];
                    }
                    validCount++;
                }
            }

            // Average the values if we have any valid data
            if (sums != null && validCount > 0) {
                double[] avg = new double[arrayLength];
                for (int j = 0; j < arrayLength; j++) {
                    avg[j] = sums[j] / validCount;
                }
                grouped.put(groupDate, avg);
            } else {
                // If no valid data in this group, put null
                grouped.put(groupDate, null);
            }
        }

        AppLogger.d(TAG, "groupTrendData: original=" + data.size() +
                ", grouped=" + grouped.size());
        return grouped;
    }

    /**
     * Group polarized data points using the NULL-if-any-missing rule
     * If any day in the group is NULL, the entire group becomes NULL (shows gap)
     * Only if all days have values, average them
     */
    private List<TrimpChartGenerator.PolarizedPoint> groupPolarizedData(
            List<TrimpChartGenerator.PolarizedPoint> data,
            List<LocalDate> allDates,
            int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<TrimpChartGenerator.PolarizedPoint> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<TrimpChartGenerator.PolarizedPoint> chunk = data.subList(i, end);

            // Use the date from the original allDates list for the group key
            LocalDate groupDate = allDates.get(i);

            // Check if any day in the chunk is NULL
            boolean hasNull = false;
            double sum = 0;
            int validCount = 0;

            for (TrimpChartGenerator.PolarizedPoint point : chunk) {
                if (point == null) {
                    hasNull = true;
                } else {
                    sum += point.value;
                    validCount++;
                }
            }

            if (hasNull) {
                // If ANY day is NULL, the entire group becomes NULL (gap)
                grouped.add(null);
                if (validCount > 0) {
                    AppLogger.d(TAG, "groupPolarizedData: group at " + groupDate +
                            " mixed (" + validCount + " values, " + (chunk.size() - validCount) +
                            " NULL) -> showing gap");
                } else {
                    AppLogger.d(TAG, "groupPolarizedData: group at " + groupDate +
                            " all NULL -> showing gap");
                }
            } else if (validCount > 0) {
                // All days have values, average them
                double avg = sum / validCount;
                grouped.add(new TrimpChartGenerator.PolarizedPoint(groupDate, avg));
                AppLogger.d(TAG, "groupPolarizedData: group at " + groupDate +
                        " averaged " + validCount + " values = " + avg);
            } else {
                // Should never happen, but safety
                grouped.add(null);
            }
        }

        AppLogger.d(TAG, "groupPolarizedData: original=" + data.size() +
                ", grouped=" + grouped.size());
        return grouped;
    }

    /**
     * Group dates by taking the first date of each group
     */
    private List<LocalDate> groupDates(List<LocalDate> dates, int groupSize) {
        if (dates == null || dates.isEmpty() || groupSize <= 1) return dates;

        List<LocalDate> grouped = new ArrayList<>();
        for (int i = 0; i < dates.size(); i += groupSize) {
            grouped.add(dates.get(i));
        }

        AppLogger.d(TAG, "groupDates: original=" + dates.size() +
                ", grouped=" + grouped.size());
        return grouped;
    }

    /**
     * Get the chart width from the generator
     */
    public int getChartWidth() {
        if (chartGenerator != null) {
            return chartGenerator.getChartWidth();
        }
        // Fallback to screen width if generator not available
        return context.getResources().getDisplayMetrics().widthPixels;
    }
}