package io.github.libfdx.samples.cedarinlet.world;

import io.github.libfdx.graphics.g3d.culling.FrustumCuller3D;
import io.github.libfdx.graphics.g3d.culling.InstanceRangeIndex;
import io.github.libfdx.math.spatial.BoundingBox;

/** Eight-by-eight sectors in the ground catalogue, with separate eye and mirror terrain tests. */
final class GroundBlockIndex {
    private static final int SIDE = 8;
    private final int limit, width;
    private final InstanceRangeIndex index;
    private final InstanceRangeIndex.Selection selection = new InstanceRangeIndex.Selection();
    int[] ranges = selection.ranges();
    private final BasinVisibility.VisibilityCache horizon = new BasinVisibility.VisibilityCache();

    GroundBlockIndex(int limit) {
        this.limit = limit;
        width = (2 * limit + SIDE - 1) / SIDE;
        index = new InstanceRangeIndex(width * width);
    }

    void add(int x, int z, BoundingBox bounds, double scale, double padding) {
        int cell = ((z + limit) / SIDE) * width + (x + limit) / SIDE;
        index.add(cell, bounds, scale, padding);
    }

    /** Consume immediately. The following view reuses the range storage. */
    int select(FrustumCuller3D frustum, double x, double y, double z, double reach) {
        horizon.reserve(index.size());
        index.select(selection, frustum, x, y, z, reach);
        ranges = selection.ranges();
        return 2 * selection.rangeCount();
    }

    boolean hidden(BasinVisibility basin, BoundingBox bounds, int block, boolean reflected) {
        return horizon.hidden(basin, bounds, block, reflected);
    }

}
