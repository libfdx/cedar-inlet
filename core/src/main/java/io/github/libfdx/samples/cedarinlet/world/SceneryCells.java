package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.core.Disposable;
import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.buffer.BufferDescriptor;
import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import io.github.libfdx.graphics.g3d.culling.FrustumCuller3D;
import io.github.libfdx.graphics.g3d.lod.InstanceLodView;
import io.github.libfdx.graphics.pass.RenderPass;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.math.spatial.BoundingBox;
import io.github.libfdx.samples.cedarinlet.render.Backdrop;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.BitSet;

public final class SceneryCells implements Disposable {
    private static final InstanceLodView.ScreenError DETAIL = new InstanceLodView.ScreenError(1.35, 1.65);
    private static final InstanceLodView.ScreenError DISTANT = new InstanceLodView.ScreenError(.75, .95);
    private static final int LEVELS = 3;

    /** Optional camera-pass diagnostic for the same terrain cells before and after LOD selection. */
    public interface TerrainInspection {
        void terrainRange(int originalTriangles, int submittedTriangles);

        void directTriangles(int count, int first, int level);

        void indexedTerrain(Buffer buffer, ByteBuffer indices, int count, int first, int level);

    }

    // A whole number of triangles, addressable by unsigned 16-bit indices on every provider.
    private static final int PAGE_VERTICES = 65535;
    private SceneryMesh.Indexed[] pages;
    private Buffer[] direct;
    private int lastElements;
    private int[] sections;
    private int sectionLevels;
    private byte[] cellPlanes;
    private ArrayList<Section> parts;
    private final BoundingBox sectionBounds = BoundingBox.of(Vector3.of(0, 0, 0), Vector3.of(0, 0, 0));
    private Camera clipCamera;
    private double cornerSine;
    private boolean clipReflection;
    private BitSet[] treesByCell;
    private int[] packedTreeIds;
    private SceneryMesh.Packed[] pending;
    private int uploaded;
    private SceneryLod[] reduced;
    private float[] errors;
    private float[] coarseErrors;
    private int[] savings;
    private byte[][] distantCells;
    private float nearRange;
    private int origin;
    public BasinVisibility basin;
    private boolean mountainTiles;
    private boolean testTerrain;
    private int blockers;
    private byte[] sectionBlockers;
    private final BasinVisibility.VisibilityCache horizon = new BasinVisibility.VisibilityCache();
    private boolean disposed;
    // Store one compact bound per section, including on the browser. Derive the
    // reflected box in scratch storage only while testing a section.
    private record Section(int start, int end, int tree, float x0, float y0, float z0, float x1, float y1, float z1) {}

    private record Cell(int start, int end, BoundingBox bounds, BoundingBox reflected) {
        Cell(int start, int end, BoundingBox bounds) {
            this(start, end, bounds, BoundingBox.of(
                    Vector3.of(bounds.min().x(), -bounds.max().y(), bounds.min().z()),
                    Vector3.of(bounds.max().x(), -bounds.min().y(), bounds.max().z())));
        }

    }

    /** The basin tiles can contain a visible summit above a completely hidden valley. */
    void mountainOcclusion() {
        mountainTiles = true;
        horizon.trackHeights();
    }

    // Sparse basin tiles and the lake bed have long triangles. Even one such triangle
    // can keep the box of a neighbouring ridge visible. Share the packed index streams
    // across levels and retain only positions, without normals or material attributes.
    private static final class TerrainPage {
        final float[] xyz;
        final ByteBuffer[] indices;

        TerrainPage(SceneryMesh.Packed source) {
            var vertices = source.vertices();
            xyz = new float[3 * (vertices.limit() / SceneryMesh.VERTEX_BYTES)];
            for (int i = 0, at = 0; i < xyz.length; i += 3, at += SceneryMesh.VERTEX_BYTES) {
                xyz[i] = vertices.getFloat(at);
                xyz[i + 1] = vertices.getFloat(at + 4);
                xyz[i + 2] = vertices.getFloat(at + 8);
            }
            indices = new ByteBuffer[]{source.triangles(), source.distant(), source.coarse()};
            for (int i = 0; i < indices.length; i++)
                if (indices[i] != null) indices[i] = indices[i].duplicate().order(ByteOrder.nativeOrder());
        }

    }

    private TerrainBatch[] batches;
    private TerrainBatch gathering;

    private int stream(boolean reflected, int layer) {
        return (reflected ? 2 : 0) + (layer > 0 ? 1 : 0);
    }

    /** Gather the player or reflection selection once before drawing a layer. */
    public void prepareTerrain(GraphicsDevice device, Camera camera, boolean reflected, float x, float z,
                               int layer, float liveRadius, float focal) {
        if (terrainPages == null || direct != null) return;
        if (batches == null) batches = new TerrainBatch[4];
        int slot = stream(reflected, layer);
        if (batches[slot] == null) batches[slot] = new TerrainBatch();
        gathering = batches[slot];
        try {
            gathering.begin();
            drawLayer(null, camera, reflected, x, z, layer, liveRadius, focal);
            gathering.upload(device);
        } finally {
            gathering = null;
        }
    }

    /** Replay a prepared index stream. Non-indexed devices use the same selection on expanded pages. */
    public void drawTerrain(RenderPass pass, Camera camera, boolean reflected, float x, float z,
                            int layer, float liveRadius, float focal) {
        if (terrainPages == null || direct != null) {
            drawLayer(pass, camera, reflected, x, z, layer, liveRadius, focal);
            return;
        }
        lastElements = batches[stream(reflected, layer)].draw(pass, pages, LEVELS);
    }

