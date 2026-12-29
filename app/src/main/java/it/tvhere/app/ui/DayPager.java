package it.tvhere.app.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.util.AttributeSet;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

/**
 * Pages side by side, one in view. A page follows the finger with its neighbor beside it, then glides into
 * place. The neighbors are made ahead, once the pages are still.
 */
public final class DayPager extends FrameLayout {
    public interface Pages {
        int count();
        View create(int index);
        /** The page in view, or on its way there. */
        void shown(int index);
    }

    private static final int SETTLE_MS = 280;
    private static final float FLING_DP = 350; // A second.

    private final SparseArray<View> made = new SparseArray<>();
    private final float density = getResources().getDisplayMetrics().density;
    private final int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
    private Pages pages;
    private int current;
    /** How far the current page is from its place, in pixels. */
    private float offset;
    private ValueAnimator settling;
    private VelocityTracker velocity;
    private boolean dragging;
    private int finger;
    private float fromX;
    private float fromY;
    private float fromOffset;
    private float taken;

    public DayPager(Context context, AttributeSet attrs) {
        super(context, attrs);
        setClipChildren(true);
    }

    public void start(Pages value, int index) {
        pages = value;
        current = index;
        make(index);
        pages.shown(index);
        place();
        post(this::makeNeighbors);
    }

    /** Glides to a page chosen some other way than by dragging. */
    public void show(int index) {
        if (index == current) return;
        stop();
        float side = index > current ? getWidth() : -getWidth();
        go(index, side + (Math.abs(index - current) == 1 ? offset : 0));
    }

    /**
     * 1 to go on, -1 to go back, 0 to stay, for a page taken at {@code taken}, which is not 0 when it was still
     * gliding, and let go at {@code offset} with {@code speed} pixels a second.
     */
    static int step(float taken, float offset, float speed, int width, float density) {
        if (Math.abs(speed) >= FLING_DP * density) {
            // A flick against the drag puts the page back.
            float moved = offset - taken;
            return moved * speed <= 0 ? 0 : speed < 0 ? 1 : -1;
        }
        return Math.abs(offset) <= width / 3f ? 0 : offset < 0 ? 1 : -1;
    }

    private void go(int index, float from) {
        current = index;
        offset = from;
        make(index);
        place();
        pages.shown(index);
        settle();
    }

    private void settle() {
        ValueAnimator glide = ValueAnimator.ofFloat(offset, 0);
        settling = glide;
        glide.setDuration(SETTLE_MS);
        glide.setInterpolator(new DecelerateInterpolator(1.8f));
        glide.addUpdateListener(animation -> {
            offset = (float) animation.getAnimatedValue();
            place();
        });
        glide.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animation) {
                if (settling != glide) return; // Stopped by a finger or by another page.
                settling = null;
                makeNeighbors();
            }
        });
        glide.start();
    }

    private void stop() {
        ValueAnimator glide = settling;
        settling = null;
        if (glide != null) glide.cancel();
    }

    private void make(int index) {
        if (index < 0 || index >= pages.count() || made.get(index) != null) return;
        View page = pages.create(index);
        made.put(index, page);
        addView(page, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    private void makeNeighbors() {
        for (int i = made.size() - 1; i >= 0; i--) {
            if (Math.abs(made.keyAt(i) - current) <= 1) continue;
            removeView(made.valueAt(i));
            made.removeAt(i);
        }
        make(current + 1);
        make(current - 1);
        place();
    }

    private void place() {
        int width = getWidth();
        for (int i = 0; i < made.size(); i++) {
            float x = (made.keyAt(i) - current) * width + offset;
            View page = made.valueAt(i);
            page.setTranslationX(x);
            page.setVisibility(made.keyAt(i) == current || Math.abs(x) < width ? VISIBLE : INVISIBLE);
        }
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        place();
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        track(event);
        return dragging;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility") // The days' chips do the same with a tap.
    @Override public boolean onTouchEvent(MotionEvent event) {
        // A touch down already came through onInterceptTouchEvent.
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN) track(event);
        return true;
    }

    private void track(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (velocity != null) velocity.recycle();
            velocity = VelocityTracker.obtain();
            dragging = settling != null; // A finger catches a page on its way.
            stop();
            taken = offset;
            hold(event, 0);
        }
        if (velocity == null) return;
        velocity.addMovement(event);
        switch (action) {
            case MotionEvent.ACTION_POINTER_DOWN -> hold(event, event.getActionIndex());
            case MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(event.getActionIndex()) == finger) {
                    hold(event, event.getActionIndex() == 0 ? 1 : 0);
                }
            }
            case MotionEvent.ACTION_MOVE -> {
                int index = event.findPointerIndex(finger);
                if (index < 0) return;
                float dx = event.getX(index) - fromX;
                if (!dragging) {
                    if (Math.abs(dx) <= slop || Math.abs(dx) <= Math.abs(event.getY(index) - fromY)) return;
                    dragging = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    // Start from here, so that the page does not jump by the slop.
                    hold(event, index);
                    return;
                }
                float next = fromOffset + dx;
                boolean end = next > 0 ? current == 0 : current == pages.count() - 1;
                offset = Math.max(-getWidth(), Math.min(getWidth(), end ? next * 0.25f : next));
                make(next > 0 ? current - 1 : current + 1);
                place();
            }
            case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                velocity.computeCurrentVelocity(1000);
                float speed = velocity.getXVelocity(finger);
                velocity.recycle();
                velocity = null;
                if (!dragging) return;
                dragging = false;
                int step = action == MotionEvent.ACTION_UP ? step(taken, offset, speed, getWidth(), density) : 0;
                if (current + step < 0 || current + step >= pages.count()) step = 0;
                if (step == 0) settle();
                else go(current + step, offset + step * getWidth());
            }
            default -> {}
        }
    }

    private void hold(MotionEvent event, int index) {
        finger = event.getPointerId(index);
        fromX = event.getX(index);
        fromY = event.getY(index);
        fromOffset = offset;
    }
}
