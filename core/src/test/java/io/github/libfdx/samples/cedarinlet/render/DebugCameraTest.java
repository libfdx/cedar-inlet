package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.core.FdxException;
import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import io.github.libfdx.math.ClipDepthRange;
import io.github.libfdx.math.Vector3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DebugCameraTest {
    @Test
    void frustumMatchesPlayerAfterBothCamerasMoveAndAcrossDepthConventions() {
        var debug = new DebugCamera();
        var out = new Vector3();
        for (var range : ClipDepthRange.values()) {
            for (var projection : CameraProjection.values()) {
                var source = new Camera().projection(projection).clipDepthRange(range).viewport(1200, 600)
                        .nearFar(.18f, 22000).zoom(.75f).position(2, 3, 7).lookAt(5, 1, -1).up(.3f, 1, 0).update();
                debug.capture(source);
                var free = debug.view();
                free.viewport(480, 720).position(-21, 64, 507).lookAt(0, 0, 0).update();
                for (float depth : new float[]{debug.near(), 20, debug.far()}) {
                    for (int i = 0; i < 4; i++) {
                        assertSame(out, debug.corner(i, depth, out));
                        source.combined().transformProjective(out, out);
                        assertEquals(i == 0 || i == 3 ? -1 : 1, out.x(), .0001);
                        assertEquals(i < 2 ? 1 : -1, out.y(), .0001);
                        if (depth == debug.near()) assertEquals(range.nearPlaneDepth(), out.z(), .0001);
                        if (depth == debug.far()) assertEquals(range.farPlaneDepth(), out.z(), .0001);
                    }
                }
                var top = debug.corner(0, 6, out).x();
                source.position(999, 300, -1100).viewport(200, 300).update();
                assertEquals(top, debug.corner(0, 6, out).x());
                assertSame(free, debug.reset().view());
                assertEquals(1200, free.viewportWidth());
                assertEquals(range, free.clipDepthRange());
                assertEquals(2, free.position().x());
                assertEquals(999, source.position().x());
            }
        }
    }

    @Test
    void trackingThePlayerPreservesTheDetachedPoseAndLens() {
        var player = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1200, 600)
                .nearFar(.1f, 900).position(2, 3, 4).direction(0, 0, -1).update();
        var debug = new DebugCamera().capture(player);
        var observer = debug.view().viewport(600, 900).position(9, 8, 7).fieldOfView(52).update();
        player.position(0, 4, 2).direction(1, 0, 0).nearFar(.2f, 300).update();
        debug.track(player);
        var out = new Vector3();
        assertSame(out, debug.center(5, out));
        assertEquals(5, out.x(), .0001);
        assertEquals(4, out.y(), .0001);
        assertEquals(2, out.z(), .0001);
        assertEquals(300, debug.far());
        assertSame(observer, debug.view());
        assertEquals(9, observer.position().x());
        assertEquals(52, observer.fieldOfView());
        assertEquals(600, observer.viewportWidth());
        assertEquals(1, debug.reset().view().direction().x());
        assertThrows(FdxException.class, () -> debug.center(-1, out));
    }

    @Test
    void unboundedPerspectiveRequiresAFiniteDisplayDistance() {
        var debug = new DebugCamera();
        var p = new Vector3();
        assertThrows(FdxException.class, debug::view);
        debug.capture(new Camera().projection(CameraProjection.PERSPECTIVE)
                .clipDepthRange(ClipDepthRange.ZERO_TO_ONE_REVERSED).nearFar(0, 0).update());
        assertEquals(.0001f, debug.near());
        assertEquals(0, debug.far());
        assertTrue(Float.isFinite(debug.corner(3, 100000, p).z()));
        assertThrows(FdxException.class, () -> debug.corner(4, 10, p));
        assertThrows(FdxException.class, () -> debug.corner(0, Float.POSITIVE_INFINITY, p));
    }

}
