package io.github.libfdx.samples.cedarinlet.ui;

import io.github.libfdx.Fdx;
import io.github.libfdx.samples.cedarinlet.sky.CloudSky;
import io.github.libfdx.storage.KeyValueStore;
import io.github.libfdx.ui.Ui;
import io.github.libfdx.ui.UiBooleanState;
import io.github.libfdx.ui.UiContent;
import io.github.libfdx.ui.UiFloatState;
import io.github.libfdx.ui.UiIntState;
import io.github.libfdx.ui.UiModifier;
import io.github.libfdx.ui.UiScope;
import io.github.libfdx.ui.UiScrollState;
import io.github.libfdx.ui.UiState;

/** Display pixels and scene detail are independent choices, shared by all three renderers. */
public final class GraphicsSettings {
    public enum Quality {
        FULL("Full"), BALANCED("Balanced"), PERFORMANCE("Performance");

        final String label;

        Quality(String label) {
            this.label = label;
        }

    }

    public enum Feature {
        SKY("Sky"), CLOUDS("Volumetric clouds"), SUN("Sun"), SHADOWS("Shadows"),
        SHAFTS("Light shafts"), BLOOM("Bloom"), LAND("Shoreline"), MOUNTAINS("Mountains"),
        TREES("Trees"), BUILDINGS("Buildings and dock"), LAKE("Lake surface"), MIRROR("Lake reflections"),
        WAKE("Wake and spray"), SMOKE("Chimney smoke"), ANIMALS("Land animals"), AIR("Birds and insects"),
        FISH("Fish"), BOAT("Canoe & paddler"), LIGHTNING("Lightning"), BED("Lakebed"),
        FOG("Lake mist"), BOUNCE("Indirect bounce light");

        final String label;
        final int bit = 1 << ordinal();

        Feature(String label) {
            this.label = label;
        }

    }

    public enum Relief {
        CURRENT("Current (original)"), SCREEN("Screen-space displacement"), PARALLAX("Material parallax"),
        SILHOUETTE("Silhouette POM (pebble bank)");

        public final String label;

        Relief(String label) {
            this.label = label;
        }

    }

    private static final Feature[] FEATURES = Feature.values();
    private final UiBooleanState[] switches = new UiBooleanState[FEATURES.length];
    private static final String[] SECTIONS = {"Graphics", "Controls", "Debug"};
    private static final int GRAPHICS = 0, CONTROLS = 1, DEBUG = 2;
    private final UiIntState section = Ui.state(GRAPHICS);
    private final UiScrollState[] scrolls = {new UiScrollState(), new UiScrollState(), new UiScrollState()};
    private final UiBooleanState skyPage = Ui.state(false);
    private final UiFloatState bearing = Ui.state(CloudSky.azimuth(false));
    private final UiFloatState altitude = Ui.state(CloudSky.elevation(false));
    private final UiFloatState coverage = Ui.state(1f);
    private final UiFloatState clearing = Ui.state(0f);
    private boolean morning;
    private final UiBooleanState wireframe = Ui.state(false);
    private final UiBooleanState debugCamera = Ui.state(false);
    private boolean wireframeUnavailable;
    private final UiBooleanState treeStats = Ui.state(false);
    private final UiBooleanState treeColors = Ui.state(false);
    private static final String DIRECT_ONCE = "directSceneryOnce";
    private final UiBooleanState directNextLaunch = Ui.state(false);
    private boolean savedDirectRequest;
    private boolean directThisLaunch;
    private final UiState<String> fpsText = Ui.state("… FPS");
    private final UiState<String> frameTiming = Ui.state("");
    private long timingStart;
    private int measuredFrames;
    private int disabled;
    private static final Quality[] QUALITIES = Quality.values();
    private static final Relief[] RELIEF_MODES = Relief.values();
    private final UiIntState relief = Ui.state(Relief.SCREEN.ordinal());
    private final boolean[] unavailableRelief = new boolean[RELIEF_MODES.length];
    private static final int[] SCALES = {100, 75, 50};
    private final UiIntState resolution = Ui.state(100);
    private final UiIntState detail = Ui.state(0);
    private final Fdx fdx;
    private KeyValueStore store;
    private int savedScale;
    private Quality savedQuality;
    private Relief savedRelief;

