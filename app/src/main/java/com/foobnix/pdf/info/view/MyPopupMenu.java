package com.foobnix.pdf.info.view;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;
import android.view.ActionProvider;
import android.view.ContextMenu;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.MenuItem.OnMenuItemClickListener;
import android.view.SubMenu;
import android.view.View;
import android.view.View.MeasureSpec;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListAdapter;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.PopupWindow.OnDismissListener;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.foobnix.android.utils.Apps;
import com.foobnix.android.utils.BaseItemLayoutAdapter;
import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.Keyboards;
import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.TxtUtils;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.ADS;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.pdf.info.model.BookCSS;
import com.foobnix.pdf.info.wrapper.MagicHelper;
import com.foobnix.ui2.MainTabs2;

import java.util.ArrayList;
import java.util.List;

public class MyPopupMenu {
    Context c;
    List<Menu> list = new ArrayList<Menu>();
    private View anchor;
    private boolean isTabsActivity;
    private boolean isLightSurface;
    private OnDismissListener onDismissListener;
    /** The bar the popup's top edge sits on (null: the plain drop-down below the anchor). */
    private View attachBelow;

    public MyPopupMenu(Context c, View anchor) {
        this.c = c;
        this.anchor = anchor;
        isTabsActivity = c instanceof MainTabs2;
        isLightSurface = TintUtil.isLightSurface(c, android.R.attr.colorBackgroundFloating);


    }

    public MyPopupMenu(View anchor) {
        this.c = anchor.getContext();
        this.anchor = anchor;
        isTabsActivity = c instanceof MainTabs2;
        isLightSurface = TintUtil.isLightSurface(c, android.R.attr.colorBackgroundFloating);


    }

    public void show() {
        show(-1, false);
    }

    /** The colour every icon in the menu is drawn in, on the surface the menu stands on. */
    private void tintMenuIcon(ImageView imageView) {
        if (isTabsActivity) {
            if (AppState.get().appTheme == AppState.THEME_INK ||
                    AppState.get().appTheme == AppState.THEME_LIGHT) {
                TintUtil.setTintImageWithAlpha(imageView, TintUtil.color);
            } else {
                TintUtil.setTintImageWithAlpha(imageView, Color.WHITE);
            }
        } else if (isLightSurface) {
            // A reader's menu drawn white would swallow the white its bars' icons wear, so on
            // a light menu an icon takes the theme colour.
            TintUtil.setTintImageWithAlpha(imageView, TintUtil.color);
        } else {
            TintUtil.setTintImageWithAlpha(imageView, MagicHelper.getSheetMarkColor());
        }
    }

