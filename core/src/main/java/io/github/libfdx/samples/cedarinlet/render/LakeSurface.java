package io.github.libfdx.samples.cedarinlet.render;

import io.github.libfdx.core.Disposable;
import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.buffer.BufferDescriptor;
import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.g3d.culling.FrustumCuller3D;
import io.github.libfdx.graphics.pass.RenderPass;
import io.github.libfdx.graphics.texture.Texture;
import io.github.libfdx.graphics.texture.TextureDescriptor;
import io.github.libfdx.graphics.texture.TextureFilter;
import io.github.libfdx.graphics.water.WaterPatchGrid;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.math.spatial.BoundingBox;
import io.github.libfdx.samples.cedarinlet.boating.BeachSurf;
import io.github.libfdx.samples.cedarinlet.boating.LakeWaves;
import io.github.libfdx.samples.cedarinlet.world.BasinVisibility;
import io.github.libfdx.samples.cedarinlet.world.LakeFootprint;
import io.github.libfdx.samples.cedarinlet.world.SceneryMesh;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import static io.github.libfdx.samples.cedarinlet.world.SceneryMesh.*;

/** Visible water patches in at most two instanced draws, displaced grid and flat interior. */
public final class LakeSurface implements Disposable, WaterPatchGrid.Visitor {
    private static final int GRID = 8;
    private static final float ALTITUDE_SCALE = .53f;
    private static final int FLAT_PATCH = LakeWaves.FLAT_SPACING * GRID;
    private static final int START = -(1 << (LakeFootprint.ROOT - 1));
    static final WaterPatchGrid PATCHES = new WaterPatchGrid(GRID, LakeFootprint.ROOT, 4, 1, START, START);
    private static final int MAX_PATCHES = PATCHES.capacity(splitFactor(false));
    private static final int STRIDE = 6 * Float.BYTES;

    /** Separate instance streams work on providers where firstInstance must be zero. */
    private static final class Batch {
        final ByteBuffer data = ByteBuffer.allocateDirect(MAX_PATCHES * STRIDE).order(ByteOrder.nativeOrder());
        final SceneryMesh.Indexed mesh;
        final Buffer instances;
        int count;

        Batch(GraphicsDevice device, SceneryMesh builder, boolean flat) {
            int start = builder.count();
            Point up = p(0, 1, 0);
            WaterPatchGrid.Vertex emit = (x, z, u, v) -> builder.vertex(p(x, 0, z), up, u, v, WATER, WHITE);
            if (flat) PATCHES.flatTriangles(emit);
            else PATCHES.triangles(emit);
            mesh = builder.extract(device, start);
            try {
                String label = flat ? "Flat lake patches" : "Lake patches";
                instances = device.createBuffer(BufferDescriptor.vertex(label, data.capacity()));
            } catch (RuntimeException error) {
                mesh.dispose();
                throw error;
            }
        }

        void upload(GraphicsDevice device) {
            count = data.position() / STRIDE;
            if (count != 0) device.writeBuffer(instances, data.flip());
        }

        void draw(RenderPass pass) {
            if (count != 0) mesh.draw(pass, instances, count);
        }

        void dispose() {
            instances.dispose();
            mesh.dispose();
        }

    }

    private final FrustumCuller3D frustum = new FrustumCuller3D();
    private final BoundingBox bounds = BoundingBox.of(Vector3.of(0, 0, 0), Vector3.of(0, 0, 0));
    private final LakeFootprint footprint;
    private final Batch waves, flat;
    private final Texture heights;
    private float eyeX, eyeZ, altitude, split;
    private int horizonRevision;
    private boolean testedStructures;
    private BasinVisibility basin;
    private final float[] view = new float[16], preparedView = new float[16];
    private boolean prepared, nearBank;
    private float washRadiusSquared;

    public LakeSurface(GraphicsDevice device, SceneryMesh builder, LakeFootprint footprint, ByteBuffer survey) {
        int size = LakeFootprint.SIZE;
        this.footprint = footprint;
        waves = new Batch(device, builder, false);
        try {
            flat = new Batch(device, builder, true);
            try {
                heights = device.createTexture(TextureDescriptor.rgba8("Lake shoreline heights", size, size)
                        .filter(TextureFilter.LINEAR));
                try {
                    device.writeTexture(heights, survey);
                } catch (RuntimeException error) {
                    heights.dispose();
                    throw error;
                }
            } catch (RuntimeException error) {
                flat.dispose();
                throw error;
            }
        } catch (RuntimeException error) {
            waves.dispose();
            throw error;
        }
    }

    private static float splitFactor(boolean economical) {
        return economical ? 2.08f : 2.75f;
    }

