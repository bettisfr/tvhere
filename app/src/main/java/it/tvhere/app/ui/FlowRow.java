package it.tvhere.app.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/** Lays its children out left to right, wrapping onto new lines, with a fixed gap between them. */
public final class FlowRow extends ViewGroup {
    private final int gap;

    public FlowRow(Context context, AttributeSet attributes) {
        super(context, attributes);
        gap = Math.round(8 * context.getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec) - getPaddingLeft() - getPaddingRight();
        int x = 0;
        int y = 0;
        int line = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            child.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST), MeasureSpec.UNSPECIFIED);
            if (x > 0 && x + child.getMeasuredWidth() > width) {
                x = 0;
                y += line + gap;
                line = 0;
            }
            x += child.getMeasuredWidth() + gap;
            line = Math.max(line, child.getMeasuredHeight());
        }
        setMeasuredDimension(MeasureSpec.getSize(widthSpec),
                resolveSize(y + line + getPaddingTop() + getPaddingBottom(), heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int width = right - left - getPaddingLeft() - getPaddingRight();
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int x = 0;
        int y = getPaddingTop();
        int line = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            int w = child.getMeasuredWidth();
            int h = child.getMeasuredHeight();
            if (x > 0 && x + w > width) {
                x = 0;
                y += line + gap;
                line = 0;
            }
            int start = rtl ? right - left - getPaddingRight() - x - w : getPaddingLeft() + x;
            child.layout(start, y, start + w, y + h);
            x += w + gap;
            line = Math.max(line, h);
        }
    }
}
