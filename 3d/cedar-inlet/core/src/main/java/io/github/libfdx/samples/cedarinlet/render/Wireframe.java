package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.core.Disposable;
import io.github.libfdx.core.ProviderId;
import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.buffer.BufferDescriptor;
import io.github.libfdx.graphics.pass.RenderPass;
import io.github.libfdx.graphics.pipeline.RenderPipeline;
import io.github.libfdx.graphics.shader.reflection.ShaderParameterHandle;
import io.github.libfdx.graphics.shader.runtime.ShaderParameterBlock;
import io.github.libfdx.graphics.texture.Texture;
import io.github.libfdx.samples.cedarinlet.world.SceneryCells;
import io.github.libfdx.samples.cedarinlet.world.SceneryMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/**
 * Records the main camera's selected mesh ranges once. Replaying all filled faces before the
 * edges hides back surfaces, including those of other objects. No polygon mode is required.
 * Owns only the generated line buffers. Geometry, pipeline and instance bindings are borrowed.
 */
public final class Wireframe implements SceneryMesh.IndexSink, SceneryCells.TerrainInspection, RenderPass, Disposable {
    private static final int STATIC = 0, ANIMATED = 1, GRASS = 2, WATER = 3, DIRECT = 4, STROKE = 5, SEDGE = 6, SKIP = -1;

    private static final class Page {
        Buffer triangles;
        ByteBuffer source;
        final int level;
        Buffer lines;

        Page(Buffer triangles, ByteBuffer source, int level) {
            this.triangles = triangles;
            this.source = source;
            this.level = level;
        }

    }

    private static final class Draw {
        Page page;
        Buffer vertices, instances;
        int kind, first, count, copies, level;
    }

    // The main pass and bank borrow separate shore and mountain streams.
    private final ArrayList<Page> terrain = new ArrayList<>();
    private ByteBuffer terrainEdges;
    private final IdentityHashMap<Buffer, Page> pages = new IdentityHashMap<>();
    private final ArrayList<Page> uploads = new ArrayList<>();
    private int prepared;
    private final ArrayList<Draw> draws = new ArrayList<>();
    private RenderPass target;
    private RenderPipeline fill, edges, animated, grass, water, fringe;
    private ShaderParameterBlock parameters;
    private ShaderParameterHandle options;
    private Texture gait, wake, survey;
    private Buffer vertices, instances;
    private Page page;
    private int kind, size;
    private boolean disposed;
    private int primaryTriangles, reducedTriangles, waterTriangles;
    private int originalTerrain, submittedTerrain;
    private PlayerFrustum frustum;
    private boolean inspecting, selectedEdges;

    @Override
    public void register(Buffer buffer, ByteBuffer triangles, int level) {
        var entry = new Page(buffer, triangles, level);
        pages.put(buffer, entry);
        uploads.add(entry);
    }

