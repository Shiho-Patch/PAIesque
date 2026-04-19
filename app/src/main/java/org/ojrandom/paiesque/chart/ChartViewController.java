package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.widget.LinearLayout;

import com.caverock.androidsvg.SVG;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.repositories.SettingsRepository;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.logging.PerformanceTracker;
import org.ojrandom.paiesque.calculation.CalculationManager;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Controls chart display and regeneration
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
            AppLogger.d(TAG, "Device changed: " + this.deviceId + " -> " + newDeviceId);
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
        // Skip chart regeneration if calculation is running
        // Chart will be regenerated when calculation completes
        if (CalculationManager.isCalculationRunning()) {
            AppLogger.d(TAG, "Skipping chart regeneration - calculation in progress");
            return;
        }
        PerformanceTracker perf = new PerformanceTracker(TAG, "Chart generation");
        perf.addMetric("deviceId", deviceId);
        perf.addMetric("duration", currentDuration);
        perf.addMetric("method", currentTrimpMethod);

        AppLogger.d(TAG, "=== regenerateChart ===");

        chartContainer.removeAllViews();

        if (currentDuration == 0) {
            showEmptyChart();
            perf.addMetric("result", "empty");
            perf.stop();
            return;
        }

        long dataLoadStart = System.currentTimeMillis();

        // Get current polarized targets
        double targetLow = settingsRepository.getPolarizedTargetLow();
        double targetModerate = settingsRepository.getPolarizedTargetModerate();
        double targetHigh = settingsRepository.getPolarizedTargetHigh();

        LocalDate endLocalDate;
        if (currentEndDate == 0) {
            endLocalDate = LocalDate.now();
        } else {
            endLocalDate = dataProcessor.intToLocalDate(currentEndDate);
        }

        LocalDate startLocalDate = endLocalDate.minusDays(currentDuration - 1);
        int startDate = dataProcessor.localDateToInt(startLocalDate);
        int endDate = dataProcessor.localDateToInt(endLocalDate);

        List<LocalDate> allDates = new ArrayList<>();
        LocalDate current = startLocalDate;
        while (!current.isAfter(endLocalDate)) {
            allDates.add(current);
            current = current.plusDays(1);
        }

        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int marginLeft = (int) (screenWidth * 0.075);
        int marginRight = (int) (screenWidth * 0.05);
        int chartAreaWidth = screenWidth - marginLeft - marginRight;

        int maxBars = dataProcessor.calculateMaxBars(context);
        int groupSize = dataProcessor.determineGroupSize(allDates.size(), maxBars, chartAreaWidth);

        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        // Determine effective device ID for RHR/HRV based on setting
        String recoverySource = settingsRepository.getRecoveryDataSource();
        int rhrHrvDeviceId;
        if (AppConstants.RecoveryDataSource.ALWAYS_ALL.equals(recoverySource)) {
            rhrHrvDeviceId = -1;
            AppLogger.d(TAG, "Recovery source: ALWAYS_ALL, using deviceId=-1 for RHR/HRV (original=" + deviceId + ")");
        } else {
            rhrHrvDeviceId = deviceId;
            AppLogger.d(TAG, "Recovery source: SAME_AS_TRAINING, using deviceId=" + deviceId + " for RHR/HRV");
        }

        // TRIMP data
        List<ChartDataRepository.TrimpDayData> trimpData = null;
        if (settings.isLayerTrimp() || settings.isLayerAcwrPol()) {
            trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                    startDate, endDate);
        }

        // TRIMP EWMA values
        Map<LocalDate, double[]> trimpEwmaValues = null;
        double maxAcwrValue = 0;
        double maxEwmaValue = 0;

        if (settings.isLayerAcwrPol()) {
            trimpEwmaValues = dataRepository.getTrimpEwmaValues(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (trimpEwmaValues != null && !trimpEwmaValues.isEmpty()) {
                for (double[] values : trimpEwmaValues.values()) {
                    if (values != null) {
                        if (values.length > 2 && values[2] > maxAcwrValue) {
                            maxAcwrValue = values[2];
                        }
                        if (values.length > 0 && values[0] > maxEwmaValue) {
                            maxEwmaValue = values[0];
                        }
                        if (values.length > 1 && values[1] > maxEwmaValue) {
                            maxEwmaValue = values[1];
                        }
                    }
                }

                if (maxAcwrValue > 0) {
                    maxAcwrValue = maxAcwrValue * 1.2;
                    if (maxAcwrValue < 2.0) maxAcwrValue = 2.0;
                }
                if (maxEwmaValue <= 0) {
                    maxEwmaValue = 1.0;
                }
            }
        }

        // Rolling scores with zone breakdown
        List<ChartDataRepository.RollingScoreData> rollingScores = null;
        double maxRollingScore = 100.0;
        if (settings.isLayer7day()) {
            if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
                rollingScores = dataRepository.getRollingScoreZones(deviceId, currentTrimpMethod,
                        startDate, endDate);
            } else {
                rollingScores = dataRepository.getRollingScoreEWMA(deviceId, currentTrimpMethod,
                        startDate, endDate);
            }
        }

        // Rolling time data
        List<ChartDataRepository.RollingTimeData> rollingTimes = null;
        double maxRollingHours = 24.0;
        if (settings.isLayer7day()) {
            rollingTimes = dataRepository.getRollingTimeSums(deviceId,
                    currentTrimpMethod, startDate, endDate);
        }

        // Load rolling zone achievements for 7-day mode
        Map<LocalDate, double[]> rollingZoneAchievements = null;
        if (settings.isLayerAcwrPol() && settings.isLayer7day()) {
            rollingZoneAchievements = dataRepository.getRollingZoneAchievements(
                    deviceId,
                    currentTrimpMethod,
                    startDate,
                    endDate);

            if (rollingZoneAchievements != null) {
                AppLogger.d(TAG, "Loaded " + rollingZoneAchievements.size() + " rolling zone achievement records for 7-day mode");
            }
        }

        // Polarized scores and zone achievements
        List<TrimpChartGenerator.PolarizedPoint> polarizedScoreData = null;
        List<TrimpChartGenerator.PolarizedPoint> dailyAchievementLowData = null;
        List<TrimpChartGenerator.PolarizedPoint> dailyAchievementModData = null;
        List<TrimpChartGenerator.PolarizedPoint> dailyAchievementHighData = null;
        List<TrimpChartGenerator.PolarizedPoint> rollingPolarizedData = null;

        if (settings.isLayerAcwrPol()) {
            // Load polarized scores (blue line)
            Map<LocalDate, double[]> polarizedScores = dataRepository.getPolarizedScores(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (polarizedScores != null && !polarizedScores.isEmpty()) {
                polarizedScoreData = new ArrayList<>();
                for (Map.Entry<LocalDate, double[]> entry : polarizedScores.entrySet()) {
                    polarizedScoreData.add(new TrimpChartGenerator.PolarizedPoint(
                            entry.getKey(), entry.getValue()[0]));
                }
            }

            // Load daily zone achievements for TRIMP mode
            Map<LocalDate, double[]> dailyAchievements = null;
            if (settings.isLayerAcwrPol() && !settings.isLayer7day()) {
                dailyAchievements = dataRepository.getDailyZoneAchievements(
                        deviceId,
                        currentTrimpMethod,
                        startDate,
                        endDate);

                if (dailyAchievements != null) {
                    AppLogger.d(TAG, "Loaded " + dailyAchievements.size() + " daily achievement records for TRIMP mode");

                    // Split into separate lists for each zone
                    dailyAchievementLowData = new ArrayList<>();
                    dailyAchievementModData = new ArrayList<>();
                    dailyAchievementHighData = new ArrayList<>();

                    for (Map.Entry<LocalDate, double[]> entry : dailyAchievements.entrySet()) {
                        double[] values = entry.getValue();
                        dailyAchievementLowData.add(new TrimpChartGenerator.PolarizedPoint(
                                entry.getKey(), values[0]));
                        dailyAchievementModData.add(new TrimpChartGenerator.PolarizedPoint(
                                entry.getKey(), values[1]));
                        dailyAchievementHighData.add(new TrimpChartGenerator.PolarizedPoint(
                                entry.getKey(), values[2]));
                    }
                }
            }

            // Load rolling polarized score for 7-day mode
            if (settings.isLayer7day() && polarizedScores != null) {
                rollingPolarizedData = new ArrayList<>();
                for (Map.Entry<LocalDate, double[]> entry : polarizedScores.entrySet()) {
                    if (entry.getValue().length > 1 && entry.getValue()[1] > 0) {
                        rollingPolarizedData.add(new TrimpChartGenerator.PolarizedPoint(
                                entry.getKey(), entry.getValue()[1]));
                    }
                }
            }
        }

        // RHR trend data
        Map<LocalDate, double[]> rhrTrendData = null;
        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;
        if (settings.isLayerRhrDaily() || settings.isLayerRhrTrends()) {
            rhrTrendData = dataRepository.getRhrTrendData(rhrHrvDeviceId, startDate, endDate);
        }

        // HRV trend data
        Map<LocalDate, double[]> hrvTrendData = null;
        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;
        if (settings.isLayerHrvDaily() || settings.isLayerHrvTrends()) {
            hrvTrendData = dataRepository.getHrvTrendData(rhrHrvDeviceId, startDate, endDate);
        }

        // Fill data to match complete date range
        if (trimpData != null) {
            trimpData = fillTrimpData(trimpData, allDates);
        }

        if (rollingScores != null) {
            rollingScores = fillRollingScoreData(rollingScores, allDates);
        }

        if (rollingTimes != null) {
            rollingTimes = fillRollingTimeData(rollingTimes, allDates);
        }

        if (rhrTrendData != null) {
            rhrTrendData = fillTrendData(rhrTrendData, allDates);
        }

        if (hrvTrendData != null) {
            hrvTrendData = fillTrendData(hrvTrendData, allDates);
        }

        if (rollingZoneAchievements != null) {
            rollingZoneAchievements = fillTrendData(rollingZoneAchievements, allDates);
        }

        if (polarizedScoreData != null) {
            polarizedScoreData = fillPolarizedData(polarizedScoreData, allDates);
        }
        if (dailyAchievementLowData != null) {
            dailyAchievementLowData = fillPolarizedData(dailyAchievementLowData, allDates);
        }
        if (dailyAchievementModData != null) {
            dailyAchievementModData = fillPolarizedData(dailyAchievementModData, allDates);
        }
        if (dailyAchievementHighData != null) {
            dailyAchievementHighData = fillPolarizedData(dailyAchievementHighData, allDates);
        }
        if (rollingPolarizedData != null) {
            rollingPolarizedData = fillPolarizedData(rollingPolarizedData, allDates);
        }

        if (trimpEwmaValues != null) {
            trimpEwmaValues = fillTrendData(trimpEwmaValues, allDates);
        }

        long dataLoadDuration = System.currentTimeMillis() - dataLoadStart;
        perf.addMetric("dataLoadMs", dataLoadDuration);

        // Apply grouping if needed
        if (groupSize > 1) {
            AppLogger.d(TAG, "Grouping enabled: size=" + groupSize);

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

            if (rollingZoneAchievements != null) {
                rollingZoneAchievements = groupTrendData(rollingZoneAchievements, groupSize);
            }

            if (trimpEwmaValues != null) {
                trimpEwmaValues = groupTrendData(trimpEwmaValues, groupSize);
            }

            if (polarizedScoreData != null) {
                polarizedScoreData = groupPolarizedData(polarizedScoreData, allDates, groupSize);
            }
            if (dailyAchievementLowData != null) {
                dailyAchievementLowData = groupPolarizedData(dailyAchievementLowData, allDates, groupSize);
            }
            if (dailyAchievementModData != null) {
                dailyAchievementModData = groupPolarizedData(dailyAchievementModData, allDates, groupSize);
            }
            if (dailyAchievementHighData != null) {
                dailyAchievementHighData = groupPolarizedData(dailyAchievementHighData, allDates, groupSize);
            }
            if (rollingPolarizedData != null) {
                rollingPolarizedData = groupPolarizedData(rollingPolarizedData, allDates, groupSize);
            }

            allDates = groupDates(allDates, groupSize);
        }

        // Recalculate max values after grouping
        if (rollingScores != null && !rollingScores.isEmpty()) {
            maxRollingScore = dataRepository.getMaxRollingScore(rollingScores);
        }

        if (rollingTimes != null && !rollingTimes.isEmpty()) {
            double maxSeconds = 0;
            for (ChartDataRepository.RollingTimeData rt : rollingTimes) {
                double totalSeconds = rt.lowSeconds + rt.moderateSeconds + rt.highSeconds;
                if (totalSeconds > maxSeconds) maxSeconds = totalSeconds;
            }
            maxRollingHours = maxSeconds / 3600.0;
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
                // Ensure minimum range of 10 bpm for single-point or clustered data
                if (max - min < 10.0) {
                    double center = (min + max) / 2.0;
                    min = center - 5.0;
                    max = center + 5.0;
                }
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
                // Ensure minimum range of 10 ms for single-point or clustered data
                if (max - min < 10.0) {
                    double center = (min + max) / 2.0;
                    min = center - 5.0;
                    max = center + 5.0;
                }
                hrvRange = new double[]{min, max};
                avgHrv = sum / count;
            }
        }

        TrimpChartGenerator.LayerStates combinedState = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhrDaily(),
                settings.isLayerRhrTrends(),
                settings.isLayerHrvDaily(),
                settings.isLayerHrvTrends()
        );
        AppLogger.d(TAG, "Layer states: " + combinedState.toString());

        double maxTrimp = (trimpData != null && !trimpData.isEmpty()) ?
                dataRepository.getMaxTrimpScore(trimpData) : 0;

        long renderStart = System.currentTimeMillis();

        SVG svg = chartGenerator.generateChart(
                allDates,
                trimpData,
                trimpEwmaValues,
                rollingScores,
                rollingTimes,
                maxRollingScore,
                maxRollingHours,
                polarizedScoreData,
                dailyAchievementLowData,
                dailyAchievementModData,
                dailyAchievementHighData,
                rollingPolarizedData,
                null,
                null,
                rhrTrendData,
                hrvTrendData,
                maxTrimp,
                maxAcwrValue,
                maxEwmaValue,
                rhrRange,
                avgRhr,
                hrvRange,
                avgHrv,
                currentTrimpMethod,
                settings.isShowPaiTimeLine(),
                combinedState,
                rollingZoneAchievements,
                targetLow,
                targetModerate,
                targetHigh
        );

        long renderDuration = System.currentTimeMillis() - renderStart;
        perf.addMetric("renderMs", renderDuration);

        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        if (this.lastGeneratedSvgString == null && svg != null) {
            try {
                this.lastGeneratedSvgString = svg.toString();
            } catch (Exception e) {
                AppLogger.e(TAG, "Error converting SVG to string", e);
            }
        }

        if (svg != null) {
            addChartToContainer(svg);
        } else {
            showEmptyChart();
        }

        perf.stop();
        AppLogger.d(TAG, "=== regenerateChart complete ===");
    }

    private List<ChartDataRepository.TrimpDayData> fillTrimpData(
            List<ChartDataRepository.TrimpDayData> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        Map<LocalDate, ChartDataRepository.TrimpDayData> dataMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : originalData) {
            dataMap.put(day.date, day);
        }

        List<ChartDataRepository.TrimpDayData> filled = new ArrayList<>();
        for (LocalDate date : allDates) {
            ChartDataRepository.TrimpDayData existing = dataMap.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                filled.add(new ChartDataRepository.TrimpDayData(
                        date, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0));
            }
        }

        return filled;
    }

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

        return filled;
    }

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

        return filled;
    }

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
                filled.put(date, null);
            }
        }

        return filled;
    }

    private List<TrimpChartGenerator.PolarizedPoint> fillPolarizedData(
            List<TrimpChartGenerator.PolarizedPoint> originalData,
            List<LocalDate> allDates) {

        if (originalData == null || originalData.isEmpty()) {
            return null;
        }

        Map<LocalDate, Double> dataMap = new HashMap<>();
        for (TrimpChartGenerator.PolarizedPoint point : originalData) {
            dataMap.put(point.date, point.value);
        }

        List<TrimpChartGenerator.PolarizedPoint> filled = new ArrayList<>();
        for (LocalDate date : allDates) {
            Double value = dataMap.get(date);
            if (value != null) {
                filled.add(new TrimpChartGenerator.PolarizedPoint(date, value));
            } else {
                filled.add(null);
            }
        }

        return filled;
    }

    private void addChartToContainer(SVG svg) {
        if (svg == null) return;

        com.caverock.androidsvg.SVGImageView imageView =
                new com.caverock.androidsvg.SVGImageView(context);
        imageView.setSVG(svg);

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

        Map<LocalDate, double[]> emptyTrendData = new HashMap<>();
        Map<LocalDate, double[]> emptyTrimpEwma = new HashMap<>();
        Map<LocalDate, double[]> emptyRollingZoneAchievements = new HashMap<>();

        SVG svg = chartGenerator.generateChart(
                null,                          // allDates
                null,                          // trimpData
                emptyTrimpEwma,                 // trimpEwmaValues
                null,                          // rollingScores
                null,                          // rollingTimes
                0.0,                           // maxRollingScore
                0.0,                           // maxRollingHours
                null,                          // polarizedScoreData (blue)
                null,                          // polarizedLowData (green)
                null,                          // polarizedLowModData (yellow)
                null,                          // polarizedHighData (red) - NEW
                null,                          // rollingPolarizedData
                null,                          // rhrData
                null,                          // hrvData
                emptyTrendData,                 // rhrTrendData
                emptyTrendData,                 // hrvTrendData
                0.0,                           // maxTrimpScore
                0.0,                           // maxAcwrValue
                0.0,                           // maxEwmaValue
                new double[]{0,100},            // rhrRange
                0.0,                           // avgRhr
                new double[]{0,100},            // hrvRange
                0.0,                           // avgHrv
                AppConstants.TrimpMethods.CHENG, // currentTrimpMethod
                false,                          // showPaiTimeLine
                emptyLayers,                    // layerStates
                emptyRollingZoneAchievements,    // rollingZoneAchievements for 7-day mode
                70.0,                           // targetLow
                10.0,                           // targetModerate
                20.0                            // targetHigh
        );

        if (svg != null) {
            this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();
            if (this.lastGeneratedSvgString == null) {
                try {
                    this.lastGeneratedSvgString = svg.toString();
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

    private Map<LocalDate, double[]> groupTrendData(Map<LocalDate, double[]> data, int groupSize) {
        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<Map.Entry<LocalDate, double[]>> entries = new ArrayList<>(data.entrySet());
        Map<LocalDate, double[]> grouped = new LinkedHashMap<>();

        for (int i = 0; i < entries.size(); i += groupSize) {
            int end = Math.min(i + groupSize, entries.size());
            List<Map.Entry<LocalDate, double[]>> chunk = entries.subList(i, end);

            LocalDate groupDate = chunk.get(0).getKey();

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

            if (sums != null && validCount > 0) {
                double[] avg = new double[arrayLength];
                for (int j = 0; j < arrayLength; j++) {
                    avg[j] = sums[j] / validCount;
                }
                grouped.put(groupDate, avg);
            } else {
                grouped.put(groupDate, null);
            }
        }

        return grouped;
    }

    private List<TrimpChartGenerator.PolarizedPoint> groupPolarizedData(
            List<TrimpChartGenerator.PolarizedPoint> data,
            List<LocalDate> allDates,
            int groupSize) {

        if (data == null || data.isEmpty() || groupSize <= 1) return data;

        List<TrimpChartGenerator.PolarizedPoint> grouped = new ArrayList<>();

        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<TrimpChartGenerator.PolarizedPoint> chunk = data.subList(i, end);

            LocalDate groupDate = allDates.get(i);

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
                grouped.add(null);
            } else if (validCount > 0) {
                double avg = sum / validCount;
                grouped.add(new TrimpChartGenerator.PolarizedPoint(groupDate, avg));
            } else {
                grouped.add(null);
            }
        }

        return grouped;
    }

    private List<LocalDate> groupDates(List<LocalDate> dates, int groupSize) {
        if (dates == null || dates.isEmpty() || groupSize <= 1) return dates;

        List<LocalDate> grouped = new ArrayList<>();
        for (int i = 0; i < dates.size(); i += groupSize) {
            grouped.add(dates.get(i));
        }

        return grouped;
    }

    public int getChartWidth() {
        if (chartGenerator != null) {
            return chartGenerator.getChartWidth();
        }
        return context.getResources().getDisplayMetrics().widthPixels;
    }
}