    private TerrainPage[] terrainPages;
    private int[] vertexPlanes;
    // Six bits each for the active planes and vertex result, the rest for the page stamp.
    private static final int NEXT_PAGE = 1 << 12;
    private int planeStamp;
    private int sectionPlanes;

    private int vertexMask(float[] xyz, int vertex) {
        int saved = vertexPlanes[vertex];
        // Include the tested planes in the tag since adjacent sections share vertices.
        int tag = planeStamp | (sectionPlanes << 6);
        if ((saved & ~FrustumCuller3D.ALL_PLANES) != tag) {
            int i = vertex * 3;
            saved = tag | view.outsidePlanes(xyz[i], clipReflection ? -xyz[i + 1] : xyz[i + 1], xyz[i + 2], .22, sectionPlanes);
            vertexPlanes[vertex] = saved;
        }
        return saved & FrustumCuller3D.ALL_PLANES;
    }

    private boolean outsideTriangle(TerrainPage page, ByteBuffer indices, int i) {
        int bits = vertexMask(page.xyz, Short.toUnsignedInt(indices.getShort(i * 2)));
        if (bits == 0) return false;
        bits &= vertexMask(page.xyz, Short.toUnsignedInt(indices.getShort(i * 2 + 2)));
        return bits != 0 && (bits & vertexMask(page.xyz, Short.toUnsignedInt(indices.getShort(i * 2 + 4)))) != 0;
    }

    private static final int STRIDE = SceneryMesh.FLOATS * 3;
    private final ArrayList<Cell> cells = new ArrayList<>();
    private final ArrayList<Cell> strips = new ArrayList<>();
    private final FrustumCuller3D view = new FrustumCuller3D();

    SceneryCells(float[] data, int begin, int end, int metres) {
        this(data, begin, end, metres, OpeningBudget.UNLIMITED);
    }

    SceneryCells(float[] data, int begin, int end, int metres, OpeningBudget budget) {
        this(data, begin, end, metres, budget, false, null);
    }

    SceneryCells(float[] data, int begin, int end, int metres, OpeningBudget budget, boolean trees, int[] treeIds) {
        if (end == begin) return;
        float minY = Float.POSITIVE_INFINITY, maxY = -minY;
        float minX = Float.POSITIVE_INFINITY, minZ = minX, maxX = -minX, maxZ = -minX;
        for (int i = begin * SceneryMesh.FLOATS;
                i < end * SceneryMesh.FLOATS;
                i += SceneryMesh.FLOATS) {
            if ((i & 131071) == 0) budget.checkpoint();
            if (trees) {
                minY = Math.min(minY, data[i + 1]);
                maxY = Math.max(maxY, data[i + 1]);
            }
            minX = Math.min(minX, data[i]);
            minZ = Math.min(minZ, data[i + 2]);
            maxX = Math.max(maxX, data[i]);
            maxZ = Math.max(maxZ, data[i + 2]);
        }
        int columns = 1 + (int) ((maxX - minX) / metres), rows = 1 + (int) ((maxZ - minZ) / metres);
        // A low camera can see the foot of a fir without seeing its entire crown.
        // Taller bands keep draw counts manageable. Keep rows contiguous within
        // each band so adjacent visible cells can share one indexed draw.
        int bandHeight = 2 * metres;
        int bands = trees ? 1 + (int) ((maxY - minY) / bandHeight) : 1;
        int[] stops = new int[columns * rows * bands],
                dest = new int[stops.length],
                keys = new int[(end - begin) / 3];
        if (treeIds != null) treesByCell = new BitSet[stops.length];
        for (int i = 0; i < keys.length; i++) {
            if ((i & 16383) == 0) budget.checkpoint();
            int a = begin * SceneryMesh.FLOATS + i * STRIDE,
                    b = a + SceneryMesh.FLOATS,
                    c = b + SceneryMesh.FLOATS;
            double x = (data[a] + (double) data[b] + data[c]) / 3.,
                    z = (data[a + 2] + (double) data[b + 2] + data[c + 2]) / 3.;
            keys[i] =
                    Math.clamp((int) ((x - minX) / metres), 0, columns - 1)
                            + columns * Math.clamp((int) ((z - minZ) / metres), 0, rows - 1);
            if (trees) {
                double y = (data[a + 1] + (double) data[b + 1] + data[c + 1]) / 3.;
                keys[i] += columns * rows * Math.clamp((int) ((y - minY) / bandHeight), 0, bands - 1);
            }
            if (treeIds != null) {
                int cell = keys[i];
                if (treesByCell[cell] == null) treesByCell[cell] = new BitSet();
                treesByCell[cell].set(treeIds[begin / 3 + i]);
            }
            stops[keys[i]]++;
        }
        for (int i = 0, sum = 0; i < stops.length; i++) {
            dest[i] = sum;
            sum += stops[i];
            stops[i] = sum;
        }
        // Keep adjacent source triangles adjacent in each cell so the GPU can reuse vertices.
        int[] source = new int[keys.length];
        for (int i = 0; i < keys.length; i++) source[dest[keys[i]]++] = i;
        if (treeIds != null) {
            // Reuse the sort keys until the final ordered ranges take ownership of the IDs.
            packedTreeIds = keys;
            for (int i = 0; i < source.length; i++) keys[i] = treeIds[begin / 3 + source[i]];
        }
        float[] temp = new float[STRIDE];
        int moved = 0;
        // Follow inverse cycles. Move each triangle once, including a cycle that covers most
        // of the mesh. The browser must be able to yield in the middle of that cycle.
        for (int i = 0; i < source.length; i++) {
            if (source[i] == i) continue;
            int base = begin * SceneryMesh.FLOATS;
            System.arraycopy(data, base + i * STRIDE, temp, 0, STRIDE);
            int current = i;
            while (source[current] != i) {
                if ((moved++ & 4095) == 0) budget.checkpoint();
                int next = source[current];
                System.arraycopy(data, base + next * STRIDE, data, base + current * STRIDE, STRIDE);
                source[current] = current;
                current = next;
            }
            System.arraycopy(temp, 0, data, base + current * STRIDE, STRIDE);
            source[current] = current;
        }
        for (int cell = 0; cell < stops.length; cell++) {
            if ((cell & 127) == 0) budget.checkpoint();
            int cellBegin = cell == 0 ? 0 : stops[cell - 1];
            if (cellBegin == stops[cell]) continue;
            int first = begin + 3 * cellBegin, last = begin + 3 * stops[cell];
            if (treeIds != null) treesByCell[cells.size()] = treesByCell[cell];
            addCell(data, first, last, trees);
        }
        buildStrips();
    }

