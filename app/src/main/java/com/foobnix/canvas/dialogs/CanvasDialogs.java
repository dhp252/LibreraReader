package com.foobnix.canvas.dialogs;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListPopupWindow;
import android.widget.TextView;

import com.foobnix.android.utils.BaseItemLayoutAdapter;
import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.pdf.info.R;

import java.util.List;

/**
 * The app's shared dialogs and popup menus in the canvas look (T9): the sheet in the page colour
 * (night tokens on a dark window), the title 17sp 600 in ink, the message in Instrument Sans, the
 * positive button an accent fill and the others accent text, text fields as rounded wells.
 * <p>
 * Every method does nothing unless {@link CanvasLook#isOn()} (any theme but Ink), so in the Ink
 * theme the call sites keep their old look. Call after
 * {@code show()}: the dialog's views exist only then.
 */
public final class CanvasDialogs {

    private CanvasDialogs() {
    }

    /** Restyles a shown dialog; the title is left as written (it may be a book's or a chapter's). */
    public static AlertDialog style(AlertDialog d) {
        return apply(d, false);
    }

    /**
     * Restyles a shown dialog whose title and buttons are the app's own strings: in English they
     * are also set in sentence case ("Contrast and Brightness" → "Contrast and brightness").
     */
    public static AlertDialog styleBuilt(AlertDialog d) {
        return apply(d, true);
    }

    private static AlertDialog apply(AlertDialog d, boolean sentence) {
        if (d == null || !CanvasLook.isOn()) {
            return d;
        }
        try {
            final Context c = d.getContext();
            final Tone t = Tone.of(c);
            final boolean english = sentence && isEnglish(c);
            final Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(t.sheet());
            }

            final int titleId = c.getResources().getIdentifier("alertTitle", "id", "android");
            final View title = titleId == 0 ? null : d.findViewById(titleId);
            if (title instanceof TextView) {
                final TextView tv = (TextView) title;
                t.text(tv, 17, 600, t.ink());
                if (english && tv.getText() != null) {
                    tv.setText(CanvasText.sentenceCase(tv.getText().toString()));
                }
            }
            final View message = d.findViewById(android.R.id.message);
            if (message instanceof TextView) {
                t.text((TextView) message, CanvasLook.TEXT_BODY, 400, t.ink2());
                ((TextView) message).setLineSpacing(0, 1.25f);
            }

            primary(d.getButton(AlertDialog.BUTTON_POSITIVE), t, english);
            quiet(d.getButton(AlertDialog.BUTTON_NEGATIVE), t, english);
            quiet(d.getButton(AlertDialog.BUTTON_NEUTRAL), t, english);

            final View custom = d.findViewById(android.R.id.custom);
            if (custom != null) {
                fields(custom, t);
                boxes(custom, t);
                // last: a mark left white (or black) on the sheet takes the sheet's ink
                com.foobnix.canvas.ContrastGuard.apply(custom, t.bg());
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return d;
    }

    static boolean isEnglish(Context c) {
        try {
            return CanvasText.isEnglish(c.getResources().getConfiguration().getLocales().get(0).getLanguage());
        } catch (Exception e) {
            return false;
        }
    }

    /** The filled accent button. */
    static void primary(Button b, Tone t, boolean english) {
        if (b == null) {
            return;
        }
        button(b, t, english);
        b.setTextColor(new ColorStateList(new int[][]{{-android.R.attr.state_enabled}, {}},
                new int[]{t.muted(), t.onAccent()}));
        b.setBackground(t.primary());
        b.setPadding(CanvasLook.dp(18), 0, CanvasLook.dp(18), 0);
        if (b.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) b.getLayoutParams();
            lp.leftMargin = CanvasLook.dp(8);
            b.setLayoutParams(lp);
        }
    }

    /** A text button in accent. */
    static void quiet(Button b, Tone t, boolean english) {
        if (b == null) {
            return;
        }
        button(b, t, english);
        b.setTextColor(t.textColors(t.accent()));
        b.setBackground(t.ripple());
        b.setPadding(CanvasLook.dp(14), 0, CanvasLook.dp(14), 0);
    }

