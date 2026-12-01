package com.foobnix.canvas.dialogs;

import android.content.res.ColorStateList;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import androidx.appcompat.widget.SwitchCompat;

import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;

/**
 * The canvas look of the plain controls a settings screen is made of, shared by the library's
 * Preferences ({@code PrefsLook}) and the reader's settings panels ({@link PanelLook}): check
 * boxes, radio buttons and switches, value buttons, seek bars, marks and section labels. Every
 * colour is a {@link CanvasLook} token, on the app's day or night surface.
 * <p>
 * Callers check {@link CanvasLook#isOn()} first (Ink keeps the old controls).
 */
public final class Controls {

    /** The room a check box's own mark takes before its text: the indent of a sub-option. */
    public static final int INDENT_DP = 32;
    /** The narrowest value button, so a column of short values comes out one edge. */
    public static final int VALUE_MIN_DP = 112;

    private Controls() {
    }

    /** Ink text that greys to muted while disabled. */
    public static ColorStateList text(int color) {
        return new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{CanvasLook.muted(), color});
    }

    /** The mark of a box, radio or switch track: accent when on, muted off, a hairline disabled. */
    public static ColorStateList mark() {
        return new ColorStateList(
                new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                new int[]{CanvasLook.lineStrong(), CanvasLook.accent(), CanvasLook.muted()});
    }

    /** A check box, radio button or switch: Instrument Sans in ink, the mark in the accent. */
    public static void box(CompoundButton b, float sp) {
        if (b == null) {
            return;
        }
        b.setTypeface(CanvasLook.ui(b.getContext(), 400));
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        b.setTextColor(text(CanvasLook.ink()));
        b.setAllCaps(false);
        b.setMinHeight(CanvasLook.target());
        b.setMinimumHeight(CanvasLook.target());
        tint(b);
    }

    /** Only the colours of a box, radio or switch (its text left as it is). */
    public static void tint(CompoundButton b) {
        if (b == null) {
            return;
        }
        if (b instanceof Switch) {
            ((Switch) b).setThumbTintList(ColorStateList.valueOf(CanvasLook.ON_ACCENT));
            ((Switch) b).setTrackTintList(mark());
        } else if (b instanceof SwitchCompat) {
            ((SwitchCompat) b).setThumbTintList(ColorStateList.valueOf(CanvasLook.ON_ACCENT));
            ((SwitchCompat) b).setTrackTintList(mark());
        } else {
            b.setButtonTintList(mark());
        }
    }

    /**
     * A value or action button (a {@code textLink} drawn as a button): outlined on the page
     * colour, the word in the accent, 40 dp tall, at least {@link #VALUE_MIN_DP} wide.
     */
    public static void button(TextView t) {
        if (t == null) {
            return;
        }
        t.setBackground(CanvasParts.secondaryButton());
        t.setTextColor(text(CanvasLook.accent()));
        t.setTypeface(CanvasLook.ui(t.getContext(), 500));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, CanvasLook.TEXT_TITLE);
        t.setAllCaps(false);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(CanvasLook.dp(40));
        t.setMinimumHeight(CanvasLook.dp(40));
        t.setMinWidth(CanvasLook.dp(VALUE_MIN_DP));
        t.setPadding(CanvasLook.dp(12), 0, CanvasLook.dp(12), 0);
        for (android.graphics.drawable.Drawable icon : t.getCompoundDrawables()) {
            if (icon != null) {
                icon.mutate().setColorFilter(CanvasLook.accent(), android.graphics.PorterDuff.Mode.SRC_IN);
            }
        }
    }

    /** A section head: a muted JetBrains Mono uppercase label, no fill. */
    public static void label(TextView t) {
        if (t == null) {
            return;
        }
        t.setBackground(null);
        CanvasParts.label(t, false);
    }

    public static void seek(SeekBar s) {
        if (s == null) {
            return;
        }
        final ColorStateList accent = ColorStateList.valueOf(CanvasLook.accent());
        s.setProgressTintList(accent);
        s.setThumbTintList(accent);
        s.setProgressBackgroundTintList(ColorStateList.valueOf(CanvasLook.lineStrong()));
    }

    public static void progress(ProgressBar p) {
        if (p == null) {
            return;
        }
        p.setIndeterminateTintList(ColorStateList.valueOf(CanvasLook.accent()));
        p.setProgressTintList(ColorStateList.valueOf(CanvasLook.accent()));
    }

    /** A plain mark (an icon naming a row, a small tool button): the second ink. */
    public static void mark(ImageView img) {
        if (img == null) {
            return;
        }
        img.setImageTintList(ColorStateList.valueOf(CanvasLook.ink2()));
    }

    /** A divider line: a hairline. */
    public static void rule(View v) {
        if (v != null) {
            v.setBackgroundColor(CanvasLook.line());
        }
    }
}
