package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.samples.cedarinlet.render.Backdrop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.CameraProjection;
import io.github.libfdx.graphics.g3d.culling.FrustumCuller3D;
import io.github.libfdx.graphics.g3d.reflection.CaptureHistory3D;
import io.github.libfdx.graphics.texture.TextureOrigin;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.math.spatial.BoundingBox;
import org.junit.jupiter.api.Test;

class BasinVisibilityTest {
    @Test
    void indexedReflectionFootprintsMatchFullHeightScansAfterEdits() {
        var basin = new BasinVisibility();
        assertFalse(basin.dryFootprint(0, 0, 0));
        int side = MountainBasin.SAMPLES - 1;
        for (int row = 0; row < side; row++) {
            for (int col = 0; col < side; col++) basin.cell(row, col, 80);
        }
        assertTrue(basin.dryFootprint(0, 0, 8999));
        assertFalse(basin.dryFootprint(0, 0, 9000));
        basin.cell(0, side - 1, 7);
        assertFalse(basin.dryFootprint(0, 0, 8999));
        var random = new java.util.Random(812);
        for (int i = 0; i < 300; i++) {
            basin.cell(random.nextInt(side), random.nextInt(side), i % 2 == 0 ? 0 : Double.NaN);
        }
        for (int i = 0; i < 2000; i++) {
            double x = random.nextDouble() * 20000 - 10000;
            double z = random.nextDouble() * 20000 - 10000;
            double radius = random.nextDouble() * 1200;
            assertEquals(basin.minimumHeight(x, z, radius) > BasinVisibility.REFLECTION_SLICE,
                    basin.dryFootprint(x, z, radius));
        }
    }

    @Test
    void aerialReflectionNeedsDryGroundAcrossTheEntireProjectedStand() {
        var basin = new BasinVisibility();
        // The reflected ray from -500 m to +500 m crosses the water halfway to
        // the stand. Only the crossing is surveyed, not the tree roots.
        float x = (float) (2000 * MountainBasin.COS), z = (float) (-2000 * MountainBasin.SIN);
        var stand = box(x, 500, z);
        for (int row = 158; row <= 161; row++) {
            for (int col = 176; col <= 179; col++) basin.cell(row, col, 50);
        }
        basin.update(0, 500, 0);
        assertFalse(basin.hidden(stand, true));
        assertTrue(basin.reflectedCanopyHidden(stand, 16));
        assertFalse(basin.reflectedCanopyHidden(box(x, 12, z), 16));
        assertFalse(basin.reflectedCanopyHidden(box(-x, 500, -z), 16));
        assertFalse(basin.reflectedCanopyHidden(stand, 0));
        int revision = basin.revision();
        basin.update(6, 501, 0);
        assertEquals(revision, basin.revision());
        assertTrue(basin.reflectedCanopyHidden(stand, 16));
        basin.enabled = false;
        assertFalse(basin.reflectedCanopyHidden(stand, 16));
        basin.enabled = true;
        // A wet edge invalidates the previous proof, even with a dry centre.
        basin.cell(159, 178, 0);
        assertFalse(basin.reflectedCanopyHidden(stand, 16));
        basin.update(0, 500, 0);
        assertFalse(basin.reflectedCanopyHidden(stand, 16));
        basin.update(0, 5, 0);
        assertFalse(basin.reflectedCanopyHidden(stand, 16));
    }

    @Test
    void ridgeHidesOnlyObjectsEntirelyBehindItsSilhouette() {
        var basin = new BasinVisibility();
        for (int row = 160; row < 164; row++) {
            for (int col = 168; col < 172; col++) basin.cell(row, col, 170);
        }
        double east = 10 * MountainBasin.SPACING, south = 2 * MountainBasin.SPACING;
        float x = (float) (east * MountainBasin.COS + south * MountainBasin.SIN);
        float z = (float) (-east * MountainBasin.SIN + south * MountainBasin.COS);
        var behind = box(3 * x, 25, 3 * z);
        var index = new GroundBlockIndex(32);
        index.add((int) Math.floor(3 * x / MeadowPatches.METRES), (int) Math.floor(3 * z / MeadowPatches.METRES), behind, 1, 0);
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(960, 540)
                .nearFar(.1f, 5000).position(0, 2, 0).direction(x, 0, z).update();
        var frustum = new FrustumCuller3D();
        frustum.update(camera);
        assertEquals(2, index.select(frustum, 0, 2, 0, 5000));
        basin.update(0, 2, 0);
        assertTrue(basin.hidden(behind, false));
        assertFalse(basin.hidden(behind, true));
        assertTrue(index.hidden(basin, behind, 0, false));
        assertFalse(index.hidden(basin, behind, 0, true));
        assertTrue(index.hidden(basin, behind, 0, false));
        assertTrue(basin.hidden(box(3 * x, 80, 3 * z), true));
        assertFalse(basin.hidden(box(3 * x, 800, 3 * z), true));
        assertFalse(basin.hidden(box(x / 2, 25, z / 2), false));
        assertFalse(basin.hidden(box(3 * x, 800, 3 * z), false));
        basin.update(3 * x, 2, 3 * z);
        assertFalse(basin.hidden(behind, false));
        assertFalse(index.hidden(basin, behind, 0, false));
    }

