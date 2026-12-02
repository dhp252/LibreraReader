package com.foobnix.canvas.dialogs;

import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.view.CustomColorView;

/**
 * What a reader settings panel holds ({@code DragingDialogs}: Preferences, Advanced settings,
 * Reading settings, Status bar, Page flipping, Crop, Split pages...) in the canvas look. The panel's
 * frame and head are {@code PopupLook}'s; this paints its content, after the old colour pass
 * ({@code TxtUtils.updateAllLinks}) has run:
 * <ul>
 * <li>section heads (the {@code textSectionTitle} bars, the AI head) as muted mono labels, no fill;</li>
 * <li>check boxes, radios and switches in ink with the accent mark ({@link Controls#box});</li>
 * <li>value buttons outlined with the word in the accent, all ending on the panel's right edge and
 * at least {@link Controls#VALUE_MIN_DP} wide, so they stand in one column; the label beside
 * each takes the rest of the row and may wrap;</li>
 * <li>rows at least 44 dp, every row on the same left gutter: stray margins of 1 to 10 dp go,
 * the indent of a sub-option becomes one step ({@link Controls#INDENT_DP});</li>
 * <li>marks in the second ink, dividers as hairlines, seek bars in the accent.</li>
 * </ul>
 * Colour samples (day/night colours, link colours, the font preview) keep their own colours.
 * <p>
 * A settings panel marks its content with {@link #settings(View)}; {@code PopupLook.chrome} then
 * calls {@link #paint(View)} at the end of {@code DragingPopup.show}. Safe to run more than once.
 * Nothing here runs unless {@link CanvasLook#isOn()} (Ink keeps the old panels).
 */
public final class PanelLook {

    private static final String PANEL = "canvas_panel";
    private static final String TITLE = "panel_title";
    private static final String SMALL = "panel_small";
    private static final String BODY = "panel_body";

    /** Views drawn in colours chosen on purpose: samples of the reader's own colours and fonts. */
    private static final int[] KEEP = {R.id.onDayColor, R.id.onNigthColor, R.id.preColors, R.id.fontSizeSamle,
            R.id.fontNamePreview, R.id.fontNamePreview2};

    private PanelLook() {
    }

    /** Marks a settings panel's content for {@link #paint}; returns it, for {@code return PanelLook.settings(view);}. */
    public static View settings(View content) {
        if (content != null) {
            content.setTag(R.id.canvas_t07_role, PANEL);
        }
        return content;
    }

    public static boolean isSettings(View content) {
        return content != null && PANEL.equals(content.getTag(R.id.canvas_t07_role));
    }

