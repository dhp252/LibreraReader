package com.foobnix.canvas;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;

import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.R;

/**
 * The look of the "Book That Reads You Back" canvas for the whole app: its colour tokens (day and
 * night), shapes, sizes and fonts.
 * <p>
 * By day the palette is "Forest and gold", from the app icon (forest #2E6B4F, gold #D9961A): a
 * warm paper page, green-black ink, a forest accent and gold for highlights and the sensor. By
 * night (Dark, Dark OLED) it is slate with a periwinkle accent #AEB9FF (DHP 2026-12-02). A palette
 * change is a change to the token values below, plus their XML copies in
 * {@code res/values/canvas_palette.xml} (CanvasPaletteTest checks the two agree).
 * <p>
 * The look is always on, except in the Ink (e-ink) theme, which keeps the old look on purpose
 * (no greys, no colour). Every screen that takes this look asks {@link #isOn()} first; the old code
 * path it keeps beside it is the one Ink draws.
 */
public final class CanvasLook {

    // day
    public static final int BG = 0xFFFBFAF6;
    public static final int SURFACE = 0xFFF5F3EC;
    public static final int SURFACE_2 = 0xFFF0EEE6;
    public static final int LINE = 0xFFE0DCD0;
    public static final int LINE_STRONG = 0xFFCFCABC;
    public static final int INK = 0xFF1C211D;
    public static final int INK_2 = 0xFF3D453E;
    public static final int MUTED = 0xFF626B61;
    public static final int ACCENT = 0xFF2E6B4F;
    public static final int ACCENT_PRESSED = 0xFF24563F;
    public static final int ACCENT_TINT = 0xFFE2EEE7;
    public static final int ACCENT_LINE = 0xFFBFD8CA;
    public static final int CLAIM_TINT = 0xFFF5E2B8;
    public static final int SENSOR = 0xFFA86F0A;
    public static final int SENSOR_TINT = 0xFFF5E2B8;
    /** Text and marks on an accent fill (day); a switch's thumb. */
    public static final int ON_ACCENT = 0xFFFFFFFF;
    /** A faint mark on the page: arrows, dashes, an empty or "before" state. */
    public static final int FAINT = 0xFFA3AAA1;

    // night: slate, periwinkle accent
    public static final int BG_N = 0xFF14161B;
    public static final int SURFACE_N = 0xFF1B1E24;
    public static final int SURFACE_2_N = 0xFF23262D;
    public static final int LINE_N = 0xFF2A2D35;
    public static final int LINE_STRONG_N = 0xFF3A3E48;
    public static final int INK_N = 0xFFE9EBEF;
    public static final int INK_2_N = 0xFFC3C7CF;
    public static final int MUTED_N = 0xFF9AA0AA;
    public static final int ACCENT_N = 0xFFAEB9FF;
    public static final int ACCENT_PRESSED_N = 0xFFC8D0FF;
    public static final int ACCENT_TINT_N = 0xFF23284A;
    public static final int ACCENT_LINE_N = 0xFF3A4180;
    public static final int CLAIM_TINT_N = 0xFF2A3060;
    public static final int SENSOR_N = 0xFFF2A46B;
    public static final int SENSOR_TINT_N = 0xFF5A3418;
    /** The page in the Dark OLED theme: true black. */
    public static final int BG_OLED = 0xFF000000;

    // warnings (missed, weak, out of date, a gap): orange, the same in every palette so far
    public static final int WARN = 0xFFF27420;
    public static final int WARN_LINE = 0xFFF3C6A5;
    public static final int WARN_TINT = 0xFFFFF1E6;
    public static final int WARN_CARD = 0xFFFFF8F3;
    public static final int WARN_LINE_N = 0xFF7A4A24;
    public static final int WARN_CARD_N = 0xFF2B2018;

    // destructive actions (Delete, Remove from library): a red that reads on the page by day and by night
    public static final int DANGER = 0xFFB3261E;
    public static final int DANGER_N = 0xFFF2B8B5;

