package io.github.libfdx.samples.cedarinlet;

import io.github.libfdx.Fdx;
import io.github.libfdx.graphics.camera.Camera;
import io.github.libfdx.graphics.camera.controller.CameraInputBindings3D;
import io.github.libfdx.graphics.camera.controller.FreeCameraController3D;
import io.github.libfdx.input.Key;
import io.github.libfdx.input.MouseButton;
import io.github.libfdx.math.Vector3;
import io.github.libfdx.samples.cedarinlet.render.DebugCamera;
import io.github.libfdx.samples.cedarinlet.render.LakeSurface;
import io.github.libfdx.samples.cedarinlet.render.Wireframe;
import io.github.libfdx.samples.cedarinlet.ui.TouchControls;
import io.github.libfdx.samples.cedarinlet.ui.TreeDebug;
import io.github.libfdx.ui.Ui;
import io.github.libfdx.ui.UiHoldState;
import io.github.libfdx.ui.UiRoot;
import io.github.libfdx.ui.UiScope;

/** Camera controls for the player's live or paused selection. Never prepares scene geometry. */
final class SceneInspector {
    private final DebugCamera snapshot = new DebugCamera();
    private final UiHoldState up = new UiHoldState(), down = new UiHoldState(), fast = new UiHoldState();
    final PlayerInset inset = new PlayerInset();
    private final Vector3 originalPosition = new Vector3(), originalDirection = new Vector3(), originalUp = new Vector3();
    private FreeCameraController3D controller, pilot;
    private Camera player;
    private float originalNear, originalFar, textDelay;
    private boolean playerFocus, wrappedControls;
    private int count;
    private UiRoot hud;
    private int pose;
    private enum Display { SHADED, GRID, LOD }

    private Display display;
    private boolean bounds, showTrees;
    private String title, triangles, patches;

    boolean active() {
        return controller != null;
    }

    void start(Fdx fdx, Camera source, UiRoot root, Wireframe selection, LakeSurface lake, boolean wire, boolean trees) {
        hud = root;
        player = source;
        originalPosition.set(source.position());
        originalDirection.set(source.direction());
        originalUp.set(source.up());
        originalNear = source.near();
        originalFar = source.far();
        snapshot.capture(player);
        controller = controls(fdx, snapshot.view(), false);
        pilot = controls(fdx, player, true);
        bounds = true;
        display = wire ? Display.GRID : Display.SHADED;
        showTrees = trees;
        playerFocus = false;
        pose = -1;
        measure(fdx, selection, lake, true);
        changePose();
    }

    private FreeCameraController3D controls(Fdx fdx, Camera view, boolean playerView) {
        return new FreeCameraController3D(fdx.input(), view)
                .inputBindings(CameraInputBindings3D.defaults().lookButton(MouseButton.LEFT))
                .pointerRegion((x, y) -> playerView == inset.contains(hud, x, y)
                        && (playerView || !hud.handlesPointerAt(x, y)))
                .activationListener(() -> focus(playerView))
                .keyboardEnabled(!playerView)
                .speedRange(.5f, 1500).speed(playerView ? 10 : 18);
    }

    void measure(Fdx fdx, Wireframe selection, LakeSurface lake, boolean force) {
        snapshot.track(player);
        selection.captureFrustum(fdx.graphics().main().device(), snapshot);
        if (!force && textDelay > 0) return;
        textDelay = .2f;
        count = selection.drawCount();
        updateTitle();
        triangles = "LOD 0   " + selection.primaryTriangles() + "    LOD 1+   " + selection.reducedTriangles();
        patches = selection.waterTriangles() == 0 ? "No water drawn"
                : "Water   " + selection.waterTriangles() + " tris   ·   " + lake.patchSpacing();
        hud.requestCompose();
    }

    private void updateTitle() {
        String state = playerFocus ? "Control player" : "Control debug";
        title = state + "   ·   " + count + " mesh draws";
    }

    void showHud(boolean visible) {
        inset.showHud(visible);
        if (!visible && active()) focus(false);
    }

    private void toggleInset() {
        inset.toggle();
        focus(false);
        updateTitle();
        hud.requestCompose();
    }

