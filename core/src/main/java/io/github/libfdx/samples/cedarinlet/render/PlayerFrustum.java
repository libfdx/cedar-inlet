package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.core.Disposable;
import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.buffer.BufferDescriptor;
import io.github.libfdx.graphics.pass.RenderPass;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.samples.cedarinlet.world.SceneryMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Small line overlay in world space. The player's eye, not the observer, owns every vertex. */
final class PlayerFrustum implements Disposable {
    private static final int CAPACITY = 32 * 24;
    private final ByteBuffer data = ByteBuffer.allocateDirect(CAPACITY).order(ByteOrder.nativeOrder());
    private final Vector3 point = new Vector3();
    private Buffer vertices, segments;
    private int count;

    void capture(GraphicsDevice device, DebugCamera camera) {
        data.clear();
        float near = camera.near(), far = camera.far();
        ring(camera, near);
        ring(camera, far);
        for (int i = 0; i < 4; i++) {
            vertex(camera.corner(i, 0, point));
            vertex(camera.corner(i, far, point));
        }
        vertex(camera.center(0, point));
        vertex(camera.center(5, point));
        // A small chevron above the top edge shows the player's up direction.
        var top = camera.corner(0, 5, point);
        float x = top.x(), y = top.y(), z = top.z();
        var right = camera.corner(1, 5, point);
        float mx = (x + right.x()) * .5f, my = (y + right.y()) * .5f, mz = (z + right.z()) * .5f;
        camera.center(5, point);
        float ux = mx - point.x(), uy = my - point.y(), uz = mz - point.z();
        float rise = .52f / (float) Math.sqrt(ux * ux + uy * uy + uz * uz);
        for (int side = -1; side <= 1; side += 2) {
            vertex(point.set(mx + (x - mx) * side * .14f, my + (y - my) * side * .14f,
                    mz + (z - mz) * side * .14f));
            vertex(point.set(mx + ux * rise, my + uy * rise, mz + uz * rise));
        }
        // Mark parallel depth slices so the bounds are legible at both forest and valley scales.
        for (float depth = 5; depth <= 5000; depth *= 10)
            if (near < depth && depth < far) ring(camera, depth);
        count = data.position() / 24;
        if (vertices == null) {
            vertices = device.createBuffer(BufferDescriptor.vertex("Frustum stroke", 6 * SceneryMesh.VERTEX_BYTES));
            segments = device.createBuffer(BufferDescriptor.vertex("Player frustum", CAPACITY));
            var quad = ByteBuffer.allocateDirect(6 * SceneryMesh.VERTEX_BYTES).order(ByteOrder.nativeOrder());
            for (int i = 0; i < 6; i++) {
                quad.position(i * SceneryMesh.VERTEX_BYTES);
                quad.putFloat(i == 0 || i == 2 || i == 3 ? 0 : 1);
                quad.putFloat(i == 0 || i == 1 || i == 4 ? -1 : 1);
            }
            device.writeBuffer(vertices, quad.clear());
        }
        device.writeBuffer(segments, data.flip());
    }

    private void ring(DebugCamera camera, float distance) {
        for (int i = 0; i < 4; i++) {
            vertex(camera.corner(i, distance, point));
            vertex(camera.corner((i + 1) % 4, distance, point));
        }
    }

    private void vertex(Vector3 p) {
        data.putFloat(p.x()).putFloat(p.y()).putFloat(p.z());
    }

    void draw(RenderPass pass) {
        pass.setVertexBuffer(vertices);
        pass.setVertexBuffer(1, segments);
        pass.draw(6, count, 0, 0);
    }

    @Override
    public boolean isDisposed() {
        return vertices == null;
    }

    @Override
    public void dispose() {
        if (segments != null) segments.dispose();
        if (vertices != null) vertices.dispose();
        vertices = segments = null;
    }

}