    public void show(int pos, boolean isLong) {
        try {
            if (c instanceof MainTabs2) {
                ADS.hideAdsTemp((Activity) c);
            }
        } catch (Exception e) {
            LOG.e(e);
        }

        final ListPopupWindow p1 = new ListPopupWindow(c);


        if (AppState.get().isEnableAccessibility) {
            getMenu(0).add(R.string.close).setOnMenuItemClickListener(new OnMenuItemClickListener() {
                @Override
                public boolean onMenuItemClick(MenuItem item) {
                    p1.dismiss();
                    return true;
                }
            });
        }


        BaseItemLayoutAdapter<Menu> a = new BaseItemLayoutAdapter<Menu>(c, R.layout.item_dict_line, list) {
            @Override
            public void populateView(View layout, int position, final Menu item) {
                TextView textView = (TextView) layout.findViewById(R.id.text1);
                TextView profileLetter = (TextView) layout.findViewById(R.id.profileLetter);
                profileLetter.setVisibility(View.GONE);

                final String stringRes = item.stringRes;
                textView.setVisibility(TxtUtils.visibleIf(TxtUtils.isNotEmpty(stringRes)));
                textView.setText(stringRes);
                textView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
                // a recycled row that was a danger row (textColor) gets the menu's colour back
                if (textView.getTag(R.id.text1) == null) {
                    textView.setTag(R.id.text1, textView.getTextColors());
                } else {
                    textView.setTextColor((ColorStateList) textView.getTag(R.id.text1));
                }

                // A head names what the rows under it choose between: set in caps, underlined,
                // and out of reach of a tap. Rows come back recycled, so the plain ones undo it.
                textView.setAllCaps(item.isTitle);
                textView.setTypeface(null, item.isTitle ? Typeface.BOLD : Typeface.NORMAL);
                if (item.isTitle) {
                    textView.setPaintFlags(textView.getPaintFlags() | Paint.UNDERLINE_TEXT_FLAG);
                } else {
                    textView.setPaintFlags(textView.getPaintFlags() & ~Paint.UNDERLINE_TEXT_FLAG);
                }

                if (TxtUtils.isNotEmpty(item.fontPath)) {
                    textView.setTypeface(BookCSS.getTypeFaceForFont(item.fontPath));
                }
                if (AppState.get().appTheme == AppState.THEME_INK) {
                    textView.setTextColor(Color.BLACK);
                }

                CheckBox checkbox1 = (CheckBox) layout.findViewById(R.id.checkbox1);
                checkbox1.setVisibility(View.GONE);

                if (TxtUtils.isNotEmpty(item.checkboxString)) {
                    checkbox1.setVisibility(View.VISIBLE);
                    checkbox1.setText(item.checkboxString);
                    checkbox1.setOnCheckedChangeListener(null);
                    checkbox1.setChecked(item.checkboxState);
                    checkbox1.setOnCheckedChangeListener(item.checkedChangeListener);
                }


                // A mark goes at the end of the row, after the name; an icon stands in the
                // column in front of it. Rows come back recycled, so both are set every time.
                ImageView imageEnd = (ImageView) layout.findViewById(R.id.imageEnd);
                imageEnd.setVisibility(View.GONE);
                if (item.smallIcon && item.iconRes != 0) {
                    imageEnd.setVisibility(View.VISIBLE);
                    imageEnd.setImageResource(item.iconRes);
                    tintMenuIcon(imageEnd);
                }

                ImageView imageView = (ImageView) layout.findViewById(R.id.image1);
                // Where any row in the menu carries an icon of its own, the rows without one
                // keep the room it takes: the names all start at the same place.
                boolean anyIcon = false;
                for (Menu other : list) {
                    if (other.iconRes != 0 && !other.smallIcon) {
                        anyIcon = true;
                        break;
                    }
                }
                imageView.setVisibility(anyIcon ? View.INVISIBLE : View.GONE);
                if (item.iconRes != 0 && !item.smallIcon) {
                    imageView.setVisibility(View.VISIBLE);
                    imageView.setImageResource(item.iconRes);
                    if (item.iconColor != null) {
                        TintUtil.setTintImageWithAlpha(imageView, item.iconColor);
                    } else if (item.iconRes == R.mipmap.icon_pdf_pro || Boolean.TRUE.equals(item.active)) {
                        TintUtil.setNoTintImage(imageView);
                    } else if (Boolean.FALSE.equals(item.active)) {
                        TintUtil.setTintImageWithAlpha(imageView, Color.LTGRAY);
                    } else {
                        tintMenuIcon(imageView);
                    }
                } else if (item.drawable != null) {
                    profileLetter.setVisibility(View.VISIBLE);
                    profileLetter.setText(item.letter);
                    profileLetter.setBackgroundDrawable(item.drawable);
                    imageView.setVisibility(View.GONE);
                } else {
                    imageView.setVisibility(View.GONE);
                }
                // the status pill at the far end; the name takes the room between (rows are recycled)
                TextView type1 = (TextView) layout.findViewById(R.id.type1);
                final boolean withStatus = TxtUtils.isNotEmpty(item.status) && !item.isTitle;
                if (textView.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) textView.getLayoutParams();
                    lp.width = withStatus ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
                    lp.weight = withStatus ? 1 : 0;
                    textView.setLayoutParams(lp);
                }
                if (type1 != null) {
                    type1.setVisibility(withStatus ? View.VISIBLE : View.GONE);
                    if (withStatus) {
                        type1.setText(item.status);
                        com.foobnix.canvas.dialogs.CanvasDialogs.statusPill(type1);
                    }
                }
                // the canvas look (T9): 15sp rows in ink, heads as mono labels, icons in ink-2
                if (com.foobnix.canvas.CanvasLook.isOn()) {
                    com.foobnix.canvas.dialogs.CanvasDialogs.menuRow(layout, item.isTitle,
                            TxtUtils.isNotEmpty(item.fontPath),
                            item.iconRes != R.mipmap.icon_pdf_pro && item.active == null && item.iconColor == null);
                }
                // last, over the theme's and the canvas look's ink (rows are recycled: set only where asked)
                if (item.textColor != null && !item.isTitle) {
                    textView.setTextColor(item.textColor);
                }
                if (item.isTitle) {
                    layout.setOnClickListener(null);
                    layout.setOnLongClickListener(null);
                    layout.setClickable(false);
                    layout.setLongClickable(false);
                    return;
                }

                layout.setOnClickListener(new OnClickListener() {

                    @Override
                    public void onClick(View v) {
                        if (item.click != null) {
                            item.click.onMenuItemClick(new MyMenuItem(stringRes));
                        }
                        try {
                            p1.dismiss();
                        } catch (Exception e) {
                            LOG.e(e);
                        }
                    }
                });

                layout.setOnLongClickListener(new OnLongClickListener() {

                    @Override
                    public boolean onLongClick(View v) {
                        if (item.onLongClick == null) {
                            return false;
                        }
                        item.onLongClick.onMenuItemClick(new MyMenuItem(stringRes));
                        try {
                            p1.dismiss();
                        } catch (Exception e) {
                            LOG.e(e);
                        }
                        return true;
                    }

                });

            }
        };

