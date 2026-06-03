package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.FrameLayout;

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.data.repositories.SettingsRepository;
import org.ojrandom.paiesque.logging.AppLogger;
import org.ojrandom.paiesque.calculation.CalculationManager;

import java.time.LocalDate;
import java.util.*;

/**
 * Controls chart display and dynamic grouping.
 * Replaces all SVG handling with a ChartView + ChartCanvasRenderer.
 */
public class ChartViewController {
    private static final String TAG = "ChartViewController";


    public static class LayerStates {
        public boolean showTrimp, showAcwrPol, show7day,
                showRhrDaily, showRhrTrends,
                showHrvDaily, showHrvTrends;

        public LayerStates(boolean t, boolean a, boolean s,
                           boolean rd, boolean rt, boolean hd, boolean ht) {
            showTrimp = t; showAcwrPol = a; show7day = s;
            showRhrDaily = rd; showRhrTrends = rt;
            showHrvDaily = hd; showHrvTrends = ht;
        }
    }

    private final Context context;
    private final ChartView chartView;
    private final ChartDataRepository dataRepository;
    private final ChartDataProcessor dataProcessor;
    private final SettingsRepository settingsRepository;
    private int deviceId;
    private int currentTrimpMethod;

    // Cached raw (ungrouped) data for the full history
    private List<ChartDataRepository.TrimpDayData> rawTrimpData;
    private Map<LocalDate, double[]> rawRhrTrendData;
    private Map<LocalDate, double[]> rawHrvTrendData;
    private Map<LocalDate, double[]> rawTrimpEwma;
    private List<ChartDataRepository.RollingScoreData> rawRollingScores;
    private List<ChartDataRepository.RollingTimeData> rawRollingTimes;
    private Map<LocalDate, double[]> rawRollingZoneAchievements;
    private List<ChartCanvasRenderer.PolarizedPoint> rawPolarizedScoreData;
    private List<ChartCanvasRenderer.PolarizedPoint> rawDailyAchievementLow;
    private List<ChartCanvasRenderer.PolarizedPoint> rawDailyAchievementMod;
    private List<ChartCanvasRenderer.PolarizedPoint> rawDailyAchievementHigh;
    private List<ChartCanvasRenderer.PolarizedPoint> rawRollingPolarizedData;

    // All dates in the full dataset (sorted)
    private List<LocalDate> allRawDates;

    // Current viewport state (visible date range and scale)
    private LocalDate visibleStart;
    private LocalDate visibleEnd;
    private float currentScaleX = 1f;      // current X scale (1 = fit width)

    // The last grouped data layout (used for hit-testing viewport changes)
    private List<LocalDate> currentGroupedDates;
    private float currentBarWidth;
    private float currentBaseBarSpacing;    // from renderer's constant (we'll set after renderer creation)

    // Layer states and flags
    private LayerStates layerStates;
    private boolean showPaiTimeLine;
    private int targetVisibleDays = 28;
    private float textSizeFactor = 1.0f;

    private SharedPreferences chartPrefs;