    // Glazing can have more than one translucent layer along a ray. Preserve the
    // authored blend order when culling groups of panes in the shared vertex stream.
    SceneryCells(float[] data, int begin, int end) {
        // One quad or two adjacent fanlight triangles. Neighbouring visible panes
        // merge into a single draw without connecting unrelated window openings.
        for (int i = begin; i < end; i += 6) addCell(data, i, Math.min(i + 6, end), false);
        buildStrips();
    }

    // Match decodeSurface in shore.wgsl for both parent and child bounds. The
    // GLB contains a closed door. A quarter turn moves a point by at most sqrt(2)
    // times its distance to the hinge. Snow also pushes out the concrete apron.
    private static float horizontalMargin(int material, float x, float z) {
        if (material >= 90 && material <= 92) {
            var hinge = ShoreWalk.HINGE;
            return (float) (Math.sqrt(2) * Math.hypot(x - hinge.x(), z - hinge.z()));
        }
        return material == 53 ? .41f : 0;
    }

    private static float windMargin(float u) {
        return (float) Math.floor((u + 2) / 16) / 128f;
    }

    private void addCell(float[] data, int first, int last, boolean trees) {
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = -x0, y1 = -x0, z1 = -x0;
        float padding = .12f;
        for (int i = first * SceneryMesh.FLOATS;
                i < last * SceneryMesh.FLOATS;
                i += SceneryMesh.FLOATS) {
            // rigTree stores the maximum horizontal wind displacement in the U band.
            if (trees) padding = Math.max(padding, windMargin(data[i + 6]));
            float margin = horizontalMargin((int) data[i + 8], data[i], data[i + 2]);
            x0 = Math.min(x0, data[i] - margin);
            x1 = Math.max(x1, data[i] + margin);
            y0 = Math.min(y0, data[i + 1]);
            y1 = Math.max(y1, data[i + 1]);
            z0 = Math.min(z0, data[i + 2] - margin);
            z1 = Math.max(z1, data[i + 2] + margin);
        }
        cells.add(
                new Cell(
                        first,
                        last,
                        BoundingBox.of(
                                Vector3.of(x0 - padding, y0 - .12f, z0 - padding),
                                Vector3.of(x1 + padding, y1 + .12f, z1 + padding))));
    }

    private void buildStrips() {
        horizon.reserve(cells.size());
        // Reject a strip before visiting its cells, preserving contiguous index ranges.
        for (int first = 0; first < cells.size(); first += 16) {
            int last = Math.min(cells.size(), first + 16);
            float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = -x0, y1 = -x0, z1 = -x0;
            for (int i = first; i < last; i++) {
                var box = cells.get(i).bounds;
                x0 = Math.min(x0, box.min().x()); x1 = Math.max(x1, box.max().x());
                y0 = Math.min(y0, box.min().y()); y1 = Math.max(y1, box.max().y());
                z0 = Math.min(z0, box.min().z()); z1 = Math.max(z1, box.max().z());
            }
            strips.add(new Cell(first, last, BoundingBox.of(Vector3.of(x0, y0, z0), Vector3.of(x1, y1, z1))));
        }
    }

    /** Lower bound on distance to the mesh, capped at limit. Independent of camera orientation. */
    public float clearance(Camera camera, float limit) {
        double closest = (double) limit * limit;
        for (int i = 0; i < strips.size() && closest > 0; i++) {
            Cell strip = strips.get(i);
            if (distanceSquared(strip.bounds, camera, false) >= closest) continue;
            for (int j = strip.start; j < strip.end; j++) {
                closest = Math.min(closest, distanceSquared(cells.get(j).bounds, camera, false));
            }
        }
        return (float) Math.sqrt(closest);
    }

    public void extract(GraphicsDevice device, SceneryMesh mesh, int begin) {
        extract(device, mesh, begin, 0);
    }

    public void extract(GraphicsDevice device, SceneryMesh mesh, int begin, float spacing) {
        extract(device, mesh, begin, spacing, 18);
    }

    public void extract(GraphicsDevice device, SceneryMesh mesh, int begin, float spacing, float minDistance) {
        extract(device, mesh, begin, spacing, minDistance, null);
    }

    public void extract(GraphicsDevice device, SceneryMesh mesh, int begin, float spacing, float minDistance, LakeTerrain terrain) {
        pack(mesh, begin, spacing, minDistance, terrain);
        while (!uploadPage(device)) {
            // Synchronous callers need the entire mesh before returning.
        }
    }

    void pack(SceneryMesh mesh, int begin, float spacing, float minDistance, LakeTerrain terrain) {
        pack(mesh, begin, spacing, minDistance, terrain, terrain == null ? 0 : 1);
    }

