package com.foobnix.pdf.info.wrapper;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ListView;
import android.widget.Toast;

import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.foobnix.android.utils.Apps;
import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.IntegerResponse;
import com.foobnix.android.utils.Keyboards;
import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.MyMath;
import com.foobnix.android.utils.ResultResponse;
import com.foobnix.android.utils.Safe;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.dao2.FileMeta;
import com.foobnix.model.AppBook;
import com.foobnix.model.AppBookmark;
import com.foobnix.model.AppProfile;
import com.foobnix.model.AppSP;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.OutlineHelper;
import com.foobnix.pdf.info.PageUrl;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.pdf.info.model.AnnotationType;
import com.foobnix.pdf.info.model.OutlineLinkWrapper;
import com.foobnix.pdf.info.view.AlertDialogs;
import com.foobnix.pdf.info.view.Dialogs;
import com.foobnix.pdf.info.view.MyPopupMenu;
import com.foobnix.sys.ImageExtractor;
import com.foobnix.sys.TempHolder;
import com.foobnix.tts.TTSEngine;
import com.foobnix.ui2.AppDB;
import com.foobnix.pdf.search.activity.HorizontalViewActivity;
import com.foobnix.ui2.MainTabs2;

import org.ebookdroid.common.settings.SettingsManager;
import org.ebookdroid.common.settings.books.SharedBooks;
import org.ebookdroid.core.codec.Annotation;
import org.ebookdroid.ui.viewer.VerticalViewActivity;
import org.ebookdroid.core.codec.CodecDocument;
import org.ebookdroid.core.codec.PageLink;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.Arrays;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.TimeUnit;

public abstract class DocumentController {

    public static final String EXTRA_PASSWORD = "password";
    public static final String EXTRA_PERCENT = "p";
    public static final String EXTRA_BOOKMARK_TEXT = "bt"; // with EXTRA_PERCENT, finds the bookmark page by the text
    public static final String EXTRA_BOOKMARK_PAGE_TEXT = "bpt";
    public static final String EXTRA_PLAYLIST = "playlist";

    public static final int REPEAT_SKIP_AMOUNT = 15;

    public final static List<Integer> orientationIds = Arrays.asList(//
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, //
            ActivityInfo.SCREEN_ORIENTATION_SENSOR, //
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, //onCrop
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE, //
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, //
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, //
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT, //
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT// done by AutoPortrait: phones refuse it upside down
                                                                    );

    public final static List<Integer> orientationTexts = Arrays.asList(//
            R.string.system, //
            R.string.automatic, //
            R.string.landscape, //
            R.string.landscape_180, //
            R.string.landscape_auto, //
            R.string.portrait, //
            R.string.portrait_180, //
            R.string.portrait_auto);

    protected final Activity activity;
    private final LinkedList<Integer> linkHistory = new LinkedList<Integer>();
    public Handler handler = new Handler(Looper.getMainLooper());
    public Handler handler2 = new Handler(Looper.getMainLooper());
    public long readTimeStart;
    public volatile AppBookmark floatingBookmark;
    protected volatile List<OutlineLinkWrapper> outline;
    Runnable saveCurrentPageRunnable = new Runnable() {
        @Override
        public void run() {
            saveCurrentPageAsync();
        }
    };

    private DocumentWrapperUI ui;
    private File currentBook;
    private String title;
    private int timeout;
    private Runnable timerTask;
    Runnable timer = new Runnable() {

        @Override
        public void run() {
            try {
                if (Apps.isDestroyedActivity(activity)) {
                    LOG.d("Timer-Task Destroyed");
                    return;
                }
                timerTask.run();
                handler.postDelayed(timer, timeout);
            } catch (Exception e) {
                LOG.e(e);
            }
        }
    };
    private FrameLayout anchor;

    public DocumentController(final Activity activity) {
        this.activity = activity;
        TTSEngine.get().mp3Destroy();
        resetReadTimer();
        LOG.d("readTimeStart");
    }

    public Drawable getDrawable(int res) {
        return ContextCompat.getDrawable(activity, res);
    }

    public int getColor(int res) {
        return ContextCompat.getColor(activity, res);
    }

    public void resetReadTimer() {
        readTimeStart = System.currentTimeMillis();
        LOG.d("resetReadTimer");
    }

    public static int getRotationText() {
        int i = orientationIds.indexOf(AppState.get().orientation);
        return orientationTexts.get(i < 0 ? 0 : i);
    }

    public static boolean isEinkOrMode(Context c) {
        if(c==null){
            return false;
        }
        return Dips.isEInk() || AppState.get().appTheme == AppState.THEME_INK;

    }

    public static void turnOffButtons(final Activity a) {
        a.getWindow().getAttributes().buttonBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF;
    }

    public static void turnOnButtons(final Activity a) {
        a.getWindow().getAttributes().buttonBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    }

    public static void runFullScreen(final Activity a) {
        try {
            a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);

            Keyboards.hideNavigation(a);

        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /**
     * The window always reaches into the camera's cut-out (EdgeToEdge sets that up); whether
     * the page follows it there is the page's own affair - see keptClearOf.
     */
    public static void runFullScreenCutOut(final Activity a) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {

                a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
                a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

                a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);
                a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

            }

            Keyboards.hideNavigation(a);

        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The two screens a book is read on, whose panels come and go over the page. */
    public static boolean isReader(final Activity a) {
        return a instanceof HorizontalViewActivity || a instanceof VerticalViewActivity;
    }

    /**
     * In a full screen mode the system's bars come up with the reader's panels and go with
     * them: they lie over the page, which keeps the size it has without them, and the panels
     * reach in under them in their own colour.
     */
    public static boolean isBarsWithPanels(final Activity a) {
        return isReader(a) && AppState.get().fullScreenMode != AppState.FULL_SCREEN_NORMAL && AppState.get().isEditMode;
    }