    public GraphicsSettings(Fdx fdx) {
        this(fdx, true);
    }

    /** A reference run uses factory defaults without reading or changing player preferences. */
    public GraphicsSettings(Fdx fdx, boolean usePreferences) {
        this(fdx, usePreferences, Quality.FULL);
    }

    /** A saved quality selection takes precedence over the device's starting profile. */
    public GraphicsSettings(Fdx fdx, boolean usePreferences, Quality initialQuality) {
        this(fdx, usePreferences, initialQuality, 100);
    }

    /** A saved resolution overrides the initial percentage of the display's pixel dimensions. */
    public GraphicsSettings(Fdx fdx, boolean usePreferences, Quality initialQuality, int initialResolution) {
        this.fdx = fdx;
        resolution.set(initialResolution);
        detail.set(initialQuality.ordinal());
        for (Feature feature : FEATURES) switches[feature.ordinal()] = Ui.state(true);
        if (usePreferences) loadPreferences();
        savedScale = resolution.get();
        savedQuality = quality();
        savedRelief = relief();
    }

    /** A one-use request from the previous launch. The switch in the panel controls the next launch. */
    public boolean forceDirectScenery() {
        return directThisLaunch;
    }

    private void loadPreferences() {
        try {
            store = fdx.storage().local("cedar-inlet-graphics").load();
            int scale = store.getInt("resolution", resolution.get());
            for (int choice : SCALES) {
                if (choice == scale) resolution.set(scale);
            }
            String name = store.getString("quality", quality().name());
            String surface = store.getString("relief", Relief.SCREEN.name());
            for (Relief choice : RELIEF_MODES) {
                if (choice.name().equals(surface)) relief.set(choice.ordinal());
            }
            for (Quality choice : QUALITIES) {
                if (choice.name().equals(name)) detail.set(choice.ordinal());
            }
            // Older builds persisted hidden layers across restarts and web renderer changes.
            for (Feature feature : FEATURES) store.remove(feature.name());
            store.remove("directScenery");
            boolean requested = store.getBoolean(DIRECT_ONCE, false);
            store.remove(DIRECT_ONCE);
            if (store.dirty()) store.flush();
            directThisLaunch = requested;
        } catch (RuntimeException failure) {
            store = null;
            fdx.logger().warn("Could not read Cedar Inlet graphics settings: " + failure.getMessage());
        }
    }

    public Relief relief() {
        return RELIEF_MODES[relief.get()];
    }

    public void cycleRelief() {
        int next = relief.get();
        do {
            next = (next + 1) % RELIEF_MODES.length;
        } while (unavailableRelief[next]);
        relief.set(next);
    }

    /** Retire just the failed optional mode for this session, preserving a newer selection. */
    public void disableRelief(Relief mode) {
        if (mode != Relief.PARALLAX && mode != Relief.SILHOUETTE)
            throw new IllegalArgumentException("Only optional relief modes can be disabled");
        unavailableRelief[mode.ordinal()] = true;
        if (relief() == mode) relief.set(Relief.SCREEN.ordinal());
    }

    public Quality quality() {
        return QUALITIES[detail.get()];
    }

    public int scenePixels(int outputPixels) {
        return Math.max(1, Math.round(outputPixels * (resolution.get() / 100f)));
    }