    @Test
    void elevatedEyeRejectsAHiddenLakeButKeepsUnsurveyedGapsAndLayerChanges() {
        var basin = new BasinVisibility();
        for (int row = 158; row < 162; row++) {
            for (int col = 168; col < 172; col++) basin.cell(row, col, 128);
        }
        float x = (float) (1500 * MountainBasin.COS), z = (float) (-1500 * MountainBasin.SIN);
        var water = box(x, 0, z);
        basin.update(0, 165, 0);
        assertTrue(basin.hidden(water, false));
        assertFalse(basin.hidden(water, true));
        int revision = basin.revision();
        basin.update(2, 165, 2);
        assertEquals(revision, basin.revision());
        basin.enabled = false;
        assertFalse(basin.hidden(water, false));
        basin.enabled = true;
        for (int col = 168; col < 172; col++) basin.cell(159, col, Double.NaN);
        assertFalse(basin.hidden(water, false));
        basin.update(0, 165, 0);
        assertFalse(basin.hidden(water, false));
    }

    @Test
    void cameraClearanceUsesNearbyTerrainEvenWhenLookingAway() {
        var points = new float[6 * SceneryMesh.FLOATS];
        for (int i = 0; i < 6; i++) {
            points[i * SceneryMesh.FLOATS] = (i < 3 ? 0 : 3000) + (i % 3 == 1 ? 4 : 0);
            points[i * SceneryMesh.FLOATS + 1] = i < 3 ? 50 : 1600;
            points[i * SceneryMesh.FLOATS + 2] = i % 3 == 2 ? 4 : 0;
        }
        var ground = new SceneryCells(points, 0, 6, 352);
        var camera = new Camera().position(2, 900, 2).direction(0, 0, -1);
        assertEquals(850, ground.clearance(camera, 1024), .15);
        assertEquals(75, ground.clearance(camera, 75));
        camera.position(3002, 1600, 2);
        assertEquals(0, ground.clearance(camera, 1024));
    }

    @Test
    void liveCanopyFollowsFieldOfViewAndIncludesStandsCrossingTheBoundary() {
        float radius = Backdrop.liveCanopyRadius(800, 900);
        assertEquals(radius, Backdrop.liveCanopyRadius(1600, 1800), .001f);
        assertTrue(Backdrop.liveCanopyRadius(1600, 900) > radius);
        assertFalse(Backdrop.distant(box(140, 12, 0), 0, 0, radius));
        assertTrue(Backdrop.distant(box(1200, 12, 0), 0, 0, radius));
        assertFalse(Backdrop.distant(box(radius + 1, 10, 0), 0, 0, radius));
        assertTrue(Backdrop.distant(box(radius + 3, 10, 0), 0, 0, radius));
    }

    @Test
    void slowOrbitAlternatesOnlyAfterAStationaryReflection() {
        var camera = new Camera().projection(CameraProjection.PERSPECTIVE).viewport(2400, 1080)
                .position(2, 5, 1).direction(-.19f, -.4f, -1).update();
        var reflection = new CaptureHistory3D();
        assertFalse(Backdrop.canAlternateWithReflection(.15f, camera, reflection));
        reflection.publish(camera, camera, 1200, 540, TextureOrigin.TOP_LEFT, 1, 12, 1.5);
        assertTrue(Backdrop.canAlternateWithReflection(.09f, camera, reflection));
        assertFalse(Backdrop.canAlternateWithReflection(.089f, camera, reflection));
        camera.position(2.001f, 5, 1).update();
        assertFalse(Backdrop.canAlternateWithReflection(.15f, camera, reflection));
        camera.position(2, 5, 1).direction(-.189f, -.4f, -1).update();
        assertFalse(Backdrop.canAlternateWithReflection(.15f, camera, reflection));
    }

    @Test
    void partialImmersionKeepsTheDistantShoreOnlyWhenTheNearFloorIsLive() {
        assertTrue(Backdrop.canReuseShore(0, true));
        assertTrue(Backdrop.canReuseShore(.001f, false));
        assertTrue(Backdrop.canReuseShore(.999f, false));
        assertFalse(Backdrop.canReuseShore(.5f, true));
        assertFalse(Backdrop.canReuseShore(1, false));
        assertFalse(Backdrop.canReuseShore(1, true));
    }

