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
     * Sizes the marks to a cover {@code coverDp} wide: ⋮ keeps 48 dp where the cover is at least
     * twice that, else half the cover; the pill stays clear of ⋮ or is hidden.
     *
     * @param showPill false when the pill is not wanted at all
     */
    public static void fit(TextView pill, ImageView menu, int coverDp, boolean showPill) {
        try {
            final int targetDp = targetDp(coverDp);
            if (menu != null) {
                final ViewGroup.LayoutParams lp = menu.getLayoutParams();
                final int target = CanvasLook.dp(targetDp);
                if (lp != null && (lp.width != target || lp.height != target)) {
                    lp.width = target;
                    lp.height = target;
                    menu.setLayoutParams(lp);
                }
                // a 20 dp mark in a 48 dp area, in proportion on a smaller one
                final int pad = CanvasLook.dp(targetDp * 14 / TARGET_DP);
                menu.setPadding(pad, pad, pad, pad);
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
                // the round sits where the padding leaves the mark: 4 dp short of the area's edge
                final int inset = Math.max(0, menu.getPaddingLeft() - CanvasLook.dp(4));
                final int key = surface ^ (inset * 31);
                if (!(menu.getBackground() instanceof MenuFace) || ((MenuFace) menu.getBackground()).key != key) {
                    menu.setBackground(new MenuFace(surface, inset, key));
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

    /** The surface round behind ⋮, with an ink press that stays inside it. */
    static final class MenuFace extends RippleDrawable {
        final int key;

        MenuFace(int surface, int inset, int key) {
            super(ColorStateList.valueOf((CanvasLook.ink() & 0x00FFFFFF) | 0x1F000000), round(surface, inset), null);
            this.key = key;
        }

        private static InsetDrawable round(int surface, int inset) {
            final GradientDrawable oval = new GradientDrawable();
            oval.setShape(GradientDrawable.OVAL);
            oval.setColor(surface);
            return new InsetDrawable(oval, inset);
        }
    }
}
