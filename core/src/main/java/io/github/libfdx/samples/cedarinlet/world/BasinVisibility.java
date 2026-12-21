package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.g3d.terrain.TerrainHorizon3D;
import io.github.libfdx.math.spatial.BoundingBox;
import java.util.Arrays;

/** Visibility from the player's eye and the lake reflection, derived from the surveyed ground. */
public final class BasinVisibility implements TerrainHorizon3D.HeightField {
    private static final int SIDE = MountainBasin.SAMPLES - 1;
    private static final int STRIDE = SIDE + 1;
    static final double REFLECTION_SLICE = 2;
    private static final double TRAVEL_XZ = 6, TRAVEL_Y = 1;
    private final float[] floor = new float[SIDE * SIDE];
    private final int[] gaps = new int[STRIDE * STRIDE];
    private boolean gapsDirty = true;
    private final TerrainHorizon3D horizon;
    private double eyeX, eyeY, eyeZ;
    public boolean enabled = true;
    StructureOcclusion structures;

    /** Resolve the solid structures for this eye independently of the mountain visibility switch. */
    public boolean hasOccluders() {
        return structures != null && structures.faces.mask() != 0;
    }

    public boolean behindStructure(BoundingBox box) {
        return hasOccluders() && structures.faces.intersectingOccluders(box, structures.faces.mask()) < 0;
    }

    public boolean skyBlocked() {
        return structures != null && structures.faces.coversView();
    }

    public void prepareStructures(Camera camera, boolean visible, double travel) {
        if (structures != null) structures.update(camera, visible, travel);
    }

    /** Cache static bounds in stable slot order. Turning does not change a terrain sightline. */
    static final class VisibilityCache {
        private int[] results = new int[0];
        private BasinVisibility owner;
        private double[] heights;

        void trackHeights() {
            heights = new double[results.length];
            Arrays.fill(results, 0);
        }

        // Used after hidden() has resolved this cell for the current horizon.
        double height(int index, boolean reflected) {
            return heights == null ? Double.NEGATIVE_INFINITY : heights[index * 2 + (reflected ? 1 : 0)];
        }

        void reserve(int count) {
            if (results.length >= 2 * count) return;
            results = Arrays.copyOf(results, 2 * count);
            if (heights != null) heights = Arrays.copyOf(heights, 2 * count);
        }

        boolean hidden(BasinVisibility basin, BoundingBox bounds, int index, boolean reflected) {
            if (basin != owner) {
                if (owner != null) Arrays.fill(results, 0);
                owner = basin;
            }
            int revision = basin.revision();
            if (revision == 0) return false;
            int slot = index * 2 + (reflected ? 1 : 0);
            int previous = results[slot];
            if (Math.abs(previous) != revision) {
                if (heights != null) {
                    heights[slot] = basin.horizon.occlusionHeight(bounds, reflected);
                    previous = bounds.max().y() < heights[slot] ? -revision : revision;
                } else previous = basin.hidden(bounds, reflected) ? -revision : revision;
                results[slot] = previous;
            }
            return previous < 0;
        }

    }

    BasinVisibility() {
        Arrays.fill(floor, Float.NEGATIVE_INFINITY);
        double[] ranges = new double[48];
        for (int i = 0; i < ranges.length; i++) ranges[i] = 70 * Math.pow(1.125, i);
        horizon = new TerrainHorizon3D(384, ranges, TRAVEL_XZ, TRAVEL_Y, 8);
    }

    void cell(int row, int col, double min) {
        // Only dry, continuous terrain can occlude. Reserve the mountain reduction's
        // 4.5 m error budget and half a metre for rounding at the survey boundary.
        floor[row * SIDE + col] = min >= 6 && Double.isFinite(min) ? (float) min - 5 : Float.NEGATIVE_INFINITY;
        gapsDirty = true;
        horizon.invalidate();
    }

    private static double columnAt(double x, double z) {
        return (x * MountainBasin.COS - z * MountainBasin.SIN) / MountainBasin.SPACING + SIDE * .5;
    }

    private static double rowAt(double x, double z) {
        return (x * MountainBasin.SIN + z * MountainBasin.COS) / MountainBasin.SPACING + SIDE * .5;
    }

