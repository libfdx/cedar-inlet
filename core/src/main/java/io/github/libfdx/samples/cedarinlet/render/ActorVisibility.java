package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.g3d.culling.FrustumCuller3D;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.math.spatial.BoundingBox;
import java.nio.ByteBuffer;

/** Main lens only. Other passes may see an actor or its shadow outside this view. */
public final class ActorVisibility {
    private static final int STRIDE = 6 * Float.BYTES;
    private final FrustumCuller3D view = new FrustumCuller3D();
    private final BoundingBox bounds = BoundingBox.of(Vector3.of(0, 0, 0), Vector3.of(0, 0, 0));

    public void update(Camera camera) {
        view.update(camera);
    }

    public boolean visible(float x, float y, float z, float radius) {
        bounds.min().set(x - radius, y - radius, z - radius);
        bounds.max().set(x + radius, y + radius, z + radius);
        return view.isVisible(bounds, null);
    }

    // Keep the visible poses first so the main draw can use a shorter instance
    // count. Reflections, shadows and the underwater capture use the full stream.
    // Swap whole records, including the original animation and material IDs.
    public int visiblePrefix(ByteBuffer poses, float radius) {
        int end = 0;
        for (int at = 0; at < poses.limit(); at += STRIDE) {
            if (!visible(poses.getFloat(at), poses.getFloat(at + 4), poses.getFloat(at + 8), radius)) continue;
            if (end != at) {
                for (int i = 0; i < STRIDE; i += 4) {
                    int word = poses.getInt(end + i);
                    poses.putInt(end + i, poses.getInt(at + i));
                    poses.putInt(at + i, word);
                }
            }
            end += STRIDE;
        }
        return end / STRIDE;
    }

}
