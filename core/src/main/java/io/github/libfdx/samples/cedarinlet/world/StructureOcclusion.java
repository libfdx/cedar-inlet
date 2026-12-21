package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.g3d.culling.OcclusionCuller3D;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.samples.cedarinlet.world.SceneryMesh.Point;

/** Stationary opaque surfaces from the two buildings, shared by main-eye selections. */
public final class StructureOcclusion {
    final OcclusionCuller3D faces = new OcclusionCuller3D(6);
    private Camera source;

    StructureOcclusion() {
        // Inset inside the solid log courses. Leave the entire swinging doorway,
        // jambs, glass, pitched gables and all window-height side openings clear.
        wall(-9.8, -10.4, -4.2, -10.4, 4.2);
        wall(-9.8, -4, -7.75, -4, 4.2);
        wall(-10, -10.2, -10, -4.2, Boathouse.SILL - .14);
        wall(-4, -10.2, -4, -4.2, Boathouse.SILL - .14);
    }

    private void wall(double x, double z, double u, double v, double top) {
        double bottom = Landing.PORCH_Y + .15;
        add(Boathouse.world(x,bottom,z), Boathouse.world(u,bottom,v),
                Boathouse.world(u,top,v), Boathouse.world(x,top,z), 16);
    }

    // Use the exported faces themselves. Neither a building box nor a projected
    // wall outline can prove that a doorway or a gap between machines is opaque.
    void surface(int material, Point a, Point b, Point c, Point d, float twiceArea) {
        if (material >= 90 || material == 53) return; // Swinging door, glass and snow-deformed sheets/apron.
        boolean fitting = Warehouse.isFitting(material);
        if (twiceArea < (fitting ? 1 : 6)) return;
        if (a.minus(b).length() < .6f || a.minus(c).length() < .6f) return;
        add(a, b, d, c, fitting ? 14 : 70);
    }

    private void add(Point a, Point b, Point c, Point d, double range) {
        faces.addQuad(vertex(a), vertex(b), vertex(c), vertex(d), range);
    }

    private static Vector3 vertex(Point p) {
        return Vector3.of(p.x(), p.y(), p.z());
    }

    /** Refresh only from the player lens. Reflections, shadow maps and surveys use their own visibility. */
    public void update(Camera camera, boolean enabled, double travel) {
        source = camera;
        var eye = camera.position();
        // The shore cache uses up to 20% overscan, the cloud view 16%.
        if (enabled && eye.x() > -120 && eye.x() < 80 && eye.z() > -90 && eye.z() < 120 && Math.abs(eye.y()) < 90)
            faces.update(camera, travel, 1.25);
        else faces.disable();
    }

    int mask(Camera camera, boolean reflected) {
        if (reflected || source == null || faces.mask() == 0) return 0;
        // A guarded bank changes the projection but retains the same eye.
        var a = camera.position();
        var b = source.position();
        return a.x() == b.x() && a.y() == b.y() && a.z() == b.z() && camera.near() <= source.near()
                ? faces.mask() : 0;
    }

}
