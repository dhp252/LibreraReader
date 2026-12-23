package com.foobnix.sys;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Environment;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.GlideBuilder;
import com.bumptech.glide.Priority;
import com.bumptech.glide.Registry;
import com.bumptech.glide.annotation.GlideModule;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.load.Options;
import com.bumptech.glide.load.data.DataFetcher;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.load.engine.cache.DiskLruCacheFactory;
import com.bumptech.glide.load.engine.cache.InternalCacheDiskCacheFactory;
import com.bumptech.glide.load.engine.executor.GlideExecutor;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.ModelLoader;
import com.bumptech.glide.load.model.ModelLoaderFactory;
import com.bumptech.glide.load.model.MultiModelLoaderFactory;
import com.bumptech.glide.load.resource.bitmap.BitmapEncoder;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;
import com.bumptech.glide.module.AppGlideModule;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.signature.ObjectKey;
import com.foobnix.android.utils.LOG;

import com.foobnix.YggdrasilApp;
import com.foobnix.model.AppState;
import com.foobnix.pdf.info.AppsConfig;

import java.io.File;
import java.io.InputStream;
import java.security.MessageDigest;

import static com.bumptech.glide.load.engine.executor.GlideExecutor.newSourceBuilder;
import static com.foobnix.pdf.info.AppsConfig.CURRENT_BITMAP;
import static com.foobnix.pdf.info.AppsConfig.CURRENT_BITMAP_ARGB;

@GlideModule
public class YggdrasilAppGlideModule extends AppGlideModule {

    /** The last page made, given again when the same page is asked for (skipMemoryCache does not reach it). */
    static volatile Bitmap cache;
    static volatile String path;
    /** Bumped by {@link #forgetLastPage}: a page made before that is not kept. */
    private static volatile int generation;

    /**
     * A page changed (an annotation added or removed): the last page made may show it as it was,
     * so the next load of it is made again.
     */
    public static void forgetLastPage() {
        generation++;
        path = null;
        cache = null;
    }

    final static ModelLoader<String, Bitmap> modelLoader = new ModelLoader<String, Bitmap>() {
        @Nullable
        @Override
        public LoadData<Bitmap> buildLoadData(@NonNull final String s, int width, int height, @NonNull Options options) {

            final ObjectKey sourceKey = new ObjectKey(s);

            return new LoadData<>(sourceKey, new DataFetcher<Bitmap>() {
                volatile boolean isCanced = false;

                @Override
                public void loadData(@NonNull Priority priority, @NonNull DataCallback<? super Bitmap> callback) {
                    try {

                        if (isCanced) {
                            return;
                        }
                        final int made = generation;
                        final Bitmap last = cache;
                        if (last != null && s.equals(path)) {
                            callback.onDataReady(last);
                            return;
                        }
                        LOG.d("YggdrasilAppGlideModule loadData", s);
                        final InputStream stream = ImageExtractor.getInstance(YggdrasilApp.context).getStream(s, null);
                        if (stream instanceof InputStreamBitmap) {
                            Bitmap bitmap = ((InputStreamBitmap) stream).getBitmap();
                            if (bitmap == null) {
                                //Thread.sleep(250);
                                bitmap = ImageExtractor.getInstance(YggdrasilApp.context).proccessOtherPage(s);
                                if (bitmap == null) {
                                    LOG.d("Bitmap-test-1-cancel", bitmap, s);
                                    callback.onDataReady(ImageExtractor.messageFileBitmap("#error null", ""));
                                    stream.close();
                                    return;
                                }
                            }

                            if (isCanced) {
                                LOG.d("Bitmap-test-1-cancel", bitmap, s);
                                bitmap.recycle();
                                stream.close();
                                return;
                            }

                            LOG.d("Bitmap-test-1", bitmap, bitmap.getWidth(), bitmap.getHeight(), bitmap.getConfig());
                            callback.onDataReady(bitmap);

                            // a page made while its annotations changed may already be old
                            if (made == generation) {
                                path = s;
                                cache = bitmap;
                            }
                        } else {
                            callback.onDataReady(BitmapFactory.decodeStream(stream));
                            stream.close();
                        }
                        LOG.d("YggdrasilAppGlideModule onDataReady", stream);

                    } catch (Exception e) {
                        callback.onDataReady(ImageExtractor.messageFileBitmap("#error", ""));

                        LOG.e(e);
                    }

                }

                @Override
                public void cleanup() {
                    isCanced = true;
                    LOG.d("YggdrasilAppGlideModule cleanup", s);


                }

                @Override
                public void cancel() {
                    isCanced = true;
                    LOG.d("YggdrasilAppGlideModule cancel", s);

                }

                @NonNull
                @Override
                public Class<Bitmap> getDataClass() {
                    return Bitmap.class;
                }

                @NonNull
                @Override
                public DataSource getDataSource() {
                    return DataSource.LOCAL;
                }
            });
        }

        /**
         * Everything but pictures off the network: those Glide fetches and decodes itself, at the
         * size they are shown at (see OkHttpUrlLoader).
         */
        @Override
        public boolean handles(@NonNull String s) {
            LOG.d("YggdrasilAppGlideModule handles", s);
            return !s.startsWith("http://") && !s.startsWith("https://");
        }
    };

