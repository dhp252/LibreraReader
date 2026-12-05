package com.foobnix.canvas.library;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.pdf.info.R;

/**
 * "Removed from library · Undo" along the foot of the screen for a few seconds, in place of a
 * confirm dialog (library idea 11). The action has been done already when the bar shows; Undo puts
 * it back. Whatever must not happen before the bar is gone (deleting a file that was only hidden)
 * goes in {@code onCommit}: it runs once, when the bar times out, when another bar takes its place,
 * or when the screen goes away; never after Undo.
 * <p>
 * Canvas look: the raised surface with a strong hairline, ink text, Undo in accent. Ink theme: the
 * plain dark bar of the platform's snackbar.
 */
public final class UndoBar {

    /** How long Undo is offered. */
    public static final long SHOW_MS = 5000;
    /** With a screen reader on: long enough to hear the message and find the button. */
    public static final long SHOW_MS_ACCESSIBLE = 10000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The bar on screen, if any: a new bar makes its action final first. */
    private static UndoWindow current;
    private static View currentView;
    private static Runnable currentTimeout;

    private UndoBar() {
    }

    public static void show(Activity a, CharSequence message, Runnable undo) {
        show(a, message, undo, null);
    }

    /**
     * Shows the bar (call on the main thread, after the action was done).
     *
     * @param undo     puts it back; runs on the main thread
     * @param onCommit makes it final, once, when Undo can no longer be pressed; may be null
     */
    public static void show(Activity a, CharSequence message, Runnable undo, @Nullable Runnable onCommit) {
        commitCurrent();
        final UndoWindow window = new UndoWindow(undo, onCommit);
        final ViewGroup root = a == null || a.isFinishing() ? null : (ViewGroup) a.findViewById(android.R.id.content);
        if (root == null) {
            // nowhere to show Undo: the action stands
            window.commit();
            return;
        }
        final View bar;
        try {
            bar = build(a, message, window);
        } catch (Exception e) {
            LOG.e(e);
            window.commit();
            return;
        }
        final FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
        final int gutter = CanvasLook.dp(CanvasLook.GUTTER_DP);
        lp.leftMargin = gutter;
        lp.rightMargin = gutter;
        lp.bottomMargin = gutter + bottomOffset(a, root);
        root.addView(bar, lp);
        // the screen goes (back, rotation): Undo is gone with it, so the action stands
        bar.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                if (window.commit()) {
                    LOG.d("UndoBar", "committed: screen closed");
                }
                if (current == window) {
                    clear();
                }
            }
        });

        bar.setAlpha(0f);
        bar.setTranslationY(CanvasLook.dp(24));
        bar.animate().alpha(1f).translationY(0).setDuration(180).start();
        bar.announceForAccessibility(message);

        final Runnable timeout = () -> {
            window.commit();
            hide(bar);
            if (current == window) {
                clear();
            }
        };
        current = window;
        currentView = bar;
        currentTimeout = timeout;
        MAIN.postDelayed(timeout, isAccessible(a) ? SHOW_MS_ACCESSIBLE : SHOW_MS);
    }

    /** Makes the action of the bar on screen final and takes the bar away (e.g. a new action starts). */
    public static void commitCurrent() {
        final UndoWindow w = current;
        final View v = currentView;
        if (currentTimeout != null) {
            MAIN.removeCallbacks(currentTimeout);
        }
        clear();
        if (w != null) {
            w.commit();
        }
        if (v != null) {
            remove(v);
        }
    }

    private static void clear() {
        if (currentTimeout != null) {
            MAIN.removeCallbacks(currentTimeout);
        }
        current = null;
        currentView = null;
        currentTimeout = null;
    }

    private static View build(final Activity a, CharSequence message, final UndoWindow window) {
        final boolean canvas = CanvasLook.isOn();
        final LinearLayout bar = new LinearLayout(a);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setMinimumHeight(CanvasLook.dp(48));
        bar.setPadding(CanvasLook.dp(16), CanvasLook.dp(4), CanvasLook.dp(4), CanvasLook.dp(4));
        bar.setBackground(canvas
                ? CanvasParts.round(CanvasLook.surface2(), CanvasLook.lineStrong(), CanvasLook.radius())
                : CanvasParts.round(0xFF323232, 0, CanvasLook.dp(4)));
        bar.setElevation(CanvasLook.dp(6));
        bar.setClickable(true); // taps on the bar do not fall through to the list below

        final TextView text = new TextView(a);
        text.setText(message);
        text.setMaxLines(2);
        text.setEllipsize(TextUtils.TruncateAt.END);
        if (canvas) {
            CanvasParts.text(text, CanvasLook.TEXT_BODY - 1, 500);
        } else {
            text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            text.setTextColor(Color.WHITE);
        }
        bar.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView undo = new TextView(a);
        undo.setText(R.string.undo_bar_undo);
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(CanvasLook.dp(14), 0, CanvasLook.dp(14), 0);
        undo.setMinHeight(CanvasLook.target());
        undo.setMinWidth(CanvasLook.target());
        if (canvas) {
            CanvasParts.text(undo, CanvasLook.TEXT_BODY, 600);
            undo.setTextColor(CanvasLook.accent());
            undo.setBackground(CanvasParts.ripple(null));
        } else {
            undo.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            undo.setAllCaps(true);
            undo.setTextColor(0xFFFFD54F);
        }
        undo.setContentDescription(a.getString(R.string.undo_bar_undo_cd, message));
        undo.setOnClickListener(v -> {
            if (current == window) {
                clear();
            }
            try {
                window.undo();
            } catch (Exception e) {
                LOG.e(e);
            }
            hide(bar);
        });
        bar.addView(undo, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        return bar;
    }

    /** Above the bottom tabs when they are shown, and above the navigation bar. */
    private static int bottomOffset(Activity a, View root) {
        int offset = 0;
        try {
            final View tabs = a.findViewById(R.id.slidingTabs2);
            if (tabs != null && tabs.isShown()) {
                offset += tabs.getHeight();
            }
            final WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(root);
            if (insets != null) {
                final Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                // the content view already stops above the bar when the window is not edge to edge
                final int[] at = new int[2];
                root.getLocationInWindow(at);
                final int below = root.getRootView().getHeight() - (at[1] + root.getHeight());
                offset += Math.max(0, bars.bottom - below);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return offset;
    }

    private static boolean isAccessible(Context c) {
        try {
            final AccessibilityManager am = (AccessibilityManager) c.getSystemService(Context.ACCESSIBILITY_SERVICE);
            return am != null && am.isEnabled() && am.isTouchExplorationEnabled();
        } catch (Exception e) {
            return false;
        }
    }

    private static void hide(final View bar) {
        bar.animate().alpha(0f).translationY(CanvasLook.dp(24)).setDuration(160)
                .withEndAction(() -> remove(bar)).start();
    }

    private static void remove(View bar) {
        if (bar.getParent() instanceof ViewGroup) {
            ((ViewGroup) bar.getParent()).removeView(bar);
        }
    }
}
