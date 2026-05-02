package org.ojrandom.paiesque.recording;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import androidx.core.content.ContextCompat;

import org.ojrandom.paiesque.R;

public class ZoneIndicatorView extends View {

    private float thresholdBpm = 60f;   // left edge
    private float ltBpm = 140f;         // lactate threshold
    private float hrMax = 190f;
    private float currentHr = 60f;

    private final Paint zonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint indicatorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int barHeight = 20; // dp

    private int colorLow;
    private int colorModerate;
    private int colorHigh;
    private int colorLine;
    private int colorText;
    private int colorIndicator;

    public ZoneIndicatorView(Context context) {
        super(context);
        init(context);
    }

    public ZoneIndicatorView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        colorLow = ContextCompat.getColor(context, R.color.green);
        colorModerate = ContextCompat.getColor(context, R.color.average_yellow);
        colorHigh = ContextCompat.getColor(context, R.color.high_red);
        colorLine = Color.argb(180, 255, 255, 255);  // semi-transparent white boundaries
        colorText = ContextCompat.getColor(context, R.color.text_secondary);
        colorIndicator = Color.WHITE;                 // bright white for the marker

        barHeight = dpToPx(context, 20);
        textPaint.setColor(colorText);
        textPaint.setTextSize(dpToPx(context, 10));
        textPaint.setTextAlign(Paint.Align.CENTER);

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(dpToPx(context, 2));
        linePaint.setColor(colorLine);

        // Indicator is a thick line + a small triangle on top
        indicatorPaint.setStyle(Paint.Style.STROKE);
        indicatorPaint.setStrokeWidth(dpToPx(context, 8));   // thicker line for visibility
        indicatorPaint.setColor(colorIndicator);
    }

    public void setParams(float thresholdBpm, float ltBpm, float hrMax, float currentHr) {
        this.thresholdBpm = thresholdBpm;
        this.ltBpm = ltBpm;
        this.hrMax = hrMax;
        this.currentHr = currentHr;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int h = barHeight + dpToPx(getContext(), 30); // room for LT label and larger triangle
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);

        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        int left = getPaddingLeft();
        int top = getPaddingTop() + dpToPx(getContext(), 6);
        int barTop = top + dpToPx(getContext(), 6);
        int barBottom = barTop + barHeight;

        float range = hrMax - thresholdBpm;
        if (range <= 0f) return;

        // --- draw colored zones ---
        float lowEndX   = left + (0.85f * ltBpm - thresholdBpm) / range * w;
        float modEndX   = left + (1.05f * ltBpm - thresholdBpm) / range * w;

        zonePaint.setStyle(Paint.Style.FILL);
        zonePaint.setColor(colorLow);
        canvas.drawRect(left, barTop, lowEndX, barBottom, zonePaint);
        zonePaint.setColor(colorModerate);
        canvas.drawRect(lowEndX, barTop, modEndX, barBottom, zonePaint);
        zonePaint.setColor(colorHigh);
        canvas.drawRect(modEndX, barTop, left + w, barBottom, zonePaint);

        // --- zone boundaries ---
        canvas.drawLine(lowEndX, barTop, lowEndX, barBottom, linePaint);
        canvas.drawLine(modEndX, barTop, modEndX, barBottom, linePaint);

        // --- LT marker ---
        float ltX = left + (ltBpm - thresholdBpm) / range * w;
        linePaint.setStrokeWidth(dpToPx(getContext(), 3));
        canvas.drawLine(ltX, barTop, ltX, barBottom, linePaint);
        linePaint.setStrokeWidth(dpToPx(getContext(), 2));
        canvas.drawText("LT", ltX, barTop - dpToPx(getContext(), 2), textPaint);

        // --- current HR indicator (thick vertical line + upward triangle) ---
        float currentX = left + (currentHr - thresholdBpm) / range * w;
        currentX = Math.max(left, Math.min(left + w, currentX));

        // Thick vertical line through the bar
        indicatorPaint.setStyle(Paint.Style.STROKE);
        indicatorPaint.setStrokeWidth(dpToPx(getContext(), 8));   // strong line
        canvas.drawLine(currentX, barTop, currentX, barBottom, indicatorPaint);

        // Small upward triangle on top of the bar (bigger than before)
        indicatorPaint.setStyle(Paint.Style.FILL);
        float triSize = dpToPx(getContext(), 14);   // was 8dp, now larger
        Path triPath = createTrianglePath(currentX, barTop - triSize, triSize);
        canvas.drawPath(triPath, indicatorPaint);
    }

    private Path createTrianglePath(float x, float y, float size) {
        Path path = new Path();
        path.moveTo(x, y);                         // top point
        path.lineTo(x - size, y + size);          // bottom left
        path.lineTo(x + size, y + size);          // bottom right
        path.close();
        return path;
    }

    private int dpToPx(Context context, int dp) {
        float density = context.getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }
}