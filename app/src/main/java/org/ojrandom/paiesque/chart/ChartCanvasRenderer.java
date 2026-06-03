package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Typeface;
import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ChartCanvasRenderer {

    // -----------------------------------------------------------------------
    //  Colours
    // -----------------------------------------------------------------------
    private final int colorLow;
    private final int colorModerate;
    private final int colorHigh;
    private final int colorText;
    private final int colorGrid;
    private final int colorSeparator;
    private final int rhrHrvColor;
    private final int colorSurface;
    private final int blueColor  = 0xFF0000FF;
    private final int orangeColor = 0xFFFF7800;
    private final int colorLowDark;
    private final int colorModerateDark;
    private final int colorHighDark;

    // -----------------------------------------------------------------------
    //  Paints
    // -----------------------------------------------------------------------
    private final Paint barPaintLow;
    private final Paint barPaintModerate;
    private final Paint barPaintHigh;
    private final Paint linePaintSolid;
    private final Paint linePaintDashed;
    private final Paint linePaintDotted;
    private final Paint linePaintThick;
    private final Paint gridPaint;
    private final Paint textPaint;
    private final Paint axisPaint;
    private final Paint zonePaint;
    private final Paint pointPaint;
    private final Paint squarePaint;

    // -----------------------------------------------------------------------
    //  Layout constants (pixel values, scaled by density)
    // -----------------------------------------------------------------------
    private final float density;
    private final float baseBarSpacing;
    private final float pointSize;
    private final float squareSize;
    private int   fontSize;
    private int   fontSizeSmall;
    private final int   marginLeft;
    private final int   marginRight;
    private final int   marginTop;
    private int   marginBottom;
    private final int   gapSize;

    // -----------------------------------------------------------------------
    //  Computed layout (set in configure())
    // -----------------------------------------------------------------------
    private int   topChartHeight;
    private int   bottomChartHeight;
    private int   chartAreaWidth;
    private int   topChartTop;
    private int   topChartBottom;
    private int   bottomChartTop;
    private int   bottomChartBottom;
    private int   dateLabelsTop;
    private float barWidth;
    private int   labelStep;
    private int   logicalWidth;
    private int   logicalHeight;

    // -----------------------------------------------------------------------
    //  Data (set in configure())
    // -----------------------------------------------------------------------
    private List<LocalDate>                     allDates;
    private ChartDataRepository.TrimpDayData[]  trimpData;
    private ChartDataRepository.RollingScoreData[] rollingScores;
    private ChartDataRepository.RollingTimeData[]  rollingTimes;
    private Map<LocalDate, double[]>            trimpEwmaValues;
    private List<PolarizedPoint>                polarizedScoreData;
    private List<PolarizedPoint>                dailyAchievementLowData;
    private List<PolarizedPoint>                dailyAchievementModData;
    private List<PolarizedPoint>                dailyAchievementHighData;
    private List<PolarizedPoint>                rollingPolarizedData;
    private Map<LocalDate, double[]>            rhrTrendData;
    private Map<LocalDate, double[]>            hrvTrendData;
    private Map<LocalDate, double[]>            rollingZoneAchievements;
    private double maxTrimpScore;
    private double maxRollingScore;
    private double maxRollingHours;
    private double maxEwmaValue;
    private double maxAcwrValue;
    private double[] rhrRange;
    private double   avgRhr;
    private double[] hrvRange;
    private double   avgHrv;
    private int      trimpMethod;
    private boolean  showPaiTimeLine;
    private ChartViewController.LayerStates layerStates;
    private double targetLow, targetModerate, targetHigh;

    private int groupSize = 1;
    private float textSizeFactor = 1f;

    // -----------------------------------------------------------------------
    //  Constructor
    // -----------------------------------------------------------------------
    public ChartCanvasRenderer(Context context) {
        density = context.getResources().getDisplayMetrics().density;

        // Static semantic colours (do not depend on theme)
        colorLow       = ContextCompat.getColor(context, R.color.green);
        colorModerate  = ContextCompat.getColor(context, R.color.average_yellow);
        colorHigh      = ContextCompat.getColor(context, R.color.high_red);
        colorSeparator = ContextCompat.getColor(context, R.color.text_secondary);
        colorLowDark    = darken(colorLow, 0.8f);
        colorModerateDark = darken(colorModerate, 0.8f);
        colorHighDark   = darken(colorHigh, 0.8f);

        // Theme‑aware colours (resolve from current theme)
        TypedArray ta = context.obtainStyledAttributes(new int[]{
                android.R.attr.textColorPrimary,                     // index 0
                android.R.attr.textColorSecondary,                   // index 1
                com.google.android.material.R.attr.colorPrimary,     // index 2
                com.google.android.material.R.attr.colorSurface      // index 3
        });
        colorText   = ta.getColor(0, 0xFF000000);
        colorGrid   = ta.getColor(1, 0xFF888888);
        rhrHrvColor = ta.getColor(2, ContextCompat.getColor(context, R.color.primaryColor));
        colorSurface = ta.getColor(3, ContextCompat.getColor(context, android.R.color.white));
        ta.recycle();

        // Paints (unchanged – now use the correctly resolved colours)
        barPaintLow = new Paint(); barPaintLow.setColor(colorLow);
        barPaintModerate = new Paint(); barPaintModerate.setColor(colorModerate);
        barPaintHigh   = new Paint(); barPaintHigh.setColor(colorHigh);
        linePaintSolid = new Paint(); linePaintSolid.setStyle(Paint.Style.STROKE); linePaintSolid.setStrokeWidth(2f);
        linePaintDashed = new Paint(linePaintSolid); linePaintDashed.setPathEffect(new DashPathEffect(new float[]{5,3}, 0));
        linePaintDotted = new Paint(linePaintSolid); linePaintDotted.setPathEffect(new DashPathEffect(new float[]{2,4}, 0));
        linePaintThick  = new Paint(linePaintSolid); linePaintThick.setStrokeWidth(4f);
        gridPaint  = new Paint(); gridPaint.setColor(colorGrid); gridPaint.setStyle(Paint.Style.STROKE); gridPaint.setStrokeWidth(1f);
        textPaint  = new Paint(); textPaint.setColor(colorText); textPaint.setTextSize(12 * density);
        axisPaint  = new Paint(); axisPaint.setColor(colorText); axisPaint.setStyle(Paint.Style.STROKE); axisPaint.setStrokeWidth(2f);
        zonePaint  = new Paint(); zonePaint.setStyle(Paint.Style.FILL);
        pointPaint = new Paint(); pointPaint.setStyle(Paint.Style.FILL); pointPaint.setColor(rhrHrvColor);
        squarePaint = new Paint(); squarePaint.setStyle(Paint.Style.FILL); squarePaint.setColor(colorText);

        baseBarSpacing = 2 * density;
        pointSize  = 4 * density;
        squareSize = 8 * density;
        fontSize      = (int) (12 * density);
        fontSizeSmall = (int) (10 * density);
        marginLeft    = (int) (48 * density);
        marginRight   = (int) (24 * density);
        marginTop     = (int) (16 * density);
        marginBottom  = (int) (48 * density);
        gapSize       = (int) (24 * density);
    }

    // -----------------------------------------------------------------------
    //  Simple inner class
    // -----------------------------------------------------------------------
    public static class PolarizedPoint {
        public final LocalDate date;
        public final double value;
        public PolarizedPoint(LocalDate date, double value) {
            this.date = date;
            this.value = value;
        }
    }

    // -----------------------------------------------------------------------
    //  Colour helper
    // -----------------------------------------------------------------------
    private int darken(int color, float factor) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[2] *= factor;
        return Color.HSVToColor(hsv);
    }

    // -----------------------------------------------------------------------
    //  Public getters
    // -----------------------------------------------------------------------
    public float getBarWidth()       { return barWidth; }
    public float getBaseBarSpacing() { return baseBarSpacing; }
    public int   getLogicalWidth()   { return logicalWidth; }
    public int   getLogicalHeight()  { return logicalHeight; }

    // -----------------------------------------------------------------------
    //  Configuration (call this before draw())
    // -----------------------------------------------------------------------
    public void configure(
            List<LocalDate> allDates,
            ChartDataRepository.TrimpDayData[] trimpData,
            ChartDataRepository.RollingScoreData[] rollingScores,
            ChartDataRepository.RollingTimeData[] rollingTimes,
            Map<LocalDate, double[]> trimpEwmaValues,
            List<PolarizedPoint> polarizedScoreData,
            List<PolarizedPoint> dailyAchievementLowData,
            List<PolarizedPoint> dailyAchievementModData,
            List<PolarizedPoint> dailyAchievementHighData,
            List<PolarizedPoint> rollingPolarizedData,
            Map<LocalDate, double[]> rhrTrendData,
            Map<LocalDate, double[]> hrvTrendData,
            Map<LocalDate, double[]> rollingZoneAchievements,
            double maxTrimpScore,
            double maxRollingScore,
            double maxRollingHours,
            double maxEwmaValue,
            double maxAcwrValue,
            double[] rhrRange, double avgRhr,
            double[] hrvRange, double avgHrv,
            int trimpMethod,
            boolean showPaiTimeLine,
            ChartViewController.LayerStates layerStates,
            double targetLow, double targetModerate, double targetHigh,
            int screenWidth,
            float textSizeFactor,
            int groupSize) {

        this.allDates               = allDates;
        this.trimpData              = trimpData;
        this.rollingScores          = rollingScores;
        this.rollingTimes           = rollingTimes;
        this.trimpEwmaValues        = trimpEwmaValues;
        this.polarizedScoreData     = polarizedScoreData;
        this.dailyAchievementLowData = dailyAchievementLowData;
        this.dailyAchievementModData = dailyAchievementModData;
        this.dailyAchievementHighData = dailyAchievementHighData;
        this.rollingPolarizedData   = rollingPolarizedData;
        this.rhrTrendData           = rhrTrendData;
        this.hrvTrendData           = hrvTrendData;
        this.rollingZoneAchievements = rollingZoneAchievements;
        this.maxTrimpScore          = maxTrimpScore;
        this.maxRollingScore        = maxRollingScore;
        this.maxRollingHours        = maxRollingHours;
        this.maxEwmaValue           = maxEwmaValue;
        this.maxAcwrValue           = maxAcwrValue;
        this.rhrRange               = rhrRange;
        this.avgRhr                 = avgRhr;
        this.hrvRange               = hrvRange;
        this.avgHrv                 = avgHrv;
        this.trimpMethod            = trimpMethod;
        this.showPaiTimeLine        = showPaiTimeLine;
        this.layerStates            = layerStates;
        this.targetLow              = targetLow;
        this.targetModerate         = targetModerate;
        this.targetHigh             = targetHigh;
        this.groupSize              = groupSize;

        // Apply text size factor
        this.textSizeFactor = textSizeFactor;
        fontSize      = (int) (12 * density * textSizeFactor);
        fontSizeSmall = (int) (10 * density * textSizeFactor);
        textPaint.setTextSize(fontSize);

        // Chart area width and bar sizes
        if (allDates == null) {
            // nothing to configure – draw() will handle the empty message
            return;
        }
        chartAreaWidth = screenWidth - marginLeft - marginRight;
        int numBars = allDates.size();
        barWidth = (float) chartAreaWidth / numBars - baseBarSpacing;
        labelStep = calculateLabelStep(numBars);

        // --- Compute chart heights using the original bottom margin ---
        int originalMarginBottom = (int) (48 * density);
        int totalHeightForCalc = (int) (screenWidth * 1.3);
        int availableHeight = totalHeightForCalc - marginTop - originalMarginBottom - gapSize;
        topChartHeight    = availableHeight / 2;
        bottomChartHeight = availableHeight / 2;

        // --- Add extra space for date labels ---
        int extraBottomSpace = (int) (32 * density * textSizeFactor * 1.4);  // scales with text size
        marginBottom = originalMarginBottom + extraBottomSpace;

        // Positions – charts unchanged, just more bottom margin
        topChartTop    = marginTop;
        topChartBottom = topChartTop + topChartHeight;
        bottomChartTop = topChartBottom + gapSize;
        bottomChartBottom = bottomChartTop + bottomChartHeight;
        dateLabelsTop  = bottomChartBottom;

        // Logical dimensions – taller view, charts same size
        logicalWidth  = screenWidth;
        logicalHeight = marginTop + topChartHeight + gapSize + bottomChartHeight + marginBottom;
    }

    // -----------------------------------------------------------------------
    //  Main draw method
    // -----------------------------------------------------------------------
    public void draw(Canvas canvas, Matrix dynamicMatrix) {
        if (allDates == null || allDates.isEmpty()) {
            drawEmptyMessage(canvas);
            return;
        }

        // --- Static framework (no zoom/pan) ---
        drawAxisLines(canvas);
        drawDateLabelsStatic(canvas);

        // --- Pass 1: TRIMP bars and 7‑day rolling bars (dynamic) ---
        canvas.save();
        canvas.concat(dynamicMatrix);

        if (layerStates.showTrimp && trimpData != null && maxTrimpScore > 0) {
            drawTopChartBars(canvas);
            drawBottomChartBars(canvas);
            if (!layerStates.showRhrDaily) drawTopGrid(canvas);
            drawTrimpTimeLabels(canvas);
        }

        if (layerStates.show7day && rollingScores != null && maxRollingScore > 0) {
            drawRollingScoreLayer(canvas);
            if (trimpMethod == AppConstants.TrimpMethods.PAI) draw100PercentLine(canvas);
            if (rollingTimes != null && rollingTimes.length > 0) {
                drawRollingTimeLayer(canvas);
                drawRollingTimeLabels(canvas);
            }
            if (showPaiTimeLine && trimpMethod == AppConstants.TrimpMethods.PAI && rollingTimes != null) {
                double targetHours = calculatePaiTargetHours();
                if (targetHours > 0) drawPaiTimeLine(canvas, targetHours);
            }
            if (!layerStates.showRhrDaily) drawRollingScoreLabels(canvas);
        }
        canvas.restore();

        // --- Static grid lines (on top of bars, behind ACWR/RHR) ---
        drawFixedGridLines(canvas);

        // --- Pass 2: ACWR / Polarized + RHR / HRV (on top of grid) ---
        canvas.save();
        canvas.concat(dynamicMatrix);

        if (layerStates.showAcwrPol) {
            if (trimpMethod != AppConstants.TrimpMethods.PAI) {
                drawAcwrZones(canvas);
                if (trimpEwmaValues != null && !trimpEwmaValues.isEmpty() && maxTrimpScore > 0) {
                    drawTrimpEwmaLines(canvas);
                }
            }
            if (layerStates.show7day) {
                if (rollingPolarizedData != null && !rollingPolarizedData.isEmpty())
                    drawRollingPolarizedLine(canvas);
                if (rollingTimes != null && rollingTimes.length > 0)
                    drawRollingZoneAchievementLines(canvas);
            } else {
                if (polarizedScoreData != null && !polarizedScoreData.isEmpty())
                    drawPolarizedLines(canvas);
            }
        }

        if (layerStates.showRhrDaily && rhrTrendData != null && !rhrTrendData.isEmpty() && rhrRange != null)
            drawRhrDaily(canvas);
        if (layerStates.showRhrTrends && rhrTrendData != null && !rhrTrendData.isEmpty() && rhrRange != null)
            drawRhrTrends(canvas);
        if (layerStates.showHrvDaily && hrvTrendData != null && !hrvTrendData.isEmpty() && hrvRange != null)
            drawHrvDaily(canvas);
        if (layerStates.showHrvTrends && hrvTrendData != null && !hrvTrendData.isEmpty() && hrvRange != null)
            drawHrvTrends(canvas);

        canvas.restore();

        // --- Grouping indicator (static) ---
        if (groupSize > 1) {
            drawGroupingIndicator(canvas);
        }
    }

    private void drawGroupingIndicator(Canvas canvas) {
        Paint groupPaint = new Paint();
        groupPaint.setColor(colorText);
        groupPaint.setAlpha(160);                     // ~63% opaque
        groupPaint.setTextSize(fontSizeSmall);
        groupPaint.setTextAlign(Paint.Align.CENTER);

        String label = groupSize + "-day groups";
        float x = marginLeft + chartAreaWidth / 2f;
        float y = marginTop / 2f + fontSizeSmall / 3f;

        canvas.drawText(label, x, y, groupPaint);
    }

    // -----------------------------------------------------------------------
    //  Static drawing helpers
    // -----------------------------------------------------------------------
    private void drawAxisLines(Canvas canvas) {
        int thick = Math.max(1, (int)(2));
        axisPaint.setStrokeWidth(thick);
        canvas.drawLine(marginLeft - 1, topChartTop, marginLeft - 1, topChartBottom, axisPaint);
        canvas.drawLine(marginLeft + chartAreaWidth, topChartTop, marginLeft + chartAreaWidth, topChartBottom, axisPaint);
        canvas.drawLine(marginLeft - 1, bottomChartTop, marginLeft - 1, bottomChartBottom, axisPaint);
        canvas.drawLine(marginLeft + chartAreaWidth, bottomChartTop, marginLeft + chartAreaWidth, bottomChartBottom, axisPaint);
        canvas.drawLine(marginLeft - 1, dateLabelsTop, marginLeft + chartAreaWidth, dateLabelsTop, axisPaint);
    }

    private void drawFixedGridLines(Canvas canvas) {
        gridPaint.setPathEffect(new DashPathEffect(new float[]{5,3}, 0));
        for (int i = 1; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            canvas.drawLine(marginLeft, y, marginLeft + chartAreaWidth, y, gridPaint);
        }
        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f);
            canvas.drawLine(marginLeft, y, marginLeft + chartAreaWidth, y, gridPaint);
        }
        gridPaint.setPathEffect(null);
    }

    private void drawDateLabelsStatic(Canvas canvas) {
        if (allDates.isEmpty()) return;
        float xStart = marginLeft + baseBarSpacing/2 + barWidth/2;
        int y = dateLabelsTop + 30;
        for (int i = 0; i < allDates.size(); i += labelStep) {
            float x = xStart + i * (barWidth + baseBarSpacing);
            String dateStr = allDates.get(i).format(java.time.format.DateTimeFormatter.ofPattern("E dd.MM.yy"));
            canvas.save();
            canvas.rotate(90, x, y);
            canvas.drawText(dateStr, x, y, textPaint);
            canvas.restore();
        }
    }

    // -----------------------------------------------------------------------
    //  Dynamic drawing – top chart
    // -----------------------------------------------------------------------
    private void drawTopGrid(Canvas canvas) {
        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int)(maxTrimpScore * i / 4);
            drawLeftAxisLabel(canvas, String.valueOf(value), y + fontSize / 3f);
        }
    }

    private void drawTopChartBars(Canvas canvas) {
        float x = marginLeft + baseBarSpacing / 2;
        int yBottom = topChartBottom;
        for (int i = 0; i < allDates.size(); i++) {
            ChartDataRepository.TrimpDayData day = trimpData[i];
            if (day != null) {
                float barH = (float)(topChartHeight * day.totalTrimp / maxTrimpScore);
                float top = yBottom - barH;
                float totalScore = (float)(day.scoreLow + day.scoreModerate + day.scoreHigh);
                if (totalScore > 0) {
                    float lowH = barH * (float)day.scoreLow / totalScore;
                    float modH = barH * (float)day.scoreModerate / totalScore;
                    float highH = barH * (float)day.scoreHigh / totalScore;
                    canvas.drawRect(x, top, x + barWidth, top + highH, barPaintHigh);
                    canvas.drawRect(x, top + highH, x + barWidth, top + highH + modH, barPaintModerate);
                    canvas.drawRect(x, top + highH + modH, x + barWidth, yBottom, barPaintLow);
                }
            }
            x += barWidth + baseBarSpacing;
        }
    }

    private void drawAcwrZones(Canvas canvas) {
        float y0_8 = topChartTop + topChartHeight * (1 - 0.8f / 2.5f);
        float y1_3 = topChartTop + topChartHeight * (1 - 1.3f / 2.5f);
        zonePaint.setColor(Color.argb(76, 0, 0, 255));
        canvas.drawRect(marginLeft, y1_3, marginLeft + chartAreaWidth, y0_8, zonePaint);
        linePaintSolid.setColor(Color.BLUE);
        canvas.drawLine(marginLeft, y0_8, marginLeft + chartAreaWidth, y0_8, linePaintSolid);
        canvas.drawLine(marginLeft, y1_3, marginLeft + chartAreaWidth, y1_3, linePaintSolid);
        textPaint.setTextSize(fontSizeSmall);
        float textX = marginLeft + chartAreaWidth / 2f;
        canvas.drawText("high / injury risk", textX, topChartTop + (y0_8 - topChartTop)/2 + fontSizeSmall/3f, textPaint);
        canvas.drawText("sweet spot", textX, (y0_8 + y1_3)/2 + fontSizeSmall/3f, textPaint);
        canvas.drawText("low / under-training", textX, topChartBottom - (topChartBottom - y1_3)/2 + fontSizeSmall/3f, textPaint);
    }

    private void drawTrimpEwmaLines(Canvas canvas) {
        // 30d EWMA (solid) – use theme text color
        drawTrendLine(canvas, trimpEwmaValues, 1, topChartTop, topChartHeight,
                colorText, 3, null, 0, maxEwmaValue);
        // 7d EWMA (dashed) – use theme text color
        drawTrendLine(canvas, trimpEwmaValues, 0, topChartTop, topChartHeight,
                colorText, 3, new DashPathEffect(new float[]{8,6}, 0), 0, maxEwmaValue);
        drawAcwrLine(canvas);   // ACWR remains blue
    }

    private void drawAcwrLine(Canvas canvas) {
        float yScale = topChartHeight / 2.5f;
        linePaintSolid.setColor(Color.BLUE);
        linePaintSolid.setStrokeWidth(4f);
        Float prevX = null, prevY = null;
        float xStart = marginLeft + baseBarSpacing/2 + barWidth/2;
        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = trimpEwmaValues.get(allDates.get(i));
            if (vals != null && vals.length > 2 && vals[2] > 0) {
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = topChartBottom - (float)(vals[2] * yScale);
                y = clamp(y, topChartTop, topChartBottom);
                if (prevX != null) canvas.drawLine(prevX, prevY, x, y, linePaintSolid);
                prevX = x; prevY = y;
            } else { prevX = null; }
        }
        pointPaint.setColor(Color.BLUE);
        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = trimpEwmaValues.get(allDates.get(i));
            if (vals != null && vals.length > 2 && vals[2] > 0) {
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = topChartBottom - (float)(vals[2] * yScale);
                canvas.drawCircle(x, clamp(y, topChartTop, topChartBottom), pointSize, pointPaint);
            }
        }
    }

    private void drawTrendLine(Canvas canvas, Map<LocalDate, double[]> dataMap, int idx,
                               int yOffset, int chartHeight, int color, int strokeWidth,
                               DashPathEffect dash, double minValue, double maxValue) {
        Paint p = new Paint();
        p.setColor(color);
        p.setStrokeWidth(strokeWidth);
        p.setStyle(Paint.Style.STROKE);
        if (dash != null) p.setPathEffect(dash);

        float xStart = marginLeft + baseBarSpacing/2 + barWidth/2;
        Float prevX = null, prevY = null;
        double range = maxValue - minValue;
        if (range <= 0) return;

        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = dataMap.get(allDates.get(i));
            if (vals != null && vals.length > idx && vals[idx] > 0) {
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = yOffset + chartHeight - (float)(chartHeight * (vals[idx] - minValue) / range);
                y = clamp(y, yOffset, yOffset + chartHeight);
                if (prevX != null) canvas.drawLine(prevX, prevY, x, y, p);
                prevX = x; prevY = y;
            } else {
                prevX = null;
            }
        }
    }

    // -----------------------------------------------------------------------
    //  Dynamic drawing – bottom chart
    // -----------------------------------------------------------------------
    private void drawBottomChartBars(Canvas canvas) {
        double maxMinutes = 0;
        for (ChartDataRepository.TrimpDayData d : trimpData) {
            double mins = (d.timeLowSeconds + d.timeModerateSeconds + d.timeHighSeconds) / 60.0;
            if (mins > maxMinutes) maxMinutes = mins;
        }
        if (maxMinutes <= 0) return;
        float x = marginLeft + baseBarSpacing / 2;
        int yBottom = bottomChartBottom;
        for (int i = 0; i < allDates.size(); i++) {
            ChartDataRepository.TrimpDayData day = trimpData[i];
            if (day != null) {
                double lowMin = day.timeLowSeconds / 60.0;
                double modMin = day.timeModerateSeconds / 60.0;
                double highMin = day.timeHighSeconds / 60.0;
                float lowH = (float)(bottomChartHeight * lowMin / maxMinutes);
                float modH = (float)(bottomChartHeight * modMin / maxMinutes);
                float highH = (float)(bottomChartHeight * highMin / maxMinutes);
                canvas.drawRect(x, yBottom - lowH, x + barWidth, yBottom, barPaintLow);
                canvas.drawRect(x, yBottom - lowH - modH, x + barWidth, yBottom - lowH, barPaintModerate);
                canvas.drawRect(x, yBottom - lowH - modH - highH, x + barWidth, yBottom - lowH - modH, barPaintHigh);
            }
            x += barWidth + baseBarSpacing;
        }
    }

    private void drawRollingScoreLayer(Canvas canvas) {
        float x = marginLeft + baseBarSpacing / 2;
        int yBottom = topChartBottom;
        for (int i = 0; i < allDates.size(); i++) {
            ChartDataRepository.RollingScoreData day = rollingScores[i];
            if (day != null) {
                float lowH = (float)(topChartHeight * day.low / maxRollingScore);
                float modH = (float)(topChartHeight * day.moderate / maxRollingScore);
                float highH = (float)(topChartHeight * day.high / maxRollingScore);
                canvas.drawRect(x, yBottom - lowH, x + barWidth, yBottom, barPaintLow);
                canvas.drawRect(x, yBottom - lowH - modH, x + barWidth, yBottom - lowH, barPaintModerate);
                canvas.drawRect(x, yBottom - lowH - modH - highH, x + barWidth, yBottom - lowH - modH, barPaintHigh);
            }
            x += barWidth + baseBarSpacing;
        }
    }

    private void drawRollingTimeLayer(Canvas canvas) {
        float x = marginLeft + baseBarSpacing / 2;
        int yBottom = bottomChartBottom;
        for (int i = 0; i < allDates.size(); i++) {
            ChartDataRepository.RollingTimeData day = rollingTimes[i];
            if (day != null) {
                double lowHr = day.lowSeconds / 3600.0;
                double modHr = day.moderateSeconds / 3600.0;
                double highHr = day.highSeconds / 3600.0;
                float lowH = (float)(bottomChartHeight * lowHr / maxRollingHours);
                float modH = (float)(bottomChartHeight * modHr / maxRollingHours);
                float highH = (float)(bottomChartHeight * highHr / maxRollingHours);
                canvas.drawRect(x, yBottom - lowH, x + barWidth, yBottom, barPaintLow);
                canvas.drawRect(x, yBottom - lowH - modH, x + barWidth, yBottom - lowH, barPaintModerate);
                canvas.drawRect(x, yBottom - lowH - modH - highH, x + barWidth, yBottom - lowH - modH, barPaintHigh);
            }
            x += barWidth + baseBarSpacing;
        }
    }

    private void draw100PercentLine(Canvas canvas) {
        if (100 > maxRollingScore) return;
        float y = topChartTop + topChartHeight * (1 - 100f / (float)maxRollingScore);
        linePaintThick.setColor(Color.RED);
        canvas.drawLine(marginLeft, y, marginLeft + chartAreaWidth, y, linePaintThick);
    }

    private void drawPaiTimeLine(Canvas canvas, double targetHours) {
        if (targetHours > maxRollingHours) return;
        float y = bottomChartTop + bottomChartHeight * (1 - (float)(targetHours / maxRollingHours));
        linePaintThick.setColor(Color.RED);
        linePaintThick.setPathEffect(new DashPathEffect(new float[]{8,6}, 0));
        canvas.drawLine(marginLeft, y, marginLeft + chartAreaWidth, y, linePaintThick);
        linePaintThick.setPathEffect(null);
    }

    private void drawRollingPolarizedLine(Canvas canvas) {
        if (rollingPolarizedData == null || rollingPolarizedData.size() < 2) return;

        Paint scorePaint = new Paint();
        scorePaint.setColor(Color.BLUE);
        scorePaint.setStrokeWidth(2f);               // same thickness as TRIMP mode
        scorePaint.setStyle(Paint.Style.STROKE);

        // Reuse the same drawing method as TRIMP polarized lines, no horizontal offset
        drawPolarizedMetricLine(canvas, rollingPolarizedData, scorePaint, null, true, 0f);
    }

    private void drawPolarizedLines(Canvas canvas) {
        // Blue score line (solid, points)
        Paint scorePaint = new Paint();
        scorePaint.setColor(Color.BLUE);
        scorePaint.setStrokeWidth(3f);
        scorePaint.setStyle(Paint.Style.STROKE);
        drawPolarizedMetricLine(canvas, polarizedScoreData, scorePaint, null, true, 0f);

        // Green low achievement line (dashed, points with offset left)
        Paint lowPaint = new Paint();
        lowPaint.setColor(colorLow);
        lowPaint.setStrokeWidth(2f);
        lowPaint.setStyle(Paint.Style.STROKE);
        lowPaint.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0));
        drawPolarizedMetricLine(canvas, dailyAchievementLowData, lowPaint, null, true, -pointSize);

        // Yellow moderate achievement line (dashed, points centred)
        Paint modPaint = new Paint();
        modPaint.setColor(colorModerate);
        modPaint.setStrokeWidth(2f);
        modPaint.setStyle(Paint.Style.STROKE);
        modPaint.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0));
        drawPolarizedMetricLine(canvas, dailyAchievementModData, modPaint, null, true, 0f);

        // Red high achievement line (dashed, points with offset right)
        Paint highPaint = new Paint();
        highPaint.setColor(colorHigh);
        highPaint.setStrokeWidth(2f);
        highPaint.setStyle(Paint.Style.STROKE);
        highPaint.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0));
        drawPolarizedMetricLine(canvas, dailyAchievementHighData, highPaint, null, true, pointSize);
    }

    /**
     * Draws a single polarized metric line in the bottom chart.
     * @param offsetX  horizontal offset for the points (to avoid overlap)
     */
    private void drawPolarizedMetricLine(Canvas canvas,
                                         List<PolarizedPoint> data,
                                         Paint linePaint,
                                         DashPathEffect dash,
                                         boolean drawPoints,
                                         float offsetX) {
        if (data == null || data.size() < 2) return;

        linePaint.setPathEffect(dash);

        float xStart = marginLeft + baseBarSpacing / 2 + barWidth / 2;
        Float prevX = null, prevY = null;

        for (int i = 0; i < allDates.size(); i++) {
            PolarizedPoint pt = i < data.size() ? data.get(i) : null;
            if (pt != null) {
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = bottomChartTop + bottomChartHeight -
                        (float) (bottomChartHeight * pt.value / 100.0);
                y = clamp(y, bottomChartTop, bottomChartBottom);

                if (prevX != null) canvas.drawLine(prevX, prevY, x, y, linePaint);

                prevX = x;
                prevY = y;
            } else {
                prevX = null;
            }
        }

        // Draw points (with background‑colored stroke for visibility)
        if (drawPoints) {
            Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            pointPaint.setColor(linePaint.getColor());
            pointPaint.setStyle(Paint.Style.FILL);

            Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            strokePaint.setColor(colorSurface);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeWidth(2.5f);

            for (int i = 0; i < allDates.size(); i++) {
                PolarizedPoint pt = i < data.size() ? data.get(i) : null;
                if (pt != null) {
                    float x = xStart + i * (barWidth + baseBarSpacing) + offsetX;
                    float y = bottomChartTop + bottomChartHeight -
                            (float) (bottomChartHeight * pt.value / 100.0);
                    y = clamp(y, bottomChartTop, bottomChartBottom);
                    canvas.drawCircle(x, y, pointSize, pointPaint);
                    canvas.drawCircle(x, y, pointSize, strokePaint);
                }
            }
        }
    }

    private void drawPointLine(Canvas canvas, List<PolarizedPoint> data,
                               int yOffset, int chartHeight, double maxVal,
                               Paint paint, DashPathEffect dash, boolean drawPoints) {
        if (data == null || data.size() < 2) return;
        paint.setPathEffect(dash);
        float xStart = marginLeft + baseBarSpacing/2 + barWidth/2;
        Float prevX = null, prevY = null;
        for (int i = 0; i < allDates.size(); i++) {
            PolarizedPoint pt = i < data.size() ? data.get(i) : null;
            if (pt != null) {
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = yOffset + chartHeight - (float)(chartHeight * pt.value / maxVal);
                y = clamp(y, yOffset, yOffset + chartHeight);
                if (prevX != null) canvas.drawLine(prevX, prevY, x, y, paint);
                prevX = x; prevY = y;
                if (drawPoints) {
                    Paint pointP = new Paint(); pointP.setColor(paint.getColor()); pointP.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(x, y, pointSize, pointP);
                }
            } else { prevX = null; }
        }
    }

    private void drawRollingZoneAchievementLines(Canvas canvas) {
        if (rollingZoneAchievements == null) return;

        // Build lists for each zone from the map, in the same order as allDates
        List<PolarizedPoint> lowList  = new ArrayList<>(allDates.size());
        List<PolarizedPoint> modList  = new ArrayList<>(allDates.size());
        List<PolarizedPoint> highList = new ArrayList<>(allDates.size());

        for (LocalDate date : allDates) {
            double[] ach = rollingZoneAchievements.get(date);
            if (ach != null && ach.length >= 3) {
                lowList.add(new PolarizedPoint(date, ach[0]));
                modList.add(new PolarizedPoint(date, ach[1]));
                highList.add(new PolarizedPoint(date, ach[2]));
            } else {
                lowList.add(null);
                modList.add(null);
                highList.add(null);
            }
        }

        // Use the same drawing method as TRIMP mode, with the same offsets and styles
        Paint lowPaint = new Paint();
        lowPaint.setColor(colorLow);
        lowPaint.setStrokeWidth(2f);
        lowPaint.setStyle(Paint.Style.STROKE);
        lowPaint.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0));
        drawPolarizedMetricLine(canvas, lowList, lowPaint, null, true, -pointSize);

        Paint modPaint = new Paint();
        modPaint.setColor(colorModerate);
        modPaint.setStrokeWidth(2f);
        modPaint.setStyle(Paint.Style.STROKE);
        modPaint.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0));
        drawPolarizedMetricLine(canvas, modList, modPaint, null, true, 0f);

        Paint highPaint = new Paint();
        highPaint.setColor(colorHigh);
        highPaint.setStrokeWidth(2f);
        highPaint.setStyle(Paint.Style.STROKE);
        highPaint.setPathEffect(new DashPathEffect(new float[]{5, 3}, 0));
        drawPolarizedMetricLine(canvas, highList, highPaint, null, true, pointSize);
    }

    private void drawZoneAchievement(Canvas canvas, int zoneIdx, Paint paint) {
        float xStart = marginLeft + baseBarSpacing/2 + barWidth/2;
        Float prevX = null, prevY = null;
        for (int i = 0; i < allDates.size(); i++) {
            double[] ach = rollingZoneAchievements.get(allDates.get(i));
            if (ach != null && ach.length > zoneIdx) {
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = bottomChartBottom - (float)(bottomChartHeight * ach[zoneIdx] / 100.0);
                y = clamp(y, bottomChartTop, bottomChartBottom);
                if (prevX != null) canvas.drawLine(prevX, prevY, x, y, paint);
                prevX = x; prevY = y;
            } else { prevX = null; }
        }
        // points
        for (int i = 0; i < allDates.size(); i++) {
            double[] ach = rollingZoneAchievements.get(allDates.get(i));
            if (ach != null && ach.length > zoneIdx) {
                float baseX = xStart + i * (barWidth + baseBarSpacing);
                float offset = (zoneIdx == 0) ? -pointSize : (zoneIdx == 2) ? pointSize : 0;
                float x = baseX + offset;
                float y = bottomChartBottom - (float)(bottomChartHeight * ach[zoneIdx] / 100.0);
                y = clamp(y, bottomChartTop, bottomChartBottom);
                canvas.drawCircle(x, y, pointSize, paint);
            }
        }
    }

    // -----------------------------------------------------------------------
    //  RHR / HRV drawing (top chart)
    // -----------------------------------------------------------------------
    private void drawRhrDaily(Canvas canvas) {
        if (rhrTrendData == null || rhrTrendData.isEmpty() || rhrRange == null) return;

        float x = marginLeft + baseBarSpacing / 2 + barWidth / 2;
        int yBottom = topChartBottom;
        double min = rhrRange[0], max = rhrRange[1], range = max - min;
        if (range <= 0) return;

        // Y‑axis labels (numeric)
        float yHighest = 0, ySecondHighest = 0;
        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int val = (int) (min + range * i / 4);
            drawLeftAxisLabel(canvas, String.valueOf(val), y + fontSize / 3f);
            if (i == 4) yHighest = y;           // highest tick (value = max)
            if (i == 3) ySecondHighest = y;     // second highest
        }

        // Unit label "bpm" between the two highest ticks
        if (yHighest > 0 && ySecondHighest > 0) {
            float yBetween = (yHighest + ySecondHighest) / 2f;
            drawLeftAxisLabel(canvas, "bpm", yBetween + fontSize / 3f);
        }

        // Dedicated paint for RHR line – same colour as points
        Paint rhrLinePaint = new Paint();
        rhrLinePaint.setColor(rhrHrvColor);
        rhrLinePaint.setStyle(Paint.Style.STROKE);
        rhrLinePaint.setStrokeWidth(2f);

        Float prevX = null, prevY = null;
        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = rhrTrendData.get(allDates.get(i));
            if (vals != null && vals.length > 0 && vals[0] > 0) {
                float cx = x + i * (barWidth + baseBarSpacing);
                float cy = yBottom - (float) (topChartHeight * (vals[0] - min) / range);
                cy = clamp(cy, topChartTop, yBottom);
                if (prevX != null) canvas.drawLine(prevX, prevY, cx, cy, rhrLinePaint);
                prevX = cx;
                prevY = cy;
            } else {
                prevX = null;   // break the line at gaps
            }
        }

        // Points (circles) – same colour as line
        Paint rhrPointPaint = new Paint();
        rhrPointPaint.setColor(rhrHrvColor);
        rhrPointPaint.setStyle(Paint.Style.FILL);
        rhrPointPaint.setAntiAlias(true);

        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = rhrTrendData.get(allDates.get(i));
            if (vals != null && vals.length > 0 && vals[0] > 0) {
                float cx = x + i * (barWidth + baseBarSpacing);
                float cy = yBottom - (float) (topChartHeight * (vals[0] - min) / range);
                cy = clamp(cy, topChartTop, yBottom);
                canvas.drawCircle(cx, cy, pointSize, rhrPointPaint);
            }
        }
    }

    private void drawRhrTrends(Canvas canvas) {
        if (rhrRange == null || rhrRange[1] <= rhrRange[0]) return;
        drawTrendLine(canvas, rhrTrendData, 1, topChartTop, topChartHeight,
                orangeColor, 5, new DashPathEffect(new float[]{8,6}, 0),
                rhrRange[0], rhrRange[1]);
        drawTrendLine(canvas, rhrTrendData, 2, topChartTop, topChartHeight,
                orangeColor, 5, null,
                rhrRange[0], rhrRange[1]);
        drawThresholdLine(canvas, rhrTrendData, 2, topChartTop, topChartHeight,
                Color.RED, 6.0, new DashPathEffect(new float[]{2,4}, 0),
                rhrRange[0], rhrRange[1]);
    }

    private void drawHrvDaily(Canvas canvas) {
        if (hrvTrendData == null || hrvTrendData.isEmpty() || hrvRange == null) return;

        float x = marginLeft + baseBarSpacing / 2 + barWidth / 2;
        int yBottom = topChartBottom;
        double min = hrvRange[0], max = hrvRange[1], range = max - min;
        if (range <= 0) return;

        // Right‑axis labels
        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int val = (int) (min + range * i / 4);
            canvas.drawText(String.valueOf(val), marginLeft + chartAreaWidth + 8, y + fontSize / 3f, textPaint);
        }

        // Dedicated paint for HRV line – same colour as squares
        Paint hrvLinePaint = new Paint();
        hrvLinePaint.setColor(colorText);
        hrvLinePaint.setStyle(Paint.Style.STROKE);
        hrvLinePaint.setStrokeWidth(2f);

        Float prevX = null, prevY = null;
        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = hrvTrendData.get(allDates.get(i));
            if (vals != null && vals.length > 0 && vals[0] > 0) {
                float cx = x + i * (barWidth + baseBarSpacing);
                float cy = yBottom - (float) (topChartHeight * (vals[0] - min) / range);
                cy = clamp(cy, topChartTop, yBottom);
                if (prevX != null) canvas.drawLine(prevX, prevY, cx, cy, hrvLinePaint);
                prevX = cx;
                prevY = cy;
            } else {
                prevX = null;
            }
        }

        // Points (squares) – same colour as line
        Paint hrvPointPaint = new Paint();
        hrvPointPaint.setColor(colorText);
        hrvPointPaint.setStyle(Paint.Style.FILL);
        float sqHalf = squareSize / 2;

        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = hrvTrendData.get(allDates.get(i));
            if (vals != null && vals.length > 0 && vals[0] > 0) {
                float cx = x + i * (barWidth + baseBarSpacing);
                float cy = yBottom - (float) (topChartHeight * (vals[0] - min) / range);
                cy = clamp(cy, topChartTop, yBottom);
                canvas.drawRect(cx - sqHalf, cy - sqHalf, cx + sqHalf, cy + sqHalf, hrvPointPaint);
            }
        }
    }

    private void drawHrvTrends(Canvas canvas) {
        if (hrvRange == null || hrvRange[1] <= hrvRange[0]) return;
        drawTrendLine(canvas, hrvTrendData, 1, topChartTop, topChartHeight,
                orangeColor, 5, new DashPathEffect(new float[]{8,6}, 0),
                hrvRange[0], hrvRange[1]);
        drawTrendLine(canvas, hrvTrendData, 2, topChartTop, topChartHeight,
                orangeColor, 5, null,
                hrvRange[0], hrvRange[1]);
        drawThresholdLine(canvas, hrvTrendData, 2, topChartTop, topChartHeight,
                Color.RED, 0.9, new DashPathEffect(new float[]{2,4}, 0),
                hrvRange[0], hrvRange[1]);
    }

    private void drawThresholdLine(Canvas canvas, Map<LocalDate, double[]> dataMap, int idx,
                                   int yOffset, int chartHeight, int color, double transform,
                                   DashPathEffect dash, double minValue, double maxValue) {
        Paint p = new Paint();
        p.setColor(color);
        p.setStrokeWidth(3f);
        p.setStyle(Paint.Style.STROKE);
        p.setPathEffect(dash);

        float xStart = marginLeft + baseBarSpacing/2 + barWidth/2;
        Float prevX = null, prevY = null;
        double range = maxValue - minValue;
        if (range <= 0) return;

        for (int i = 0; i < allDates.size(); i++) {
            double[] vals = dataMap.get(allDates.get(i));
            if (vals != null && vals.length > idx && vals[idx] > 0) {
                double val = vals[idx];
                if (transform > 1.0) {
                    val = val + (transform - 1.0);        // RHR: add 5 bpm
                } else if (transform < 1.0 && transform > 0) {
                    val = val * transform;                // HRV: multiply by 0.9 (‑10%)
                }
                float x = xStart + i * (barWidth + baseBarSpacing);
                float y = yOffset + chartHeight - (float)(chartHeight * (val - minValue) / range);
                y = clamp(y, yOffset, yOffset + chartHeight);
                if (prevX != null) canvas.drawLine(prevX, prevY, x, y, p);
                prevX = x; prevY = y;
            } else {
                prevX = null;
            }
        }
    }

    // -----------------------------------------------------------------------
    //  Labels
    // -----------------------------------------------------------------------
    private void drawTrimpTimeLabels(Canvas canvas) {
        double maxMinutes = 0;
        for (ChartDataRepository.TrimpDayData d : trimpData) {
            double mins = (d.timeLowSeconds + d.timeModerateSeconds + d.timeHighSeconds) / 60.0;
            if (mins > maxMinutes) maxMinutes = mins;
        }
        if (maxMinutes <= 0) return;
        float yOff = 15;
        float[] yPos = new float[5];
        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f) + yOff;
            int mins = (int)(maxMinutes * i / 4);
            drawLeftAxisLabel(canvas, String.valueOf(mins), y + fontSize / 3f);
            yPos[i] = y;
        }
        float yBetween = (yPos[4] + yPos[3]) / 2;
        drawLeftAxisLabel(canvas, "min", yBetween + fontSize / 3f);
    }

    private void drawRollingTimeLabels(Canvas canvas) {
        if (maxRollingHours <= 0) return;
        float yOff = 15;
        float[] yPos = new float[5];
        for (int i = 1; i <= 4; i++) {
            float y = bottomChartTop + (bottomChartHeight * (4 - i) / 4f) + yOff;
            int hours = (int)(maxRollingHours * i / 4);
            drawLeftAxisLabel(canvas, String.valueOf(hours), y + fontSize / 3f);
            yPos[i] = y;
        }
        float yBetween = (yPos[4] + yPos[3]) / 2;
        drawLeftAxisLabel(canvas, "h", yBetween + fontSize / 3f);
    }

    private void drawRollingScoreLabels(Canvas canvas) {
        for (int i = 0; i <= 4; i++) {
            float y = topChartTop + (topChartHeight * (4 - i) / 4f);
            int value = (int)(maxRollingScore * i / 4);
            drawLeftAxisLabel(canvas, String.valueOf(value), y + fontSize / 3f);
        }
    }

    // -----------------------------------------------------------------------
    //  Utilities
    // -----------------------------------------------------------------------
    private int calculateLabelStep(int numBars) {
        int minSpacing = 70;
        int maxLabels = chartAreaWidth / minSpacing;
        return Math.max(1, numBars / maxLabels);
    }

    private double calculatePaiTargetHours() {
        double totalPai = 0, totalHours = 0;
        int count = 0;
        for (int i = 0; i < allDates.size(); i++) {
            ChartDataRepository.RollingScoreData s = rollingScores[i];
            ChartDataRepository.RollingTimeData t = rollingTimes[i];
            if (s != null && t != null && s.total > 0 && t.totalHours > 0) {
                totalPai += s.total;
                totalHours += t.totalHours;
                count++;
            }
        }
        if (count == 0 || totalHours == 0) return 0;
        return 100.0 / (totalPai / totalHours);
    }

    private float clamp(float val, float min, float max) {
        return Math.max(min, Math.min(max, val));
    }

    private void drawEmptyMessage(Canvas canvas) {
        canvas.drawText("No data available", canvas.getWidth()/2f, canvas.getHeight()/2f, textPaint);
    }

    private void drawLeftAxisLabel(Canvas canvas, String text, float y) {
        textPaint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(text, marginLeft - 12, y, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);   // reset to default
    }
}