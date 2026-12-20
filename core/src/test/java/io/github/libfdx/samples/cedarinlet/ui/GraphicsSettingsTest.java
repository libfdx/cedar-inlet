package io.github.libfdx.samples.cedarinlet.ui;

import io.github.libfdx.Fdx;
import io.github.libfdx.files.DefaultFileSystem;
import io.github.libfdx.input.DefaultInput;
import io.github.libfdx.storage.DefaultStorage;
import io.github.libfdx.storage.KeyValueStore;
import io.github.libfdx.ui.Ui;
import io.github.libfdx.ui.UiNode;
import io.github.libfdx.ui.UiNodeType;
import io.github.libfdx.ui.UiRoot;
import io.github.libfdx.ui.UiToolkit;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class GraphicsSettingsTest {
    private Fdx fdx;
    private KeyValueStore preferences;

    @BeforeEach
    void setUp(@TempDir Path root) {
        var storage = new DefaultStorage(new DefaultFileSystem(root.resolve("local").toFile(),
                root.resolve("external").toFile(), root.resolve("cache").toFile()));
        preferences = storage.local("cedar-inlet-graphics");
        fdx = (Fdx) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {Fdx.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("storage")) return storage;
                    throw new AssertionError(method);
                });
    }

    @Test
    void compactTabsKeepNavigationVisibleAndScrollEachSectionIndependently() {
        var input = new DefaultInput();
        var root = new UiToolkit(null).root(null, null).allowFontFallback(true).input(input);
        var settings = new GraphicsSettings(fdx);
        var controls = new TouchControls(fdx, false);
        int[] clicks = new int[3];
        try {
            // Browser scaling can leave a fractional logical width inside the rounded layout.
            root.resize(321, 240);
            root.setContent(ui -> settings.compose(ui, 320.4f, 240, 481, 360, false,
                    () -> {}, () -> {}, row -> row.button("Use WebGPU", Ui.modifier().fill(), () -> clicks[0]++),
                    () -> clicks[1]++, row -> controls.options(row, root), () -> clicks[2]++));
            root.update(0);
            assertNotNull(find(root.rootNode(), UiNodeType.BUTTON, "Use WebGPU"));
            assertNull(find(root.rootNode(), UiNodeType.BUTTON, "Logs"));
            tap(input, root, 80, 92);
            assertEquals(1, clicks[0]);
            tap(input, root, 240, 92);
            assertNotNull(find(root.rootNode(), UiNodeType.BUTTON, "Back"));
            assertTrue(settings.backFromSky());
            root.update(0);
            assertFalse(settings.backFromSky());

            tap(input, root, 190, 36);
            assertNull(find(root.rootNode(), UiNodeType.BUTTON, "Use WebGPU"));
            assertNotNull(find(root.rootNode(), UiNodeType.BUTTON, "Logs"));
            assertNotNull(find(root.rootNode(), UiNodeType.BUTTON, "Enable all"));
            tap(input, root, 264, 92);
            assertEquals(1, clicks[1]);
            var debug = find(root.rootNode(), UiNodeType.SCROLL, null).scrollState();
            assertFalse(debug.canScrollX(), "Debug should only scroll vertically");
            debug.scrollTo(0, 240);
            root.update(0);
            tap(input, root, 120, 36);
            assertNotNull(find(root.rootNode(), UiNodeType.BUTTON, "Fixed stick"));
            assertNull(find(root.rootNode(), UiNodeType.BUTTON, "Logs"));
            assertEquals(0, find(root.rootNode(), UiNodeType.SCROLL, null).scrollState().y());
            tap(input, root, 190, 36);
            assertEquals(240, find(root.rootNode(), UiNodeType.SCROLL, null).scrollState().y());
            tap(input, root, 260, 36);
            assertEquals(1, clicks[2]);
            settings.showGraphics();
            root.update(0);
            assertNotNull(find(root.rootNode(), UiNodeType.BUTTON, "Sun & clouds"));
            assertEquals(0, debug.y());
        } finally {
            root.dispose();
        }
    }

    private static void tap(DefaultInput input, UiRoot root, int x, int y) {
        input.dispatchTouchDown(1, x, y, 1);
        input.dispatchTouchUp(1, x, y, 0);
        root.update(0);
    }

    private static UiNode find(UiNode node, UiNodeType type, String label) {
        if (node.type() == type && (label == null || label.equals(node.text()))) return node;
        for (int i = 0; i < node.children().size(); i++) {
            var found = find(node.children().get(i), type, label);
            if (found != null) return found;
        }
        return null;
    }

    @Test
    void mobileDefaultLeavesExistingQualityAndDesktopDefaultsAlone() {
        var mobile = new GraphicsSettings(fdx, true, GraphicsSettings.Quality.PERFORMANCE);
        assertEquals(GraphicsSettings.Quality.PERFORMANCE, mobile.quality());
        mobile.saveChanges();
        assertEquals(GraphicsSettings.Quality.FULL, new GraphicsSettings(fdx).quality());
        preferences.putString("quality", "BALANCED").flush();
        assertEquals(GraphicsSettings.Quality.BALANCED,
                new GraphicsSettings(fdx, true, GraphicsSettings.Quality.PERFORMANCE).quality());
    }

    @Test
    void olderProfilesRegainTheFullSceneWithoutLosingDisplaySettings() {
        for (var feature : GraphicsSettings.Feature.values()) preferences.putInt(feature.name(), 0);
        preferences.putInt("directScenery", 1).putInt("resolution", 75)
                .putString("quality", "BALANCED").putString("relief", "CURRENT").flush();

        var settings = new GraphicsSettings(fdx);
        assertEquals(0, settings.disabledFeatures());
        assertFalse(settings.forceDirectScenery());
        assertEquals(750, settings.scenePixels(1000));
        assertEquals(GraphicsSettings.Quality.BALANCED, settings.quality());
        assertEquals(GraphicsSettings.Relief.CURRENT, settings.relief());
        settings.toggleWireframe();
        settings.cycleRelief();
        settings.saveChanges();

        preferences.load();
        for (var feature : GraphicsSettings.Feature.values()) assertFalse(preferences.contains(feature.name()));
        assertFalse(preferences.contains("directScenery"));
        var reopened = new GraphicsSettings(fdx);
        assertEquals(0, reopened.disabledFeatures());
        assertFalse(reopened.wireframe());
        assertEquals(GraphicsSettings.Relief.SCREEN, reopened.relief());
        assertEquals(GraphicsSettings.Quality.BALANCED, reopened.quality());
        assertEquals(750, reopened.scenePixels(1000));
    }

    @Test
    void treeDiagnosticsAreTransientAndLeaveFeaturesUntouched() {
        var settings = new GraphicsSettings(fdx);
        assertFalse(settings.treeStats());
        settings.toggleDebugCamera();
        assertTrue(settings.debugCamera());
        settings.toggleTreeStats();
        assertTrue(settings.treeStats());
        assertFalse(settings.treeColors());
        settings.toggleTreeColors();
        assertTrue(settings.treeColors());
        settings.saveChanges();
        assertEquals(0, settings.disabledFeatures());
        assertFalse(new GraphicsSettings(fdx).treeStats());
        assertFalse(new GraphicsSettings(fdx).debugCamera());
        settings.toggleTreeStats();
        assertTrue(settings.treeColors());
        assertFalse(settings.treeStats());
        settings.toggleTreeStats();
        assertTrue(settings.treeStats());
        settings.setAllFeatures(false);
        assertFalse(settings.debugCamera());
        settings.toggleDebugCamera();
        settings.disableWireframe();
        assertFalse(settings.debugCamera());
        assertFalse(settings.treeStats());
        assertFalse(settings.treeColors());
    }

    @Test
    void layerIsolationOnlyAffectsTheCurrentSceneAndKeepsTheDisplaySettings() {
        preferences.putString("quality", "PERFORMANCE").putInt("resolution", 100)
                .putString("relief", "CURRENT").flush();
        var settings = new GraphicsSettings(fdx);
        settings.toggleWireframe();
        settings.setAllFeatures(false);
        settings.saveChanges();
        assertFalse(settings.wireframe());
        for (var feature : GraphicsSettings.Feature.values()) assertFalse(settings.enabled(feature), feature.name());
        assertEquals(GraphicsSettings.Quality.PERFORMANCE, settings.quality());
        assertEquals(GraphicsSettings.Relief.CURRENT, settings.relief());
        assertEquals(2400, settings.scenePixels(2400));
        assertEquals(0, new GraphicsSettings(fdx).disabledFeatures());

        settings.setAllFeatures(true);
        settings.saveChanges();
        assertEquals(0, settings.disabledFeatures());
        for (var feature : GraphicsSettings.Feature.values()) assertTrue(settings.enabled(feature), feature.name());
    }

    @Test
    void failedOptionalPipelinesAreSkippedUntilReloadAndPersistOnlyWorkingSettings() {
        preferences.putString("relief", "PARALLAX").putInt("resolution", 75).flush();
        var settings = new GraphicsSettings(fdx);
        settings.disableRelief(GraphicsSettings.Relief.PARALLAX);
        assertEquals(GraphicsSettings.Relief.SCREEN, settings.relief());
        settings.saveChanges();
        assertEquals("SCREEN", preferences.load().getString("relief", ""));
        settings.cycleRelief();
        assertEquals(GraphicsSettings.Relief.SILHOUETTE, settings.relief());
        settings.disableRelief(GraphicsSettings.Relief.SILHOUETTE);
        settings.cycleRelief();
        assertEquals(GraphicsSettings.Relief.CURRENT, settings.relief());
        settings.toggleWireframe();
        assertTrue(settings.wireframe());
        settings.disableWireframe();
        settings.toggleWireframe();
        assertFalse(settings.wireframe());
        var reopened = new GraphicsSettings(fdx);
        assertEquals(750, reopened.scenePixels(1000));
        reopened.cycleRelief();
        assertEquals(GraphicsSettings.Relief.PARALLAX, reopened.relief());
        reopened.toggleWireframe();
        assertTrue(reopened.wireframe());
    }

    @Test
    void lateFailureCannotUndoANewerReliefChoice() {
        var settings = new GraphicsSettings(fdx);
        settings.cycleRelief();
        settings.cycleRelief();
        settings.disableRelief(GraphicsSettings.Relief.PARALLAX);
        assertEquals(GraphicsSettings.Relief.SILHOUETTE, settings.relief());
        settings.saveChanges();
        assertEquals("SILHOUETTE", preferences.load().getString("relief", ""));
        assertThrows(IllegalArgumentException.class, () -> settings.disableRelief(GraphicsSettings.Relief.SCREEN));
    }

    @Test
    void onlyTheNextNormalLaunchUsesTheDirectRequest() {
        preferences.putBoolean("directSceneryOnce", true).flush();
        assertFalse(new GraphicsSettings(fdx, false).forceDirectScenery());
        var settings = new GraphicsSettings(fdx);
        assertTrue(settings.forceDirectScenery());
        assertFalse(preferences.load().contains("directSceneryOnce"));
        settings.cycleRelief();
        settings.saveChanges();
        assertFalse(new GraphicsSettings(fdx).forceDirectScenery());
    }

}
