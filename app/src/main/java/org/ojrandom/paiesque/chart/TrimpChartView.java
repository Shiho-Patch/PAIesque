package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.calculation.trimp.LactateCalculator;

import java.text.DecimalFormat;

/**
 * Custom View for rendering TRIMP curves
 * Reusable across all settings activities
 * <p>
 * Features:
 * - Dual Y-axes (load left, lactate right)
 * - Training zones as colored backgrounds
 * - Load curve (method-specific)
 * - Lactate curve (fitness-dependent)
 * - LT marker (vertical line)
 * - Test HR marker (vertical line)
 */
public class TrimpChartView extends View {

    private static final int NUM_HR_POINTS = 200; // Resolution of curves
    private static final int NUM_Y_TICKS = 5;
    private static final float AXIS_LABEL_SIZE = 30f;
    private static final float TITLE_SIZE = 35f;
    private static final float MARKER_LINE_WIDTH = 3f;
    private static final float LT_MARKER_WIDTH = 5f;
    private static final float CURVE_LINE_WIDTH = 4f;
    private static final float DASH_WIDTH = 10f;

    // Chart configuration
    private ChartConfig config;

    // Calculated values
    private float[] hrValues;
    private float[] loadValues;
    private float[] lactateValues;
    private float maxLoad;
    private float maxLactate;
    private float minLactate;

    // Chart area
    private RectF chartArea;
    private float leftAxisWidth = 120f;
    private float rightAxisWidth = 120f;
    private float topAxisHeight = 40f;
    private float bottomAxisHeight = 80f;

    // Paints
    private Paint gridPaint;
    private Paint textPaint;
    private Paint axisPaint;
    private Paint loadPaint;
    private Paint lactatePaint;
    private Paint zonePaint;
    private Paint markerPaint;
    private Paint titlePaint;
    private Paint bgPaint;

    // Formatters
    private final DecimalFormat df1 = new DecimalFormat("#0");
    private final DecimalFormat df2 = new DecimalFormat("#0.0");

    public TrimpChartView(Context context) {
        super(context);
        init();
    }