    void pack(SceneryMesh mesh, int begin, float spacing, float minDistance, LakeTerrain terrain, int coarseShift) {
        origin = begin;
        int length = mesh.count() - begin;
        pages = new SceneryMesh.Indexed[(length + PAGE_VERTICES - 1) / PAGE_VERTICES];
        pending = new SceneryMesh.Packed[pages.length];
        int[] ends = new int[cells.size()];
        if (spacing > 0) {
            for (int i = 0; i < ends.length; i++) ends[i] = cells.get(i).end;
            errors = new float[ends.length];
            if (coarseShift > 0) {
                coarseErrors = new float[ends.length];
                savings = new int[2 * ends.length];
            }
            distantCells = new byte[2][ends.length];
            reduced = new SceneryLod[pages.length];
            nearRange = minDistance;
        }
        // Extracting a suffix releases its slots in the builder for the next part of the scene.
        for (int i = pages.length - 1; i >= 0; i--) {
            SceneryLod lod = reduced == null ? null : new SceneryLod(spacing, ends, errors);
            if (lod != null && coarseErrors != null) {
                lod.terrain = terrain;
                lod.coarseShift = coarseShift;
                lod.coarse = new SceneryLod(spacing, ends, coarseErrors);
                lod.savings = savings;
            }
            pending[i] = mesh.pack(begin + i * PAGE_VERTICES, lod, 0);
            if (reduced != null) reduced[i] = lod;
        }
    }

    // Preserve the parent cell's LOD, seams and visibility history. Each reduced
    // page has its own index order and offsets, so partition it independently.
    void subdivide(int divisions, OpeningBudget budget) {
        subdivide(divisions, 1, false, budget);
    }

    void subdivide(int divisions, int heightBands, boolean allLevels, OpeningBudget budget) {
        sectionLevels = allLevels && reduced != null ? (coarseErrors != null ? LEVELS : 2) : 1;
        if (sectionLevels > 1) {
            terrainPages = new TerrainPage[pending.length];
            vertexPlanes = new int[PAGE_VERTICES];
            for (int i = 0; i < pending.length; i++) {
                budget.checkpoint();
                terrainPages[i] = new TerrainPage(pending[i]);
            }
        }
        sections = new int[sectionLevels * cells.size() + 1];
        cellPlanes = new byte[cells.size()];
        parts = new ArrayList<>();
        int[] bins = new int[4 * divisions * divisions * heightBands];
        int[] keys = new int[PAGE_VERTICES / 3];
        short[] sorted = new short[PAGE_VERTICES];
        for (int i = 0; i < cells.size(); i++) {
            Cell cell = cells.get(i);
            for (int level = 0; level < sectionLevels; level++) {
                for (int first = cell.start; first < cell.end;) {
                    budget.checkpoint();
                    int page = (first - origin) / PAGE_VERTICES;
                    int base = origin + page * PAGE_VERTICES;
                    int end = Math.min(cell.end, base + PAGE_VERTICES);
                    var source = pending[page];
                    var lod = level == 0 ? null : level == 1 ? reduced[page] : reduced[page].coarse;
                    int start = lod == null ? first - base : lod.offset(i);
                    int stop = lod == null ? end - base : lod.offset(i + 1);
                    if (stop > start) {
                        var indices = level == 0 ? source.triangles() : level == 1 ? source.distant() : source.coarse();
                        int triangles = (stop - start) / 3;
                        // Sparse alpine tiles have only a few triangles per square.
                        // Avoid creating a separate range for each face at each LOD.
                        int grid = Math.min(divisions, triangles < 128 ? 4 : triangles < 512 ? 8 : 16);
                        int bands = allLevels && triangles < 128 ? 1 : heightBands;
                        subdividePage(cell, source.vertices(), indices, base, start, stop - start,
                                grid, bands, bins, keys, sorted);
                    }
                    first = end;
                }
                sections[i * sectionLevels + level + 1] = parts.size();
            }
        }
    }

    private void subdividePage(Cell cell, ByteBuffer vertices, ByteBuffer indices, int base, int at, int length,
            int divisions, int heightBands, int[] bins, int[] keys, short[] sorted) {
        var lo = cell.bounds.min();
        var hi = cell.bounds.max();
        float sx = divisions / (hi.x() - lo.x()), sz = divisions / (hi.z() - lo.z());
        // Don't group the floor, furniture and roof into a single vertical column.
        int bands = Math.clamp((int) ((hi.y() - lo.y()) * 2), 1, heightBands);
        float sy = bands / (hi.y() - lo.y());
        int size = 4 * divisions * divisions * bands;
        java.util.Arrays.fill(bins, 0, size, 0);
        for (int i = 0; i < length; i += 3) {
            float x = 0, y = 0, z = 0;
            float x0 = Float.POSITIVE_INFINITY, z0 = x0, x1 = -x0, z1 = -x0;
            for (int j = 0; j < 3; j++) {
                int v = Short.toUnsignedInt(indices.getShort(2 * (at + i + j))) * SceneryMesh.VERTEX_BYTES;
                float px = vertices.getFloat(v), pz = vertices.getFloat(v + 8);
                x += px;
                y += vertices.getFloat(v + 4);
                z += pz;
                x0 = Math.min(x0, px);
                z0 = Math.min(z0, pz);
                x1 = Math.max(x1, px);
                z1 = Math.max(z1, pz);
            }
            int key = Math.clamp((int) ((x / 3 - lo.x()) * sx), 0, divisions - 1)
                    + divisions * Math.clamp((int) ((z / 3 - lo.z()) * sz), 0, divisions - 1);
            // Keep long beams separate from crossed beams and nearby details.
            if (sectionLevels == 1) {
                if ((x1 - x0) * sx > 1) key += divisions * divisions;
                if ((z1 - z0) * sz > 1) key += 2 * divisions * divisions;
            }
            key += 4 * divisions * divisions * Math.clamp((int) ((y / 3 - lo.y()) * sy), 0, bands - 1);
            keys[i / 3] = key;
            bins[key] += 3;
        }
        for (int i = 0, sum = 0; i < size; i++) {
            int count = bins[i];
            bins[i] = sum;
            sum += count;
        }
        for (int i = 0; i < length; i += 3) {
            int key = keys[i / 3];
            for (int j = 0; j < 3; j++) sorted[bins[key]++] = indices.getShort(2 * (at + i + j));
        }
        // The centroid only orders triangles. Bound all three vertices, including
        // long roof beams and slopes that extend outside their assigned square.
        int start = 0;
        for (int bin = 0; bin < size; bin++) {
            int stop = bins[bin];
            if (stop == start) continue;
            for (int i = start; i < stop; i++) indices.putShort(2 * (at + i), sorted[i]);
            addSection(vertices, indices, base, at + start, at + stop, -1);
            start = stop;
        }
    }