    @Test
    void firBlocksUseClosestPointAndTallestCrownIncludingReflections() {
        // A 16 m crown with a 100 px focal length fades to zero at a kilometre.
        var stand = box(1001, 20, 0);
        assertTrue(ForestStands.visibleCardSize(stand, 0, 20, 0, 16, 100));
        assertFalse(ForestStands.visibleCardSize(stand, -2, 20, 0, 16, 100));
        assertTrue(ForestStands.visibleCardSize(stand, -2, 20, 0, 17, 100));
        assertTrue(ForestStands.visibleCardSize(stand, 1001, 20, 0, 16, 100));
        assertTrue(ForestStands.visibleCardSize(stand, 0, 40, 0, 16, 100));
        assertFalse(ForestStands.visibleCardSize(stand, 0, -40, 0, 16, 100));
        assertFalse(ForestStands.visibleCardSize(stand, 0, 20, 500, 16, 100));
    }

    @Test
    void detailCullingKeepsWindAndCameraTravelOnBothSidesOfTheHorizon() {
        var tree = new SceneryMesh.FirBounds(3, 8, 8, new SceneryMesh.CrownFootprint());
        assertTrue(ForestStands.beyondFir(7, 0, 1, tree));
        assertFalse(ForestStands.beyondFir(7, 0, 1.5, tree));
        for (int degrees = -90; degrees <= 90; degrees++) {
            double y = Math.sin(Math.toRadians(degrees));
            double reach = 3 * Math.cos(Math.toRadians(degrees)) + 8 * Math.abs(y);
            // The camera can travel 2.5 m before rebuilding a reflected batch.
            assertFalse(ForestStands.beyondFir(reach + 2.5 + 1, y, 1, tree));
            assertTrue(ForestStands.beyondFir(reach + 4, y, 1, tree));
        }
    }

    @Test
    void localLightingKeepsTreesWhoseCrownsCanReachTheMap() {
        var projection = new ForestStands.LocalProjection();
        assertTrue(projection.update(0, 0, 1, 0));
        assertFalse(projection.update(0, 0, 1, 0));
        assertTrue(projection.intersects(44, 8, -44, 9, 8.5f, true));
        assertFalse(projection.intersects(45, 8, 0, 9, 8.5f, true));
        assertTrue(projection.intersects(-32, 8, 40, 9, 8.5f, false));
        assertTrue(projection.intersects(-32, 8, 75, 9, 8.5f, false));
        assertFalse(projection.intersects(-32, 8, 110, 9, 8.5f, false));
        assertFalse(projection.intersects(-32, 8, -45, 9, 8.5f, false));
        assertFalse(projection.intersects(38, 8, 8, 9, 8.5f, false));
        assertTrue(projection.intersects(38, 16, 8, 18, 17, false));
        assertTrue(projection.update(1, 0, 0, 0));
        assertFalse(projection.intersects(-32, 8, 75, 9, 8.5f, false));
        assertFalse(projection.intersects(0, 34, 0, 4, 6, false));
        assertTrue(projection.update(1, 0, 0, 30));
        assertTrue(projection.intersects(0, 34, 0, 4, 6, false));
        assertTrue(projection.update(0, 1, 0, 0));
        assertTrue(projection.intersects(0, 0, 90, 4, 6, false));
    }

    @Test
    void surveyUsesTheLightVolumeAndResolutionInsteadOfViewerDistance() {
        var volume = new ForestStands.LocalProjection();
        volume.update(0, 0, 1, 0);
        assertTrue(volume.intersects(box(124, 2, -32), 100, 0));
        assertFalse(volume.intersects(box(124, 2, -40), 100, 0));
        assertFalse(volume.intersects(box(129, 2, 0), 100, 0));
        assertTrue(volume.intersects(box(100, 2, 98), 100, 0));
        assertFalse(volume.intersects(box(100, 2, 104), 100, 0));
        assertFalse(volume.intersects(box(100, 31, 0), 100, 0));
        assertTrue(volume.withinHalfTexel(.01f));
        assertFalse(volume.withinHalfTexel(.02f));
        assertEquals(2, ForestStands.stoneLevel(3.99f));
        assertEquals(1, ForestStands.stoneLevel(4));
        assertEquals(0, ForestStands.stoneLevel(12));
    }

    private static BoundingBox box(float x, float y, float z) {
        return BoundingBox.of(Vector3.of(x - 2, y - 2, z - 2), Vector3.of(x + 2, y + 2, z + 2));
    }

}
