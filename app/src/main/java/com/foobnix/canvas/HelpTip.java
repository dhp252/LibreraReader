package com.foobnix.canvas;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.dialogs.CanvasDialogs;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;

/**
 * A round "?" at the end of a setting whose name alone does not say what it does (DHP
 * 2026-12-02): a tap opens a short explanation. The setting keeps its own view and id; it is only
 * moved into a row with the "?" beside it.
 */
public final class HelpTip {

    private HelpTip() {
    }

    /**
     * Puts a "?" after {@code row}, a child of a vertical {@link LinearLayout}; a tap shows
     * {@code textRes} under the row's own text (or {@code title} when the row has none).
     */
    public static void add(final View row, final CharSequence title, final int textRes) {
        if (row == null || !(row.getParent() instanceof LinearLayout)) {
            return;
        }
        try {
            final Context c = row.getContext();
            final LinearLayout parent = (LinearLayout) row.getParent();
            final int index = parent.indexOfChild(row);
            final ViewGroup.LayoutParams old = row.getLayoutParams();

            final LinearLayout line = new LinearLayout(c);
            line.setOrientation(LinearLayout.HORIZONTAL);
            line.setGravity(Gravity.CENTER_VERTICAL);
            // the row's margins (an indent under a master switch) move to the line
            final LinearLayout.LayoutParams lineLp = old instanceof ViewGroup.MarginLayoutParams
                    ? new LinearLayout.LayoutParams((ViewGroup.MarginLayoutParams) old)
                    : new LinearLayout.LayoutParams(0, 0);
            lineLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
            lineLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            final LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (old instanceof ViewGroup.MarginLayoutParams) {
                rowLp.topMargin = ((ViewGroup.MarginLayoutParams) old).topMargin;
                rowLp.bottomMargin = ((ViewGroup.MarginLayoutParams) old).bottomMargin;
                lineLp.topMargin = 0;
                lineLp.bottomMargin = 0;
            }

            CharSequence name = title;
            if (row instanceof TextView && !(row instanceof android.widget.EditText)
                    && ((TextView) row).getText() != null && ((TextView) row).getText().length() > 0) {
                name = ((TextView) row).getText();
            }

            parent.removeViewAt(index);
            line.addView(row, rowLp);
            final int size = CanvasLook.target();
            line.addView(button(c, name, textRes), new LinearLayout.LayoutParams(size, size));
            parent.addView(line, index, lineLp);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The "?": a small ring in the accent, on a full touch target. */
    static View button(final Context c, final CharSequence title, final int textRes) {
        final int color = CanvasLook.isOn() ? CanvasLook.accent() : TintUtil.color;
        final TextView q = new TextView(c);
        q.setText("?");
        q.setGravity(Gravity.CENTER);
        q.setTextSize(13);
        q.setTypeface(Typeface.DEFAULT_BOLD);
        q.setTextColor(color);
        q.setIncludeFontPadding(false);
        final GradientDrawable ring = new GradientDrawable();
        ring.setShape(GradientDrawable.OVAL);
        ring.setColor(Color.TRANSPARENT);
        ring.setStroke(CanvasLook.dp(1) + 1, color);
        // the ring is 22dp inside the 44dp target
        final int inset = (CanvasLook.target() - CanvasLook.dp(22)) / 2;
        q.setBackground(new android.graphics.drawable.InsetDrawable(ring, inset));
        q.setContentDescription(c.getString(R.string.help_tip_what_is));
        q.setOnClickListener(v -> show(c, title, textRes));
        return q;
    }

    static void show(Context c, CharSequence title, int textRes) {
        try {
            final AlertDialog d = new AlertDialog.Builder(c)
                    .setTitle(title)
                    .setMessage(textRes)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
            CanvasDialogs.style(d);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The same for a check box or switch: its own text is the title. */
    public static void add(CompoundButton row, int textRes) {
        add(row, row == null ? "" : row.getText(), textRes);
    }
}
