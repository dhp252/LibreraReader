package com.foobnix.canvas.library;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.view.View;
import android.widget.FrameLayout;

import androidx.cardview.widget.CardView;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;

/**
 * The tick of a selected book (library idea 8, {@link Selection}), drawn in code as the
 * foreground of the book's cover, so no layout changes and no icon asset: an accent disc with a
 * check in the page's light colour, the cover washed with the accent and framed by it. While
 * selecting, a book not ticked shows an empty round in the same place, so it reads as tappable.
 * <p>
 * In a grid the round sits in the cover's lower left corner: the type pill has the top left,
 * ⋮ the top right, the reading tick and the WebDAV download badge the lower right
 * ({@link CoverOverlays}, {@link CoverMarks}, {@link CloudCoverBadge}); the cloud mark that
 * shares the lower left is only on cloud books, which cannot be selected. On a list row's cover
 * it is centred (nothing else lies there). A list row without covers is washed with the accent
 * and gets an accent edge on its left instead.
 * <p>
 * The foreground the view had (a row's press and rule) is kept under the tick and given back
 * when the selection ends.
 */
public final class SelectionTick extends Drawable {

    private static final int CORNER = 0;
    private static final int CENTRE = 1;
    private static final int ROW = 2;

    private static final int DISC_DP = 24;
    private static final int MARGIN_DP = 6;

    private final Paint wash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint frame = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint check = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path glyph = new Path();
    private final RectF box = new RectF();

    private int mode;
    private boolean ticked;
    private float radius;

    private SelectionTick() {
        wash.setStyle(Paint.Style.FILL);
        frame.setStyle(Paint.Style.STROKE);
        disc.setStyle(Paint.Style.FILL);
        halo.setStyle(Paint.Style.FILL);
        ring.setStyle(Paint.Style.STROKE);
        check.setStyle(Paint.Style.STROKE);
        check.setStrokeCap(Paint.Cap.ROUND);
        check.setStrokeJoin(Paint.Join.ROUND);
    }

    /**
     * Shows the book's state on its cover, or on the row when the cover is not shown.
     *
     * @param cover     the cover's frame (FileMetaAdapter's imageParent)
     * @param row       the whole row or tile
     * @param grid      a grid tile (the round in the corner) rather than a list row (centred)
     * @param selecting a selection is going on
     * @param ticked    this book is ticked
     */
    public static void paint(View cover, View row, boolean grid, boolean selecting, boolean ticked) {
        try {
            final boolean coverShown = cover instanceof FrameLayout && cover.getVisibility() == View.VISIBLE;
            final View target = coverShown ? cover : row;
            final View other = coverShown ? row : cover;
            clear(other);
            if (!selecting || !(target instanceof FrameLayout)) {
                clear(target);
                return;
            }
            if (!coverShown && !ticked) {
                // a row without a cover shows nothing until it is ticked
                clear(target);
                return;
            }
            final int mode = !coverShown ? ROW : grid ? CORNER : CENTRE;
            final float radius = cover instanceof CardView ? ((CardView) cover).getRadius() : CanvasLook.dp(8);
            final FrameLayout frameView = (FrameLayout) target;
            final Drawable now = frameView.getForeground();
            if (now instanceof Face) {
                ((Face) now).tick.set(mode, ticked, radius);
            } else {
                final SelectionTick tick = new SelectionTick();
                tick.set(mode, ticked, radius);
                frameView.setForeground(new Face(now, tick));
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** Gives the view back the foreground it had before the tick. */
    private static void clear(View v) {
        if (v instanceof FrameLayout) {
            final Drawable now = ((FrameLayout) v).getForeground();
            if (now instanceof Face) {
                ((FrameLayout) v).setForeground(((Face) now).inner);
            }
        }
    }

    private void set(int mode, boolean ticked, float radius) {
        if (this.mode == mode && this.ticked == ticked && this.radius == radius && wash.getColor() == washColor()) {
            return;
        }
        this.mode = mode;
        this.ticked = ticked;
        this.radius = radius;
        // read each time: the theme (day, night) may have changed since the tick was made
        wash.setColor(washColor());
        frame.setColor(CanvasLook.accent());
        disc.setColor(CanvasLook.accent());
        halo.setColor(CanvasLook.surface());
        check.setColor(CanvasLook.onAccent());
        ring.setColor(CanvasLook.ink());
        invalidateSelf();
    }

    private int washColor() {
        return (CanvasLook.accent() & 0x00FFFFFF) | (mode == ROW ? 0x24000000 : 0x40000000);
    }

    @Override
    public void draw(Canvas canvas) {
        final Rect b = getBounds();
        final int w = b.width(), h = b.height();
        if (w <= 0 || h <= 0) {
            return;
        }
        if (mode == ROW) {
            if (ticked) {
                canvas.drawRect(b, wash);
                canvas.drawRect(b.left, b.top, b.left + CanvasLook.dp(4), b.bottom, disc);
            }
            return;
        }
        if (ticked) {
            final float stroke = Math.max(2f, CanvasLook.dp(3));
            frame.setStrokeWidth(stroke);
            box.set(b.left + stroke / 2, b.top + stroke / 2, b.right - stroke / 2, b.bottom - stroke / 2);
            canvas.drawRoundRect(box, radius, radius, wash);
            canvas.drawRoundRect(box, Math.max(0, radius - stroke / 2), Math.max(0, radius - stroke / 2), frame);
        }
        final float d = mode == CORNER
                ? Math.min(CanvasLook.dp(DISC_DP), Math.min(w, h) * 0.3f)
                : Math.min(CanvasLook.dp(DISC_DP), Math.min(w, h) * 0.5f);
        final float r = d / 2;
        final float margin = CanvasLook.dp(MARGIN_DP);
        final float cx = mode == CORNER ? b.left + margin + r : b.exactCenterX();
        final float cy = mode == CORNER ? b.bottom - margin - r : b.exactCenterY();
        final float edge = Math.max(1.5f, CanvasLook.dp(2));
        // a ring of the page's colour keeps the round apart from any cover, light or dark
        canvas.drawCircle(cx, cy, r + edge, halo);
        if (ticked) {
            canvas.drawCircle(cx, cy, r, disc);
            check.setStrokeWidth(Math.max(CanvasLook.dp(2), d * 0.11f));
            glyph.reset();
            glyph.moveTo(cx - r * 0.45f, cy + r * 0.02f);
            glyph.lineTo(cx - r * 0.1f, cy + r * 0.36f);
            glyph.lineTo(cx + r * 0.48f, cy - r * 0.32f);
            canvas.drawPath(glyph, check);
        } else {
            ring.setStrokeWidth(edge * 0.8f);
            canvas.drawCircle(cx, cy, r - edge * 0.4f, ring);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        // drawn at full strength: the marks of a cover are not faded
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    /** The view's own foreground (kept, it may be a press) with the tick over it. */
    static final class Face extends LayerDrawable {
        final Drawable inner;
        final SelectionTick tick;

        Face(Drawable inner, SelectionTick tick) {
            super(inner == null ? new Drawable[]{tick} : new Drawable[]{inner, tick});
            this.inner = inner;
            this.tick = tick;
        }
    }
}
