package com.foobnix.sys;

import static com.foobnix.pdf.info.io.SearchCore.SUPPORTED_EXT_FILES_ONLY;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Bitmap.CompressFormat;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.pdf.PdfRenderer;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.util.Base64;
import android.util.Pair;

import androidx.annotation.RequiresApi;

import com.BaseExtractor;
import com.foobnix.YggdrasilApp;
import com.foobnix.android.utils.Dips;
import com.foobnix.android.utils.LOG;
import com.foobnix.android.utils.Safe;
import com.foobnix.crop.CropPlans;
import com.foobnix.dao2.FileMeta;
import com.foobnix.ext.CacheZipUtils.CacheDir;
import com.foobnix.ext.CalirbeExtractor;
import com.foobnix.ext.CbzCbrExtractor;
import com.foobnix.ext.EbookMeta;
import com.foobnix.ext.EpubExtractor;
import com.foobnix.ext.Fb2Extractor;
import com.foobnix.ext.MobiExtract;
import com.foobnix.ext.OdtExtractor;
import com.foobnix.ext.RtfExtract;
import com.foobnix.model.AppSP;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.AppsConfig;
import com.foobnix.pdf.info.Clouds;
import com.foobnix.pdf.info.ExtUtils;
import com.foobnix.pdf.info.IMG;
import com.foobnix.pdf.info.PageUrl;
import com.foobnix.pdf.info.R;
import com.foobnix.pdf.info.TintUtil;
import com.foobnix.pdf.info.model.BookCSS;
import com.foobnix.pdf.info.wrapper.MagicHelper;
import com.foobnix.pdf.info.wrapper.ReadingSurface;
import com.foobnix.pdf.search.activity.PageImageState;
import com.foobnix.ui2.AppDB;
import com.foobnix.ui2.FileMetaCore;
import com.foobnix.ui2.fragment.BrowseFragment2;
import com.foobnix.webdav.WebDavCovers;
import com.google.common.collect.Lists;

import org.ebookdroid.BookType;
import org.ebookdroid.common.bitmaps.BitmapRef;
import org.ebookdroid.common.bitmaps.RawBitmap;
import org.ebookdroid.core.codec.CodecContext;
import org.ebookdroid.core.codec.CodecDocument;
import org.ebookdroid.core.codec.CodecPage;
import org.ebookdroid.core.codec.CodecPageInfo;
import org.ebookdroid.core.crop.PageCropper;
import org.ebookdroid.droids.FolderContext;
import org.ebookdroid.droids.MdContext;
import org.ebookdroid.droids.mupdf.codec.PdfContext;
import org.ebookdroid.droids.mupdf.codec.TextWord;
import org.ebookdroid.droids.mupdf.codec.exceptions.MuPdfPasswordException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import mobi.yggdrasil.smartreflow.AndroidPlatformImage;
import mobi.yggdrasil.smartreflow.SmartReflow1;

public class ImageExtractor {

    public static final int COVER_PAGE_WITH_EFFECT = -3;
    public static final int COVER_PAGE_NO_EFFECT = -2;
    public static final int COVER_PAGE = -1;
    /** Held while a cover is made, on screen or to be shared: one book opened at a time. */
    private static final Object COVER_LOCK = new Object();
    /** Crash marks of older versions; still honored and cleared, no longer written. */
    public static SharedPreferences sp;
    private static RenderCrashGuard crashGuard;
    public static volatile CodecDocument codeCache;
    public static volatile CodecContext codecContex;
    public static String pathCache;
    static int pageCount = 0;
    static int whCache;
    private static ImageExtractor instance;
    private final Context c;

    private ImageExtractor(final Context c) {
        this.c = c;
    }

    public static synchronized ImageExtractor getInstance(final Context c) {
        if (instance == null) {
            instance = new ImageExtractor(c);
            crashGuard = new RenderCrashGuard(new File(c.getNoBackupFilesDir(), "render-crash"));
        }
        sp = c.getSharedPreferences("Errors", Context.MODE_PRIVATE);
        return instance;
    }

    public static void clearErrors() {
        if (sp != null) {
            sp.edit().clear().commit();
        }
        if (crashGuard != null) {
            crashGuard.clear();
        }
    }

    public static Bitmap cropBitmap(Bitmap bitmap, Bitmap sample) {
        return cropBitmap(bitmap, sample, null);
    }

    private static Bitmap rotate(Bitmap bitmap, int degrees) {
        if (degrees <= 0) {
            return bitmap;
        }
        final Matrix matrix = new Matrix();
        matrix.postRotate(degrees);
        final Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
        bitmap.recycle();
        return rotated;
    }