    public class WhiteBackgroundTransformation extends BitmapTransformation {
        @Override
        protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap toTransform, int outWidth, int outHeight) {
            Bitmap result = pool.get(toTransform.getWidth(), toTransform.getHeight(), CURRENT_BITMAP_ARGB);

            if(result.hasAlpha()) {
                Canvas canvas = new Canvas(result);
                Paint paint = new Paint();
                canvas.drawColor(Color.WHITE);
                canvas.drawBitmap(toTransform, 0f, 0f, paint);
                return result;
            }else{
                return result;
            }
        }

        @Override
        public void updateDiskCacheKey(@NonNull MessageDigest messageDigest) {
            messageDigest.update("white_bg_transform".getBytes());
        }
    }

    @Override
    public void applyOptions(@NonNull Context context, @NonNull GlideBuilder builder) {
        super.applyOptions(context, builder);
        builder.setDefaultRequestOptions(new RequestOptions()
                                                            .transform(new WhiteBackgroundTransformation())
                                                             .format(CURRENT_BITMAP));


//        int diskCacheSizeBytes = 1024 * 1024 * 1500; // 500 MB
//        File f =  new File(Environment.getExternalStoragePublicDirectory(
//                Environment.DIRECTORY_DOWNLOADS),"YggdrasilCache");
//        builder.setDiskCache(new DiskLruCacheFactory(f.getPath(), diskCacheSizeBytes));


        builder.setSourceExecutor(
                newSourceBuilder()

                        .setUncaughtThrowableStrategy(GlideExecutor.UncaughtThrowableStrategy.IGNORE)
                        .setThreadCount(1)
                        //.setThreadTimeoutMillis(2000)
                        .build());


    }

    @Override
    public void registerComponents(Context context, Glide glide, Registry registry) {
        //registry.append(Bitmap.class, new BitmapEncoder(glide.getArrayPool()));
        //registry.prepend(Bitmap.class, new BitmapEncoder(glide.getArrayPool()));
        // Pictures off the network are fetched with the catalogues' own client, in place of
        // Glide's plain HttpURLConnection, and decoded by Glide at the size they are shown at.
        registry.replace(GlideUrl.class, InputStream.class, new OkHttpUrlLoader.Factory());
        registry.prepend(String.class, Bitmap.class, new ModelLoaderFactory<String, Bitmap>() {
            @NonNull
            @Override
            public ModelLoader<String, Bitmap> build(@NonNull MultiModelLoaderFactory multiFactory) {
                return modelLoader;
            }


            @Override
            public void teardown() {

            }
        });

    }


}