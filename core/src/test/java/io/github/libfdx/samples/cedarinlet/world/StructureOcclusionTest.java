package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class StructureOcclusionTest {
    private static Camera eye(float x, float y, float z, float dx, float dz) {
        return new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1600, 1000)
                .position(x, y, z).direction(dx, 0, dz).fieldOfView(44).nearFar(.1f, 22000).update();
    }

    @Test
    void overlappingFittingsUsePlayerCoverageAndKeepTheNearGap() {
        var s = new StructureOcclusion();
        s.surface(84, SceneryMesh.p(-3,1,18), SceneryMesh.p(.7,1,18),
                SceneryMesh.p(-3,5,18), SceneryMesh.p(.7,5,18), 14.8f);
        s.surface(84, SceneryMesh.p(-.7,1,16), SceneryMesh.p(3,1,16),
                SceneryMesh.p(-.7,5,16), SceneryMesh.p(3,5,16), 14.8f);
        var camera = eye(0, 3, 20, 0, -1);
        s.update(camera, true, .24);
        int active = s.mask(camera, false);
        assertEquals(2, Integer.bitCount(active));
        assertTrue(s.faces.hidden(0, 3, 12, 2, active));
        assertFalse(s.faces.hidden(0, 3, 12, 2, active & -active));
        assertFalse(s.faces.hidden(0, 3, 12, 2, active & (active-1)));
        assertFalse(s.faces.hidden(1.5, 3, 17, .2, active));
        assertFalse(s.faces.hidden(0, 3, 12, 2, s.mask(camera, true)));
    }

    @Test
    void cabinKeepsDoorAndWindowRaysOpenAndCullsBehindTheRearWall() {
        var s = new StructureOcclusion();
        var e = Boathouse.world(-7, 3, -7.2);
        var camera = eye(e.x(), e.y(), e.z(), -.969f, -.248f);
        s.update(camera, true, .24);
        var behind = Boathouse.world(-7, 3, -15);
        assertTrue(s.faces.hidden(behind.x(), 3, behind.z(), .1, s.mask(camera, false)));
        assertEquals(0, s.mask(camera, true));
        assertEquals(0, s.mask(eye(0, 3, 0, -1, 0), false));
        for (int i = -1; i < Boathouse.WINDOWS.length; i++) {
            var window = i < 0 ? new Boathouse.Opening(-7,-4,-7,-4) : Boathouse.WINDOWS[i];
            var opening = Boathouse.world((window.x()+window.x1())*.5, 3, (window.z()+window.z1())*.5);
            float dx = opening.x()-e.x(), dz = opening.z()-e.z();
            camera.direction(dx, 0, dz).update();
            s.update(camera, true, .24);
            assertFalse(s.faces.hidden(e.x()+3*dx, 3, e.z()+3*dz, .1, s.mask(camera, false)));
        }
        s.update(camera, false, .24);
        assertEquals(0, s.faces.mask());
    }

    @Test
    void onlyStaticOpaquePanelsBlockAndOnlyAtFullDetail() {
        var s = new StructureOcclusion();
        var a = SceneryMesh.p(-1, 2, 18);
        var b = SceneryMesh.p(1, 2, 18);
        var c = SceneryMesh.p(-1, 4, 18);
        var d = SceneryMesh.p(1, 4, 18);
        var camera = eye(0, 3, 20, 0, -1);
        for (int material : new int[]{53, 90, 91, 92, 93, 94, 101}) s.surface(material, a, b, c, d, 4);
        s.update(camera, true, 0);
        assertFalse(s.faces.hidden(0, 3, 15, .1, s.mask(camera, false)));
        s.surface(84, a, b, c, d, 4);
        s.update(camera, true, 0);
        assertTrue(s.faces.hidden(0, 3, 15, .1, s.mask(camera, false)));
        camera.position(0, 3, 37).update();
        s.update(camera, true, 0);
        assertFalse(s.faces.hidden(0, 3, 15, .1, s.mask(camera, false)));
    }

}