    public void saveChanges() {
        int next = 0;
        for (Feature feature : FEATURES) {
            if (!switches[feature.ordinal()].get()) next |= feature.bit;
        }
        boolean displayChanged = savedScale != resolution.get() || savedQuality != quality() || savedRelief != relief();
        boolean requestChanged = savedDirectRequest != directNextLaunch.get();
        if (disabled == next && !displayChanged && !requestChanged) return;
        disabled = next;
        timingStart = 0;
        if (!displayChanged && !requestChanged) return;
        savedDirectRequest = directNextLaunch.get();
        savedScale = resolution.get();
        savedQuality = quality();
        savedRelief = relief();
        if (store != null) {
            try {
                if (displayChanged) {
                    store.putInt("resolution", savedScale).putString("quality", savedQuality.name())
                            .putString("relief", savedRelief.name());
                }
                if (requestChanged) {
                    if (savedDirectRequest) store.putBoolean(DIRECT_ONCE, true);
                    else store.remove(DIRECT_ONCE);
                }
                store.flush();
            } catch (RuntimeException failure) {
                fdx.logger().warn("Could not save Cedar Inlet graphics settings: " + failure.getMessage());
            }
        }
    }

    // Keep layer selection transient. Only Enable all cancels a pending direct launch.
    void setAllFeatures(boolean enabled) {
        for (UiBooleanState state : switches) state.set(enabled);
        wireframe.set(false);
        debugCamera.set(false);
        treeStats.set(false);
        treeColors.set(false);
        if (enabled) directNextLaunch.set(false);
    }

    public boolean enabled(Feature feature) {
        return (disabled & feature.bit) == 0;
    }

    public int disabledFeatures() {
        return disabled;
    }

    public void showGraphics() {
        section.set(GRAPHICS);
        skyPage.set(false);
        for (UiScrollState scroll : scrolls) scroll.scrollTo(0, 0);
    }

    public boolean backFromSky() {
        if (!skyPage.get()) return false;
        skyPage.set(false);
        return true;
    }

    public void resetSun(boolean morning) {
        this.morning = morning;
        bearing.set(CloudSky.azimuth(morning));
        altitude.set(CloudSky.elevation(morning));
    }

    public float azimuth() {
        return bearing.get();
    }

    public float elevation() {
        return altitude.get();
    }

    public float cloudCover() {
        return coverage.get();
    }

    public float sunClearing() {
        return clearing.get();
    }

    public boolean wireframe() {
        return wireframe.get();
    }

    public boolean debugCamera() {
        return debugCamera.get();
    }

    public void toggleDebugCamera() {
        if (!wireframeUnavailable) debugCamera.toggle();
    }

    public boolean treeStats() {
        return treeStats.get();
    }

    public boolean treeColors() {
        return treeColors.get();
    }

    public void toggleTreeStats() {
        treeStats.toggle();
    }

    public void toggleTreeColors() {
        treeColors.toggle();
    }

    public void toggleWireframe() {
        if (!wireframeUnavailable) wireframe.set(!wireframe.get());
    }

    public void disableWireframe() {
        wireframeUnavailable = true;
        wireframe.set(false);
        debugCamera.set(false);
    }

    public String fpsText() {
        return fpsText.get();
    }

    public void measureFrame() {
        long now = System.nanoTime();
        if (timingStart == 0) {
            timingStart = now;
            measuredFrames = 0;
            fpsText.set("… FPS");
            frameTiming.set("");
            return;
        }
        measuredFrames++;
        long interval = now - timingStart;
        if (interval < 1_000_000_000L) return;
        int tenths = Math.round(interval / (100_000f * measuredFrames));
        int fps = Math.round(measuredFrames * 1_000_000_000f / interval);
        String label = fps + " FPS";
        fpsText.set(label);
        frameTiming.set(label + "  ·  " + tenths / 10 + "." + tenths % 10 + " ms");
        timingStart = now;
        measuredFrames = 0;
    }