    private static void runBarsOverPanels(final Activity a) {
        try {
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);

            final View decorView = a.getWindow().getDecorView();
            decorView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /**
     * Gives the panel the room the bars take over it, on top of the padding it was laid out
     * with, so its own buttons stay clear of them while its colour runs on under them.
     */
    private static void padUnderBars(final View panel, int left, int top, int right, int bottom) {
        if (panel == null) {
            return;
        }
        Object tag = panel.getTag(R.id.basePadding);
        if (!(tag instanceof Rect)) {
            tag = new Rect(panel.getPaddingLeft(), panel.getPaddingTop(), panel.getPaddingRight(), panel.getPaddingBottom());
            panel.setTag(R.id.basePadding, tag);
        }
        Rect base = (Rect) tag;
        int l = base.left + left, t = base.top + top, r = base.right + right, b = base.bottom + bottom;
        if (panel.getPaddingLeft() != l || panel.getPaddingTop() != t || panel.getPaddingRight() != r || panel.getPaddingBottom() != b) {
            panel.setPadding(l, t, r, b);
        }
    }

    /**
     * The strip kept clear over the camera shows the paper, except while the reader's top panel
     * is up: then it takes the panel's colour, so panel and strip read as one bar instead of a
     * band of paper above a dark panel (DHP 2026-12-02).
     */
    private static void followTopPanel(final Activity a, final View strip) {
        paintTopStrip(a, strip);
        if (strip.getTag(R.id.topStripFollows) == null) {
            strip.setTag(R.id.topStripFollows, Boolean.TRUE);
            strip.getViewTreeObserver().addOnGlobalLayoutListener(() -> paintTopStrip(a, strip));
        }
    }

    private static void paintTopStrip(final Activity a, final View strip) {
        try {
            View top = a.findViewById(R.id.actionBar);
            if (top == null) {
                top = a.findViewById(R.id.menuLayout);
            }
            if (top == null) {
                top = a.findViewById(R.id.titleBar);
            }
            int color = Color.TRANSPARENT;
            if (top != null && top.isShown() && strip.getHeight() > 0) {
                color = ColorUtils.setAlphaComponent(ReaderChrome.bg(), AppState.get().transparencyUI);
            }
            Drawable now = strip.getBackground();
            int was = now instanceof ColorDrawable ? ((ColorDrawable) now).getColor() : Color.TRANSPARENT;
            if (was != color) {
                strip.setBackgroundColor(color);
                // the menu came or went without the bars moving: no insets pass follows
                statusIcons(a, color != Color.TRANSPARENT);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** The strip kept for the status bar has the top panel's colour (the menu is up). */
    private static boolean hasPanelColor(final View strip) {
        final Drawable d = strip == null ? null : strip.getBackground();
        return d instanceof ColorDrawable && ((ColorDrawable) d).getColor() != Color.TRANSPARENT;
    }

    /**
     * The clock and the battery stand on the paper, or on the reader's top panel while it is
     * under them: dark on a light ground, light on a dark one. The panel follows the app's theme
     * and the paper follows the page, so a night page under a day menu has light marks on the
     * paper and dark ones on the menu (scan 2026-12-07: white on the light bar, unreadable).
     */
    private static void statusIcons(final Activity a, final boolean onPanel) {
        final boolean lightGround = onPanel
                ? ReaderChrome.isOn() && ReadingSurface.isLightUnder(ReaderChrome.bg(), AppState.get().transparencyUI)
                : ReadingSurface.isLight();
        WindowCompat.getInsetsController(a.getWindow(), a.getWindow().getDecorView())
                    .setAppearanceLightStatusBars(lightGround);
    }

    public static void runNormalScreen(final Activity a) {
        try {
            a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS);

            // The bars come back and the page goes on running under them: the flags that put
            // them away are dropped, the ones the page was laid out under them with are kept.
            final View decorView = a.getWindow().getDecorView();
            decorView.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                                                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                                                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        } catch (Exception e) {
            LOG.e(e);
        }
    }

    public static void chooseFullScreen(final Activity a, final int mode) {

        if (mode != AppState.FULL_SCREEN_NORMAL && isBarsWithPanels(a)) {
            runBarsOverPanels(a);
        } else if (mode == AppState.FULL_SCREEN_FULLSCREEN) {
            runFullScreen(a);
        } else if (mode == AppState.FULL_SCREEN_NORMAL) {
            runNormalScreen(a);
        } else if (mode == AppState.FULL_SCREEN_FULLSCREEN_CUTOUT) {
            runFullScreenCutOut(a);
        }
        // Between the two modes with the bars away nothing the system reports changes, only
        // whether the page keeps clear of the camera, so the page is asked to look again.
        ViewCompat.requestApplyInsets(a.getWindow().getDecorView());

        try {
            View bookName = a.findViewById(R.id.bookName);
            if (bookName == null) {
                return;
            }
            View imageToolBar = a.findViewById(R.id.imageToolbar);

            ViewGroup.MarginLayoutParams lp1 = (ViewGroup.MarginLayoutParams) bookName.getLayoutParams();
            if (lp1 == null) {
                return;
            }
            ViewGroup.MarginLayoutParams lp2 = (ViewGroup.MarginLayoutParams) imageToolBar.getLayoutParams();

            if (mode == AppState.FULL_SCREEN_FULLSCREEN) {
                lp2.rightMargin = lp1.leftMargin = Dips.dpToPx(10);
            } else if (mode == AppState.FULL_SCREEN_NORMAL) {
                lp2.rightMargin = lp1.leftMargin = Dips.dpToPx(4);
            } else if (mode == AppState.FULL_SCREEN_FULLSCREEN_CUTOUT) {
                lp2.rightMargin = lp1.leftMargin = Dips.dpToPx(15);
            }
            bookName.setLayoutParams(lp1);
            imageToolBar.setLayoutParams(lp2);
        } catch (Exception e) {
            LOG.e(e);
        }

    }

    public static String getFullScreenName(final Activity a, final int mode) {
        switch (mode) {
            case AppState.FULL_SCREEN_FULLSCREEN_CUTOUT:
                return a.getString(R.string.with_cutout);
            case AppState.FULL_SCREEN_NORMAL:
                return a.getString(R.string.normal_screen);
            case AppState.FULL_SCREEN_FULLSCREEN:
                return a.getString(R.string.full_screen);
        }
        return "-";
    }

    public static int getFullScreenIcon(final Activity a, final int mode) {
        switch (mode) {
            case AppState.FULL_SCREEN_FULLSCREEN_CUTOUT:
                return R.drawable.glyphicons_215_fullscreen_off;
            case AppState.FULL_SCREEN_NORMAL:
                return R.drawable.glyphicons_216_fullscreen;
            case AppState.FULL_SCREEN_FULLSCREEN:
                return R.drawable.glyphicons_215_fullscreen_off;
        }
        return R.drawable.glyphicons_216_fullscreen;
    }

    /**
     * The mode a tap on the full screen button moves to: out of normal into full screen, and
     * out of anything else back to normal. The button asked which of three to use on every
     * press, two of which differ only on a device with a notch; the third is still there on a
     * long press.
     */
    public static int nextFullScreenMode(int currentMode) {
        return currentMode == AppState.FULL_SCREEN_NORMAL ? AppState.FULL_SCREEN_FULLSCREEN :
                AppState.FULL_SCREEN_NORMAL;
    }

    public static void showFullScreenPopup(Activity a, View v, IntegerResponse response, int currentMode) {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && a.getWindow()
                                                               .getDecorView()
                                                               .getRootWindowInsets()
                                                               .getDisplayCutout() != null) {
            List<Integer>
                    ids =
                    Arrays.asList(AppState.FULL_SCREEN_FULLSCREEN_CUTOUT, AppState.FULL_SCREEN_FULLSCREEN, AppState.FULL_SCREEN_NORMAL);

            MyPopupMenu popup = new MyPopupMenu(a, v);
            for (int id : ids) {

                if (Build.VERSION.SDK_INT >= 35 && id == AppState.FULL_SCREEN_FULLSCREEN_CUTOUT) {
                    continue;
                }

                if (id == AppState.FULL_SCREEN_FULLSCREEN_CUTOUT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    LOG.d("getDisplayCutout", a.getWindow().getDecorView().getRootWindowInsets().getDisplayCutout());
                    // if (getActivity().getWindow().getDecorView().getRootWindowInsets().getDisplayCutout() != null) {
                    popup.getMenu()
                         .add(DocumentController.getFullScreenName(a, id))
                         .setOnMenuItemClickListener(item -> {
                             response.onResultRecive(id);
                             return false;
                         });
                    //}
                } else {
                    popup.getMenu()
                         .add(DocumentController.getFullScreenName(a, id))
                         .setOnMenuItemClickListener(item -> {
                             response.onResultRecive(id);
                             return false;
                         });

                }
                popup.show();
            }
        } else {
            if (currentMode == AppState.FULL_SCREEN_NORMAL) {
                response.onResultRecive(AppState.FULL_SCREEN_FULLSCREEN);
            } else {
                response.onResultRecive(AppState.FULL_SCREEN_NORMAL);
            }

        }
    }

    private static void applyTheme(final Activity a) {
        if (AppState.get().appTheme == AppState.THEME_LIGHT) {
            a.setTheme(R.style.StyledIndicatorsWhite);
        } else {
            a.setTheme(R.style.StyledIndicatorsBlack);
        }
    }

    public static void applyEdgeToEdge(final Activity a) {
        applyEdgeToEdge(a, false, TintUtil.color);
    }

    public static void applyEdgeToEdge(final Activity a, final boolean underStatusBar) {
        applyEdgeToEdge(a, underStatusBar, TintUtil.color);
    }

    /**
     * The page is laid out under the system's bars on every version, not only from Android 15
     * on where the system insists on it, and keeps itself clear of them - see keptClearOf.
     *
     * @param underStatusBar the page runs up behind the status bar instead of stopping
     * below a strip of its own, so that a header floating at the top of the page and the
     * status bar over it read as one surface.
     * @param barColor what the strip kept for the status bar is painted with, where one is
     * kept at all - the chrome below it is painted in the same colour.
     */
    public static void applyEdgeToEdge(final Activity a, final boolean underStatusBar, final int barColor) {
        if (a instanceof ComponentActivity) {
            // Both bars clear, with the light icons they always had: the app paints the status
            // bar's strip itself, and the buttons at the foot get the system's dark scrim
            // wherever the system draws one.
            EdgeToEdge.enable((ComponentActivity) a,
                              SystemBarStyle.dark(Color.TRANSPARENT),
                              SystemBarStyle.auto(EdgeToEdge.getDefaultLightScrim(),
                                                  EdgeToEdge.getDefaultDarkScrim(),
                                                  resources -> true));
        }
        // The reader's paper runs under the bars and round the camera as well (ReadingSurface):
        // the window itself is painted with it, and every strip kept clear shows it through.
        final boolean paper = isReader(a) && ReadingSurface.isOn();
        if (paper) {
            a.getWindow().setBackgroundDrawable(new ReadingSurface.Paper(a.getWindow().getDecorView()));
        }
        View parentParent = a.findViewById(R.id.parentParent);
        View statusBarHack = a.findViewById(R.id.systemBarHack);

        if (parentParent != null) {
            ViewCompat.setOnApplyWindowInsetsListener(parentParent, (v, windowInsets) -> {
                Insets insets = keptClearOf(a, windowInsets);

                ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
                // Where the chrome floats it carries the bars itself, and the page runs
                // the whole height of the screen - under the buttons at the foot as well
                // as under the clock at the head.
                int bottom = underStatusBar ? 0 : insets.bottom;
                if (mlp.leftMargin != insets.left || mlp.rightMargin != insets.right || mlp.bottomMargin != bottom) {
                    mlp.leftMargin = insets.left;
                    mlp.bottomMargin = bottom;
                    mlp.rightMargin = insets.right;
                    v.setLayoutParams(mlp);
                }

                if (statusBarHack != null) {
                    ViewGroup.LayoutParams statusBarHackLayoutParams = statusBarHack.getLayoutParams();
                    int top = underStatusBar ? 0 : insets.top;
                    if (statusBarHackLayoutParams.height != top) {
                        statusBarHackLayoutParams.height = top;
                        statusBarHack.setLayoutParams(statusBarHackLayoutParams);
                    }
                    // With the status bar put away, all the strip still keeps clear of is the
                    // camera, and that is boxed off in black the way the system used to do it.
                    if (paper) {
                        followTopPanel(a, statusBarHack);
                    } else {
                        statusBarHack.setBackgroundColor(barsShown(a, windowInsets).top > 0 ? barColor : Color.BLACK);
                    }
                }

                if (isReader(a)) {
                    // What of the bars lies over the page rather than beside it: the panels at
                    // the head and the foot carry it, in their own colour.
                    Insets over = Insets.max(Insets.subtract(barsShown(a, windowInsets), insets), Insets.NONE);
                    View top = a.findViewById(R.id.actionBar);
                    if (top == null) {
                        top = a.findViewById(R.id.titleBar);
                    }
                    View bottomPanel = a.findViewById(R.id.bottomBar1);
                    if (bottomPanel == null) {
                        bottomPanel = a.findViewById(R.id.bottomBar);
                    }
                    padUnderBars(top, over.left, over.top, over.right, 0);
                    padUnderBars(bottomPanel, over.left, 0, over.right, over.bottom);

                    if (paper) {
                        // The clock and the battery stand on the paper, unless a panel is under
                        // them (run up behind them, or the strip above it in its colour).
                        statusIcons(a, over.top > 0 || hasPanelColor(statusBarHack));
                    }

                    // No scrim over the buttons at the foot while the panel is under them, so
                    // they stand on the panel's colour; the scrim is back once they go.
                    boolean overPanel = over.bottom > 0 || over.left > 0 || over.right > 0;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        a.getWindow().setNavigationBarContrastEnforced(!overPanel);
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        a.getWindow().setNavigationBarColor(overPanel ? Color.TRANSPARENT : EdgeToEdge.getDefaultDarkScrim());
                    }
                }

                // Only the page runs up behind the status bar. The drawer slides over
                // the page, so it starts below the bar or its own title would be read
                // through the clock.
                View drawer = a.findViewById(R.id.left_drawer);
                if (drawer != null) {
                    drawer.setPadding(drawer.getPaddingLeft(),
                                      underStatusBar ? insets.top : 0,
                                      drawer.getPaddingRight(),
                                      underStatusBar ? insets.bottom : 0);
                    // The strip it keeps is left clear: the page shows through it, and
                    // the bar's own light icons stay readable over that rather than
                    // being lost on the drawer's white ground.
                    drawer.setBackgroundColor(underStatusBar ? Color.TRANSPARENT : Color.WHITE);
                }

                return WindowInsetsCompat.CONSUMED;
            });
        }
    }

    /**
     * The room at the edges of the screen the page keeps clear of: the bars while they are
     * up, and - up to Android 14 - the camera's cut-out, the way each mode's cut-out setting
     * boxed it off there: full screen and normal screen stay clear of it, the notched mode runs
     * round it. From Android 15 on the page runs the full height of the screen in every mode,
     * camera and all, as the system itself has it there.
     */
    public static Insets keptClearOf(Activity a, WindowInsetsCompat windowInsets) {
        if (windowInsets == null) {
            return Insets.NONE;
        }
        Insets bars = barsShown(a, windowInsets);
        int mode = a instanceof MainTabs2 ? AppState.get().fullScreenMainMode : AppState.get().fullScreenMode;
        // A reader in full screen has the bars only while its panels are up, and lays them
        // over the page rather than making room - see isBarsWithPanels.
        if (mode != AppState.FULL_SCREEN_NORMAL && isReader(a) && !a.isInMultiWindowMode()) {
            bars = Insets.NONE;
        }
        if (Build.VERSION.SDK_INT >= 35 || mode == AppState.FULL_SCREEN_FULLSCREEN_CUTOUT) {
            return bars;
        }
        return Insets.max(bars, windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout()));
    }

