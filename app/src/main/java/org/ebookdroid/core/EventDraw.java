package org.ebookdroid.core;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Paint.Style;
import android.graphics.RectF;
import android.text.TextPaint;

import androidx.core.graphics.ColorUtils;

import com.foobnix.LibreraApp;
import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.LOG;
import com.foobnix.model.AppSP;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.model.BookCSS;
import com.foobnix.pdf.info.wrapper.MagicHelper;
import com.foobnix.pdf.info.wrapper.ReadingSurface;
import com.foobnix.ai.AiHighlights;
import com.foobnix.tts.TTSHighlight;

import org.ebookdroid.core.codec.PageLink;
import org.ebookdroid.ui.viewer.IActivityController;
import org.emdev.utils.LengthUtils;

import java.util.List;
import java.util.Queue;

public class EventDraw implements IEvent {

    static Paint rect = new Paint();

    static {
        rect.setColor(Color.DKGRAY);
        rect.setStrokeWidth(Dips.DP_1);
        rect.setStyle(Style.STROKE);

    }

    final RectF fixedPageBounds = new RectF();
    private final Queue<EventDraw> eventQueue;
    public ViewState viewState;
    public PageTreeLevel level;
    public Canvas canvas;
    RectF pageBounds;
    Paint paintWrods = new Paint();
    private IActivityController base;

    EventDraw(final Queue<EventDraw> eventQueue) {
        this.eventQueue = eventQueue;
        paintWrods.setAlpha(60);
        paintWrods.setStrokeWidth(Dips.dpToPx(1));
        paintWrods.setTextSize(30);
    }

    void init(final ViewState viewState, final Canvas canvas, IActivityController base) {
        this.viewState = viewState;
        this.base = base;
        this.level = PageTreeLevel.getLevel(viewState.zoom);
        this.canvas = canvas;

    }

    void init(final EventDraw event, final Canvas canvas, IActivityController base) {
        this.base = base;
        this.viewState = event.viewState;
        this.level = event.level;
        this.canvas = canvas;
    }

    void release() {
        this.canvas = null;
        this.level = null;
        this.pageBounds = null;
        this.viewState = null;
        eventQueue.offer(this);
    }

    @Override
    public ViewState process() {
        try {

//            if (AppState.get().isOLED && !AppState.get().isDayNotInvert /* && MagicHelper.getBgColor() == Color.BLACK */) {
//                viewState.paint.backgroundFillPaint.setColor(Color.BLACK);
//            } else {
//                viewState.paint.backgroundFillPaint.setColor(MagicHelper.ligtherColor(MagicHelper.getBgColor()));
//            }
            if (canvas != null && ReadingSurface.isOn()) {
                // the gaps between the pages, the room beside a zoomed-out page and past either
                // end are the page's own paper
                ReadingSurface.fill(canvas, viewState.ctrl.getView().getView());
            } else {
                viewState.paint.backgroundFillPaint.setColor(MagicHelper.getForegroundColor());
                if (canvas != null) {
                    canvas.drawRect(canvas.getClipBounds(), viewState.paint.backgroundFillPaint);
                }
            }

            viewState.ctrl.drawView(this);
            return viewState;
        } finally {
            release();
        }
    }

