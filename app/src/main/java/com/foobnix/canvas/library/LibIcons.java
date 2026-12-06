package com.foobnix.canvas.library;

import android.widget.ImageView;

import com.foobnix.canvas.CanvasLook;
import com.foobnix.pdf.info.R;

/**
 * The library bars' buttons in the canvas look: the same outline icons (24 dp grid, 1.8 stroke, round
 * ends) as the AI and canvas sheets draw, in place of the glyphicons. The Ink theme keeps the glyphicons.
 * A call site passes the glyphicon it has always used; what comes back is the outline twin when the
 * canvas look is on, and the glyphicon itself otherwise or when there is no twin.
 */
public final class LibIcons {

    private LibIcons() {
    }

    /** The drawable to show for this glyphicon on a library bar. */
    public static int of(int glyph) {
        if (!CanvasLook.isOn()) {
            return glyph;
        }
        final int twin = twin(glyph);
        return twin != 0 ? twin : glyph;
    }

    /** {@code image.setImageResource(of(glyph))}. */
    public static void set(ImageView image, int glyph) {
        if (image != null) {
            image.setImageResource(of(glyph));
        }
    }

    /** The outline twin of a glyphicon, 0 when there is none. */
    static int twin(int glyph) {
        if (glyph == R.drawable.glyphicons_600_menu) {
            return R.drawable.lib_ic_menu;
        } else if (glyph == R.drawable.glyphicons_476_sort_attributes) {
            return R.drawable.lib_ic_sort_asc;
        } else if (glyph == R.drawable.glyphicons_477_sort_attributes_alt) {
            return R.drawable.lib_ic_sort_desc;
        } else if (glyph == R.drawable.my_glyphicons_114_paragraph_justify) {
            return R.drawable.lib_ic_list;
        } else if (glyph == R.drawable.my_glyphicons_114_justify_compact) {
            return R.drawable.lib_ic_compact;
        } else if (glyph == R.drawable.glyphicons_157_thumbnails) {
            return R.drawable.lib_ic_grid;
        } else if (glyph == R.drawable.glyphicons_599_menu_close) {
            return R.drawable.lib_ic_close;
        } else if (glyph == R.drawable.glyphicons_28_search) {
            return R.drawable.lib_ic_search;
        } else if (glyph == R.drawable.glyphicons_223_chevron_left) {
            return R.drawable.lib_ic_chevron_left;
        } else if (glyph == R.drawable.glyphicons_222_chevron_up) {
            return R.drawable.lib_ic_chevron_up;
        } else if (glyph == R.drawable.glyphicons_221_chevron_down) {
            return R.drawable.lib_ic_chevron_down;
        } else if (glyph == R.drawable.glyphicons_302_square_download) {
            return R.drawable.lib_ic_download;
        } else if (glyph == R.drawable.glyphicons_301_square_upload) {
            return R.drawable.lib_ic_upload;
        } else if (glyph == R.drawable.glyphicons_9_heart_empty) {
            return R.drawable.lib_ic_heart;
        } else if (glyph == R.drawable.glyphicons_371_plus) {
            return R.drawable.lib_ic_plus;
        } else if (glyph == R.drawable.glyphicons_basic_613_paste) {
            return R.drawable.lib_ic_paste;
        } else if (glyph == R.drawable.glyphicons_336_folder) {
            return R.drawable.lib_ic_folder;
        } else if (glyph == R.drawable.glyphicons_17_bin) {
            return R.drawable.lib_ic_bin;
        }
        return 0;
    }
}
