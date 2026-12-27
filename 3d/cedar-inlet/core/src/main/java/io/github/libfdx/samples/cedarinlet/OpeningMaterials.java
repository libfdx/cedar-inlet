package io.github.libfdx.samples.cedarinlet;

import io.github.libfdx.assets.AssetBatch;
import io.github.libfdx.assets.AssetLease;
import io.github.libfdx.assets.AssetScope;
import io.github.libfdx.assets.loaders.image.ImageData;
import io.github.libfdx.samples.cedarinlet.world.Boathouse;
import io.github.libfdx.samples.cedarinlet.world.Warehouse;

import java.util.ArrayDeque;
import java.util.List;

/** Keep a bounded number of material images in flight. A slow map never blocks an independent ready map. */
final class OpeningMaterials {
    static final List<String> FILES = List.of(
            "structures/cedar.jpg", "terrain/alpine-meadow.jpg", "terrain/alpine-headwall.png",
            "forest/fir-needles.png", "forest/pine-bark.jpg", "terrain/basin.jpg",
            "water/wind-ripples.png", "structures/timber-surface.jpg", "terrain/moss-stones.jpg",
            "terrain/shore-materials.jpg", Warehouse.LIGHT, Warehouse.MORNING, Warehouse.CONTACT,
            Warehouse.VOLUME, Warehouse.TRANSFER, Warehouse.SURFACES, Warehouse.PROBES, Warehouse.FINISH,
            Warehouse.PRINT, Warehouse.GLASS, Warehouse.WINDOW_VIEWS, Warehouse.PLASTER, Warehouse.NORMALS,
            "forest/fir-crowns.png", "forest/fir-crown-normals.png", "sky/cloud-density.png",
            "wildlife/mammal-coats.jpg", "wildlife/bird-plumage.jpg", "wildlife/mammal-gaits.png",
            "terrain/basin-relief.jpg", "terrain/basin-canopy.png", "terrain/shore-deposits.png",
            "terrain/surface-heights.png", "terrain/shore-geology.jpg", Boathouse.PORCH_DEPTH);

    record Upload(AssetLease<ImageData> image, AssetLease<ImageData> channels) {
        String path() {
            return image.descriptor().path();
        }

        void release() {
            image.dispose();
            if (channels != null) channels.dispose();
        }

    }

    private final AssetScope scene;
    private final int limit;
    private final ArrayDeque<Upload> ready = new ArrayDeque<>();
    private int requested;
    private int uploaded;
    private AssetBatch pair;
    private AssetLease<ImageData> channels;

    OpeningMaterials(AssetScope scene, int limit) {
        this.scene = scene;
        this.limit = limit;
        refill();
    }

    private void refill() {
        // A single upload can require both an image and its packed channels.
        while (requested < FILES.size() && (requested - uploaded < limit || (limit == 1 && pair != null))) {
            String path = FILES.get(requested++);
            AssetBatch batch = pair == null ? scene.createBatch() : pair;
            var image = batch.load(path, ImageData.class);
            // These channels are packed into the next map.
            if (path.equals("terrain/basin-relief.jpg") || path.equals("terrain/surface-heights.png")) {
                channels = image;
                pair = batch;
                continue;
            }
            Upload upload = new Upload(image, channels);
            batch.whenReady(() -> ready.addLast(upload));
            pair = null;
            channels = null;
        }
    }

    /** Keep the same upload at the front while its channel packing yields between frames. */
    Upload next() {
        return ready.peekFirst();
    }

    /** The caller releases each upload after the last CPU and GPU consumer finishes. */
    int finishUpload() {
        var done = ready.removeFirst();
        uploaded += done.channels() == null ? 1 : 2;
        refill();
        return uploaded;
    }

}
