package com.foobnix.eye;

/**
 * The gaze point from frame to frame: the head it is put through ({@link EyeRules#HEAD_SMOOTH})
 * and the screen point ({@link EyeRules#POSE_SMOOTH}), both smoothed in time.
 * <p>
 * A frame that cannot say where the eyes are (a blink, one frame without the face) does not lose
 * the point: it stays where it was for {@link EyeRules#GAZE_HOLD_MS}, and the next good frame
 * goes on from there. Readers blink every few seconds; without this each blink started the
 * scroll zones and the last-lines dwell again. A longer gap forgets the point. Pure.
 */
public final class GazeTrack {

    /** The head the point is put through, smoothed; null when lost. */
    private float[] head;
    private float sx = Float.NaN;
    private float sy = Float.NaN;
    /** The last frame that gave a point, -1 when the point is lost. */
    private long goodAt = -1;
    private boolean fresh;

    /**
     * @param usable whether the frame can say where the eyes are (a face, eyes open, the reader looking)
     * @param model  the calibration to use, null when there is no good one
     * @return whether this frame moved the point ({@link #x}, {@link #y}); false also while it is only kept
     */
    public boolean update(FaceFrame f, boolean usable, GazeModel model, GazeGeometry geometry) {
        fresh = false;
        if (model == null || geometry == null) {
            forget();
            return false;
        }
        final float[] now = usable ? GazeGeometry.head(f) : null;
        if (now == null) {
            if (goodAt < 0 || f.t - goodAt > EyeRules.GAZE_HOLD_MS) {
                forget();
            }
            return false;
        }
        // the time since the point last moved: a kept gap counts in the smoothing
        final long dt = goodAt < 0 ? 0 : f.t - goodAt;
        goodAt = f.t;
        if (head == null) {
            head = now;
        } else {
            final float h = EyeRules.alpha(EyeRules.HEAD_SMOOTH, dt);
            for (int i = 0; i < head.length; i++) {
                head[i] += h * (now[i] - head[i]);
            }
        }
        final float[] p = model.point(GazeModel.features(f), head, geometry);
        if (Float.isNaN(p[0]) || Float.isNaN(p[1])) {
            // numbers no point comes out of: nothing to smooth from, and none to hand on
            forget();
            return false;
        }
        if (Float.isNaN(sy)) {
            sx = p[0];
            sy = p[1];
        } else {
            final float a = EyeRules.alpha(EyeRules.POSE_SMOOTH, dt);
            sx += a * (p[0] - sx);
            sy += a * (p[1] - sy);
        }
        fresh = true;
        return true;
    }

    /** Loses the point (a new calibration or rotation, the reader gone). */
    public void forget() {
        head = null;
        sx = Float.NaN;
        sy = Float.NaN;
        goodAt = -1;
        fresh = false;
    }

    /** The smoothed screen point, also while it is kept through a gap; NaN when lost. */
    public float x() {
        return sx;
    }

    public float y() {
        return sy;
    }

    /** Whether the last frame moved the point (false while it is only kept). */
    public boolean isFresh() {
        return fresh;
    }
}
