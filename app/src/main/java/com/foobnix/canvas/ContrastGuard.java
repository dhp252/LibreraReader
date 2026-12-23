package com.foobnix.canvas;

import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.cardview.widget.CardView;

import com.foobnix.android.utils.LOG;
import com.foobnix.pdf.info.R;

/**
 * The last pass over a panel or a bar once everything else has coloured it: an icon or a word
 * that has all but vanished on the surface under it (contrast under 2:1, see ContrastMath.MIN_SEEN) is redrawn in that
 * surface's ink. It changes nothing that can already be seen.
 * <p>
 * Why (DHP 2026-12-02, "I don't want this situation to appear again"): many old code paths tint
 * marks white for the dark panels Yggdrasil had (TxtUtils.updateAllLinks and others). On the
 * canvas look's light paper those marks disappeared, one screen at a time. Rather than hunt each
 * one, every reader panel, the reader's bars and the canvas dialogs end with this guard.
 * <p>
 * Left alone: views tagged {@code no_tint} (app icons of dictionaries), the colour swatches
 * ({@code itColor}), icons given a colour filter directly (the annotation colour the reader
 * picked), icons with no tint (they keep their own colours), hints. A colour filter set through
 * TintUtil.setTintImageWithAlpha is guarded: it notes its colour in the view's markColor tag.
 */
public final class ContrastGuard {

    private ContrastGuard() {
    }

    /** Guards {@code root} and everything under it, which stands on {@code surface}. */
    public static void apply(View root, int surface) {
        if (root == null) {
            return;
        }
        try {
            walk(root, surface | 0xFF000000);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** Guards {@code root} on the surface found under it ({@link #surfaceOf}). */
    public static void apply(View root) {
        if (root != null) {
            apply(root, surfaceOf(root));
        }
    }

    private static void walk(View v, int surface) {
        if ("no_tint".equals(v.getTag()) || v.getId() == R.id.itColor) {
            return;
        }
        final Integer own = painted(v);
        if (own != null) {
            surface = ContrastMath.over(own, surface);
        }
        if (v instanceof ImageView) {
            final ImageView image = (ImageView) v;
            final ColorStateList tint = image.getImageTintList();
            final Object filtered = image.getTag(R.id.markColor);
            if (filtered instanceof Integer) {
                // tinted with a colour filter by TintUtil.setTintImageWithAlpha, which notes the colour
                final int wanted = (Integer) filtered;
                final int fixed = ContrastMath.readable(wanted, surface);
                if (fixed != wanted) {
                    image.setColorFilter(fixed, PorterDuff.Mode.SRC_ATOP);
                    image.setTag(R.id.markColor, fixed);
                }
            } else if (tint != null) {
                final int wanted = tint.getDefaultColor();
                final int fixed = ContrastMath.readable(wanted, surface);
                if (fixed != wanted) {
                    image.setImageTintList(ColorStateList.valueOf(fixed));
                }
            }
        } else if (v instanceof TextView && !(v instanceof EditText && ((EditText) v).getText().length() == 0)) {
            final TextView text = (TextView) v;
            final int wanted = text.getCurrentTextColor();
            final int fixed = ContrastMath.readable(wanted, surface);
            if (fixed != wanted) {
                text.setTextColor(fixed);
            }
        }
        if (v instanceof ViewGroup) {
            final ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                walk(group.getChildAt(i), surface);
            }
        }
    }

    /**
     * The colour under {@code view}: the first background painted on it or above it, else the
     * theme's own.
     */
    public static int surfaceOf(View view) {
        for (View v = view; v != null; v = v.getParent() instanceof View ? (View) v.getParent() : null) {
            final Integer c = painted(v);
            if (c != null && Color.alpha(c) >= 0xC0) {
                return c | 0xFF000000;
            }
        }
        if (view != null) {
            TypedArray a = null;
            try {
                a = view.getContext().getTheme().obtainStyledAttributes(new int[]{android.R.attr.colorBackground});
                return a.getColor(0, Color.WHITE) | 0xFF000000;
            } catch (Exception e) {
                LOG.e(e);
            } finally {
                if (a != null) {
                    a.recycle();
                }
            }
        }
        return CanvasLook.bg();
    }

    /** The colour a view's background fills with; null for one that fills nothing (a ring, a ripple). */
    private static Integer painted(View v) {
        if (v instanceof CardView) {
            final ColorStateList card = ((CardView) v).getCardBackgroundColor();
            return card == null ? null : nonClear(card.getDefaultColor());
        }
        final Drawable background = v.getBackground();
        if (background == null) {
            return null;
        }
        final Drawable current = background.getCurrent();
        if (current instanceof ColorDrawable) {
            return nonClear(((ColorDrawable) current).getColor());
        }
        if (current instanceof GradientDrawable && ((GradientDrawable) current).getColor() != null) {
            return nonClear(((GradientDrawable) current).getColor().getDefaultColor());
        }
        return null;
    }

    private static Integer nonClear(int color) {
        return Color.alpha(color) < 0x40 ? null : color;
    }
}
