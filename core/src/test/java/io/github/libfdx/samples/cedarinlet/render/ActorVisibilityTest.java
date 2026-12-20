package io.github.libfdx.samples.cedarinlet.render;

import static org.junit.jupiter.api.Assertions.*;

import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ActorVisibilityTest {
    @Test
    void movingThePlayerRepartitionsCompletePosesAndRetainsEveryShadowCaster() {
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 100).position(0, 0, 0).direction(0, 0, 1).update();
        var actors = new ActorVisibility();
        var data = ByteBuffer.allocateDirect(5 * 24).order(ByteOrder.nativeOrder());
        for (int z : new int[]{-20, 15, -30, 35})
            data.putFloat(0).putFloat(0).putFloat(z).putFloat(z + 1).putFloat(z + 2).putFloat(z + 3);
        data.flip();
        for (int sign : new int[]{1, -1}) {
            actors.update(camera.direction(0, 0, sign).update());
            assertEquals(2, actors.visiblePrefix(data, 1));
            assertEquals(0, data.position());
            assertEquals(4 * 24, data.limit());
            var all = new HashSet<Integer>();
            for (int i = 0; i < 4; i++) {
                int z = (int) data.getFloat(i * 24 + 8);
                all.add(z);
                assertEquals(i < 2, z * sign > 0);
                for (int j = 1; j <= 3; j++) assertEquals(z + j, data.getFloat(i * 24 + 8 + j * 4));
            }
            assertEquals(Set.of(-20, 15, -30, 35), all);
            assertTrue(actors.visible(0, 0, -sign, 2));
            assertFalse(actors.visible(25, 0, 3 * sign, 2));
        }
    }

}
