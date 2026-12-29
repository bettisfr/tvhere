package it.tvhere.app.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.OverScroller;

import java.util.List;

import it.tvhere.app.R;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.ui.Times;

/**
 * The classic guide grid: channels down the side, time along the top, each program a box as long as it
 * lasts, and lines at the current time and at midnight. It scrolls both ways, from one day into the next; the
 * channel column and the time ruler stay put.
 */
public final class EpgGrid extends View {
    /**
     * A channel's row: its number (may be empty), its name, its programs around the day in view, in time order, and whether
     * it has a free live stream, shown as a LIVE badge on the program that is on.
     */
    public record Row(String number, String name, List<Program> programs, boolean live) {}

    public interface Listener {
        void onProgram(Program program);
        void onChannel(int row);
        void onLive(int row);
        /** The viewer scrolled: {@code moment}, in epoch seconds, is near the left edge. */
        void onScrolled(long moment);
    }

    private final float density;
    private final float channelWidth;
    private final float rulerHeight;
    private final float rowHeight;
    /** The time scale; a pinch widens or narrows it, between MIN_HOUR_DP and MAX_HOUR_DP an hour. */
    private float pixelsPerSecond;
    private static final float MIN_HOUR_DP = 100;
    private static final float MAX_HOUR_DP = 1600;
    private static final String PREFS = "grid";
    /** The settings' choices of an hour's width, in dp: compact, normal, wide, very wide. */
    public static final float[] SCALES = {120, 200, 400, 800};
    private final android.view.ScaleGestureDetector scaler;
    private final float gap;
    private final float radius;
    private final float pad;

    private final Paint background = new Paint();
    private final Paint card = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint onNow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint();
    private final Paint midnightLine = new Paint();
    private final TextPaint title = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint small = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint number = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint liveText = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint liveBadge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final android.graphics.RectF liveBox = new android.graphics.RectF();
    /** Where each row's LIVE badge was last drawn, for taps. */
    private final java.util.Map<Integer, android.graphics.RectF> liveHits = new java.util.HashMap<>();
    private final RectF box = new RectF();

    private final OverScroller scroller;
    private final GestureDetector gestures;
    private final Times times;
    private List<Row> rows = List.of();
    /** The time that can be scrolled over; the rows may hold only the part around the day in view. */
    private long start;
    private long end;
    private long[] midnights = {};
    private float scrollLeft;
    private float scrollTop;
    private Listener listener;

    public EpgGrid(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        channelWidth = 96 * density;
        rulerHeight = 30 * density;
        rowHeight = 62 * density;
        // An hour is 200 dp wide until the viewer pinches it, and stays as they leave it.
        float hourDp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("hourDp", 200);
        pixelsPerSecond = Math.max(MIN_HOUR_DP, Math.min(MAX_HOUR_DP, hourDp)) * density / 3600f;
        scaler = new android.view.ScaleGestureDetector(context,
                new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener() {
                    @Override public boolean onScale(android.view.ScaleGestureDetector detector) {
                        // Only the time axis zooms: follow the fingers' horizontal spread.
                        float previous = detector.getPreviousSpanX();
                        float factor = previous > 0 ? detector.getCurrentSpanX() / previous : 1;
                        if (!(factor > 0) || Float.isInfinite(factor)) return true;
                        zoom(factor, detector.getFocusX());
                        return true;
                    }

                    @Override public void onScaleEnd(android.view.ScaleGestureDetector detector) {
                        getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putFloat("hourDp", pixelsPerSecond * 3600f / density).apply();
                    }
                });
        gap = 2 * density;
        radius = 8 * density;
        pad = 8 * density;
        times = new Times(context);
        background.setColor(context.getColor(R.color.tv_card));
        card.setColor(context.getColor(R.color.tv_subtle));
        onNow.setColor(context.getColor(R.color.tv_selected));
        line.setColor(context.getColor(R.color.tv_accent));
        line.setStrokeWidth(2 * density);
        tick.setColor(context.getColor(R.color.tv_card_outline));
        tick.setStrokeWidth(density);
        midnightLine.setColor(context.getColor(R.color.tv_muted));
        midnightLine.setStrokeWidth(density);
        Typeface medium = getResources().getFont(R.font.roboto_medium);
        Typeface regular = getResources().getFont(R.font.roboto);
        title.setColor(context.getColor(R.color.tv_text));
        title.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
        title.setTypeface(medium);
        small.setColor(context.getColor(R.color.tv_muted));
        small.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        small.setTypeface(regular);
        number.setColor(context.getColor(R.color.tv_accent));
        number.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
        number.setTypeface(medium);
        liveText.setColor(0xffffffff);
        liveText.setTextSize(9 * getResources().getDisplayMetrics().scaledDensity);
        liveText.setTypeface(medium);
        liveText.setLetterSpacing(0.08f);
        liveBadge.setColor(0xffd93a3f);
        setBackgroundColor(context.getColor(R.color.tv_background));
        scroller = new OverScroller(context);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) {
                scroller.forceFinished(true);
                return true;
            }

