package io.github.libfdx.samples.cedarinlet;

import io.github.libfdx.graphics.g2d.TextureRegion;
import io.github.libfdx.ui.Ui;
import io.github.libfdx.ui.UiContent;
import io.github.libfdx.ui.UiScope;
import io.github.libfdx.ui.style.UiColor;

final class InletMenu {
    private InletMenu() {
    }

    static void start(UiScope ui, TextureRegion landscape, float width, float height,
                      Runnable play, Runnable settings, Runnable benchmark) {
        float w = Math.max(1, Math.min(400, width - 24));
        float room = Math.max(1, height - 24);
        // Keep the title and full-size touch targets when browser controls leave little vertical space.
        boolean paired = room < 278 && w >= 292;
        float pad = paired ? 14 : 18;
        float gap = paired ? 8 : 10;
        float row = paired ? 44 : 46;
        int rows = paired ? 2 : 3;
        float body = 2 * pad + rows * row + (rows - 1) * gap;
        card(ui, landscape, w, room, w * .33f, body, actions -> {
            float inner = w - 2 * pad;
            float secondary = paired ? (inner - gap) / 2 : inner;
            float y = pad + row + gap;
            actions.button("Play", Ui.modifier().offset(pad, pad).size(inner, row).style("launchButton"), play);
            actions.button("Settings", Ui.modifier().offset(pad, y).size(secondary, row).style("inletSettings"), settings);
            actions.button("Benchmark", Ui.modifier().offset(paired ? pad + secondary + gap : pad, paired ? y : y + row + gap)
                    .size(secondary, row).style("inletSettings"), benchmark);
        });
    }

    static void card(UiScope ui, TextureRegion landscape, float w, float room, float maxHeader, float body, UiContent actions) {
        float header = Math.min(maxHeader, room - body);
        float top = header < 36 ? 0 : header;
        float h = Math.min(room, top + body);
        ui.modal(Ui.modal("inlet").scrim(UiColor.rgba8888(0x0a171c32)).dismissOnEscape(false), modal ->
                modal.stack(Ui.modifier().size(w, h), card -> {
                    card.panel(Ui.modifier().size(w, h).style("settingsPanel"), null);
                    if (top >= 84) {
                        card.image(landscape, Ui.modifier().size(w, top));
                        card.text("Cedar Inlet", Ui.modifier().offset(12, top - 62).size(w - 24, 54).style("inletTitle"));
                    } else if (top > 0) {
                        card.text("Cedar Inlet", Ui.modifier().offset(16, (top - 30) / 2).size(w - 32, 30).style("loadingTitle"));
                    }
                    card.panel(Ui.modifier().offset(0, top).size(w, 2).style("brass"), null);
                    if (h < body) {
                        card.scroll(Ui.modifier().size(w, h), scroll ->
                                scroll.stack(Ui.modifier().size(w, body), actions));
                    } else {
                        card.stack(Ui.modifier().offset(0, top).size(w, body), actions);
                    }
                }));
    }

}
