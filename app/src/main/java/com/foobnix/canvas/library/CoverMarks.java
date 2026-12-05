package com.foobnix.canvas.library;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.foobnix.canvas.CanvasLook;

/**
 * Lies over a book's cover in a grid tile and draws its reading state ({@link CoverState}): a thin
 * line along the foot of the cover while the book is being read, a small tick on an accent disc
 * in the lower corner once it is finished, a small gold dot there while it was never opened
 * (DHP 2026-12-05, library idea 4: the italic "20%" under the cover became this line).
 * <p>
 * Drawn in code, so there is no drawable to keep in step with the palette. The lower corner is
 * shared with the WebDAV download badge ({@link CloudCoverBadge}); a WebDAV item has no state
 * here, so the two never draw together. It takes no touches: a tap goes through to the tile.
 */
public class CoverMarks extends View {

    private static final int LINE_DP = 3;
    private static final int TICK_DP = 19;
    private static final int DOT_DP = 10;
    private static final int MARGIN_DP = 5;

    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyph = new Path();

    private int state = CoverState.NONE;
    private float fraction;

    public CoverMarks(Context context) {
        super(context);
        init();
    }

    public CoverMarks(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        bar.setStyle(Paint.Style.FILL);
        track.setStyle(Paint.Style.FILL);
        disc.setStyle(Paint.Style.FILL);
        dot.setStyle(Paint.Style.FILL);
        halo.setStyle(Paint.Style.FILL);
        tick.setStyle(Paint.Style.STROKE);
        tick.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeJoin(Paint.Join.ROUND);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        // the tile's own description says it in words ("42% read", "Finished")
        colors(CanvasLook.accent(), CanvasLook.line(), CanvasLook.surface(), CanvasLook.sensor());
    }

    /**
     * The colours: {@code mark} fills the line and the tick's disc, {@code line} is the track
     * under the line (drawn translucent so the cover shows through), {@code surface} is the tick
     * and the ring round the dot, {@code gold} the dot.
     */
    public void colors(int mark, int line, int surface, int gold) {
        bar.setColor(mark);
        disc.setColor(mark);
        track.setColor((line & 0x00FFFFFF) | 0xB3000000);
        tick.setColor(surface);
        halo.setColor(surface);
        dot.setColor(gold);
        invalidate();
    }

    /** The state to draw ({@link CoverState}) and, while reading, the share read (0..1). */
    public void bind(int state, float fraction) {
        if (this.state == state && this.fraction == fraction) {
            return;
        }
        this.state = state;
        this.fraction = fraction;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || state == CoverState.NONE) {
            return;
        }
        if (state == CoverState.READING) {
            final float thick = CanvasLook.dp(LINE_DP);
            canvas.drawRect(0, h - thick, w, h, track);
            canvas.drawRect(0, h - thick, w * Math.max(0f, Math.min(1f, fraction)), h, bar);
            return;
        }
        final float margin = CanvasLook.dp(MARGIN_DP);
        if (state == CoverState.FINISHED) {
            final float d = Math.min(CanvasLook.dp(TICK_DP), Math.min(w, h) * 0.3f);
            final float r = d / 2, cx = w - margin - r, cy = h - margin - r;
            canvas.drawCircle(cx, cy, r, disc);
            tick.setStrokeWidth(Math.max(CanvasLook.dp(2), d * 0.11f));
            glyph.reset();
            glyph.moveTo(cx - r * 0.45f, cy + r * 0.02f);
            glyph.lineTo(cx - r * 0.1f, cy + r * 0.36f);
            glyph.lineTo(cx + r * 0.48f, cy - r * 0.32f);
            canvas.drawPath(glyph, tick);
        } else if (state == CoverState.NEW) {
            final float d = Math.min(CanvasLook.dp(DOT_DP), Math.min(w, h) * 0.2f);
            final float r = d / 2, cx = w - margin - r, cy = h - margin - r;
            // a ring of the surface colour keeps the gold dot apart from a gold or dark cover
            canvas.drawCircle(cx, cy, r + Math.max(1f, CanvasLook.dp(2) * 0.75f), halo);
            canvas.drawCircle(cx, cy, r, dot);
        }
    }
}