    /**
     * @param appliedCrop optional out-parameter; receives the normalized (0..1) rectangle of the
     *                    source bitmap that was actually kept. Text and link coordinates are
     *                    reported by the codec in full-page space, so they have to be mapped
     *                    through this rectangle to line up with the cropped bitmap.
     */
    public static Bitmap cropBitmap(Bitmap bitmap, Bitmap sample, RectF appliedCrop) {
        final int srcW = bitmap.getWidth();
        final int srcH = bitmap.getHeight();

        final Rect rootRect = new Rect(0, 0, sample.getWidth(), sample.getHeight());
        RectF rectCrop = PageCropper.getCropBounds(sample, rootRect, new RectF(0, 0, 1f, 1f));
        int x = (int) (srcW * rectCrop.left);
        int y = (int) (srcH * rectCrop.top);
        int w = (int) (srcW * rectCrop.width());
        int h = (int) (srcH * rectCrop.height());
        Bitmap bitmap1 = Bitmap.createBitmap(bitmap, x, y, w, h);
        bitmap.recycle();

        if (appliedCrop != null) {
            // Report the pixel-quantized rectangle that was really taken, not the raw
            // detector output, so the mapping matches the bitmap exactly.
            appliedCrop.set((float) x / srcW, (float) y / srcH, (float) (x + w) / srcW, (float) (y + h) / srcH);
        }

        return bitmap1;
    }

    public static ByteArrayInputStream bitmapToStream(Bitmap bitmap) {
        try {
            ByteArrayOutputStream os = new ByteArrayOutputStream();

            CompressFormat format = CompressFormat.JPEG;
            bitmap.compress(format, 80, os);

            byte[] byteArray = os.toByteArray();
            final ByteArrayInputStream byteArrayInputStream = new ByteArrayInputStream(byteArray);
            bitmap.recycle();
            bitmap = null;

            os.close();
            os = null;
            byteArray = null;

            return byteArrayInputStream;
        } catch (Exception e) {
            return null;
        }
    }

    public static synchronized void clearCodeDocument() {
        if (codeCache != null) {
            codeCache.recycle();
            codeCache = null;
            pathCache = null;
            LOG.d("getNewCodecContext codeCache recycle");
        }
        if (codecContex != null) {
            codecContex.recycle();
            codecContex = null;
            LOG.d("getNewCodecContext codecContex recycle");
        }

    }

    public static void init(CodecDocument codec, String path) {
        clearCodeDocument();
        codeCache = codec;
        pathCache = path;
    }

    public static synchronized CodecDocument singleCodecContext(final String path, String
            passw) {
        try {
            CodecContext codecContex = BookType.getCodecContextByPath(path);


            LOG.d("CodecContext", codecContex);

            if (codecContex == null) {
                return null;
            }
            LOG.d("CodecContext", "path12",path,passw);
            CodecDocument codecDocument = codecContex.openDocument(path, passw);
            LOG.d("CodecContext", "codecDocument",codecDocument);
            return  codecDocument;
        } catch (RuntimeException e) {
            LOG.e(e);
            return null;
        }
    }

    public static synchronized CodecDocument getNewCodecContext(final String path, String
            passw, int w, int h) {

        if (path.equals(pathCache) /* && whCache == h + w */ && codeCache != null && !codeCache.isRecycled()) {
            LOG.d("getNewCodecContext cache", path, w, h);
            return codeCache;
        }
        LOG.d("getNewCodecContext new", path, w, h);

        clearCodeDocument();

        pageCount = 0;
        pathCache = null;
        codeCache = null;
        whCache = -1;

        if (w <= 0 || h <= 0) {
            w = Dips.screenWidth();
            h = Dips.screenHeight();
        }
        LOG.d("getNewCodecContext after", w, h);

        codecContex = BookType.getCodecContextByPath(path);

        LOG.d(" getNewCodecContext CodecContext", codecContex);

        if (codecContex == null) {
            return null;
        }

        codeCache = codecContex.openDocument(path, passw);
        if (codeCache == null) {
            LOG.d("getNewCodecContext [Open doc is null 1", path);
            return null;
        }

        LOG.d("getNewCodecContext CodecContext-fontSizeSp", w, h, BookCSS.get().fontSizeSp);
        pageCount = codeCache.getPageCount(w, h, BookCSS.get().fontSizeSp);
        pathCache = path;
        whCache = h + w;
        return codeCache;

    }

