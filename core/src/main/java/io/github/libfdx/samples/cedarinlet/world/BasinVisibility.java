package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.graphics.g3d.terrain.TerrainHorizon3D;
import io.github.libfdx.math.BoundingBox;
import java.util.Arrays;

/** Visibility from the player's eye and the lake reflection, derived from the surveyed ground. */
public final class BasinVisibility implements TerrainHorizon3D.HeightField {
    private static final int SIDE = MountainBasin.SAMPLES - 1;
    private final float[] floor = new float[SIDE * SIDE];
    private final TerrainHorizon3D horizon;
    public boolean enabled = true;

    /** Cache static bounds in stable slot order. Turning does not change a terrain sightline. */
    static final class VisibilityCache {
        private int[] results = new int[0];
        private BasinVisibility owner;

        void reserve(int count) {
            if (results.length < 2 * count) results = Arrays.copyOf(results, 2 * count);
        }

        boolean hidden(BasinVisibility basin, BoundingBox bounds, int index, boolean reflected) {
            if (basin != owner) {
                if (owner != null) Arrays.fill(results, 0);
                owner = basin;
            }
            int revision = basin.revision();
            int slot = index * 2 + (reflected ? 1 : 0);
            int previous = results[slot];
            if (Math.abs(previous) != revision) {
                previous = basin.hidden(bounds, reflected) ? -revision : revision;
                results[slot] = previous;
            }
            return previous < 0;
        }

    }

    BasinVisibility() {
        Arrays.fill(floor, Float.NEGATIVE_INFINITY);
        double[] ranges = new double[48];
        for (int i = 0; i < ranges.length; i++) ranges[i] = 70 * Math.pow(1.125, i);
        horizon = new TerrainHorizon3D(384, ranges, 6, 1, 8);
    }

    void cell(int row, int col, double min) {
        // Only dry, continuous terrain can occlude. Reserve the mountain reduction's
        // 4.5 m error budget and half a metre for rounding at the survey boundary.
        floor[row * SIDE + col] = min >= 6 && Double.isFinite(min) ? (float) min - 5 : Float.NEGATIVE_INFINITY;
        horizon.invalidate();
    }

    @Override
    public double minimumHeight(double x, double z, double radius) {
        double col = (x * MountainBasin.COS - z * MountainBasin.SIN) / MountainBasin.SPACING + SIDE * .5;
        double row = (x * MountainBasin.SIN + z * MountainBasin.COS) / MountainBasin.SPACING + SIDE * .5;
        double r = radius / MountainBasin.SPACING;
        if (col < r || row < r || col + r >= SIDE || row + r >= SIDE) return Double.NEGATIVE_INFINITY;
        int lastRow = (int) (row + r), lastCol = (int) (col + r);
        float low = Float.POSITIVE_INFINITY;
        for (int i = (int) (row - r); i <= lastRow; i++) {
            for (int j = (int) (col - r); j <= lastCol; j++) {
                low = Math.min(low, floor[i * SIDE + j]);
            }
        }
        return low;
    }

    public void update(double x, double y, double z) {
        if (horizon.covers(x, y, z, -y)) return;
        horizon.begin(x, y, z, -y, 1, 240);
        horizon.finish(this, -4);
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
