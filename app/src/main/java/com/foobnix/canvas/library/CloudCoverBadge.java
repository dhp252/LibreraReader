package com.foobnix.canvas.library;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import com.foobnix.canvas.CanvasLook;
import com.foobnix.webdav.WebDavDownloads;

/**
 * Lies over the cover of a book that is only on the WebDAV server. It draws no second picture of
 * the cover: it dims the one beneath with a scrim, and puts a small round "down arrow" badge in
 * the corner (a tap on the row downloads, as before).
 * <p>
 * While the book is being fetched a ring runs round the arrow with the share read (a turning arc
 * when the server did not say how long the file is), and the scrim withdraws from the bottom up
 * as the share grows, so the cover brightens from the foot to the top.
 * <p>
 * Colours are the canvas look's tokens. The state is read from {@link WebDavDownloads}; the view
 * listens while it is on screen, so progress does not rebind the row.
 */
public class CloudCoverBadge extends View {

    private static final int SCRIM = 0x8C000000;

    private final Paint scrim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final Path glyph = new Path();

    private String serverPath;

    private final WebDavDownloads.Listener listener = path -> {
        if (path == null || path.equals(serverPath)) {
            postInvalidate();
        }
    };

    public CloudCoverBadge(Context context) {
        super(context);
        init();
    }

    public CloudCoverBadge(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        scrim.setStyle(Paint.Style.FILL);
        scrim.setColor(SCRIM);
        disc.setStyle(Paint.Style.FILL);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        arrow.setStyle(Paint.Style.STROKE);
        arrow.setStrokeCap(Paint.Cap.ROUND);
        arrow.setStrokeJoin(Paint.Join.ROUND);
        // a cover is tapped through to its row
        setClickable(false);
        setFocusable(false);
        setVisibility(GONE);
    }

    /**
     * The book this cover stands for, by its server path; null when the cover is of a book on
     * the device (the badge is hidden and draws nothing).
     */
    public void bind(String serverPath) {
        this.serverPath = serverPath;
        setVisibility(serverPath == null ? GONE : VISIBLE);
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        WebDavDownloads.get().addListener(listener);
    }

    @Override
    protected void onDetachedFromWindow() {
        WebDavDownloads.get().removeListener(listener);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (serverPath == null) {
            return;
        }
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        final WebDavDownloads downloads = WebDavDownloads.get();
        final int state = downloads.stateOf(serverPath);
        final float fraction = state == WebDavDownloads.ACTIVE ? downloads.fractionOf(serverPath) : 0;

        // the scrim: the whole cover, or what the download has not yet lit (from the bottom)
        final float lit = fraction > 0 ? fraction : 0;
        final float dimBottom = h * (1 - lit);
        if (dimBottom > 0) {
            canvas.drawRect(0, 0, w, dimBottom, scrim);
        }

        // the badge in the lower corner
        final float d = Math.min(CanvasLook.dp(30), Math.min(w, h) * 0.42f);
        final float margin = Math.max(CanvasLook.dp(3), d * 0.2f);
        final float cx = w - margin - d / 2, cy = h - margin - d / 2;
        final float stroke = Math.max(CanvasLook.dp(2), d * 0.09f);
        final float r = d / 2;

        disc.setColor(CanvasLook.surface());
        canvas.drawCircle(cx, cy, r, disc);

        ring.setStrokeWidth(stroke);
        arc.set(cx - r + stroke / 2, cy - r + stroke / 2, cx + r - stroke / 2, cy + r - stroke / 2);
        ring.setColor(CanvasLook.line());
        canvas.drawOval(arc, ring);
        if (state == WebDavDownloads.ACTIVE) {
            ring.setColor(CanvasLook.accent());
            if (fraction >= 0) {
                canvas.drawArc(arc, -90, 360 * fraction, false, ring);
            } else {
                // length unknown: a quarter of the ring turning round
                final float start = (System.currentTimeMillis() % 1100) / 1100f * 360f;
                canvas.drawArc(arc, start, 90, false, ring);
                postInvalidateOnAnimation();
            }
        }

        // the arrow: a stem and a head
        arrow.setStrokeWidth(Math.max(CanvasLook.dp(2) * 0.8f, d * 0.075f));
        arrow.setColor(state == WebDavDownloads.NONE ? CanvasLook.ink2() : CanvasLook.accent());
        final float a = d * 0.22f;
        glyph.reset();
        glyph.moveTo(cx, cy - a);
        glyph.lineTo(cx, cy + a);
        glyph.moveTo(cx - a * 0.8f, cy + a * 0.2f);
        glyph.lineTo(cx, cy + a);
        glyph.lineTo(cx + a * 0.8f, cy + a * 0.2f);
        canvas.drawPath(glyph, arrow);
    }
}
