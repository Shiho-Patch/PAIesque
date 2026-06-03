package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

import org.ojrandom.paiesque.logging.AppLogger;

import java.util.Locale;

public class ChartView extends View {

    private ChartCanvasRenderer renderer;
    private ChartViewController controller;

    // Current viewport: x-scale (1 = fit width) and x-translation (pixels)
    private float scaleX = 1f;
    private float translateX = 0f;
    private float minScale = 1f;

    // Pan and tap detectors
    private GestureDetector panDetector;
    private GestureDetector tapDetector;

    // Pinch state
    private boolean isPinching = false;
    private int   startTargetDays;
    private float startSpan;                // initial distance between fingers
    private float currentSpan;              // current distance during pinch

    // Logical content dimensions
    private int contentWidth;
    private int contentHeight;

    public ChartView(Context context, ChartViewController controller) {
        super(context);
        this.controller = controller;
        setClickable(true);

        panDetector = new GestureDetector(context, new PanListener());
        tapDetector = new GestureDetector(context, new TapListener());

        setOnTouchListener((v, event) -> {
            v.getParent().requestDisallowInterceptTouchEvent(true);
            handlePinch(event);
            panDetector.onTouchEvent(event);
            tapDetector.onTouchEvent(event);
            return true;
        });
    }

    // ---------- Manual pinch‑to‑zoom ----------

    // ---------- Manual pinch‑to‑zoom ----------

    private void handlePinch(MotionEvent event) {
        int action = event.getActionMasked();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                // First finger down – not yet pinching
                isPinching = false;
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                // Second finger down → start pinch
                if (event.getPointerCount() == 2) {
                    isPinching = true;
                    startTargetDays = controller.getTargetVisibleDays();
                    startSpan = fingerDistance(event);
                    currentSpan = startSpan;
                }
                break;

            case MotionEvent.ACTION_MOVE:
                if (isPinching && event.getPointerCount() == 2) {
                    currentSpan = fingerDistance(event);
                    // We no longer apply a temporary matrix scale.
                    // The chart remains static until the pinch ends.
                }
                break;

            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_UP:
                if (isPinching) {
                    isPinching = false;
                    // Compute final target days
                    float finalScale = currentSpan / startSpan;
                    int finalTargetDays = Math.round(startTargetDays / finalScale);
                    int maxDays = controller.getAllDatesCount();
                    finalTargetDays = Math.max(7, Math.min(maxDays, finalTargetDays));

                    AppLogger.d("ChartDebug", String.format(Locale.US,
                            "handlePinch end: finalTargetDays=%d (was %d), spanRatio=%.2f",
                            finalTargetDays, startTargetDays, finalScale));

                    if (finalTargetDays != startTargetDays) {
                        controller.onZoomChanged(finalTargetDays);
                    }
                    // Matrix will be reset by the subsequent setRenderer(resetViewport=true)
                }
                break;
        }
    }

    private float fingerDistance(MotionEvent event) {
        if (event.getPointerCount() < 2) return 0;
        float x0 = event.getX(0);
        float y0 = event.getY(0);
        float x1 = event.getX(1);
        float y1 = event.getY(1);
        return (float) Math.sqrt(Math.pow(x1 - x0, 2) + Math.pow(y1 - y0, 2));
    }

    // ---------- Public setter ----------

    public void setRenderer(ChartCanvasRenderer renderer, int contentWidth, int contentHeight,
                            boolean resetViewport) {
        this.renderer = renderer;
        this.contentWidth = contentWidth;
        this.contentHeight = contentHeight;
        if (resetViewport) {
            scaleX = getWidth() / (float) contentWidth;
            translateX = 0f;
            minScale = scaleX;
            constrainViewport();
        }
        invalidate();
    }

    // ---------- Drawing ----------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (renderer == null) return;
        canvas.save();
        Matrix matrix = new Matrix();
        matrix.postTranslate(translateX, 0);
        matrix.postScale(scaleX, 1f, 0, 0);
        canvas.concat(matrix);
        renderer.draw(canvas, matrix);
        canvas.restore();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (contentWidth > 0 && renderer != null) {
            minScale = w / (float) contentWidth;
            scaleX = Math.max(minScale, scaleX);
            constrainViewport();
            invalidate();
        }
    }

    // ---------- Pan ----------

    private class PanListener extends GestureDetector.SimpleOnGestureListener {

        private float accumulatedDayShift = 0f;   // fractional days from scroll motion

        @Override
        public boolean onDown(MotionEvent e) {
            accumulatedDayShift = 0f;   // reset on new touch
            return true;
        }

        @Override
        public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
            if (isPinching) return false;

            int currentTargetDays = controller.getTargetVisibleDays();
            if (currentTargetDays <= 0) return false;

            float daysPerPixel = (float) currentTargetDays / getWidth();
            accumulatedDayShift += distanceX * daysPerPixel;   // accumulate fractional shift

            // Apply whole‑day shifts
            int wholeShift = (int) Math.floor(Math.abs(accumulatedDayShift));
            if (wholeShift > 0) {
                int direction = (accumulatedDayShift > 0) ? 1 : -1;
                accumulatedDayShift -= wholeShift * direction;   // remove applied shift
                controller.shiftVisibleWindow(wholeShift * direction);
            }
            return true;
        }
    }

    // ---------- Double‑tap reset ----------

    private class TapListener extends GestureDetector.SimpleOnGestureListener {
        @Override
        public boolean onDoubleTap(MotionEvent e) {
            controller.resetToLast28Days();
            return true;
        }
    }

    private void constrainViewport() {
        if (contentWidth <= 0) return;
        float viewWidth = getWidth();
        float maxTrans = 0;
        float minTrans = viewWidth - contentWidth * scaleX;
        translateX = Math.max(minTrans, Math.min(maxTrans, translateX));
    }

    public void resetView() { controller.resetToLast28Days(); }
}