    // The alpha edge pass shares these indices. Split the author's order in place
    // without sorting overlapping sprays or combining different trees.
    void subdivideFoliage(OpeningBudget budget) {
        sectionLevels = 1;
        sections = new int[cells.size() + 1];
        cellPlanes = new byte[cells.size()];
        parts = new ArrayList<>();
        for (int i = 0; i < cells.size(); i++) {
            budget.checkpoint();
            Cell cell = cells.get(i);
            for (int start = cell.start; start < cell.end;) {
                int page = (start - origin) / PAGE_VERTICES;
                int base = origin + page * PAGE_VERTICES;
                int limit = Math.min(Math.min(start + 3 * 64, cell.end), base + PAGE_VERTICES);
                int end = limit, tree = -1;
                if (packedTreeIds != null) {
                    tree = packedTreeIds[(start - origin) / 3];
                    end = start + 3;
                    while (end < limit && packedTreeIds[(end - origin) / 3] == tree) end += 3;
                }
                var data = pending[page];
                addSection(data.vertices(), data.triangles(), base, start - base, end - base, tree);
                start = end;
            }
            sections[i + 1] = parts.size();
        }
        packedTreeIds = null;
    }

    private void addSection(ByteBuffer vertices, ByteBuffer indices, int base, int start, int stop, int tree) {
        float padding = .12f;
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, z0 = x0, x1 = -x0, y1 = -x0, z1 = -x0;
        for (int i = start; i < stop; i++) {
            int v = Short.toUnsignedInt(indices.getShort(2 * i)) * SceneryMesh.VERTEX_BYTES;
            if (tree >= 0) padding = Math.max(padding, windMargin(vertices.getFloat(v + 16)));
            float x = vertices.getFloat(v), y = vertices.getFloat(v + 4), z = vertices.getFloat(v + 8);
            float margin = horizontalMargin(Byte.toUnsignedInt(vertices.get(v + SceneryMesh.VERTEX_BYTES - 1)), x, z);
            x0 = Math.min(x0, x - margin);
            x1 = Math.max(x1, x + margin);
            y0 = Math.min(y0, y);
            y1 = Math.max(y1, y);
            z0 = Math.min(z0, z - margin);
            z1 = Math.max(z1, z + margin);
        }
        parts.add(new Section(base + start, base + stop, tree, x0 - padding, y0 - .12f, z0 - padding,
                x1 + padding, y1 + .12f, z1 + padding));
    }

    /** Upload one 16-bit page on the rendering thread. Publish only after the final page. */
    public boolean uploadPage(GraphicsDevice device) {
        return uploadPage(device, false, null);
    }

    /** Keep the first layer's source until its pixels have been checked. Never publish trial indices to wireframe. */
    public boolean uploadPage(GraphicsDevice device, boolean trial, ByteBuffer scratch) {
        if (uploaded < pages.length) {
            var source = pending[uploaded];
            if (scratch != null) {
                if (direct == null) direct = new Buffer[LEVELS * pages.length];
                int base = LEVELS * uploaded;
                direct[base] = expand(device, source.vertices(), source.triangles(), scratch);
                if (source.distant() != null && source.distant().hasRemaining())
                    direct[base + 1] = expand(device, source.vertices(), source.distant(), scratch);
                if (source.coarse() != null && source.coarse().hasRemaining())
                    direct[base + 2] = expand(device, source.vertices(), source.coarse(), scratch);
            } else {
                pages[uploaded] = trial ? source.upload(device, null) : source.upload(device);
            }
            if (!trial) pending[uploaded] = null;
            uploaded++;
        }
        if (uploaded < pages.length) return false;
        if (!trial) pending = null;
        return true;
    }

    /** A failed probe discards only its private GPU buffers. Retry from the original packed bytes. */
    public void finishTrial(boolean accepted) {
        if (pending == null || uploaded != pages.length || direct != null)
            throw new IllegalStateException("No complete indexed scenery trial");
        for (int i = 0; i < pages.length; i++) {
            var source = pending[i];
            var lod = source.lod();
            if (!accepted) {
                pages[i].dispose();
                pages[i] = null;
                if (lod != null) lod.release();
            } else if (source.inspection() != null) {
                source.inspection().register(pages[i].indices(), source.triangles(), source.level());
                if (lod != null && lod.indices != null)
                    source.inspection().register(lod.indices, source.distant(), 1);
                if (lod != null && lod.coarse != null && lod.coarse.indices != null)
                    source.inspection().register(lod.coarse.indices, source.coarse(), 2);
            }
        }
        if (accepted) pending = null;
        else uploaded = 0;
    }

    public static ByteBuffer expansionScratch() {
        return ByteBuffer.allocateDirect(PAGE_VERTICES * SceneryMesh.VERTEX_BYTES).order(ByteOrder.nativeOrder());
    }

