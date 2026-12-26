package io.github.libfdx.samples.cedarinlet;

import io.github.libfdx.graphics.GraphicsDevice;
import io.github.libfdx.graphics.GraphicsFrame;
import io.github.libfdx.graphics.effects.PostProcessor;
import io.github.libfdx.graphics.g2d.TextureRegion;
import io.github.libfdx.graphics.target.OffscreenTarget;
import io.github.libfdx.graphics.texture.TextureFilter;
import io.github.libfdx.graphics.texture.TextureFormat;
import io.github.libfdx.ui.Ui;
import io.github.libfdx.ui.UiRoot;
import io.github.libfdx.ui.UiScope;

/** Keeps the last player image on the GPU while the observer flies. No frame readback. */
final class PlayerInset {
    private OffscreenTarget target;
    private TextureRegion picture;
    private int sourceWidth, sourceHeight;
    private float left, top, width, height;
    private boolean visible, hidden;

    boolean visible() {
        return visible && !hidden;
    }

    void showHud(boolean show) {
        hidden = !show;
        if (hidden) sourceWidth = 0;
    }

    void toggle() {
        visible = !visible;
        // A hidden preview may miss a resize while the observer is detached.
        if (!visible) sourceWidth = 0;
    }

    boolean needsFrame(int w, int h) {
        return visible() && (w != sourceWidth || h != sourceHeight);
    }

    void store(GraphicsDevice device, GraphicsFrame frame, PostProcessor player, UiRoot hud) {
        sourceWidth = frame.width();
        sourceHeight = frame.height();
        float scale = Math.min(1f / 3, 512f / Math.max(sourceWidth, sourceHeight));
        if (target == null)
            target = new OffscreenTarget(device, TextureFormat.RGBA8_UNORM, null, 1, TextureFilter.LINEAR);
        if (target.resize(Math.max(1, Math.round(sourceWidth * scale)), Math.max(1, Math.round(sourceHeight * scale)))) {
            picture = TextureRegion.rendered(target);
            hud.requestCompose();
        }
        var pass = target.begin(frame, true);
        try {
            player.present(pass);
        } finally {
            pass.end();
        }
    }

    boolean contains(UiRoot hud, int x, int y) {
        if (!visible() || picture == null) return false;
        float u = hud.uiX(x), v = hud.uiY(y);
        return u >= left - 3 && u < left + width + 3 && v >= top - 26 && v < top + height + 3;
    }

    void compose(UiScope ui, float w, float h, boolean focused) {
        if (!visible() || picture == null) return;
        float aspect = (float) target.width() / target.height();
        width = Math.min(480, Math.min(w * .31f, h * .35f * aspect));
        height = width / aspect;
        left = w - width - 14;
        top = left >= 735 ? 37 : w >= 570 ? 90 : 248;
        ui.panel(Ui.modifier().offset(left - 3, top - 26).size(width + 6, height + 29)
                .style(focused ? "brass" : "settingsPanel"), null);
        ui.panel(Ui.modifier().offset(left, top - 23).size(width, 23).style("settingsPanel"), null);
        String label = width < 204 ? (focused ? "Player active" : "Player")
                : focused ? "Player   ·   Controls active" : "Player   ·   Click to control";
        ui.text(label, Ui.modifier().offset(left + 7, top - 23).size(width - 10, 22).style("canoeText"));
        ui.image(picture, Ui.modifier().offset(left, top).size(width, height));
    }

    void release() {
        if (target != null) target.dispose();
        target = null;
        picture = null;
        sourceWidth = sourceHeight = 0;
        visible = false;
    }

}
