package org.ojrandom.paiesque.recording;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;

import androidx.appcompat.widget.AppCompatTextView;

public class OutlinedTextView extends AppCompatTextView {

    private int outlineColor = 0xFFFFFFFF;   // white default
    private float outlineWidth = 2.5f;       // dp converted to pixels in init
    private Paint strokePaint;
    private Paint fillPaint;

    public OutlinedTextView(Context context) {
        super(context);
        init();
    }

    public OutlinedTextView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public OutlinedTextView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // Match the large HR style exactly
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 72);
        setTypeface(getTypeface(), Typeface.BOLD);
        setGravity(android.view.Gravity.CENTER_HORIZONTAL);

        // Prepare the stroke paint
        strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(dpToPx(getContext(), outlineWidth));

        // Fill paint will be set per draw
        fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    }

    public void setOutlineColor(int color) {
        this.outlineColor = color;
        invalidate();
    }

    public void setOutlineWidthDp(float widthDp) {
        this.outlineWidth = widthDp;
        strokePaint.setStrokeWidth(dpToPx(getContext(), widthDp));
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        CharSequence text = getText();
        if (text == null || text.length() == 0) return;

        // Setup paints for current text
        strokePaint.setColor(outlineColor);
        fillPaint.setColor(getCurrentTextColor());
        fillPaint.setTextSize(getTextSize());
        fillPaint.setTypeface(getTypeface());

        // Get layout (handles text alignment)
        android.text.Layout layout = getLayout();
        if (layout == null) return;

        // Draw each line with stroke then fill
        int saveCount = canvas.save();
        canvas.translate(getPaddingLeft(), getPaddingTop());

        for (int i = 0; i < layout.getLineCount(); i++) {
            float lineLeft = layout.getLineLeft(i);
            int lineBaseline = layout.getLineBaseline(i);

            // Stroke
            strokePaint.setTextSize(getTextSize());
            strokePaint.setTypeface(getTypeface());
            canvas.drawText(text.toString(), lineLeft, lineBaseline, strokePaint);

            // Fill
            canvas.drawText(text.toString(), lineLeft, lineBaseline, fillPaint);
        }

        canvas.restoreToCount(saveCount);
    }

    private static int dpToPx(Context context, float dp) {
        return Math.round(context.getResources().getDisplayMetrics().density * dp);
    }
}