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

import org.ojrandom.paiesque.data.AppConstants;
import org.ojrandom.paiesque.logging.AppLogger;

import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.TimeUnit;

public class SessionChartView extends View {

    public enum Metric { HR, SPEED, HRV, ALT, DISTANCE }

    private List<RecordSample> allSamples;
    private long startTimeMs, endTimeMs, totalDurationMs;

    private List<Metric> activeMetrics = new ArrayList<>(Arrays.asList(Metric.HR, Metric.SPEED, Metric.ALT));

    private boolean showElapsed = false;

    private float cursorTimeOffsetSec = -1;
    private boolean isCursorVisible = false;

    private float scaleX = 1f;
    private float translateX = 0f;
    private ScaleGestureDetector scaleDetector;
    private boolean isPinching = false;

    private float hrMin = 30, hrMax = 220;
    private float speedMax;
    private float altMin, altMax;
    private float hrvMax;

    private int lowBoundaryBpm = 120, highBoundaryBpm = 150;

    private static final int MAX_METRICS = 2;
    private float leftMinY, leftMaxY;
    private float rightMinY, rightMaxY;
    private Metric leftMetric, rightMetric;

    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint zonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tooltipBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint altFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final int margin = dp(16);

    private float distMax;

    private boolean compressGaps = true;
    private static final long GAP_THRESHOLD_MS = (long)(AppConstants.MAX_RECORDING_INTERVAL_SEC * 1.5 * 1000);
    private static final long SEGMENT_GAP_VIRTUAL_MS = 60_000;
    private List<Segment> segments = new ArrayList<>();
    private long totalVirtualDurationMs = 0;

    private RecordSample tooltipSample = null;

    private static final float EDGE_SCROLL_MARGIN_FRAC = 0.15f;

    private static final float MAX_EDGE_SCROLL_SPEED_PX = 15f;
    private final android.os.Handler stableHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable stableRunnable;
    private static final long STABLE_DELAY_MS = 800; // 800 ms after last redraw

    private long visibleStartTimeMs = 0;
    private long visibleEndTimeMs = 0;


    private List<RecordSample> lastDrawnSamples = new ArrayList<>();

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
                float focusX = detector.getFocusX() - margin;
                float oldScale = scaleX;
                float contentX = (focusX - translateX) / oldScale;

                scaleX *= detector.getScaleFactor();

                float maxScale = 200f;
                if (totalDurationMs > 0) maxScale = totalDurationMs / 60_000f;
                scaleX = Math.max(1f, Math.min(maxScale, scaleX));

