package com.foobnix.canvas.library;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityEvent;

import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.customview.widget.ExploreByTouchHelper;

import com.foobnix.canvas.CanvasLook;
import com.foobnix.pdf.info.R;
import com.foobnix.webdav.WebDavDownloads;

import java.util.List;

/**
 * Lies over the cover of a book that is only on the WebDAV server. It draws no second picture of
 * the cover: it dims the one beneath with a scrim, and puts a small round badge in the lower
 * corner that is a button of its own (DHP 2026-12-05, library idea 1): a tap on ↓ downloads the
 * book without opening it, a tap on a waiting or downloading book cancels it. A tap anywhere else
 * on the cover goes through to the tile (download and open, the long-press menu).
 * <p>
 * The badge shows the book's state in {@link WebDavDownloads}: ↓ in a plain ring (on the server),
 * ↓ in a dashed ring (waiting for its turn), ✕ inside a ring that fills with the share read
 * (being fetched; a turning arc when the server did not say how long the file is). While it is
 * fetched the scrim withdraws from the bottom up as the share grows, so the cover brightens from
 * the foot to the top. When the book has arrived the badge becomes a tick on an accent disc for a
 * moment, without the scrim, then goes; the tile's own marks ({@link CoverMarks}, drawn beneath)
 * take the corner from then on.
 * <p>
 * Only the badge's 48 dp square takes touches; the view itself is not clickable or focusable, so
 * TalkBack still reads the tile as one book. The badge is a virtual button for TalkBack (its
 * description says what a tap does), with the bounds of that square only.
 * <p>
 * Colours are the canvas look's tokens. The view listens to the downloads while it is on screen,
 * so progress does not rebind the row.
 */
public class CloudCoverBadge extends View {

    /** Told when the badge of a server-only book is tapped. */
    public interface OnBadgeClick {
        void onBadge(String serverPath);
    }

    private static final int SCRIM = 0x8C000000;
    private static final int TOUCH_DP = 48;
    private static final int BADGE_ID = 1;

    /** What the view shows. */
    private static final int SHOW_NOTHING = 0;
    private static final int SHOW_BUTTON = 1;
    private static final int SHOW_TICK = 2;

    private final Paint scrim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dashed = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arrow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF arc = new RectF();
    private final Path glyph = new Path();
    /** The badge's touch square, in this view's coordinates (also the TalkBack button's bounds). */
    private final RectF touch = new RectF();
    private final Rect touchBounds = new Rect();
    private float cx, cy, d;
    private int slop;

    private volatile String serverPath;
    private volatile String localPath;
    private OnBadgeClick onBadgeClick;
    private boolean pressing;
    /** What was last told to TalkBack: the button's description changes with the state. */
    private int spokenState = -1;

    private final BadgeHelper helper = new BadgeHelper(this);
    private final Runnable refresher = this::refresh;

    private final WebDavDownloads.Listener listener = path -> {
        if (path == null || path.equals(serverPath) || path.equals(localPath)) {
            post(refresher);
        }
    };

    public CloudCoverBadge(Context context) {
        super(context);
        init(context);
    }

    public CloudCoverBadge(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        scrim.setStyle(Paint.Style.FILL);
        scrim.setColor(SCRIM);
        disc.setStyle(Paint.Style.FILL);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        dashed.setStyle(Paint.Style.STROKE);
        arrow.setStyle(Paint.Style.STROKE);
        arrow.setStrokeCap(Paint.Cap.ROUND);
        arrow.setStrokeJoin(Paint.Join.ROUND);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        // a touch outside the badge goes through to the tile; the badge alone is a button, for
        // TalkBack a virtual one (BadgeHelper), so the tile stays one item to read and tap
        // (the helper, made before this runs, sets its host focusable: that is undone here)
        setClickable(false);
        setFocusable(false);
        ViewCompat.setAccessibilityDelegate(this, helper);
        setVisibility(GONE);
    }

    /**
     * The book this cover stands for, by its server path; null when the cover is of a book on
     * the device (the badge is hidden, unless {@link #wire} says the book just arrived).
     */
    public void bind(String serverPath) {
        this.serverPath = serverPath;
        this.localPath = null;
        pressing = false;
        refresh();
    }

    /**
     * Called right after {@link #bind}.
     *
     * @param onClick   told when the badge is tapped; null where nothing handles it (the badge
     *                  then is no button)
     * @param localPath the item's own path: a book on the device that arrived from the server a
     *                  moment ago shows the tick ({@link WebDavDownloads#justArrived}); null for none
     */
    public void wire(OnBadgeClick onClick, String localPath) {
        this.onBadgeClick = onClick;
        this.localPath = serverPath == null ? localPath : null;
        refresh();
    }

