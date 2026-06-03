package org.ojrandom.paiesque.chart;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

public class ChartView extends View {

    private ChartCanvasRenderer renderer;
    private ChartViewController controller;

    // Current viewport: x-scale (1 = fit width) and x-translation (pixels)
    private float scaleX = 1f;
    private float translateX = 0f;
    private float minScale = 1f;

    // Tap detector (for double‑tap reset)
    private GestureDetector tapDetector;

    // Pinch state
    private boolean isPinching = false;
    private int   startTargetDays;
    private float startSpan;
    private float currentSpan;

    // Pan direction detection (direct touch handling)
    private float downX, downY;
    private boolean isDirectionDecided = false;
    private boolean isHorizontalPan = false;
    private float lastPanX;           // for accumulating daily shifts
    private float accumulatedDayShift = 0f;
    private int touchSlop;

    // Logical content dimensions
    private int contentWidth;
    private int contentHeight;

    public ChartView(Context context, ChartViewController controller) {
        super(context);
        this.controller = controller;
        setClickable(true);

        tapDetector = new GestureDetector(context, new TapListener());
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();

        setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getX();
                    downY = event.getY();
                    lastPanX = downX;
                    isDirectionDecided = false;
                    isHorizontalPan = false;
                    accumulatedDayShift = 0f;
                    // Allow parent to intercept (vertical scroll may start)
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    break;

                case MotionEvent.ACTION_MOVE:
                    if (isPinching) {
                        // Pinch is always horizontal – block parent
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        break;
                    }

                    if (!isDirectionDecided) {
                        float dx = Math.abs(event.getX() - downX);
                        float dy = Math.abs(event.getY() - downY);
                        // Decide direction after exceeding touch slop
                        if (dx > touchSlop || dy > touchSlop) {
                            if (dx > dy) {
                                isHorizontalPan = true;
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            }
                            isDirectionDecided = true;
                        }
                    }

                    if (isHorizontalPan) {
                        float currentX = event.getX();
                        float distanceX = lastPanX - currentX;   // positive = drag left, shift window forward
                        lastPanX = currentX;

                        int currentTargetDays = controller.getTargetVisibleDays();
                        if (currentTargetDays > 0) {
                            float daysPerPixel = (float) currentTargetDays / getWidth();
                            accumulatedDayShift += distanceX * daysPerPixel;

                            // Apply whole‑day shifts
                            int wholeShift = (int) Math.floor(Math.abs(accumulatedDayShift));
                            if (wholeShift > 0) {
                                int direction = (accumulatedDayShift > 0) ? 1 : -1;
                                accumulatedDayShift -= wholeShift * direction;
                                controller.shiftVisibleWindow(wholeShift * direction);
                            }
                        }
                    }
                    break;

                case MotionEvent.ACTION_POINTER_DOWN:
                    // Second finger down – start pinch
                    if (event.getPointerCount() == 2) {
                        isPinching = true;
                        isHorizontalPan = false;
                        v.getParent().requestDisallowInterceptTouchEvent(true);
                        startTargetDays = controller.getTargetVisibleDays();
                        startSpan = fingerDistance(event);
                        currentSpan = startSpan;
                    }
                    break;

                case MotionEvent.ACTION_POINTER_UP:
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (isPinching) {
                        isPinching = false;
                        float finalScale = currentSpan / startSpan;
                        int finalTargetDays = Math.round(startTargetDays / finalScale);
                        int maxDays = controller.getAllDatesCount();
                        finalTargetDays = Math.max(7, Math.min(maxDays, finalTargetDays));
                        if (finalTargetDays != startTargetDays) {
                            controller.onZoomChanged(finalTargetDays);
                        } else {
                            // No change – reset matrix (if needed, but setRenderer will be called)
                            scaleX = 1f;
                            translateX = 0;
                            invalidate();
                        }
                    }
                    isHorizontalPan = false;
                    isDirectionDecided = false;
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                    break;
            }

            // Always pass events to the pinch handler and tap detector
            handlePinch(event);
            tapDetector.onTouchEvent(event);
            return true;
        });
    }

    // ---------- Manual pinch‑to‑zoom (only tracks span, no visual scaling) ----------
    private void handlePinch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2) {
            isPinching = true;
            startTargetDays = controller.getTargetVisibleDays();
            startSpan = fingerDistance(event);
            currentSpan = startSpan;
        } else if (action == MotionEvent.ACTION_MOVE && isPinching && event.getPointerCount() == 2) {
            currentSpan = fingerDistance(event);
        }
    }

    private float fingerDistance(MotionEvent event) {
        if (event.getPointerCount() < 2) return 0;
        float x0 = event.getX(0), y0 = event.getY(0);
        float x1 = event.getX(1), y1 = event.getY(1);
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