    private static void button(Button b, Tone t, boolean english) {
        b.setAllCaps(false);
        b.setTypeface(CanvasLook.ui(b.getContext(), 600));
        b.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, CanvasLook.TEXT_BODY);
        b.setLetterSpacing(0f);
        b.setMinHeight(CanvasLook.target());
        b.setMinimumHeight(CanvasLook.target());
        b.setStateListAnimator(null);
        if (english && b.getText() != null) {
            b.setText(CanvasText.sentenceCase(b.getText().toString()));
        }
    }

    /** Text fields under a view as the canvas's rounded wells. */
    static void fields(View v, Tone t) {
        if (v instanceof EditText) {
            field((EditText) v, t);
        } else if (v instanceof ViewGroup) {
            final ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                fields(g.getChildAt(i), t);
            }
        }
    }

    /**
     * The boxes, radios and switches under a view: the mark in the accent of the dialog's own
     * surface (the dialog theme keeps the platform's teal otherwise).
     */
    static void boxes(View v, Tone t) {
        if (v instanceof android.widget.CompoundButton) {
            final ColorStateList mark = new ColorStateList(
                    new int[][]{{-android.R.attr.state_enabled}, {android.R.attr.state_checked}, {}},
                    new int[]{t.lineStrong(), t.accent(), t.muted()});
            if (v instanceof android.widget.Switch) {
                ((android.widget.Switch) v).setTrackTintList(mark);
            } else {
                ((android.widget.CompoundButton) v).setButtonTintList(mark);
            }
        } else if (v instanceof ViewGroup) {
            final ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                boxes(g.getChildAt(i), t);
            }
        }
    }

    static void field(EditText e, Tone t) {
        e.setBackground(t.field());
        e.setTypeface(CanvasLook.ui(e.getContext(), 400));
        e.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, CanvasLook.TEXT_BODY);
        e.setTextColor(t.ink());
        e.setHintTextColor(t.muted());
        e.setPadding(CanvasLook.dp(12), CanvasLook.dp(10), CanvasLook.dp(12), CanvasLook.dp(10));
        e.setMinHeight(CanvasLook.target());
        if (e.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) e.getLayoutParams();
            lp.topMargin = Math.max(lp.topMargin, CanvasLook.dp(4));
            lp.bottomMargin = Math.max(lp.bottomMargin, CanvasLook.dp(4));
            e.setLayoutParams(lp);
        }
    }

    // ------------------------------------------------------------------ MyPopupMenu

    /** The popup's sheet: page colour, hairline, the canvas's large round. */
    /**
     * The colours an AI menu row's icon takes in a popup over {@code c} (MyPopupMenu), in the
     * app theme's day or night: {stored, asks the API}. Stored is the accent at full strength; the other is muted and faded toward
     * the menu's background, so a result that is here stands out (DHP 2026-12-02).
     */
    /**
     * The status word at the end of a menu row ("Ready" in the AI menu): the accent on its tint,
     * in a pill, so a done row reads at a glance (DHP 2026-12-02). Without the canvas look, the
     * theme colour in a ring.
     */
    public static void statusPill(TextView v) {
        if (v == null) {
            return;
        }
        final int padH = CanvasLook.dp(10);
        final int padV = CanvasLook.dp(3);
        v.setPadding(padH, padV, padH, padV);
        v.setAllCaps(false);
        v.setSingleLine(true);
        v.setGravity(android.view.Gravity.CENTER);
        if (v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            final ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            lp.leftMargin = CanvasLook.dp(8);
            lp.rightMargin = CanvasLook.dp(12);
            v.setLayoutParams(lp);
        }
        if (CanvasLook.isOn()) {
            final Tone t = Tone.of(v.getContext());
            t.text(v, 12f, 600, t.accent());
            v.setBackground(com.foobnix.canvas.CanvasParts.round(t.accentTint(), t.accentTint(), CanvasLook.dp(12)));
        } else {
            final int color = com.foobnix.pdf.info.TintUtil.color;
            v.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);
            v.setTextColor(color);
            v.setBackground(com.foobnix.canvas.CanvasParts.round(Color.TRANSPARENT, color, CanvasLook.dp(12)));
        }
    }

    public static int[] storedColors(Context c) {
        final Tone t = Tone.of(c);
        return new int[]{t.accent(), androidx.core.graphics.ColorUtils.blendARGB(t.muted(), t.bg(), 0.45f)};
    }

    public static void popup(ListPopupWindow p, Context c) {
        if (p == null || !CanvasLook.isOn()) {
            return;
        }
        final Tone t = Tone.of(c);
        p.setBackgroundDrawable(com.foobnix.canvas.CanvasParts.round(t.bg(), t.line(),
                CanvasLook.dp(CanvasLook.RADIUS_LARGE_DP)));
    }

    /**
     * A row of MyPopupMenu (item_dict_line), after the menu filled it: 15sp Instrument Sans in ink
     * on a 44 dp row, a head as a mono label, icons in ink-2, a trailing ✓ or › in accent.
     *
     * @param ownFont  the row shows a font by its own face (font menus): its face is kept
     * @param tintIcon the row's icon is a plain mark (not an app icon, not an on/off state)
     */
    public static void menuRow(View row, boolean head, boolean ownFont, boolean tintIcon) {
        if (row == null || !CanvasLook.isOn()) {
            return;
        }
        final Tone t = Tone.of(row.getContext());
        final ViewGroup.LayoutParams lp = row.getLayoutParams();
        if (lp != null && lp.height > 0 && lp.height < CanvasLook.target()) {
            lp.height = CanvasLook.target();
            row.setLayoutParams(lp);
        }
        row.setMinimumHeight(CanvasLook.target());

        final TextView text = row.findViewById(R.id.text1);
        if (text != null) {
            if (head) {
                t.label(text, false);
                text.setPaintFlags(text.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
            } else {
                if (ownFont) {
                    text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, CanvasLook.TEXT_BODY);
                    text.setTextColor(t.ink());
                } else {
                    t.text(text, CanvasLook.TEXT_BODY, 500, t.ink());
                }
                accentMark(text, t);
            }
        }
        final CheckBox box = row.findViewById(R.id.checkbox1);
        if (box != null && box.getVisibility() == View.VISIBLE) {
            t.text(box, CanvasLook.TEXT_BODY, 500, t.ink());
            box.setButtonTintList(ColorStateList.valueOf(t.accent()));
        }
        if (tintIcon) {
            for (int id : new int[]{R.id.image1, R.id.imageEnd}) {
                final View icon = row.findViewById(id);
                if (icon instanceof ImageView && icon.getVisibility() == View.VISIBLE) {
                    ((ImageView) icon).setColorFilter(t.ink2(), PorterDuff.Mode.SRC_ATOP);
                }
            }
        }
    }

    /**
     * The rows of a list dialog ({@code AlertDialog.Builder.setAdapter} in place of
     * {@code setItems}) drawn as {@link #menuRow} draws MyPopupMenu's: an icon from
     * {@code icons} (0 = none, the name still starts in the same column) in ink-2 in front of each
     * name, the symbol an old name carried in front of it as an icon taken off
     * ({@link CanvasText#withoutGlyph}). Positions are those of {@code names}, so the dialog's
     * click listener stays as it was.
     */
    public static ListAdapter menu(Context c, List<String> names, final List<Integer> icons) {
        return new BaseItemLayoutAdapter<String>(c, R.layout.item_dict_line, names) {
            @Override
            public void populateView(View layout, int position, String name) {
                final TextView text = layout.findViewById(R.id.text1);
                text.setText(CanvasText.withoutGlyph(name));
                layout.findViewById(R.id.profileLetter).setVisibility(View.GONE);
                layout.findViewById(R.id.checkbox1).setVisibility(View.GONE);
                layout.findViewById(R.id.imageEnd).setVisibility(View.GONE);
                final ImageView icon = layout.findViewById(R.id.image1);
                final int res = icons != null && position < icons.size() && icons.get(position) != null
                        ? icons.get(position) : 0;
                if (res != 0) {
                    icon.setVisibility(View.VISIBLE);
                    icon.setImageResource(res);
                } else {
                    icon.setVisibility(View.INVISIBLE);
                }
                menuRow(layout, false, false, true);
            }
        };
    }

    /** A done mark (✓) or a "more" mark (›) at the end of a row, in accent. */
    private static void accentMark(TextView text, Tone t) {
        final CharSequence s = text.getText();
        if (s == null || s.length() == 0) {
            return;
        }
        final String str = s.toString();
        int at = -1;
        for (String mark : new String[]{"✓", "›"}) {
            final int i = str.lastIndexOf(mark);
            if (i >= 0 && str.substring(i + 1).trim().isEmpty()) {
                at = i;
                break;
            }
        }
        if (at < 0) {
            return;
        }
        final SpannableString span = new SpannableString(str);
        span.setSpan(new ForegroundColorSpan(t.accent()), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setText(span);
    }
}