    /** What to show now, from the book's state in the downloads. */
    private int show() {
        final WebDavDownloads downloads = WebDavDownloads.get();
        final String server = serverPath;
        if (server != null) {
            if (downloads.stateOf(server) != WebDavDownloads.NONE) {
                return SHOW_BUTTON;
            }
            final long ago = downloads.arrivedAgo(server);
            if (ago < 0) {
                return SHOW_BUTTON;
            }
            // here already: the list, read again soon, shows it as the local book
            return ago < WebDavDownloads.JUST_ARRIVED_MS ? SHOW_TICK : SHOW_NOTHING;
        }
        final String local = localPath;
        return local != null && downloads.justArrived(local) ? SHOW_TICK : SHOW_NOTHING;
    }

    private boolean isButton() {
        return serverPath != null && onBadgeClick != null && show() == SHOW_BUTTON;
    }

    /** Shows or hides the view for the book's state, and hides the tick when its moment is over. */
    private void refresh() {
        removeCallbacks(refresher);
        final int show = show();
        setVisibility(show == SHOW_NOTHING ? GONE : VISIBLE);
        if (show == SHOW_TICK) {
            final String path = serverPath != null ? serverPath : localPath;
            final long ago = Math.max(0, WebDavDownloads.get().arrivedAgo(path));
            postDelayed(refresher,Math.max(16, WebDavDownloads.JUST_ARRIVED_MS - ago + 16));
        }
        final int spoken = show == SHOW_BUTTON && serverPath != null ? 10 + WebDavDownloads.get().stateOf(serverPath) : show;
        if (spoken != spokenState) {
            spokenState = spoken;
            helper.invalidateRoot();
        }
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        WebDavDownloads.get().addListener(listener);
        // what changed while the view was away (recycled rows are detached and attached again)
        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        WebDavDownloads.get().removeListener(listener);
        removeCallbacks(refresher);
        pressing = false;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        // the same round as the one behind ⋮ in the upper corner (CoverRound)
        d = CoverRound.diameter(Math.min(w, h), CanvasLook.dp(CoverRound.MAX_DP));
        final float margin = CoverRound.margin(d, CanvasLook.dp(CoverRound.MARGIN_MIN_DP));
        cx = w - margin - d / 2;
        cy = h - margin - d / 2;
        final float half = CanvasLook.dp(TOUCH_DP) / 2f;
        touch.set(Math.max(0, cx - half), Math.max(0, cy - half), Math.min(w, cx + half), Math.min(h, cy + half));
        touch.roundOut(touchBounds);
        // the waiting ring: 8 dashes round it
        final float stroke = stroke();
        final float circumference = (float) (Math.PI * (d - stroke));
        dashed.setPathEffect(new DashPathEffect(new float[]{circumference / 16f, circumference / 16f}, 0));
        helper.invalidateRoot();
    }

    private float stroke() {
        return Math.max(CanvasLook.dp(2), d * 0.09f);
    }

    // ---- touches -------------------------------------------------------------------------------

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        final float x = event.getX(), y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                // Only a press inside the badge's square is taken. Anywhere else this returns
                // false, so the press, and the rest of the gesture, goes on to the tile under
                // this view: its tap (download and open) and long press (the menu) still work.
                if (!isButton() || !touch.contains(x, y)) {
                    return false;
                }
                pressing = true;
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                // the gesture is ours from its press on; leaving the square takes the press back
                if (pressing && !inSquare(x, y, slop)) {
                    pressing = false;
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
                final boolean click = pressing && inSquare(x, y, slop);
                pressing = false;
                invalidate();
                if (click) {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                // the list scrolls: no tap
                pressing = false;
                invalidate();
                return true;
            default:
                return pressing;
        }
    }

    private boolean inSquare(float x, float y, float extra) {
        return x >= touch.left - extra && x <= touch.right + extra && y >= touch.top - extra && y <= touch.bottom + extra;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return click();
    }