    // Copy packed bytes verbatim, including normalized bytes that would be NaNs interpreted as floats.
    private static Buffer expand(GraphicsDevice device, ByteBuffer vertices, ByteBuffer indices, ByteBuffer scratch) {
        scratch.clear();
        for (int i = 0; i < indices.limit(); i += 2) {
            int offset = Short.toUnsignedInt(indices.getShort(i)) * SceneryMesh.VERTEX_BYTES;
            for (int j = 0; j < SceneryMesh.VERTEX_BYTES; j += 4) scratch.putInt(vertices.getInt(offset + j));
        }
        scratch.flip();
        Buffer buffer = device.createBuffer(BufferDescriptor.staticVertex("Direct scenery triangles", scratch.remaining()));
        try {
            device.writeBuffer(buffer, scratch);
            return buffer;
        } catch (RuntimeException | Error failure) {
            buffer.dispose();
            throw failure;
        }
    }

    /** Number of triangle vertices sent by the most recent camera or survey draw. */
    public int lastElements() {
        return lastElements;
    }

    // Resolve compatible levels across the frustum first. Skipping a hidden neighbour
    // earlier changes the chosen level and the hysteresis history at a visible edge.
    private int drawVisible(RenderPass pass, int first, int last, int level, int binding,
                            boolean reflection, BitSet submittedTrees) {
        boolean countTrees = submittedTrees != null && treesByCell != null;
        if (!testTerrain && !countTrees && blockers == 0) return drawRange(pass, first, last, level, binding, null);
        int begin = first;
        for (int i = first; i < last; i++) {
            var box = cells.get(i).bounds;
            boolean hidden = testTerrain && horizon.hidden(basin, box, i, reflection);
            if (!hidden && blockers != 0) {
                int candidates = basin.structures.faces.intersectingOccluders(box, blockers);
                hidden = candidates < 0;
                if (terrainPages != null) sectionBlockers[i] = (byte)candidates;
            }
            if (hidden) {
                if (begin < i) binding = drawRange(pass, begin, i, level, binding, submittedTrees);
                begin = i + 1;
            } else if (countTrees) {
                if (level != 0 || clipCamera == null || cellPlanes[i] == 0)
                    submittedTrees.or(treesByCell[i]);
            }
        }
        if (begin < last) binding = drawRange(pass, begin, last, level, binding, submittedTrees);
        return binding;
    }

    private int drawRange(RenderPass pass, int first, int last, int level, int binding, BitSet submittedTrees) {
        int begin = cells.get(first).start;
        int end = cells.get(last - 1).end;
        if (pages == null) {
            pass.draw(end - begin, 1, begin, 0);
            lastElements += end - begin;
            return binding;
        }
        while (begin < end) {
            int index = (begin - origin) / PAGE_VERTICES;
            int base = origin + index * PAGE_VERTICES;
            int stop = Math.min(end, base + PAGE_VERTICES);
            var lod = level == 0 ? null : level == 1 ? reduced[index] : reduced[index].coarse;
            int start = lod == null ? begin - base : lod.offset(first);
            int limit = lod == null ? stop - base : lod.offset(last);
            int before = lastElements;
            if (clipCamera != null && level < sectionLevels) {
                // Page-local indices can repeat in the next draw or after a change of lens.
                if (terrainPages != null && (planeStamp += NEXT_PAGE) == 0) {
                    java.util.Arrays.fill(vertexPlanes, 0);
                    planeStamp = NEXT_PAGE;
                }
                for (int i = first; i < last && cells.get(i).start < stop; i++) {
                    int planes = cellPlanes[i];
                    double hiddenBelow = testTerrain && mountainTiles ? horizon.height(i, clipReflection) : Double.NEGATIVE_INFINITY;
                    int candidates = blockers != 0 && terrainPages != null ? sectionBlockers[i] : 0;
                    if (planes == 0 && candidates == 0 && hiddenBelow <= cells.get(i).bounds.min().y()) continue;
                    int slot = i * sectionLevels + level;
                    for (int j = sections[slot]; j < sections[slot + 1]; j++) {
                        Section part = parts.get(j);
                        // A cell can span several pages. Section addresses are in
                        // the local index stream, prefixed by the page base.
                        if (part.start < base || part.start >= base + PAGE_VERTICES) continue;
                        if (part.y1 < hiddenBelow) {
                            binding = drawSpan(pass, index, level, lod, binding, start, part.start - base);
                            start = part.end - base;
                            continue;
                        }
                        if (planes == 0 && candidates == 0) continue;
                        sectionBounds.min().set(part.x0, clipReflection ? -part.y1 : part.y0, part.z0);
                        sectionBounds.max().set(part.x1, clipReflection ? -part.y0 : part.y1, part.z1);
                        if (candidates != 0 && basin.structures.faces.intersectingOccluders(sectionBounds, candidates) < 0) {
                            binding = drawSpan(pass, index, level, lod, binding, start, part.start - base);
                            start = part.end - base;
                            continue;
                        }
                        if (planes == 0) continue;
                        sectionPlanes = view.intersectingPlanes(sectionBounds, planes);
                        if (sectionPlanes >= 0 && !outsideEyeAxes(sectionBounds)) {
                            if (submittedTrees != null && part.tree >= 0) submittedTrees.set(part.tree);
                            if (terrainPages != null && sectionPlanes != 0) {
                                var page = terrainPages[index];
                                var indices = page.indices[level];
                                for (int k = part.start - base; k < part.end - base; k += 3) {
                                    if (!outsideTriangle(page, indices, k)) continue;
                                    if (k > start) binding = drawSpan(pass, index, level, lod, binding, start, k);
                                    start = k + 3;
                                }
                            }
                            continue;
                        }
                        binding = drawSpan(pass, index, level, lod, binding, start, part.start - base);
                        start = part.end - base;
                    }
                }
            }
            binding = drawSpan(pass, index, level, lod, binding, start, limit);
            if (gathering != null) gathering.original += (stop - begin) / 3;
            else if (pass instanceof TerrainInspection inspection && reduced != null && reduced[index].terrain != null)
                inspection.terrainRange((stop - begin) / 3, (lastElements - before) / 3);
            begin = stop;
            if (begin < end) while (cells.get(first).end <= begin) first++;
        }
        return binding;
    }