    /** Called outside the pass, only while inspecting. Also handles late uploads of the crew. */
    public void prepare(GraphicsDevice device) {
        if (prepared == uploads.size()) return;
        int capacity = 0;
        for (int i = prepared; i < uploads.size(); i++) capacity = Math.max(capacity, uploads.get(i).source.limit() * 2);
        var scratch = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder());
        for (; prepared < uploads.size(); prepared++) {
            var entry = uploads.get(prepared);
            if (entry.lines == null) uploadEdges(device, entry, scratch);
        }
    }

    private static void uploadEdges(GraphicsDevice device, Page entry, ByteBuffer scratch) {
        expand(entry.source, scratch);
        entry.lines = device.createBuffer(BufferDescriptor.staticIndex("Cedar triangle edges", scratch.remaining()));
        device.writeBuffer(entry.lines, scratch);
    }

    /** Expand just the selected pages, once, even when one page has many draw ranges. */
    public void prepareSelection(GraphicsDevice device) {
        if (selectedEdges) return;
        // A new selection can change the terrain indices without changing the buffer.
        // Regenerate those edges once and reuse their storage while the player moves.
        for (int i = 0; i < terrain.size(); i++) {
            var entry = terrain.get(i);
            if (entry.source == null) continue;
            int capacity = entry.triangles.size() * 2;
            if (terrainEdges == null || terrainEdges.capacity() < capacity)
                terrainEdges = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder());
            if (entry.lines == null || entry.lines.size() < capacity) {
                if (entry.lines != null) entry.lines.dispose();
                entry.lines = device.createBuffer(BufferDescriptor.index("Cedar terrain edges", capacity));
            }
            expand(entry.source, terrainEdges);
            device.writeBuffer(entry.lines, terrainEdges);
        }
        int capacity = 0;
        for (int i = 0; i < size; i++) {
            var page = draws.get(i).page;
            if (page != null && page.lines == null) capacity = Math.max(capacity, page.source.limit() * 2);
        }
        if (capacity > 0) {
            var scratch = ByteBuffer.allocateDirect(capacity).order(ByteOrder.nativeOrder());
            for (int i = 0; i < size; i++) {
                var page = draws.get(i).page;
                if (page != null && page.lines == null) uploadEdges(device, page, scratch);
            }
        }
        selectedEdges = true;
    }

    /** Leave inspection without keeping a second copy of every mesh's indices on the GPU. */
    public void releaseEdges() {
        for (Page entry : uploads) {
            if (entry.lines != null) entry.lines.dispose();
            entry.lines = null;
        }
        for (Page entry : terrain) {
            if (entry.lines != null) entry.lines.dispose();
            entry.lines = null;
        }
        terrainEdges = null;
        prepared = 0;
        selectedEdges = false;
    }

    // Preserve the exact triangle order. Even a culled subrange maps to twice its index offset
    // and length, including triangles sharing an edge across two independently selected cells.
    static void expand(ByteBuffer triangles, ByteBuffer lines) {
        lines.clear();
        for (int i = 0; i < triangles.limit(); i += 6) {
            short a = triangles.getShort(i), b = triangles.getShort(i + 2), c = triangles.getShort(i + 4);
            lines.putShort(a).putShort(b).putShort(b).putShort(c).putShort(c).putShort(a);
        }
        lines.flip();
    }

    public void configure(RenderPipeline fill, RenderPipeline edges, RenderPipeline animated,
            RenderPipeline grass, RenderPipeline water, RenderPipeline fringe,
            ShaderParameterBlock parameters, ShaderParameterHandle options, Texture gait, Texture wake, Texture survey) {
        this.fill = fill;
        this.edges = edges;
        this.animated = animated;
        this.grass = grass;
        this.water = water;
        this.fringe = fringe;
        this.parameters = parameters;
        this.options = options;
        this.gait = gait;
        this.wake = wake;
        this.survey = survey;
    }

    public RenderPass begin(RenderPass pass) {
        reset();
        target = pass;
        return this;
    }

    private void reset() {
        for (int i = 0; i < terrain.size(); i++) {
            var entry = terrain.get(i);
            entry.triangles = null;
            entry.source = null;
        }
        size = primaryTriangles = reducedTriangles = waterTriangles = 0;
        originalTerrain = submittedTerrain = 0;
        selectedEdges = false;
    }

    /** Append the player's cached shore, main draws and late plants to the same list.
     * All borrowed buffers must remain unchanged until finishInspection. */
    public void beginInspection() {
        reset();
        inspecting = true;
    }

    public void captureFrustum(GraphicsDevice device, DebugCamera player) {
        if (frustum == null) frustum = new PlayerFrustum();
        frustum.capture(device, player);
    }

    public int drawCount() {
        return size;
    }

    /** Render only captured geometry. The caller supplies the observer projection and ends the pass. */
    public void inspect(RenderPass pass, int width, int height, boolean grid, boolean bounds) {
        if (!inspecting || grid && !selectedEdges) throw new IllegalStateException("No prepared inspection");
        target = pass;
        try {
            replay(false, grid ? 1 : 2);
            if (grid) replay(true, 1);
            if (bounds) drawFrustum(target, width, height);
        } finally {
            target = null;
        }
    }

    /** Test the captured frustum against the same depth attachment as the visible geometry. */
    public void drawFrustum(RenderPass pass, int width, int height) {
        pass.setPipeline(fill);
        float thickness = Math.max(3, Math.min(width, height) / 180f);
        parameters.setFloat4(options, STROKE, thickness / width, thickness / height, 1);
        pass.setParameterBlock(0, 0, parameters);
        pass.setTextureBinding(1, 12, gait);
        pass.setTextureBinding(1, 20, survey);
        frustum.draw(pass);
    }

    public void finishInspection() {
        inspecting = false;
        reset();
        if (frustum != null) frustum.dispose();
        frustum = null;
    }

    @Override
    public void setScissor(int x, int y, int width, int height) {
        // A scissor is a raster test. Retain the ranges the player submitted before clipping.
    }

    @Override
    public void terrainRange(int originalTriangles, int submittedTriangles) {
        originalTerrain += originalTriangles;
        submittedTerrain += submittedTriangles;
    }

    public int originalTerrain() {
        return originalTerrain;
    }

    public int submittedTerrain() {
        return submittedTerrain;
    }

    @Override
    public void setPipeline(RenderPipeline pipeline) {
        kind = pipeline == water ? WATER : pipeline == grass ? GRASS : pipeline == animated ? ANIMATED
                : pipeline == fringe ? (inspecting ? SEDGE : SKIP) : STATIC;
    }

    @Override
    public void setVertexBuffer(Buffer buffer) {
        vertices = buffer;
    }

    @Override
    public void setVertexBuffer(int slot, Buffer buffer) {
        if (slot == 0) vertices = buffer;
        else instances = buffer;
    }

    @Override
    public void setIndexBuffer(Buffer buffer) {
        page = pages.get(buffer);
    }

    @Override
    public void drawIndexed(int count, int copies, int first, int baseVertex, int firstInstance) {
        if (kind == SKIP) return; // Duplicate antialiased foliage fringes.
        if (page == null || !inspecting && page.lines == null || baseVertex != 0 || firstInstance != 0)
            throw new IllegalStateException("Unexpected Cedar Inlet mesh binding");
        record(page, kind, count, copies, first, page.level);
    }

    @Override
    public void indexedTerrain(Buffer buffer, ByteBuffer indices, int count, int first, int level) {
        if (kind == SKIP) return;
        for (int i = 0; i < terrain.size(); i++) {
            var entry = terrain.get(i);
            if (entry.triangles != null && entry.triangles != buffer) continue;
            entry.triangles = buffer;
            entry.source = indices;
            record(entry, kind, count, 1, first, level);
            return;
        }
        var entry = new Page(buffer, indices, level);
        terrain.add(entry);
        record(entry, kind, count, 1, first, level);
    }

    @Override
    public void directTriangles(int count, int first, int level) {
        if (kind != SKIP) record(null, DIRECT, count, 1, first, level);
    }

    private void record(Page page, int kind, int count, int copies, int first, int level) {
        if (size == draws.size()) draws.add(new Draw());
        Draw draw = draws.get(size++);
        draw.page = page;
        draw.kind = kind;
        draw.level = level;
        draw.vertices = vertices;
        draw.instances = instances;
        draw.first = first;
        draw.count = count;
        draw.copies = copies;
        int triangles = count / 3 * copies;
        if (kind == WATER) waterTriangles += triangles;
        else if (level > 0) reducedTriangles += triangles;
        else primaryTriangles += triangles;
    }

    @Override
    public void end() {
        if (inspecting && target == null) return;
        try {
            replay(false, 0);
            replay(true, 0);
        } finally {
            target.end();
            target = null;
        }
    }

    private void replay(boolean lines, int display) {
        target.setPipeline(lines ? edges : fill);
        target.setTextureBinding(1, 20, survey);
        int previousKind = -1, previousLevel = -1;
        int scale = lines ? 2 : 1;
        for (int i = 0; i < size; i++) {
            Draw draw = draws.get(i);
            // Expanded triangles carry their own three corners. Draw their edges in the fill pass.
            if (lines && draw.kind == DIRECT) continue;
            int level = lines || display != 0 || draw.kind == DIRECT ? draw.level : 0;
            if (draw.kind != previousKind || level != previousLevel) {
                parameters.setFloat4(options, draw.kind, level, lines ? 1 : 0, display);
                target.setParameterBlock(0, 0, parameters);
                if (draw.kind != previousKind) target.setTextureBinding(1, 12, draw.kind == WATER ? wake : gait);
                previousKind = draw.kind;
                previousLevel = level;
            }
            target.setVertexBuffer(draw.vertices);
            target.setVertexBuffer(1, draw.instances);
            if (draw.kind == DIRECT) {
                target.draw(draw.count, 1, draw.first, 0);
            } else {
                target.setIndexBuffer(lines ? draw.page.lines : draw.page.triangles);
                target.drawIndexed(draw.count * scale, draw.copies, draw.first * scale, 0, 0);
            }
        }
    }

    public int primaryTriangles() {
        return primaryTriangles;
    }

    public int reducedTriangles() {
        return reducedTriangles;
    }

    public int waterTriangles() {
        return waterTriangles;
    }

    // Ignore non-mesh effects (sky, glass, smoke, spray) and material bindings.
    @Override
    public void draw(int count, int instances, int first, int firstInstance) {}

    @Override
    public void setTexture(int slot, Texture texture) {}

    @Override
    public void setTextureBinding(int group, int binding, Texture texture) {}

    @Override
    public void setParameterBlock(int group, int binding, ShaderParameterBlock block) {}

    @Override
    public ProviderId providerId() {
        return target.providerId();
    }

    @Override
    public <T> T as() {
        return target.as();
    }

    @Override
    public boolean isDisposed() {
        return disposed;
    }

    @Override
    public void dispose() {
        finishInspection();
        releaseEdges();
        pages.clear();
        uploads.clear();
        draws.clear();
        disposed = true;
    }

}
