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
 * Now simplified to pure data presentation - all metrics pre-calculated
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

    /**
     * Convert MetricsDayData list to RollingScoreData list for chart generator
     */
    private List<ChartDataRepository.RollingScoreData> convertToRollingScoreData(
            List<ChartDataRepository.MetricsDayData> metricsData) {
        if (metricsData == null) return null;

        List<ChartDataRepository.RollingScoreData> result = new ArrayList<>();
        for (ChartDataRepository.MetricsDayData day : metricsData) {
            // For rolling scores, we only have total value, not zone breakdown
            // This is a simplification - the chart generator expects zone breakdown
            // In a future update, we should store zone breakdown for rolling scores too
            result.add(new ChartDataRepository.RollingScoreData(
                    day.date, day.value, 0, 0));
        }
        return result;
    }

    /**
     * Convert MetricsDayData list to RollingTimeData list for chart generator
     */
    private List<ChartDataRepository.RollingTimeData> convertToRollingTimeData(
            List<ChartDataRepository.MetricsDayData> metricsData) {
        if (metricsData == null) return null;

        List<ChartDataRepository.RollingTimeData> result = new ArrayList<>();
        for (ChartDataRepository.MetricsDayData day : metricsData) {
            // For rolling times, we only have total seconds, not zone breakdown
            // This is a simplification - the chart generator expects zone breakdown
            result.add(new ChartDataRepository.RollingTimeData(
                    day.date, day.value, 0, 0));
        }
        return result;
    }

    public void regenerateChart() {
        AppLogger.d(TAG, "=== regenerateChart START ===");
        AppLogger.d(TAG, "regenerateChart: called with deviceId=" + deviceId +
                ", method=" + currentTrimpMethod +
                ", endDate=" + currentEndDate +
                ", duration=" + currentDuration +
                ", zoom=" + currentZoomFactor);

        if (currentDuration == 0) {
            AppLogger.d(TAG, "regenerateChart: invalid parameters - showing empty chart");
            showEmptyChart();
            return;
        }

        // Get current polarized targets
        double targetLow = settingsRepository.getPolarizedTargetLow();
        double targetModerate = settingsRepository.getPolarizedTargetModerate();
        double targetHigh = settingsRepository.getPolarizedTargetHigh();

        AppLogger.d(TAG, "regenerateChart: using polarized targets - low=" + targetLow +
                ", mod=" + targetModerate + ", high=" + targetHigh);

        // Translate endDate=0 (today) to actual date
        LocalDate endLocalDate;
        if (currentEndDate == 0) {
            endLocalDate = LocalDate.now();
            AppLogger.d(TAG, "regenerateChart: endDate=0 translated to today: " + endLocalDate);
        } else {
            endLocalDate = dataProcessor.intToLocalDate(currentEndDate);
        }

        // Calculate start date from end date and duration
        LocalDate startLocalDate = endLocalDate.minusDays(currentDuration - 1);
        int startDate = dataProcessor.localDateToInt(startLocalDate);
        int endDate = dataProcessor.localDateToInt(endLocalDate);

        AppLogger.d(TAG, "regenerateChart: using date range " + startDate + " to " + endDate);

        // Create complete date list for the time span
        List<LocalDate> allDates = new ArrayList<>();
        LocalDate current = startLocalDate;
        while (!current.isAfter(endLocalDate)) {
            allDates.add(current);
            current = current.plusDays(1);
        }
        int totalDays = allDates.size();
        AppLogger.d(TAG, "regenerateChart: date range has " + totalDays + " days");

        // Log first few dates for verification
        if (!allDates.isEmpty()) {
            StringBuilder dates = new StringBuilder("Dates: ");
            for (int i = 0; i < Math.min(3, allDates.size()); i++) {
                if (i > 0) dates.append(", ");
                dates.append(allDates.get(i));
            }
            if (allDates.size() > 3) dates.append("...");
            AppLogger.d(TAG, dates.toString());
        }

        // Calculate chart area width for grouping decisions
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int marginLeft = (int) (screenWidth * 0.075);
        int marginRight = (int) (screenWidth * 0.05);
        int chartAreaWidth = screenWidth - marginLeft - marginRight;
        AppLogger.d(TAG, "regenerateChart: screenWidth=" + screenWidth +
                ", chartAreaWidth=" + chartAreaWidth);

        // Determine grouping factor based on total days and screen width
        int maxBars = dataProcessor.calculateMaxBars(context);
        int groupSize = dataProcessor.determineGroupSize(totalDays, maxBars, chartAreaWidth);
        AppLogger.d(TAG, "regenerateChart: groupSize=" + groupSize + " (maxBars=" + maxBars + ")");

        // Get current settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();
        AppLogger.d(TAG, "regenerateChart: settings - trimpMethod=" + settings.getTrimpMethod() +
                ", endDate=" + settings.getEndDate() + ", duration=" + settings.getDuration() +
                ", layers: TRIMP=" + settings.isLayerTrimp() +
                ", ACWR/POL=" + settings.isLayerAcwrPol() +
                ", 7DAY=" + settings.isLayer7day() +
                ", RHR=" + settings.isLayerRhr() +
                ", HRV=" + settings.isLayerHrv());

        // Determine which main layer is active
        boolean useRolling = settings.isLayer7day();
        boolean useTrimp = settings.isLayerTrimp();
        AppLogger.d(TAG, "regenerateChart: useRolling=" + useRolling + ", useTrimp=" + useTrimp);

        // ========== QUERY TRIMP DATA ==========
        List<ChartDataRepository.TrimpDayData> trimpData = null;

        // Determine if we need TRIMP data for any layer
        boolean needTrimpData = useTrimp || useRolling || settings.isLayerAcwrPol();
        AppLogger.d(TAG, "regenerateChart: needTrimpData=" + needTrimpData);

        if (needTrimpData) {
            if (useRolling) {
                // For ROLLING layer, we need to query 6 extra days for proper 7-day rolling sums
                int queryStartDate = settingsRepository.calculateQueryStartDateInt(currentEndDate, currentDuration);
                AppLogger.d(TAG, "regenerateChart: ROLLING layer - extending query from " +
                        startDate + " back to " + queryStartDate);

                trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                        queryStartDate, endDate);
            } else {
                // For TRIMP or ACWR/POL layers, use original range
                AppLogger.d(TAG, "regenerateChart: querying TRIMP data for range " +
                        startDate + " to " + endDate);
                trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                        startDate, endDate);
            }

            AppLogger.d(TAG, "regenerateChart: TRIMP query returned " +
                    (trimpData != null ? trimpData.size() : 0) + " days of data");

            if (trimpData != null && !trimpData.isEmpty()) {
                ChartDataRepository.TrimpDayData first = trimpData.get(0);
                AppLogger.d(TAG, "First TRIMP day: " + first.date +
                        ", total=" + first.totalTrimp +
                        ", low=" + first.scoreLow + ", mod=" + first.scoreModerate + ", high=" + first.scoreHigh);
            }
        }

        // ========== QUERY ALL PRE-CALCULATED METRICS ==========

        // 1. Rolling scores (METRIC_ID=3)
        List<ChartDataRepository.MetricsDayData> rollingScores = null;
        double maxRollingScore = 100.0;

        // 2. Rolling time sums (METRIC_ID=5) - FIXED: Use dedicated method
        List<ChartDataRepository.RollingTimeData> rollingTimeData = null;
        double maxRollingHours = 24.0;

        if (useRolling) {
            AppLogger.d(TAG, "regenerateChart: querying rolling scores (METRIC_ID=3)");
            rollingScores = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.ROLLING_7DAY_SUM,
                    currentTrimpMethod, startDate, endDate);

            AppLogger.d(TAG, "regenerateChart: rolling scores query returned " +
                    (rollingScores != null ? rollingScores.size() : 0) + " days");

            if (rollingScores != null && !rollingScores.isEmpty()) {
                ChartDataRepository.MetricsDayData first = rollingScores.get(0);
                AppLogger.d(TAG, "First rolling score: date=" + first.date + ", value=" + first.value);
                maxRollingScore = dataRepository.getMaxMetricValue(rollingScores);
                AppLogger.d(TAG, "regenerateChart: max rolling score = " + maxRollingScore);
            }

            // FIX: Use dedicated method for rolling time sums
            AppLogger.d(TAG, "regenerateChart: querying rolling time sums (METRIC_ID=5)");
            rollingTimeData = dataRepository.getRollingTimeSums(deviceId,
                    currentTrimpMethod, startDate, endDate);

            AppLogger.d(TAG, "regenerateChart: rolling time sums query returned " +
                    (rollingTimeData != null ? rollingTimeData.size() : 0) + " days");

            if (rollingTimeData != null && !rollingTimeData.isEmpty()) {
                ChartDataRepository.RollingTimeData first = rollingTimeData.get(0);
                AppLogger.d(TAG, "First rolling time: date=" + first.date +
                        ", low=" + first.lowSeconds + "s, mod=" + first.moderateSeconds +
                        "s, high=" + first.highSeconds + "s, hours=" + first.totalHours);

                // Calculate max hours for scaling
                double maxSeconds = 0;
                for (ChartDataRepository.RollingTimeData rt : rollingTimeData) {
                    double totalSeconds = rt.lowSeconds + rt.moderateSeconds + rt.highSeconds;
                    if (totalSeconds > maxSeconds) maxSeconds = totalSeconds;
                }
                maxRollingHours = maxSeconds / 3600.0;
                AppLogger.d(TAG, "regenerateChart: max rolling hours = " + maxRollingHours);
            }
        } else {
            AppLogger.d(TAG, "regenerateChart: skipping rolling queries (useRolling=false)");
        }

        // 2. ACWR data (METRIC_ID=1)
        List<ChartDataRepository.MetricsDayData> acwrData = null;
        double maxAcwrValue = 4.0;

        if (settings.isLayerAcwrPol()) {
            AppLogger.d(TAG, "regenerateChart: querying ACWR data (METRIC_ID=1)");
            acwrData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.ACWR_EWMA,
                    currentTrimpMethod, startDate, endDate);

            AppLogger.d(TAG, "regenerateChart: ACWR query returned " +
                    (acwrData != null ? acwrData.size() : 0) + " days");

            if (acwrData != null && !acwrData.isEmpty()) {
                ChartDataRepository.MetricsDayData first = acwrData.get(0);
                AppLogger.d(TAG, "First ACWR: date=" + first.date + ", value=" + first.value);
                maxAcwrValue = dataRepository.getMaxAcwrValue(acwrData);
                AppLogger.d(TAG, "regenerateChart: max ACWR value = " + maxAcwrValue);
            }
        }

        // 3. Polarized data (scores and zone percentages)
        List<ChartDataRepository.MetricsDayData> polarizedScoreData = null;
        List<ChartDataRepository.MetricsDayData> polarizedLowData = null;
        List<ChartDataRepository.MetricsDayData> polarizedLowModData = null;
        List<ChartDataRepository.MetricsDayData> rollingPolarizedData = null;

        if (settings.isLayerAcwrPol()) {
            if (useRolling) {
                // Rolling polarized scores (METRIC_ID=4)
                AppLogger.d(TAG, "regenerateChart: querying rolling polarized scores (METRIC_ID=4)");
                rollingPolarizedData = dataRepository.getMetricsData(deviceId,
                        AppConstants.TrainingMetrics.ROLLING_TIME_POLARIZED,
                        currentTrimpMethod, startDate, endDate);

                AppLogger.d(TAG, "regenerateChart: rolling polarized query returned " +
                        (rollingPolarizedData != null ? rollingPolarizedData.size() : 0) + " days");

                if (rollingPolarizedData != null && !rollingPolarizedData.isEmpty()) {
                    ChartDataRepository.MetricsDayData first = rollingPolarizedData.get(0);
                    AppLogger.d(TAG, "First rolling polarized: date=" + first.date +
                            ", value=" + first.value);
                }
            } else if (useTrimp) {
                // Polarized scores (METRIC_ID=2)
                AppLogger.d(TAG, "regenerateChart: querying polarized scores (METRIC_ID=2)");
                polarizedScoreData = dataRepository.getMetricsData(deviceId,
                        AppConstants.TrainingMetrics.POLARIZED,
                        currentTrimpMethod, startDate, endDate);

                AppLogger.d(TAG, "regenerateChart: polarized scores query returned " +
                        (polarizedScoreData != null ? polarizedScoreData.size() : 0) + " days");

                // Zone percentages (METRIC_ID=6)
                AppLogger.d(TAG, "regenerateChart: querying zone percentages (METRIC_ID=6)");
                Map<LocalDate, double[]> zonePcts = dataRepository.getZonePercentages(
                        deviceId, currentTrimpMethod, startDate, endDate);

                AppLogger.d(TAG, "regenerateChart: zone percentages query returned " +
                        (zonePcts != null ? zonePcts.size() : 0) + " days");

                if (zonePcts != null && !zonePcts.isEmpty()) {
                    polarizedLowData = new ArrayList<>();
                    polarizedLowModData = new ArrayList<>();

                    for (Map.Entry<LocalDate, double[]> entry : zonePcts.entrySet()) {
                        double[] values = entry.getValue(); // [lowPct, modPct, highPct, lowModPct]
                        polarizedLowData.add(new ChartDataRepository.MetricsDayData(
                                entry.getKey(), values[0])); // lowPct
                        polarizedLowModData.add(new ChartDataRepository.MetricsDayData(
                                entry.getKey(), values[3])); // lowModPct
                    }

                    AppLogger.d(TAG, "regenerateChart: created " + polarizedLowData.size() +
                            " low zone entries and " + polarizedLowModData.size() +
                            " low+mod entries");

                    if (!polarizedLowData.isEmpty()) {
                        ChartDataRepository.MetricsDayData first = polarizedLowData.get(0);
                        AppLogger.d(TAG, "First low zone: date=" + first.date +
                                ", value=" + first.value);
                    }
                }
            }
        }

        // 4. RHR data
        List<ChartDataRepository.RhrDayData> rhrData = null;
        if (settings.isLayerRhr()) {
            AppLogger.d(TAG, "regenerateChart: querying RHR data");
            rhrData = dataRepository.getRhrData(deviceId, startDate, endDate);
            AppLogger.d(TAG, "regenerateChart: RHR query returned " +
                    (rhrData != null ? rhrData.size() : 0) + " days");
        }

        // 5. HRV data
        List<ChartDataRepository.HrvDayData> hrvData = null;
        if (settings.isLayerHrv()) {
            AppLogger.d(TAG, "regenerateChart: querying HRV data");
            hrvData = dataRepository.getHrvData(deviceId, startDate, endDate);
            AppLogger.d(TAG, "regenerateChart: HRV query returned " +
                    (hrvData != null ? hrvData.size() : 0) + " days");
        }

        // ========== APPLY CONSISTENT GROUPING TO ALL LAYERS ==========
        if (groupSize > 1) {
            AppLogger.d(TAG, "regenerateChart: applying grouping with size=" + groupSize);

            if (trimpData != null && !trimpData.isEmpty()) {
                int before = trimpData.size();
                trimpData = dataProcessor.groupTrimpData(trimpData, groupSize);
                AppLogger.d(TAG, "regenerateChart: TRIMP data grouped: " + before + " -> " +
                        (trimpData != null ? trimpData.size() : 0));
            }
            if (rollingScores != null && !rollingScores.isEmpty()) {
                int before = rollingScores.size();
                rollingScores = dataProcessor.groupMetricsData(rollingScores, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: rolling scores grouped: " + before + " -> " +
                        (rollingScores != null ? rollingScores.size() : 0));
            }
            if (rollingTimeData != null && !rollingTimeData.isEmpty()) {
                int before = rollingTimeData.size();
                rollingTimeData = dataProcessor.groupRollingTimeData(rollingTimeData, groupSize);
                AppLogger.d(TAG, "regenerateChart: rolling time data grouped: " + before + " -> " +
                        (rollingTimeData != null ? rollingTimeData.size() : 0));
            }
            if (rollingPolarizedData != null && !rollingPolarizedData.isEmpty()) {
                int before = rollingPolarizedData.size();
                rollingPolarizedData = dataProcessor.groupMetricsData(rollingPolarizedData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: rolling polarized grouped: " + before + " -> " +
                        (rollingPolarizedData != null ? rollingPolarizedData.size() : 0));
            }
            if (acwrData != null && !acwrData.isEmpty()) {
                int before = acwrData.size();
                acwrData = dataProcessor.groupMetricsData(acwrData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: ACWR data grouped: " + before + " -> " +
                        (acwrData != null ? acwrData.size() : 0));
            }
            if (polarizedScoreData != null && !polarizedScoreData.isEmpty()) {
                int before = polarizedScoreData.size();
                polarizedScoreData = dataProcessor.groupMetricsData(polarizedScoreData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: polarized scores grouped: " + before + " -> " +
                        (polarizedScoreData != null ? polarizedScoreData.size() : 0));
            }
            if (polarizedLowData != null && !polarizedLowData.isEmpty()) {
                int before = polarizedLowData.size();
                polarizedLowData = dataProcessor.groupMetricsData(polarizedLowData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: polarized low grouped: " + before + " -> " +
                        (polarizedLowData != null ? polarizedLowData.size() : 0));
            }
            if (polarizedLowModData != null && !polarizedLowModData.isEmpty()) {
                int before = polarizedLowModData.size();
                polarizedLowModData = dataProcessor.groupMetricsData(polarizedLowModData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: polarized low+mod grouped: " + before + " -> " +
                        (polarizedLowModData != null ? polarizedLowModData.size() : 0));
            }
            if (rhrData != null && !rhrData.isEmpty()) {
                int before = rhrData.size();
                rhrData = dataProcessor.groupRhrData(rhrData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: RHR data grouped: " + before + " -> " +
                        (rhrData != null ? rhrData.size() : 0));
            }
            if (hrvData != null && !hrvData.isEmpty()) {
                int before = hrvData.size();
                hrvData = dataProcessor.groupHrvData(hrvData, groupSize, allDates);
                AppLogger.d(TAG, "regenerateChart: HRV data grouped: " + before + " -> " +
                        (hrvData != null ? hrvData.size() : 0));
            }
        }

        // ========== CALCULATE STATISTICS FROM GROUPED DATA ==========

        double maxTrimp = (trimpData != null && !trimpData.isEmpty()) ?
                dataRepository.getMaxTrimpScore(trimpData) : 0;
        AppLogger.d(TAG, "regenerateChart: maxTrimp=" + maxTrimp);

        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;
        if (rhrData != null && !rhrData.isEmpty()) {
            rhrRange = dataRepository.getRhrRange(rhrData);
            avgRhr = dataRepository.getAverageRhr(rhrData);
            AppLogger.d(TAG, "regenerateChart: rhrRange=[" + rhrRange[0] + "," + rhrRange[1] +
                    "], avgRhr=" + avgRhr);
        }

        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;
        if (hrvData != null && !hrvData.isEmpty()) {
            hrvRange = dataRepository.getHrvRange(hrvData);
            avgHrv = dataRepository.getAverageHrv(hrvData);
            AppLogger.d(TAG, "regenerateChart: hrvRange=[" + hrvRange[0] + "," + hrvRange[1] +
                    "], avgHrv=" + avgHrv);
        }

        TrimpChartGenerator.LayerStates layerStates = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhr(),
                settings.isLayerHrv()
        );
        AppLogger.d(TAG, "regenerateChart: layerStates - TRIMP=" + layerStates.showTrimp +
                ", ACWR/POL=" + layerStates.showAcwrPol +
                ", 7DAY=" + layerStates.show7day +
                ", RHR=" + layerStates.showRhr +
                ", HRV=" + layerStates.showHrv);

        // Convert metrics data to the format expected by chart generator
        AppLogger.d(TAG, "regenerateChart: converting rolling data for chart generator");

        List<ChartDataRepository.RollingScoreData> rollingScoreData =
                convertToRollingScoreData(rollingScores);
        AppLogger.d(TAG, "regenerateChart: converted rollingScoreData size=" +
                (rollingScoreData != null ? rollingScoreData.size() : 0));

        if (rollingScoreData != null && !rollingScoreData.isEmpty()) {
            ChartDataRepository.RollingScoreData first = rollingScoreData.get(0);
            AppLogger.d(TAG, "First converted rollingScore: date=" + first.date +
                    ", low=" + first.low + ", mod=" + first.moderate + ", high=" + first.high +
                    ", total=" + first.total);
        }

        // Generate chart with all data - FIX: Pass rollingTimeData directly
        AppLogger.d(TAG, "regenerateChart: calling chartGenerator.generateChart with allDates size=" +
                allDates.size());
        AppLogger.d(TAG, "regenerateChart: rollingTimeData size=" +
                (rollingTimeData != null ? rollingTimeData.size() : 0));

        // Query RHR trend data if layer is active
        Map<LocalDate, double[]> rhrTrendData = null;
        if (settings.isLayerRhr()) {
            rhrTrendData = dataRepository.getRhrTrendData(deviceId, startDate, endDate);
            AppLogger.d(TAG, "regenerateChart: loaded " + (rhrTrendData != null ? rhrTrendData.size() : 0) + " days of RHR trend data");
        }

        // Query HRV trend data if layer is active
        Map<LocalDate, double[]> hrvTrendData = null;
        if (settings.isLayerHrv()) {
            hrvTrendData = dataRepository.getHrvTrendData(deviceId, startDate, endDate);
            AppLogger.d(TAG, "regenerateChart: loaded " + (hrvTrendData != null ? hrvTrendData.size() : 0) + " days of HRV trend data");
        }

        // Generate chart with all data - NOW INCLUDING TREND DATA
        SVG svg = chartGenerator.generateChart(allDates,
                trimpData,
                rollingScoreData,
                rollingTimeData,
                maxRollingScore, maxRollingHours,
                acwrData,
                polarizedScoreData, polarizedLowData, polarizedLowModData,
                rollingPolarizedData,
                rhrData, hrvData,
                rhrTrendData, hrvTrendData,  // NEW: Add trend data here
                maxTrimp, maxAcwrValue,
                rhrRange, avgRhr,
                hrvRange, avgHrv,
                currentTrimpMethod,
                settings.isShowPaiTimeLine(),
                layerStates,
                targetLow, targetModerate, targetHigh);

        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        if (svg != null) {
            AppLogger.d(TAG, "regenerateChart: SVG generated successfully");
            displayChart(svg);
        } else {
            AppLogger.e(TAG, "regenerateChart: SVG generation failed");
        }

        AppLogger.d(TAG, "=== regenerateChart END ===");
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
                false, false, false, false, false
        );

        // Create empty trend data maps
        Map<LocalDate, double[]> emptyTrendData = new HashMap<>();

        SVG svg = chartGenerator.generateChart(
                null,                    // allDates
                null,                    // trimpData
                null,                    // rollingScores
                null,                    // rollingTimes
                0.0,                     // maxRollingScore
                0.0,                     // maxRollingHours
                null,                    // acwrData
                null,                    // polarizedScoreData
                null,                    // polarizedLowData
                null,                    // polarizedLowModData
                null,                    // rollingPolarizedData
                null,                    // rhrData
                null,                    // hrvData
                emptyTrendData,           // rhrTrendData (NEW)
                emptyTrendData,           // hrvTrendData (NEW)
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
            displayChart(svg);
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