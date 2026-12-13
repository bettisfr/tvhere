package it.tvhere.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import it.tvhere.app.R;

/** A thin rounded bar showing how much of a program has gone by. */
public final class ProgressLine extends View {
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float fraction;

    public ProgressLine(Context context) {
        super(context);
        track.setColor(context.getColor(R.color.tv_subtle));
        fill.setColor(context.getColor(R.color.tv_accent));
    }

    /** Sets the part gone by, from 0 to 1. */
    public void setFraction(float value) {
        fraction = Math.max(0, Math.min(1, value));
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int height = Math.round(4 * getResources().getDisplayMetrics().density);
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), height);
    }

    @Override protected void onDraw(Canvas canvas) {
        float radius = getHeight() / 2f;
        box.set(0, 0, getWidth(), getHeight());
        canvas.drawRoundRect(box, radius, radius, track);
        if (fraction <= 0) return;
        box.set(0, 0, Math.max(getHeight(), getWidth() * fraction), getHeight());
        canvas.drawRoundRect(box, radius, radius, fill);
    }
}