    /** Paints a marked panel content; anything else is left alone. */
    public static void paint(View content) {
        if (!CanvasLook.isOn() || !isSettings(content)) {
            return;
        }
        try {
            walk(content);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private static void walk(View v) {
        if (v == null || keep(v)) {
            return;
        }
        final Object tag = v.getTag();
        if (tag != null && tag.toString().startsWith("with_tint")) {
            Controls.rule(v);
            return;
        }
        if (isHead(v)) {
            head(v);
            return;
        }
        gutter(v);
        if (v instanceof ViewGroup) {
            if (v instanceof LinearLayout && ((LinearLayout) v).getOrientation() == LinearLayout.HORIZONTAL) {
                row((LinearLayout) v);
            }
            final ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                walk(g.getChildAt(i));
            }
            return;
        }
        if (v instanceof EditText) {
            field((EditText) v);
        } else if (v instanceof CompoundButton) {
            Controls.box((CompoundButton) v, CanvasLook.TEXT_TITLE);
        } else if (v instanceof Button || (v instanceof TextView && isLink(v))) {
            Controls.button((TextView) v);
        } else if (v instanceof TextView) {
            text((TextView) v);
        } else if (v instanceof SeekBar) {
            Controls.seek((SeekBar) v);
        } else if (v instanceof ProgressBar) {
            Controls.progress((ProgressBar) v);
        } else if (v instanceof ImageView) {
            if (((ImageView) v).getImageTintList() != null) {
                Controls.mark((ImageView) v);
            }
        }
    }

    private static boolean keep(View v) {
        if ("no_tint".equals(v.getTag()) || v instanceof CustomColorView) {
            return true;
        }
        final int id = v.getId();
        if (id == View.NO_ID) {
            return false;
        }
        for (int k : KEEP) {
            if (k == id) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLink(View v) {
        final Object tag = v.getTag();
        return "textLink".equals(tag);
    }

    /** A section head: the textSectionTitle style (tagged textLinkWhite), or the AI head. */
    private static boolean isHead(View v) {
        if (!(v instanceof TextView) || v instanceof CompoundButton) {
            return false;
        }
        return v.getId() == R.id.aiHeader || "textLinkWhite".equals(v.getTag());
    }

    private static void head(View v) {
        final TextView t = (TextView) v;
        Controls.label(t);
        t.setPadding(0, CanvasLook.dp(18), 0, CanvasLook.dp(6));
        if (t.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) t.getLayoutParams();
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            t.setLayoutParams(lp);
        }
    }

    /**
     * One left gutter for every row: a stray margin (1 to 10 dp, set row by row in the old
     * layouts) goes; a wider one is a sub-option's indent and becomes one step.
     */
    public static void gutter(View v) {
        if (!(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)
                || !(v.getParent() instanceof LinearLayout)
                || ((LinearLayout) v.getParent()).getOrientation() != LinearLayout.VERTICAL) {
            return;
        }
        final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
        final int left = lp.leftMargin;
        final int want = left >= CanvasLook.dp(12) ? CanvasLook.dp(Controls.INDENT_DP) : 0;
        if (left != want) {
            lp.leftMargin = want;
            v.setLayoutParams(lp);
        }
    }

    /**
     * A row: at least 44 dp, its content on the middle line. A row of one label and one value
     * button is laid out as two columns: the label takes the room left and may wrap, the button
     * stands at the right edge.
     */
    private static void row(LinearLayout r) {
        r.setMinimumHeight(CanvasLook.target());
        final int g = r.getGravity();
        if ((g & Gravity.VERTICAL_GRAVITY_MASK) != Gravity.CENTER_VERTICAL) {
            r.setGravity((g & ~Gravity.VERTICAL_GRAVITY_MASK) | Gravity.CENTER_VERTICAL);
        }
        columns(r);
        pair(r);
    }

    /**
     * A row of two or more buttons and nothing else ("Restore defaults" beside "Apply"): equal
     * widths over the whole row, 8 dp apart, so the pair lines up with the rows above it.
     */
    public static void pair(LinearLayout r) {
        int buttons = 0;
        for (int i = 0; i < r.getChildCount(); i++) {
            final View c = r.getChildAt(i);
            if (c.getVisibility() == View.GONE) {
                continue;
            }
            if (!(c instanceof TextView) || !isLink(c) || !(c.getLayoutParams() instanceof LinearLayout.LayoutParams)) {
                return;
            }
            buttons++;
        }
        if (buttons < 2) {
            return;
        }
        wide(r);
        boolean first = true;
        for (int i = 0; i < r.getChildCount(); i++) {
            final View c = r.getChildAt(i);
            if (c.getVisibility() == View.GONE) {
                continue;
            }
            final LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) c.getLayoutParams();
            lp.width = 0;
            lp.weight = 1;
            lp.leftMargin = first ? 0 : CanvasLook.dp(8);
            lp.rightMargin = 0;
            c.setLayoutParams(lp);
            ((TextView) c).setMinWidth(0);
            first = false;
        }
    }

    /**
     * A row made as wide as its card or panel: itself and the columns holding it that were only
     * as wide as their content, so the right-hand column lines up across sections.
     */
    private static void wide(View row) {
        View v = row;
        for (int depth = 0; depth < 3 && v != null; depth++) {
            final ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp == null || lp.width != ViewGroup.LayoutParams.WRAP_CONTENT) {
                return;
            }
            lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            v.setLayoutParams(lp);
            if (!(v.getParent() instanceof LinearLayout)
                    || ((LinearLayout) v.getParent()).getOrientation() != LinearLayout.VERTICAL) {
                return;
            }
            v = (View) v.getParent();
        }
    }