    private static boolean surveyed(double col, double row, double r) {
        return col >= r && row >= r && col + r < SIDE && row + r < SIDE;
    }

    @Override
    public double minimumHeight(double x, double z, double radius) {
        double col = columnAt(x, z), row = rowAt(x, z);
        double r = radius / MountainBasin.SPACING;
        if (!surveyed(col, row, r)) return Double.NEGATIVE_INFINITY;
        int lastRow = (int) (row + r), lastCol = (int) (col + r);
        float low = Float.POSITIVE_INFINITY;
        for (int i = (int) (row - r); i <= lastRow; i++) {
            for (int j = (int) (col - r); j <= lastCol; j++) {
                low = Math.min(low, floor[i * SIDE + j]);
            }
        }
        return low;
    }

    // A projected stand can span thousands of survey cells. A summed-area table
    // counts wet or unknown cells once per terrain change, independently of the eye.
    private void indexGaps() {
        for (int row = 0; row < SIDE; row++) {
            int count = 0;
            int above = row * STRIDE;
            for (int col = 0; col < SIDE; col++) {
                if (floor[row * SIDE + col] <= REFLECTION_SLICE) count++;
                gaps[above + STRIDE + col + 1] = gaps[above + col + 1] + count;
            }
        }
        gapsDirty = false;
    }

    boolean dryFootprint(double x, double z, double radius) {
        double col = columnAt(x, z), row = rowAt(x, z);
        double r = radius / MountainBasin.SPACING;
        if (!surveyed(col, row, r)) return false;
        if (gapsDirty) indexGaps();
        int top = (int) (row - r) * STRIDE, bottom = ((int) (row + r) + 1) * STRIDE;
        int left = (int) (col - r), right = (int) (col + r) + 1;
        return gaps[bottom + right] - gaps[bottom + left] == gaps[top + right] - gaps[top + left];
    }

    public void update(double x, double y, double z) {
        if (horizon.covers(x, y, z, -y)) return;
        eyeX = x;
        eyeY = y;
        eyeZ = z;
        horizon.begin(x, y, z, -y, 1, 240);
        horizon.finish(this, -4);
    }

    // From high above the lake most reflected rays are still below the clip plane at
    // the first horizon band. Test where the whole stand crosses a slice just above
    // water instead. Only continuous dry ground can block every ray in this footprint.
    boolean reflectedCanopyHidden(BoundingBox bounds, float maxHeight) {
        if (eyeY < 60 || maxHeight <= 0 || !covers(eyeX, eyeY, eyeZ)) return false;
        var lo = bounds.min();
        var hi = bounds.max();
        // Expand the upright stand for a rolled crown at the pole and wind.
        double pad = .5 * maxHeight + .5;
        if (lo.y() - pad <= REFLECTION_SLICE) return false;
        // Along a segment from -height to y the crossing fraction is (height + slice)
        // / (height + y). Include both extremes of the cached eye's vertical travel.
        double first = (eyeY - TRAVEL_Y + REFLECTION_SLICE) / (eyeY - TRAVEL_Y + hi.y() + pad);
        double last = (eyeY + TRAVEL_Y + REFLECTION_SLICE) / (eyeY + TRAVEL_Y + lo.y() - pad);
        double dx = (lo.x() + hi.x()) * .5 - eyeX, dz = (lo.z() + hi.z()) * .5 - eyeZ;
        double middle = (first + last) * .5;
        double halfSpan = (hi.x() - lo.x() + hi.z() - lo.z()) * .5 + 2 * pad;
        double radius = TRAVEL_XZ + last * halfSpan + (last - first) * .5 * (Math.abs(dx) + Math.abs(dz));
        return dryFootprint(eyeX + middle * dx, eyeZ + middle * dz, radius);
    }

    boolean covers(double x, double y, double z) {
        return enabled && horizon.covers(x, y, z, -y);
    }

    public int revision() {
        return enabled ? horizon.revision() : 0;
    }

    public boolean hidden(BoundingBox bounds, boolean reflected) {
        return enabled && horizon.hidden(bounds, reflected);
    }

}
