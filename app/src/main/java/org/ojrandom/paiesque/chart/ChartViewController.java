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
                AppLogger.d(TAG, "regenerateChart: loaded " + trimpEwmaValues.size() +
                        " TRIMP EWMA values for method " + currentTrimpMethod);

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

                AppLogger.d(TAG, "regenerateChart: calculated maxAcwrValue=" + maxAcwrValue);
            }
        }

        // ========== ROLLING SCORES WITH ZONE BREAKDOWN ==========
        List<ChartDataRepository.RollingScoreData> rollingScores = null;
        double maxRollingScore = 100.0;
        if (settings.isLayer7day()) {
            AppLogger.d(TAG, "Fetching rolling scores for device=" + deviceId +
                    ", method=" + currentTrimpMethod +
                    ", startDate=" + startDate + ", endDate=" + endDate);

            rollingScores = dataRepository.getRollingScoreZones(deviceId, currentTrimpMethod,
                    startDate, endDate);

            if (rollingScores != null && !rollingScores.isEmpty()) {
                maxRollingScore = dataRepository.getMaxRollingScore(rollingScores);
                AppLogger.d(TAG, "regenerateChart: loaded " + rollingScores.size() +
                        " rolling score zones, max=" + maxRollingScore);

                // Log first few items
                for (int i = 0; i < Math.min(3, rollingScores.size()); i++) {
                    ChartDataRepository.RollingScoreData rs = rollingScores.get(i);
                    AppLogger.d(TAG, String.format("Sample %d: %s low=%.2f mod=%.2f high=%.2f total=%.2f",
                            i, rs.date, rs.low, rs.moderate, rs.high, rs.total));
                }
            } else {
                AppLogger.w(TAG, "No rolling scores found for device=" + deviceId +
                        ", method=" + currentTrimpMethod);
            }
            AppLogger.d(TAG, "Layer states - show7day=" + settings.isLayer7day());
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