package com.foobnix.eye;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Range;
import android.util.Size;
import android.util.SizeF;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.OptIn;
import androidx.camera.camera2.interop.Camera2CameraInfo;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.LifecycleRegistry;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.Observer;

import com.foobnix.android.utils.LOG;
import com.google.common.util.concurrent.ListenableFuture;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The front camera feeding the face engine: CameraX image analysis at about 640×480 RGBA,
 * frames dropped down to the wanted rate, each turned upright and analysed on one camera
 * thread. Results come back on the main thread. Its own lifecycle owner: the camera runs exactly
 * between {@link #start} and {@link #stop}, whatever the activity does.
 */
final class EyeCamera {

    interface Listener {
        /** @param preview a small upright copy of the frame while asked for, else null */
        void onFrame(FaceFrame frame, Bitmap preview);

        /** The camera is busy or failed ({@code fatal}: the face engine cannot run on this device). */
        void onCameraError(String why, boolean fatal);
    }

    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "EyeCamera"));
    private final Owner owner = new Owner();

    private ProcessCameraProvider provider;
    private ImageAnalysis analysis;
    private LiveData<CameraState> cameraState;
    private final Observer<CameraState> stateObserver = this::onCameraState;
    private DisplayManager.DisplayListener displayListener;
    private Display display;
    private boolean running;
    private boolean released;

    // camera thread
    private FaceEngine engine;
    private boolean engineFailed;
    private long lastFrame;
    private Bitmap frameBitmap;
    private Bitmap uprightBitmap;
    private Canvas uprightCanvas;
    private final Matrix turn = new Matrix();

    private volatile int fps = EyeRules.PRESENCE_FPS;
    /** The frames analysed a second now, at most {@link #fps} (D-171). */
    private volatile int rate = EyeRules.PRESENCE_FPS;
    /** The front camera's lens and sensor, mm ({@link CameraMath#focalPx}); 0 when not known. */
    private volatile float focalMm;
    private volatile float sensorW;
    private volatile float sensorH;
    private volatile boolean preview;

    EyeCamera(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
        worker.execute(this::createEngine);
    }

    void setPreview(boolean on) {
        preview = on;
    }

    int fps() {
        return fps;
    }

    /**
     * The highest rate frames may be analysed at. Takes effect at the next {@link #start}: the
     * exposure range is picked when the camera binds.
     */
    void setFps(int fps) {
        this.fps = fps;
    }

    /** The frames to analyse a second from now on, up to {@link #fps}; no new binding needed. */
    void setRate(int rate) {
        this.rate = rate;
    }

    boolean isRunning() {
        return running;
    }

    /** Main thread. */
    void start(Activity activity) {
        if (running || released) {
            return;
        }
        running = true;
        display = ((WindowManager) activity.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay();
        final ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(app);
        future.addListener(() -> {
            try {
                provider = future.get();
                // a stop and start before the provider came leave two of these waiting: bind once,
                // or the first analysis stays bound (the camera on) with nothing left to unbind it
                if (running && analysis == null) {
                    bind();
                }
            } catch (Exception e) {
                LOG.e(e);
                listener.onCameraError(String.valueOf(e.getMessage()), false);
            }
        }, ContextCompat.getMainExecutor(app));
    }

    /** Main thread. The camera closes; the engine stays loaded for the next start. */
    void stop() {
        running = false;
        if (cameraState != null) {
            cameraState.removeObserver(stateObserver);
            cameraState = null;
        }
        if (provider != null && analysis != null) {
            try {
                provider.unbind(analysis);
            } catch (Exception e) {
                LOG.e(e);
            }
            analysis.clearAnalyzer();
            analysis = null;
        }
        if (displayListener != null) {
            ((DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE)).unregisterDisplayListener(displayListener);
            displayListener = null;
        }
    }

    /** Main thread. */
    void release() {
        stop();
        released = true;
        owner.registry.setCurrentState(Lifecycle.State.DESTROYED);
        worker.execute(() -> {
            if (engine != null) {
                try {
                    engine.close();
                } catch (Throwable t) {
                    LOG.e(t);
                }
                engine = null;
            }
        });
        worker.shutdown();
    }

    private void createEngine() {
        if (engineFailure != null) {
            // a class that failed its static init stays failed until the app restarts: a second
            // try only says NoClassDefFoundError, so the first reason is told again
            engineFailed = true;
            final String why = engineFailure;
            main.post(() -> listener.onCameraError(why, true));
            return;
        }
        try {
            engine = new MediaPipeFaceEngine(app);
        } catch (Throwable t) {
            LOG.e(t);
            engineFailed = true;
            final String why = EyeErrors.describe(t);
            engineFailure = why;
            main.post(() -> listener.onCameraError(why, true));
        }
    }

    /** Why the face engine could not start in this app run, null while it can. */
    private static volatile String engineFailure;

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void bind() {
        final ImageAnalysis.Builder builder = new ImageAnalysis.Builder()
                .setResolutionSelector(new ResolutionSelector.Builder()
                        .setResolutionStrategy(new ResolutionStrategy(new Size(EyeRules.FRAME_W, EyeRules.FRAME_H),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setTargetRotation(rotation());
        final Range<Integer> range = fpsRange();
        readLens();
        if (range != null) {
            new Camera2Interop.Extender<>(builder).setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, range);
        }
        analysis = builder.build();
        analysis.setAnalyzer(worker, this::analyze);
        try {
            final Camera camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, analysis);
            cameraState = camera.getCameraInfo().getCameraState();
            cameraState.observe(owner, stateObserver);
            owner.registry.setCurrentState(Lifecycle.State.RESUMED);
        } catch (Exception e) {
            LOG.e(e);
            listener.onCameraError(String.valueOf(e.getMessage()), false);
            return;
        }
        displayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
            }

            @Override
            public void onDisplayRemoved(int displayId) {
            }

            @Override
            public void onDisplayChanged(int displayId) {
                if (analysis != null && display != null && display.getDisplayId() == displayId) {
                    analysis.setTargetRotation(rotation());
                }
            }
        };
        ((DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE)).registerDisplayListener(displayListener, main);
    }

    private int rotation() {
        return display != null ? display.getRotation() : Surface.ROTATION_0;
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private Range<Integer> fpsRange() {
        try {
            final List<CameraInfo> front = CameraSelector.DEFAULT_FRONT_CAMERA.filter(provider.getAvailableCameraInfos());
            if (front.isEmpty()) {
                return null;
            }
            final Range<Integer>[] ranges = Camera2CameraInfo.from(front.get(0))
                    .getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            if (ranges == null || ranges.length == 0) {
                return null;
            }
            final int[] lows = new int[ranges.length];
            final int[] highs = new int[ranges.length];
            for (int i = 0; i < ranges.length; i++) {
                lows[i] = ranges[i].getLower();
                highs[i] = ranges[i].getUpper();
            }
            final int i = CameraMath.pickFpsRange(lows, highs, fps);
            LOG.d("EyeCamera fps range", i >= 0 ? ranges[i] : "none");
            return i >= 0 ? ranges[i] : null;
        } catch (Exception e) {
            LOG.e(e);
            return null;
        }
    }

    /** The front camera's focal length and sensor size, for how far the reader is (D-133). */
    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    private void readLens() {
        try {
            final List<CameraInfo> front = CameraSelector.DEFAULT_FRONT_CAMERA.filter(provider.getAvailableCameraInfos());
            if (front.isEmpty()) {
                return;
            }
            final Camera2CameraInfo info = Camera2CameraInfo.from(front.get(0));
            final float[] focal = info.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS);
            final SizeF sensor = info.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE);
            if (focal != null && focal.length > 0 && sensor != null) {
                focalMm = focal[0];
                sensorW = sensor.getWidth();
                sensorH = sensor.getHeight();
            }
        } catch (Exception e) {
            LOG.e(e);
        }
    }

    private void onCameraState(CameraState state) {
        final CameraState.StateError error = state.getError();
        if (error != null && running) {
            listener.onCameraError("camera error " + error.getCode(), false);
        }
    }

    // ---------------------------------------------------------------- camera thread

    private void analyze(@NonNull ImageProxy image) {
        try {
            if (engine == null || engineFailed) {
                return;
            }
            final long now = SystemClock.uptimeMillis();
            if (now - lastFrame < 1000 / Math.max(1, Math.min(rate, fps)) - 15) {
                return;
            }
            lastFrame = now;

            final ImageProxy.PlaneProxy plane = image.getPlanes()[0];
            final ByteBuffer pixels = plane.getBuffer();
            final int w = image.getWidth();
            final int h = image.getHeight();
            final float luma = Luma.mean(pixels, w, h, plane.getRowStride(), plane.getPixelStride());
            final int rot = image.getImageInfo().getRotationDegrees();

            final Bitmap upright = upright(bitmapOf(image, plane, w, h), w, h, rot);
            final FaceFrame f = engine.detect(upright, now);
            f.luma = luma;
            f.rot = rot;
            f.focal = CameraMath.focalPx(focalMm, sensorW, sensorH, w, h);
            final Bitmap small = preview
                    ? Bitmap.createScaledBitmap(upright, EyeRules.PREVIEW_W, EyeRules.PREVIEW_W * upright.getHeight() / upright.getWidth(), true)
                    : null;
            main.post(() -> {
                if (running) {
                    listener.onFrame(f, small);
                }
            });
        } catch (Throwable t) {
            LOG.e(t);
        } finally {
            image.close();
        }
    }

    private Bitmap bitmapOf(ImageProxy image, ImageProxy.PlaneProxy plane, int w, int h) {
        if (plane.getPixelStride() == 4 && plane.getRowStride() == w * 4) {
            if (frameBitmap == null || frameBitmap.getWidth() != w || frameBitmap.getHeight() != h) {
                frameBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            }
            final ByteBuffer pixels = plane.getBuffer();
            pixels.rewind();
            frameBitmap.copyPixelsFromBuffer(pixels);
            return frameBitmap;
        }
        return image.toBitmap();
    }

    /** The frame turned by {@code rot} degrees into a bitmap kept from frame to frame. */
    private Bitmap upright(Bitmap source, int w, int h, int rot) {
        if (rot % 360 == 0) {
            return source;
        }
        final int[] size = CameraMath.upright(w, h, rot);
        if (uprightBitmap == null || uprightBitmap.getWidth() != size[0] || uprightBitmap.getHeight() != size[1]) {
            uprightBitmap = Bitmap.createBitmap(size[0], size[1], Bitmap.Config.ARGB_8888);
            uprightCanvas = new Canvas(uprightBitmap);
        }
        turn.reset();
        turn.postRotate(rot);
        switch (rot) {
            case 90:
                turn.postTranslate(h, 0);
                break;
            case 180:
                turn.postTranslate(w, h);
                break;
            default:
                turn.postTranslate(0, w);
                break;
        }
        uprightCanvas.drawBitmap(source, turn, null);
        return uprightBitmap;
    }

    private static final class Owner implements LifecycleOwner {
        final LifecycleRegistry registry = new LifecycleRegistry(this);

        Owner() {
            registry.setCurrentState(Lifecycle.State.CREATED);
        }

        @NonNull
        @Override
        public Lifecycle getLifecycle() {
            return registry;
        }
    }
}