    public static Bitmap messageFileBitmap(String msg, String name) {
        return BaseExtractor.getBookCoverWithTitle(msg, name, true);
    }

    @RequiresApi(api = Build.VERSION_CODES.LOLLIPOP)
    public Bitmap coverPDFNative(PageUrl pageUrl) {
        try {
            LOG.d("Cover-PDF-navite");
            try (PdfRenderer renderer = new PdfRenderer(ParcelFileDescriptor.open(new File(pageUrl.getPath()), ParcelFileDescriptor.MODE_READ_ONLY))) {
                try(PdfRenderer.Page page = renderer.openPage(0)) {

                    final float k = (float) page.getHeight() / page.getWidth();
                    int width = pageUrl.getWidth();
                    int height = (int) (width * k);

                    Bitmap bitmap = Bitmap.createBitmap(width, height, AppsConfig.CURRENT_BITMAP_ARGB);
                    // the renderer draws only what is on the page: the paper is left transparent
                    bitmap.eraseColor(Color.WHITE);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);

                    return bitmap;
                }
            }
        } catch (Exception e) {
            LOG.e(e);
            return null;
        }

    }


    public Bitmap proccessCoverPage(PageUrl pageUrl) {
        String path = pageUrl.getPath();

        if (pageUrl.getHeight() == 0) {
            pageUrl.setHeight((int) (pageUrl.getWidth() * 1.5));
        }

        if (AppState.get().isFolderPreview) {
            File root = new File(path);
            if (root.isDirectory()) {
                File[] listFiles = root.listFiles(SUPPORTED_EXT_FILES_ONLY);
                if (listFiles == null || listFiles.length == 0) {
                    return folderBitmap();
                }
                List<FileMeta> list = new ArrayList<>();
                for (File file : listFiles) {
                    list.add(new FileMeta(file.getPath()));
                }
                BrowseFragment2.sortItems(list);
                path = list.get(0).getPath();

                FileMeta fileMeta = AppDB.get().getOrCreate(root.getPath());
                fileMeta.setFilesCount(list.size());

                if(AppState.get().isHideReadBook) {
                    fileMeta.setReadCount(ExtUtils.countReadBooks(listFiles));
                }

                AppDB.get().save(fileMeta);


                //LOG.d("Directory-Count", root.getName(), list.size(), ExtUtils.countReadBooks(listFiles));

            }
        }

        FileMeta fileMeta = AppDB.get().getOrCreate(path);

        LOG.d("FileMeta-State", fileMeta.getState());

        LOG.d("proccessCoverPage fileMeta", fileMeta, pageUrl);

        // the book's thumbnail (root/thumbnails), when the library already knows the book: the
        // book itself is not opened
        final File bookFile = new File(path);
        final File thumb = Thumbnails.forLocalBook(path);
        if (thumb != null && Integer.valueOf(FileMetaCore.STATE_FULL).equals(fileMeta.getState())) {
            final Bitmap stored = Thumbnails.read(thumb, bookFile, pageUrl.getWidth());
            if (stored != null) {
                LOG.d("proccessCoverPage thumbnail", thumb);
                return stored;
            }
        }

        EbookMeta ebookMeta = FileMetaCore.get().getEbookMeta(path, CacheDir.ZipApp, CalirbeExtractor.isCalibre(fileMeta.getPath()) || fileMeta.getState() != FileMetaCore.STATE_FULL);
        String unZipPath = ebookMeta.getUnzipPath();

        if (fileMeta.getState() != FileMetaCore.STATE_FULL) {

            FileMetaCore.get().upadteBasicMeta(fileMeta, new File(unZipPath));
            FileMetaCore.get().udpateFullMeta(fileMeta, ebookMeta);

            AppDB.get().save(fileMeta);
        }

        pageUrl.setPath(unZipPath);
        LOG.d("proccessCoverPage unZipPath", unZipPath);

        Bitmap cover = null;

        if (ebookMeta.coverImage != null) {
            cover = BaseExtractor.arrayToBitmap(ebookMeta.coverImage, pageUrl.getWidth());
            LOG.d("Calibre-image", pageUrl);
        } else if (BookType.EPUB.is(unZipPath)) {
            LOG.d("getBookCover-Epub","EPUB",pageUrl.getWidth(),pageUrl.getPath());
            cover = BaseExtractor.arrayToBitmap(EpubExtractor.get().getBookCover(unZipPath), pageUrl.getWidth());
        } else if (ExtUtils.isLibreFile(unZipPath) || BookType.ODT.is(unZipPath) || (unZipPath != null && unZipPath.endsWith(".docx"))) {
            cover = BaseExtractor.arrayToBitmap(OdtExtractor.get().getBookCover(unZipPath), pageUrl.getWidth());
        } else if (BookType.FB2.is(unZipPath)) {
            cover = BaseExtractor.arrayToBitmap(Fb2Extractor.get().getBookCover(unZipPath), pageUrl.getWidth());
        } else if (BookType.MOBI.is(unZipPath)) {
            cover = BaseExtractor.arrayToBitmap(MobiExtract.getBookCover(unZipPath), pageUrl.getWidth());
        } else if (BookType.RTF.is(unZipPath)) {
            cover = BaseExtractor.arrayToBitmap(RtfExtract.getImageCover(unZipPath), pageUrl.getWidth());
        } else if (BookType.PDF.is(unZipPath)) {
            if (Build.VERSION.SDK_INT >= 29 && Arrays.asList(COVER_PAGE, COVER_PAGE_NO_EFFECT, COVER_PAGE_WITH_EFFECT)
                                                     .contains(pageUrl.getPage())) {
                LOG.d("Native-PDF-cover", pageUrl);
                cover = coverPDFNative(pageUrl);
                if (cover == null) {
                    LOG.d("Native-PDF-cover", "error", pageUrl);
                    cover = proccessOtherPage(pageUrl);
                }
            } else {
                cover = proccessOtherPage(pageUrl);
            }
        } else if (BookType.DJVU.is(unZipPath) || BookType.TIFF.is(unZipPath)) {
            cover = proccessOtherPage(pageUrl);
            LOG.d("BookType.DJVU", cover, pageUrl);
        } else if (BookType.CBZ.is(unZipPath) || BookType.CBR.is(unZipPath)) {
            cover = BaseExtractor.arrayToBitmap(CbzCbrExtractor.getBookCover(unZipPath), pageUrl.getWidth());
        } else if (BookType.FOLDER.is(unZipPath)) {
            cover = BaseExtractor.arrayToBitmap(FolderContext.getBookCover(unZipPath), pageUrl.getWidth());
        } else if (ExtUtils.isFileArchive(unZipPath)) {
            String ext = ExtUtils.getFileExtension(unZipPath);
            cover = BaseExtractor.arrayToBitmap(CbzCbrExtractor.getBookCover(unZipPath), pageUrl.getWidth());
            if (cover == null) {
                cover = BaseExtractor.getBookCoverWithTitle("...", "  [" + ext.toUpperCase(Locale.US) + "]", true);
            }
            pageUrl.tempWithWatermakr = true;
        } else if (ExtUtils.isFontFile(unZipPath)) {
            cover = BaseExtractor.getBookCoverWithTitle("font", "", true);
            pageUrl.tempWithWatermakr = true;
        } else if (unZipPath.endsWith(MdContext.SUMMARY_MD)) {
            cover = BitmapFactory.decodeResource(YggdrasilApp.context.getResources(), R.drawable.gitbook);
            LOG.d("SUMMARY_MD", unZipPath);
        }

        if (cover == null) {
            cover = BaseExtractor.getBookCoverWithTitle(fileMeta.getAuthor(), fileMeta.getTitle(), true);
            pageUrl.tempWithWatermakr = true;
        } else if (thumb != null && !pageUrl.tempWithWatermakr) {
            // a real cover (not one drawn from the title): kept for next time, in place of the
            // app's own cache
            Thumbnails.keep(thumb, bookFile, cover);
        }

        LOG.d("udpateFullMeta ImageExtractor", fileMeta.getAuthor());

        return cover;
    }

    private static Bitmap folderBitmap() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            Drawable drawable = YggdrasilApp.context.getDrawable(R.drawable.glyphicons_145_folder_open);
            drawable.setTint(TintUtil.getColorInDayNighth());
            Bitmap bitmap = Bitmap.createBitmap(drawable.getIntrinsicWidth(),
                    drawable.getIntrinsicHeight(), AppsConfig.CURRENT_BITMAP_ARGB);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            drawable.draw(canvas);
            return bitmap;
        } else {
            return BitmapFactory.decodeResource(YggdrasilApp.context.getResources(), R.drawable.gitbook);
        }
    }

    /**
     * The cover of a local book as it is, without the cover effect, to share with other devices
     * (WebDAV). Taken under the same lock as the covers on screen: the codecs are not opened from
     * two threads at once. Null when the book cannot be opened.
     */
    /**
     * The metadata of a book file (title, author, series, pages...) as the library reads it, to
     * share with other devices (WebDAV); not stored in the library. Under the cover lock, like
     * {@link #coverForSharing}. Null when the book cannot be read.
     */
    public FileMeta metaForSharing(String path) {
        synchronized (COVER_LOCK) {
            try {
                final FileMeta meta = new FileMeta(path);
                final com.foobnix.ext.EbookMeta ebook = FileMetaCore.get().getEbookMeta(path, CacheDir.ZipApp, true);
                FileMetaCore.get().upadteBasicMeta(meta, new java.io.File(path));
                FileMetaCore.get().udpateFullMeta(meta, ebook);
                return meta;
            } catch (Exception e) {
                LOG.e(e);
                return null;
            }
        }
    }

    public Bitmap coverForSharing(String path, int width) {
        synchronized (COVER_LOCK) {
            PageUrl pageUrl = new PageUrl(path, COVER_PAGE_NO_EFFECT, width, 0, false, false, 0, false);
            pageUrl.setHeight((int) (width * 1.5));
            try {
                MagicHelper.isNeedBC = false;
                return proccessCoverPage(pageUrl);
            } finally {
                MagicHelper.isNeedBC = true;
            }
        }
    }

    public Bitmap generalCoverWithEffect(PageUrl pageUrl, Bitmap cover) {
        LOG.d("generalCoverWithEffect", pageUrl.getWidth(), cover.getWidth(), " --- ", pageUrl.getHeight(), cover.getHeight());
        Bitmap res;
        if (AppState.get().isBookCoverEffect || pageUrl.getPage() == COVER_PAGE_WITH_EFFECT) {
            res = MagicHelper.scaleCenterCrop(cover, pageUrl.getHeight(), pageUrl.getWidth(), !pageUrl.tempWithWatermakr);
        } else {
            res = cover;
        }
        return res;
    }

    public Bitmap proccessOtherPage(String pageUrl) {
        try {
            return proccessOtherPage(PageUrl.fromString(pageUrl));
        } catch (Exception e) {
            return BaseExtractor.getBookCoverWithTitle("error", "", true);
        }

    }

    public Bitmap proccessOtherPage(PageUrl pageUrl) {
        int page = pageUrl.getPage();
        String path = pageUrl.getPath();

        boolean isNeedDisableMagicInPDFDjvu = false;
        LOG.d("Page-Number OTHER", pageUrl.getPage());
        if (pageUrl.getPage() == COVER_PAGE || pageUrl.getPage() == COVER_PAGE_NO_EFFECT || pageUrl.getPage() == COVER_PAGE_WITH_EFFECT) {
            isNeedDisableMagicInPDFDjvu = true;
        }
        if (page < 0) {
            page = 0;
        }
        if (pageUrl.isCrop()) {
            // isNeedDisableMagicInPDFDjvu = true;
        }

        CodecDocument codeCache = null;
        if (isNeedDisableMagicInPDFDjvu) {
            codeCache = singleCodecContext(path, "");
        } else {
            codeCache = getNewCodecContext(path, "", pageUrl.getWidth(), pageUrl.getHeight());
        }

        if (codeCache == null) {
            LOG.d("TEST", "codecDocument == null" + path);
            return null;
        }

        final CodecPageInfo pageInfo = codeCache.getPageInfo(page);
        if (pageInfo == null) {
            LOG.d("TEST", "pageInfo is null" + path);
            return null;
        }

        Bitmap bitmap = null;

        RectF rectF = new RectF(0, 0, 1f, 1f);
        final float k = (float) pageInfo.height / pageInfo.width;
        final float kScreen = (float) pageUrl.getHeight() / pageUrl.getWidth();
        //final float kScreen = Dips.screenHeight()/Dips.screenWidth();

        int width = pageUrl.getWidth();
        int height = (int) (width * k);

        LOG.d("Bitmap", width, height);
        LOG.d("Bitmap pageInfo.height", pageInfo.width, pageInfo.height);

        BitmapRef bitmapRef = null;
        CodecPage pageCodec = codeCache.getPage(page);

        rectF = new RectF(0, 0, 1f, 1f);

        if (pageUrl.isCrop()) {
            // The part of the page (or of its half, for split pages) to keep is found first, on
            // a plain render of it (CropPlans: the book's margins, the same on every page), and
            // only that part is rendered, at the pixel size the whole page or half would have
            // had: sharp, rather than a cut of the full render stretched to the screen.
            final RectF half = pageUrl.getNumber() == 1 ? new RectF(0, 0, 0.5f, 1)
                    : pageUrl.getNumber() == 2 ? new RectF(0.5f, 0, 1, 1) : rectF;
            final RectF kept = CropPlans.get().box(codeCache, path, page, half, pageCodec);
            final float fit = Math.min(half.width() / kept.width(), half.height() / kept.height());
            final int keptWidth = Math.max(1, Math.round(width * kept.width() * fit));
            final int keptHeight = Math.max(1, Math.round(height * kept.height() * fit));
            bitmapRef = pageCodec.renderBitmap(keptWidth, keptHeight, kept, false);
            bitmap = rotate(bitmapRef.getBitmap(), pageUrl.getRotate());

            // Only a plain, unrotated single-page render has a crop rectangle that can be
            // mapped back onto full-page text coordinates; for split and rotated pages none is
            // published and text selection stays disabled for those. Restricted to isDoText()
            // renders (the reading page) so a thumbnail or cover render cannot replace the
            // rectangle belonging to the page text stored below.
            if (pageUrl.isDoText() && pageUrl.getNumber() == 0 && pageUrl.getRotate() == 0) {
                PageImageState.get().putPageCrop(pageUrl.getPage(), kept);
            }
        } else {
            bitmapRef = pageCodec.renderBitmap(width, height, rectF, false);
            bitmap = rotate(bitmapRef.getBitmap(), pageUrl.getRotate());

            if (pageUrl.getNumber() == 1) {
                final Bitmap bitmap1 = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth() / 2, bitmap.getHeight());
                bitmap.recycle();
                bitmap = bitmap1;
            } else if (pageUrl.getNumber() == 2) {
                final Bitmap bitmap1 = Bitmap.createBitmap(bitmap, bitmap.getWidth() / 2, 0, bitmap.getWidth() / 2, bitmap.getHeight());
                bitmap.recycle();
                bitmap = bitmap1;
            }

            if (pageUrl.isDoText()) {
                // Drop any rectangle left over from an earlier cropped render of this page.
                PageImageState.get().putPageCrop(pageUrl.getPage(), null);
            }
        }

        if (AppSP.get().isSmartReflow) {
            try {
                final AndroidPlatformImage input = new AndroidPlatformImage(bitmap);

                SmartReflow1 sm = new SmartReflow1();
                sm.process(input);

                final int rWidth = (int) (bitmap.getWidth() * 0.6);
                final int rHeight = (int) (rWidth * kScreen);
                LOG.d("SmartReflow", rWidth, rHeight, k, kScreen);
                final AndroidPlatformImage output = new AndroidPlatformImage(rWidth, rHeight);
                sm.reflow(output);
                bitmap.recycle();
                bitmap = output.getImage();
            } catch (Exception e) {
                LOG.e(e);
            }
        }

        if (pageUrl.isInvert()) {
            final RawBitmap bmp = new RawBitmap(bitmap, new Rect(0, 0, bitmap.getWidth(), bitmap.getHeight()));
            bmp.invert();
            bitmap.recycle();
            bitmap = bmp.toBitmap().getBitmap();

        }

        LOG.d("pageUrl", pageUrl.isDoText(), pageCodec.isRecycled(), codeCache.isRecycled());
        if (pageUrl.isDoText() && !pageCodec.isRecycled() && !codeCache.isRecycled()) {

            //if (HorizontalViewActivity.class.getSimpleName().equals(AppSP.get().lastClosedActivity)) {
            TextWord[][] text = pageCodec.getText();
            PageImageState.get().pagesText.put(pageUrl.getPage(), text);
            PageImageState.get().pagesLinks.put(pageUrl.getPage(), pageCodec.getPageLinks());
            if (BookType.PDF.is(path)) {
                PageImageState.get().pagesAnnotation.put(pageUrl.getPage(), pageCodec.getAnnotations());
            }
            LOG.d("pageUrl Load-page-text", text != null ? text.length : 0);
            //}
        }

        if (!pageCodec.isRecycled()) {
            pageCodec.recycle();
        }
        if (isNeedDisableMagicInPDFDjvu) {
            codeCache.recycle();
        }

        // A reading page with the paper on gets its texture from the page view, in one piece
        // with the room round the page (ReadingSurface); thumbnails keep theirs baked in.
        if (!isNeedDisableMagicInPDFDjvu && MagicHelper.isNeedBookBackgroundImage()
                && !(pageUrl.isDoText() && ReadingSurface.isOn())) {
            bitmap = MagicHelper.updateWithBackground(bitmap);
        }

        return bitmap;
    }

    @Deprecated
    public Pair<Bitmap, RectF> getCroppedPage(CodecDocument codecDocumentLocal, int page, Bitmap
            bitmap) {
        RectF rectF = new RectF(0, 0, 1f, 1f);
        final Rect rootRect = new Rect(0, 0, bitmap.getWidth(), bitmap.getHeight());

        rectF = PageCropper.getCropBounds(bitmap, rootRect, rectF);

        float nWidth = bitmap.getWidth() - bitmap.getWidth() * (rectF.left + (1 - rectF.right));
        float nHeiht = bitmap.getHeight() - bitmap.getHeight() * (rectF.top + (1 - rectF.bottom));

        bitmap.recycle();
        codecDocumentLocal.getPage(page).recycle();
        Bitmap result = codecDocumentLocal.getPage(page).renderBitmap((int) nWidth, (int) nHeiht, rectF, false).getBitmap();
        return new Pair<Bitmap, RectF>(result, rectF);

    }

    public InputStream getStream(String imageUri, final Object extra) throws
            IOException {
        if (imageUri == null) {
            imageUri = "";
        }
        final String hash = "" + imageUri.hashCode();
        try {
            final InputStream streamInner;
            if (sp.contains(hash) || crashGuard.isMarked(hash)) {
                LOG.d("Error-crash", imageUri, hash);
                return messageFile("#crash", "");
            }
            try {
                if (!crashGuard.mark(hash)) {
                    LOG.d("Error-crash", "mark not written", hash);
                }
                synchronized (COVER_LOCK) {
                    streamInner = getStreamInner(imageUri, hash);
                }
            } finally {
                crashGuard.unmark(hash);
            }
            return streamInner;
        } finally {

        }
    }

    public InputStream getStreamInner(final String imageUri, String hash) throws IOException {
        LOG.d("TEST", "url: " + imageUri);

        if (imageUri.startsWith(Safe.TXT_SAFE_RUN)) {
            LOG.d("MUPDF!", Safe.TXT_SAFE_RUN, "begin", imageUri);
            //return YggdrasilApp.context.getResources().getAssets().open("opds/web.png");
            return messageFile("safe run", "stub");

        }
        // Pictures off the network never come here: Glide fetches and decodes those itself, at
        // the size they are shown at (see OkHttpUrlLoader).
        if (imageUri.startsWith("data:")) {
            String uri = imageUri;
            // uri = uri.replace("data:image/png;base64,", "");
            // uri = uri.replace("data:image/jpeg;base64,", "");
            // uri = uri.replace("data:image/jpg;base64,", "");
            // uri = uri.replace("data:image/gif;base64,", "");
            uri = uri.substring(uri.indexOf(",") + 1);
            LOG.d("Load image data ", uri);
            return new ByteArrayInputStream(Base64.decode(uri, Base64.DEFAULT));
        }
        if (imageUri.startsWith("assets:")) {
            return YggdrasilApp.context.getResources().getAssets().open(imageUri.replace("assets://", ""));
        }

        final PageUrl pageUrl = PageUrl.fromString(imageUri);
        String path = pageUrl.getPath();

        // a book or folder on the WebDAV server, as the WebDAV tab lists it
        if (WebDavCovers.isItem(path)) {
            if (WebDavCovers.isFolderItem(path)) {
                return bitmapToStreamRAW(folderBitmap());
            }
            Bitmap cover = WebDavCovers.load(c, path, pageUrl.getWidth());
            if (cover == null) {
                return messageFile("", WebDavCovers.nameOf(path));
            }
            if (pageUrl.getHeight() == 0) {
                pageUrl.setHeight((int) (pageUrl.getWidth() * 1.5));
            }
            return bitmapToStreamRAW(generalCoverWithEffect(pageUrl, cover));
        }

        try {

            if (ExtUtils.isExteralSD(path)) {
                if (ExtUtils.isImagePath(path)) {
                    return c.getContentResolver().openInputStream(Uri.parse(path));
                }
                String display = ExtUtils.getFileName(Uri.decode(path));
                return messageFile("", display);
            }

            if (path.startsWith(Clouds.PREFIX_CLOUD)) {
                if (!Clouds.isCacheFileExist(path)) {
                    String display = ExtUtils.getFileName(path);
                    return messageFile("", display);
                }
            }

            // File file = new File(path);

            if (ExtUtils.isImagePath(path)) {
                FileMeta fileMeta = AppDB.get().getOrCreate(path);

                File f = Clouds.getCacheFile(path);
                if (f != null) {
                    path = f.getPath();
                }

                FileMetaCore.get().upadteBasicMeta(fileMeta, new File(path));
                AppDB.get().update(fileMeta);

                return BaseExtractor.decodeImage(path, IMG.getImageSize());
            }

//            if (path.endsWith("json")) {
//                FileMeta fileMeta = AppDB.get().getOrCreate(path);
//                FileMetaCore.get().upadteBasicMeta(fileMeta, new File(path));
//                AppDB.get().update(fileMeta);
//                return messageFile("#json", "");
//            }

            // if (!file.isFile()) {
            // return messageFile("#no file", "");
            // }

            int page = pageUrl.getPage();

            if (pageUrl.getHeight() == 0) {
                pageUrl.setHeight((int) (pageUrl.getWidth() * 1.5));
            }

            if (page == COVER_PAGE || page == COVER_PAGE_WITH_EFFECT) {
                try {
                    MagicHelper.isNeedBC = false;
                    Bitmap proccessCoverPage = proccessCoverPage(pageUrl);
                    return bitmapToStreamRAW(generalCoverWithEffect(pageUrl, proccessCoverPage));
                } finally {
                    MagicHelper.isNeedBC = true;
                }
            } else if (page == COVER_PAGE_NO_EFFECT) {
                //ByteArrayInputStream bitmapToStream = bitmapToStream(proccessCoverPage(pageUrl));
                return bitmapToStreamRAW(proccessCoverPage(pageUrl));
            } else {
                if (pageUrl.isDouble()) {
                    LOG.d("isDouble", pageUrl.getHeight(), pageUrl.getWidth());
                    if (AppSP.get().isDoubleCoverAlone) {
                        pageUrl.setPage(pageUrl.getPage() - 1);
                    }

                    Bitmap bitmap1 = proccessOtherPage(pageUrl);
                    pageUrl.setPage(pageUrl.getPage() + 1);

                    Bitmap bitmap2 = null;
                    if (pageUrl.getPage() < pageCount) {
                        bitmap2 = proccessOtherPage(pageUrl);
                    } else {
                        bitmap2 = Bitmap.createBitmap(bitmap1);
                        Canvas canvas = new Canvas(bitmap2);
                        canvas.drawColor(Color.WHITE);
                    }

                    int maxH = Math.max(bitmap1.getHeight(), bitmap2.getHeight());
                    Bitmap bitmap = Bitmap.createBitmap(bitmap1.getWidth() + bitmap2.getWidth(), maxH, AppsConfig.CURRENT_BITMAP_ARGB);
                    Canvas canvas = new Canvas(bitmap);
                    canvas.drawColor(MagicHelper.getBgColor());

                    if (AppState.get().isRTLByDefault) {
                        canvas.drawBitmap(bitmap2, 0, (maxH - bitmap2.getHeight()) / 2, null);
                        canvas.drawBitmap(bitmap1, bitmap2.getWidth(), (maxH - bitmap1.getHeight()) / 2, null);
                    } else {
                        canvas.drawBitmap(bitmap1, 0, (maxH - bitmap1.getHeight()) / 2, null);
                        canvas.drawBitmap(bitmap2, bitmap1.getWidth(), (maxH - bitmap2.getHeight()) / 2, null);
                    }

                    bitmap1.recycle();
                    bitmap2.recycle();
                    return bitmapToStreamRAW(bitmap);

                }

                return bitmapToStreamRAW(proccessOtherPage(pageUrl));
            }

        } catch (MuPdfPasswordException e) {
            return messageFile("#password", ExtUtils.getFileName(path));
        } catch (final Exception e) {
            LOG.w(e);
            return messageFile("#error", "");
        } catch (OutOfMemoryError e2) {
            IMG.clearMemoryCache();
            return messageFile("#error", "");
        } finally {

        }
    }

    private InputStream bitmapToStreamRAW(Bitmap bitmap) {
        try {
            LOG.d("Rerurn bitmapToStreamRAW");
            return new InputStreamBitmap(bitmap);
            // return bitmapToStream(bitmap);
        } catch (Exception e) {
            return null;
        }
    }

    private InputStream messageFile(String msg, String name) {
        return bitmapToStream(BaseExtractor.getBookCoverWithTitle(msg, name, true));
    }

}
