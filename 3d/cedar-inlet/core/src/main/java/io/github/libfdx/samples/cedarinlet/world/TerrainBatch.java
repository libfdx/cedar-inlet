package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.buffer.BufferDescriptor;
import io.github.libfdx.graphics.pass.RenderPass;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Repack surviving terrain index runs without changing triangle order or moving vertices.
 * One stream per view and layer, shared by depth, color and the detached replay. All writes
 * finish before opening a pass. A later reflection cannot overwrite a recorded player draw.
 */
final class TerrainBatch {
    private ByteBuffer indices = ByteBuffer.allocateDirect(65536).order(ByteOrder.nativeOrder());
    private Buffer buffer;
    private int[] bindings = new int[64], ends = new int[64];
    private int size;
    int original;

    void begin() {
        indices.clear();
        size = original = 0;
    }

    void append(int binding, ByteBuffer source, int first, int end) {
        if (size == 0 || binding != bindings[size - 1]) {
            if (size == bindings.length) {
                bindings = Arrays.copyOf(bindings, size * 2);
                ends = Arrays.copyOf(ends, size * 2);
            }
            bindings[size++] = binding;
        }
        int length = 2 * (end - first);
        if (length > indices.remaining()) {
            int capacity = Math.max(indices.capacity() * 2, (indices.position() + length + 3) & ~3);
            var larger = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder());
            larger.put(indices.flip());
            indices = larger;
        }
        // Each page owns an independent cursor on its immutable index data.
        source.clear().limit(end * 2).position(first * 2);
        indices.put(source);
        source.clear();
        ends[size - 1] = indices.position() / 2;
    }

    void upload(GraphicsDevice device) {
        indices.flip();
        if (size == 0) return;
        if (buffer == null || buffer.size() < indices.remaining()) {
            if (buffer != null) buffer.dispose();
            buffer = device.createBuffer(BufferDescriptor.index("Cedar visible terrain", indices.capacity()));
        }
        device.writeBuffer(buffer, indices);
    }

    int draw(RenderPass pass, SceneryMesh.Indexed[] pages, int levels) {
        int first = 0;
        if (size > 0) pass.setIndexBuffer(buffer);
        for (int i = 0; i < size; i++) {
            int binding = bindings[i];
            int count = ends[i] - first;
            pass.setVertexBuffer(pages[binding / levels].vertices());
            if (pass instanceof SceneryCells.TerrainInspection inspection)
                inspection.indexedTerrain(buffer, indices, count, first, binding % levels);
            else pass.drawIndexed(count, 1, first, 0, 0);
            first = ends[i];
        }
        if (pass instanceof SceneryCells.TerrainInspection inspection) inspection.terrainRange(original, first / 3);
        return first;
    }

    void dispose() {
        if (buffer != null) buffer.dispose();
        buffer = null;
    }

}
