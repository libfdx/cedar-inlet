package io.github.libfdx.samples.cedarinlet;

import io.github.libfdx.assets.AssetLease;
import io.github.libfdx.assets.AssetManager;
import io.github.libfdx.assets.AssetScope;
import io.github.libfdx.assets.loaders.image.ImageData;
import io.github.libfdx.core.Disposable;

/**
 * Temporary scene inputs. Each batch only signals when the renderer can start its own work.
 * The render loop releases leases as soon as it has finished consuming the corresponding data.
 */
final class InletAssets implements Disposable {
    private final AssetManager manager;
    final AssetScope scene;
    Throwable failure;

    AssetLease<ImageData> sky, menu;
    AssetLease<byte[]> lighting, mammals;
    boolean previewReady, lightingReady, wildlifeReady;

    AssetLease<ImageData> paddlerColor, paddlerSurface;
    AssetLease<byte[]> paddlerModel;
    boolean paddlerReady;
    Throwable paddlerError;

    AssetLease<ImageData> morningSky;
    AssetLease<byte[]> morningLighting;
    boolean morningReady;
    Throwable morningError;

    InletAssets(AssetManager manager) {
        this.manager = manager;
        scene = manager.createScope();
        scene.onError(error -> {
            if (failure == null) failure = error;
        });
    }

    void requestPreview() {
        var preview = scene.createBatch();
        sky = preview.load("sky/evening-sky.jpg", ImageData.class);
        menu = preview.load("ui/inlet-menu.png", ImageData.class);
        preview.whenReady(() -> previewReady = true);
    }

    void releasePreview() {
        sky.dispose();
        menu.dispose();
        sky = menu = null;
    }

    void requestLighting() {
        var evening = scene.createBatch();
        lighting = evening.load("sky/evening.fdxibl", byte[].class);
        evening.whenReady(() -> lightingReady = true);
    }

    void releaseLighting() {
        lighting.dispose();
        lighting = null;
    }

    void requestWildlife() {
        var wildlife = scene.createBatch();
        mammals = wildlife.load("wildlife/shore-mammals.glb", byte[].class);
        wildlife.whenReady(() -> wildlifeReady = true);
    }

    void releaseWildlife() {
        mammals.dispose();
        mammals = null;
    }

    void requestPaddler() {
        var crew = scene.createBatch();
        paddlerModel = crew.load("canoe/paddler.glb", byte[].class);
        paddlerColor = crew.load("canoe/paddler.jpg", ImageData.class);
        paddlerSurface = crew.load("canoe/paddler-surface.png", ImageData.class);
        crew.whenReady(() -> paddlerReady = true, error -> paddlerError = error);
    }

    void releasePaddler() {
        if (paddlerColor != null) paddlerColor.dispose();
        if (paddlerSurface != null) paddlerSurface.dispose();
        paddlerModel.dispose();
        paddlerColor = paddlerSurface = null;
        paddlerModel = null;
        paddlerReady = false;
        paddlerError = null;
    }

    void requestMorning(boolean withProbe) {
        var morning = scene.createBatch();
        morningSky = morning.load("sky/morning-sky.jpg", ImageData.class);
        if (withProbe) morningLighting = morning.load("sky/morning.fdxibl", byte[].class);
        morning.whenReady(() -> morningReady = true, error -> morningError = error);
    }

    void releaseMorning() {
        morningSky.dispose();
        if (morningLighting != null) morningLighting.dispose();
        morningSky = null;
        morningLighting = null;
        morningReady = false;
        morningError = null;
    }

    void update() {
        manager.update(32, 1_500_000L);
    }

    @Override
    public void dispose() {
        // The manager closes its scope, including failed or pending batches.
        manager.dispose();
    }

    @Override
    public boolean isDisposed() {
        return manager.isDisposed();
    }

}