    public void compose(UiScope ui, float availableWidth, float availableHeight, int outputWidth, int outputHeight,
                        boolean preparingLighting, Runnable inspectPebbles, Runnable inspectDock, UiContent renderer,
                        Runnable logs, UiContent touchOptions, Runnable close) {
        if (skyPage.get()) {
            composeSky(ui, availableWidth, availableHeight);
            return;
        }
        float width = Math.min(468, availableWidth - 12);
        float margin = width < 340 ? 12 : 16;
        float inner = width - 2 * margin;
        boolean compact = availableHeight < 420;
        float tabsY = compact ? 8 : 60;
        float top = tabsY + 56;
        float row = touchOptions == null ? 34 : 40;
        int qualityRows = inner < 280 ? 3 : inner < 370 ? 2 : 1;
        float qualityY = 112 + (inner < 280 ? 3 : 1) * row;
        float reliefY = qualityY + 34 + qualityRows * row;
        float graphicsHeight = reliefY + 24 + RELIEF_MODES.length * row;
        // Keep the tab strip in place as the user switches between sections.
        float height = Math.min(availableHeight - 12, top + graphicsHeight + 12);
        float viewport = Math.max(1, height - top - 12);
        ui.modal(Ui.modal("settings").dismissOnEscape(false), modal ->
                modal.stack(Ui.modifier().size(width, height), panel -> {
                    panel.panel(Ui.modifier().size(width, height).style("settingsPanel"), null);
                    if (!compact) panel.text("Settings", Ui.modifier().offset(margin, 14)
                            .size(inner - 80, 32).style("settingsTitle"));
                    panel.button("Done", Ui.modifier().offset(width - margin - 72, 8).size(72, 44)
                            .style("launchButton"), close);
                    panel.tabs(Ui.modifier().offset(margin, tabsY).size(compact ? inner - 80 : inner, 44)
                            .style("settingsTabs"), section, SECTIONS);
                    switch (section.get()) {
                        case CONTROLS -> page(panel, margin, top, inner, viewport, touchOptions == null ? 368 : 338,
                                options -> composeControls(options, inner, touchOptions));
                        case DEBUG -> composeDebug(panel, margin, top, inner, viewport, row, logs, inspectPebbles, inspectDock);
                        default -> page(panel, margin, top, inner, viewport, graphicsHeight,
                                options -> composeGraphics(options, inner, row, qualityRows, qualityY, reliefY,
                                        outputWidth, outputHeight, preparingLighting, renderer));
                    }
                }));
    }

    private void page(UiScope panel, float x, float y, float width, float viewport, float height, UiContent content) {
        if (height <= viewport) {
            panel.stack(Ui.modifier().offset(x, y).size(width, height), content);
        } else {
            // The additional 12 units keep the scrollbar's hit area outside the buttons.
            panel.scroll(Ui.modifier().offset(x, y).size(width + 12, viewport), scrolls[section.get()],
                    scroll -> scroll.stack(Ui.modifier().size(width, height), content));
        }
    }