    @Override
    public boolean process(final Page page) {
        pageBounds = viewState.getBounds(page);

        drawPageBackground(page);

        final boolean res = process(page.nodes);

        if (MagicHelper.isNeedBookBackgroundImage() && ReadingSurface.isOn()) {
            // the texture round the page, cut to the page: one sheet with no seam between pages
            canvas.save();
            canvas.clipRect(fixedPageBounds);
            ReadingSurface.overlay(canvas, viewState.ctrl.getView().getView());
            canvas.restore();
        } else if (MagicHelper.isNeedBookBackgroundImage()) {


            Bitmap bgBitmap = MagicHelper.getBackgroundImage();
            Matrix m = new Matrix();
            float width = fixedPageBounds.width();
            float height = fixedPageBounds.height();
            m.setScale(width / bgBitmap.getWidth(), height / bgBitmap.getHeight());
            m.postTranslate(fixedPageBounds.left, fixedPageBounds.top);

            Paint p = new Paint();
            p.setFilterBitmap(false);
            p.setAntiAlias(false);
            p.setDither(false);

            p.setAlpha(255 - MagicHelper.getTransparencyInt());
            canvas.drawBitmap(bgBitmap, m, p);
        }
        //if (AppState.get().isOLED && !AppState.get().isDayNotInvert/* && !TempHolder.get().isTextFormat */) {
          //  canvas.drawRect(fixedPageBounds.left - Dips.DP_1, fixedPageBounds.top - Dips.DP_1,
           //     fixedPageBounds.right + Dips.DP_1, fixedPageBounds.bottom + Dips.DP_1, rect);
        //}

        if (AppState.get().isShowLastPageRed && AppSP.get().readingMode == AppState.READING_MODE_MUSICIAN && page.isLastPage) {
            rect.setColor(ColorUtils.setAlphaComponent(Color.RED, 150));
            rect.setStyle(Style.FILL);
            canvas.drawRect(fixedPageBounds.left - Dips.DP_1, fixedPageBounds.bottom - Dips.DP_25, fixedPageBounds.right + Dips.DP_1, fixedPageBounds.bottom + Dips.DP_1, rect);
            canvas.drawRect(fixedPageBounds.left - Dips.DP_1, fixedPageBounds.bottom - fixedPageBounds.height() / 4 - Dips.DP_5, fixedPageBounds.right + Dips.DP_1, fixedPageBounds.bottom - fixedPageBounds.height() / 4, rect);

        } else if (AppState.get().isShowLineDividing && AppSP.get().readingMode == AppState.READING_MODE_MUSICIAN) {
            rect.setColor(ColorUtils.setAlphaComponent(Color.GRAY, 200));
            rect.setStyle(Style.FILL);
            canvas.drawRect(fixedPageBounds.left - Dips.DP_1, fixedPageBounds.bottom - Dips.DP_2, fixedPageBounds.right + Dips.DP_1, fixedPageBounds.bottom + Dips.DP_1, rect);

        }


        // TODO Draw there
        // drawLine(page);
        if (!(BookCSS.get().isTextFormat() || AppSP.get().readingMode == AppState.READING_MODE_MUSICIAN)) {
            drawPageLinks(page);
        }
        // drawSomething(page);
        // drawHighlights(page);
        drawSelectedText(page);
        drawMarks(page);
        drawAiHighlights(page);
        drawPreQuestions(page);
        drawUpdated(page);
        drawReadAloud(page);

        return res;
    }

    /** The reader's own marks, kept outside the book (F-008, see MarksLayer). */
    private void drawMarks(final Page page) {
        final com.foobnix.annotation.MarksLayer layer = com.foobnix.annotation.MarksLayer.get();
        if (layer.count() == 0) {
            return;
        }
        final List<com.foobnix.annotation.MarksLayer.Shape> shapes = layer.shapesFor(page.index.docIndex, page.texts);
        if (shapes.isEmpty()) {
            return;
        }
        // the page's place on screen: marks are page-relative like the words
        final RectF unit = page.getPageRegion(pageBounds, new RectF(0, 0, 1, 1));
        if (unit == null) {
            return;
        }
        unit.offset(-viewState.viewBase.x, -viewState.viewBase.y);
        layer.draw(canvas, shapes, unit.left, unit.top, unit.width(), unit.height());
    }

    /** Marks the key passages the AI picked, see {@link AiHighlights}. */
    private void drawAiHighlights(final Page page) {
        final AiHighlights highlights = AiHighlights.get();
        if (!highlights.isVisible() || highlights.count() == 0) {
            return;
        }
        for (RectF band : highlights.bandsFor(page.index.docIndex, page.texts)) {
            final RectF rect = page.getPageRegion(pageBounds, new RectF(band));
            if (rect == null) {
                continue;
            }
            rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
            AiHighlights.onPage(band, rect, fixedPageBounds.left);
            if (!com.foobnix.assist.xray.XrayStyle.draw(canvas, rect, band)) {
                canvas.drawRect(rect, highlights.paint(band));
            }
        }
    }

    /** Underlines the answers of the reader's pre-questions (Assist.PRE_QUESTIONS; none when off). */
    private void drawPreQuestions(final Page page) {
        for (RectF line : com.foobnix.assist.prequestions.PreQMarks.underlines(page.index.docIndex, page.texts)) {
            final RectF rect = page.getPageRegion(pageBounds, new RectF(line));
            if (rect != null) {
                rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
                canvas.drawRect(rect, com.foobnix.assist.prequestions.PreQMarks.paint());
            }
        }
    }

    /** Margin marks of the notes of "The book, updated" (Assist.UPDATED; none when off). */
    private void drawUpdated(final Page page) {
        if (!com.foobnix.assist.AssistSwitch.UPDATED_MARKS.isOn()) {
            return;
        }
        final RectF unit = page.getPageRegion(pageBounds, new RectF(0, 0, 1, 1));
        if (unit != null) {
            unit.offset(-viewState.viewBase.x, -viewState.viewBase.y);
            com.foobnix.assist.updated.UpdatedMarks.draw(canvas, page.index.docIndex, page.texts, unit);
        }
    }