    /**
     * What the system's bars take while they are up. Up to Android 10 the room of a bar that
     * has been put away goes on being reported - the page is laid out stable - so there it is
     * the flags it was put away with that are asked. Beside another app the bars stay up.
     */
    private static Insets barsShown(Activity a, WindowInsetsCompat windowInsets) {
        Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars());
        if (a == null || Build.VERSION.SDK_INT >= Build.VERSION_CODES.R || a.isInMultiWindowMode()) {
            return bars;
        }
        int flags = a.getWindow().getDecorView().getSystemUiVisibility();
        boolean statusAway = (flags & View.SYSTEM_UI_FLAG_FULLSCREEN) != 0
                || (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_FULLSCREEN) != 0;
        boolean navigationAway = (flags & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) != 0;
        return Insets.of(navigationAway ? 0 : bars.left,
                         statusAway ? 0 : bars.top,
                         navigationAway ? 0 : bars.right,
                         navigationAway ? 0 : bars.bottom);
    }

    public static void doRotation(final Activity a) {
        try {
            // LOG.d("isSystemAutoRotation isSystemAutoRotation",
            // Dips.isSystemAutoRotation(a));
            // LOG.d("isSystemAutoRotation geUserRotation", Dips.geUserRotation(a));
            AutoPortrait.apply(a, AppState.get().orientation);
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    public static void doContextMenu(Activity a) {
        PackageManager pm = a.getApplicationContext().getPackageManager();
        ComponentName
                compName =
                new ComponentName(a.getPackageName(), "com.foobnix.zipmanager.SendReceiveActivityAlias");
        if (AppState.get().isMenuIntegration) {
            pm.setComponentEnabledSetting(compName, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP);
            LOG.d("COMPONENT_ENABLED_STATE_ENABLED");
        } else {
            pm.setComponentEnabledSetting(compName, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            LOG.d("COMPONENT_ENABLED_STATE_DISABLED");
        }

    }

    public boolean isPasswordProtected() {
        try {
            return TxtUtils.isNotEmpty(activity.getIntent().getStringExtra(EXTRA_PASSWORD));
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized void runTimer(int timeout, Runnable run) {
        this.timeout = timeout;
        this.timerTask = run;
        stopTimer();
        if (handler != null) {
            handler.post(timer);
        }
    }

    public void stopTimer() {
        if (handler != null) {
            handler.removeCallbacks(timer);
        }

    }

    public abstract void onGoToPage(int page);

    public abstract void onSrollLeft();

    public abstract void onSrollRight();

    public abstract void onScrollUp();

    public abstract void onScrollDown();

    public abstract void onNextPage(boolean animate);

    public abstract void onPrevPage(boolean animate);

    public abstract void onNextScreen(boolean animate);

    public abstract void onPrevScreen(boolean animate);

    public abstract void onZoomInc();

    public abstract void onZoomDec();

    public abstract void onZoomInOut(int x, int y);

    public abstract void onCloseActivityAdnShowInterstial();

    public abstract void onCloseActivityFinal(Runnable run);

    public abstract void onNightMode();

    public abstract void onCrop();

    public abstract boolean hasPDFAnnotations();

    public abstract void onFullScreen();

    public abstract int getCurentPage();

    public abstract int getCurentPageFirst1();

    public abstract int getPageCount();

    public abstract void onScrollY(int value);

    public abstract void onScrollYPercent(float value);

    public abstract void onAutoScroll();

    public abstract void clearSelectedText();

    public abstract void saveChanges(List<PointF> points, int color);

    public abstract void deleteAnnotation(long pageHander, int page, int index);

    public abstract void underlineText(int color, float width, AnnotationType type);

    public abstract void getOutline(ResultResponse<List<OutlineLinkWrapper>> outline, boolean forse);

    public abstract String getFootNote(String text, String chapter);

    public abstract List<String> getMediaAttachments();

    public abstract PageUrl getPageUrl(int page);

    public abstract void saveAnnotationsToFile();

    public abstract int getBookWidth();

    public abstract int getBookHeight();

    public void saveSettings() {

    }

    public float getPercentage() {
        return MyMath.percent(getCurentPageFirst1(), getPageCount());
    }

    public CodecDocument getCodecDocument() {
        return null;
    }

    public String getBookmarkText() {
        try {
            CodecDocument doc = getCodecDocument();
            return doc != null ? doc.getBookmarkText(getCurentPageFirst1()) : null;
        } catch (Exception e) {
            LOG.e(e);
            return null;
        }
    }

    // page is estimated by percent, returns the nearest page (+-10) with the text, else with the page text
    // saved at the position (finds the page after re-layout, font size change), else the page
    public int findBookmarkPage(int page, String text, String pageText) {
        try {
            CodecDocument doc = getCodecDocument();
            if (doc != null && (TxtUtils.isNotEmpty(text) || TxtUtils.isNotEmpty(pageText))) {
                int found = doc.findBookmarkPage(page, text, pageText);
                if (found > 0) {
                    return found;
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
        return page;
    }

    public int getBookmarkPage(AppBookmark bookmark) {
        String text = bookmark.text;
        if (getString(R.string.fast_bookmark).equals(text)) {
            text = null; // a label, not text of the page
        }
        return findBookmarkPage(bookmark.getPage(getPageCount()), text, bookmark.pt);
    }

    // the book is opened on a bookmark from the library bookmarks, see ExtUtils.showDocumentWithoutDialog2
    public int getBookmarkPage(float percent, String text, String pageText) {
        AppBookmark bookmark = new AppBookmark();
        bookmark.p = percent;
        bookmark.text = text;
        bookmark.pt = pageText;
        return getBookmarkPage(bookmark);
    }

    public abstract void updateRendering();

    public void goToPageByTTS() {
        try {
            if (TTSEngine.get().isPlaying()) {

                AppBook bs = SettingsManager.getBookSettings(getCurrentBook().getPath());

                if (getCurrentBook().getPath().equals(AppSP.get().lastBookPath)) {
                    onGoToPage(bs.getCurrentPage(getPageCount()).viewIndex + 1);
                    LOG.d("goToPageByTTS", AppSP.get().lastBookPage + 1);
                }
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    public abstract void cleanImageMatrix();

    AlertDialog alertDialog;

    public void closeActivity() {
        handler2.removeCallbacksAndMessages(null);
        handler.removeCallbacksAndMessages(null);
    }

    public void saveCurrentPage() {
        AppBook bs = SettingsManager.getBookSettings();
        if (bs != null) {
            bs.updateFromAppState();
            // when the book was read last (any device), before this page makes it now
            final long lastRead = bs.lastRead();
            final int page = getCurentPageFirst1();
            if (com.foobnix.webdav.OpenPositions.keepsTime(this, page)) {
                // just opened: not a read of this device until a page is turned
                bs.keepTime(page);
            }
            bs.currentPageChanged(page, getPageCount());
            com.foobnix.stats.ReadingTracker.pageShown(this);
            com.foobnix.webdav.OpenPositions.pageShown(this);
            // the reading tools look at the page once it is up: on the first page of an open
            // they wait a moment, so nothing of theirs is in the way of showing it (DHP 2026-12-03)
            final Runnable hooks = () -> pageHooks(lastRead);
            if (firstPageHooks != null) {
                // a page turned before the first page's turn came: those go first, in order
                handler2.removeCallbacks(firstPageHooks);
                final Runnable first = firstPageHooks;
                firstPageHooks = null;
                first.run();
            }
            if (!firstPageShown) {
                firstPageShown = true;
                firstPageHooks = () -> {
                    firstPageHooks = null;
                    hooks.run();
                };
                handler2.postDelayed(firstPageHooks, FIRST_PAGE_HOOKS_MS);
            } else {
                hooks.run();
            }

            handler2.removeCallbacks(saveCurrentPageRunnable);
            handler2.postDelayed(saveCurrentPageRunnable, 1000);
        }
    }

    /** How long the reading tools wait after the first page of an open shows. */
    private static final long FIRST_PAGE_HOOKS_MS = 600;
    private boolean firstPageShown;
    private Runnable firstPageHooks;

    /** The reading tools that look at each page shown; {@code lastRead}: when the book was read last, before this page. */
    private void pageHooks(final long lastRead) {
        try {
            // before Study: its welcome back asks the recap whether it takes its place
            if (com.foobnix.assist.Assist.RECAP.isOn()) com.foobnix.assist.recap.Recap.pageShown(this, lastRead);
            com.foobnix.study.StudySession.pageShown(this, lastRead);
            if (com.foobnix.assist.AssistSwitch.OFFERS.isOn()) {
                com.foobnix.assist.prequestions.PreQSession.pageShown(this);
            }
            com.foobnix.eye.EyeMode.pageShown(this);
            com.foobnix.assist.path.PathSession.pageShown(this);
            com.foobnix.assist.skeleton.SkeletonOffer.pageShown(this, lastRead);
            if (com.foobnix.assist.AssistSwitch.UPDATED_MARKS.isOn()) {
                com.foobnix.assist.updated.UpdatedSession.pageShown(this);
            }
            if (com.foobnix.assist.AssistSwitch.REMINDERS.isOn()) {
                com.foobnix.assist.useit.UseIt.pageShown(this);
            }
            if (com.foobnix.assist.AssistSwitch.RECALL_OFFER.isOn()) {
                com.foobnix.assist.recall.RecallSession.pageShown(this);
            }
            if (com.foobnix.assist.AssistSwitch.REMINDERS.isOn()) {
                com.foobnix.assist.review.Review.pageShown(this);
            }
            if (com.foobnix.assist.AssistSwitch.OFFERS.isOn()) {
                com.foobnix.assist.edition.Edition.pageShown(this);
            }
            if (com.foobnix.assist.Assist.READS_YOU.isOn()) {
                com.foobnix.assist.readsyou.ReadsYou.pageShown(this);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    public void saveCurrentPageAsync() {
        // int page = PageUrl.fakeToReal(currentPage);
        LOG.d("_PAGE", "saveCurrentPage", getCurentPageFirst1(), getPageCount());
        try {
            if (getPageCount() <= 0) {
                LOG.d("_PAGE", "saveCurrentPage skip");
                return;
            }
            AppBook bs = SettingsManager.getBookSettings();
            bs.updateFromAppState();
            if (bs.pt == null && bs.getCurrentPage(getPageCount()).viewIndex + 1 == getCurentPageFirst1()) {
                bs.pt = getBookmarkText();
            }
            SharedBooks.save(bs);
            // The row the shelves are drawn from is brought up to the file straight away, so a
            // book closed shows where it was left without waiting for the shelf to be scanned.
            SharedBooks.syncToDb(bs.path);

            //AppBook bs = SettingsManager.getBookSettings(getCurrentBook().getPath());
            //bs.updateFromAppState();
            //bs.currentPageChanged(getCurentPageFirst1(), getPageCount());
            //SharedBooks.save(bs);
        } catch (Exception e) {
            LOG.e(e);
        }

    }

    public boolean isBookMode() {
        return AppSP.get().readingMode == AppState.READING_MODE_BOOK;
    }

    public boolean isScrollMode() {
        return AppSP.get().readingMode == AppState.READING_MODE_SCROLL;
    }

    public boolean isMusicianMode() {
        return AppSP.get().readingMode == AppState.READING_MODE_MUSICIAN;
    }

    public void onResume() {
        resetReadTimer();

        try {
            if (getPageCount() != 0) {
                AppBook bs = SettingsManager.getBookSettings(getCurrentBook().getPath());
                int page = bs.getCurrentPage(getPageCount()).viewIndex + 1;
                if (!isAt(page)) {
                    page = findBookmarkPage(page, null, bs.pt);
                }
                // where the book already is, by its record: shown again, not read now
                bs.keepTime(page);
                if (!isAt(page)) {
                    onGoToPage(page);
                }
                // back on screen: what another device did with the book meanwhile
                com.foobnix.webdav.BookSync.shown(this);
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    /** Whether {@code page} (1-based) shows. The book reader's getCurentPage counts from 0: it goes there each time. */
    private boolean isAt(int page) {
        return getCurentPage() == page && getCurentPageFirst1() == page;
    }

    public FileMeta getBookFileMeta() {
        return AppDB.get().getOrCreate(getCurrentBook().getPath());
    }

    public String getBookFileMetaName() {
        return TxtUtils.getFileMetaBookName(getBookFileMeta());
    }

    public void loadOutline(final ResultResponse<List<OutlineLinkWrapper>> resultTop) {
        getOutline(new ResultResponse<List<OutlineLinkWrapper>>() {

            @Override
            public boolean onResultRecive(List<OutlineLinkWrapper> result) {
                outline = result;
                if (resultTop != null) {
                    resultTop.onResultRecive(result);
                }
                return false;
            }
        }, false);
    }

    public void initAnchor(FrameLayout anchor) {
        this.anchor = anchor;
    }

    public List<OutlineLinkWrapper> getCurrentOutline() {
        return outline;
    }

    public Boolean isEpub3;

    public String getCurrentChapter() {
        return OutlineHelper.getCurrentChapterAsString(this);
    }

    public String getCurrentChapterFile() {
        return OutlineHelper.getCurrentChapterFile(this);
    }

    public boolean isTextFormat() {
        try {
            boolean textFomat = ExtUtils.isTextFomat(getCurrentBook().getPath());
            LOG.d("isTextFormat", getCurrentBook().getPath(), textFomat);
            return textFomat;
        } catch (Exception e) {
            LOG.e(e);
            return false;
        }
    }

    public boolean isVisibleDialog() {
        return anchor != null && anchor.getVisibility() == View.VISIBLE;
    }

    public boolean closeDialogs() {

        if (anchor == null) {
            LOG.d("closeDialogs", "anchor false");
            return false;
        }

        boolean isVisible = anchor.getVisibility() == View.VISIBLE;
        LOG.d("closeDialogs", "isVisible", isVisible);
        if (isVisible) {
            try {
                if (activity.findViewById(R.id.closePopup) != null) {
                    activity.findViewById(R.id.closePopup).performClick();
                }
                anchor.setVisibility(View.GONE);
                LOG.d("closeDialogs", "performClick");
            } catch (Exception e) {
                LOG.e(e);
            }
            clearSelectedText();
        }
        return isVisible;
    }

    public abstract boolean isCropCurrentBook();

    public float getOffsetX() {
        return -1;
    }

    public float getOffsetY() {
        return -1;
    }

    public void onGoToPage(final int page, final float offsetX, final float offsetY) {

    }

    public void addRecent(final String path) {
        AppDB.get().addRecent(path);
        // BookmarksData.get().addRecent(uri);
    }

    public void onClickTop() {

    }

    public String getString(int resId) {
        try {
            return activity.getString(resId);
        }catch (Exception e){
            return  "";
        }
    }

    public void onLinkHistory() {
        if (!getLinkHistory().isEmpty()) {
            final int last = getLinkHistory().removeLast();
            onScrollY(last);
            LOG.d("onLinkHistory", last);

        }
    }

    public void restartActivity() {
        //IMG.clearMemoryCache();
        saveAppState();
        TTSEngine.get().stop();

        Safe.run(new Runnable() {

            @Override
            public void run() {
                ImageExtractor.clearCodeDocument();
                activity.finish();
                activity.startActivity(activity.getIntent());
            }
        });
    }

    public void saveAppState() {
        AppBook bs = SettingsManager.getBookSettings();
        bs.updateFromAppState();
        SharedBooks.save(bs);

        AppProfile.save(activity);
    }

    public void onLeftPress() {
        if (AppState.get().tapZoneLeft == AppState.TAP_DO_NOTHING) {
            return;
        }
        if (AppState.get().tapZoneLeft == AppState.TAP_PREV_PAGE) {
            ui.prevChose(false);
        } else {
            ui.nextChose(false);
        }
    }

    public void onTopPress() {
        if (AppState.get().tapZoneTop == AppState.TAP_DO_NOTHING) {
            return;
        }
        if (AppState.get().tapZoneTop == AppState.TAP_PREV_PAGE) {
            ui.prevChose(false);
        } else {
            ui.nextChose(false);
        }
    }

    public void onBottomPress() {
        if (AppState.get().tapZoneBottom == AppState.TAP_DO_NOTHING) {
            return;
        }
        if (AppState.get().tapZoneBottom == AppState.TAP_NEXT_PAGE) {
            ui.nextChose(false);
        } else {
            ui.prevChose(false);
        }
    }

    public void onRightPress() {
        if (AppState.get().tapZoneRight == AppState.TAP_DO_NOTHING) {
            return;
        }
        if (AppState.get().tapZoneRight == AppState.TAP_NEXT_PAGE) {
            ui.nextChose(false);
        } else {
            ui.prevChose(false);
        }
    }

    public void onLeftPressAnimate() {
        ui.prevChose(true);
    }

    public void onRightPressAnimate() {
        ui.nextChose(true);
    }

    public void showAnnotation(Annotation annotation) {
        if (TxtUtils.isNotEmpty(annotation.text)) {
            Dialogs.showTextDialog(activity, annotation.text);
        }
        //Toast.makeText(activity, "" + annotation.text, Toast.LENGTH_SHORT).show();
    }

    public void onSingleTap() {
        ui.onSingleTap();
    }

    public void onDoubleTap(int x, int y) {
        ui.doDoubleTap(x, y);
    }

    /**
     * While reading aloud, a double tap on a word continues reading from its sentence.
     *
     * @return true when the tap hit a word and reading moved there
     */
    public boolean readAloudFromTap(int x, int y) {
        return false;
    }

    /** Repaints the pages so the read-aloud mark follows the voice. */
    public void redrawReadAloud() {
    }

    /**
     * Annotations made while this book is open, newest first: {document page, annotation count of
     * the page right after, undo group}. Annotations of one group (the pieces of one stylus
     * stroke) are undone together.
     */
    private final ArrayDeque<int[]> createdAnnotations = new ArrayDeque<>();
    private final AtomicInteger annotationGroups = new AtomicInteger();
    private volatile int openAnnotationGroup;

    /** The annotations asked for until {@link #endAnnotationGroup} are undone as one. */
    public void beginAnnotationGroup() {
        openAnnotationGroup = annotationGroups.incrementAndGet();
    }

    public void endAnnotationGroup() {
        openAnnotationGroup = 0;
    }

    /**
     * The undo group of an annotation asked for now: the open group, or one of its own. Taken
     * when the change is asked for, since it is made and recorded later on another thread.
     */
    protected int annotationGroup() {
        final int open = openAnnotationGroup;
        return open != 0 ? open : annotationGroups.incrementAndGet();
    }

    protected void recordCreatedAnnotation(int docPage, int countAfter) {
        recordCreatedAnnotation(docPage, countAfter, annotationGroups.incrementAndGet());
    }

    protected void recordCreatedAnnotation(int docPage, int countAfter, int group) {
        synchronized (createdAnnotations) {
            createdAnnotations.push(new int[]{docPage, countAfter, group});
        }
    }

    /** The newest annotation and the others of its group, newest first; empty when there is none. */
    protected List<int[]> popCreatedGroup() {
        final List<int[]> group = new ArrayList<>();
        synchronized (createdAnnotations) {
            final int[] newest = createdAnnotations.poll();
            if (newest == null) {
                return group;
            }
            group.add(newest);
            while (!createdAnnotations.isEmpty() && createdAnnotations.peek()[2] == newest[2]) {
                group.add(createdAnnotations.poll());
            }
        }
        return group;
    }

    /** A point of a stroke on a document page: page units, and how many page units one view pixel is there. */
    public static final class PagePoint {
        public final int page;
        public final PointF point;
        public final float unitsPerPx;

        public PagePoint(int page, PointF point, float unitsPerPx) {
            this.page = page;
            this.point = point;
            this.unitsPerPx = unitsPerPx;
        }
    }

    /**
     * Points drawn over the pages (DrawView) on the pages under them, one per point (null where
     * no page is); null when this view cannot map them.
     */
    public List<PagePoint> toPageUnits(List<PointF> drawPoints) {
        return null;
    }

    /**
     * An ink annotation on a page: {@code arcs} in page units, {@code width} in page units. It
     * belongs to the open undo group, if any.
     */
    public void addInk(int page, List<PointF[]> arcs, int color, float width) {
    }

    /**
     * Selects the text between two points over the pages (DrawView points), as the selection
     * anchors do.
     *
     * @return true when some text was selected
     */
    public boolean selectTextBetween(float x1, float y1, float x2, float y2) {
        AppState.get().selectedText = null;
        org.greenrobot.eventbus.EventBus.getDefault().post(new com.foobnix.pdf.search.activity.msg.MessagePageXY(
                com.foobnix.pdf.search.activity.msg.MessagePageXY.TYPE_SELECT_TEXT, getCurentPage(), x1, y1, x2, y2));
        return !TxtUtils.isEmpty(AppState.get().selectedText);
    }

    /**
     * Removes the newest annotation made while this book is open, with the others of its group
     * (one stylus stroke), when each is still the last one of its page.
     *
     * @return false when there is nothing to undo
     */
    public boolean undoLastAnnotation() {
        return false;
    }

    /**
     * Highlights lines of text of a PDF page with one highlight annotation (the AI highlights,
     * saved into the PDF).
     *
     * @param page  0-based document page
     * @param lines line rectangles in page units ({@code TextWord.getOriginal})
     */
    public void addHighlightLines(int page, List<RectF> lines, int color) {
    }

    // ---- separate marks (F-008, .agents/features/F-008-separate-marks/) ----

    /**
     * The words selected now by 0-based document page, pages in order, each page's words in
     * reading order; empty when nothing is selected.
     */
    public java.util.SortedMap<Integer, List<org.ebookdroid.droids.mupdf.codec.TextWord>> selectedWords() {
        return new java.util.TreeMap<>();
    }

    /** Pages of the document in its layout (book mode with two pages a screen counts spreads in getPageCount). */
    public int docPageCount() {
        return getPageCount();
    }

    /** The words of a document page as the view holds them; null when its text is not at hand. */
    public org.ebookdroid.droids.mupdf.codec.TextWord[][] pageText(int docPage) {
        return null;
    }

    /** Width and height of a document page in page units ({@code TextWord.getOriginal}); null when unknown. */
    public float[] pageSizeUnits(int docPage) {
        return null;
    }

    /** The separate mark drawn under a point over the pages (view coordinates), or null. */
    public com.foobnix.annotation.MarkTap.Hit markAt(float x, float y) {
        return null;
    }

    /**
     * A markup annotation for "Save marks into PDF": lines in page units, with its comment. It
     * belongs to the open undo group, so a failed save can take it back.
     */
    public void addMarkupForSave(int page, List<RectF> lines, AnnotationType type, int color, String note) {
    }

    /**
     * Writes the annotation changes into the file now, after the changes asked for before.
     *
     * @param done gets true on the main thread when the file holds them all
     */
    public void saveAnnotationsNow(final com.foobnix.android.utils.ResultResponse<Boolean> done) {
        done.onResultRecive(false);
    }

    /** The annotations made so far are no longer undone by {@link #undoLastAnnotation} (they are in the file now). */
    protected void forgetCreatedAnnotations() {
        synchronized (createdAnnotations) {
            createdAnnotations.clear();
        }
    }

    /** A tap on an annotation inside the PDF: its comment, and a way to delete it. */
    public void showEmbeddedAnnotation(final Annotation annotation) {
        com.foobnix.annotation.MarkCard.showEmbedded(activity, annotation, () -> {
            deleteAnnotation(annotation.getPageHandler(), annotation.getPage(), annotation.getIndex());
            saveAnnotationsToFile();
        });
    }

    /** One quad per line, in the order MuPDF takes them, as {@code underlineText} builds them. */
    protected static PointF[] toQuadPoints(List<RectF> lines) {
        final PointF[] quads = new PointF[lines.size() * 4];
        for (int i = 0; i < lines.size(); i++) {
            final RectF r = lines.get(i);
            quads[i * 4] = new PointF(r.left, r.bottom);
            quads[i * 4 + 1] = new PointF(r.right, r.bottom);
            quads[i * 4 + 2] = new PointF(r.right, r.top);
            quads[i * 4 + 3] = new PointF(r.left, r.top);
        }
        return quads;
    }

    public abstract String getTextForPage(int page);

    public abstract String getPageHtml();

    public abstract List<PageLink> getLinksForPage(int page);

    public void onAnnotationTap(long pageHander, int page, int index) {
        deleteAnnotation(pageHander, page, index);
        showEditDialogIfNeed();
        saveAnnotationsToFile();
    }

    public void showEditDialogIfNeed() {
        ui.showEditDialogIfNeed();
    }

    public void onLongPress(MotionEvent ev) {
        ui.onLongPress(ev);
    }

    public abstract void doSearch(String text, ResultResponse<Integer> result, int firstPage, int lastPage);

    public Activity getActivity() {
        return activity;
    }

    public void toast(final String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }

    public DocumentWrapperUI getUi() {
        return ui;
    }

    public void setUi(final DocumentWrapperUI ui) {
        this.ui = ui;
    }

    public boolean showContent(final ListView contentList) {
        return false;
    }

    public File getCurrentBook() {
        return currentBook;
    }

    public void setCurrentBook(final File currentBook) {
        this.currentBook = currentBook;
        AppSP.get().lastBookPath = currentBook.getPath();
        TempHolder.get().loadingCancelled.set(false);
        LOG.d("setCurrentBook",currentBook);
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(final String title) {
        this.title = title;
    }

    public LinkedList<Integer> getLinkHistory() {
        return linkHistory;
    }

    public void toPageDialog() {

    }

    public abstract void alignDocument();

    public abstract void centerHorizontal();

    public abstract void recyclePage(int page);

    public boolean checkReadingTimer() {
        long timeout = System.currentTimeMillis() - readTimeStart;
        LOG.d("readTimeStart  checkReadingTimer", timeout, TimeUnit.MINUTES.toMillis(AppState.get().remindRestTime));
        boolean
                needToRest =
                AppState.get().remindRestTime != -1 && timeout >= TimeUnit.MINUTES.toMillis(AppState.get().remindRestTime);
        if (alertDialog != null && alertDialog.isShowing()) {
            return needToRest;
        }
        if (needToRest) {
            alertDialog =
                    AlertDialogs.showOkDialog(activity, getString(R.string.remind_msg), R.string.read_a_book, () -> {
                        LOG.d("checkReadingTimer action");
                        resetReadTimer();
                    }, () -> {
                        LOG.d("checkReadingTimer dismiss");
                    });
        }
        return needToRest;

    }

}