        if (anchor != null) {

            p1.setModal(true);
            p1.setOnDismissListener(new OnDismissListener() {

                @Override
                public void onDismiss() {
                    p1.dismiss();
                    if (isTabsActivity) {
                        if (AppState.get().fullScreenMainMode == AppState.FULL_SCREEN_FULLSCREEN) {
                            Keyboards.hideNavigation((Activity) c);
                        }
                    } else {
                        if (AppState.get().fullScreenMode == AppState.FULL_SCREEN_FULLSCREEN) {
                            Keyboards.hideNavigation((Activity) c);
                        }
                    }
                    if (onDismissListener != null) {
                        onDismissListener.onDismiss();
                    }

                }

            });


            if (attachBelow != null && attachBelow != anchor) {
                // placed from the bar, not the button: the AI button spins while a task runs,
                // and a rotated view reports a moved position, so the menu used to land too high
                anchorToBar(p1, anchor, attachBelow);
            } else {
                p1.setAnchorView(anchor);
            }


            p1.setAdapter(a);

            try {
                p1.setWidth(measureContentWidth(a, c) + Dips.dpToPx(20));
            } catch (Exception e) {
                LOG.e(e);
                p1.setWidth(200);
            }
            if(isLong) {
                p1.setHeight(Dips.screenHeight() / 2 + Dips.dpToPx(80));
            }
            //p1.setWidth(ListPopupWindow.MATCH_PARENT);
            //p1.setDropDownGravity(Gravity.CENTER);

            if (com.foobnix.canvas.CanvasLook.isOn()) {
                com.foobnix.canvas.dialogs.CanvasDialogs.popup(p1, c);
            }
            try {
                p1.show();
                if (attachBelow != null) {
                    stickBelow(p1, attachBelow);
                }
            }catch (Exception e) {
                LOG.e(e);
            }

            if (pos != -1) {
                p1.setSelection(pos - 2);
            }
        } else {
            final AlertDialog.Builder builder = new AlertDialog.Builder(c);
            ListView list = new ListView(c);
            list.setDivider(null);
            list.setAdapter(a);
            builder.setView(list);
            final AlertDialog shown = builder.show();
            if (com.foobnix.canvas.CanvasLook.isOn()) {
                com.foobnix.canvas.dialogs.CanvasDialogs.style(shown);
            }
        }

    }

    private int measureContentWidth(ListAdapter listAdapter, Context mContext) {
        ViewGroup mMeasureParent = null;
        int maxWidth = 0;
        View itemView = null;
        int itemType = 0;

        final ListAdapter adapter = listAdapter;
        final int widthMeasureSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        final int heightMeasureSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        final int count = adapter.getCount();
        for (int i = 0; i < count; i++) {
            final int positionType = adapter.getItemViewType(i);
            if (positionType != itemType) {
                itemType = positionType;
                itemView = null;
            }

            if (mMeasureParent == null) {
                mMeasureParent = new FrameLayout(mContext);
            }

            itemView = adapter.getView(i, itemView, mMeasureParent);
            itemView.measure(widthMeasureSpec, heightMeasureSpec);

            final int itemWidth = itemView.getMeasuredWidth();

            if (itemWidth > maxWidth) {
                maxWidth = itemWidth;
            }
        }

        return maxWidth;
    }

    public Menu getMenu() {
        Menu m = new Menu();
        list.add(m);
        return m;
    }
    public Menu getMenu(int pos) {
        Menu m = new Menu();
        list.add(pos, m);
        return m;
    }

    public Menu getMenu(int icon, int text, Runnable run) {
        Menu m = new Menu();
        m.setIcon(icon);
        m.add(text);
        m.setOnMenuItemClickListener(new OnMenuItemClickListener() {
            @Override
            public boolean onMenuItemClick(MenuItem item) {
                run.run();
                return true;
            }
        });

        list.add(m);

        return m;
    }

    public void setAnchor(View anchor) {
        this.anchor = anchor;
    }

    /**
     * The popup's top edge sits on {@code bar}'s bottom edge (a panel hanging from the reader's
     * top bar), wherever the drop-down below the anchor would have put it.
     */
    public MyPopupMenu attachBelow(View bar) {
        this.attachBelow = bar;
        return this;
    }

    /**
     * The bar an anchor stands in: its highest parent shorter than half the window (the reader's
     * top panel for a button of it), or the anchor itself.
     */
    public static View barOf(View anchor) {
        final View root = anchor.getRootView();
        View bar = anchor;
        for (ViewParent p = anchor.getParent(); p instanceof View; p = p.getParent()) {
            final View v = (View) p;
            if (v == root || v.getHeight() >= root.getHeight() / 2) {
                break;
            }
            bar = v;
        }
        return bar;
    }

    /**
     * Moves a shown popup so its top is on the bar's bottom edge, before it is drawn.
     * <p>
     * DHP 2026-12-09 (screenshot): the ✦ menu stood about a status bar's height below the reader's
     * top panel ("the panel is detached from the header"). The drop-down position is worked out
     * against the window's insets, which the reader's full-screen layout makes differ from where
     * the bar is drawn; measuring both on the screen does not depend on them.
     */
    /**
     * Anchors the menu to {@code bar} at the button's place along it. The place comes from
     * layout positions, which a rotation or other transform of the button does not change.
     */
    private static void anchorToBar(ListPopupWindow p, View anchor, View bar) {
        int left = 0;
        View v = anchor;
        while (v != bar) {
            left += v.getLeft();
            final ViewParent parent = v.getParent();
            if (!(parent instanceof View)) {
                p.setAnchorView(anchor);
                return;
            }
            v = (View) parent;
            left -= v.getScrollX();
        }
        p.setAnchorView(bar);
        if (bar.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
            p.setDropDownGravity(Gravity.TOP | Gravity.RIGHT);
            p.setHorizontalOffset(left + anchor.getWidth() - bar.getWidth());
        } else {
            p.setDropDownGravity(Gravity.TOP | Gravity.LEFT);
            p.setHorizontalOffset(left);
        }
    }

    private static void stickBelow(final ListPopupWindow p, final View bar) {
        final ListView list = p.getListView();
        if (list == null) {
            return;
        }
        final View root = list.getRootView();
        final ViewTreeObserver.OnPreDrawListener[] self = {null};
        self[0] = new ViewTreeObserver.OnPreDrawListener() {
            private int tries;

            @Override
            public boolean onPreDraw() {
                final int[] popupAt = new int[2];
                final int[] barAt = new int[2];
                int delta = 0;
                if (p.isShowing() && bar.isAttachedToWindow()) {
                    root.getLocationOnScreen(popupAt);
                    bar.getLocationOnScreen(barAt);
                    delta = popupAt[1] - (barAt[1] + bar.getHeight());
                }
                if (Math.abs(delta) <= 1 || tries++ >= 2) {
                    if (root.getViewTreeObserver().isAlive()) {
                        root.getViewTreeObserver().removeOnPreDrawListener(self[0]);
                    }
                    return true;
                }
                p.setVerticalOffset(p.getVerticalOffset() - delta);
                p.show();
                return false;
            }
        };
        root.getViewTreeObserver().addOnPreDrawListener(self[0]);
    }

    public void setOnDismissListener(OnDismissListener onDismissListener) {
        this.onDismissListener = onDismissListener;
    }

    public static class MyMenuItem implements MenuItem {
        String title;

        public MyMenuItem(String title) {
            this.title = title;
        }

        @Override
        public String getTitle() {
            return title;
        }

        @Override
        public MenuItem setIconTintList(@Nullable ColorStateList tint) {
            return null;
        }

        @Nullable
        @Override
        public ColorStateList getIconTintList() {
            return null;
        }

        @Override
        public MenuItem setIconTintMode(@Nullable PorterDuff.Mode tintMode) {
            return null;
        }

        @Nullable
        @Override
        public PorterDuff.Mode getIconTintMode() {
            return null;
        }

        @Override
        public MenuItem setShortcut(char numericChar, char alphaChar, int numericModifiers, int alphaModifiers) {
            return null;
        }

        @Override
        public MenuItem setNumericShortcut(char numericChar, int numericModifiers) {
            return null;
        }

        @Override
        public int getNumericModifiers() {
            return 0;
        }

        @Override
        public MenuItem setAlphabeticShortcut(char alphaChar, int alphaModifiers) {
            return null;
        }

        @Override
        public int getAlphabeticModifiers() {
            return 0;
        }

        @Override
        public MenuItem setContentDescription(CharSequence contentDescription) {
            return null;
        }

        @Override
        public CharSequence getContentDescription() {
            return null;
        }

        @Override
        public MenuItem setTooltipText(CharSequence tooltipText) {
            return null;
        }

        @Override
        public CharSequence getTooltipText() {
            return null;
        }

        @Override
        public int getItemId() {
            return 0;
        }

        @Override
        public int getGroupId() {
            return 0;
        }

        @Override
        public int getOrder() {
            return 0;
        }

        @Override
        public MenuItem setTitle(CharSequence title) {
            return null;
        }

        @Override
        public MenuItem setTitle(int title) {
            return null;
        }

        @Override
        public MenuItem setTitleCondensed(CharSequence title) {
            return null;
        }

        @Override
        public CharSequence getTitleCondensed() {
            return null;
        }

        @Override
        public MenuItem setIcon(Drawable icon) {
            return null;
        }

        @Override
        public MenuItem setIcon(int iconRes) {
            return null;
        }

        @Override
        public Drawable getIcon() {
            return null;
        }

        @Override
        public MenuItem setIntent(Intent intent) {
            return null;
        }

        @Override
        public Intent getIntent() {
            return null;
        }

        @Override
        public MenuItem setShortcut(char numericChar, char alphaChar) {
            return null;
        }

        @Override
        public MenuItem setNumericShortcut(char numericChar) {
            return null;
        }

        @Override
        public char getNumericShortcut() {
            return 0;
        }

        @Override
        public MenuItem setAlphabeticShortcut(char alphaChar) {
            return null;
        }

        @Override
        public char getAlphabeticShortcut() {
            return 0;
        }

        @Override
        public MenuItem setCheckable(boolean checkable) {
            return null;
        }

        @Override
        public boolean isCheckable() {
            return false;
        }

        @Override
        public MenuItem setChecked(boolean checked) {
            return null;
        }

        @Override
        public boolean isChecked() {
            return false;
        }

        @Override
        public MenuItem setVisible(boolean visible) {
            return null;
        }

        @Override
        public boolean isVisible() {
            return false;
        }

        @Override
        public MenuItem setEnabled(boolean enabled) {
            return null;
        }

        @Override
        public boolean isEnabled() {
            return false;
        }

        @Override
        public boolean hasSubMenu() {
            return false;
        }

        @Override
        public SubMenu getSubMenu() {
            return null;
        }

        @Override
        public MenuItem setOnMenuItemClickListener(OnMenuItemClickListener menuItemClickListener) {
            return null;
        }

        @Override
        public ContextMenu.ContextMenuInfo getMenuInfo() {
            return null;
        }

        @Override
        public void setShowAsAction(int actionEnum) {

        }

        @Override
        public MenuItem setShowAsActionFlags(int actionEnum) {
            return null;
        }

        @Override
        public MenuItem setActionView(View view) {
            return null;
        }

        @Override
        public MenuItem setActionView(int resId) {
            return null;
        }

        @Override
        public View getActionView() {
            return null;
        }

        @Override
        public MenuItem setActionProvider(ActionProvider actionProvider) {
            return null;
        }

        @Override
        public ActionProvider getActionProvider() {
            return null;
        }

        @Override
        public boolean expandActionView() {
            return false;
        }

        @Override
        public boolean collapseActionView() {
            return false;
        }

        @Override
        public boolean isActionViewExpanded() {
            return false;
        }

        @Override
        public MenuItem setOnActionExpandListener(OnActionExpandListener listener) {
            return null;
        }
    }

    public class Menu {
        String stringRes;
        int iconRes;
        Drawable drawable;
        String letter;
        OnMenuItemClickListener click;
        OnMenuItemClickListener onLongClick;
        Boolean active;
        /** A colour the row's icon is drawn in instead of the menu's (e.g. AI: result stored or not). */
        Integer iconColor;
        /** A colour the row's name is written in instead of the menu's (a row that deletes). */
        Integer textColor;
        String status;
        boolean smallIcon;
        String checkboxString;
        boolean checkboxState;
        CompoundButton.OnCheckedChangeListener checkedChangeListener;
        boolean isTitle;
        private String fontPath;

        /** Makes the row the popup's head: named, underlined, and not there to be tapped. */
        public Menu asTitle() {
            this.isTitle = true;
            return this;
        }

        public Menu add(int res) {
            if(res>0) {
                this.stringRes = c.getString(res);
            }
            return this;
        }

        public Menu add(String name) {
            if(TxtUtils.isNotEmpty(name)) {
                this.stringRes = name;
            }
            return this;
        }

        public Menu addCheckbox(String name, boolean state, CompoundButton.OnCheckedChangeListener listener) {
            this.checkboxString = name;
            this.checkboxState = state;
            this.checkedChangeListener = listener;
            return this;
        }

        public Menu add(String name, String fontPath) {
            this.stringRes = name;
            this.fontPath = fontPath;
            return this;
        }

        public Menu setIcon(int res) {
            this.iconRes = res;
            return this;
        }

        /** An icon that marks a row rather than naming it: drawn small, and kept close to the name. */
        public Menu setIconSmall(int res) {
            this.iconRes = res;
            this.smallIcon = res != 0;
            return this;
        }

        public Menu setDrawable(String letter, Drawable d) {
            this.drawable = d;
            this.letter = letter;
            return this;
        }

        public Menu active(Boolean active) {
            this.active = active;
            return this;
        }

        /**
         * A short word at the end of the row in a pill ("Ready" in the AI menu: its result is
         * stored); null for none.
         */
        public Menu status(String status) {
            this.status = status;
            return this;
        }

        /** Draws the row's icon in {@code color}; null keeps the menu's colour. */
        public Menu iconColor(Integer color) {
            this.iconColor = color;
            return this;
        }

        /** Writes the row's name in {@code color}; null keeps the menu's colour. */
        public Menu textColor(Integer color) {
            this.textColor = color;
            return this;
        }

        public Menu setOnMenuItemClickListener(OnMenuItemClickListener onclick) {
            this.click = onclick;
            return this;
        }

        public Menu setOnMenuItemLongClickListener(OnMenuItemClickListener onLongClick) {
            this.onLongClick = onLongClick;
            return this;
        }

    }

}
