package com.foobnix.canvas.library;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.pdf.info.R;

/**
 * The marks that lie on a book's cover in a grid tile (DHP 2026-12-05, library idea 3): the file
 * type as a small pill in the top left corner, the book menu (⋮) in the top right with a 48 dp
 * touch area, and the rare cloud mark (Dropbox, Google Drive, OneDrive) in the bottom left.
 * The pill and the round behind ⋮ are the paper's surface colour with ink on it, so they read on
 * any cover, light or dark, busy or plain.
 * <p>
 * {@link #paint} runs in both looks: with the canvas look on ({@link LibraryRows#isOn}) the pill
 * takes the canvas's JetBrains Mono label face; otherwise the system font in the same colours.
 */
public final class CoverOverlays {

    /** The touch area of ⋮ on a cover wide enough for it. */
    private static final int TARGET_DP = 48;
    /** The smallest touch area, on the narrowest covers (the setting goes down to 40 dp). */
    private static final int TARGET_MIN_DP = 32;
    /** The pill is left out when less than this is left beside ⋮ (the old grid hid the type on small covers too). */
    private static final int PILL_ROOM_DP = 38;

    private CoverOverlays() {
    }

    /**
     * Sizes the marks to a cover {@code coverDp} wide: ⋮ keeps a 48 dp touch area where the cover
     * is at least twice that, else half the cover; its round is the download badge's
     * ({@link CoverRound}: 30 dp, less on a small cover), the same distance from the cover's edge;
     * the pill stays clear of ⋮ or is hidden.
     *
     * @param showPill false when the pill is not wanted at all
     */
    public static void fit(TextView pill, ImageView menu, int coverDp, boolean showPill) {
        try {
            final int targetDp = targetDp(coverDp);
            if (menu != null) {
                final CoverRound.InArea in = round(coverDp);
                final ViewGroup.LayoutParams lp = menu.getLayoutParams();
                if (lp != null && (lp.width != in.area || lp.height != in.area)) {
                    lp.width = in.area;
                    lp.height = in.area;
                    menu.setLayoutParams(lp);
                }
                // the area fills the cover's top right corner: the mark sits in the round's middle
                menu.setPadding(in.markInner, in.markEdge, in.markEdge, in.markInner);
                final MenuFace face = menu.getBackground() instanceof MenuFace ? (MenuFace) menu.getBackground() : null;
                final int surface = CanvasLook.surface();
                if (face == null || !face.is(surface, in)) {
                    menu.setBackground(new MenuFace(surface, in.roundInner, in.roundEdge));
                }
            }
            if (pill != null) {
                final int room = coverDp - targetDp - 6;
                final boolean fits = room >= PILL_ROOM_DP;
                pill.setVisibility(showPill && fits ? View.VISIBLE : View.GONE);
                pill.setMaxWidth(CanvasLook.dp(Math.max(PILL_ROOM_DP, room)));
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The round of ⋮ on a cover {@code coverDp} wide (a cover is never wider than it is tall). */
    static CoverRound.InArea round(int coverDp) {
        final float d = CoverRound.diameter(CanvasLook.dp(coverDp), CanvasLook.dp(CoverRound.MAX_DP));
        return CoverRound.inArea(CanvasLook.dp(targetDp(coverDp)), d,
                CoverRound.margin(d, CanvasLook.dp(CoverRound.MARGIN_MIN_DP)));
    }

    static int targetDp(int coverDp) {
        return Math.max(TARGET_MIN_DP, Math.min(TARGET_DP, coverDp / 2));
    }

    /** Colours the pill, ⋮ and the cloud mark; {@code canvas}: the canvas look's fonts. */
    public static void paint(TextView pill, ImageView menu, ImageView cloud, CoverMarks marks, boolean canvas) {
        try {
            final int surface = CanvasLook.surface();
            if (pill != null) {
                pill.setTextColor(CanvasLook.ink());
                pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                pill.setAllCaps(true);
                if (canvas) {
                    pill.setTypeface(CanvasLook.mono(pill.getContext(), 500));
                    pill.setLetterSpacing(0.04f);
                } else {
                    pill.setTypeface(Typeface.DEFAULT_BOLD);
                    pill.setLetterSpacing(0f);
                }
                if (!(pill.getBackground() instanceof PillFace) || ((PillFace) pill.getBackground()).fill != surface) {
                    pill.setBackground(new PillFace(surface));
                }
                final int h = CanvasLook.dp(5), v = CanvasLook.dp(1);
                pill.setPadding(h, v, h, v);
            }
            if (menu != null) {
                menu.setImageTintList(null);
                menu.setColorFilter(canvas ? CanvasLook.ink2() : CanvasLook.ink(), PorterDuff.Mode.SRC_ATOP);
                menu.setImageAlpha(255);
                // the round is sized by fit(); here it only follows the theme's surface
                if (menu.getBackground() instanceof MenuFace) {
                    final MenuFace face = (MenuFace) menu.getBackground();
                    if (face.surface != surface) {
                        menu.setBackground(new MenuFace(surface, face.inner, face.edge));
                    }
                } else {
                    // never fitted: a round 4 dp short of the area's edge, as before
                    final int inset = Math.max(0, menu.getPaddingLeft() - CanvasLook.dp(4));
                    menu.setBackground(new MenuFace(surface, inset, inset));
                }
            }
            if (cloud != null) {
                // the service's own coloured logo, on a small round of the surface
                if (!(cloud.getBackground() instanceof PillFace) || ((PillFace) cloud.getBackground()).fill != surface) {
                    final PillFace round = new PillFace(surface);
                    round.setShape(GradientDrawable.OVAL);
                    cloud.setBackground(round);
                }
            }
            if (marks != null) {
                marks.colors(CanvasLook.accent(), CanvasLook.line(), surface, CanvasLook.sensor());
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The reading state in words, for the tile's description ("42% read"); "" when there is none. */
    public static String say(Context c, int state, Float progress) {
        if (c == null) {
            return "";
        }
        if (state == CoverState.READING) {
            return c.getString(R.string.cover_read_percent, CoverState.percent(progress));
        }
        if (state == CoverState.FINISHED) {
            return c.getString(R.string.cover_finished);
        }
        if (state == CoverState.NEW) {
            return c.getString(R.string.cover_not_opened);
        }
        return "";
    }

    /** The pill's (and the cloud mark's) fill; the colour is kept to skip a rebuild on rebind. */
    static final class PillFace extends GradientDrawable {
        final int fill;

        PillFace(int fill) {
            this.fill = fill;
            setShape(RECTANGLE);
            setCornerRadius(CanvasLook.dp(4));
            setColor(fill);
        }
    }

    /**
     * The surface round behind ⋮, with an ink press that stays inside it. The round lies in the
     * top right corner of the button's area: {@code edge} from the top and the right, {@code inner}
     * from the left and the bottom.
     */
    static final class MenuFace extends RippleDrawable {
        final int surface, inner, edge;

        MenuFace(int surface, int inner, int edge) {
            super(ColorStateList.valueOf((CanvasLook.ink() & 0x00FFFFFF) | 0x1F000000), round(surface, inner, edge), null);
            this.surface = surface;
            this.inner = inner;
            this.edge = edge;
        }

        boolean is(int surface, CoverRound.InArea in) {
            return this.surface == surface && inner == in.roundInner && edge == in.roundEdge;
        }

        private static InsetDrawable round(int surface, int inner, int edge) {
            final GradientDrawable oval = new GradientDrawable();
            oval.setShape(GradientDrawable.OVAL);
            oval.setColor(surface);
            return new InsetDrawable(oval, inner, edge, edge, inner);
        }
    }
}