                translateX = focusX - contentX * scaleX;
                clampTranslation();
                invalidate();
                return true;
            }
        });

        boolean dark = isSystemDark(context);

        cursorPaint.setColor(0xFFFF5252);
        cursorPaint.setStrokeWidth(3);
        cursorPaint.setStyle(Paint.Style.STROKE);

        bgPaint.setColor(dark ? Color.BLACK : Color.WHITE);
        bgPaint.setStyle(Paint.Style.FILL);

        gridPaint.setColor(dark ? 0x33FFFFFF : 0x33000000);
        gridPaint.setStrokeWidth(1);
        gridPaint.setStyle(Paint.Style.STROKE);

        zonePaint.setStyle(Paint.Style.FILL);

        altFillPaint.setStyle(Paint.Style.FILL);
        altFillPaint.setColor((dark ? 0x5581C784 : 0x55388E3C) | 0xFF000000);

        tooltipBgPaint.setColor(dark ? 0xCC424242 : 0xCCE0E0E0);
        tooltipBgPaint.setStyle(Paint.Style.FILL);

        labelBgPaint.setColor(dark ? 0xCC000000 : 0xCCFFFFFF);
        labelBgPaint.setStyle(Paint.Style.FILL);

        textPaint.setTextSize(dp(12));
        textPaint.setAntiAlias(true);

        linePaint.setStrokeWidth(3);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
    }

    private boolean isSystemDark(Context ctx) {
        int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    public void setActiveMetrics(List<Metric> metrics) {
        if (metrics == null || metrics.isEmpty()) return;
        if (metrics.size() > MAX_METRICS) metrics = metrics.subList(0, MAX_METRICS);
        this.activeMetrics = new ArrayList<>(metrics);
        computeRanges();
        invalidate();
    }

    public void setShowElapsed(boolean elapsed) {
        this.showElapsed = elapsed;
        invalidate();
    }

    public boolean isShowElapsed() { return showElapsed; }

    public void setSamples(List<RecordSample> samples, long start, long end) {
        this.allSamples = samples;
        this.startTimeMs = start;
        this.endTimeMs = end;
        this.totalDurationMs = end - start;
        scaleX = 1f; translateX = 0f;
        buildSegments();
        computeRanges();
        invalidate();
        getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                getViewTreeObserver().removeOnGlobalLayoutListener(this);
                notifyVisibleRange();
            }
        });
    }

    public void setZoneThresholds(int lowBpm, int highBpm) {
        this.lowBoundaryBpm = lowBpm; this.highBoundaryBpm = highBpm; invalidate();
    }

    public void setCursorChangeListener(OnCursorChangeListener l) { this.cursorListener = l; }

    public void setCompressGaps(boolean compress) {
        this.compressGaps = compress;
        buildSegments();
        invalidate();
    }

    public boolean isCompressGaps() { return compressGaps; }

    public int getContentWidth() { return getWidth() - margin * 2; }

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
        if (isLeft) { leftMinY = min; leftMaxY = max; } else { rightMinY = min; rightMaxY = max; }
    }

    private void clampTranslation() {
        float w = getContentWidth();
        if (w <= 0) return;
        float maxTrans = w * (scaleX - 1);
        translateX = Math.max(-maxTrans, Math.min(0, translateX));
    }

    private float lastAvgX = 0f;
    private boolean isTwoFingerDrag = false;
    private boolean ignoreNextCursorUpdate = false;

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDetector.onTouchEvent(e);

        int ptrCount = e.getPointerCount();
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                isTwoFingerDrag = false;
                ignoreNextCursorUpdate = false;
                if (ptrCount == 1) updateCursorFromTouch(e.getX());
                return true;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (ptrCount == 2) {
                    lastAvgX = (e.getX(0) + e.getX(1)) / 2f;
                    isTwoFingerDrag = true;
                    ignoreNextCursorUpdate = true;
                }
                return true;

            case MotionEvent.ACTION_MOVE:
                if (isPinching) return true;
                if (ptrCount == 1 && !isTwoFingerDrag) {
                    if (!ignoreNextCursorUpdate) {
                        float touchX = e.getX();
                        int contentWidth = getContentWidth();
                        int leftEdge = margin;
                        int rightEdge = margin + contentWidth;
                        float edgeMargin = contentWidth * EDGE_SCROLL_MARGIN_FRAC;

                        if (touchX < leftEdge + edgeMargin) {
                            float dist = (leftEdge + edgeMargin) - touchX;
                            float speed = (dist / edgeMargin) * MAX_EDGE_SCROLL_SPEED_PX;
                            translateX += speed;
                            clampTranslation();
                        } else if (touchX > rightEdge - edgeMargin) {
                            float dist = touchX - (rightEdge - edgeMargin);
                            float speed = (dist / edgeMargin) * MAX_EDGE_SCROLL_SPEED_PX;
                            translateX -= speed;
                            clampTranslation();
                        }

                        updateCursorFromTouch(touchX);
                    } else {
                        ignoreNextCursorUpdate = false;
                    }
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
                ignoreNextCursorUpdate = false;
                // No need to call notifyVisibleRange – handled by onDraw debounce
                return true;
        }
        return super.onTouchEvent(e);
    }

    private void updateCursorFromTouch(float tx) {
        float w = getContentWidth();
        if (w <= 0) return;

        long realTs = 0;
        if (compressGaps && !segments.isEmpty()) {
            realTs = getRealTimestampFromVirtual(tx);
        } else {
            if (totalDurationMs == 0) return;
            float dx = tx - margin - translateX;
            float frac = dx / (w * scaleX);
            float sec = frac * (totalDurationMs / 1000f);
            sec = Math.max(0, Math.min(totalDurationMs / 1000f, sec));
            realTs = startTimeMs + (long)(sec * 1000);
        }

        if (realTs == 0) return;
        if (realTs < startTimeMs) realTs = startTimeMs;
        if (realTs > endTimeMs) realTs = endTimeMs;

        cursorTimeOffsetSec = (realTs - startTimeMs) / 1000f;
        isCursorVisible = true;

        tooltipSample = null;
        if (allSamples != null) {
            long best = Long.MAX_VALUE;
            for (RecordSample s : allSamples) {
                long d = Math.abs(s.timestampUtcMillis - realTs);
                if (d < best) { best = d; tooltipSample = s; }
            }
        }
        if (cursorListener != null) cursorListener.onCursorChange(cursorTimeOffsetSec);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (allSamples == null || allSamples.isEmpty()) return;

        canvas.drawColor(bgPaint.getColor());

        int labelBandHeight = dp(28);
        int w = getContentWidth();
        int chartHeight = getHeight() - margin - labelBandHeight;
        RectF area = new RectF(margin, margin, margin + w, margin + chartHeight);

        float rangeL = leftMaxY - leftMinY;
        float rangeR = (rightMetric != null) ? rightMaxY - rightMinY : 0;

        drawGridLines(canvas, area, chartHeight);

        if (leftMetric != null && rangeL > 0) {
            drawYAxisLabels(canvas, area, true, leftMinY, leftMaxY, rangeL, 4, colorForMetric(leftMetric));
            drawMetricCurve(canvas, area, leftMetric, leftMinY, leftMaxY, colorForMetric(leftMetric));
        }

        if (rightMetric != null && rangeR > 0) {
            drawYAxisLabels(canvas, area, false, rightMinY, rightMaxY, rangeR, 4, colorForMetric(rightMetric));
            drawMetricCurve(canvas, area, rightMetric, rightMinY, rightMaxY, colorForMetric(rightMetric));
        }

        if (isCursorVisible && cursorTimeOffsetSec >= 0) {
            float cx;
            if (compressGaps && !segments.isEmpty()) {
                long realMs = startTimeMs + (long)(cursorTimeOffsetSec * 1000);
                cx = getVirtualX(realMs);
            } else {
                cx = margin + cursorTimeOffsetSec / (totalDurationMs / 1000f) * w * scaleX + translateX;
            }
            if (cx >= margin && cx <= margin + w) {
                canvas.drawLine(cx, area.top, cx, area.bottom, cursorPaint);
            }
        }

        if (tooltipSample != null && isCursorVisible) drawTooltip(canvas);

        drawTimeLabels(canvas, area);   // this updates visibleStartTimeMs/visibleEndTimeMs

        // Record visible samples (optional)
        lastDrawnSamples.clear();
        if (allSamples != null && !allSamples.isEmpty()) {
            float leftEdge = margin - translateX - 1f;
            float rightEdge = margin + w - translateX + 1f;
            for (RecordSample s : allSamples) {
                float x;
                if (compressGaps && !segments.isEmpty()) {
                    x = getVirtualX(s.timestampUtcMillis);
                } else {
                    x = margin + (s.timestampUtcMillis - startTimeMs) / (float) totalDurationMs
                            * w * scaleX + translateX;
                }
                if (x >= leftEdge && x <= rightEdge) {
                    lastDrawnSamples.add(s);
                }
            }
        }

        // === Stable callback after drawing ===
        if (stableRunnable != null) {
            stableHandler.removeCallbacks(stableRunnable);
        }
        stableRunnable = () -> {
            if (rangeListener != null && visibleStartTimeMs > 0 && visibleEndTimeMs > visibleStartTimeMs) {
                rangeListener.onVisibleRangeChanged(visibleStartTimeMs, visibleEndTimeMs);
            }
        };
        stableHandler.postDelayed(stableRunnable, STABLE_DELAY_MS);
    }

    // ========== PUBLIC GETTERS FOR TRANSFORMATION VALUES ==========

    public float getScaleX() { return scaleX; }
    public int getMargin() { return margin; }

    /**
     * Returns the virtual X coordinate for a given real timestamp, using the current
     * compression segments, zoom, and pan. This is the same logic used for drawing.
     */
    public float computeVirtualX(long timestampMs) {
        if (compressGaps && !segments.isEmpty()) {
            return getVirtualX(timestampMs);
        } else {
            return margin + (timestampMs - startTimeMs) / (float) totalDurationMs
                    * getContentWidth() * scaleX + translateX;
        }
    }

    /**
     * Makes getVirtualX public so it can be used externally.
     */
    public float getVirtualX(long timestampMs) {
        if (segments.isEmpty()) return margin;
        for (Segment seg : segments) {
            if (timestampMs >= seg.startTimeMs && timestampMs <= seg.endTimeMs) {
                double progress = (timestampMs - seg.startTimeMs) / (double) seg.durationMs;
                double virtualTime = seg.virtualStartTimeSec + progress * (seg.durationMs / 1000.0);
                return margin + (float)(virtualTime / (totalVirtualDurationMs / 1000.0)) * getContentWidth() * scaleX + translateX;
            }
        }
        return margin + (float)((timestampMs - startTimeMs) / (double) totalDurationMs) * getContentWidth() * scaleX + translateX;
    }

    // ========== INTERNAL DRAWING HELPERS ==========

    private void drawGridLines(Canvas canvas, RectF area, int chartHeight) {
        gridPaint.setStrokeWidth(1.5f);
        gridPaint.setColor(isSystemDark(getContext()) ? 0x55FFFFFF : 0x55000000);
        for (int i = 0; i <= 4; i++) {
            float y = area.top + chartHeight * i / 5f;
            canvas.drawLine(area.left, y, area.right, y, gridPaint);
        }
        gridPaint.setStrokeWidth(1f);
        gridPaint.setColor(isSystemDark(getContext()) ? 0x33FFFFFF : 0x33000000);
    }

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

    private void drawMetricCurve(Canvas canvas, RectF area, Metric metric,
                                 float minVal, float maxVal, int color) {
        if (area.height() <= 0 || maxVal == minVal) return;

        linePaint.setStrokeWidth(4f);
        linePaint.setColor(color);
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setStrokeJoin(Paint.Join.ROUND);

        Paint pointPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        pointPaint.setColor(color);
        pointPaint.setStyle(Paint.Style.FILL);
        float pointRadius = 3.5f;

        Path linePath = new Path();
        boolean started = false;
        long lastTimestamp = -1;

        for (RecordSample s : allSamples) {
            if (s.timestampUtcMillis < startTimeMs || s.timestampUtcMillis > endTimeMs) continue;

            float x;
            if (compressGaps && !segments.isEmpty()) {
                x = getVirtualX(s.timestampUtcMillis);
            } else {
                x = area.left + (s.timestampUtcMillis - startTimeMs) / (float) totalDurationMs
                        * area.width() * scaleX + translateX;
            }
            if (x < area.left - 10 || x > area.right + 10) continue;

            boolean gap = false;
            if (lastTimestamp > 0 && (s.timestampUtcMillis - lastTimestamp) > GAP_THRESHOLD_MS) {
                gap = true;
            }

            float val = getMetricValue(metric, s);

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

            canvas.drawCircle(x, y, pointRadius, pointPaint);

            if (gap) started = false;

            if (!started) {
                linePath.moveTo(x, y);
                started = true;
            } else {
                linePath.lineTo(x, y);
            }

            lastTimestamp = s.timestampUtcMillis;
        }

        if (started) {
            canvas.drawPath(linePath, linePaint);
        }
    }

    private void drawTimeLabels(Canvas canvas, RectF area) {
        if (allSamples == null || allSamples.isEmpty()) return;

        if (compressGaps && !segments.isEmpty()) {
            drawCompressedTimeLabels(canvas, area);
        } else {
            drawNormalTimeLabels(canvas, area);
        }
    }

    private void drawNormalTimeLabels(Canvas canvas, RectF area) {
        long visibleStartMs = startTimeMs + (long)( -translateX / (getContentWidth() * scaleX) * totalDurationMs );
        long visibleEndMs   = startTimeMs + (long)( ( -translateX + getContentWidth()) / (getContentWidth() * scaleX) * totalDurationMs );
        if (visibleEndMs > endTimeMs) visibleEndMs = endTimeMs;
        if (visibleStartMs < startTimeMs) visibleStartMs = startTimeMs;
        long visibleDurationMs = visibleEndMs - visibleStartMs;
        if (visibleDurationMs <= 0) return;

        // Store the visible time range for external use
        visibleStartTimeMs = visibleStartMs;
        visibleEndTimeMs = visibleEndMs;

        long intervalMs;
        if (visibleDurationMs < 2 * 60_000)           intervalMs = 10_000;
        else if (visibleDurationMs < 10 * 60_000)      intervalMs = 30_000;
        else if (visibleDurationMs < 60 * 60_000)      intervalMs = 60_000;
        else                                           intervalMs = 5 * 60_000;

        long firstTick = ((visibleStartMs + intervalMs - 1) / intervalMs) * intervalMs;

        SimpleDateFormat wallClockFmt = new SimpleDateFormat("HH:mm:ss", Locale.US);

        float labelY = area.bottom + dp(20);
        textPaint.setTextSize(sp(13));
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);

        float lastRightEdge = -Float.MAX_VALUE;
        float minGap = dp(8);
        float pad = dp(4);

        for (long t = firstTick; t <= visibleEndMs; t += intervalMs) {
            float x = area.left + (t - startTimeMs) / (float) totalDurationMs * getContentWidth() * scaleX + translateX;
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

            float textW = textPaint.measureText(text);
            float leftEdge = x - textW / 2f - pad;
            float rightEdge = x + textW / 2f + pad;

            if (leftEdge > lastRightEdge + minGap) {
                float textH = textPaint.getTextSize();
                canvas.drawRect(leftEdge, labelY - textH - 2, rightEdge, labelY + 2, labelBgPaint);
                textPaint.setColor(isSystemDark(getContext()) ? Color.LTGRAY : Color.DKGRAY);
                canvas.drawText(text, x, labelY, textPaint);
                lastRightEdge = rightEdge;
            }
        }
        textPaint.setFakeBoldText(false);
    }

    private void drawCompressedTimeLabels(Canvas canvas, RectF area) {
        if (segments.isEmpty()) return;

        float labelY = area.bottom + dp(20);
        textPaint.setTextSize(sp(13));
        textPaint.setFakeBoldText(true);
        textPaint.setTextAlign(Paint.Align.CENTER);

        Paint segLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        segLinePaint.setColor(textPaint.getColor());
        segLinePaint.setStrokeWidth(3f);
        segLinePaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{12, 6}, 0));

        float lastRightEdge = -Float.MAX_VALUE;
        float minGap = dp(8);
        float pad = dp(4);

        // Determine the overall visible real timestamp range (min and max of visible labels)
        long overallMin = Long.MAX_VALUE;
        long overallMax = Long.MIN_VALUE;

        for (int i = 0; i < segments.size(); i++) {
            Segment seg = segments.get(i);

            if (i > 0) {
                float x = getVirtualX(seg.startTimeMs);
                canvas.drawLine(x, area.top, x, area.bottom, segLinePaint);
            }

            long segDuration = seg.durationMs;
            if (segDuration == 0) segDuration = 1;
            float startX = getVirtualX(seg.startTimeMs);
            float endX   = getVirtualX(seg.endTimeMs);
            float segWidth = endX - startX;
            if (segWidth <= 0) segWidth = 1;

            long intervalMs;
            if (segDuration < 2 * 60_000)           intervalMs = 10_000;
            else if (segDuration < 10 * 60_000)      intervalMs = 30_000;
            else if (segDuration < 60 * 60_000)      intervalMs = 60_000;
            else                                      intervalMs = 5 * 60_000;

            float approxLabelWidth = textPaint.measureText("00:00:00") + pad * 2;
            int maxLabels = (int)(segWidth / (approxLabelWidth + minGap));
            if (maxLabels < 2) maxLabels = 2;
            long minInterval = segDuration / maxLabels;
            if (intervalMs < minInterval) intervalMs = minInterval;

            long firstTick = ((seg.startTimeMs + intervalMs - 1) / intervalMs) * intervalMs;

            for (long t = firstTick; t <= seg.endTimeMs; t += intervalMs) {
                float x = getVirtualX(t);
                if (x < area.left || x > area.right) continue;

                if (t < overallMin) overallMin = t;
                if (t > overallMax) overallMax = t;

                String text;
                if (showElapsed) {
                    long elapsed = t - startTimeMs;
                    text = formatElapsedTime(elapsed);
                } else {
                    text = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(t));
                }

                float textW = textPaint.measureText(text);
                float leftEdge = x - textW / 2f - pad;
                float rightEdge = x + textW / 2f + pad;

                if (leftEdge > lastRightEdge + minGap) {
                    float textH = textPaint.getTextSize();
                    canvas.drawRect(leftEdge, labelY - textH - 2, rightEdge, labelY + 2, labelBgPaint);
                    textPaint.setColor(isSystemDark(getContext()) ? Color.LTGRAY : Color.DKGRAY);
                    canvas.drawText(text, x, labelY, textPaint);
                    lastRightEdge = rightEdge;
                }
            }
        }

        // Store the visible time range based on the labels drawn
        if (overallMin != Long.MAX_VALUE && overallMax != Long.MIN_VALUE) {
            visibleStartTimeMs = overallMin;
            visibleEndTimeMs = overallMax;
        }

        textPaint.setFakeBoldText(false);
    }

    private void drawLabel(Canvas canvas, String text, float x, float y) {
        float textW = textPaint.measureText(text);
        float textH = textPaint.getTextSize();
        float leftEdge = x - textW / 2f - 4;
        float rightEdge = x + textW / 2f + 4;
        canvas.drawRect(leftEdge, y - textH - 2, rightEdge, y + 2, labelBgPaint);
        textPaint.setColor(isSystemDark(getContext()) ? Color.LTGRAY : Color.DKGRAY);
        canvas.drawText(text, x, y, textPaint);
    }

    private String formatElapsedTime(long ms) {
        long hh = TimeUnit.MILLISECONDS.toHours(ms);
        long mm = TimeUnit.MILLISECONDS.toMinutes(ms) % 60;
        long ss = TimeUnit.MILLISECONDS.toSeconds(ms) % 60;
        return hh > 0 ? String.format("%d:%02d:%02d", hh, mm, ss) : String.format("%d:%02d", mm, ss);
    }

    private void drawTooltip(Canvas canvas) {
        if (tooltipSample == null) return;

        float cx;
        if (compressGaps && !segments.isEmpty()) {
            cx = getVirtualX(tooltipSample.timestampUtcMillis);
        } else {
            cx = margin + cursorTimeOffsetSec / (totalDurationMs / 1000f) * getContentWidth() * scaleX + translateX;
        }
        if (cx < margin || cx > margin + getContentWidth()) return;

        List<String> lines = new ArrayList<>();
        for (Metric m : Metric.values()) {
            String val = formatMetricValue(m, tooltipSample);
            if (val != null && !val.isEmpty()) lines.add(val);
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

        tooltipBgPaint.setColor(isSystemDark(getContext()) ? 0xAA424242 : 0xAAE0E0E0);
        canvas.drawRoundRect(boxX, boxY, boxX + boxW, boxY + boxH, 12, 12, tooltipBgPaint);

        textPaint.setColor(isSystemDark(getContext()) ? Color.WHITE : Color.BLACK);
        for (int i = 0; i < lines.size(); i++) {
            canvas.drawText(lines.get(i), boxX + pad, boxY + pad + lineH * (i + 1) - dp(4), textPaint);
        }
        textPaint.setFakeBoldText(false);
        textPaint.setTextSize(sp(12));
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

    private int colorForMetric(Metric m) {
        boolean dark = isSystemDark(getContext());
        switch (m) {
            case HR:       return dark ? 0xFF76A9FF : 0xFF1976D2;
            case SPEED:    return dark ? 0xFF76DDFF : 0xFF0097A7;
            case HRV:      return dark ? 0xFF76DDFF : 0xFF0097A7;
            case ALT:      return dark ? 0xFF81C784 : 0xFF388E3C;
            case DISTANCE: return dark ? 0xFFFFB74D : 0xFFF57C00;
            default:       return 0xFFFFFFFF;
        }
    }

    // ----- Segment building methods -----

    private static class Segment {
        List<RecordSample> samples;
        long startTimeMs;
        long endTimeMs;
        long durationMs;
        double virtualStartTimeSec;
    }

    private void buildSegments() {
        segments.clear();
        totalVirtualDurationMs = 0;
        if (allSamples == null || allSamples.isEmpty()) return;

        long lastTs = -1;
        Segment currentSegment = null;

        for (RecordSample s : allSamples) {
            if (lastTs > 0 && s.timestampUtcMillis - lastTs > GAP_THRESHOLD_MS) {
                if (currentSegment != null && !currentSegment.samples.isEmpty()) {
                    currentSegment.durationMs = currentSegment.endTimeMs - currentSegment.startTimeMs;
                    if (currentSegment.durationMs == 0) currentSegment.durationMs = 1;
                    segments.add(currentSegment);
                }
                currentSegment = null;
            }
            if (currentSegment == null) {
                currentSegment = new Segment();
                currentSegment.samples = new ArrayList<>();
                currentSegment.startTimeMs = s.timestampUtcMillis;
                currentSegment.endTimeMs = s.timestampUtcMillis;
            }
            currentSegment.samples.add(s);
            currentSegment.endTimeMs = s.timestampUtcMillis;
            lastTs = s.timestampUtcMillis;
        }
        if (currentSegment != null && !currentSegment.samples.isEmpty()) {
            currentSegment.durationMs = currentSegment.endTimeMs - currentSegment.startTimeMs;
            if (currentSegment.durationMs == 0) currentSegment.durationMs = 1;
            segments.add(currentSegment);
        }

        long virtualOffsetMs = 0;
        for (Segment seg : segments) {
            seg.virtualStartTimeSec = virtualOffsetMs / 1000.0;
            virtualOffsetMs += seg.durationMs + SEGMENT_GAP_VIRTUAL_MS;
        }
        totalVirtualDurationMs = virtualOffsetMs - SEGMENT_GAP_VIRTUAL_MS;
        if (totalVirtualDurationMs < 1) totalVirtualDurationMs = 1;
    }

    // ========== EXISTING getRealTimestampFromVirtual ==========

    public long getRealTimestampFromVirtual(float virtualX) {
        if (segments.isEmpty()) return startTimeMs;
        float contentX = virtualX - margin - translateX;
        double virtualTimeSec = (contentX / (getContentWidth() * scaleX)) * (totalVirtualDurationMs / 1000.0);

        for (Segment seg : segments) {
            double segStart = seg.virtualStartTimeSec;
            double segEnd = segStart + seg.durationMs / 1000.0;
            if (virtualTimeSec >= segStart && virtualTimeSec <= segEnd) {
                double progress = (virtualTimeSec - segStart) / (seg.durationMs / 1000.0);
                return seg.startTimeMs + (long)(progress * seg.durationMs);
            }
        }

        Segment first = segments.get(0);
        Segment last = segments.get(segments.size() - 1);
        if (virtualTimeSec < first.virtualStartTimeSec) {
            return first.startTimeMs;
        } else if (virtualTimeSec > last.virtualStartTimeSec + last.durationMs / 1000.0) {
            return last.endTimeMs;
        } else {
            long bestTs = 0;
            double bestDiff = Double.MAX_VALUE;
            for (Segment seg : segments) {
                double segS = seg.virtualStartTimeSec;
                double segE = segS + seg.durationMs / 1000.0;
                double diffS = Math.abs(virtualTimeSec - segS);
                if (diffS < bestDiff) { bestDiff = diffS; bestTs = seg.startTimeMs; }
                double diffE = Math.abs(virtualTimeSec - segE);
                if (diffE < bestDiff) { bestDiff = diffE; bestTs = seg.endTimeMs; }
            }
            return bestTs != 0 ? bestTs : startTimeMs;
        }
    }

    // ========== DIMENSION HELPERS ==========

    private int dp(int px) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, px, getResources().getDisplayMetrics());
    }

    private int sp(int sp) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, getResources().getDisplayMetrics());
    }

    public List<Metric> getActiveMetrics() {
        return new ArrayList<>(activeMetrics);
    }

    private float getMetricValue(Metric m, RecordSample s) {
        switch (m) {
            case HR:       return s.heartRate;
            case SPEED:    return s.speedKmh;
            case HRV:      return Math.min(s.rmssd, 200);
            case ALT:      return (float) s.altitude;
            case DISTANCE: return s.distanceKm;
            default:       return 0;
        }
    }

    // Debounced visible-range listener
    private OnVisibleRangeChangedListener rangeListener;
    private final android.os.Handler debounceHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable debounceRunnable;

    public interface OnVisibleRangeChangedListener {
        void onVisibleRangeChanged(long startMs, long endMs);
    }

    public void setOnVisibleRangeChangedListener(OnVisibleRangeChangedListener listener) {
        this.rangeListener = listener;
    }

    private void notifyVisibleRange() {
        if (rangeListener == null) return;
        // Compute using getRealTimestampFromVirtual on pixel edges
        float leftPixel = margin - translateX;
        float rightPixel = margin + getContentWidth() - translateX;
        long start = getRealTimestampFromVirtual(leftPixel);
        long end = getRealTimestampFromVirtual(rightPixel);
        if (start < startTimeMs) start = startTimeMs;
        if (end > endTimeMs) end = endTimeMs;
        if (start >= end) return;
        rangeListener.onVisibleRangeChanged(start, end);
    }

    public long getVisibleStartTimeMs() { return visibleStartTimeMs; }
    public long getVisibleEndTimeMs() { return visibleEndTimeMs; }
}