    private boolean click() {
        final String path = serverPath;
        final OnBadgeClick onClick = onBadgeClick;
        if (path == null || onClick == null || show() != SHOW_BUTTON) {
            return false;
        }
        playSoundEffect(SoundEffectConstants.CLICK);
        onClick.onBadge(path);
        return true;
    }

    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        // TalkBack's touch exploration: the badge's square is the button, the rest the tile's
        return helper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event);
    }

    // ---- drawing -------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        final int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || d <= 0) {
            return;
        }
        final int show = show();
        if (show == SHOW_NOTHING) {
            return;
        }
        final float r = d / 2;
        final float a = d * 0.22f;
        arrow.setStrokeWidth(Math.max(CanvasLook.dp(2) * 0.8f, d * 0.075f));

        if (show == SHOW_TICK) {
            // just arrived: the cover in full, a tick on an accent disc above the tile's own marks
            disc.setColor(CanvasLook.accent());
            canvas.drawCircle(cx, cy, r, disc);
            arrow.setColor(CanvasLook.surface());
            glyph.reset();
            glyph.moveTo(cx - a * 0.95f, cy + a * 0.05f);
            glyph.lineTo(cx - a * 0.25f, cy + a * 0.75f);
            glyph.lineTo(cx + a * 1.0f, cy - a * 0.65f);
            canvas.drawPath(glyph, arrow);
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

        // the badge in the lower corner, a shade deeper while pressed
        final float stroke = stroke();
        disc.setColor(pressing ? CanvasLook.surface2() : CanvasLook.surface());
        canvas.drawCircle(cx, cy, r, disc);

        ring.setStrokeWidth(stroke);
        arc.set(cx - r + stroke / 2, cy - r + stroke / 2, cx + r - stroke / 2, cy + r - stroke / 2);
        if (state == WebDavDownloads.QUEUED) {
            // waiting for its turn: a dashed ring
            dashed.setStrokeWidth(stroke);
            dashed.setColor(CanvasLook.accent());
            canvas.drawOval(arc, dashed);
        } else {
            ring.setColor(CanvasLook.line());
            canvas.drawOval(arc, ring);
        }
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

        glyph.reset();
        if (state == WebDavDownloads.ACTIVE) {
            // being fetched: ✕ cancels it
            arrow.setColor(CanvasLook.accent());
            final float x = a * 0.72f;
            glyph.moveTo(cx - x, cy - x);
            glyph.lineTo(cx + x, cy + x);
            glyph.moveTo(cx + x, cy - x);
            glyph.lineTo(cx - x, cy + x);
        } else {
            // the arrow: a stem and a head
            arrow.setColor(state == WebDavDownloads.NONE ? CanvasLook.ink2() : CanvasLook.accent());
            glyph.moveTo(cx, cy - a);
            glyph.lineTo(cx, cy + a);
            glyph.moveTo(cx - a * 0.8f, cy + a * 0.2f);
            glyph.lineTo(cx, cy + a);
            glyph.lineTo(cx + a * 0.8f, cy + a * 0.2f);
        }
        canvas.drawPath(glyph, arrow);
    }

    // ---- TalkBack ------------------------------------------------------------------------------

    /** The badge as one virtual button over its touch square; the rest of the cover is the tile's. */
    private final class BadgeHelper extends ExploreByTouchHelper {

        BadgeHelper(View host) {
            super(host);
        }

        @Override
        protected int getVirtualViewAt(float x, float y) {
            return isButton() && touch.contains(x, y) ? BADGE_ID : INVALID_ID;
        }

        @Override
        protected void getVisibleVirtualViews(List<Integer> virtualViewIds) {
            if (isButton()) {
                virtualViewIds.add(BADGE_ID);
            }
        }

        @Override
        @SuppressWarnings("deprecation")
        protected void onPopulateNodeForVirtualView(int virtualViewId, AccessibilityNodeInfoCompat node) {
            final String path = serverPath;
            final int state = path == null ? WebDavDownloads.NONE : WebDavDownloads.get().stateOf(path);
            node.setContentDescription(getContext().getString(state == WebDavDownloads.ACTIVE ? R.string.webdav_badge_cancel
                    : state == WebDavDownloads.QUEUED ? R.string.webdav_badge_waiting : R.string.webdav_badge_download));
            node.setClassName(android.widget.Button.class.getName());
            node.setClickable(true);
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK);
            // the helper needs bounds even before the first layout
            node.setBoundsInParent(touchBounds.isEmpty() ? new Rect(0, 0, 1, 1) : touchBounds);
        }

        @Override
        protected boolean onPerformActionForVirtualView(int virtualViewId, int action, Bundle arguments) {
            if (virtualViewId == BADGE_ID && action == AccessibilityNodeInfoCompat.ACTION_CLICK && click()) {
                invalidateVirtualView(BADGE_ID);
                sendEventForVirtualView(BADGE_ID, AccessibilityEvent.TYPE_VIEW_CLICKED);
                return true;
            }
            return false;
        }
    }
}