    // Frustum face tests alone can accept a wide roof above a downward-looking
    // eye. Also reject on a box axis when every ray travels away from that box.
    // The diagonal cone encloses all four corners, even with camera roll.
    private boolean outsideEyeAxes(BoundingBox box) {
        var eye = clipCamera.position();
        var d = clipCamera.direction();
        var lo = box.min();
        var hi = box.max();
        return d.x() > cornerSine && hi.x() < eye.x() || d.x() < -cornerSine && lo.x() > eye.x()
                || d.y() > cornerSine && hi.y() < eye.y() || d.y() < -cornerSine && lo.y() > eye.y()
                || d.z() > cornerSine && hi.z() < eye.z() || d.z() < -cornerSine && lo.z() > eye.z();
    }

    private int drawSpan(RenderPass pass, int index, int level, SceneryLod lod, int bound, int start, int limit) {
        int elements = limit - start;
        if (elements == 0) return bound;
        int binding = LEVELS * index + level;
        if (gathering != null) {
            gathering.append(binding, terrainPages[index].indices[level], start, limit);
        } else if (direct != null) {
            if (binding != bound) pass.setVertexBuffer(direct[binding]);
            if (pass instanceof TerrainInspection inspection) inspection.directTriangles(elements, start, level);
            else pass.draw(elements, 1, start, 0);
        } else {
            var page = pages[index];
            if (bound < 0 || bound / LEVELS != index) pass.setVertexBuffer(page.vertices());
            if (binding != bound) pass.setIndexBuffer(lod == null ? page.indices() : lod.indices);
            pass.drawIndexed(elements, 1, start, 0, 0);
        }
        lastElements += elements;
        return binding;
    }

    @Override
    public boolean isDisposed() {
        return disposed;
    }

    @Override
    public void dispose() {
        if (disposed) return;
        if (batches != null) for (var batch : batches) if (batch != null) batch.dispose();
        batches = null;
        terrainPages = null;
        vertexPlanes = null;
        cellPlanes = null;
        if (direct != null) for (var buffer : direct) if (buffer != null) buffer.dispose();
        if (reduced != null) for (var lod : reduced) if (lod != null) lod.release();
        if (pages != null)
            for (var page : pages)
                if (page != null) page.dispose();
        pending = null;
        disposed = true;
    }

    public void draw(
            RenderPass pass,
            Camera camera,
            boolean reflection,
            boolean shadow,
            float x,
            float z,
            float range) {
        draw(pass, camera, reflection, shadow, x, z, range, 0, 0, 0, null, null);
    }

    /** Intersect both strip and cell bounds with the actual light volume when available. */
    public void drawSurvey(RenderPass pass, Camera camera, float x, float z, float range,
                           ForestStands.LocalProjection volume) {
        draw(pass, camera, false, true, x, z, range, 0, 0, 0, volume, null);
    }

    public void drawLayer(RenderPass pass, Camera camera, boolean reflection, float x, float z,
            int layer, float liveRadius) {
        drawLayer(pass, camera, reflection, x, z, layer, liveRadius, 0);
    }

    /** Select LOD in the pixels of the actual view, including reduced reflection and cached targets. */
    public void drawLayer(RenderPass pass, Camera camera, boolean reflection, float x, float z,
            int layer, float liveRadius, float focalPixels) {
        drawLayer(pass, camera, reflection, x, z, layer, liveRadius, focalPixels, null);
    }

    /** Accumulate tree IDs from admitted cells across the trunk and foliage draws when requested. */
    public void drawLayer(RenderPass pass, Camera camera, boolean reflection, float x, float z,
            int layer, float liveRadius, float focalPixels, BitSet submittedTrees) {
        draw(pass, camera, reflection, false, x, z, 0, layer, liveRadius, focalPixels, null, submittedTrees);
    }

    /** For effects with a radial shader cutoff. Live/cached layers keep their separate horizontal split. */
    public void drawWithin(RenderPass pass, Camera camera, boolean reflected, float range, float focalPixels) {
        if (range > 0) draw(pass, camera, reflected, false, 0, 0, range, 0, 0, focalPixels, null, null);
    }

    private void updateView(Camera camera) {
        view.update(camera);
        var eye = camera.position();
        // A floor reflection or an independent capture can use a different eye.
        testTerrain = basin != null && basin.covers(eye.x(), eye.y(), eye.z());
    }

    public boolean hasSurfaceWithin(Camera camera, boolean reflected, float range) {
        updateView(camera);
        for (int i = 0; i < strips.size(); i++) {
            Cell strip = strips.get(i);
            if (distant(strip.bounds, camera, reflected, range) || !visible(strip, reflected, false, 0, 0, 0)) continue;
            for (int j = strip.start; j < strip.end; j++) {
                Cell cell = cells.get(j);
                if (!distant(cell.bounds, camera, reflected, range) && visible(cell, reflected, false, 0, 0, 0)
                        && (!testTerrain || !horizon.hidden(basin, cell.bounds, j, reflected))) return true;
            }
        }
        return false;
    }

