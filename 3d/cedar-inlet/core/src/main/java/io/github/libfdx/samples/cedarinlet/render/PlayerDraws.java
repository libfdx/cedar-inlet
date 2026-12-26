package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.core.ProviderId;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.pass.RenderPass;
import io.github.libfdx.graphics.pipeline.RenderPassCompatibility;
import io.github.libfdx.graphics.pipeline.RenderPipeline;
import io.github.libfdx.graphics.shader.runtime.ShaderParameterBlock;
import io.github.libfdx.graphics.texture.Texture;
import io.github.libfdx.samples.cedarinlet.world.SceneryCells;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.function.UnaryOperator;

/**
 * Taps a single player frame. Material replay retains the ordered bindings and draws, while
 * diagnostic replay needs only the unique color mesh ranges. Both borrow the same buffers.
 * Buffers remain valid until the next player selection. Render passes are never retained.
 * View uniforms, viewport, backdrop composition and screen-space resolves belong to the lens.
 */
public final class PlayerDraws implements RenderPass, SceneryCells.TerrainInspection {
    public enum Stage { BANK, SCENE, RELIEF, PLANTS }

    private enum Op { PIPELINE, VERTICES, STREAM, INDICES, TEXTURE, SAMPLE, PARAMETERS, DRAW, INDEXED }

    private static final class Command {
        Op op;
        Object resource;
        int a, b, c, d, e;

        void replay(RenderPass target) {
            switch (op) {
                case PIPELINE -> target.setPipeline((RenderPipeline) resource);
                case VERTICES -> target.setVertexBuffer((Buffer) resource);
                case STREAM -> target.setVertexBuffer(a, (Buffer) resource);
                case INDICES -> target.setIndexBuffer((Buffer) resource);
                case TEXTURE -> target.setTexture(a, (Texture) resource);
                case SAMPLE -> target.setTextureBinding(a, b, (Texture) resource);
                case PARAMETERS -> target.setParameterBlock(a, b, (ShaderParameterBlock) resource);
                case DRAW -> target.draw(a, b, c, d);
                case INDEXED -> target.drawIndexed(a, b, c, d, e);
            }
        }

    }

    // Reuse the high-water mark while moving the live player. Never retain a stale binding.
    private static final class Stream {
        final ArrayList<Command> list = new ArrayList<>();
        int count;
        boolean captured;

        void add(Op op, Object resource, int a, int b, int c, int d, int e) {
            if (count == list.size()) list.add(new Command());
            var item = list.get(count++);
            item.op = op;
            item.resource = resource;
            item.a = a;
            item.b = b;
            item.c = c;
            item.d = d;
            item.e = e;
        }

        void clear() {
            for (int i = 0; i < count; i++) list.get(i).resource = null;
            count = 0;
            captured = false;
        }

    }

    private final Stream[] streams = new Stream[Stage.values().length];
    private Stream commands;
    private boolean geometry;
    private final Wireframe selection;
    private final UnaryOperator<RenderPipeline> meshPath;
    private RenderPass pass;
    private Buffer identity;
    private boolean record;

    public PlayerDraws(Wireframe selection, UnaryOperator<RenderPipeline> meshPath) {
        this.selection = selection;
        this.meshPath = meshPath;
        for (int i = 0; i < streams.length; i++) streams[i] = new Stream();
    }

    /** Collect a selection for the observer without rasterizing a second image. */
    public RenderPass record(Stage stage, Buffer identity) {
        return begin(stage, null, identity);
    }

    /** A non-null player pass also receives the commands for the inset. End each stage before replay. */
    public RenderPass begin(Stage stage, RenderPass player, Buffer identity) {
        if (commands != null) throw new IllegalStateException("Overlapping player passes");
        if (streams[stage.ordinal()].captured) throw new IllegalStateException("Repeated capture of " + stage);
        commands = streams[stage.ordinal()];
        commands.captured = true;
        geometry = stage != Stage.RELIEF;
        pass = player;
        this.identity = identity;
        record = false;
        return this;
    }

    /** Bind dynamic screen-space inputs directly on the active pass, outside the captured stream. */
    public RenderPass target() {
        if (pass == null) throw new IllegalStateException("No player pass");
        return pass;
    }

    public boolean captured(Stage stage) {
        return streams[stage.ordinal()].captured;
    }

