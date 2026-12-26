package io.github.libfdx.samples.cedarinlet;

import io.github.libfdx.input.DefaultInput;
import io.github.libfdx.ui.UiNode;
import io.github.libfdx.ui.UiNodeType;
import io.github.libfdx.ui.UiToolkit;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class InletMenuTest {
    @Test
    void onlyThreeLaunchActionsFitAndRespondAcrossRotations() {
        var input = new DefaultInput();
        var root = new UiToolkit(null).root(null, null).allowFontFallback(true).input(input);
        var labels = List.of("Play", "Settings", "Benchmark");
        var selected = new ArrayList<String>();
        try {
            for (int[] viewport : new int[][] {{1707, 1067}, {411, 734}, {915, 260}, {320, 240}, {411, 734}}) {
                int width = viewport[0], height = viewport[1];
                root.resize(width, height);
                root.setContent(ui -> InletMenu.start(ui, null, width, height,
                        () -> selected.add("Play"), () -> selected.add("Settings"), () -> selected.add("Benchmark")));
                root.update(0);
                var buttons = new ArrayList<UiNode>();
                collectButtons(root.rootNode(), buttons);
                assertEquals(labels, buttons.stream().map(UiNode::text).toList());
                selected.clear();
                for (UiNode button : buttons) {
                    var bounds = button.bounds();
                    assertTrue(bounds.x() >= 0 && bounds.right() <= width && bounds.width() >= 120, button.text());
                    assertTrue(bounds.y() >= 0 && bounds.bottom() <= height && bounds.height() >= 44, button.text());
                    int x = Math.round(bounds.x() + bounds.width() / 2);
                    int y = Math.round(bounds.y() + bounds.height() / 2);
                    input.dispatchTouchDown(1, x, y, 1);
                    input.dispatchTouchUp(1, x, y, 0);
                }
                assertEquals(labels, selected, width + "x" + height);
            }
        } finally {
            root.dispose();
        }
    }

    @Test
    void gameMenuOnlyOffersGameplayAndSettingsEvenWithBrowserAndTouchControls() {
        var game = new CedarInletApplication(0, true, () -> {});
        game.mobileProfile(true);
        game.diagnostics(status -> {}, () -> {});
        var root = new UiToolkit(null).root(null, null).allowFontFallback(true);
        try {
            for (int[] viewport : new int[][] {{1707, 1067}, {411, 734}, {915, 254}, {320, 240}}) {
                int width = viewport[0], height = viewport[1];
                root.resize(width, height);
                root.setContent(ui -> game.composeGameMenu(ui, width, height));
                root.update(0);
                var buttons = new ArrayList<UiNode>();
                collectButtons(root.rootNode(), buttons);
                var labels = width == 320
                        ? List.of("Resume", "Settings", "Walk", "Beach", "Snow", "AM", "PM", "Night")
                        : List.of("Resume", "Settings", "Walk", "Sand beach", "Snowy inlet", "Morning", "Afternoon", "Night");
                assertEquals(labels, buttons.stream().map(UiNode::text).toList());
                for (UiNode button : buttons) {
                    var r = button.bounds();
                    assertTrue(r.x() >= 0 && r.right() <= width && r.width() >= 80, button.text());
                    assertTrue(r.y() >= 0 && r.bottom() <= height && r.height() >= 44, button.text());
                }
            }
        } finally {
            root.dispose();
        }
    }

    private static void collectButtons(UiNode node, List<UiNode> buttons) {
        if (node.type() == UiNodeType.BUTTON) buttons.add(node);
        for (int i = 0; i < node.children().size(); i++) {
            collectButtons(node.children().get(i), buttons);
        }
    }

}
