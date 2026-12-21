package io.github.libfdx.samples.cedarinlet.world;

import static io.github.libfdx.samples.cedarinlet.world.ModelFixtures.MODELS;

import static org.junit.jupiter.api.Assertions.*;

import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.buffer.Buffer;
import io.github.libfdx.graphics.buffer.BufferDescriptor;
import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import io.github.libfdx.graphics.pass.RenderPass;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SceneryLodTest {

    @Test
    void compactionPreservesThePrefixAndDistinctSkinWeights() {
        var mesh = new SceneryMesh();
        var a = SceneryMesh.p(0, 0, 0);
        var b = SceneryMesh.p(1, 0, 0);
        var c = SceneryMesh.p(0, 1, 0);
        var normal = SceneryMesh.p(0, 0, 1);
        var reverse = SceneryMesh.p(0, 0, -1);
        for (var p : List.of(a, b, c, a, b, c, a, a, c)) mesh.vertex(p, normal, 0, 0, 26, 0);
        for (var p : List.of(c, a, b)) mesh.vertex(p, reverse, .5, .5, 26, 0);
        for (var p : List.of(a, b, c)) mesh.vertex(p, normal, 0, 0, 26, 0x00ff00);
        mesh.compactModel(3);
        assertEquals(9, mesh.count());
        assertEquals(1, mesh.copyVertices()[6 * SceneryMesh.FLOATS + 10]);
    }

    @Test
    void plankReliefUsesTheSameNearAndDistantGeometryAsPlainTimber() {
        for (int tagged : new int[] {SceneryMesh.CEDAR_PLANK, SceneryMesh.DOCK_PLANK}) {
            var plain = new SceneryMesh();
            var boards = new SceneryMesh();
            int wood = tagged == SceneryMesh.CEDAR_PLANK ? SceneryMesh.CEDAR : SceneryMesh.DOCK_WOOD;
            // Flat landing followed by the climb. With the smaller timber bins
            // every edge at a single elevation can straddle a bin boundary.
            for (int i = 0; i < 20; i++) {
                double z = .01 + .20 * i;
                double y = .51 + Math.max(0, i - 9) * .02;
                plain.box(.01, y, z, 1.64, .05, .19, wood, SceneryMesh.WHITE);
                boards.box(.01, y, z, 1.64, .05, .19, tagged, SceneryMesh.WHITE);
            }
            float[] a = plain.copyVertices(), b = boards.copyVertices();
            assertEquals(a.length, b.length);
            int[] corners = {0, 1, 3, 0, 3, 2};
            int tops = 0;
            for (int i = 0; i < b.length; i += SceneryMesh.FLOATS) {
                int expected = b[i + 4] == 1 ? tagged + corners[tops++ % 6] : wood;
                assertEquals(expected, b[i + 8]);
                b[i + 8] = wood;
            }
            assertEquals(120, tops);
            assertArrayEquals(a, b);
            var device = recordingDevice(new ArrayList<>());
            var original = plain.distanceModel(device, 0, .21f, 1);
            var marked = boards.distanceModel(device, 0, .21f, 1);
            try {
                assertTrue(original.reducedCount() < original.full().count());
                assertEquals(original.reducedCount(), marked.reducedCount());
                assertEquals(original.error(), marked.error());
            } finally {
                marked.dispose();
                original.dispose();
            }
        }
    }

    @Test
    void indexedSuffixUsesOnlyTheUniqueCornersAndSurvivesBuilderReuse() {
        var mesh = new SceneryMesh();
        var a = SceneryMesh.p(1, 2, 3);
        var b = SceneryMesh.p(1, 2, 5);
        var c = SceneryMesh.p(3, 2, 5);
        var d = SceneryMesh.p(3, 2, 3);
        mesh.quad(a, b, c, d, SceneryMesh.FOREST_SOIL, SceneryMesh.WHITE, 2, 2);
        int prefix = mesh.count();
        mesh.reserveCorners(12);
        for (int i = 0; i < 2; i++)
            mesh.quad(a, b, c, d, SceneryMesh.EARTH, SceneryMesh.WHITE, 1, 1);
        var packed = mesh.pack(prefix, null, 0);
        assertEquals(prefix, mesh.count());
        assertEquals(4 * SceneryMesh.VERTEX_BYTES, packed.vertices().capacity());
        var ids = new short[12];
        packed.triangles().asShortBuffer().get(ids);
        assertArrayEquals(new short[]{0, 1, 2, 0, 2, 3, 0, 1, 2, 0, 2, 3}, ids);
        var vertices = ByteBuffer.allocate(packed.vertices().remaining());
        vertices.put(packed.vertices().duplicate()).flip();
        mesh.pack(0, null, 0);
        mesh.box(-3, 7, 4, 1, 2, 3, SceneryMesh.CEDAR, SceneryMesh.WHITE);
        assertEquals(vertices, packed.vertices());
    }

    @Test
    void distantPierGangwayAndRoofKeepTheExposedFaces() {
        checkTopFaces("dock", SceneryMesh.DOCK_PLANK);
        checkTopFaces("cabin", SceneryMesh.SHAKE_TOP);
    }

    private static void checkTopFaces(String name, int base) {
        var mesh = new SceneryMesh();
        MODELS.append(mesh, name);
        float[] v = mesh.copyVertices();
        var lod = new SceneryLod(.21f, new int[]{mesh.count()}, new float[1]);
        var packed = mesh.pack(0, lod, 0);
        var full = packed.triangles().asShortBuffer();
        var distant = packed.distant().asShortBuffer();
        int tops = 0, offset = 0;
        for (int i = 0; i < full.remaining(); i += 3) {
            int material = (int) v[i * SceneryMesh.FLOATS + 8];
            if (material < base || material >= base + 4) continue;
            // Locked faces must survive in the original order, with all three
            // textured corners intact. Other faces may collapse between them.
            while (offset < distant.limit() && (full.get(i) != distant.get(offset)
                    || full.get(i + 1) != distant.get(offset + 1) || full.get(i + 2) != distant.get(offset + 2))) {
                offset += 3;
            }
            assertTrue(offset < distant.limit(), "Missing top face " + i / 3);
            offset += 3;
            tops++;
        }
        assertTrue(tops > 0);
        assertTrue(distant.remaining() < full.remaining() / 2);
    }

    @Test
    void distantIndicesPreserveBothDisconnectedOutlinesAndReuseTheCorrectTexturedVertices() {
        var mesh = new SceneryMesh();
        var up = SceneryMesh.p(0, 1, 0);
        int[][] corners = {{0, 0}, {0, 1}, {1, 1}, {0, 0}, {1, 1}, {1, 0}};
        for (int origin : new int[] {0, 40}) {
            for (int z = 0; z < 8; z++) for (int x = 0; x < 8; x++) {
                for (var corner : corners) {
                    int px = origin + x + corner[0], pz = z + corner[1];
                    mesh.vertex(SceneryMesh.p(px, 3, pz), up, px, pz, SceneryMesh.EARTH, SceneryMesh.WHITE);
                }
            }
        }
        var writes = new ArrayList<ByteBuffer>();
        var device = recordingDevice(writes);
        var model = mesh.distanceModel(device, 0, 3, 1);
        try {
            assertTrue(model.reducedCount() < .70 * model.full().count());
            assertEquals(0, model.error(), 1e-7);
            var points = writes.get(0);
            var indices = writes.get(2).asShortBuffer();
            var boundary = new HashSet<Integer>();
            for (int i = 0; i < indices.remaining(); i += 3) {
                int tile = -1;
                for (int corner = 0; corner < 3; corner++) {
                    int at = Short.toUnsignedInt(indices.get(i + corner)) * SceneryMesh.VERTEX_BYTES;
                    int x = Math.round(points.getFloat(at)), z = Math.round(points.getFloat(at + 8));
                    if (corner == 0) tile = x / 40;
                    assertEquals(tile, x / 40, "An index crossed the gap between the soil patches");
                    if (x % 40 == 0 || x % 40 == 8 || z == 0 || z == 8) boundary.add(16 * x + z);
                }
            }
            assertEquals(64, boundary.size());
        } finally {
            model.dispose();
        }
    }

    @Test
    void reducingAMountainsideKeepsTheTriangleSupportingARockAtACrease() {
        var terrain = new LakeTerrain();
        // One small rock at (4.25, 4.63), inside the face on the lower side of the crease.
        var asset = ByteBuffer.allocate(35);
        asset.putInt(BasinTalus.MAGIC).putShort((short) 0).putShort((short) 0).putShort((short) 1);
        asset.putShort((short) 1451).putShort((short) 1580).putFloat(100).putShort((short) 32);
        asset.put((byte) 0).putShort((short) 0).putShort((short) 0);
        for (int i = 1; i < BasinTalus.SHAPES; i++) asset.putShort((short) 0);
        terrain.talus = new BasinTalus(asset.array());
        var mesh = new SceneryMesh();
        var up = SceneryMesh.p(0, 1, 0);
        int[][] corners = {{0,0}, {0,1}, {1,1}, {0,0}, {1,1}, {1,0}};
        for (int z = 0; z < 12; z++) for (int x = 0; x < 12; x++) {
            for (int[] corner : corners) {
                int px = x + corner[0], pz = z + corner[1];
                double y = 100 + .7 * Math.max(0, px - pz);
                mesh.vertex(SceneryMesh.p(px, y, pz), up, px, pz, MountainBasin.MATERIAL, 0);
            }
        }
        var writes = new ArrayList<ByteBuffer>();
        int full = mesh.count();
        var lod = new SceneryLod(6, new int[] {full}, new float[1]);
        lod.terrain = terrain;
        var model = mesh.extract(recordingDevice(writes), 0, lod);
        try {
            var vertices = writes.get(0);
            var indices = writes.get(2).asShortBuffer();
            boolean found = false;
            for (int i = 0; i < indices.limit(); i += 3) {
                int mask = 0;
                for (int j = 0; j < 3; j++) {
                    int v = Short.toUnsignedInt(indices.get(i+j)) * SceneryMesh.VERTEX_BYTES;
                    int x = Math.round(vertices.getFloat(v)), z = Math.round(vertices.getFloat(v+8));
                    if (x == 4 && z == 4) mask |= 1;
                    if (x == 4 && z == 5) mask |= 2;
                    if (x == 5 && z == 5) mask |= 4;
                }
                if (mask == 7) found = true;
            }
            assertTrue(found);
            assertTrue(indices.limit() < full);
        } finally {
            model.dispose();
            lod.indices.dispose();
        }
    }

    @Test
    void reliefUsesOnlyNearbyTrunksWithoutLosingAnyColorInstances() {
        var transforms = FloatBuffer.allocate(6 * 6);
        int included = 0;
        for (int tree = 0; tree < 6; tree++) {
            for (int i = 0; i < 6; i++) transforms.put(10 * tree + i);
            if (tree == 0 || tree == 2 || tree == 5) ForestStands.includeTrunk(transforms, included++);
        }
        assertEquals(36, transforms.position());
        var all = new HashSet<Integer>();
        for (int i = 0; i < 6; i++) {
            int tree = (int) transforms.get(6 * i) / 10;
            assertTrue(all.add(tree));
            assertEquals(i < included, tree == 0 || tree == 2 || tree == 5);
            for (int k = 0; k < 6; k++) assertEquals(10 * tree + k, transforms.get(6 * i + k));
        }
    }

    @Test
    void aCellCanCrossAPageBoundaryInBothReducedMeshes() {
        var mesh = new SceneryMesh();
        var up = SceneryMesh.p(0, 1, 0);
        for (int i = 0; i < 6; i++) {
            int x = 4 * i;
            mesh.vertex(SceneryMesh.p(x, 2, 0), up, 0, 0, SceneryMesh.EARTH, 0);
            mesh.vertex(SceneryMesh.p(x, 2, 1), up, 0, 1, SceneryMesh.EARTH, 0);
            mesh.vertex(SceneryMesh.p(x + 1, 2, 0), up, 1, 0, SceneryMesh.EARTH, 0);
        }
        // The middle cell has one triangle in the first page and two in the next.
        int[] ends = {6, 15, 18};
        for (int first : new int[]{9, 0}) {
            var lod = new SceneryLod(.2f, ends, new float[3]);
            lod.coarse = new SceneryLod(.2f, ends, new float[3]);
            mesh.pack(first, lod, 0);
            for (var page : new SceneryLod[]{lod, lod.coarse}) {
                assertEquals(0, page.offset(0));
                assertEquals(first == 0 ? 6 : 0, page.offset(1));
                assertEquals(first == 0 ? 9 : 6, page.offset(2));
                assertEquals(9, page.offset(3));
                assertEquals(9, page.indexCount());
            }
        }
    }

    @Test
    void remoteTerrainKeepsSharedEdgesAndReturnsToThePlantedMeshOnApproach() {
        for (boolean indexed : new boolean[] {true, false}) {
            var published = new ArrayList<Integer>();
            var mesh = new SceneryMesh((buffer, data, level) -> published.add(level));
            var up = SceneryMesh.p(0, 1, 0);
            int[][] corners = {{0, 0}, {0, 1}, {1, 1}, {0, 0}, {1, 1}, {1, 0}};
            for (int z = 0; z < 8; z++) for (int x = 0; x < 16; x++) {
                for (var corner : corners) {
                    int px = x + corner[0], pz = z + corner[1];
                    // Planted ground with an inlet along the south edge of both tiles.
                    double height = pz == 0 ? -.5 : pz == 1 ? 0 : 2;
                    mesh.vertex(SceneryMesh.p(px, height, pz), up, px, pz, MountainBasin.MATERIAL, 0);
                }
            }
            int full = mesh.count();
            var cells = mesh.cells(0, full, 8);
            cells.pack(mesh, 0, 3, 25, new LakeTerrain());
            var writes = new ArrayList<ByteBuffer>();
            var device = recordingDevice(writes);
            try {
                assertTrue(cells.uploadPage(device, true, null));
                assertTrue(published.isEmpty());
                cells.finishTrial(indexed);
                if (indexed) assertEquals(List.of(0, 1, 2), published);
                else {
                    assertTrue(cells.uploadPage(device, false, SceneryCells.expansionScratch()));
                    assertTrue(published.isEmpty());
                    assertEquals(writes.get(3).remaining() / 2 * SceneryMesh.VERTEX_BYTES, writes.get(6).remaining());
                }
                var vertices = writes.get(0);
                var far = writes.get(3).asShortBuffer();
                assertTrue(far.remaining() < full * .8);
                var seen = new BitSet();
                while (far.hasRemaining()) {
                    int point = Short.toUnsignedInt(far.get()) * SceneryMesh.VERTEX_BYTES;
                    int x = Math.round(vertices.getFloat(point)), z = Math.round(vertices.getFloat(point + 8));
                    seen.set(x + 17 * z);
                }
                for (int z = 0; z <= 8; z++) for (int x = 0; x <= 16; x++) {
                    if (x % 8 == 0 || z <= 2 || z == 8) assertTrue(seen.get(x + 17 * z), "Lost edge or waterline vertex");
                }
                var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(2560, 1600)
                        .nearFar(.1f, 9000).fieldOfView(60);
                var draws = new ArrayList<Integer>();
                var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[] {RenderPass.class}, (p, method, args) -> {
                            if (method.getName().equals(indexed ? "drawIndexed" : "draw")) draws.add((int) args[0]);
                            return null;
                        });
                for (float distance : new float[] {60, 1500, 60}) {
                    camera.position(8, 8, distance).lookAt(8, 0, 4).update();
                    cells.drawLayer(pass, camera, false, 0, 0, 0, 0);
                }
                assertEquals(List.of(writes.get(2).remaining() / 2, far.limit(), writes.get(2).remaining() / 2), draws);
            } finally {
                cells.dispose();
            }
        }
    }

    @Test
    void retryPreservesPackedAttributesAndLodOrderWithoutPublishingRejectedBuffers() {
        var published = new ArrayList<Integer>();
        var mesh = new SceneryMesh((buffer, data, level) -> published.add(level));
        for (int i = 0; i < 10; i++)
            mesh.box(.01, .51, .01 + .20 * i, 1.64, .05, .19, SceneryMesh.CEDAR, SceneryMesh.WHITE);
        var cells = mesh.cells(0, mesh.count(), 5);
        cells.pack(mesh, 0, .21f, 1, null);
        var writes = new ArrayList<ByteBuffer>();
        var device = recordingDevice(writes);
        try {
            assertTrue(cells.uploadPage(device, true, null));
            assertTrue(published.isEmpty());
            cells.finishTrial(false);
            assertTrue(cells.uploadPage(device, false, SceneryCells.expansionScratch()));
            assertEquals(5, writes.size());
            assertTrue(published.isEmpty());
            assertTrue(writes.get(3).remaining() > writes.get(4).remaining());
            for (int level = 0; level <= 1; level++) {
                var indices = writes.get(1 + level).asShortBuffer();
                var direct = writes.get(3 + level);
                assertEquals(indices.remaining() * SceneryMesh.VERTEX_BYTES, direct.remaining());
                while (indices.hasRemaining()) {
                    int start = Short.toUnsignedInt(indices.get()) * SceneryMesh.VERTEX_BYTES;
                    for (int j = 0; j < SceneryMesh.VERTEX_BYTES; j++)
                        assertEquals(writes.get(0).get(start + j), direct.get());
                }
            }
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                    .nearFar(.1f, 100).fieldOfView(50).position(0, 0, 30).lookAt(0, 0, 0).update();
            var draws = new ArrayList<Integer>();
            var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                        if (method.getName().equals("draw")) draws.add((int) args[0]);
                        else assertEquals("setVertexBuffer", method.getName());
                        return null;
                    });
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0);
            cells.drawLayer(pass, camera, true, 0, 0, 0, 0, 80);
            assertEquals(List.of(writes.get(1).remaining() / 2, writes.get(2).remaining() / 2), draws);
            assertEquals(draws.get(1), cells.lastElements());
        } finally {
            cells.dispose();
        }
    }

    @Test
    void sceneryCheckRequiresActualCoverageInBothViews() {
        var pixels = ByteBuffer.allocate(64 * 32 * 4);
        assertFalse(SceneryCheck.result(pixels, 3, 3).visible());
        for (int i = 0; i < 32; i++) pixels.put(i * 4, (byte) 255);
        assertFalse(SceneryCheck.result(pixels, 3, 3).visible());
        for (int i = 32; i < 64; i++) pixels.put(i * 4, (byte) 255);
        assertTrue(SceneryCheck.result(pixels, 3, 3).visible());
        pixels.limit(pixels.limit() - 1);
        assertThrows(IllegalStateException.class, () -> SceneryCheck.result(pixels, 3, 3));
    }

    @Test
    void glazingCullsRearRowsWithoutReorderingOverlappingTransparentPanes() {
        var mesh = new SceneryMesh();
        for (int z : new int[]{10, -15, 5}) {
            for (int i = 0; i < 6; i++) {
                mesh.quad(SceneryMesh.p(-1, 0, z), SceneryMesh.p(1, 0, z), SceneryMesh.p(1, 1, z),
                        SceneryMesh.p(-1, 1, z), 0, SceneryMesh.WHITE, 1, 1);
            }
        }
        var source = mesh.copyVertices();
        var panes = mesh.glazing(0);
        assertArrayEquals(source, mesh.copyVertices());
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 100).direction(0, 0, 1).update();
        var starts = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("draw")) starts.add((int) args[2]);
                    return null;
                });
        panes.draw(pass, camera, false, false, 0, 0, 0);
        assertEquals(List.of(0, 72), starts);
        assertEquals(72, panes.lastElements());
        panes.dispose();
    }

    @Test
    void cabinDoorCanSwingIntoViewFromBehindTheEye() {
        var hinge = ShoreWalk.HINGE;
        var mesh = new SceneryMesh();
        // The closed panel is behind an eye facing +X. The shader rotates +Z
        // into +X, bringing the knob directly in front of this same camera.
        for (int material = 90; material <= 92; material++) {
            var normal = SceneryMesh.p(1, 0, 0);
            mesh.vertex(SceneryMesh.p(hinge.x(), 1, hinge.z() + .9), normal, 0, 0, material, 0);
            mesh.vertex(SceneryMesh.p(hinge.x(), 1, hinge.z() + 1), normal, 1, 0, material, 0);
            mesh.vertex(SceneryMesh.p(hinge.x(), 2, hinge.z() + .9), normal, 0, 1, material, 0);
        }
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 100).position(hinge.x() + .5f, 1.5f, hinge.z()).direction(1, 0, 0).update();
        var cells = mesh.cells(0, mesh.count(), 7);
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> null);
        try {
            assertTrue(cells.hasSurfaceWithin(camera, false, 2));
            cells.pack(mesh, 0, 0, 0, null);
            cells.subdivide(16, mesh.budget);
            assertTrue(cells.uploadPage(recordingDevice(new ArrayList<>())));
            cells.draw(pass, camera, false, false, 0, 0, 0);
            assertEquals(9, cells.lastElements());
        } finally {
            cells.dispose();
        }
    }

    @Test
    void eyePlaneCutsOneCellAcrossPagesButNeverClipsItsShadowCasters() {
        for (boolean direct : new boolean[]{false, true}) {
            var mesh = new SceneryMesh();
            var up = SceneryMesh.p(0, 1, 0);
            // A nonzero suffix, one 16-bit page, then two triangles in the next.
            // Alternate the original order so a hidden run can't be removed just by
            // trimming the tail. The last triangle crosses the eye plane.
            for (int i = -1; i < 21847; i++) {
                double z = (i & 1) == 0 ? -20 : 20;
                mesh.vertex(SceneryMesh.p(-1, 0, z), up, 0, 0, SceneryMesh.EARTH, 0);
                mesh.vertex(SceneryMesh.p(1, 0, z), up, 1, 0, SceneryMesh.EARTH, 0);
                mesh.vertex(SceneryMesh.p(0, 1, i == 21846 ? 20 : z), up, 0, 1, SceneryMesh.EARTH, 0);
            }
            var cells = mesh.cells(3, mesh.count(), 352);
            cells.pack(mesh, 3, 0, 0, null);
            cells.subdivide(8, mesh.budget);
            var device = recordingDevice(new ArrayList<>());
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                    .nearFar(.1f, 100).position(0, 0, 0).direction(0, 0, 1).update();
            var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{RenderPass.class}, (p, method, args) -> null);
            try {
                var scratch = direct ? SceneryCells.expansionScratch() : null;
                assertFalse(cells.uploadPage(device, false, scratch));
                assertTrue(cells.uploadPage(device, false, scratch));
                for (boolean reflected : new boolean[]{false, true}) {
                    for (int sign : new int[]{1, -1}) {
                        camera.direction(0, 0, sign).update();
                        cells.draw(pass, camera, reflected, false, 0, 0, 0);
                        assertEquals(3 * (10923 + 1), cells.lastElements());
                    }
                }
                cells.drawSurvey(pass, camera, 0, 0, 50, null);
                assertEquals(3 * 21847, cells.lastElements());
            } finally {
                cells.dispose();
            }
        }
    }

    @Test
    void lookingStraightThroughTheFloorExcludesTheRoofAndReversesOnTilt() {
        var mesh = new SceneryMesh();
        var up = SceneryMesh.p(0, 1, 0);
        for (int y : new int[]{0, 6}) {
            for (var p : List.of(SceneryMesh.p(-10, y, -10), SceneryMesh.p(10, y, -10), SceneryMesh.p(0, y, 10)))
                mesh.vertex(p, up, 0, 0, SceneryMesh.CEDAR, SceneryMesh.WHITE);
        }
        var cells = mesh.cells(0, mesh.count(), 30);
        cells.pack(mesh, 0, 0, 0, null);
        cells.subdivide(4, 4, false, mesh.budget);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1600, 1000)
                .fieldOfView(44).nearFar(.1f, 100).position(0, 3, 0);
        var offsets = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) offsets.add((int) args[2]);
                    return null;
                });
        try {
            assertTrue(cells.uploadPage(recordingDevice(new ArrayList<>())));
            for (int sign : new int[]{-1, 1}) {
                camera.direction(.3f, sign * .9f, -.3f).update();
                cells.draw(pass, camera, false, false, 0, 0, 0);
                assertEquals(3, cells.lastElements());
            }
            assertEquals(List.of(0, 3), offsets);
            camera.direction(0, 0, -1).update();
            cells.draw(pass, camera, false, false, 0, 0, 0);
            assertEquals(6, cells.lastElements());
        } finally {
            cells.dispose();
        }
    }

    @Test
    void trianglesInOneForwardTileAreRejectedOnEveryPlaneAndBatchedInOrder() {
        for (boolean direct : new boolean[]{false, true}) {
            var mesh = new SceneryMesh();
            var up = SceneryMesh.p(0, 1, 0);
            // All faces are in front of the eye in the very same section. Keep the
            // two interior triangles and one crossing the right edge, including its
            // outside vertices. The other six are beyond the six different planes.
            int[] xs = {0, -80, 80, 0, 0, 1, 0, 0, 35};
            int[] ys = {0, 0, 0, -80, 80, 0, 0, 0, 0};
            int[] zs = {100, 100, 100, 100, 100, 100, 1, 250, 100};
            for (int i = 0; i < xs.length; i++) {
                mesh.vertex(SceneryMesh.p(xs[i], ys[i], zs[i]), up, 0, 0, MountainBasin.MATERIAL, 0);
                mesh.vertex(SceneryMesh.p(xs[i] + 5, ys[i], zs[i]), up, 1, 0, MountainBasin.MATERIAL, 0);
                mesh.vertex(SceneryMesh.p(xs[i], ys[i], zs[i] + 1), up, 0, 1, MountainBasin.MATERIAL, 0);
            }
            var cells = mesh.cells(0, mesh.count(), 512);
            cells.pack(mesh, 0, .1f, 500, new LakeTerrain());
            cells.subdivide(1, 1, true, mesh.budget);
            var writes = new ArrayList<ByteBuffer>();
            var device = recordingDevice(writes);
            var counts = new ArrayList<Integer>();
            var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                        if (method.getName().equals("drawIndexed") || method.getName().equals("draw"))
                            counts.add((int) args[0]);
                        return null;
                    });
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(800, 800)
                    .nearFar(5, 200).fieldOfView(40).position(0, 0, 0).direction(0, 0, 1).update();
            try {
                assertTrue(cells.uploadPage(device, false, direct ? SceneryCells.expansionScratch() : null));
                for (boolean reflection : new boolean[]{false, true}) {
                    counts.clear();
                    cells.prepareTerrain(device, camera, reflection, 0, 0, 0, 0, 650);
                    cells.drawTerrain(pass, camera, reflection, 0, 0, 0, 0, 650);
                    assertEquals(9, cells.lastElements());
                    if (!direct) {
                        assertEquals(List.of(9), counts);
                        var selected = writes.get(writes.size() - 1);
                        assertEquals(18, selected.remaining());
                        assertEquals(0, selected.getShort(0));
                        assertEquals(15, selected.getShort(6));
                        assertEquals(24, selected.getShort(12));
                    }
                }
                camera.direction(0, 0, -1).update();
                cells.prepareTerrain(device, camera, false, 0, 0, 0, 0, 650);
                cells.drawTerrain(pass, camera, false, 0, 0, 0, 0, 650);
                assertEquals(0, cells.lastElements());
            } finally {
                cells.dispose();
            }
        }
    }

    @Test
    void reducedMountainRangesCullBehindThePlayerAcrossPages() {
        for (boolean direct : new boolean[]{false, true}) {
            var mesh = new SceneryMesh();
            var up = SceneryMesh.p(0, 1, 0);
            // The eye is well above the terrain, looking along Z. A single cell
            // spans both sides and crosses a 16-bit page in all three LODs.
            for (int i = 0; i < 21848; i++) {
                int z = (i & 1) == 0 ? -1200 : 1200;
                mesh.vertex(SceneryMesh.p(-1, 0, z), up, 0, 0, MountainBasin.MATERIAL, 0);
                mesh.vertex(SceneryMesh.p(1, 0, z), up, 1, 0, MountainBasin.MATERIAL, 0);
                mesh.vertex(SceneryMesh.p(0, 0, z + 1), up, 0, 1, MountainBasin.MATERIAL, 0);
            }
            var cells = mesh.cells(0, mesh.count(), 3000);
            cells.pack(mesh, 0, .1f, 25, new LakeTerrain());
            cells.subdivide(8, 1, true, mesh.budget);
            var device = recordingDevice(new ArrayList<>());
            var counts = new int[3];
            var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{RenderPass.class, SceneryCells.TerrainInspection.class}, (p, method, args) -> {
                        if (method.getName().equals("terrainRange")) {
                            counts[0] += (int) args[0];
                            counts[1] += (int) args[1];
                        }
                        if (method.getName().equals("directTriangles")) counts[2] = (int) args[2];
                        return null;
                    });
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                    .nearFar(.1f, 3000).fieldOfView(60);
            try {
                var scratch = direct ? SceneryCells.expansionScratch() : null;
                assertFalse(cells.uploadPage(device, false, scratch));
                assertTrue(cells.uploadPage(device, false, scratch));
                for (int height : new int[]{200, 400}) for (int sign : new int[]{1, -1}) {
                    camera.position(0, height, 0).direction(0, 0, sign).update();
                    counts[0] = counts[1] = 0;
                    cells.drawLayer(pass, camera, false, 0, 0, 0, 0);
                    assertEquals(3 * 10924, cells.lastElements());
                    assertEquals(21848, counts[0]);
                    assertEquals(10924, counts[1]);
                    if (direct) assertEquals(height == 200 ? 1 : 2, counts[2]);
                }
            } finally {
                cells.dispose();
            }
        }
    }

    @Test
    void orderedFoliageKeepsWindAndOnlyCountsSubmittedTrees() {
        var mesh = new SceneryMesh();
        var normal = SceneryMesh.p(0, 0, 1);
        int[] ids = {5, 2, 6, 3};
        for (int id : ids) {
            double z = id == 6 ? .25 : id == 2 ? -2 : 2;
            // Tree 6 bends forward into view even with its resting pose behind the eye.
            for (var p : List.of(SceneryMesh.p(-.1, 0, z), SceneryMesh.p(.1, 0, z), SceneryMesh.p(0, 1, z)))
                mesh.vertex(p, normal, id == 6 ? 16 * 65 : 0, 0, SceneryMesh.PINE, SceneryMesh.WHITE);
        }
        var trees = mesh.treeCells(0, mesh.count(), 5, ids);
        trees.pack(mesh, 0, 0, 0, null);
        trees.subdivideFoliage(mesh.budget);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 100).position(0, .5f, 0).direction(0, 0, -1).update();
        var draws = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) draws.add((int) args[2]);
                    return null;
                });
        var submitted = new BitSet();
        try {
            assertTrue(trees.uploadPage(recordingDevice(new ArrayList<>())));
            trees.drawLayer(pass, camera, false, 0, 0, 0, 0, 650, submitted);
            assertEquals(List.of(3), draws);
            assertEquals(6, trees.lastElements());
            assertArrayEquals(new int[]{2, 6}, submitted.stream().toArray());
            camera.direction(0, 0, 1).update();
            submitted.clear();
            draws.clear();
            trees.drawLayer(pass, camera, false, 0, 0, 0, 0, 650, submitted);
            assertEquals(List.of(0, 6), draws);
            assertArrayEquals(new int[]{3, 5, 6}, submitted.stream().toArray());
        } finally {
            trees.dispose();
        }
    }

    @Test
    void nearerRidgeHidesOnlyTheLowerSectionOfOneMountainTile() {
        var mesh = new SceneryMesh();
        var up = SceneryMesh.p(0, 1, 0);
        for (int y : new int[]{12, 230}) {
            int z = y == 12 ? 390 : 410;
            mesh.vertex(SceneryMesh.p(88, y, z), up, 0, 0, MountainBasin.MATERIAL, 0);
            mesh.vertex(SceneryMesh.p(92, y, z), up, 1, 0, MountainBasin.MATERIAL, 0);
            mesh.vertex(SceneryMesh.p(90, y, z + 2), up, 0, 1, MountainBasin.MATERIAL, 0);
        }
        var cells = mesh.cells(0, mesh.count(), 352);
        var basin = new BasinVisibility();
        cells.basin = basin;
        cells.pack(mesh, 0, .1f, 500, new LakeTerrain());
        cells.subdivide(4, 4, true, mesh.budget);
        cells.mountainOcclusion();
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 2000).fieldOfView(80).position(90, 12, 0).direction(0, 0, 1).update();
        var writes = new ArrayList<ByteBuffer>();
        var device = recordingDevice(writes);
        try {
            assertTrue(cells.uploadPage(device));
            basin.update(90, 12, 0);
            cells.prepareTerrain(device, camera, false, 0, 0, 0, 0, 650);
            assertEquals(12, writes.get(writes.size() - 1).remaining());
            for (int row = 156; row < 162; row++) {
                for (int col = 164; col < 167; col++) basin.cell(row, col, 120);
            }
            basin.update(90, 12, 0);
            cells.prepareTerrain(device, camera, false, 0, 0, 0, 0, 650);
            var peak = writes.get(writes.size() - 1);
            assertEquals(6, peak.remaining());
            assertEquals(3, peak.getShort(0));
            basin.enabled = false;
            cells.prepareTerrain(device, camera, false, 0, 0, 0, 0, 650);
            assertEquals(12, writes.get(writes.size() - 1).remaining());
        } finally {
            cells.dispose();
        }
    }

    @Test
    void hidingANeighbourDoesNotChangeTheDetailOfAVisibleSurface() {
        var mesh = new SceneryMesh();
        mesh.box(90, 12, 390, 1.6, .05, 1.6, SceneryMesh.CEDAR, SceneryMesh.WHITE);
        int half = mesh.count();
        mesh.box(90, 450, 750, 1.6, .05, 1.6, SceneryMesh.CEDAR, SceneryMesh.WHITE);
        var cells = mesh.cells(0, mesh.count(), 80);
        var basin = new BasinVisibility();
        cells.basin = basin;
        cells.pack(mesh, 0, .25f, 500, null, 1);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 2000).fieldOfView(80).position(90, 12, 0).direction(0, 0, 1).update();
        var draws = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) draws.add((int) args[0]);
                    return null;
                });
        try {
            assertTrue(cells.uploadPage(recordingDevice(new ArrayList<>())));
            basin.update(90, 12, 0);
            // The nearer cell needs full detail. Drawing both at that level saves a draw.
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0, 650);
            assertEquals(List.of(2 * half), draws);
            for (int row = 156; row < 162; row++) {
                for (int col = 164; col < 167; col++) basin.cell(row, col, 120);
            }
            basin.update(90, 12, 0);
            assertFalse(cells.hasSurfaceWithin(camera, false, 500));
            assertTrue(cells.hasSurfaceWithin(camera, false, 1000));
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0, 650);
            assertEquals(List.of(2 * half, half), draws);
            basin.enabled = false;
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0, 650);
            assertEquals(List.of(2 * half, half, 2 * half), draws);
            // Isolate the far surface in the frustum to prove the draw can actually reduce.
            camera.fieldOfView(25).lookAt(90, 450, 750).update();
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0, 650);
            assertEquals(4, draws.size());
            assertTrue(draws.get(3) > 0 && draws.get(3) < half);
        } finally {
            cells.dispose();
        }
    }

    @Test
    void reducedReflectionChoosesSimplerGeometryWithoutChangingTheMainCamera() {
        var mesh = new SceneryMesh();
        for (int i = 0; i < 10; i++)
            mesh.box(.01, .51, .01 + .20 * i, 1.64, .05, .19, SceneryMesh.CEDAR, SceneryMesh.WHITE);
        var cells = mesh.cells(0, mesh.count(), 5);
        cells.extract(recordingDevice(new ArrayList<>()), mesh, 0, .21f, 1);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                .nearFar(.1f, 100).fieldOfView(50).position(0, 0, 30).lookAt(0, 0, 0).update();
        var draws = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) draws.add((int) args[0]);
                    return null;
                });
        try {
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0);
            cells.drawLayer(pass, camera, true, 0, 0, 0, 0, 80);
            cells.drawLayer(pass, camera, false, 0, 0, 0, 0);
            assertEquals(3, draws.size());
            assertTrue(draws.get(1) > 0 && draws.get(1) < draws.get(0));
            assertEquals(draws.get(0), draws.get(2));
        } finally {
            cells.dispose();
        }
    }

    @Test
    void authoredTreesKeepOneIdAcrossMaterialPartitionCellsAndLayers() {
        var mesh = new SceneryMesh();
        var normal = SceneryMesh.p(0, 0, 1);
        int[] ids = {3, 3, 3, 79, 79};
        for (int i = 0; i < ids.length; i++) {
            int y = i == 1 || ids[i] == 79 ? 14 : 0;
            for (var p : List.of(SceneryMesh.p(-1, y, -8), SceneryMesh.p(1, y, -8), SceneryMesh.p(0, y + 1, -8)))
                mesh.vertex(p, normal, 0, 0, i == 2 || i == 4 ? SceneryMesh.BARK : SceneryMesh.PINE, SceneryMesh.WHITE);
        }
        int start = mesh.partitionNeedles(0, ids);
        assertEquals(6, start);
        var leaves = mesh.treeCells(start, mesh.count(), 5, ids);
        var trunks = mesh.treeCells(0, start, 5, ids);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(800, 600)
                .nearFar(.1f, 100).fieldOfView(50).position(0, 1, 0).lookAt(0, 1, -8).update();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{RenderPass.class},
                (p, method, args) -> null);
        var submitted = new BitSet();
        trunks.drawLayer(pass, camera, false, 0, 0, 0, 0, 650, submitted);
        leaves.drawLayer(pass, camera, false, 0, 0, 0, 0, 650, submitted);
        assertEquals(1, submitted.cardinality());
        assertTrue(submitted.get(3));
        camera.position(0, 1, 45).lookAt(0, 1, -8).update();
        submitted.clear();
        leaves.drawLayer(pass, camera, false, 0, 0, 0, 0, 650, submitted);
        trunks.drawLayer(pass, camera, false, 0, 0, 0, 0, 650, submitted);
        assertEquals(2, submitted.cardinality());
        assertTrue(submitted.get(79));
    }

    @Test
    void tallTreeCullsItsCrownIndependentlyAndRestoresItAtADistance() {
        var mesh = new SceneryMesh();
        var normal = SceneryMesh.p(0, 0, 1);
        for (int y : new int[]{1, 15}) {
            for (var point : List.of(SceneryMesh.p(-1, y, -8), SceneryMesh.p(1, y, -8), SceneryMesh.p(0, y + 1, -8)))
                mesh.vertex(point, normal, 0, 0, SceneryMesh.PINE, SceneryMesh.WHITE);
        }
        var trees = mesh.treeCells(0, mesh.count(), 5);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(800, 600)
                .nearFar(.1f, 100).fieldOfView(50).position(0, 1, 0).lookAt(0, 1, -8).update();
        var draws = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("draw")) draws.add((int) args[0]);
                    return null;
                });
        trees.drawLayer(pass, camera, false, 0, 0, 0, 0, 650);
        assertEquals(List.of(3), draws);
        draws.clear();
        camera.position(0, 1, 45).lookAt(0, 1, -8).update();
        trees.drawLayer(pass, camera, false, 0, 0, 0, 0, 650);
        assertEquals(List.of(6), draws, "Visible consecutive bands should use one draw");
        draws.clear();
        trees.drawLayer(pass, camera, true, 0, 0, 0, 0, 250);
        assertEquals(List.of(6), draws);
        draws.clear();
        // Both bands project into the viewport and share a horizontal footprint. Only the
        // lower band intersects this sphere. Moving the eye below the lake mirrors the test.
        trees.drawWithin(pass, camera, false, 53.5f, 650);
        assertEquals(List.of(3), draws);
        draws.clear();
        trees.drawWithin(pass, camera, true, 53.5f, 250);
        assertEquals(List.of(3), draws);
        draws.clear();
        trees.drawWithin(pass, camera, false, 52, 650);
        assertTrue(draws.isEmpty());
    }

    @Test
    void offAxisStandsAndIndividualCrownsDropOutDuringSmallTurnsAndMirroredViews() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var device = recordingDevice(new ArrayList<>());
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> null);
        try {
            // The last stand is visible. Earlier stands are off the left and right
            // sides or above the lens. Two more share the same 64 m edge stand.
            forest.plant(SceneryMesh.p(80, 0, 210), 16, 0);
            forest.plant(SceneryMesh.p(500, 0, 210), 16, 0);
            forest.plant(SceneryMesh.p(300, 250, 210), 16, 0);
            forest.plant(SceneryMesh.p(387, 0, 220), 16, 0);
            forest.plant(SceneryMesh.p(406, 0, 220), 16, 0);
            forest.plant(SceneryMesh.p(300, 0, 500), 16, 0);
            forest.prepare(device, new SceneryMesh(), MODELS, ShoreAssets.stones(forest), lake);
            forest.basin.enabled = false;
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(800, 800)
                    .nearFar(.1f, 1000).fieldOfView(40).position(300, 0, 0);
            for (boolean mirror : new boolean[]{false, true}) {
                for (int turn : new int[]{0, -2, 0, 2}) {
                    double angle = Math.toRadians(turn);
                    camera.direction((float) Math.sin(angle), 0, (float) Math.cos(angle)).update();
                    boolean rebuilt = forest.prepareView(camera, mirror, 650, 1, false, 0, null, false, false);
                    if (turn != 0) assertFalse(rebuilt);
                    var draws = new ForestStands.FirDraws();
                    forest.drawCards(pass, mirror, 0, draws);
                    assertEquals(turn == -2 ? 1 : 2, draws.cards);
                    assertEquals(1, draws.cardBatches);
                }
            }
        } finally {
            forest.dispose();
        }
    }

    @Test
    void ridgeInsideACompleteOnScreenBlockRemovesOnlyTheMiddleStand() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var writes = new ArrayList<ByteBuffer>();
        var device = recordingDevice(writes);
        var counts = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) counts.add((int) args[1]);
                    return null;
                });
        try {
            forest.plant(SceneryMesh.p(90, 10, 160), 16, 0);
            forest.plant(SceneryMesh.p(90, 10, 410), 16, 0);
            forest.plant(SceneryMesh.p(90, 180, 580), 16, 0);
            forest.prepare(device, new SceneryMesh(), MODELS, ShoreAssets.stones(forest), lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1000, 800)
                    .nearFar(.1f, 2000).fieldOfView(110).position(90, 12, 0).direction(0, 0, 1).update();
            forest.basin.update(90, 12, 0);
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            forest.drawCards(pass, false, 0, null);
            for (int row = 156; row < 162; row++) {
                for (int col = 164; col < 167; col++) forest.basin.cell(row, col, 60);
            }
            forest.basin.update(90, 12, 0);
            for (float dx : new float[]{0, .001f}) {
                writes.clear();
                camera.direction(dx, 0, 1).update();
                forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
                forest.drawCards(pass, false, 0, null);
                if (dx == 0) {
                    var selected = writes.get(writes.size() - 1);
                    assertEquals(48, selected.remaining());
                    assertEquals(160f, selected.getFloat(8));
                    assertEquals(580f, selected.getFloat(32));
                } else assertTrue(writes.isEmpty(), "Tiny turn should reuse the interrupted block");
            }
            forest.basin.enabled = false;
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            forest.drawCards(pass, false, 0, null);
            assertEquals(List.of(3, 2, 2, 3), counts);
        } finally {
            forest.dispose();
        }
    }

    @Test
    void staticFirBatchKeepsTheVisiblePrefixWhenTheLastStandLeavesTheFrustumOrHidesBehindTerrain() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var device = recordingDevice(new ArrayList<>());
        var instances = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(SceneryLodTest.class.getClassLoader(),
                new Class<?>[] {RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) instances.add((int) args[1]);
                    return null;
                });
        var draws = new ForestStands.FirDraws();
        try {
            forest.plant(SceneryMesh.p(90, 10, 96), 16, 0);
            forest.plant(SceneryMesh.p(90, 10, 508), 16, 0);
            forest.prepare(device, new SceneryMesh(), MODELS, ShoreAssets.stones(forest), lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1000, 800)
                    .nearFar(.1f, 2000).position(90, 12, 0).direction(0, 0, 1).update();
            forest.basin.update(90, 12, 0);
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            forest.drawCards(pass, false, 0, draws);
            assertEquals(List.of(2), instances);
            // A dry ridge at z ~ 280 m lies between two stands sharing one instance buffer.
            for (int row = 156; row < 162; row++) {
                for (int col = 164; col < 167; col++) forest.basin.cell(row, col, 120);
            }
            forest.basin.update(90, 12, 0);
            for (boolean mirror : new boolean[]{false, true}) {
                assertTrue(forest.prepareView(camera, mirror, 650, 1, false, 0, null, false, false));
                forest.drawCards(pass, mirror, 0, draws);
            }
            // With the mirrored eye 12 m below water the lower rays may pass under
            // the clipped ridge. Close to the water both views can reject the stand.
            camera.position(90, 1, 0).update();
            forest.basin.update(90, 1, 0);
            forest.prepareView(camera, true, 650, 1, false, 0, null, false, false);
            forest.drawCards(pass, true, 0, draws);
            camera.position(90, 12, 196).direction(0, 0, -1).update();
            forest.basin.update(90, 12, 196);
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            forest.drawCards(pass, false, 0, draws);
            assertEquals(List.of(2, 1, 2, 1, 1), instances);
            assertEquals(7, draws.cards);
            assertEquals(5, draws.cardBatches);
            // Now the *first* stand in that immutable buffer is behind the player.
            // The visible tail must survive on its own, even without a cached bank.
            camera.direction(0, 0, 1).update();
            forest.basin.enabled = false;
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            forest.drawCards(pass, false, 0, draws);
            assertEquals(8, draws.cards);
            assertEquals(6, draws.cardBatches);
        } finally {
            forest.dispose();
        }
    }

    @Test
    void logsAndCobbleClustersSwitchMeshesIndependentlyInTheMainViewAndReflection() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var mesh = new SceneryMesh();
        var device = recordingDevice(new ArrayList<>());
        try {
            var stones = ShoreAssets.stones(forest);
            var seed = new Random(27);
            forest.place(ForestStands.Cover.COBBLES, SceneryMesh.p(-1, .3, -20), 1, seed);
            forest.place(ForestStands.Cover.SNAG, SceneryMesh.p(1, .3, -20), 1, seed);
            forest.prepare(device, mesh, MODELS, stones, lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1000, 800)
                    .nearFar(.1f, 2000).position(0, 1, 0).lookAt(0, 0, -20).update();
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            var close = submittedTriangles(forest, false);
            forest.prepareView(camera, true, 50, 1, false, 0, null, false, false);
            var reflected = submittedTriangles(forest, true);
            assertEquals(2, close.size());
            assertEquals(2, reflected.size());
            for (int i = 0; i < 2; i++) assertTrue(reflected.get(i) > 0 && reflected.get(i) < close.get(i));
            assertEquals(close, submittedTriangles(forest, false));
            camera.position(0, 1, 250).lookAt(0, 0, -20).update();
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            assertEquals(reflected, submittedTriangles(forest, false));
            camera.position(0, 1, 1050).lookAt(0, 0, -20).update();
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            var far = submittedTriangles(forest, false);
            assertEquals(2, far.size());
            for (int i = 0; i < 2; i++) assertTrue(far.get(i) > 0 && far.get(i) < reflected.get(i));
            assertEquals(reflected, submittedTriangles(forest, true));
            camera.position(0, 1, 0).lookAt(0, 0, -20).update();
            forest.prepareView(camera, false, 650, 1, false, 0, null, false, false);
            assertEquals(close, submittedTriangles(forest, false));
        } finally {
            forest.dispose();
        }
    }

    @Test
    void downwardViewRejectsACrownAboveTheTopEdgeButKeepsItWhenLookingUp() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var device = recordingDevice(new ArrayList<>());
        try {
            var stones = ShoreAssets.stones(forest);
            forest.plant(SceneryMesh.p(0, 0, -8), 16, .25);
            forest.prepare(device, new SceneryMesh(), MODELS, stones, lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1600, 1000)
                    .nearFar(.1f, 2000).fieldOfView(44).position(0, 2, 0);
            var copies = new ArrayList<Integer>();
            var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                        if (method.getName().equals("drawIndexed")) copies.add((int) args[1]);
                        return null;
                    });
            for (boolean down : new boolean[]{true, false, true}) {
                camera.direction(0, down ? -.9f : .5f, -.44f).update();
                forest.prepareView(camera, false, 1200, 1, false, 0, null, false, false);
                copies.clear();
                forest.drawNeedles(pass, false, 0);
                assertEquals(down ? List.of() : List.of(1), copies);
            }
        } finally {
            forest.dispose();
        }
    }

    @Test
    void oneVisibleRockDoesNotKeepTheFarSideOfItsBlockBehindThePlayer() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var device = recordingDevice(new ArrayList<>());
        try {
            var stones = ShoreAssets.stones(forest);
            // A single 192 m block with two equal stones at Z=24 and Z=168.
            var asset = ByteBuffer.allocate(8 + 2 * BasinTalus.SHAPES + 2 * 15);
            asset.putInt(BasinTalus.MAGIC).putShort((short) 0).putShort((short) 0).putShort((short) 2);
            for (int z : new int[]{8192, 57344}) {
                asset.putShort((short) 0).putShort((short) z).putFloat(0).putShort((short) 256);
                asset.put((byte) 0).putShort((short) 0).putShort((short) 0);
            }
            for (int i = 1; i < BasinTalus.SHAPES; i++) asset.putShort((short) 0);
            forest.prepareTalus(asset.array());
            forest.prepare(device, new SceneryMesh(), MODELS, stones, lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1280, 960)
                    .nearFar(.1f, 1000).position(0, 0, 96);
            var copies = new ArrayList<Integer>();
            var pass = (RenderPass) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{RenderPass.class}, (p, method, args) -> {
                        if (method.getName().equals("drawIndexed")) copies.add((int) args[1]);
                        return null;
                    });
            for (boolean mirror : new boolean[]{false, true}) for (int sign : new int[]{1, -1}) {
                camera.direction(0, 0, sign).update();
                forest.prepareView(camera, mirror, 900, 1, false, 0, null, false, false);
                copies.clear();
                forest.drawSolids(pass, mirror, 0, false);
                assertEquals(List.of(1), copies);
            }
        } finally {
            forest.dispose();
        }
    }

    @Test
    void lookingDownAndTurningRebuildsTheVisibleForestEvenWithNearlyIdenticalForwardVectors() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var device = recordingDevice(new ArrayList<>());
        try {
            var stones = ShoreAssets.stones(forest);
            forest.placeFittedStone(2, SceneryMesh.p(75, 0, 0), 1, .1, new double[2]);
            forest.prepare(device, new SceneryMesh(), MODELS, stones, lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1600, 800)
                    .fieldOfView(48).nearFar(.1f, 2000).position(0, 100, 0);
            for (boolean reflected : new boolean[]{false, true}) {
                camera.direction(0, -1, -.02f).update();
                assertTrue(forest.prepareView(camera, reflected, 900, 1, false, 0, null, false, false));
                assertFalse(submittedTriangles(forest, reflected).isEmpty());
                assertFalse(forest.prepareView(camera, reflected, 900, 1, false, 0, null, false, false));
                camera.direction(.02f, -1, 0).update();
                assertTrue(forest.prepareView(camera, reflected, 900, 1, true, 0, null, false, false));
                assertTrue(submittedTriangles(forest, reflected).isEmpty());
            }
        } finally {
            forest.dispose();
        }
    }

    @Test
    void crossingTheWaterlineKeepsWetRocksAndRebuildsDryBatchesEvenWithoutMoving() throws IOException {
        var lake = new LakeTerrain();
        var forest = new ForestStands(lake);
        var device = recordingDevice(new ArrayList<>());
        try {
            var stones = ShoreAssets.stones(forest);
            forest.placeFittedStone(2, SceneryMesh.p(1, -.25, -17), 1, .1, new double[2]);
            forest.placeFittedStone(4, SceneryMesh.p(-1, 9, -21), .7f, .33, new double[2]);
            forest.prepare(device, new SceneryMesh(), MODELS, stones, lake);
            var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(1000, 800)
                    .nearFar(.1f, 2000).position(0, 0, 0).lookAt(0, 0, -20).update();
            assertTrue(forest.prepareView(camera, false, 650, 1, false, 0, null, false, false));
            var shore = submittedTriangles(forest, false);
            forest.prepareView(camera, true, 650, 1, false, 0, null, false, false);
            var reflection = submittedTriangles(forest, true);
            assertTrue(forest.prepareView(camera, false, 650, 1, false, 0, null, true, false));
            var submerged = submittedTriangles(forest, false);
            assertFalse(submerged.isEmpty());
            assertTrue(shore.size() > submerged.size() && shore.containsAll(submerged));
            assertFalse(forest.prepareView(camera, false, 650, 1, false, 0, null, true, false));
            assertEquals(reflection, submittedTriangles(forest, true));
            assertTrue(forest.prepareView(camera, false, 650, 1, false, 0, null, false, false));
            assertEquals(shore, submittedTriangles(forest, false));
        } finally {
            forest.dispose();
        }
    }

    private static List<Integer> submittedTriangles(ForestStands forest, boolean reflected) {
        var draws = new ArrayList<Integer>();
        var pass = (RenderPass) Proxy.newProxyInstance(SceneryLodTest.class.getClassLoader(),
                new Class<?>[] {RenderPass.class}, (p, method, args) -> {
                    if (method.getName().equals("drawIndexed")) draws.add((int) args[0] * (int) args[1] / 3);
                    return null;
                });
        forest.drawSolids(pass, reflected, 0, false);
        forest.drawUnderstory(pass, reflected, 0);
        Collections.sort(draws);
        return draws;
    }

    private static GraphicsDevice recordingDevice(List<ByteBuffer> writes) {
        ClassLoader loader = SceneryLodTest.class.getClassLoader();
        return (GraphicsDevice) Proxy.newProxyInstance(loader, new Class<?>[] {GraphicsDevice.class}, (p, method, args) -> {
            if (method.getName().equals("createBuffer")) {
                int size = ((BufferDescriptor) args[0]).size();
                return Proxy.newProxyInstance(loader, new Class<?>[] {Buffer.class},
                        (buffer, m, a) -> m.getName().equals("size") ? size : null);
            }
            if (method.getName().equals("writeBuffer")) {
                var data = ((ByteBuffer) args[1]).duplicate();
                writes.add(ByteBuffer.allocate(data.remaining()).order(ByteOrder.nativeOrder()).put(data).flip());
                return null;
            }
            throw new AssertionError(method.getName());
        });
    }

}
