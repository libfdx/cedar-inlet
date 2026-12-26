package io.github.libfdx.samples.cedarinlet.world;

/** A stand of tussocks. All levels share the same roots, outward growth and tip heights. */
final class GrassBlades {
    static final int MATERIAL = 46, LEVELS = 5;
    static final double RADIUS = 3.15;
    // Planted blades and seed heads at the steepest grade. InstanceBatch
    // adds a fixed margin for gusts, snow and the subpixel stalk edge.
    static final double TUSSOCK_RADIUS = 1.;
    // Interleaved metres on the supporting triangle. The first crowns are scattered across the stand.
    static final double[] ROOTS = {-.62,.46, 1.28,.77, -1.33,-.87, .51,-1.49, -.20,1.77,
            2.04,-.24, .24,.19, -1.86,.60, .73,1.59, -.49,-1.69, 1.63,-.97, -.90,1.20,
            -.14,-.65, -.99,-.09, .66,-.67};

    private GrassBlades() {}

    // grassSurface collapses the entire fan at this distance. Placements
    // allow camera travel, live selection only needs rounding slack.
    static boolean withinTuftRange(double x, double y, double z, double scale, double margin) {
        double range = 13.4 + 3.54 * scale + margin;
        return x * x + y * y + z * z <= range * range;
    }

    // grassSurface collapses each stand at 2.0 (mirror 1.52) times focal length,
    // scaled by its yaw. The grass list can outlive an 8 m / 1% move, then the
    // enclosing view another 2.5 m / 1.2%. Cover both at the shortest yaw scale.
    static double visibleRange(float focal, boolean reflected) {
        return (reflected ? 1.52 : 2.) * 1.025 + 11 / (.88 * focal);
    }


}