    /** Borrow the new target. The caller prepares the view uniforms and ends the pass. */
    public void replay(Stage stage, RenderPass target) {
        var stream = streams[stage.ordinal()];
        if (commands != null || !stream.captured) throw new IllegalStateException("No completed " + stage + " capture");
        for (int i = 0; i < stream.count; i++) stream.list.get(i).replay(target);
    }

    public void clear() {
        if (commands != null) throw new IllegalStateException("Player capture still active");
        for (var stream : streams) stream.clear();
    }

    @Override
    public void setPipeline(RenderPipeline pipeline) {
        if (pass != null) pass.setPipeline(pipeline);
        commands.add(Op.PIPELINE, pipeline, 0, 0, 0, 0, 0);
        var path = geometry ? meshPath.apply(pipeline) : null;
        record = path != null;
        if (record) {
            selection.setPipeline(path);
            // Non-instanced world vertices share the inspector's instanced shader.
            selection.setVertexBuffer(1, identity);
        }
    }

    @Override
    public void setVertexBuffer(Buffer buffer) {
        if (pass != null) pass.setVertexBuffer(buffer);
        commands.add(Op.VERTICES, buffer, 0, 0, 0, 0, 0);
        selection.setVertexBuffer(buffer);
    }

    @Override
    public void setVertexBuffer(int slot, Buffer buffer) {
        if (pass != null) pass.setVertexBuffer(slot, buffer);
        commands.add(Op.STREAM, buffer, slot, 0, 0, 0, 0);
        selection.setVertexBuffer(slot, buffer);
    }

    @Override
    public void setIndexBuffer(Buffer buffer) {
        if (pass != null) pass.setIndexBuffer(buffer);
        commands.add(Op.INDICES, buffer, 0, 0, 0, 0, 0);
        selection.setIndexBuffer(buffer);
    }

    @Override
    public void drawIndexed(int count, int copies, int first, int baseVertex, int firstInstance) {
        if (pass != null) pass.drawIndexed(count, copies, first, baseVertex, firstInstance);
        commands.add(Op.INDEXED, null, count, copies, first, baseVertex, firstInstance);
        if (record) selection.drawIndexed(count, copies, first, baseVertex, firstInstance);
    }

    @Override
    public void terrainRange(int original, int submitted) {
        if (record) selection.terrainRange(original, submitted);
    }

    @Override
    public void indexedTerrain(Buffer buffer, ByteBuffer indices, int count, int first, int level) {
        if (pass != null) pass.drawIndexed(count, 1, first, 0, 0);
        commands.add(Op.INDEXED, null, count, 1, first, 0, 0);
        if (record) selection.indexedTerrain(buffer, indices, count, first, level);
    }

    @Override
    public void directTriangles(int count, int first, int level) {
        if (pass != null) pass.draw(count, 1, first, 0);
        commands.add(Op.DRAW, null, count, 1, first, 0, 0);
        if (record) selection.directTriangles(count, first, level);
    }

    @Override
    public void draw(int count, int copies, int first, int firstInstance) {
        // Sky, screen triangles, particles and procedural effects have no scenery page.
        if (pass != null) pass.draw(count, copies, first, firstInstance);
        commands.add(Op.DRAW, null, count, copies, first, firstInstance, 0);
    }

    @Override
    public void setTexture(int slot, Texture texture) {
        if (pass != null) pass.setTexture(slot, texture);
        commands.add(Op.TEXTURE, texture, slot, 0, 0, 0, 0);
    }

    @Override
    public void setTextureBinding(int group, int binding, Texture texture) {
        if (pass != null) pass.setTextureBinding(group, binding, texture);
        commands.add(Op.SAMPLE, texture, group, binding, 0, 0, 0);
    }

    @Override
    public void setParameterBlock(int group, int binding, ShaderParameterBlock block) {
        if (pass != null) pass.setParameterBlock(group, binding, block);
        commands.add(Op.PARAMETERS, block, group, binding, 0, 0, 0);
    }

    @Override
    public void setScissor(int x, int y, int width, int height) {
        // The player's window scissor is invalid from another position or after rotation.
        if (pass != null) pass.setScissor(x, y, width, height);
    }

    @Override
    public RenderPassCompatibility compatibility() {
        return target().compatibility();
    }

    @Override
    public ProviderId providerId() {
        return target().providerId();
    }

    @Override
    public <T> T as() {
        return target().as();
    }

    @Override
    public void end() {
        try {
            if (pass != null) pass.end();
        } finally {
            commands = null;
            pass = null;
            identity = null;
        }
    }

}