    private void draw(RenderPass pass, Camera camera, boolean reflection, boolean shadow,
            float x, float z, float range, int layer, float liveRadius, float focalPixels, ForestStands.LocalProjection volume,
            BitSet submittedTrees) {
        lastElements = 0;
        if (cells.isEmpty() || layer < 0 && liveRadius == 0) return;
        if (shadow) testTerrain = false;
        else updateView(camera);
        blockers = shadow || basin == null || basin.structures == null ? 0 : basin.structures.mask(camera, reflection);
        if (blockers != 0 && terrainPages != null && sectionBlockers == null) sectionBlockers = new byte[cells.size()];
        clipCamera = !shadow && sections != null ? camera : null;
        clipReflection = reflection;
        cornerSine = 1;
        if (clipCamera != null && camera.projection() == CameraProjection.PERSPECTIVE) {
            double aspect = camera.viewportWidth() / camera.viewportHeight();
            double tan = Math.tan(Math.toRadians(camera.fieldOfView()) * .5);
            double spread = tan * tan * (1 + aspect * aspect);
            cornerSine = Math.sqrt(spread / (1 + spread)) + 1e-6;
        }
        boolean useLod = !shadow && reduced != null;
        double focal = focalPixels;
        if (useLod && focal <= 0) focal = camera.viewportHeight() * .5 / Math.tan(Math.toRadians(camera.fieldOfView()) * .5);
        int currentLevel = 0, minimumLevel = 0;
        int first = 0, last = 0;
        int boundPageAndLod = -1;
        // The basin is stored in increasing world Z. Visit the nearer rows first so
        // the depth test can reject terrain behind them. Merge the same index spans
        // in either direction, keeping the triangle order inside each span intact.
        boolean backward = mountainTiles && !shadow && camera.direction().z() < 0;
        boolean radial = !shadow && range > 0;
        int step = backward ? -1 : 1;
        for (int j = backward ? strips.size() - 1 : 0; j >= 0 && j < strips.size(); j += step) {
            Cell strip = strips.get(j);
            if (radial && distant(strip.bounds, camera, reflection, range)) continue;
            if (layer < 0 && Backdrop.distant(strip.bounds, x, z, liveRadius)) continue;
            int active = FrustumCuller3D.ALL_PLANES;
            if (clipCamera != null) {
                if (reflection && strip.bounds.max().y() < -.015f) continue;
                active = view.intersectingPlanes(reflection ? strip.reflected : strip.bounds, active);
                if (active < 0) continue;
            } else if (!visible(strip, reflection, shadow, x, z, range)) continue;
            if (volume != null && !volume.intersects(strip.bounds, x, z)) continue;
            for (int i = backward ? strip.end - 1 : strip.start; i >= strip.start && i < strip.end; i += step) {
                Cell cell = cells.get(i);
                if (radial && distant(cell.bounds, camera, reflection, range)) continue;
                if (layer != 0 && (liveRadius == 0 || Backdrop.distant(cell.bounds, x, z, liveRadius)) != (layer > 0)) continue;
                if (clipCamera != null) {
                    if (reflection && cell.bounds.max().y() < -.015f) continue;
                    int planes = view.intersectingPlanes(reflection ? cell.reflected : cell.bounds, active);
                    if (planes < 0) continue;
                    cellPlanes[i] = (byte) planes;
                } else if (!visible(cell, reflection, shadow, x, z, range)) continue;
                if (volume != null && !volume.intersects(cell.bounds, x, z)) continue;
                int level = volume != null && reduced != null && volume.withinHalfTexel(errors[i]) ? 1 : 0;
                if (useLod) {
                    var levels = distantCells[reflection ? 1 : 0];
                    double distance = distanceSquared(cell.bounds, camera, reflection);
                    if (distance > nearRange * nearRange && DETAIL.reduced(distance, errors[i] * focal, levels[i] > 0)) {
                        level = 1;
                        if (coarseErrors != null && distance > 320 * 320
                                && DISTANT.reduced(distance, coarseErrors[i] * focal, levels[i] == 2)) level = 2;
                    }
                    levels[i] = (byte) level;
                }
                // Keep one contiguous draw whenever a finer index range costs very little.
                // The intersection can only increase detail, never exceed a cell's error limit.
                int minimum = level;
                if (useLod && savings != null) {
                    if (minimum == 2 && savings[2 * i + 1] < 24) minimum = 1;
                    if (minimum == 1 && savings[2 * i] < 12) minimum = 0;
                }
                if (last == first || (backward ? i + 1 != first : i != last)
                        || minimum > currentLevel || level < minimumLevel) {
                    if (last > first) boundPageAndLod = drawVisible(pass, first, last, currentLevel, boundPageAndLod,
                            reflection, submittedTrees);
                    first = i;
                    last = i + 1;
                    minimumLevel = minimum;
                    currentLevel = level;
                } else {
                    if (backward) first = i;
                    else last = i + 1;
                    minimumLevel = Math.max(minimumLevel, minimum);
                    currentLevel = Math.min(currentLevel, level);
                }
            }
        }
        if (last > first) drawVisible(pass, first, last, currentLevel, boundPageAndLod, reflection, submittedTrees);
    }

    private static boolean distant(BoundingBox bounds, Camera camera, boolean reflected, double range) {
        return distanceSquared(bounds, camera, reflected) > range * range;
    }

    private static double distanceSquared(BoundingBox bounds, Camera camera, boolean reflected) {
        var p = camera.position();
        return bounds.distanceSquared(p.x(), reflected ? -p.y() : p.y(), p.z());
    }

    private boolean visible(Cell cell, boolean reflection, boolean shadow, float x, float z, float range) {
        var bounds = cell.bounds;
        if (shadow) return bounds.min().x() < x + range && bounds.max().x() > x - range
                && bounds.min().z() < z + range && bounds.max().z() > z - range;
        return (!reflection || bounds.max().y() >= -.015f)
                && view.isVisible(reflection ? cell.reflected : bounds, null);
    }

}