    private void composeGraphics(UiScope options, float inner, float row, int qualityRows, float qualityY,
                                 float reliefY, int outputWidth, int outputHeight, boolean preparingLighting,
                                 UiContent renderer) {
        options.row(Ui.modifier().size(inner, 44).gap(8), actions -> {
            if (renderer != null) renderer.build(actions);
            actions.button("Sun & clouds", Ui.modifier().fill().style("inletSettings"), () -> skyPage.set(true));
        });
        boolean vertical = inner < 280;
        heading(options, 56, inner, "Render resolution");
        for (int i = 0; i < SCALES.length; i++) {
            int percent = SCALES[i];
            float cell = vertical ? inner : inner / 3;
            options.radioButton(percent == 100 ? "Native" : percent + "%",
                    Ui.modifier().offset(vertical ? 0 : i * cell, 80 + (vertical ? i * row : 0))
                            .size(cell, row), resolution, percent);
        }
        options.text("Output  " + outputWidth + " × " + outputHeight + "      3D  "
                        + scenePixels(outputWidth) + " × " + scenePixels(outputHeight),
                Ui.modifier().offset(0, qualityY - 30).size(inner, 22).style("canoeText"));
        heading(options, qualityY, inner, preparingLighting ? "Scene quality · Preparing effects…" : "Scene quality");
        for (Quality choice : QUALITIES) {
            int i = choice.ordinal();
            float x = 0, y = qualityY + 24, span = inner;
            if (qualityRows == 3) y += i * row;
            else if (qualityRows == 2) {
                x = i % 2 * inner / 2;
                y += i / 2 * row;
                if (i < 2) span = inner / 2;
            } else {
                x = inner * (i == 0 ? 0 : i == 1 ? .24f : .57f);
                span = inner * (i == 0 ? .24f : i == 1 ? .33f : .43f);
            }
            options.radioButton(choice.label, Ui.modifier().offset(x, y).size(span, row), detail, i);
        }
        heading(options, reliefY, inner, "Surface relief");
        for (Relief choice : RELIEF_MODES) {
            int i = choice.ordinal();
            options.radioButton(choice.label, Ui.modifier().offset(0, reliefY + 24 + row * i)
                    .size(inner, row).enabled(!unavailableRelief[i]), relief, i);
        }
    }

    private static void heading(UiScope panel, float y, float width, String label) {
        panel.text(label, Ui.modifier().offset(0, y).size(width, 22).style("settingsHeading"));
    }

    private static void composeControls(UiScope options, float width, UiContent touchOptions) {
        if (touchOptions != null) {
            heading(options, 0, width, "Joystick");
            options.row(Ui.modifier().offset(0, 26).size(width, 44).gap(8), touchOptions);
            hint(options, width, 82, "Fixed", "Stays in place");
            hint(options, width, 114, "Floating", "Starts at your touch");
            hint(options, width, 146, "Dynamic", "Follows your finger");
            heading(options, 194, width, "During play");
            hint(options, width, 222, "Look around", "Drag outside the stick");
            hint(options, width, 254, "Move faster", "Hold Fast or Run");
            hint(options, width, 286, "Change mode", "Tap Walk or Canoe");
        } else {
            heading(options, 0, width, "Keyboard and mouse");
            hint(options, width, 28, "W A S D", "Move or steer");
            hint(options, width, 60, "Drag / Wheel", "Look around / Zoom");
            hint(options, width, 92, "Shift", "Run or paddle faster");
            hint(options, width, 124, "E", "Walk or paddle");
            hint(options, width, 156, "C / R", "Change view / Dock");
            hint(options, width, 188, "F / X", "Fly or return / Land");
            hint(options, width, 220, "B / Q", "Lamp / Door on foot");
            hint(options, width, 252, "T", "Change time of day");
            hint(options, width, 284, "Space", "Pause or resume");
            hint(options, width, 316, "G / Esc", "Settings / Menu");
        }
    }

    private static void hint(UiScope ui, float width, float y, String key, String action) {
        float split = width * .39f;
        ui.text(key, Ui.modifier().offset(0, y).size(split, 26).style("canoeText"));
        ui.text(action, Ui.modifier().offset(split, y).size(width - split, 26).style("canoeText"));
    }

    private void composeSky(UiScope ui, float availableWidth, float availableHeight) {
        float width = Math.min(384, availableWidth - 12), height = Math.min(368, availableHeight - 12);
        float inner = width - 32;
        ui.modal(Ui.modal("weather").dismissOnEscape(false), modal ->
                modal.stack(Ui.modifier().size(width, height), panel -> {
                    panel.panel(Ui.modifier().size(width, height).style("settingsPanel"), null);
                    panel.text("Sun & clouds", Ui.modifier().offset(16, 10).size(inner, 32).style("settingsTitle"));
                    panel.scroll(Ui.modifier().offset(16, 48).size(inner + 12, Math.max(1, height - 105)), scroll ->
                            scroll.stack(Ui.modifier().size(inner, 256), options -> {
                                skySlider(options, 0, inner, "Sun azimuth", bearing, 0, 360);
                                skySlider(options, 64, inner, "Elevation", altitude, 5, 86);
                                skySlider(options, 128, inner, "Cloud cover", coverage, 0, 1);
                                skySlider(options, 192, inner, "Clear around sun", clearing, 0, 45);
                            }));
                    panel.button("Reset", Ui.modifier().offset(16, height - 52).size(96, 44).style("inletSettings"), () -> {
                        resetSun(morning);
                        coverage.set(1);
                        clearing.set(0);
                    });
                    panel.button("Back", Ui.modifier().offset(width - 92, height - 52).size(76, 44).style("launchButton"), this::backFromSky);
                }));
    }

