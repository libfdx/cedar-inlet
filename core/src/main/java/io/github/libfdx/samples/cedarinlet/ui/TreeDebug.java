package io.github.libfdx.samples.cedarinlet.ui;

import io.github.libfdx.samples.cedarinlet.world.ForestStands.FirDraws;
import io.github.libfdx.ui.Ui;
import io.github.libfdx.ui.UiScope;

import java.util.BitSet;

/** Main-view color draws. Keep a capture's counts until its replacement is actually drawn. */
public final class TreeDebug {
    private final FirDraws live = new FirDraws();
    private final FirDraws captured = new FirDraws();
    private final BitSet localIds = new BitSet();
    private int lastLocal = -1, lastMeshes, lastTriangles, lastLive, lastCached, lastBatches, lastBlending;
    private float remaining;
    private boolean active, colored, sampling;
    private String title = "", models = "", modelTypes = "", textures = "", textureTypes = "";

    /** Returns true when the old shore image must be replaced to record or remove the debug layer. */
    public boolean begin(boolean visible, boolean colors, float seconds) {
        boolean refresh = colored != colors || visible && !active;
        active = visible;
        colored = colors;
        sampling = visible && (refresh || (remaining -= seconds) <= 0);
        if (sampling) {
            live.clear();
            remaining = .25f;
        }
        return refresh;
    }

    public boolean colors() {
        return colored;
    }

    public FirDraws layer(boolean capture) {
        if (!active) return null;
        if (!capture) return sampling ? live : null;
        captured.clear();
        return captured;
    }

    /** Called after the main color pass and before UI composition. */
    public boolean update(boolean cached) {
        if (!sampling) return false;
        localIds.clear();
        localIds.or(live.localTrees);
        if (cached) localIds.or(captured.localTrees);
        int local = localIds.cardinality();
        int meshes = live.meshes + (cached ? captured.meshes : 0);
        int triangles = live.localTriangles + live.meshTriangles
                + (cached ? captured.localTriangles + captured.meshTriangles : 0);
        int saved = cached ? captured.cards : 0;
        int batches = live.cardBatches + (cached ? captured.cardBatches : 0);
        int blending = live.transitions + (cached ? captured.transitions : 0);
        if (local == lastLocal && meshes == lastMeshes && triangles == lastTriangles && live.cards == lastLive
                && saved == lastCached && batches == lastBatches && blending == lastBlending) return false;
        lastLocal = local;
        lastMeshes = meshes;
        lastTriangles = triangles;
        lastLive = live.cards;
        lastCached = saved;
        lastBatches = batches;
        lastBlending = blending;
        title = "Tree submissions   ·   " + number(blending) + " blending";
        models = "3D trees   " + number(local + meshes) + "   ·   " + number(triangles) + " tris";
        modelTypes = number(local) + " local  +  " + number(meshes) + " instanced";
        textures = "Texture trees   " + number(live.cards + saved) + "   ·   " + number(batches)
                + (batches == 1 ? " batch" : " batches");
        textureTypes = number(live.cards) + " live  +  " + number(saved) + " cached";
        return true;
    }

    private static String number(int value) {
        if (value < 1000) return Integer.toString(value);
        return number(value / 1000) + "," + Integer.toString(1000 + value % 1000).substring(1);
    }

    public void compose(UiScope ui, float width, boolean touch, float toolbarBottom) {
        float w = Math.min(276, width - 20);
        float y = touch ? (width >= w + 152 ? 8 : 60) : toolbarBottom;
        composeAt(ui, 10, y, w);
    }

    public void composeAt(UiScope ui, float x, float y, float w) {
        ui.stack(Ui.modifier().offset(x, y).size(w, 106), box -> {
            box.panel(Ui.modifier().size(w, 106).style("canoeHint"), null);
            line(box, w, 0, title, "canoeText");
            line(box, w, 1, models, "treeMesh");
            line(box, w, 2, modelTypes, "treeMesh");
            line(box, w, 3, textures, "treeCard");
            line(box, w, 4, textureTypes, "treeCard");
        });
    }

    private static void line(UiScope box, float width, int row, String text, String style) {
        box.text(text, Ui.modifier().offset(10, 4 + row * 20).size(width - 14, 20).style(style));
    }

}