            @Override public boolean onScroll(MotionEvent first, MotionEvent event, float dx, float dy) {
                // Mostly sideways or mostly up and down: follow one direction, which is easier to read.
                if (Math.abs(dx) > Math.abs(dy) * 1.5f) dy = 0;
                else if (Math.abs(dy) > Math.abs(dx) * 1.5f) dx = 0;
                moveTo(scrollLeft + dx, scrollTop + dy);
                scrolled();
                return true;
            }

            @Override public boolean onFling(MotionEvent first, MotionEvent event, float vx, float vy) {
                if (Math.abs(vx) > Math.abs(vy) * 1.5f) vy = 0;
                else if (Math.abs(vy) > Math.abs(vx) * 1.5f) vx = 0;
                scroller.fling(Math.round(scrollLeft), Math.round(scrollTop), Math.round(-vx), Math.round(-vy),
                        0, Math.round(maxLeft()), 0, Math.round(maxTop()));
                postInvalidateOnAnimation();
                return true;
            }

            @Override public boolean onSingleTapUp(MotionEvent event) {
                tap(event.getX(), event.getY());
                return true;
            }
        });
    }

    public void setListener(Listener value) {
        listener = value;
    }

    /** The days to scroll over: the start of each, and the end of the last, in epoch seconds. */
    public void setDays(long[] bounds) {
        midnights = bounds;
        start = bounds[0];
        end = bounds[bounds.length - 1];
    }

    /** Shows {@code newRows}, keeping the moment in view. */
    public void setData(List<Row> newRows) {
        rows = newRows;
        moveTo(scrollLeft, scrollTop);
    }

    private void scrolled() {
        // As far from the edge as the current time is put, so that "now" is always today.
        if (listener != null) listener.onScrolled(start + (long) ((scrollLeft + 40 * density) / pixelsPerSecond));
    }

    /** Ends a glide, before the grid is taken elsewhere. */
    public void stop() {
        scroller.forceFinished(true);
    }

    public void scrollTo(long moment) {
        post(() -> moveTo((moment - start) * pixelsPerSecond, scrollTop));
    }

    /** Scrolls so the current time is a little after the left edge. */
    public void scrollToNow() {
        long now = System.currentTimeMillis() / 1000;
        float x = now >= start && now < end ? (now - start) * pixelsPerSecond - 40 * density : 0;
        scroller.forceFinished(true);
        // Evening programs: the grid opens at the current time, already showing what comes next.
        post(() -> moveTo(x, scrollTop));
    }

    public void scrollToTop() {
        moveTo(scrollLeft, 0);
    }

    private float maxLeft() {
        return Math.max(0, (end - start) * pixelsPerSecond - (getWidth() - channelWidth));
    }

    private float maxTop() {
        return Math.max(0, rows.size() * rowHeight - (getHeight() - rulerHeight));
    }

    private void moveTo(float left, float top) {
        scrollLeft = Math.max(0, Math.min(maxLeft(), left));
        scrollTop = Math.max(0, Math.min(maxTop(), top));
        invalidate();
    }

    @Override public void computeScroll() {
        if (scroller.computeScrollOffset()) {
            moveTo(scroller.getCurrX(), scroller.getCurrY());
            scrolled();
            postInvalidateOnAnimation();
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
        scaler.onTouchEvent(event);
        // While two fingers zoom, they neither scroll nor tap.
        if (scaler.isInProgress() || event.getPointerCount() > 1) {
            if (!scroller.isFinished()) scroller.forceFinished(true);
            return true;
        }
        return gestures.onTouchEvent(event) || super.onTouchEvent(event);
    }

    /** The settings' choice nearest the current scale, as an index into {@link #SCALES}. */
    public static int scaleChoice(Context context) {
        float hourDp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("hourDp", 200);
        int best = 0;
        for (int i = 1; i < SCALES.length; i++) {
            if (Math.abs(Math.log(SCALES[i] / hourDp)) < Math.abs(Math.log(SCALES[best] / hourDp))) best = i;
        }
        return best;
    }

    public static void saveScaleChoice(Context context, int index) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putFloat("hourDp", SCALES[index]).apply();
    }

    /** Takes the saved scale again, after the settings changed it, keeping the moment at the left edge. */
    public void reloadScale() {
        float hourDp = getContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).getFloat("hourDp", 200);
        float next = Math.max(MIN_HOUR_DP, Math.min(MAX_HOUR_DP, hourDp)) * density / 3600f;
        if (next != pixelsPerSecond) zoom(next / pixelsPerSecond, channelWidth);
    }

    /** Widens the time scale by {@code factor}, keeping the moment under {@code focusX} where it is. */
    private void zoom(float factor, float focusX) {
        float offset = Math.max(0, focusX - channelWidth);
        float moment = (scrollLeft + offset) / pixelsPerSecond; // Seconds from the start.
        float min = MIN_HOUR_DP * density / 3600f;
        float max = MAX_HOUR_DP * density / 3600f;
        float next = Math.max(min, Math.min(max, pixelsPerSecond * factor));
        if (next == pixelsPerSecond) return;
        pixelsPerSecond = next;
        moveTo(moment * pixelsPerSecond - offset, scrollTop);
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        moveTo(scrollLeft, scrollTop);
    }

    private void tap(float x, float y) {
        if (listener == null || y < rulerHeight) return;
        int row = (int) ((y - rulerHeight + scrollTop) / rowHeight);
        if (row < 0 || row >= rows.size()) return;
        if (x < channelWidth) {
            listener.onChannel(row);
            return;
        }
        android.graphics.RectF badge = liveHits.get(row);
        // A little room around the badge, for a finger.
        if (badge != null && x >= badge.left - 8 * density && x <= badge.right + 8 * density
                && y >= badge.top - 10 * density && y <= badge.bottom + 10 * density) {
            listener.onLive(row);
            return;
        }
        long moment = start + (long) ((x - channelWidth + scrollLeft) / pixelsPerSecond);
        for (Program program : rows.get(row).programs()) {
            if (program.start() <= moment && moment < program.stop()) {
                listener.onProgram(program);
                return;
            }
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        int width = getWidth();
        int height = getHeight();
        long now = System.currentTimeMillis() / 1000;
        float textBase = rowHeight / 2f;

        // Programs.
        canvas.save();
        canvas.clipRect(channelWidth, rulerHeight, width, height);
        int first = Math.max(0, (int) (scrollTop / rowHeight));
        int last = Math.min(rows.size() - 1, (int) ((scrollTop + height - rulerHeight) / rowHeight));
        long viewStart = start + (long) (scrollLeft / pixelsPerSecond);
        long viewEnd = start + (long) ((scrollLeft + width - channelWidth) / pixelsPerSecond);
        liveHits.clear();
        for (int r = first; r <= last; r++) {
            float top = rulerHeight + r * rowHeight - scrollTop;
            for (Program program : rows.get(r).programs()) {
                if (program.stop() <= viewStart || program.start() >= viewEnd) continue;
                float left = x(program.start());
                float right = x(program.stop());
                box.set(left + gap, top + gap, right - gap, top + rowHeight - gap);
                if (box.width() <= 0) continue;
                boolean playing = program.start() <= now && now < program.stop();
                canvas.drawRoundRect(box, radius, radius, playing ? onNow : card);
                // Keep the text in view while the box's start is scrolled off to the left.
                float textLeft = Math.max(box.left, channelWidth) + pad;
                float room = box.right - pad - textLeft;
                if (room < 12 * density) continue;
                CharSequence name = TextUtils.ellipsize(Titles.clean(program.title()), title, room,
                        TextUtils.TruncateAt.END);
                canvas.drawText(name, 0, name.length(), textLeft, top + textBase - 3 * density, title);
                String when = times.clock(program.start()) + "–" + times.clock(program.stop());
                float clockRoom = room;
                if (playing && rows.get(r).live() && room >= liveWidth() + 40 * density) {
                    // The LIVE badge, on the program that is on, at the right end of its time line.
                    float w = liveWidth();
                    float h = 15 * density;
                    float badgeRight = Math.min(box.right, width) - pad;
                    float bottom = top + textBase + 18 * density;
                    liveBox.set(badgeRight - w, bottom - h, badgeRight, bottom);
                    canvas.drawRoundRect(liveBox, h / 2, h / 2, liveBadge);
                    canvas.drawText("● LIVE", liveBox.left + 6 * density, liveBox.bottom - 4.5f * density, liveText);
                    liveHits.put(r, new android.graphics.RectF(liveBox));
                    clockRoom = liveBox.left - 6 * density - textLeft;
                }
                CharSequence clock = TextUtils.ellipsize(when, small, clockRoom, TextUtils.TruncateAt.END);
                canvas.drawText(clock, 0, clock.length(), textLeft, top + textBase + 14 * density, small);
                if (program.stop() <= now) {
                    // Ended programs are dimmed.
                    canvas.drawRoundRect(box, radius, radius, dim());
                }
            }
        }
        for (long midnight : midnights) {
            if (midnight <= viewStart || midnight >= viewEnd) continue;
            canvas.drawLine(x(midnight), rulerHeight, x(midnight), height, midnightLine);
        }
        if (now >= start && now < end) {
            float nowX = x(now);
            canvas.drawLine(nowX, rulerHeight, nowX, height, line);
        }
        canvas.restore();

        // Time ruler.
        canvas.drawRect(channelWidth, 0, width, rulerHeight, background);
        canvas.save();
        canvas.clipRect(channelWidth, 0, width, rulerHeight);
        // Marks at least 70 dp apart: every 5 minutes zoomed in, up to every hour zoomed out.
        long step = 3600;
        for (long candidate : new long[]{300, 600, 900, 1800}) {
            if (candidate * pixelsPerSecond >= 70 * density) {
                step = candidate;
                break;
            }
        }
        for (long mark = viewStart - Math.floorMod(viewStart - start, step); mark <= viewEnd; mark += step) {
            float markX = x(mark);
            canvas.drawLine(markX, rulerHeight * 0.55f, markX, rulerHeight, tick);
            canvas.drawText(times.clock(mark), markX + 4 * density, rulerHeight * 0.62f, small);
        }
        if (now >= start && now < end) canvas.drawCircle(x(now), rulerHeight - 4 * density, 4 * density, line);
        canvas.restore();

        // Channel column.
        canvas.drawRect(0, rulerHeight, channelWidth, height, background);
        canvas.save();
        canvas.clipRect(0, rulerHeight, channelWidth, height);
        for (int r = first; r <= last; r++) {
            float top = rulerHeight + r * rowHeight - scrollTop;
            Row row = rows.get(r);
            float room = channelWidth - 2 * pad;
            if (!row.number().isEmpty()) canvas.drawText(row.number(), pad, top + textBase - 6 * density, number);
            String[] lines = nameLines(row.name(), room);
            if (lines.length == 1) {
                canvas.drawText(lines[0], pad, top + textBase + (row.number().isEmpty() ? 5 : 12) * density, title);
            } else {
                // A long name in two lines, below the number when there is one.
                float firstLine = top + textBase + (row.number().isEmpty() ? -4 : 8) * density;
                canvas.drawText(lines[0], pad, firstLine, title);
                canvas.drawText(lines[1], pad, firstLine + 17 * density, title);
            }
            canvas.drawLine(pad, top + rowHeight, channelWidth - pad, top + rowHeight, tick);
        }
        canvas.restore();
        canvas.drawRect(0, 0, channelWidth, rulerHeight, background);
        canvas.drawLine(0, rulerHeight, width, rulerHeight, tick);
        canvas.drawLine(channelWidth, 0, channelWidth, height, tick);
    }

    /** A channel's name in one line, or two split at a space when it is too wide; ellipsized if still too wide. */
    private String[] nameLines(String name, float room) {
        if (title.measureText(name) <= room) return new String[]{name};
        int split = -1;
        for (int i = name.indexOf(' '); i > 0; i = name.indexOf(' ', i + 1)) {
            if (title.measureText(name, 0, i) <= room) split = i;
        }
        if (split < 0) {
            return new String[]{TextUtils.ellipsize(name, title, room, TextUtils.TruncateAt.END).toString()};
        }
        String second = TextUtils.ellipsize(name.substring(split + 1), title, room, TextUtils.TruncateAt.END)
                .toString();
        return new String[]{name.substring(0, split), second};
    }

    private float liveWidth() {
        return liveText.measureText("● LIVE") + 12 * density;
    }

    private Paint dimPaint;

    private Paint dim() {
        if (dimPaint == null) {
            dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            int color = getContext().getColor(R.color.tv_background);
            dimPaint.setColor((color & 0x00ffffff) | 0x80000000);
        }
        return dimPaint;
    }

    private float x(long moment) {
        return channelWidth + (moment - start) * pixelsPerSecond - scrollLeft;
    }
}