    public TrimpChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        // Grid paint
        gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1);
        gridPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_hint));

        // Text paint
        textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        textPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_primary));
        textPaint.setTextSize(AXIS_LABEL_SIZE);
        textPaint.setShadowLayer(3, 1, 1, Color.BLACK);

        // Title paint
        titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        titlePaint.setColor(ContextCompat.getColor(getContext(), R.color.primaryColor));
        titlePaint.setTextSize(TITLE_SIZE);
        titlePaint.setFakeBoldText(true);

        // Axis paint
        axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        axisPaint.setStyle(Paint.Style.STROKE);
        axisPaint.setStrokeWidth(2);
        axisPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_primary));

        // Load curve paint
        loadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        loadPaint.setStyle(Paint.Style.STROKE);
        loadPaint.setStrokeWidth(CURVE_LINE_WIDTH);
        loadPaint.setColor(ContextCompat.getColor(getContext(), R.color.primaryColor));

        // Lactate curve paint (dashed)
        lactatePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        lactatePaint.setStyle(Paint.Style.STROKE);
        lactatePaint.setStrokeWidth(CURVE_LINE_WIDTH - 1);
        lactatePaint.setColor(ContextCompat.getColor(getContext(), R.color.high_red));
        lactatePaint.setPathEffect(new DashPathEffect(new float[]{DASH_WIDTH, DASH_WIDTH}, 0));

        // Zone paint (semi-transparent)
        zonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        zonePaint.setStyle(Paint.Style.FILL);

        // Marker paint
        markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        markerPaint.setStyle(Paint.Style.STROKE);
        markerPaint.setStrokeWidth(MARKER_LINE_WIDTH);
        markerPaint.setPathEffect(new DashPathEffect(new float[]{DASH_WIDTH, DASH_WIDTH}, 0));

        // Background paint for labels
        bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgPaint.setStyle(Paint.Style.FILL);
    }

    /**
     * Set chart configuration and redraw
     */
    public void setConfig(ChartConfig config) {
        this.config = config;
        calculateCurves();
        invalidate();
    }

    private void calculateCurves() {
        if (config == null) return;

        hrValues = new float[NUM_HR_POINTS];
        loadValues = new float[NUM_HR_POINTS];
        lactateValues = new float[NUM_HR_POINTS];

        float hrStep = (config.hrMax - config.hrRest) / (float)(NUM_HR_POINTS - 1);
        maxLoad = 0;
        maxLactate = 0;
        minLactate = Float.MAX_VALUE;

        for (int i = 0; i < NUM_HR_POINTS; i++) {
            int hr = config.hrRest + Math.round(i * hrStep);
            hrValues[i] = hr;

            // Calculate load based on mode
            double load = calculateLoadForHr(hr);
            loadValues[i] = (float) load;
            if (load > maxLoad) maxLoad = (float) load;

            // Calculate lactate using LactateCalculator with float fitness
            double lactate = LactateCalculator.calculateLactate(
                    hr, config.hrRest, config.hrLt, config.hrMax, config.fitness);
            lactateValues[i] = (float) lactate;
            if (lactate > maxLactate) maxLactate = (float) lactate;
            if (lactate < minLactate) minLactate = (float) lactate;
        }

        // Add 10% padding to max values
        maxLoad *= 1.1f;
        maxLactate *= 1.1f;
        if (minLactate > 0) minLactate *= 0.9f;
    }

    private double calculateLoadForHr(int hr) {
        boolean isFemale = config.isFemale;

        switch (config.mode) {
            case LT_TRIMP:
                if (hr <= config.hrLt) {
                    if (config.hrLt - config.hrRest > 0) {
                        return 0.5 * (hr - config.hrRest) / (double)(config.hrLt - config.hrRest);
                    }
                    return 0;
                } else {
                    double excess = (hr - config.hrLt) / (double)(config.hrMax - config.hrLt);
                    double sexFactor = isFemale ? 0.86 : 0.64;
                    double bValue = isFemale ? 1.67 : 1.92;
                    return 0.5 + sexFactor * excess * Math.exp(bValue * excess);
                }

            case BANISTER:
                double hrRatio = (hr - config.hrRest) / (double)(config.hrMax - config.hrRest);
                return hrRatio * config.banisterA * Math.exp(config.banisterB * hrRatio);

            case ITRIMP:
                hrRatio = (hr - config.hrRest) / (double)(config.hrMax - config.hrRest);
                return hrRatio * Math.exp(config.itrimpB * hrRatio);

            case PAI:
                double baseLoad;
                switch (config.paiBaseMode) {
                    case LT_TRIMP:
                        if (hr <= config.hrLt) {
                            if (config.hrLt - config.hrRest > 0) {
                                baseLoad = 0.5 * (hr - config.hrRest) / (double)(config.hrLt - config.hrRest);
                            } else {
                                baseLoad = 0;
                            }
                        } else {
                            double excess = (hr - config.hrLt) / (double)(config.hrMax - config.hrLt);
                            double sexFactor = isFemale ? 0.86 : 0.64;
                            double bValue = isFemale ? 1.67 : 1.92;
                            baseLoad = 0.5 + sexFactor * excess * Math.exp(bValue * excess);
                        }
                        break;
                    case BANISTER:
                        hrRatio = (hr - config.hrRest) / (double)(config.hrMax - config.hrRest);
                        baseLoad = hrRatio * config.banisterA * Math.exp(config.banisterB * hrRatio);
                        break;
                    case ITRIMP:
                        hrRatio = (hr - config.hrRest) / (double)(config.hrMax - config.hrRest);
                        baseLoad = hrRatio * Math.exp(config.itrimpB * hrRatio);
                        break;
                    default:
                        baseLoad = 0;
                }
                return baseLoad * config.paiCalibration * 100; // Scale to 0-100

            default:
                return 0;
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);

        // Calculate chart area with margins for axes
        float left = leftAxisWidth;
        float top = topAxisHeight;
        float right = w - rightAxisWidth;
        float bottom = h - bottomAxisHeight;

        chartArea = new RectF(left, top, right, bottom);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        if (config == null || chartArea == null) {
            drawNoConfigMessage(canvas);
            return;
        }

        drawTitle(canvas);
        drawZones(canvas);
        drawGrid(canvas);
        drawAxes(canvas);
        drawCurves(canvas);
        drawMarkers(canvas);
        drawAxisLabels(canvas);
    }

    private void drawNoConfigMessage(Canvas canvas) {
        textPaint.setTextSize(40);
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("No chart data available",
                getWidth() / 2f, getHeight() / 2f, textPaint);
    }

    private void drawTitle(Canvas canvas) {
        String title;
        switch (config.mode) {
            case LT_TRIMP:
                title = "LT-TRIMP Load & Lactate Curves";
                break;
            case BANISTER:
                title = "Banister TRIMP & Lactate Curves";
                break;
            case ITRIMP:
                title = "iTRIMP & Lactate Curves";
                break;
            case PAI:
                title = "PAI Score Curve (based on " + getBaseMethodName() + ")";
                break;
            default:
                title = "Training Load Curve";
        }

        titlePaint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(title, getWidth() / 2f, titlePaint.getTextSize(), titlePaint);
    }

    private String getBaseMethodName() {
        if (config.paiBaseMode == null) return "";
        switch (config.paiBaseMode) {
            case LT_TRIMP: return "LT-TRIMP";
            case BANISTER: return "Banister";
            case ITRIMP: return "iTRIMP";
            default: return "";
        }
    }

    private void drawZones(Canvas canvas) {
        float ltHrExact = config.hrLt;
        float lowBoundaryHr = ltHrExact * 0.85f;
        float highBoundaryHr = ltHrExact * 1.05f;

        float lowBoundaryX = mapHrToX(lowBoundaryHr);
        float highBoundaryX = mapHrToX(highBoundaryHr);

        // Get colors from resources - EXACT same as TRIMP layer bars
        int colorLow = ContextCompat.getColor(getContext(), R.color.green);           // #4CAF50
        int colorModerate = ContextCompat.getColor(getContext(), R.color.average_yellow); // #FFC107
        int colorHigh = ContextCompat.getColor(getContext(), R.color.high_red);       // #F44336

        // Use semi-transparent versions (20% opacity) - exactly like main chart
        zonePaint.setColor(colorLow & 0x00FFFFFF | 0x33000000); // 20% opacity
        canvas.drawRect(chartArea.left, chartArea.top, lowBoundaryX, chartArea.bottom, zonePaint);

        zonePaint.setColor(colorModerate & 0x00FFFFFF | 0x33000000);
        canvas.drawRect(lowBoundaryX, chartArea.top, highBoundaryX, chartArea.bottom, zonePaint);

        zonePaint.setColor(colorHigh & 0x00FFFFFF | 0x33000000);
        canvas.drawRect(highBoundaryX, chartArea.top, chartArea.right, chartArea.bottom, zonePaint);

        // Zone labels with matching colors
        textPaint.setTextSize(25);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setShadowLayer(0, 0, 0, 0); // Remove shadow for zone labels

        float labelY = chartArea.top + 30;

        textPaint.setColor(colorLow);
        canvas.drawText("LOW", (chartArea.left + lowBoundaryX) / 2f, labelY, textPaint);

        textPaint.setColor(colorModerate);
        canvas.drawText("MODERATE", (lowBoundaryX + highBoundaryX) / 2f, labelY, textPaint);

        textPaint.setColor(colorHigh);
        canvas.drawText("HIGH", (highBoundaryX + chartArea.right) / 2f, labelY, textPaint);
    }

    private void drawGrid(Canvas canvas) {
        // Horizontal grid lines
        for (int i = 0; i <= NUM_Y_TICKS; i++) {
            float y = chartArea.top + (chartArea.bottom - chartArea.top) * i / NUM_Y_TICKS;
            canvas.drawLine(chartArea.left, y, chartArea.right, y, gridPaint);
        }
    }

    private void drawAxes(Canvas canvas) {
        // Left Y axis
        canvas.drawLine(chartArea.left, chartArea.top, chartArea.left, chartArea.bottom, axisPaint);

        // Right Y axis
        canvas.drawLine(chartArea.right, chartArea.top, chartArea.right, chartArea.bottom, axisPaint);

        // X axis
        canvas.drawLine(chartArea.left, chartArea.bottom, chartArea.right, chartArea.bottom, axisPaint);
    }

    private void drawCurves(Canvas canvas) {
        if (hrValues == null || loadValues == null || lactateValues == null) return;

        Path loadPath = new Path();
        Path lactatePath = new Path();
        boolean firstLoad = true;
        boolean firstLactate = true;

        for (int i = 0; i < hrValues.length; i++) {
            float x = mapHrToX((int) hrValues[i]);
            float yLoad = mapLoadToY(loadValues[i]);
            float yLactate = mapLactateToY(lactateValues[i]);

            if (firstLoad) {
                loadPath.moveTo(x, yLoad);
                firstLoad = false;
            } else {
                loadPath.lineTo(x, yLoad);
            }

            if (firstLactate) {
                lactatePath.moveTo(x, yLactate);
                firstLactate = false;
            } else {
                lactatePath.lineTo(x, yLactate);
            }
        }

        canvas.drawPath(loadPath, loadPaint);
        canvas.drawPath(lactatePath, lactatePaint);
    }

    private void drawMarkers(Canvas canvas) {
        // Get default text color from theme (respects dark/light mode)
        int defaultTextColor = ContextCompat.getColor(getContext(), R.color.text_primary);

        // LT marker (thick magenta solid line)
        float ltX = mapHrToX(config.hrLt);
        markerPaint.setColor(Color.MAGENTA);
        markerPaint.setStrokeWidth(LT_MARKER_WIDTH);
        markerPaint.setPathEffect(null); // Solid line for LT
        canvas.drawLine(ltX, chartArea.top, ltX, chartArea.bottom, markerPaint);

        // LT value label - BIGGER AND STRONGER (45sp)
        textPaint.setColor(defaultTextColor);
        textPaint.setTextSize(45); // Even bigger (was 35)
        textPaint.setFakeBoldText(true); // Stronger
        textPaint.setShadowLayer(8, 3, 3, Color.BLACK); // Stronger shadow
        textPaint.setTextAlign(Paint.Align.LEFT);

        String ltText = config.hrLt + " bpm";
        canvas.drawText(ltText, ltX + 15, chartArea.top + 55, textPaint); // Adjusted position

        // Test HR marker (orange solid line)
        float testX = mapHrToX(config.testHr);
        markerPaint.setColor(Color.rgb(255, 165, 0)); // Orange
        markerPaint.setStrokeWidth(MARKER_LINE_WIDTH);
        canvas.drawLine(testX, chartArea.top, testX, chartArea.bottom, markerPaint);

        // Test HR value label - BIGGER AND STRONGER (45sp)
        textPaint.setColor(defaultTextColor);
        textPaint.setTextSize(45); // Even bigger (was 35)
        textPaint.setFakeBoldText(true); // Stronger
        textPaint.setTextAlign(Paint.Align.LEFT);

        String testText = config.testHr + " bpm";
        canvas.drawText(testText, testX + 15, chartArea.bottom - 30, textPaint); // Adjusted position

        // Reset text properties for other labels
        textPaint.setFakeBoldText(false);
        textPaint.setTextSize(AXIS_LABEL_SIZE);
        textPaint.setShadowLayer(3, 1, 1, Color.BLACK);
        textPaint.setColor(defaultTextColor);

        // Reset path effect for future use
        markerPaint.setPathEffect(new DashPathEffect(new float[]{DASH_WIDTH, DASH_WIDTH}, 0));
    }

    private void drawAxisLabels(Canvas canvas) {
        textPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_primary));
        textPaint.setTextSize(AXIS_LABEL_SIZE);
        textPaint.setShadowLayer(3, 1, 1, Color.BLACK);

        // Left Y axis labels (Load)
        textPaint.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i <= NUM_Y_TICKS; i++) {
            float y = chartArea.top + (chartArea.bottom - chartArea.top) * i / NUM_Y_TICKS;
            float value = maxLoad * (NUM_Y_TICKS - i) / NUM_Y_TICKS;
            String label = formatLoadValue(value);
            canvas.drawText(label, chartArea.left - 10, y + 10, textPaint);
        }

        // Right Y axis labels (Lactate)
        textPaint.setTextAlign(Paint.Align.LEFT);
        for (int i = 0; i <= NUM_Y_TICKS; i++) {
            float y = chartArea.top + (chartArea.bottom - chartArea.top) * i / NUM_Y_TICKS;
            float value = maxLactate * (NUM_Y_TICKS - i) / NUM_Y_TICKS;
            String label = df2.format(value) + " mM";
            canvas.drawText(label, chartArea.right + 10, y + 10, textPaint);
        }

        // ========== FIXED: X axis labels (HR) - Respect scoring threshold ==========
        textPaint.setTextAlign(Paint.Align.CENTER);

        // Determine the visible minimum heart rate (where scoring starts)
        float minVisibleHr = (config.xAxisMin > 0) ? config.xAxisMin : config.hrRest;
        int numLabels = 5; // Show min, 25%, 50%, 75%, max of visible range

        for (int i = 0; i < numLabels; i++) {
            // Calculate heart rate for this position (linear interpolation within visible range)
            int hr = (int) (minVisibleHr + (i * (config.hrMax - minVisibleHr) / (numLabels - 1)));
            float x = mapHrToX(hr);
            canvas.drawText(String.valueOf(hr), x, chartArea.bottom + 35, textPaint);
        }

        // Axis titles
        textPaint.setTextSize(TITLE_SIZE);
        textPaint.setColor(ContextCompat.getColor(getContext(), R.color.primaryColor));

        // Left title (Load)
        textPaint.setTextAlign(Paint.Align.CENTER);
        canvas.save();
        canvas.rotate(-90, chartArea.left - 60, (chartArea.top + chartArea.bottom) / 2);
        canvas.drawText(getLoadAxisTitle(), chartArea.left - 60, (chartArea.top + chartArea.bottom) / 2, textPaint);
        canvas.restore();

        // Right title (Lactate)
        textPaint.setColor(ContextCompat.getColor(getContext(), R.color.high_red));
        canvas.save();
        canvas.rotate(90, chartArea.right + 60, (chartArea.top + chartArea.bottom) / 2);
        canvas.drawText("Lactate (mmol/L)", chartArea.right + 60, (chartArea.top + chartArea.bottom) / 2, textPaint);
        canvas.restore();

        // Bottom title (Heart Rate)
        textPaint.setColor(ContextCompat.getColor(getContext(), R.color.text_primary));
        canvas.drawText("Heart Rate (bpm)", getWidth() / 2f, chartArea.bottom + 70, textPaint);
    }

    private String getLoadAxisTitle() {
        switch (config.mode) {
            case LT_TRIMP:
                return "LT-TRIMP Load";
            case BANISTER:
                return "Banister TRIMP";
            case ITRIMP:
                return "iTRIMP";
            case PAI:
                return "PAI Score";
            default:
                return "Training Load";
        }
    }

    private String formatLoadValue(float value) {
        if (config.mode == ChartConfig.ChartMode.PAI) {
            return df1.format(value); // PAI scores are integers
        }
        return df2.format(value);
    }

    private float mapHrToX(float hr) {
        float minHr = (config.xAxisMin > 0) ? config.xAxisMin : config.hrRest;
        float range = config.hrMax - minHr;
        float t = (hr - minHr) / range;
        // Clamp to 0-1 range in case hr is below xAxisMin
        t = Math.max(0, Math.min(1, t));
        return chartArea.left + t * (chartArea.right - chartArea.left);
    }

    private float mapHrToX(int hr) {
        return mapHrToX((float) hr);
    }
    private float mapLoadToY(float load) {
        float t = load / maxLoad;
        return chartArea.bottom - t * (chartArea.bottom - chartArea.top);
    }

    private float mapLactateToY(float lactate) {
        float t = (lactate - minLactate) / (maxLactate - minLactate);
        return chartArea.bottom - t * (chartArea.bottom - chartArea.top);
    }

    /**
     * Update test HR and redraw
     */
    public void setTestHr(int testHr) {
        if (config != null) {
            config.testHr = testHr;
            invalidate();
        }
    }

    /**
     * Update fitness and recalculate curves
     */
    public void setFitness(float fitness) {
        if (config != null) {
            config.fitness = fitness;
            calculateCurves();
            invalidate();
        }
    }
}