    /** Squared horizontal range containing every patch that can displace the waterline. */
    public static float displacedRadiusSquared(float eyeY, boolean economical) {
        // Every finer patch descends from a split FLAT_PATCH. Bound its farthest
        // corner using the same nearest-point test as collect, before frustum culling.
        float altitude = Math.abs(eyeY) * ALTITUDE_SCALE;
        float splitRange = splitFactor(economical) * FLAT_PATCH;
        if (altitude >= splitRange) return 0;
        float radius = (float) Math.sqrt(splitRange * splitRange - altitude * altitude) + 1.415f * FLAT_PATCH;
        return radius * radius;
    }

    /** Select before requesting the reflection, fish and water passes. */
    public boolean prepare(GraphicsDevice device, Camera camera, boolean economical) {
        return prepare(device, camera, economical, null);
    }

    /** The optional terrain horizon must describe this player eye, never the debug observer. */
    public boolean prepare(GraphicsDevice device, Camera camera, boolean economical, BasinVisibility horizon) {
        int revision = horizon == null ? 0 : horizon.revision();
        camera.combined().copyValues(view, 0);
        var eye = camera.position();
        float height = Math.abs(eye.y()) * ALTITUDE_SCALE;
        boolean structures = horizon != null && horizon.hasOccluders();
        if (prepared && testedStructures == structures && basin == horizon && horizonRevision == revision && split == splitFactor(economical)
                && eyeX == eye.x() && eyeZ == eye.z() && altitude == height && Arrays.equals(view, preparedView))
            return waves.count + flat.count != 0;
        prepared = false;
        basin = horizon;
        horizonRevision = revision;
        testedStructures = structures;
        frustum.update(camera);
        eyeX = eye.x();
        eyeZ = eye.z();
        altitude = height;
        // Extend the same continuous grid merge to the last few centimetres
        // as the near plane contracts. A normal .18 m plane leaves it closed.
        float filmAltitude = Math.max(altitude, 32 * (camera.near() - .09f));
        split = splitFactor(economical);
        nearBank = false;
        float clearance = Math.max(0, Math.abs(eye.y()) - LakeWaves.SURFACE_BOUND);
        washRadiusSquared = (float) (BeachSurf.SHEET_RANGE * BeachSurf.SHEET_RANGE) - clearance * clearance;
        waves.data.clear();
        flat.data.clear();
        PATCHES.select(eyeX, eyeZ, altitude, filmAltitude, split, this);
        waves.upload(device);
        flat.upload(device);
        System.arraycopy(view, 0, preparedView, 0, view.length);
        prepared = true;
        return waves.count + flat.count != 0;
    }

    @Override
    public int coverage(float x, float z, int level) {
        return footprint.coverage((int) x, (int) z, level);
    }

    @Override
    public boolean visible(float x, float z, float size) {
        bounds.min().set(x, -LakeWaves.SURFACE_BOUND, z);
        bounds.max().set(x + size, LakeWaves.SURFACE_BOUND, z + size);
        return frustum.isVisible(bounds, null) && (basin == null
                || !basin.hidden(bounds, false) && (!testedStructures || !basin.behindStructure(bounds)));
    }

    @Override
    public void patch(float x, float z, float spacing, float height, float split, int coverage, float distanceSquared) {
        if (coverage == LakeFootprint.BANK && distanceSquared < washRadiusSquared) nearBank = true;
        // Merging only increases spacing. Every vertex in this batch, including
        // its boundary shared with a finer grid, takes waveSurface's planar path.
        var data = spacing >= LakeWaves.FLAT_SPACING ? flat.data : waves.data;
        data.putFloat(x).putFloat(spacing).putFloat(z).putFloat(height);
        data.putFloat(split).putFloat(coverage == LakeFootprint.OPEN ? 0 : 1);
    }

    /** Whether a visible bank patch can blend with the live terrain in the last prepared view. */
    public boolean nearBank() {
        return nearBank;
    }

    /** Shared by the water, refracted fish and wireframe vertex paths. Borrowed until disposal. */
    public Texture survey() {
        return heights;
    }

    /** Read only when entering the inspector. Spacing is the nominal grid pitch before vertex merging. */
    public String patchSpacing() {
        int count = waves.count + flat.count;
        if (count == 0) return "No patches";
        float min = Float.POSITIVE_INFINITY, max = 0;
        for (int i = 0; i < count; i++) {
            float pitch = i < waves.count ? waves.data.getFloat(STRIDE * i + 4)
                    : flat.data.getFloat(STRIDE * (i - waves.count) + 4);
            min = Math.min(min, pitch);
            max = Math.max(max, pitch);
        }
        return pitch(min) + " to " + pitch(max);
    }

    private static String pitch(float value) {
        return value < 1 ? Math.round(value * 1000) + " mm" : Math.round(value) + " m";
    }

    public void draw(RenderPass pass) {
        pass.setTextureBinding(1, 20, heights);
        waves.draw(pass);
        flat.draw(pass);
    }

    @Override
    public boolean isDisposed() {
        return waves.mesh.isDisposed();
    }

    @Override
    public void dispose() {
        waves.dispose();
        flat.dispose();
        heights.dispose();
    }

}