    // shapes and sizes, dp
    public static final int RADIUS_DP = 12;
    public static final int RADIUS_LARGE_DP = 14;
    public static final int RADIUS_SMALL_DP = 10;
    public static final int TARGET_DP = 44;
    public static final int GUTTER_DP = 16;
    public static final int BAR_DP = 56;
    public static final int STRIP_DP = 52;

    // type, sp
    public static final float TEXT_TITLE = 14f;
    public static final float TEXT_BODY = 15f;
    public static final float TEXT_SMALL = 12f;
    public static final float TEXT_LABEL = 11f;
    public static final float TEXT_HEADING = 20f;

    public static final String FONTS = "fonts-ui/";

    private static Typeface ui, uiMedium, uiSemiBold, uiBold, mono, monoMedium;

    private CanvasLook() {
    }

    /** The canvas look is used: every theme but Ink. */
    public static boolean isOn() {
        return AppState.get().appTheme != AppState.THEME_INK;
    }

    /**
     * Gives the platform's own controls the canvas colours: the accent for check boxes, radios,
     * switches, seek bars and links (in place of the theme's teal), muted for an unchecked box.
     * Call right after {@code setTheme} (AdsFragmentActivity); day or night as {@link #isNight()}.
     * The colours are in {@code res/values/canvas_palette.xml}, copies of {@link #ACCENT},
     * {@link #ACCENT_N}, {@link #MUTED} and {@link #MUTED_N}.
     */
    public static void theme(Activity a) {
        if (a == null || !isOn()) {
            return;
        }
        try {
            a.getTheme().applyStyle(isNight() ? R.style.CanvasControlsNight : R.style.CanvasControlsDay, true);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The app's interface is dark (Dark or Dark OLED theme). */
    public static boolean isNight() {
        final int t = AppState.get().appTheme;
        return t == AppState.THEME_DARK || t == AppState.THEME_DARK_OLED;
    }

    public static int bg() {
        if (!isNight()) {
            return BG;
        }
        return AppState.get().appTheme == AppState.THEME_DARK_OLED ? BG_OLED : BG_N;
    }

    public static int surface() {
        return isNight() ? SURFACE_N : SURFACE;
    }

    public static int surface2() {
        return isNight() ? SURFACE_2_N : SURFACE_2;
    }

    public static int line() {
        return isNight() ? LINE_N : LINE;
    }

    public static int lineStrong() {
        return isNight() ? LINE_STRONG_N : LINE_STRONG;
    }

    public static int ink() {
        return isNight() ? INK_N : INK;
    }

    public static int ink2() {
        return isNight() ? INK_2_N : INK_2;
    }

    public static int muted() {
        return isNight() ? MUTED_N : MUTED;
    }

    public static int accent() {
        return isNight() ? ACCENT_N : ACCENT;
    }

    public static int accentPressed() {
        return isNight() ? ACCENT_PRESSED_N : ACCENT_PRESSED;
    }

    public static int accentTint() {
        return isNight() ? ACCENT_TINT_N : ACCENT_TINT;
    }

    public static int accentLine() {
        return isNight() ? ACCENT_LINE_N : ACCENT_LINE;
    }

    public static int claimTint() {
        return isNight() ? CLAIM_TINT_N : CLAIM_TINT;
    }

    /** The "reading you" (sensor) colour. */
    public static int sensor() {
        return isNight() ? SENSOR_N : SENSOR;
    }

    public static int sensorTint() {
        return isNight() ? SENSOR_TINT_N : SENSOR_TINT;
    }

    /** The words and icon of a destructive action. */
    public static int danger() {
        return isNight() ? DANGER_N : DANGER;
    }

    /** Text on an accent fill. */
    public static int onAccent() {
        return isNight() ? INK : ON_ACCENT;
    }

    /**
     * JavaScript that hands the tokens to a page in a WebView (the Book map, the Study map) as
     * CSS custom properties on its root: {@code --c-bg --c-page --c-card --c-ink --c-ink2
     * --c-muted --c-line --c-accent --c-accent-tint --c-on-accent}. The pages use them with
     * their old colours as fallbacks, so the palette is still only here. Run it when the page
     * has loaded ({@code onPageFinished}).
     *
     * @param dark the page is drawn dark (the caller's own day or night)
     */
    /** The theme colour every install started with before "Forest and gold": indigo #3949AB. */
    public static final int OLD_DEFAULT_THEME_COLOR = 0xFF3949AB;

    /**
     * The theme colour (AppState.tintThemeColor) to keep after the move to "Forest and gold": the
     * old default indigo becomes the forest accent, any other colour stays as it is.
     */
    public static int forestThemeColor(int saved) {
        return saved == OLD_DEFAULT_THEME_COLOR ? ACCENT : saved;
    }

    public static String cssTokens(boolean dark) {
        final StringBuilder js = new StringBuilder("(function(s){");
        css(js, "--c-bg", dark ? BG_N : BG);
        css(js, "--c-page", dark ? BG_N : SURFACE_2);
        css(js, "--c-card", dark ? SURFACE_N : BG);
        css(js, "--c-ink", dark ? INK_N : INK);
        css(js, "--c-ink2", dark ? INK_2_N : INK_2);
        css(js, "--c-muted", dark ? MUTED_N : MUTED);
        css(js, "--c-line", dark ? LINE_N : LINE);
        css(js, "--c-accent", dark ? ACCENT_N : ACCENT);
        css(js, "--c-accent-tint", dark ? ACCENT_TINT_N : ACCENT_TINT);
        css(js, "--c-on-accent", dark ? INK : ON_ACCENT);
        return js.append("})(document.documentElement.style);").toString();
    }

    private static void css(StringBuilder js, String name, int color) {
        js.append("s.setProperty('").append(name).append("','")
          .append(String.format("#%06X", color & 0xFFFFFF)).append("');");
    }

    public static int dp(int dp) {
        return Dips.dpToPx(dp);
    }

    public static int radius() {
        return dp(RADIUS_DP);
    }

    public static int target() {
        return dp(TARGET_DP);
    }

    // fonts: loaded once from assets, null-safe (the system font when a file cannot be read)

    /** Instrument Sans, the interface font; weight 400, 500, 600 or 700. */
    public static Typeface ui(Context c, int weight) {
        loadFonts(c);
        if (weight >= 700) {
            return uiBold;
        }
        if (weight >= 600) {
            return uiSemiBold;
        }
        if (weight >= 500) {
            return uiMedium;
        }
        return ui;
    }

    /** JetBrains Mono, the small uppercase labels; weight 400 or 500. */
    public static Typeface mono(Context c, int weight) {
        loadFonts(c);
        return weight >= 500 ? monoMedium : mono;
    }

    private static synchronized void loadFonts(Context c) {
        if (ui != null) {
            return;
        }
        ui = font(c, "InstrumentSans-Regular.ttf", Typeface.DEFAULT);
        uiMedium = font(c, "InstrumentSans-Medium.ttf", ui);
        uiSemiBold = font(c, "InstrumentSans-SemiBold.ttf", Typeface.DEFAULT_BOLD);
        uiBold = font(c, "InstrumentSans-Bold.ttf", Typeface.DEFAULT_BOLD);
        mono = font(c, "JetBrainsMono-Regular.ttf", Typeface.MONOSPACE);
        monoMedium = font(c, "JetBrainsMono-Medium.ttf", mono);
    }

    private static Typeface font(Context c, String name, Typeface fallback) {
        try {
            return Typeface.createFromAsset(c.getApplicationContext().getAssets(), FONTS + name);
        } catch (Exception e) {
            LOG.e(e);
            return fallback;
        }
    }
}