    /** Marks the sentence being read aloud, see {@link TTSHighlight}. */
    private void drawReadAloud(final Page page) {
        if (!TTSHighlight.isEnabled() || !TTSHighlight.get().isActive()) {
            return;
        }
        final List<RectF> bands = TTSHighlight.get().bandsFor(page.index.docIndex, page.texts);
        for (RectF band : bands) {
            final RectF rect = page.getPageRegion(pageBounds, new RectF(band));
            if (rect == null) {
                continue;
            }
            rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
            canvas.drawRect(rect, TTSHighlight.get().paint());
        }
    }

    @Override
    public boolean process(final PageTree nodes) {
        return process(nodes, level);
    }

    @Override
    public boolean process(final PageTree nodes, final PageTreeLevel level) {
        return nodes.process(this, level, false);
    }

    @Override
    public boolean process(final PageTreeNode node) {
        final RectF nodeRect = node.getTargetRect(pageBounds);

        if (!viewState.isNodeVisible(nodeRect)) {
            return false;
        }

        try {
            if (node.holder.drawBitmap(canvas, viewState.paint, viewState.viewBase, nodeRect, nodeRect)) {
                return true;
            }

            if (node.parent != null) {
                final RectF parentRect = node.parent.getTargetRect(pageBounds);
                if (node.parent.holder.drawBitmap(canvas, viewState.paint, viewState.viewBase, parentRect, nodeRect)) {
                    return true;
                }
            }

            return node.page.nodes.paintChildren(this, node, nodeRect);

        } finally {
        }
    }

    public boolean paintChild(final PageTreeNode node, final PageTreeNode child, final RectF nodeRect) {
        final RectF childRect = child.getTargetRect(pageBounds);
        return child.holder.drawBitmap(canvas, viewState.paint, viewState.viewBase, childRect, nodeRect);
    }

    protected void drawPageBackground(final Page page) {
        if (canvas == null) {
            LOG.d("canvas is null");
            return;
        }

        fixedPageBounds.set(pageBounds);
        fixedPageBounds.offset(-viewState.viewBase.x, -viewState.viewBase.y);

        viewState.paint.fillPaint.setColor(MagicHelper.getBgColor());
        canvas.drawRect(fixedPageBounds, viewState.paint.fillPaint);

        final TextPaint textPaint = viewState.paint.textPaint;
        // textPaint.setTextSize(20 * viewState.z);
        textPaint.setTextSize(Dips.spToPx(16));
        textPaint.setColor(MagicHelper.getTextColor());

        final String text = LibreraApp.context.getString(R.string.page) + " " + (page.index.viewIndex + 1);
        canvas.drawText(text, fixedPageBounds.centerX(), fixedPageBounds.centerY(), textPaint);

    }


    private void drawPageLinks(final Page page) {

        if (LengthUtils.isEmpty(page.links)) {
            return;
        }

        paintWrods.setColor(AppState.get().isDayNotInvert ? Color.BLUE : Color.YELLOW);
        paintWrods.setAlpha(60);

        for (final PageLink link : page.links) {
            final RectF rect = page.getLinkSourceRect(pageBounds, link);
            if (rect != null) {
                rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
                // canvas.drawRect(rect, paintWrods);
                canvas.drawLine(rect.left, rect.bottom, rect.right, rect.bottom, paintWrods);
            }
        }
    }

    private void drawSomething(final Page page) {
        final RectF link = new RectF(0.1f, 0.1f, 0.3f, 0.3f);
        final RectF rect = page.getPageRegion(pageBounds, new RectF(link));
        rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
        final Paint p = new Paint();
        p.setColor(Color.MAGENTA);
        p.setAlpha(40);
        canvas.drawRect(rect, p);
    }

    private void drawSelectedText(final Page page) {
        final Paint p = new Paint();
        p.setColor(AppState.get().isDayNotInvert ? Color.BLUE : Color.YELLOW);
        p.setAlpha(60);

        if (page.selectionAnnotion != null) {
            final RectF rect = page.getPageRegion(pageBounds, new RectF(page.selectionAnnotion));
            rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
            canvas.drawRect(rect, p);
        }

        if (page.selectedText.isEmpty()) {
            return;
        }
        for (RectF selected : page.selectedText) {
            final RectF rect = page.getPageRegion(pageBounds, new RectF(selected));
            rect.offset(-viewState.viewBase.x, -viewState.viewBase.y);
            canvas.drawRect(rect, p);
        }

    }

}
