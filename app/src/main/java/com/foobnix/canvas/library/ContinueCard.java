package com.foobnix.canvas.library;

import android.app.Activity;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.foobnix.android.utils.LOG;
import com.foobnix.canvas.CanvasLook;
import com.foobnix.canvas.CanvasParts;
import com.foobnix.dao2.FileMeta;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;

import java.io.File;

/**
 * The Continue reading card at the top of Recent (library idea 13): the book read last, as a
 * cover, title, author, "42% · page 61 of 146", a progress line and one Continue button that
 * opens it like a tap on the list row. Drawn in the canvas look only (the Ink theme keeps the
 * plain list).
 */
public final class ContinueCard {

    private static final int COVER_W_DP = 76;
    private static final int COVER_H_DP = 108;

    private final Activity activity;
    private final LinearLayout root;
    private final ImageView cover;
    private final TextView label;
    private final TextView title;
    private final TextView author;
    private final TextView where;
    private final View line;
    private final TextView button;
    private FileMeta meta;

    /** @param openBook what a tap on the card or the button does with the book it shows */
    public ContinueCard(Activity a, final java.util.function.Consumer<FileMeta> openBook) {
        this.activity = a;
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        final int pad = CanvasLook.dp(12);
        root.setPadding(pad, pad, pad, pad);
        final LinearLayout.LayoutParams rootLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        rootLp.setMargins(CanvasLook.dp(8), 0, CanvasLook.dp(8), CanvasLook.dp(8));
        root.setLayoutParams(rootLp);
        root.setVisibility(View.GONE);

        cover = new ImageView(a);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundColor(CanvasLook.surface2());
        root.addView(cover, new LinearLayout.LayoutParams(CanvasLook.dp(COVER_W_DP), CanvasLook.dp(COVER_H_DP)));
        TintUtil.roundCorners(cover, CanvasLook.dp(8));

        final LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        colLp.leftMargin = CanvasLook.dp(14);
        root.addView(col, colLp);

        label = new TextView(a);
        label.setText(R.string.continue_reading_label);
        col.addView(label);

        title = new TextView(a);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title, topMargin(4));

        author = new TextView(a);
        author.setMaxLines(1);
        author.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(author, topMargin(2));

        where = new TextView(a);
        col.addView(where, topMargin(8));

        line = new View(a);
        final LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                CanvasLook.dp(3));
        lineLp.topMargin = CanvasLook.dp(6);
        col.addView(line, lineLp);

        button = new TextView(a);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(CanvasLook.target());
        button.setPadding(CanvasLook.dp(20), 0, CanvasLook.dp(20), 0);
        final LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = CanvasLook.dp(10);
        col.addView(button, btnLp);

        restyle();

        final View.OnClickListener click = v -> {
            if (meta != null) {
                openBook.accept(meta);
            }
        };
        root.setOnClickListener(click);
        button.setOnClickListener(click);
    }

    /** What a long press on the card does with its book (the book's options: it is no longer a row of the list). */
    public void setOnLongPress(final java.util.function.Consumer<FileMeta> onLongPress) {
        root.setOnLongClickListener(v -> {
            if (meta == null || onLongPress == null) {
                return false;
            }
            onLongPress.accept(meta);
            return true;
        });
    }

    private static LinearLayout.LayoutParams topMargin(int dp) {
        final LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = CanvasLook.dp(dp);
        return lp;
    }

    /** Paints the tokens again (the theme can change while the tab lives). */
    private void restyle() {
        root.setBackground(CanvasParts.ripple(CanvasParts.card()));
        CanvasParts.label(label, true);
        CanvasParts.text(title, 17, 600);
        CanvasParts.secondary(author);
        CanvasParts.text(where, CanvasLook.TEXT_BODY, 500);
        CanvasParts.text(button, CanvasLook.TEXT_BODY, 600);
        button.setTextColor(CanvasLook.onAccent());
        button.setBackground(CanvasParts.primaryButton());
    }

    public View getView() {
        return root;
    }

    /** Shows the book, or hides the card when there is none (or the Ink theme is on). */
    public void bind(FileMeta book) {
        meta = book;
        if (book == null || !CanvasLook.isOn()) {
            root.setVisibility(View.GONE);
            return;
        }
        try {
            restyle();
            String name = book.getTitle();
            if (name == null || name.trim().isEmpty()) {
                name = new File(book.getPath()).getName();
            }
            title.setText(name);
            final String by = book.getAuthor();
            author.setText(by == null ? "" : by);
            author.setVisibility(by == null || by.trim().isEmpty() ? View.GONE : View.VISIBLE);

            final Float progress = book.getIsRecentProgress();
            final String text = ContinueLine.text(progress, book.getPages(),
                    activity.getString(R.string.continue_reading_percent_page),
                    activity.getString(R.string.continue_reading_percent));
            where.setText(text == null ? "" : text);
            where.setVisibility(text == null ? View.GONE : View.VISIBLE);
            if (text == null) {
                line.setVisibility(View.GONE);
            } else {
                line.setVisibility(View.VISIBLE);
                TintUtil.setProgressLine(line, CanvasLook.line(), CanvasLook.accent(),
                        CoverState.fraction(progress));
            }
            button.setText(ContinueLine.finished(progress) ? R.string.continue_reading_open
                    : R.string.continue_reading_button);
            root.setContentDescription(activity.getString(R.string.continue_reading_cd, name));

            IMG.getCoverPageWithEffect(activity, book.getPath(), null).into(cover);
            root.setVisibility(View.VISIBLE);
        } catch (Exception e) {
            LOG.e(e);
            root.setVisibility(View.GONE);
        }
    }
}