    public ChartViewController(Context context, FrameLayout container,
                               ChartDataRepository dataRepository,
                               SettingsRepository settingsRepository,
                               int deviceId) {
        this.context = context;
        this.dataRepository = dataRepository;
        this.settingsRepository = settingsRepository;
        this.deviceId = deviceId;
        chartPrefs = context.getSharedPreferences("chart_prefs", Context.MODE_PRIVATE);
        textSizeFactor = chartPrefs.getFloat("text_size_factor", 1.0f);
        this.currentTrimpMethod = settingsRepository.getChartSettings().getTrimpMethod();
        this.dataProcessor = new ChartDataProcessor();

        chartView = new ChartView(context, this);
        container.addView(chartView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        // Load initial layer states from settings
        SettingsRepository.ChartSettings settings = settingsRepository.getChartSettings();
        layerStates = new LayerStates(
                settings.isLayerTrimp(), settings.isLayerAcwrPol(), settings.isLayer7day(),
                settings.isLayerRhrDaily(), settings.isLayerRhrTrends(),
                settings.isLayerHrvDaily(), settings.isLayerHrvTrends()
        );
        showPaiTimeLine = settings.isShowPaiTimeLine();

        loadAllData();

        // initial view: last 28 days
        if (!allRawDates.isEmpty()) {
            LocalDate last = allRawDates.get(allRawDates.size() - 1);
            visibleStart = last.minusDays(27);
            visibleEnd = last;
            targetVisibleDays = 28;
        }

        // Defer first update until the view has been laid out
        chartView.post(() -> updateChartView(true, true));
    }

    // --- Public API ---

    public void updateDeviceId(int newDeviceId) {
        if (this.deviceId != newDeviceId) {
            this.deviceId = newDeviceId;
            loadAllData();
            if (!allRawDates.isEmpty()) {
                LocalDate last = allRawDates.get(allRawDates.size() - 1);
                visibleStart = last.minusDays(27);
                visibleEnd = last;
            }
            updateChartView(true, true);
        }
    }

    public void updateSettings(int trimpMethod, boolean resetView) {
        this.currentTrimpMethod = trimpMethod;
        SettingsRepository.ChartSettings s = settingsRepository.getChartSettings();
        layerStates = new LayerStates(
                s.isLayerTrimp(), s.isLayerAcwrPol(), s.isLayer7day(),
                s.isLayerRhrDaily(), s.isLayerRhrTrends(),
                s.isLayerHrvDaily(), s.isLayerHrvTrends()
        );
        showPaiTimeLine = s.isShowPaiTimeLine();
        loadAllData();
        if (resetView && !allRawDates.isEmpty()) {
            LocalDate last = allRawDates.get(allRawDates.size() - 1);
            visibleStart = last.minusDays(27);
            visibleEnd = last;
        }
        updateChartView(true, resetView);
    }

    /**
     * Called when the user finishes a pinch gesture.
     * @param targetDays  number of days the user wants to see
     */
    public void onZoomChanged(int targetDays) {
        if (allRawDates == null || allRawDates.isEmpty()) return;

        // Clamp to allowed range: min 7 days, max all data
        int maxDays = (int) java.time.temporal.ChronoUnit.DAYS.between(
                allRawDates.get(0), allRawDates.get(allRawDates.size() - 1)) + 1;
        targetDays = Math.max(7, Math.min(maxDays, targetDays));

        // Keep the right edge (most recent date) fixed, adjust left edge
        LocalDate lastDate = allRawDates.get(allRawDates.size() - 1);
        LocalDate newStart = lastDate.minusDays(targetDays - 1);

        if (visibleStart != null && visibleEnd != null &&
                Math.abs(visibleStart.toEpochDay() - newStart.toEpochDay()) <= 1) {
            return;   // barely changed, skip
        }

        visibleStart = newStart;
        visibleEnd = lastDate;
        targetVisibleDays = targetDays;

        AppLogger.d("ChartDebug", String.format(Locale.US,
                "onZoomChanged: targetDays=%d, newStart=%s, newEnd=%s",
                targetDays, visibleStart, visibleEnd));

        updateChartView(false, true);
    }

    public int getTargetVisibleDays() {
        return targetVisibleDays;
    }

    public void resetToLast28Days() {
        if (allRawDates == null || allRawDates.isEmpty()) return;
        LocalDate last = allRawDates.get(allRawDates.size() - 1);
        visibleStart = last.minusDays(27);
        visibleEnd = last;
        currentScaleX = 1f;
        updateChartView(true, true);
    }

    public void refreshChart() {
        SettingsRepository.ChartSettings s = settingsRepository.getChartSettings();
        layerStates = new LayerStates(
                s.isLayerTrimp(), s.isLayerAcwrPol(), s.isLayer7day(),
                s.isLayerRhrDaily(), s.isLayerRhrTrends(),
                s.isLayerHrvDaily(), s.isLayerHrvTrends()
        );
        showPaiTimeLine = s.isShowPaiTimeLine();
        updateChartView(false, false);   // preserve zoom/pan, just redraw layers
    }

    public void onConfigurationChanged() {
        // Defer until the view is resized
        chartView.post(() -> updateChartView(true, false));
    }

    public int getAllDatesCount() {
        return allRawDates != null ? allRawDates.size() : 0;
    }

    public LocalDate getDateAtIndex(int idx) {
        if (allRawDates != null && idx >= 0 && idx < allRawDates.size())
            return allRawDates.get(idx);
        return null;
    }

    // --- Internal helpers ---

    private void loadAllData() {
        int start = 19000101;
        int end   = 21000101;

        rawTrimpData = dataRepository.getTrimpData(deviceId, currentTrimpMethod, start, end);
        allRawDates = new ArrayList<>();
        for (ChartDataRepository.TrimpDayData d : rawTrimpData) allRawDates.add(d.date);
        Collections.sort(allRawDates);

        rawRhrTrendData = dataRepository.getRhrTrendData(deviceId, start, end);
        rawHrvTrendData = dataRepository.getHrvTrendData(deviceId, start, end);
        rawTrimpEwma = dataRepository.getTrimpEwmaValues(deviceId, currentTrimpMethod, start, end);
        if (currentTrimpMethod == AppConstants.TrimpMethods.PAI) {
            rawRollingScores = dataRepository.getRollingScoreZones(deviceId, currentTrimpMethod, start, end);
        } else {
            rawRollingScores = dataRepository.getRollingScoreEWMA(deviceId, currentTrimpMethod, start, end);
        }
        rawRollingTimes = dataRepository.getRollingTimeSums(deviceId, currentTrimpMethod, start, end);
        rawRollingZoneAchievements = dataRepository.getRollingZoneAchievements(deviceId, currentTrimpMethod, start, end);

        // Polarized data
        Map<LocalDate, double[]> polScores = dataRepository.getPolarizedScores(deviceId, currentTrimpMethod, start, end);
        rawPolarizedScoreData = new ArrayList<>();
        rawRollingPolarizedData = new ArrayList<>();
        if (polScores != null) {
            for (Map.Entry<LocalDate, double[]> e : polScores.entrySet()) {
                rawPolarizedScoreData.add(new ChartCanvasRenderer.PolarizedPoint(e.getKey(), e.getValue()[0]));
                if (e.getValue().length > 1 && e.getValue()[1] > 0)
                    rawRollingPolarizedData.add(new ChartCanvasRenderer.PolarizedPoint(e.getKey(), e.getValue()[1]));
            }
        }

        Map<LocalDate, double[]> dailyAch = dataRepository.getDailyZoneAchievements(deviceId, currentTrimpMethod, start, end);
        rawDailyAchievementLow = new ArrayList<>();
        rawDailyAchievementMod = new ArrayList<>();
        rawDailyAchievementHigh = new ArrayList<>();
        if (dailyAch != null) {
            for (Map.Entry<LocalDate, double[]> e : dailyAch.entrySet()) {
                rawDailyAchievementLow.add(new ChartCanvasRenderer.PolarizedPoint(e.getKey(), e.getValue()[0]));
                rawDailyAchievementMod.add(new ChartCanvasRenderer.PolarizedPoint(e.getKey(), e.getValue()[1]));
                rawDailyAchievementHigh.add(new ChartCanvasRenderer.PolarizedPoint(e.getKey(), e.getValue()[2]));
            }
        }
    }

    private void updateChartView(boolean forceRegroup, boolean resetViewport) {
        AppLogger.d("ChartDebug", String.format(Locale.US,
                "updateChartView: forceRegroup=%b, resetViewport=%b, visibleStart=%s, visibleEnd=%s",
                forceRegroup, resetViewport, visibleStart, visibleEnd));

        if (allRawDates == null || allRawDates.isEmpty()) {
            ChartCanvasRenderer emptyRenderer = new ChartCanvasRenderer(context);
            emptyRenderer.configure(null, null, null, null, null,
                    null, null, null, null, null, null, null, null,
                    0, 0, 0, 0, 0, new double[]{0,100}, 0, new double[]{0,100}, 0,
                    currentTrimpMethod, false, layerStates, 70, 10, 20, 0, textSizeFactor, 1);
            chartView.setRenderer(emptyRenderer, 0, 0, true);
            return;
        }

        int screenWidth = chartView.getWidth();
        if (screenWidth <= 0) {
            screenWidth = context.getResources().getDisplayMetrics().widthPixels;
        }

        // --- Determine visible date range ---
        List<LocalDate> visibleDates;
        if (visibleStart != null && visibleEnd != null && !forceRegroup) {
            visibleDates = getDatesBetween(visibleStart, visibleEnd);
        } else {
            visibleDates = allRawDates;
        }

        LocalDate filterStart = visibleDates.get(0);
        LocalDate filterEnd   = visibleDates.get(visibleDates.size() - 1);

        // --- Filter and fill raw data to match visibleDates ---
        List<ChartDataRepository.TrimpDayData> filteredTrimp =
                fillTrimpDataList(filterTrimpData(rawTrimpData, filterStart, filterEnd), visibleDates);
        List<ChartDataRepository.RollingScoreData> filteredScores =
                fillRollingScoreDataList(filterRollingScoreData(rawRollingScores, filterStart, filterEnd), visibleDates);
        List<ChartDataRepository.RollingTimeData> filteredTimes =
                fillRollingTimeDataList(filterRollingTimeData(rawRollingTimes, filterStart, filterEnd), visibleDates);

        // Maps: filter then fill with nulls for missing dates
        Map<LocalDate, double[]> filteredRhr = fillTrendMap(
                filterTrendData(rawRhrTrendData, filterStart, filterEnd), visibleDates);
        Map<LocalDate, double[]> filteredHrv = fillTrendMap(
                filterTrendData(rawHrvTrendData, filterStart, filterEnd), visibleDates);
        Map<LocalDate, double[]> filteredEwma = fillTrendMap(
                filterTrendData(rawTrimpEwma, filterStart, filterEnd), visibleDates);
        Map<LocalDate, double[]> filteredRollingZoneAch = fillTrendMap(
                filterTrendData(rawRollingZoneAchievements, filterStart, filterEnd), visibleDates);

        // Polarized lists: filter then fill with nulls
        List<ChartCanvasRenderer.PolarizedPoint> filteredPolScore =
                fillPolarizedList(filterPolarizedData(rawPolarizedScoreData, filterStart, filterEnd), visibleDates);
        List<ChartCanvasRenderer.PolarizedPoint> filteredLowAch =
                fillPolarizedList(filterPolarizedData(rawDailyAchievementLow, filterStart, filterEnd), visibleDates);
        List<ChartCanvasRenderer.PolarizedPoint> filteredModAch =
                fillPolarizedList(filterPolarizedData(rawDailyAchievementMod, filterStart, filterEnd), visibleDates);
        List<ChartCanvasRenderer.PolarizedPoint> filteredHighAch =
                fillPolarizedList(filterPolarizedData(rawDailyAchievementHigh, filterStart, filterEnd), visibleDates);
        List<ChartCanvasRenderer.PolarizedPoint> filteredRollPol =
                fillPolarizedList(filterPolarizedData(rawRollingPolarizedData, filterStart, filterEnd), visibleDates);

        // --- Calculate grouping ---
        int maxBars = dataProcessor.calculateMaxBars(context);
        float density = context.getResources().getDisplayMetrics().density;
        int marginLeftPx = (int)(48 * density);
        int marginRightPx = (int)(24 * density);
        int chartAreaWidth = screenWidth - marginLeftPx - marginRightPx;
        int groupSize = dataProcessor.determineGroupSize(visibleDates.size(), maxBars, chartAreaWidth);

        // --- Group the filled data ---
        List<ChartDataRepository.TrimpDayData> groupedTrimp = dataProcessor.groupTrimpData(filteredTrimp, groupSize);
        List<LocalDate> groupedDates = groupDates(visibleDates, groupSize);
        List<ChartDataRepository.RollingScoreData> groupedScores = dataProcessor.groupRollingScoreData(filteredScores, groupSize);
        List<ChartDataRepository.RollingTimeData> groupedTimes = dataProcessor.groupRollingTimeData(filteredTimes, groupSize);
        Map<LocalDate, double[]> groupedRhr = groupTrendData(filteredRhr, groupSize);
        Map<LocalDate, double[]> groupedHrv = groupTrendData(filteredHrv, groupSize);
        Map<LocalDate, double[]> groupedEwma = groupTrendData(filteredEwma, groupSize);
        Map<LocalDate, double[]> groupedRollingZoneAch = groupTrendData(filteredRollingZoneAch, groupSize);
        List<ChartCanvasRenderer.PolarizedPoint> groupedPolScore = groupPolarizedData(filteredPolScore, visibleDates, groupSize);
        List<ChartCanvasRenderer.PolarizedPoint> groupedLowAch   = groupPolarizedData(filteredLowAch,   visibleDates, groupSize);
        List<ChartCanvasRenderer.PolarizedPoint> groupedModAch   = groupPolarizedData(filteredModAch,   visibleDates, groupSize);
        List<ChartCanvasRenderer.PolarizedPoint> groupedHighAch  = groupPolarizedData(filteredHighAch,  visibleDates, groupSize);
        List<ChartCanvasRenderer.PolarizedPoint> groupedRollPol  = groupPolarizedData(filteredRollPol,  visibleDates, groupSize);

        AppLogger.d("ChartDebug", String.format(Locale.US,
                "updateChartView: screenWidth=%d, visibleDays=%d, filteredTrimp=%d, groupSize=%d, groupedBars=%d",
                screenWidth, visibleDates.size(), filteredTrimp.size(), groupSize, groupedDates.size()));

        // --- Compute max values ---
        double maxTrimp = dataRepository.getMaxTrimpScore(groupedTrimp);
        double maxRollingScore = 0;
        if (groupedScores != null) maxRollingScore = dataRepository.getMaxRollingScore(groupedScores);
        double maxRollingHours = 0;
        if (groupedTimes != null) {
            double maxSec = 0;
            for (ChartDataRepository.RollingTimeData rt : groupedTimes) {
                double totalSec = rt.lowSeconds + rt.moderateSeconds + rt.highSeconds;
                if (totalSec > maxSec) maxSec = totalSec;
            }
            maxRollingHours = maxSec / 3600.0;
        }
        double maxEwmaValue = 1.0;
        if (groupedEwma != null) {
            for (double[] vals : groupedEwma.values()) {
                if (vals != null) {
                    if (vals.length > 0 && vals[0] > maxEwmaValue) maxEwmaValue = vals[0];
                    if (vals.length > 1 && vals[1] > maxEwmaValue) maxEwmaValue = vals[1];
                }
            }
        }
        double maxAcwrValue = 2.5;
        if (groupedEwma != null) {
            for (double[] vals : groupedEwma.values()) {
                if (vals != null && vals.length > 2 && vals[2] > maxAcwrValue) maxAcwrValue = vals[2];
            }
        }

        double[] rhrRange = new double[]{0, 100};
        double avgRhr = 0;
        if (groupedRhr != null && !groupedRhr.isEmpty()) {
            double min = Double.MAX_VALUE, max = 0, sum = 0; int cnt = 0;
            for (double[] vals : groupedRhr.values()) {
                if (vals != null && vals.length > 0 && vals[0] > 0) {
                    min = Math.min(min, vals[0]);
                    max = Math.max(max, vals[0]);
                    sum += vals[0]; cnt++;
                }
            }
            if (cnt > 0) {
                if (max - min < 10) { double center = (min+max)/2; min = center-5; max = center+5; }
                rhrRange = new double[]{min, max};
                avgRhr = sum / cnt;
            } else {
                groupedRhr = null;      // no valid data → suppress RHR layer
                rhrRange = null;
            }
        }

        double[] hrvRange = new double[]{0, 100};
        double avgHrv = 0;
        if (groupedHrv != null && !groupedHrv.isEmpty()) {
            double min = Double.MAX_VALUE, max = 0, sum = 0; int cnt = 0;
            for (double[] vals : groupedHrv.values()) {
                if (vals != null && vals.length > 0 && vals[0] > 0) {
                    min = Math.min(min, vals[0]);
                    max = Math.max(max, vals[0]);
                    sum += vals[0]; cnt++;
                }
            }
            if (cnt > 0) {
                if (max - min < 10) { double center = (min+max)/2; min = center-5; max = center+5; }
                hrvRange = new double[]{min, max};
                avgHrv = sum / cnt;
            } else {
                groupedHrv = null;
                hrvRange = null;
            }
        }

        double targetLow = settingsRepository.getPolarizedTargetLow();
        double targetModerate = settingsRepository.getPolarizedTargetModerate();
        double targetHigh = settingsRepository.getPolarizedTargetHigh();

        // --- Configure and set renderer ---
        ChartCanvasRenderer renderer = new ChartCanvasRenderer(context);
        renderer.configure(
                groupedDates,
                groupedTrimp.toArray(new ChartDataRepository.TrimpDayData[0]),
                groupedScores != null ? groupedScores.toArray(new ChartDataRepository.RollingScoreData[0]) : null,
                groupedTimes != null ? groupedTimes.toArray(new ChartDataRepository.RollingTimeData[0]) : null,
                groupedEwma,
                groupedPolScore,
                groupedLowAch,
                groupedModAch,
                groupedHighAch,
                groupedRollPol,
                groupedRhr,
                groupedHrv,
                groupedRollingZoneAch,
                maxTrimp,
                maxRollingScore,
                maxRollingHours,
                maxEwmaValue,
                maxAcwrValue,
                rhrRange, avgRhr,
                hrvRange, avgHrv,
                currentTrimpMethod,
                showPaiTimeLine,
                layerStates,
                targetLow, targetModerate, targetHigh,
                screenWidth,
                textSizeFactor,
                groupSize
        );

        currentGroupedDates = groupedDates;
        currentBarWidth = renderer.getBarWidth();
        currentBaseBarSpacing = renderer.getBaseBarSpacing();

        int logicalWidth = renderer.getLogicalWidth();
        int logicalHeight = renderer.getLogicalHeight();

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) chartView.getLayoutParams();
        if (lp == null) {
            lp = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, logicalHeight);
        } else {
            lp.height = logicalHeight;
        }
        chartView.setLayoutParams(lp);
        chartView.setRenderer(renderer, logicalWidth, logicalHeight, resetViewport);
    }

    // Helper method used by onViewportChanged() – place it somewhere in the class
    private float marginLeft() {
        return 48 * context.getResources().getDisplayMetrics().density;
    }

    // --- Grouping helpers (unchanged) ---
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
                        for (int j = 0; j < arrayLength; j++) sums[j] = 0.0;
                    }
                    for (int j = 0; j < values.length; j++) sums[j] += values[j];
                    validCount++;
                }
            }
            if (sums != null && validCount > 0) {
                double[] avg = new double[arrayLength];
                for (int j = 0; j < arrayLength; j++) avg[j] = sums[j] / validCount;
                grouped.put(groupDate, avg);
            } else {
                grouped.put(groupDate, null);
            }
        }
        return grouped;
    }

    private List<ChartCanvasRenderer.PolarizedPoint> groupPolarizedData(
            List<ChartCanvasRenderer.PolarizedPoint> data, List<LocalDate> allDates, int groupSize) {
        if (data == null || data.isEmpty() || groupSize <= 1) return data;
        List<ChartCanvasRenderer.PolarizedPoint> grouped = new ArrayList<>();
        for (int i = 0; i < data.size(); i += groupSize) {
            int end = Math.min(i + groupSize, data.size());
            List<ChartCanvasRenderer.PolarizedPoint> chunk = data.subList(i, end);
            LocalDate groupDate = allDates.get(i);
            double sum = 0; int validCount = 0;
            for (ChartCanvasRenderer.PolarizedPoint pt : chunk) {
                if (pt != null) { sum += pt.value; validCount++; }
            }
            if (validCount > 0)
                grouped.add(new ChartCanvasRenderer.PolarizedPoint(groupDate, sum / validCount));
            else
                grouped.add(null);
        }
        return grouped;
    }

    private List<LocalDate> groupDates(List<LocalDate> dates, int groupSize) {
        if (dates == null || dates.isEmpty() || groupSize <= 1) return dates;
        List<LocalDate> grouped = new ArrayList<>();
        for (int i = 0; i < dates.size(); i += groupSize) grouped.add(dates.get(i));
        return grouped;
    }

    private List<LocalDate> getDatesBetween(LocalDate start, LocalDate end) {
        List<LocalDate> list = new ArrayList<>();
        LocalDate d = start;
        while (!d.isAfter(end)) {
            list.add(d);
            d = d.plusDays(1);
        }
        return list;
    }

    private List<ChartDataRepository.TrimpDayData> filterTrimpData(List<ChartDataRepository.TrimpDayData> data, LocalDate start, LocalDate end) {
        List<ChartDataRepository.TrimpDayData> filtered = new ArrayList<>();
        for (ChartDataRepository.TrimpDayData d : data) {
            if (!d.date.isBefore(start) && !d.date.isAfter(end)) filtered.add(d);
        }
        return filtered;
    }

    private Map<LocalDate, double[]> filterTrendData(Map<LocalDate, double[]> data, LocalDate start, LocalDate end) {
        Map<LocalDate, double[]> filtered = new LinkedHashMap<>();
        for (Map.Entry<LocalDate, double[]> e : data.entrySet()) {
            LocalDate d = e.getKey();
            if (!d.isBefore(start) && !d.isAfter(end)) filtered.put(d, e.getValue());
        }
        return filtered;
    }

    private List<ChartCanvasRenderer.PolarizedPoint> filterPolarizedData(List<ChartCanvasRenderer.PolarizedPoint> data, LocalDate start, LocalDate end) {
        List<ChartCanvasRenderer.PolarizedPoint> filtered = new ArrayList<>();
        for (ChartCanvasRenderer.PolarizedPoint p : data) {
            if (p != null && !p.date.isBefore(start) && !p.date.isAfter(end)) filtered.add(p);
        }
        return filtered;
    }

    private List<ChartDataRepository.RollingScoreData> filterRollingScoreData(List<ChartDataRepository.RollingScoreData> data, LocalDate start, LocalDate end) {
        List<ChartDataRepository.RollingScoreData> filtered = new ArrayList<>();
        for (ChartDataRepository.RollingScoreData d : data) {
            if (!d.date.isBefore(start) && !d.date.isAfter(end)) filtered.add(d);
        }
        return filtered;
    }

    private List<ChartDataRepository.RollingTimeData> filterRollingTimeData(List<ChartDataRepository.RollingTimeData> data, LocalDate start, LocalDate end) {
        List<ChartDataRepository.RollingTimeData> filtered = new ArrayList<>();
        for (ChartDataRepository.RollingTimeData d : data) {
            if (!d.date.isBefore(start) && !d.date.isAfter(end)) filtered.add(d);
        }
        return filtered;
    }

    /**
     * Moves the visible date window by the given number of days.
     * Positive shift moves forward in time; negative shift moves backward.
     */
    public void shiftVisibleWindow(int dayShift) {
        if (allRawDates == null || allRawDates.isEmpty() || visibleStart == null || visibleEnd == null)
            return;

        LocalDate newStart = visibleStart.plusDays(dayShift);
        LocalDate newEnd   = visibleEnd.plusDays(dayShift);
        LocalDate firstDate = allRawDates.get(0);
        LocalDate lastDate  = allRawDates.get(allRawDates.size() - 1);

        // Clamp to the available data range
        if (newStart.isBefore(firstDate)) {
            long correction = firstDate.toEpochDay() - newStart.toEpochDay();
            newStart = firstDate;
            newEnd = newEnd.plusDays(correction);
        }
        if (newEnd.isAfter(lastDate)) {
            long correction = newEnd.toEpochDay() - lastDate.toEpochDay();
            newEnd = lastDate;
            newStart = newStart.minusDays(correction);
        }

        visibleStart = newStart;
        visibleEnd = newEnd;
        targetVisibleDays = (int) (newEnd.toEpochDay() - newStart.toEpochDay()) + 1;

        AppLogger.d("ChartDebug", String.format(Locale.US,
                "shiftVisibleWindow: shift=%d, newStart=%s, newEnd=%s, targetDays=%d",
                dayShift, newStart, newEnd, targetVisibleDays));

        // Regenerate the chart without resetting the viewport (keep current zoom)
        updateChartView(false, false);
    }

    /**
     * Returns a LinkedHashMap with an entry for every date in the given list.
     * For dates not present in the input map, the value is null.
     */
    private Map<LocalDate, double[]> fillTrendMap(Map<LocalDate, double[]> data, List<LocalDate> dates) {
        Map<LocalDate, double[]> filled = new LinkedHashMap<>();
        for (LocalDate date : dates) {
            filled.put(date, data.get(date));   // null if missing
        }
        return filled;
    }

    private List<ChartCanvasRenderer.PolarizedPoint> fillPolarizedList(
            List<ChartCanvasRenderer.PolarizedPoint> data, List<LocalDate> dates) {
        Map<LocalDate, ChartCanvasRenderer.PolarizedPoint> map = new HashMap<>();
        for (ChartCanvasRenderer.PolarizedPoint p : data) {
            if (p != null) map.put(p.date, p);
        }
        List<ChartCanvasRenderer.PolarizedPoint> filled = new ArrayList<>();
        for (LocalDate date : dates) {
            filled.add(map.get(date));   // null if no data for that date
        }
        return filled;
    }

    private List<ChartDataRepository.TrimpDayData> fillTrimpDataList(
            List<ChartDataRepository.TrimpDayData> data, List<LocalDate> dates) {
        Map<LocalDate, ChartDataRepository.TrimpDayData> map = new HashMap<>();
        for (ChartDataRepository.TrimpDayData d : data) {
            map.put(d.date, d);
        }
        List<ChartDataRepository.TrimpDayData> filled = new ArrayList<>();
        for (LocalDate date : dates) {
            ChartDataRepository.TrimpDayData existing = map.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                filled.add(new ChartDataRepository.TrimpDayData(date, 0, 0, 0, 0, 0, 0, 0));
            }
        }
        return filled;
    }

    private List<ChartDataRepository.RollingScoreData> fillRollingScoreDataList(
            List<ChartDataRepository.RollingScoreData> data, List<LocalDate> dates) {
        Map<LocalDate, ChartDataRepository.RollingScoreData> map = new HashMap<>();
        for (ChartDataRepository.RollingScoreData d : data) {
            map.put(d.date, d);
        }
        List<ChartDataRepository.RollingScoreData> filled = new ArrayList<>();
        for (LocalDate date : dates) {
            ChartDataRepository.RollingScoreData existing = map.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                filled.add(new ChartDataRepository.RollingScoreData(date, 0, 0, 0));
            }
        }
        return filled;
    }

    private List<ChartDataRepository.RollingTimeData> fillRollingTimeDataList(
            List<ChartDataRepository.RollingTimeData> data, List<LocalDate> dates) {
        Map<LocalDate, ChartDataRepository.RollingTimeData> map = new HashMap<>();
        for (ChartDataRepository.RollingTimeData d : data) {
            map.put(d.date, d);
        }
        List<ChartDataRepository.RollingTimeData> filled = new ArrayList<>();
        for (LocalDate date : dates) {
            ChartDataRepository.RollingTimeData existing = map.get(date);
            if (existing != null) {
                filled.add(existing);
            } else {
                filled.add(new ChartDataRepository.RollingTimeData(date, 0, 0, 0));
            }
        }
        return filled;
    }

    public void increaseTextSize() {
        textSizeFactor = Math.min(2.0f, textSizeFactor + 0.1f);
        chartPrefs.edit().putFloat("text_size_factor", textSizeFactor).apply();
        updateChartView(false, false);
    }

    public void decreaseTextSize() {
        textSizeFactor = Math.max(0.5f, textSizeFactor - 0.1f);
        chartPrefs.edit().putFloat("text_size_factor", textSizeFactor).apply();
        updateChartView(false, false);
    }

    public void reloadAndRefresh() {
        loadAllData();
        // Reset viewport to last 28 days after new data arrives
        if (!allRawDates.isEmpty()) {
            LocalDate last = allRawDates.get(allRawDates.size() - 1);
            visibleStart = last.minusDays(27);
            visibleEnd = last;
            targetVisibleDays = 28;
        }
        updateChartView(true, true);
    }
}