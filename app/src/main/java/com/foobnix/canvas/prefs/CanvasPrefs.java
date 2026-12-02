package com.foobnix.canvas.prefs;

import android.app.Activity;
import android.view.View;
import android.widget.TextView;

import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;

/**
 * The canvas row of the library preferences ({@code layout/canvas_t01_prefs}, included once in
 * {@code fragment_preferences}): the way to the Assisted reading page ({@link AssistPage}) with how
 * many features are on. {@code PrefFragment2} calls {@link #bind} once; nothing else of the
 * preferences changes. (The Canvas look switch that stood here is gone: the look is always on,
 * except in the Ink theme.)
 */
public final class CanvasPrefs {

    private CanvasPrefs() {
    }

    public static void bind(final Activity a, final View root) {
        if (a == null || root == null) {
            return;
        }
        final TextView assist = root.findViewById(R.id.canvas_t01_assist);
        if (assist != null) {
            assist.setText(AssistPage.summary(a));
            TintUtil.asLinkButton(assist);
            assist.setOnClickListener(v -> AssistPage.show(a, () -> assist.setText(AssistPage.summary(a))));
        }
    }
}