    public static void columns(LinearLayout r) {
        TextView label = null;
        View spacer = null;
        TextView value = null;
        for (int i = 0; i < r.getChildCount(); i++) {
            final View c = r.getChildAt(i);
            if (c.getVisibility() == View.GONE) {
                continue;
            }
            if (label == null && value == null && spacer == null && c.getClass() == View.class) {
                spacer = c; // the empty label of a button that stands under the one above it
            } else if (label == null && value == null && spacer == null && c instanceof TextView
                    && !(c instanceof CompoundButton) && !isLink(c) && !(c instanceof EditText)) {
                label = (TextView) c;
            } else if ((label != null || spacer != null) && value == null && c instanceof TextView && isLink(c)) {
                value = (TextView) c;
            } else {
                return; // anything else in the row: left as laid out
            }
        }
        if ((label == null && spacer == null) || value == null) {
            return;
        }
        wide(r);
        final View first = label != null ? label : spacer;
        if (first.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            final LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) first.getLayoutParams();
            lp.width = 0;
            lp.weight = 1;
            lp.leftMargin = 0;
            first.setLayoutParams(lp);
            first.setMinimumWidth(0);
        }
        if (label != null) {
            label.setSingleLine(false);
            label.setMaxLines(3);
            label.setMinWidth(0);
        }
        if (value.getLayoutParams() instanceof LinearLayout.LayoutParams) {
            final LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) value.getLayoutParams();
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.weight = 0;
            lp.leftMargin = CanvasLook.dp(12);
            lp.rightMargin = 0;
            lp.topMargin = lp.bottomMargin = CanvasLook.dp(4);
            value.setLayoutParams(lp);
        }
    }

    /**
     * Plain text: a row's title (bold in the layout, or standing in a row) in ink, small print
     * muted, a paragraph in the second ink. Sorted once (kept under the role tag), as the sizes
     * and faces it is sorted by are the ones this sets.
     */
    private static void text(TextView t) {
        Object role = t.getTag(R.id.canvas_t07_role);
        if (role == null) {
            final float sp = t.getTextSize() / Math.max(0.1f, t.getResources().getDisplayMetrics().scaledDensity);
            final Typeface face = t.getTypeface();
            final boolean inRow = t.getParent() instanceof LinearLayout
                    && ((LinearLayout) t.getParent()).getOrientation() == LinearLayout.HORIZONTAL;
            role = sp < 12.5f ? SMALL : (face != null && face.isBold()) || inRow ? TITLE : BODY;
            t.setTag(R.id.canvas_t07_role, role);
        }
        if (SMALL.equals(role)) {
            CanvasParts.secondary(t);
        } else if (TITLE.equals(role)) {
            CanvasParts.text(t, CanvasLook.TEXT_TITLE, 500);
        } else {
            CanvasParts.text(t, 13f, 400);
            t.setTextColor(CanvasLook.ink2());
        }
        t.setAllCaps(false);
    }

    private static void field(EditText e) {
        e.setBackground(CanvasParts.field());
        e.setTypeface(CanvasLook.ui(e.getContext(), 400));
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, CanvasLook.TEXT_BODY);
        e.setTextColor(CanvasLook.ink());
        e.setHintTextColor(CanvasLook.muted());
        e.setPadding(CanvasLook.dp(12), CanvasLook.dp(8), CanvasLook.dp(12), CanvasLook.dp(8));
        e.setMinHeight(CanvasLook.target());
    }
}