    private void focus(boolean takePlayer) {
        if (playerFocus == takePlayer) return;
        playerFocus = takePlayer;
        controller.keyboardEnabled(!takePlayer);
        pilot.keyboardEnabled(takePlayer);
        updateTitle();
        hud.requestCompose();
    }

    /** Paused playback still lets us move the player and resize the preview. */
    boolean movePlayer(float dt, int width, int height, TouchControls touch) {
        textDelay -= dt;
        boolean resize = inset.needsFrame(width, height);
        if (!playerFocus) return resize;
        var p = player.position();
        var d = player.direction();
        float x = p.x(), y = p.y(), z = p.z(), dx = d.x(), dy = d.y(), dz = d.z();
        move(pilot, player, dt, touch);
        return resize || x != p.x() || y != p.y() || z != p.z() || dx != d.x() || dy != d.y() || dz != d.z();
    }

    private void changePose() {
        var view = snapshot.reset().view();
        var p = view.position();
        var d = view.direction();
        float h = (float) Math.hypot(d.x(), d.z());
        float dx = h > .001f ? d.x() / h : 0, dz = h > .001f ? d.z() / h : -1;
        float x = p.x(), y = p.y(), z = p.z();
        pose = (pose + 1) % 4;
        if (pose != 2) view.nearFar(.09f, Math.max(22000, snapshot.far()));
        if (pose == 0) {
            // Behind and to the right. The eye and the first frustum section are both visible.
            view.position(x - dx * 13 - dz * 10, y + 9, z - dz * 13 + dx * 10)
                    .up(0, 1, 0).fieldOfView(63).lookAt(x + dx * 7, y, z + dz * 7);
        } else if (pose == 1) {
            view.position(x + dx * 45, y + 114, z + dz * 45)
                    .up(0, 1, 0).fieldOfView(65).lookAt(x + dx * 47, y, z + dz * 47);
        } else if (pose == 3) {
            // At basin scale the wider patch rings, far stands and camera guard bands separate.
            view.position(x - dx * 260 - dz * 320, y + 950, z - dz * 260 + dx * 320)
                    .up(0, 1, 0).fieldOfView(68).lookAt(x + dx * 540, y, z + dz * 540);
        }
        view.update();
        controller.syncFromCamera();
        hud.requestCompose();
    }

    Camera update(float dt, int width, int height, TouchControls touch) {
        var view = snapshot.view();
        view.viewport(width, height);
        if (playerFocus) view.update();
        else move(controller, view, dt, touch);
        return view;
    }

    private void move(FreeCameraController3D controller, Camera view, float dt, TouchControls touch) {
        controller.update(dt);
        var stick = touch.movement();
        float x = stick.x(), y = stick.y(), rise = (up.down() ? 1 : 0) - (down.down() ? 1 : 0);
        if (x != 0 || y != 0 || rise != 0) {
            var pos = view.position();
            var dir = view.direction();
            float step = dt * controller.speed() * (fast.down() ? 6 : 1);
            float strafe = x / Math.max(.001f, (float) Math.hypot(dir.x(), dir.z()));
            controller.position(pos.x() + step * (y * dir.x() - strafe * dir.z()),
                    pos.y() + step * (y * dir.y() + rise),
                    pos.z() + step * (y * dir.z() + strafe * dir.x()));
        }
    }

    boolean shaded() {
        return display == Display.SHADED;
    }

    boolean grid() {
        return display == Display.GRID;
    }

    boolean bounds() {
        return bounds;
    }

    void key(Key key) {
        switch (key) {
            case V -> changePose();
            case P -> toggleInset();
            case TAB -> {
                if (inset.visible()) focus(!playerFocus);
            }
            case I -> changeDisplay();
            case K -> {
                display = display == Display.LOD ? Display.SHADED : Display.LOD;
                hud.requestCompose();
            }
            case F -> toggleBounds();
            case J -> toggleTrees();
            default -> { }
        }
    }

    private void changeDisplay() {
        display = switch (display) {
            case SHADED -> Display.GRID;
            case GRID -> Display.LOD;
            case LOD -> Display.SHADED;
        };
        hud.requestCompose();
    }

    private void toggleBounds() {
        bounds = !bounds;
        hud.requestCompose();
    }

    private void toggleTrees() {
        showTrees = !showTrees;
        hud.requestCompose();
    }

