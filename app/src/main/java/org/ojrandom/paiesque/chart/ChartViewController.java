package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.widget.LinearLayout;

import com.caverock.androidsvg.SVG;
import com.caverock.androidsvg.SVGImageView;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.SettingsRepository;
import org.ojrandom.paiesque.chart.ChartDataRepository;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.training.TrainingMetricsCalculator;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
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
    private final org.ojrandom.paiesque.chart.ChartDataProcessor dataProcessor;
    private final SettingsRepository settingsRepository;
    private int deviceId;

    private org.ojrandom.paiesque.chart.TrimpChartGenerator chartGenerator;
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
        this.dataProcessor = new org.ojrandom.paiesque.chart.ChartDataProcessor();
        this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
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
            this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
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
     * Calculate 7-day rolling sums from daily TRIMP data
     */
    private List<ChartDataRepository.RollingScoreData> calculateRollingScores(
            List<ChartDataRepository.TrimpDayData> trimpData, List<LocalDate> allDates) {

        List<ChartDataRepository.RollingScoreData> result = new ArrayList<>();
        if (trimpData == null || trimpData.isEmpty()) return result;

        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        for (LocalDate date : allDates) {
            double scoreLow = 0;
            double scoreMod = 0;
            double scoreHigh = 0;
            int daysFound = 0;

            for (int i = 0; i < 7; i++) {
                LocalDate lookupDate = date.minusDays(i);
                ChartDataRepository.TrimpDayData day = trimpMap.get(lookupDate);
                if (day != null) {
                    scoreLow += day.scoreLow;
                    scoreMod += day.scoreModerate;
                    scoreHigh += day.scoreHigh;
                    daysFound++;
                }
            }

            if (daysFound > 0) {
                result.add(new ChartDataRepository.RollingScoreData(date, scoreLow, scoreMod, scoreHigh));
            }
        }

        AppLogger.d(TAG, "calculateRollingScores: generated " + result.size() + " days");
        return result;
    }

    /**
     * Calculate 7-day rolling time sums from daily TRIMP data
     */
    private List<ChartDataRepository.RollingTimeData> calculateRollingTimes(
            List<ChartDataRepository.TrimpDayData> trimpData, List<LocalDate> allDates) {

        List<ChartDataRepository.RollingTimeData> result = new ArrayList<>();
        if (trimpData == null || trimpData.isEmpty()) return result;

        Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
        for (ChartDataRepository.TrimpDayData day : trimpData) {
            trimpMap.put(day.date, day);
        }

        for (LocalDate date : allDates) {
            double timeLow = 0;
            double timeMod = 0;
            double timeHigh = 0;
            int daysFound = 0;

            for (int i = 0; i < 7; i++) {
                LocalDate lookupDate = date.minusDays(i);
                ChartDataRepository.TrimpDayData day = trimpMap.get(lookupDate);
                if (day != null) {
                    timeLow += day.timeLowSeconds;
                    timeMod += day.timeModerateSeconds;
                    timeHigh += day.timeHighSeconds;
                    daysFound++;
                }
            }

            if (daysFound > 0) {
                result.add(new ChartDataRepository.RollingTimeData(date, timeLow, timeMod, timeHigh));
            }
        }

        AppLogger.d(TAG, "calculateRollingTimes: generated " + result.size() + " days");
        return result;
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

    public void regenerateChart() {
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

        LocalDate startLocalDate = endLocalDate.minusDays(currentDuration - 1);
        int startDate = dataProcessor.localDateToInt(startLocalDate);
        int endDate = dataProcessor.localDateToInt(endLocalDate); // Use actual date for queries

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

        // Calculate chart area width for grouping decisions
        int screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        int marginLeft = (int) (screenWidth * 0.075);
        int marginRight = (int) (screenWidth * 0.05);
        int chartAreaWidth = screenWidth - marginLeft - marginRight;

        // Determine grouping factor based on total days and screen width
        int maxBars = dataProcessor.calculateMaxBars(context);
        int groupSize = dataProcessor.determineGroupSize(totalDays, maxBars, chartAreaWidth);
        AppLogger.d(TAG, "regenerateChart: groupSize=" + groupSize + " (maxBars=" + maxBars + ")");

        // Get current settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();

        // Determine which main layer is active
        boolean useRolling = settings.isLayer7day();
        boolean useTrimp = settings.isLayerTrimp();

        // ========== QUERY TRIMP DATA ==========
        List<ChartDataRepository.TrimpDayData> trimpData = null;

        // Determine if we need TRIMP data for any layer
        boolean needTrimpData = useTrimp || useRolling || settings.isLayerAcwrPol();

        if (needTrimpData) {
            if (useRolling) {
                // For ROLLING layer, we need to query 6 extra days for proper 7-day rolling sums
                LocalDate extendedStartLocalDate = startLocalDate.minusDays(6);
                int extendedStartDate = dataProcessor.localDateToInt(extendedStartLocalDate);

                AppLogger.d(TAG, "regenerateChart: ROLLING layer - extending query from " +
                        startDate + " back to " + extendedStartDate);

                trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                        extendedStartDate, endDate); // Use endDate, not currentEndDate
            } else {
                // For TRIMP or ACWR/POL layers, use original range
                trimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod,
                        startDate, endDate); // Use endDate, not currentEndDate
            }

            AppLogger.d(TAG, "regenerateChart: TRIMP query returned " +
                    (trimpData != null ? trimpData.size() : 0) + " days of data");
        }

        // ========== CALCULATE ROLLING DATA IF NEEDED ==========
        List<ChartDataRepository.RollingScoreData> rollingScores = null;
        List<ChartDataRepository.RollingTimeData> rollingTimes = null;
        double maxRollingScore = 100.0;
        double maxRollingHours = 24.0;

        // List for polarized scores calculated from rolling times
        List<ChartDataRepository.MetricsDayData> rollingPolarizedData = null;

        if (useRolling && trimpData != null && !trimpData.isEmpty()) {
            rollingScores = calculateRollingScores(trimpData, allDates);
            rollingTimes = calculateRollingTimes(trimpData, allDates);

            if (rollingScores != null && !rollingScores.isEmpty()) {
                maxRollingScore = dataRepository.getMaxRollingScore(rollingScores);
                AppLogger.d(TAG, "regenerateChart: max rolling score = " + maxRollingScore);
            }
            if (rollingTimes != null && !rollingTimes.isEmpty()) {
                maxRollingHours = dataRepository.getMaxRollingHours(rollingTimes);
                AppLogger.d(TAG, "regenerateChart: max rolling hours = " + maxRollingHours);

                // Calculate polarized scores from rolling times if ACWR/POL layer is enabled
                if (settings.isLayerAcwrPol()) {
                    rollingPolarizedData = new ArrayList<>();
                    for (ChartDataRepository.RollingTimeData day : rollingTimes) {
                        double totalSeconds = day.lowSeconds + day.moderateSeconds + day.highSeconds;
                        if (totalSeconds > 0) {
                            TrainingMetricsCalculator.PolarizedResult result =
                                    TrainingMetricsCalculator.calculatePolarizedScore(
                                            totalSeconds,
                                            day.lowSeconds,
                                            day.moderateSeconds,
                                            day.highSeconds,
                                            targetLow,
                                            targetModerate,
                                            targetHigh);
                            if (result.score != null) {
                                rollingPolarizedData.add(new ChartDataRepository.MetricsDayData(
                                        day.date, result.score));
                            }
                        }
                    }
                    AppLogger.d(TAG, "regenerateChart: calculated " +
                            (rollingPolarizedData != null ? rollingPolarizedData.size() : 0) +
                            " polarized scores from rolling times");
                }
            }
        }

        // ========== QUERY ACWR AND CALCULATE POLARIZED DATA ==========
        List<ChartDataRepository.MetricsDayData> acwrData = null;
        List<ChartDataRepository.MetricsDayData> polarizedScoreData = null;
        List<ChartDataRepository.MetricsDayData> polarizedLowData = null;
        List<ChartDataRepository.MetricsDayData> polarizedLowModData = null;
        double maxAcwrValue = 4.0;

        if (settings.isLayerAcwrPol()) {
            // Get ACWR data from database
            acwrData = dataRepository.getMetricsData(deviceId,
                    AppConstants.TrainingMetrics.ACWR_EWMA,
                    currentTrimpMethod, startDate, endDate); // Use endDate, not currentEndDate

            if (acwrData != null && !acwrData.isEmpty()) {
                maxAcwrValue = dataRepository.getMaxAcwrValue(acwrData);
            }

            // Calculate polarized metrics directly from TRIMP data (only for TRIMP mode)
            if (useTrimp && trimpData != null && !trimpData.isEmpty()) {
                polarizedScoreData = new ArrayList<>();
                polarizedLowData = new ArrayList<>();
                polarizedLowModData = new ArrayList<>();

                // Create map for O(1) lookup by date
                Map<LocalDate, ChartDataRepository.TrimpDayData> trimpMap = new HashMap<>();
                for (ChartDataRepository.TrimpDayData day : trimpData) {
                    trimpMap.put(day.date, day);
                }

                // For each date in our range, calculate polarized metrics
                for (LocalDate date : allDates) {
                    ChartDataRepository.TrimpDayData day = trimpMap.get(date);
                    if (day != null) {
                        double totalSeconds = day.timeLowSeconds + day.timeModerateSeconds + day.timeHighSeconds;
                        if (totalSeconds > 0) {
                            // Calculate zone percentages
                            double lowPct = (day.timeLowSeconds / totalSeconds) * 100;
                            double modPct = (day.timeModerateSeconds / totalSeconds) * 100;
                            double highPct = (day.timeHighSeconds / totalSeconds) * 100;

                            // Calculate polarized score using existing calculator
                            TrainingMetricsCalculator.PolarizedResult result =
                                    TrainingMetricsCalculator.calculatePolarizedScore(
                                            totalSeconds,
                                            day.timeLowSeconds,
                                            day.timeModerateSeconds,
                                            day.timeHighSeconds,
                                            targetLow,
                                            targetModerate,
                                            targetHigh);

                            if (result.score != null) {
                                polarizedScoreData.add(new ChartDataRepository.MetricsDayData(date, result.score));
                                polarizedLowData.add(new ChartDataRepository.MetricsDayData(date, lowPct));
                                polarizedLowModData.add(new ChartDataRepository.MetricsDayData(date, lowPct + modPct));

                                AppLogger.d(TAG, String.format("Polarized data for %s: score=%.1f, low=%.1f%%, low+mod=%.1f%%",
                                        date, result.score, lowPct, lowPct + modPct));
                            }
                        }
                    }
                }

                AppLogger.d(TAG, "Calculated polarized metrics: score=" +
                        (polarizedScoreData != null ? polarizedScoreData.size() : 0) +
                        ", low=" + (polarizedLowData != null ? polarizedLowData.size() : 0) +
                        ", lowMod=" + (polarizedLowModData != null ? polarizedLowModData.size() : 0));
            }
        }

        // ========== QUERY RHR DATA ==========
        List<ChartDataRepository.RhrDayData> rhrData = null;
        if (settings.isLayerRhr()) {
            rhrData = dataRepository.getRhrData(deviceId, startDate, endDate); // Use endDate, not currentEndDate
        }

        // ========== QUERY HRV DATA ==========
        List<ChartDataRepository.HrvDayData> hrvData = null;
        if (settings.isLayerHrv()) {
            hrvData = dataRepository.getHrvData(deviceId, startDate, endDate); // Use endDate, not currentEndDate
        }

        // ========== APPLY CONSISTENT GROUPING TO ALL LAYERS ==========
        if (groupSize > 1) {
            if (trimpData != null && !trimpData.isEmpty()) {
                trimpData = dataProcessor.groupTrimpData(trimpData, groupSize);
            }
            if (rollingScores != null && !rollingScores.isEmpty()) {
                rollingScores = dataProcessor.groupRollingScoreData(rollingScores, groupSize);
            }
            if (rollingTimes != null && !rollingTimes.isEmpty()) {
                rollingTimes = dataProcessor.groupRollingTimeData(rollingTimes, groupSize);
            }
            if (rollingPolarizedData != null && !rollingPolarizedData.isEmpty()) {
                rollingPolarizedData = dataProcessor.groupMetricsData(rollingPolarizedData, groupSize, allDates);
            }
            if (acwrData != null && !acwrData.isEmpty()) {
                acwrData = dataProcessor.groupMetricsData(acwrData, groupSize, allDates);
            }
            if (polarizedScoreData != null && !polarizedScoreData.isEmpty()) {
                polarizedScoreData = dataProcessor.groupMetricsData(polarizedScoreData, groupSize, allDates);
            }
            if (polarizedLowData != null && !polarizedLowData.isEmpty()) {
                polarizedLowData = dataProcessor.groupMetricsData(polarizedLowData, groupSize, allDates);
            }
            if (polarizedLowModData != null && !polarizedLowModData.isEmpty()) {
                polarizedLowModData = dataProcessor.groupMetricsData(polarizedLowModData, groupSize, allDates);
            }
            if (rhrData != null && !rhrData.isEmpty()) {
                rhrData = dataProcessor.groupRhrData(rhrData, groupSize, allDates);
            }
            if (hrvData != null && !hrvData.isEmpty()) {
                hrvData = dataProcessor.groupHrvData(hrvData, groupSize, allDates);
            }
        }

        // ========== CALCULATE STATISTICS FROM GROUPED DATA ==========

        double maxTrimp = (trimpData != null && !trimpData.isEmpty()) ?
                dataRepository.getMaxTrimpScore(trimpData) : 0;

        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;
        if (rhrData != null && !rhrData.isEmpty()) {
            rhrRange = dataRepository.getRhrRange(rhrData);
            avgRhr = dataRepository.getAverageRhr(rhrData);
        }

        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;
        if (hrvData != null && !hrvData.isEmpty()) {
            hrvRange = dataRepository.getHrvRange(hrvData);
            avgHrv = dataRepository.getAverageHrv(hrvData);
        }

        TrimpChartGenerator.LayerStates layerStates = new TrimpChartGenerator.LayerStates(
                settings.isLayerTrimp(),
                settings.isLayerAcwrPol(),
                settings.isLayer7day(),
                settings.isLayerRhr(),
                settings.isLayerHrv()
        );

        // Generate chart with all data
        SVG svg = chartGenerator.generateChart(allDates,
                trimpData,
                rollingScores, rollingTimes, maxRollingScore, maxRollingHours,
                acwrData,
                polarizedScoreData, polarizedLowData, polarizedLowModData,
                rollingPolarizedData,
                rhrData, hrvData,
                maxTrimp, maxAcwrValue,
                rhrRange, avgRhr,
                hrvRange, avgHrv,
                currentTrimpMethod,
                settings.isShowPaiTimeLine(),
                layerStates,
                targetLow, targetModerate, targetHigh);

        this.lastGeneratedSvgString = chartGenerator.getLastGeneratedSvgString();

        if (svg != null) {
            displayChart(svg);
        }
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
                0.0,                     // maxTrimpScore
                0.0,                     // maxAcwrValue
                new double[]{0,100},     // rhrRange
                0.0,                     // avgRhr
                new double[]{0,100},     // hrvRange
                0.0,                     // avgHrv
                AppConstants.TrimpMethods.CHENG,  // currentTrimpMethod
                false,                   // showPaiTimeLine
                emptyLayers,              // layerStates
                70.0, 10.0, 20.0);       // default polarized targets (unused in empty chart)
        if (svg != null) {
            displayChart(svg);
        }
    }

    public void onConfigurationChanged() {
        this.chartGenerator = new org.ojrandom.paiesque.chart.TrimpChartGenerator(context, currentZoomFactor);
        regenerateChart();
    }

    public String getLastGeneratedSvgString() {
        return lastGeneratedSvgString;
    }

    public boolean hasData() {
        return lastGeneratedSvgString != null && !lastGeneratedSvgString.contains("No data available");
    }
}