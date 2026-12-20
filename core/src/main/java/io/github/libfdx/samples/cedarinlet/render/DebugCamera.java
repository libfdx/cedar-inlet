package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.core.FdxException;
import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import io.github.libfdx.math.Vector3;

/**
 * Cedar Inlet's player frustum snapshot and independent observer. The scene inspector
 * tracks the player while the renderer replays the player's selected geometry through
 * {@link #view()}. Moving the observer leaves culling and detail selection unchanged.
 *
 * <p>Single render thread. Neither the source camera nor caller-supplied vectors are retained.
 * Capture, reset and corner queries reuse storage. No disposal is needed.
 */
public final class DebugCamera {
    private final Camera source = new Camera();
    private final Camera view = new Camera();
    private boolean captured;

    /** Snapshot a camera's pose, lens, viewport and resolved depth convention and reset the detached view. */
    public DebugCamera capture(Camera camera) {
        return track(camera).reset();
    }

    /** Update the measured frustum while leaving the observer at its current pose and lens.
     * Capture once before tracking a moving player. The first track alone also initializes the view. */
    public DebugCamera track(Camera camera) {
        if (camera == null) throw new FdxException("A source camera is required");
        copy(camera, source);
        if (!captured) copy(source, view);
        captured = true;
        return this;
    }

    /** Write a point on the captured player's viewing axis. The observer may be anywhere. */
    Vector3 center(float distance, Vector3 out) {
        requireCapture();
        if (!(distance >= 0) || !Float.isFinite(distance) || out == null)
            throw new FdxException("Expected a finite non-negative distance and an output vector");
        out.set(0, 0, -distance);
        return source.inverseViewMatrix().transformPosition(out, out);
    }

    /** Restore the detached view to the last capture, without modifying the player camera. */
    public DebugCamera reset() {
        requireCapture();
        copy(source, view);
        return this;
    }

    /** The mutable observer. The same owned instance is returned across captures and resets. */
    public Camera view() {
        requireCapture();
        return view;
    }

    /** Distance to the captured near plane, including the perspective camera's minimum distance. */
    float near() {
        requireCapture();
        return source.projection() == CameraProjection.PERSPECTIVE ? Math.max(.0001f, source.near()) : source.near();
    }

    /** Captured far distance, or the configured non-positive value for an unbounded perspective request. */
    public float far() {
        requireCapture();
        return source.far();
    }

    /**
     * Write a world-space corner of the captured frustum at a finite forward distance from its eye.
     * Indices 0 through 3 are top left, top right, bottom right and bottom left, in that order.
     * Use a finite display distance for an unbounded far plane. Distance is along the camera axis,
     * not the length of a ray to the corner. Returns the supplied output vector.
     */
    Vector3 corner(int index, float distance, Vector3 out) {
        requireCapture();
        if (index < 0 || index > 3 || !(distance >= 0) || !Float.isFinite(distance) || out == null)
            throw new FdxException("Expected corner 0..3, a finite non-negative distance and an output vector");
        // Work in view space. Inverting a projection-view and dividing at far depth loses
        // precision for large far/near ratios and has no finite result for an infinite lens.
        float scale = source.projection() == CameraProjection.PERSPECTIVE ? distance : 1;
        var lens = source.projectionMatrix();
        float x = scale / lens.get(0, 0), y = scale / lens.get(1, 1);
        out.set(index == 0 || index == 3 ? -x : x, index < 2 ? y : -y, -distance);
        return source.inverseViewMatrix().transformPosition(out, out);
    }

    private void requireCapture() {
        if (!captured) throw new FdxException("Capture a source camera before inspection");
    }

    private static void copy(Camera from, Camera to) {
        var eye = from.position();
        var aim = from.direction();
        var up = from.up();
        to.projection(from.projection()).viewport(from.viewportWidth(), from.viewportHeight())
                .nearFar(from.near(), from.far()).fieldOfView(from.fieldOfView()).zoom(from.zoom())
                .clipDepthRange(from.clipDepthRange()).position(eye.x(), eye.y(), eye.z());
        // Preserve the original floats, including roll. Re-normalizing an already
        // unit vector can shift the silhouettes of distant objects by a pixel.
        to.direction().set(aim);
        to.up().set(up);
        to.update();
    }

}
