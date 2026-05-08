package org.ojrandom.paiesque.analysis;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;
import org.ojrandom.paiesque.data.AppConstants;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class SessionChartView extends View {

    public enum Metric { HR, SPEED, HRV, ALT, DISTANCE }

    private List<RecordSample> allSamples;
    private long startTimeMs, endTimeMs, totalDurationMs;

    // active metrics (ordered as selected by user)
    private List<Metric> activeMetrics = new ArrayList<>(Arrays.asList(Metric.HR, Metric.SPEED, Metric.ALT));

    private boolean showElapsed = false;      // false = wall‑clock, true = elapsed

    // Cursor
    private float cursorTimeOffsetSec = -1;
    private boolean isCursorVisible = false;

    // Zoom & pan
    private float scaleX = 1f;
    private float translateX = 0f;
    private ScaleGestureDetector scaleDetector;
    private boolean isPinching = false;

    // Ranges
    private float hrMin = 30, hrMax = 220;
    private float speedMax;
    private float altMin, altMax;
    private float hrvMax;

    private int lowBoundaryBpm = 120, highBoundaryBpm = 150;


    private static final int MAX_METRICS = 2;
    private float leftMinY, leftMaxY;   // for first metric
    private float rightMinY, rightMaxY; // for second metric
    private Metric leftMetric, rightMetric; // which metric is on left/right

    // Paints
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint zonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tooltipBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint altFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // Margins (small – labels drawn inside)
    private final int margin = dp(16);

    private float distMax;

    // Tooltip state
    private RecordSample tooltipSample = null;

    public interface OnCursorChangeListener {
        void onCursorChange(float timeOffsetSec);
    }
    private OnCursorChangeListener cursorListener;

    public SessionChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector d) { isPinching = true; return true; }
            @Override public void onScaleEnd(ScaleGestureDetector d) { isPinching = false; }
            @Override public boolean onScale(ScaleGestureDetector detector) {
                // 1. Compute the content coordinate that is currently under the focus point
                float focusX = detector.getFocusX() - margin;
                float oldScale = scaleX;
                float contentX = (focusX - translateX) / oldScale;

                // 2. Apply the scale factor
                scaleX *= detector.getScaleFactor();

                // 3. Dynamic maximum scale: never zoom in more than ~1 minute across the screen
                //    No hard cap – the maximum is purely based on total recording length.
                float maxScale = 200f;   // sensible fallback if duration unknown
                if (totalDurationMs > 0) {
                    // 1 minute = 60_000 ms → scale = totalDurationMs / 60_000
                    maxScale = totalDurationMs / 60_000f;
                }
                scaleX = Math.max(1f, Math.min(maxScale, scaleX));

                // 4. Adjust translation so that contentX stays under focusX
                translateX = focusX - contentX * scaleX;
                clampTranslation();
                invalidate();
                return true;
            }
        });

        boolean dark = isSystemDark(context);

        // Cursor
        cursorPaint.setColor(0xFFFF5252);
        cursorPaint.setStrokeWidth(3);
        cursorPaint.setStyle(Paint.Style.STROKE);

        // Background
        bgPaint.setColor(dark ? Color.BLACK : Color.WHITE);
        bgPaint.setStyle(Paint.Style.FILL);

        // Grid
        gridPaint.setColor(dark ? 0x33FFFFFF : 0x33000000);
        gridPaint.setStrokeWidth(1);
        gridPaint.setStyle(Paint.Style.STROKE);

        // Zone fills – solid, exactly like main chart bars
        zonePaint.setStyle(Paint.Style.FILL);

        // Altitude fill – translucent green, same as line colour but with alpha
        altFillPaint.setStyle(Paint.Style.FILL);
        altFillPaint.setColor((dark ? 0x5581C784 : 0x55388E3C) | 0xFF000000); // semi‑transparent

        // Tooltip background
        tooltipBgPaint.setColor(dark ? 0xCC424242 : 0xCCE0E0E0);
        tooltipBgPaint.setStyle(Paint.Style.FILL);

        // Label background (small rectangles behind Y labels)
        labelBgPaint.setColor(dark ? 0xCC000000 : 0xCCFFFFFF);
        labelBgPaint.setStyle(Paint.Style.FILL);

        // Text
        textPaint.setTextSize(dp(12));
        textPaint.setAntiAlias(true);

        // Default line color for all metrics (will be set per metric at draw time)
        linePaint.setStrokeWidth(3);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    private boolean isSystemDark(Context ctx) {
        int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    // ─── public configuration ──────────────────────────────────

    /**
     * Set which metrics are visible. Only the first two are used.
     * If more than two are given, the list is truncated.
     * The first metric uses the left Y‑axis, the second (if any) uses the right Y‑axis.
     */
    public void setActiveMetrics(List<Metric> metrics) {
        if (metrics == null || metrics.isEmpty()) return;
        // Limit to a maximum of two metrics
        if (metrics.size() > MAX_METRICS) {
            metrics = metrics.subList(0, MAX_METRICS);
        }
        this.activeMetrics = new ArrayList<>(metrics);
        computeRanges();       // recalculate axis ranges for the new selection
        invalidate();
    }

    /** Toggle between elapsed time and wall‑clock time. */
    public void setShowElapsed(boolean elapsed) {
        this.showElapsed = elapsed;
        invalidate();
    }

    public void setSamples(List<RecordSample> samples, long start, long end) {
        this.allSamples = samples;
        this.startTimeMs = start;
        this.endTimeMs = end;
        this.totalDurationMs = end - start;
        scaleX = 1f; translateX = 0f;
        computeRanges();
        invalidate();
    }
    public void setZoneThresholds(int lowBpm, int highBpm) {
        this.lowBoundaryBpm = lowBpm; this.highBoundaryBpm = highBpm; invalidate();
    }
    public void setCursorTime(float sec) { cursorTimeOffsetSec = sec; isCursorVisible = true; invalidate(); }
    public void setCursorChangeListener(OnCursorChangeListener l) { this.cursorListener = l; }

    // ─── internal helpers ──────────────────────────────────────
    private int getContentWidth() { return getWidth() - margin * 2; }
    private int getContentHeight() { return getHeight() - margin; } // only top margin

    private void computeRanges() {
        if (allSamples == null || allSamples.isEmpty()) return;

        hrMin = 220; hrMax = 30; speedMax = 0; altMin = 9999; altMax = -9999; hrvMax = 0; distMax = 0;

        for (RecordSample s : allSamples) {
            if (s.heartRate > 0) { hrMin = Math.min(hrMin, s.heartRate); hrMax = Math.max(hrMax, s.heartRate); }
            speedMax = Math.max(speedMax, s.speedKmh);
            double a = s.altitude;
            if (!Double.isNaN(a) && a != 0) { altMin = Math.min(altMin, (float) a); altMax = Math.max(altMax, (float) a); }
            if (s.rmssd > 0) hrvMax = Math.max(hrvMax, s.rmssd);
            if (s.distanceKm > 0) distMax = Math.max(distMax, s.distanceKm);
        }

        if (hrMin >= hrMax) { hrMin = 0; hrMax = 220; }
        if (speedMax == 0) speedMax = 1;
        if (altMin >= altMax) { altMin = 0; altMax = 1; }
        if (hrvMax == 0) hrvMax = 200;
        if (distMax == 0) distMax = 1;

        leftMetric = null; rightMetric = null;
        if (activeMetrics.size() >= 1) leftMetric = activeMetrics.get(0);
        if (activeMetrics.size() >= 2) rightMetric = activeMetrics.get(1);

        computeAxisRange(leftMetric, true);
        computeAxisRange(rightMetric, false);
    }

    /**
     * Helper that sets leftMinY/leftMaxY or rightMinY/rightMaxY based on the metric.
     * Ensures the range is never zero (adds a small epsilon).
     */
    private void computeAxisRange(Metric m, boolean isLeft) {
        if (m == null) return;

        float min = 0, max = 0;
        switch (m) {
            case HR:       min = hrMin; max = hrMax; break;
            case SPEED:    min = 0;     max = speedMax; break;
            case HRV:      min = 0;     max = hrvMax; break;
            case ALT:      min = altMin; max = altMax; break;
            case DISTANCE: min = 0;     max = distMax; break;
        }

        if (max == min) max = min + 1;

        if (isLeft) {
            leftMinY = min;
            leftMaxY = max;
        } else {
            rightMinY = min;
            rightMaxY = max;
        }
    }

    private void clampTranslation() {
        float w = getContentWidth();
        if (w <= 0) return;
        float maxTrans = w * (scaleX - 1);
        translateX = Math.max(-maxTrans, Math.min(0, translateX));
    }

    // ─── touch handling ───────────────────────────────────────
    private float lastAvgX = 0f;
    private boolean isTwoFingerDrag = false;

    private boolean ignoreNextCursorUpdate = false;

    // Add a flag: private boolean ignoreNextCursorUpdate = false;

    @Override public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);

        int ptrCount = e.getPointerCount();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                isTwoFingerDrag = false;
                ignoreNextCursorUpdate = false;   // new
                if (ptrCount == 1) updateCursorFromTouch(e.getX());
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (ptrCount == 2) {
                    lastAvgX = (e.getX(0) + e.getX(1)) / 2f;
                    isTwoFingerDrag = true;
                    ignoreNextCursorUpdate = true; // new
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (isPinching) return true;
                if (ptrCount == 1 && !isTwoFingerDrag) {
                    if (!ignoreNextCursorUpdate) updateCursorFromTouch(e.getX());
                    else ignoreNextCursorUpdate = false; // wait for next move
                } else if (ptrCount == 2 && isTwoFingerDrag) {
                    float currAvgX = (e.getX(0) + e.getX(1)) / 2f;
                    translateX += currAvgX - lastAvgX;
                    clampTranslation();
                    invalidate();
                    lastAvgX = currAvgX;
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                isTwoFingerDrag = false;
                isPinching = false;
                ignoreNextCursorUpdate = false; // reset
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void updateCursorFromTouch(float tx) {
        float w = getContentWidth();
        if (w <= 0 || totalDurationMs == 0) return;
        float dx = tx - margin - translateX;
        float frac = dx / (w * scaleX);
        float sec = frac * (totalDurationMs / 1000f);
        sec = Math.max(0, Math.min(totalDurationMs / 1000f, sec));
        cursorTimeOffsetSec = sec; isCursorVisible = true;
        long ms = startTimeMs + (long)(sec * 1000);
        tooltipSample = null;
        if (allSamples != null) {
            long best = Long.MAX_VALUE;
            for (RecordSample s : allSamples) {
                long d = Math.abs(s.timestampUtcMillis - ms);
                if (d < best) { best = d; tooltipSample = s; }
            }
        }
        if (cursorListener != null) cursorListener.onCursorChange(cursorTimeOffsetSec);
        invalidate();
    }


    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (allSamples == null || allSamples.isEmpty() || totalDurationMs == 0) return;

        // Background (no zone fills)
        canvas.drawColor(bgPaint.getColor());

        // Reserve space for X‑axis labels
        int labelBandHeight = dp(28);
        int w = getWidth() - margin * 2;
        int chartHeight = getHeight() - margin - labelBandHeight;   // top margin + bottom label band
        RectF area = new RectF(margin, margin, margin + w, margin + chartHeight);

        float rangeL = leftMaxY - leftMinY;
        float rangeR = (rightMetric != null) ? rightMaxY - rightMinY : 0;

        // 5 horizontal grid lines (20% increments) – drawn before curves
        drawGridLines(canvas, area, chartHeight);

        // Left metric
        if (leftMetric != null && rangeL > 0) {
            drawYAxisLabels(canvas, area, true, leftMinY, leftMaxY, rangeL, 4, colorForMetric(leftMetric));
            drawMetricCurve(canvas, area, leftMetric, leftMinY, leftMaxY, colorForMetric(leftMetric));
        }

        // Right metric
        if (rightMetric != null && rangeR > 0) {
            drawYAxisLabels(canvas, area, false, rightMinY, rightMaxY, rangeR, 4, colorForMetric(rightMetric));
            drawMetricCurve(canvas, area, rightMetric, rightMinY, rightMaxY, colorForMetric(rightMetric));
        }

        // Cursor line
        if (isCursorVisible && cursorTimeOffsetSec >= 0) {
            float cx = margin + cursorTimeOffsetSec / (totalDurationMs / 1000f) * w * scaleX + translateX;
            if (cx >= margin && cx <= margin + w) {
                canvas.drawLine(cx, area.top, cx, area.bottom, cursorPaint);
            }
        }

        // Tooltip
        if (tooltipSample != null && isCursorVisible) drawTooltip(canvas);

        // X‑axis time labels inside the reserved label band
        drawTimeLabels(canvas, area, allSamples, totalDurationMs, scaleX, translateX, showElapsed);
    }

    /**
     * Draw 5 horizontal grid lines at 20% increments (0%, 20%, 40%, 60%, 80%).
     * More visible than the old subtle lines.
     */
    private void drawGridLines(Canvas canvas, RectF area, int chartHeight) {
        gridPaint.setStrokeWidth(1.5f);
        gridPaint.setColor(isSystemDark(getContext()) ? 0x55FFFFFF : 0x55000000);
        for (int i = 0; i <= 4; i++) {
            float y = area.top + chartHeight * i / 5f;
            canvas.drawLine(area.left, y, area.right, y, gridPaint);
        }
        gridPaint.setStrokeWidth(1f); // reset to default for other uses if any
        gridPaint.setColor(isSystemDark(getContext()) ? 0x33FFFFFF : 0x33000000); // restore subtle color
    }

    /**
     * Draw vertical axis labels for one metric.
     * leftSide=true draws labels on the left edge; false draws on the right edge.
     */
    private void drawYAxisLabels(Canvas canvas, RectF area, boolean leftSide,
                                 float minVal, float maxVal, float range, int ticks,
                                 int color) {
        if (range <= 0) return;
        textPaint.setTextSize(sp(14));
        textPaint.setFakeBoldText(true);
        textPaint.setColor(color);

        for (int i = 0; i <= ticks; i++) {
            float val = minVal + range * i / ticks;
            float y = area.bottom - (val - minVal) / range * area.height();
            String label = String.format(Locale.US, "%.0f", val);
            float lx;
            if (leftSide) {
                lx = area.left + dp(6);
                textPaint.setTextAlign(Paint.Align.LEFT);
            } else {
                lx = area.right - dp(6);
                textPaint.setTextAlign(Paint.Align.RIGHT);
            }
            float textW = textPaint.measureText(label);
            float textH = textPaint.getTextSize();
            labelBgPaint.setColor(isSystemDark(getContext()) ? 0xCC000000 : 0xCCFFFFFF);
            canvas.drawRect(lx - 4, y - textH - 4, lx + textW + 4, y + 4, labelBgPaint);
            canvas.drawText(label, lx, y, textPaint);
        }
        textPaint.setFakeBoldText(false);
    }

    /**
     * Draw the line for one metric (no fill). Stroke width scales inversely
     * with zoom. A gap longer than 1.5× the maximum recording interval
     * (i.e. 90 seconds) causes a visual break in the line.
     */
    private void drawMetricCurve(Canvas canvas, RectF area, Metric metric,
                                 float minVal, float maxVal, int color) {
        if (area.height() <= 0 || maxVal == minVal) return;

        // --- BACKGROUND ----------------------------------------------------------
        // High‑frequency data (e.g. 1‑second HRV) can contain thousands of points
        // in a day‑long recording.  When zoomed out, a simple line path often becomes
        // invisible because consecutive points fall onto the same pixel, and the
        // connecting segments are too short to render.  When panning, the segments
        // may shift enough to briefly reappear, causing a flickering “spray” effect.
        //
        // SOLUTION:
        // We draw TWO things for every valid sample:
        //   1. A filled CIRCLE (always visible, even when points overlap).
        //   2. A connecting LINE segment to the previous sample (only when no large
        //      time‑gap is detected).  The line preserves the continuous trend.
        //
        // The result is a “spray” of solid dots overlaid with a trend line.
        // No down‑sampling is performed – every original data point is shown,
        // guaranteeing that the chart is honest and never hides values.
        // ------------------------------------------------------------------------

        // Constant stroke width for the connecting line
        linePaint.setStrokeWidth(4f);
        linePaint.setColor(color);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        // Time‑gap threshold: if two samples are more than 1.5× the maximum recording
        // interval apart, we break the line and start a new segment.  This avoids
        // drawing a straight line across hours of missing data.
        final long GAP_THRESHOLD_MS = (long) (AppConstants.MAX_RECORDING_INTERVAL_SEC * 1.5 * 1000);

        // Separate paint for the filled circles
        Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        pointPaint.setColor(color);
        pointPaint.setStyle(Paint.Style.FILL);
        float pointRadius = 3.5f;   // small but clearly visible on any screen

        Path linePath = new Path();
        boolean started = false;
        long lastTimestamp = -1;

        for (RecordSample s : allSamples) {
            // Skip samples outside the visible time window
            if (s.timestampUtcMillis < startTimeMs || s.timestampUtcMillis > endTimeMs) continue;

            float x = area.left + (s.timestampUtcMillis - startTimeMs) / (float) totalDurationMs
                    * area.width() * scaleX + translateX;
            if (x < area.left - 10 || x > area.right + 10) continue;

            // Detect a large time gap → break the line (but still draw the point)
            boolean gap = false;
            if (lastTimestamp > 0 && (s.timestampUtcMillis - lastTimestamp) > GAP_THRESHOLD_MS) {
                gap = true;
            }

            float val = getMetricValue(metric, s);

            // Skip invalid / missing values.  For metrics other than ALT and DISTANCE
            // a value of 0 means “no reading” → break the line.
            if (val == 0 && metric != Metric.ALT && metric != Metric.DISTANCE) {
                started = false;
                lastTimestamp = s.timestampUtcMillis;
                continue;
            }
            if (metric == Metric.ALT && altMax != 0 && val == altMin) {
                started = false;
                lastTimestamp = s.timestampUtcMillis;
                continue;
            }

            float y = area.bottom - (val - minVal) / (maxVal - minVal) * area.height();

            // 1. Draw the filled circle (point) – always, even across gaps
            canvas.drawCircle(x, y, pointRadius, pointPaint);

            // 2. Update the line path
            if (gap) {
                started = false;          // restart line after a long break
            }

            if (!started) {
                linePath.moveTo(x, y);
                started = true;
            } else {
                linePath.lineTo(x, y);
            }

            lastTimestamp = s.timestampUtcMillis;
        }

        // Draw the accumulated line path (if any points were connected)
        if (started) {
            canvas.drawPath(linePath, linePaint);
        }
    }

    /**
     * Draw X‑axis time labels inside the reserved band below the chart.
     * Labels are only placed if they do not overlap the previous one,
     * using their actual measured width plus a small gap.
     */
    private void drawTimeLabels(Canvas canvas, RectF area, List<RecordSample> samples,
                                long durationMs, float scaleX, float translateX,
                                boolean showElapsed) {
        if (samples == null || samples.isEmpty() || durationMs == 0) return;

        long visibleStartMs = startTimeMs + (long)( -translateX / (area.width() * scaleX) * durationMs );
        long visibleEndMs   = startTimeMs + (long)( ( -translateX + area.width()) / (area.width() * scaleX) * durationMs );
        if (visibleEndMs > endTimeMs) visibleEndMs = endTimeMs;
        if (visibleStartMs < startTimeMs) visibleStartMs = startTimeMs;
        long visibleDurationMs = visibleEndMs - visibleStartMs;
        if (visibleDurationMs <= 0) return;

        long intervalMs;
        if (visibleDurationMs < 2 * 60_000)           intervalMs = 10_000;
        else if (visibleDurationMs < 10 * 60_000)      intervalMs = 30_000;
        else if (visibleDurationMs < 60 * 60_000)      intervalMs = 60_000;
        else                                           intervalMs = 5 * 60_000;

        long firstTick = ((visibleStartMs + intervalMs - 1) / intervalMs) * intervalMs;

        SimpleDateFormat wallClockFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);

        float labelY = area.bottom + dp(20);                // vertical position of text
        float bgTop = area.bottom + dp(4);
        float bgHeight = dp(22);                           // background strip height
        int bgColor = isSystemDark(getContext()) ? 0xCC000000 : 0xCCFFFFFF;
        int labelColor = isSystemDark(getContext()) ? Color.LTGRAY : Color.DKGRAY;

        // Text style for labels
        textPaint.setTextSize(sp(13));
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);

        // Semi‑transparent strip behind all labels (optional, keeps them readable)
        canvas.drawRect(area.left, bgTop, area.right, bgTop + bgHeight, labelBgPaint);

        float lastRightEdge = -Float.MAX_VALUE;
        float minGap = dp(8);               // minimal horizontal gap between label backgrounds
        float pad = dp(4);                  // extra padding inside each label background

        for (long t = firstTick; t <= visibleEndMs; t += intervalMs) {
            float x = area.left + (t - startTimeMs) / (float) durationMs * area.width() * scaleX + translateX;
            if (x < area.left || x > area.right) continue;

            // Build the label text
            String text;
            if (showElapsed) {
                long elapsed = t - startTimeMs;
                long hh = TimeUnit.MILLISECONDS.toHours(elapsed);
                long mm = TimeUnit.MILLISECONDS.toMinutes(elapsed) % 60;
                long ss = TimeUnit.MILLISECONDS.toSeconds(elapsed) % 60;
                text = hh > 0 ? String.format("%d:%02d:%02d", hh, mm, ss) : String.format("%d:%02d", mm, ss);
            } else {
                text = wallClockFmt.format(new Date(t));
            }

            float textW = textPaint.measureText(text);
            float leftEdge = x - textW / 2f - pad;
            float rightEdge = x + textW / 2f + pad;

            // Only draw if this label does not overlap the previous one
            if (leftEdge > lastRightEdge + minGap) {
                float textH = textPaint.getTextSize();
                // Individual label background for crispness
                canvas.drawRect(leftEdge, labelY - textH - 2, rightEdge, labelY + 2, labelBgPaint);
                textPaint.setColor(labelColor);
                canvas.drawText(text, x, labelY, textPaint);

                lastRightEdge = rightEdge;
            }
        }

        textPaint.setFakeBoldText(false);
    }

    /**
     * Return the numeric value for a given metric and sample.
     */
    private float getMetricValue(Metric m, RecordSample s) {
        switch (m) {
            case HR:       return s.heartRate;
            case SPEED:    return s.speedKmh;
            case HRV:      return Math.min(s.rmssd, 200); // clamp for display
            case ALT:      return (float) s.altitude;
            case DISTANCE: return s.distanceKm;
            default:       return 0;
        }
    }

    private int colorForMetric(Metric m) {
        boolean dark = isSystemDark(getContext());
        switch (m) {
            case HR:       return dark ? 0xFF76A9FF : 0xFF1976D2;   // blue
            case SPEED:    return dark ? 0xFF76DDFF : 0xFF0097A7;   // teal
            case HRV:      return dark ? 0xFF76DDFF : 0xFF0097A7;   // same as speed
            case ALT:      return dark ? 0xFF81C784 : 0xFF388E3C;   // green
            case DISTANCE: return dark ? 0xFFFFB74D : 0xFFF57C00;   // orange
            default:       return 0xFFFFFFFF;
        }
    }

    private void drawBand(Canvas canvas, int top, int height, Metric metric) {
        int w = getContentWidth();
        RectF area = new RectF(margin, top, margin + w, top + height);

        // ── zone backgrounds (HR only) – solid, fully opaque ──
        if (metric == Metric.HR) {
            float minH = hrMin, maxH = hrMax;
            if (maxH == minH) maxH = minH + 1;
            float lowY  = area.bottom - (lowBoundaryBpm - minH) / (maxH - minH) * height;
            float highY = area.bottom - (highBoundaryBpm - minH) / (maxH - minH) * height;

            int green  = ContextCompat.getColor(getContext(), R.color.green);
            int yellow = ContextCompat.getColor(getContext(), R.color.average_yellow);
            int red    = ContextCompat.getColor(getContext(), R.color.high_red);

            zonePaint.setColor(green);
            canvas.drawRect(area.left, area.top, area.right, lowY, zonePaint);
            zonePaint.setColor(yellow);
            canvas.drawRect(area.left, lowY, area.right, highY, zonePaint);
            zonePaint.setColor(red);
            canvas.drawRect(area.left, highY, area.right, area.bottom, zonePaint);
        }

        // ── data line / fill ──
        float min, max;
        switch (metric) {
            case HR:   min = hrMin; max = hrMax; break;
            case SPEED: min = 0; max = speedMax; break;
            case HRV:   min = 0; max = hrvMax; break;
            default:    min = altMin; max = altMax; break;
        }
        if (max == min) max = min + 1;

        Path path = new Path();
        boolean started = false;
        for (RecordSample s : allSamples) {
            if (s.timestampUtcMillis < startTimeMs || s.timestampUtcMillis > endTimeMs) continue;
            float x = area.left + (s.timestampUtcMillis - startTimeMs) / (float) totalDurationMs * w * scaleX + translateX;
            if (x < area.left - 10 || x > area.right + 10) continue;

            float val;
            switch (metric) {
                case HR:   val = s.heartRate; break;
                case SPEED: val = s.speedKmh; break;
                case HRV:   val = Math.min(s.rmssd, 200); break;
                default:    val = (float) s.altitude; break;
            }
            // Gap detection
            boolean gap = false;
            if (metric == Metric.HR && val == 0) gap = true;
            if (metric == Metric.SPEED && val == 0) gap = true;
            if (metric == Metric.HRV && val == 0) gap = true;
            if (metric == Metric.ALT && altMax != 0 && val == 0) gap = true;
            if (gap) { started = false; continue; }

            float y = area.bottom - (val - min) / (max - min) * height;
            if (!started) { path.moveTo(x, y); started = true; }
            else path.lineTo(x, y);
        }

        if (started && metric == Metric.ALT) {
            // Filled altitude profile
            Path fillPath = new Path();
            float lastX = 0;
            boolean firstPt = true;
            for (RecordSample s : allSamples) {
                if (s.timestampUtcMillis < startTimeMs || s.timestampUtcMillis > endTimeMs) continue;
                float x = area.left + (s.timestampUtcMillis - startTimeMs) / (float) totalDurationMs * w * scaleX + translateX;
                if (x < area.left - 10 || x > area.right + 10) continue;
                float val = (float) s.altitude;
                if (altMax != 0 && val == 0) continue;
                float y = area.bottom - (val - min) / (max - min) * height;
                if (firstPt) {
                    fillPath.moveTo(x, area.bottom);
                    firstPt = false;
                }
                fillPath.lineTo(x, y);
                lastX = x;
            }
            if (!firstPt) {
                fillPath.lineTo(lastX, area.bottom);
                fillPath.close();
                canvas.drawPath(fillPath, altFillPaint);
            }

            // Top edge line
            Path linePath = new Path();
            boolean lineStarted = false;
            for (RecordSample s : allSamples) {
                float x = area.left + (s.timestampUtcMillis - startTimeMs) / (float) totalDurationMs * w * scaleX + translateX;
                if (x < area.left - 10 || x > area.right + 10) continue;
                float val = (float) s.altitude;
                if (altMax != 0 && val == 0) { lineStarted = false; continue; }
                float y = area.bottom - (val - min) / (max - min) * height;
                if (!lineStarted) { linePath.moveTo(x, y); lineStarted = true; }
                else linePath.lineTo(x, y);
            }
            if (lineStarted) {
                linePaint.setColor(colorForMetric(Metric.ALT));
                canvas.drawPath(linePath, linePaint);
            }
        } else if (started) {
            linePaint.setColor(colorForMetric(metric));
            canvas.drawPath(path, linePaint);
        }

        // ── grid lines (after zones and fill) ──
        for (int i = 1; i <= 3; i++) {
            float y = area.top + height * i / 4f;
            canvas.drawLine(area.left, y, area.right, y, gridPaint);
        }

        // ── Y‑axis labels inside chart area ──
        float valRange = max - min;
        if (valRange > 0) {
            for (int i = 0; i <= 4; i++) {
                float val = min + valRange * i / 4;
                float yy = area.bottom - (val - min) / valRange * height;
                String label = String.format(Locale.US, "%.0f", val);
                float lx = area.left + dp(6);
                float textW = textPaint.measureText(label);
                float textH = textPaint.getTextSize();
                canvas.drawRect(lx - 2, yy - textH - 2, lx + textW + 2, yy + 2, labelBgPaint);
                textPaint.setColor(colorForMetric(metric));
                canvas.drawText(label, lx, yy, textPaint);
            }
        }

        // ── X‑axis time labels (only on the bottom‑most band) ──
        drawTimeLabelsForBand(canvas, area, w, metric == getLastMetric());
    }

    /** Returns the last (bottom‑most) metric currently displayed. */
    private Metric getLastMetric() {
        return activeMetrics.get(activeMetrics.size() - 1);
    }

    private void drawTimeLabelsForBand(Canvas canvas, RectF area, int w, boolean isBottom) {
        if (allSamples == null) return;
        // Compute visible time range
        long visibleStartMs = startTimeMs + (long)( -translateX / (scaleX * w) * totalDurationMs );
        long visibleEndMs   = startTimeMs + (long)( ( -translateX + getContentWidth()) / (scaleX * w) * totalDurationMs );
        if (visibleEndMs > endTimeMs) visibleEndMs = endTimeMs;
        if (visibleStartMs < startTimeMs) visibleStartMs = startTimeMs;
        long visibleDurationMs = visibleEndMs - visibleStartMs;
        if (visibleDurationMs <= 0) return;

        // Choose a nice interval based on visible duration
        long intervalMs = 60_000; // default 1 min
        if (visibleDurationMs < 120_000) intervalMs = 10_000;
        else if (visibleDurationMs < 600_000) intervalMs = 30_000;
        else if (visibleDurationMs < 3_600_000) intervalMs = 60_000;
        else intervalMs = 5 * 60_000;

        long firstTick = ((visibleStartMs + intervalMs - 1) / intervalMs) * intervalMs;

        SimpleDateFormat wallClockFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setColor(isSystemDark(getContext()) ? Color.LTGRAY : Color.DKGRAY);
        for (long t = firstTick; t <= visibleEndMs; t += intervalMs) {
            float x = area.left + (t - startTimeMs) / (float) totalDurationMs * w * scaleX + translateX;
            if (x < area.left || x > area.right) continue;
            String text;
            if (showElapsed) {
                long elapsed = t - startTimeMs;
                long hh = TimeUnit.MILLISECONDS.toHours(elapsed);
                long mm = TimeUnit.MILLISECONDS.toMinutes(elapsed) % 60;
                long ss = TimeUnit.MILLISECONDS.toSeconds(elapsed) % 60;
                text = hh > 0 ? String.format("%d:%02d:%02d", hh, mm, ss) : String.format("%d:%02d", mm, ss);
            } else {
                text = wallClockFmt.format(new Date(t));
            }
            // Draw label at bottom of band
            float y = area.bottom - dp(2);
            canvas.drawText(text, x, y, textPaint);
        }
    }

    /**
     * Draw the tooltip (cursor info box). Texts are bold and a bit larger.
     */
    private void drawTooltip(Canvas canvas) {
        if (tooltipSample == null) return;
        float cx = margin + cursorTimeOffsetSec / (totalDurationMs / 1000f) * getContentWidth() * scaleX + translateX;
        if (cx < margin || cx > margin + getContentWidth()) return;

        List<String> lines = new ArrayList<>();
        if (leftMetric != null) {
            String label = getMetricLabel(leftMetric);
            if (rightMetric != null) {
                // two metrics: "label1:val1 | label2:val2"
                String leftVal = formatMetricValue(leftMetric, tooltipSample);
                String rightVal = formatMetricValue(rightMetric, tooltipSample);
                if (!leftVal.isEmpty() || !rightVal.isEmpty())
                    lines.add(leftVal + " | " + rightVal);
            } else {
                String val = formatMetricValue(leftMetric, tooltipSample);
                if (!val.isEmpty()) lines.add(val);
            }
        }

        if (lines.isEmpty()) return;

        float lineH = dp(18);
        float pad = dp(10);
        float boxW = 0;
        textPaint.setTextSize(sp(15));
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.LEFT);
        for (String l : lines) boxW = Math.max(boxW, textPaint.measureText(l));
        boxW += pad * 2;
        float boxH = lines.size() * lineH + pad * 2;
        float boxX = cx + 10, boxY = 10;
        if (boxX + boxW > getWidth() - 5) boxX = cx - boxW - 10;

        int tooltipBg = isSystemDark(getContext()) ? 0xEE424242 : 0xEEE0E0E0;
        tooltipBgPaint.setColor(tooltipBg);
        canvas.drawRoundRect(boxX, boxY, boxX + boxW, boxY + boxH, 12, 12, tooltipBgPaint);
        textPaint.setColor(isSystemDark(getContext()) ? Color.WHITE : Color.BLACK);
        for (int i = 0; i < lines.size(); i++) {
            canvas.drawText(lines.get(i), boxX + pad, boxY + pad + lineH * (i + 1) - dp(4), textPaint);
        }
        textPaint.setFakeBoldText(false);
        textPaint.setTextSize(sp(12)); // reset
    }

    private String getMetricLabel(Metric m) {
        switch (m) {
            case HR: return "HR";
            case SPEED: return "Spd";
            case HRV: return "HRV";
            case ALT: return "Alt";
            default: return "";
        }
    }

    private String formatMetricValue(Metric metric, RecordSample s) {
        switch (metric) {
            case HR:       return s.heartRate + " bpm";
            case SPEED:    return String.format(Locale.US, "%.1f km/h", s.speedKmh);
            case HRV:      return s.rmssd > 0 ? s.rmssd + " ms" : "";
            case ALT:      return String.format(Locale.US, "%.0f m", s.altitude);
            case DISTANCE: return String.format(Locale.US, "%.2f km", s.distanceKm);
            default:       return "";
        }
    }

    private int dp(int px) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, px,
                getResources().getDisplayMetrics());
    }

    private int sp(int sp) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp,
                getResources().getDisplayMetrics());
    }

    public List<Metric> getActiveMetrics() {
        return new ArrayList<>(activeMetrics);
    }
    public boolean isShowElapsed() {
        return showElapsed;
    }
}