    void compose(UiScope ui, float width, float height, TouchControls touch, TreeDebug trees,
            Runnable exit, boolean paused, Runnable playback) {
        wrappedControls = width < 570;
        boolean small = width < 670;
        int columns = wrappedControls ? 4 : 7;
        float button = Math.min(98, (width - 15) / columns - 5);
        float row = touch == null ? 38 : 44;
        ui.stack(Ui.modifier().size(width, height), panel -> {
            button(panel, 0, button, row, small ? "Exit" : "Return", exit, true);
            button(panel, 1, button, row, small ? "View" : switch (pose) {
                case 0 -> "Above";
                case 1 -> "Eye";
                case 2 -> "Far";
                default -> "Behind";
            }, this::changePose, false);
            button(panel, 2, button, row, switch (display) {
                case SHADED -> small ? "Lit" : "Shaded";
                case GRID -> "Grid";
                case LOD -> "LOD";
            }, this::changeDisplay, !shaded());
            button(panel, 3, button, row, small ? "FOV" : "Frustum", this::toggleBounds, bounds);
            button(panel, 4, button, row, small ? "Firs" : "Trees", this::toggleTrees, showTrees);
            button(panel, 5, button, row, small ? "PiP" : "Inset", this::toggleInset, inset.visible());
            button(panel, 6, button, row, paused ? "Play" : "Pause", playback, paused);
            float y = row + 14 + (wrappedControls ? row + 5 : 0);
            boolean beside = width >= (inset.visible() ? 940 : 628);
            if (!showTrees || beside) {
                float w = Math.min(width - 20, 320);
                panel.panel(Ui.modifier().offset(10, y).size(w, 74).style("canoeHint"), null);
                panel.text(title, Ui.modifier().offset(20, y + 4).size(w - 12, 22).style("canoeText"));
                panel.text(triangles, Ui.modifier().offset(20, y + 26).size(w - 12, 22).style("wireFull"));
                panel.text(patches, Ui.modifier().offset(20, y + 48).size(w - 12, 22).style("wireLake"));
            }
            if (showTrees) trees.composeAt(panel, beside ? 338 : 10, y, 276);
            inset.compose(panel, width, height, playerFocus);
            if (touch == null) {
                String help = width < 900 ? "WASD   Q/E   Drag   Space pause   P inset   O exit" : inset.visible()
                        ? "Click a view or Tab    WASD move    E/Q up/down    Drag to look    Space play/pause    I display    P inset    O return"
                        : "WASD move    E/Q up/down    Drag to look    Space play/pause    V view    I display    P inset    F frustum    O return";
                panel.panel(Ui.modifier().offset(10, height - 44).size(Math.min(1040, width - 20), 34).style("canoeHint"), null);
                panel.text(help, Ui.modifier().offset(20, height - 40).size(width - 32, 26).style("canoeText"));
            } else {
                touch.stick(panel, width, height, playerFocus ? "Move player camera" : "Move debug camera");
                float size = Math.clamp(Math.min(width, height) * .135f, 44, 56);
                float right = width - 20 - size, bottom = height - 26 - size;
                panel.holdButton("Up", touch.action(width, right, bottom - size - 8, size, false), up);
                panel.holdButton("Down", touch.action(width, right, bottom, size, false), down);
                panel.holdButton("Fast", touch.action(width, right - size - 8, bottom, size, true), fast);
            }
        });
    }

    private void button(UiScope panel, int index, float w, float h, String label, Runnable action, boolean on) {
        int columns = wrappedControls ? 4 : 7;
        panel.button(label, Ui.modifier().offset(10 + (index % columns) * (w + 5), 8 + (index / columns) * (h + 5)).size(w, h)
                .style(on ? "launchButton" : "inletSettings"), action);
    }

    void stop() {
        if (controller == null) return;
        controller.dispose();
        pilot.dispose();
        controller = pilot = null;
        inset.release();
        // Inspecting LODs with free flight must not teleport the walker, canoe or game camera.
        player.position().set(originalPosition);
        player.direction().set(originalDirection);
        player.up().set(originalUp);
        player.nearFar(originalNear, originalFar).update();
        player = null;
        hud = null;
    }

}