    private void skySlider(UiScope options, float y, float width, String name, UiFloatState value, float min, float max) {
        String label = max == 1 ? Math.round(100 * value.get()) + "%" : Math.round(value.get()) + "°";
        options.text(name + "   " + label, Ui.modifier().offset(0, y).size(width, 24).style("canoeText"));
        options.slider(Ui.modifier().offset(0, y + 25).size(width - 8, 30), value, min, max);
    }

    private static UiModifier gridCell(int index, int columns, float cell, float top, float row) {
        return Ui.modifier().offset(index % columns * cell, top + index / columns * row).size(cell, row);
    }

    private void composeDebug(UiScope panel, float margin, float top, float inner, float viewport, float row,
                              Runnable logs, Runnable inspectPebbles, Runnable inspectDock) {
        int columns = inner >= 410 ? 2 : 1;
        int tools = store == null ? 4 : 5;
        float cell = inner / columns;
        float inspectY = 56 + (tools + columns - 1) / columns * row + 8;
        float layersY = inspectY + 84;
        float gridY = layersY + 76;
        float height = gridY + (FEATURES.length + columns - 1) / columns * row;
        page(panel, margin, top, inner, viewport, height, options -> {
            options.text(frameTiming.get(), Ui.modifier().offset(0, 10).size(inner - 92, 24).style("settingsHeading"));
            if (logs != null) options.button("Logs", Ui.modifier().offset(inner - 84, 0)
                    .size(84, 44).style("inletSettings"), logs);
            options.toggleSwitch("Wireframe (I)", gridCell(0, columns, cell, 56, row)
                    .enabled(!wireframeUnavailable), wireframe);
            options.toggleSwitch("Tree stats (J)", gridCell(1, columns, cell, 56, row), treeStats);
            options.toggleSwitch("Tree colors (K)", gridCell(2, columns, cell, 56, row), treeColors);
            options.toggleSwitch("Debug camera (O)", gridCell(3, columns, cell, 56, row)
                    .enabled(!wireframeUnavailable), debugCamera);
            if (store != null) options.toggleSwitch("Direct next launch", gridCell(4, columns, cell, 56, row),
                    directNextLaunch);

            heading(options, inspectY, inner, "Inspect surface");
            options.row(Ui.modifier().offset(0, inspectY + 26).size(inner, 44).gap(8), actions -> {
                actions.button("Pebble bank", Ui.modifier().fill().style("inletSettings"), inspectPebbles);
                actions.button("Dock wood", Ui.modifier().fill().style("inletSettings"), inspectDock);
            });
            heading(options, layersY, inner, "Scene layers");
            options.row(Ui.modifier().offset(0, layersY + 26).size(inner, 44).gap(8), actions -> {
                actions.button("Enable all", Ui.modifier().fill().style("inletSettings"), () -> setAllFeatures(true));
                actions.button("Disable all", Ui.modifier().fill().style("inletSettings"), () -> setAllFeatures(false));
            });
            for (Feature feature : FEATURES) {
                int i = feature.ordinal();
                options.toggleSwitch(feature.label, gridCell(i, columns, cell, gridY, row), switches[i]);
            }
        });
    }

}
