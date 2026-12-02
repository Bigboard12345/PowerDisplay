package com.powerdisplay.client;

import com.cinemamod.mcef.MCEFBrowser;
import com.powerdisplay.PowerDisplayConfig;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.block.PeripheralBlock;
import com.powerdisplay.block.PeripheralType;
import com.powerdisplay.compat.SableCompat;
import com.powerdisplay.network.DisplayInputPayload;
import com.powerdisplay.network.PeripheralControlPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Free-Camera Peripheral Control Mode (Keyboard / Mouse / Keyboard+Mouse):
 * - No touchscreen clicking on the Display block itself! Mouse control works ONLY via the Mouse / Keyboard & Mouse peripheral.
 * - Bare-hand rule: while controlling the Mouse peripheral, ONLY when your main hand is empty does clicking/moving control
 *   the browser cursor (holding an item is NOT recognized as mouse input).
 * - High-sensitivity delta cursor (higher sensitivity than camera movement, 60/144fps per-frame).
 * - Full multiplayer broadcast of clicks, cursor, scroll, and typing + remote cursor rendering.
 */
public final class ControlModeManager {
    private static final double MAX_CONTROL_DISTANCE = 16.0;
    private static final double BASE_DEGREES_AT_1X = 55.0;
    private static final long REMOTE_CURSOR_TTL_MS = 4_000L;
    private static final long MOUSE_MOVE_SYNC_INTERVAL_MS = 60L;

    // Active server-confirmed control session
    private static boolean active = false;
    @Nullable
    private static BlockPos activePeripheralPos = null;
    @Nullable
    private static BlockPos activeDisplayControllerPos = null;
    private static boolean activeHasKeyboard = false;
    private static boolean activeHasMouse = false;

    // Track ONLY mouse buttons whose GLFW_PRESS was actually captured inside Control Mode!
    private static final Set<Integer> CAPTURED_MOUSE_BUTTONS = new HashSet<>();

    // High-sensitivity virtual cursor state (normalized 0..1)
    private static double cursorU = 0.5;
    private static double cursorV = 0.5;
    private static float lastPlayerYaw = 0f;
    private static float lastPlayerPitch = 0f;
    private static boolean hasPrevRotation = false;

    @Nullable
    private static DisplayInteractionMath.ScreenHit controlCursor = null;

    // Remote multiplayer cursors keyed by display controller pos
    private record RemoteCursor(double u, double v, long updatedMs) {}
    private static final Map<BlockPos, RemoteCursor> REMOTE_CURSORS = new ConcurrentHashMap<>();

    private static int lastPixelX = 0;
    private static int lastPixelY = 0;
    private static long lastMoveSyncMs = 0L;
    private static long lastToggleRequestMs = 0L;

    public record CursorOverlay(double u, double v, boolean isLocalControl, boolean isRemote) {}

    public static boolean isControlModeActive() {
        return active && activeDisplayControllerPos != null && (activeHasKeyboard || activeHasMouse);
    }

    public static boolean isInControlModeFor(BlockPos controllerPos) {
        return isControlModeActive() && controllerPos.equals(activeDisplayControllerPos);
    }

    private static boolean isPlayerBareHanded(@Nullable Player player) {
        return player != null && player.getMainHandItem().isEmpty();
    }

    @Nullable
    public static CursorOverlay getCursorOverlayForDisplay(BlockPos controllerPos) {
        Minecraft mc = Minecraft.getInstance();
        if (isControlModeActive()
                && activeHasMouse
                && isPlayerBareHanded(mc.player)
                && controllerPos.equals(activeDisplayControllerPos)
                && controlCursor != null) {
            return new CursorOverlay(controlCursor.u(), controlCursor.v(), true, false);
        }
        RemoteCursor remote = REMOTE_CURSORS.get(controllerPos);
        if (remote != null) {
            if (System.currentTimeMillis() - remote.updatedMs() <= REMOTE_CURSOR_TTL_MS) {
                return new CursorOverlay(remote.u(), remote.v(), false, true);
            }
            REMOTE_CURSORS.remove(controllerPos);
        }
        return null;
    }

    public static double getMouseSensitivity() {
        return PowerDisplayConfig.CLIENT_SPEC.isLoaded()
                ? PowerDisplayConfig.CLIENT.mouseSensitivity.get()
                : 2.5;
    }

    private static void releaseVanillaInputs() {
        Minecraft mc = Minecraft.getInstance();
        KeyMapping.releaseAll();
        if (mc.options != null) {
            mc.options.keyUse.setDown(false);
            mc.options.keyAttack.setDown(false);
        }
        CAPTURED_MOUSE_BUTTONS.clear();
    }

    public static void requestPeripheralToggle(BlockPos peripheralPos, PeripheralType type) {
        long now = System.currentTimeMillis();
        if (now - lastToggleRequestMs < 180L) return;
        lastToggleRequestMs = now;

        releaseVanillaInputs();

        PacketDistributor.sendToServer(new PeripheralControlPayload(
                PeripheralControlPayload.REQUEST_TOGGLE,
                peripheralPos,
                activeDisplayControllerPos != null ? activeDisplayControllerPos : BlockPos.ZERO,
                type.hasKeyboard(),
                type.hasMouse(),
                ""
        ));
    }

    public static void handleSessionPacket(PeripheralControlPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return;

        releaseVanillaInputs();

        if (payload.action() == PeripheralControlPayload.SESSION_REVOKED) {
            boolean wasActive = active;
            clearLocalSessionState();

            String reason = payload.reasonOrActor();
            if ("no_display".equals(reason)) {
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.no_display_found").withStyle(ChatFormatting.RED), true);
            } else if ("no_power".equals(reason)) {
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.display_no_power").withStyle(ChatFormatting.YELLOW), true);
            } else if (reason.startsWith("handoff:")) {
                String taker = reason.substring("handoff:".length());
                player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 0.75f);
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.control_handoff", taker).withStyle(ChatFormatting.YELLOW), true);
            } else if (wasActive) {
                player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 0.85f);
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.control_ended").withStyle(ChatFormatting.GRAY), true);
            }
            return;
        }

        if (payload.action() == PeripheralControlPayload.SESSION_UPDATE) {
            boolean wasMouseActive = active && activeHasMouse && payload.controllerPos().equals(activeDisplayControllerPos);

            active = true;
            activePeripheralPos = payload.peripheralPos().immutable();
            activeDisplayControllerPos = payload.controllerPos().immutable();
            activeHasKeyboard = payload.hasKeyboard();
            activeHasMouse = payload.hasMouse();

            if (level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl && ctrl.isController()) {
                if (activeHasMouse && !wasMouseActive) {
                    Vec3 eyePos = SableCompat.getEyePosition(player, 1.0f);
                    Vec3 lookVec = player.getViewVector(1.0f);
                    DisplayInteractionMath.ScreenHit initialHit =
                            DisplayInteractionMath.raycastScreen(ctrl, eyePos, lookVec, 24.0, false);
                    cursorU = initialHit != null ? initialHit.u() : 0.5;
                    cursorV = initialHit != null ? initialHit.v() : 0.5;
                    lastPlayerYaw = player.getYRot();
                    lastPlayerPitch = player.getXRot();
                    hasPrevRotation = true;
                    updateControlCursor(ctrl, true, true);
                } else if (!activeHasMouse) {
                    controlCursor = null;
                }

                MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
                if (browser != null) {
                    browser.setFocus(true);
                }
            }

            player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 1.3f);
            Component modeName = getActiveModeLabel();
            String reason = payload.reasonOrActor();
            if (reason.startsWith("handoff:")) {
                String taker = reason.substring("handoff:".length());
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.partial_handoff", taker, modeName)
                                .withStyle(ChatFormatting.YELLOW), true);
            } else {
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.control_started", modeName)
                                .withStyle(ChatFormatting.AQUA), true);
            }
        }
    }

    public static void exitControlMode(boolean notifyServerAndPlayer) {
        BlockPos oldController = activeDisplayControllerPos;
        boolean wasActive = active;

        clearLocalSessionState();
        releaseVanillaInputs();

        if (notifyServerAndPlayer && wasActive) {
            if (oldController != null) {
                PacketDistributor.sendToServer(new PeripheralControlPayload(
                        PeripheralControlPayload.RELEASE_ALL,
                        BlockPos.ZERO,
                        oldController,
                        false,
                        false,
                        ""
                ));
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                mc.player.playSound(SoundEvents.UI_BUTTON_CLICK.value(), 0.5f, 0.85f);
                mc.player.displayClientMessage(
                        Component.translatable("message.powerdisplay.control_ended").withStyle(ChatFormatting.GRAY),
                        true
                );
            }
        }
    }

    private static void clearLocalSessionState() {
        if (activeDisplayControllerPos != null) {
            MCEFBrowser browser = BrowserManager.getExisting(activeDisplayControllerPos);
            if (browser != null) {
                browser.setFocus(false);
            }
        }
        active = false;
        activePeripheralPos = null;
        activeDisplayControllerPos = null;
        activeHasKeyboard = false;
        activeHasMouse = false;
        controlCursor = null;
        hasPrevRotation = false;
    }

    private static Component getActiveModeLabel() {
        if (activeHasKeyboard && activeHasMouse) {
            return Component.translatable("peripheral.powerdisplay.keyboard_mouse");
        } else if (activeHasKeyboard) {
            return Component.translatable("peripheral.powerdisplay.keyboard");
        } else {
            return Component.translatable("peripheral.powerdisplay.mouse");
        }
    }

    public static void onDisplayRemoved(BlockPos pos) {
        REMOTE_CURSORS.remove(pos);
        if (active && pos.equals(activeDisplayControllerPos)) {
            exitControlMode(false);
        }
    }

    public static void onPeripheralRemoved(BlockPos pos) {
        if (active && pos.equals(activePeripheralPos)) {
            exitControlMode(true);
        }
    }

    public static void onDisconnect() {
        clearLocalSessionState();
        releaseVanillaInputs();
        REMOTE_CURSORS.clear();
        BrowserManager.destroyAll();
    }

    /**
     * Applies browser input events received from ANOTHER player in multiplayer!
     */
    public static void applyRemoteInput(DisplayInputPayload payload) {
        Minecraft mc = Minecraft.getInstance();
        Level level = mc.level;
        if (level == null) return;
        if (mc.player != null && mc.player.getUUID().equals(payload.actorId())) return;

        if (!(level.getBlockEntity(payload.controllerPos()) instanceof DisplayBlockEntity ctrl)
                || !ctrl.isController() || !ctrl.isScreenPowered()) {
            return;
        }

        MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
        if (browser == null) return;

        switch (payload.inputType()) {
            case DisplayInputPayload.MOUSE_MOVE -> {
                browser.sendMouseMove(payload.a(), payload.b());
                updateRemoteCursor(ctrl, payload.a(), payload.b());
            }
            case DisplayInputPayload.MOUSE_PRESS -> {
                browser.setFocus(true);
                browser.sendMouseMove(payload.a(), payload.b());
                browser.sendMousePress(payload.a(), payload.b(), payload.c());
                updateRemoteCursor(ctrl, payload.a(), payload.b());
            }
            case DisplayInputPayload.MOUSE_RELEASE -> {
                browser.sendMouseRelease(payload.a(), payload.b(), payload.c());
                updateRemoteCursor(ctrl, payload.a(), payload.b());
            }
            case DisplayInputPayload.MOUSE_WHEEL -> {
                browser.sendMouseWheel(payload.a(), payload.b(), payload.c() / 100.0, 0);
                updateRemoteCursor(ctrl, payload.a(), payload.b());
            }
            case DisplayInputPayload.KEY_PRESS -> {
                browser.setFocus(true);
                browser.sendKeyPress(payload.a(), payload.b(), payload.c());
            }
            case DisplayInputPayload.KEY_RELEASE -> browser.sendKeyRelease(payload.a(), payload.b(), payload.c());
            case DisplayInputPayload.CHAR_TYPED -> {
                browser.setFocus(true);
                for (char ch : Character.toChars(payload.a())) {
                    browser.sendKeyTyped(ch, payload.b());
                }
            }
        }
    }

    private static void updateRemoteCursor(DisplayBlockEntity ctrl, int px, int py) {
        double u = Mth.clamp((double) px / Math.max(1, ctrl.getResWidth() - 1), 0.0, 1.0);
        double v = Mth.clamp((double) py / Math.max(1, ctrl.getResHeight() - 1), 0.0, 1.0);
        REMOTE_CURSORS.put(ctrl.getBlockPos().immutable(), new RemoteCursor(u, v, System.currentTimeMillis()));
    }

    private static void sendInputToServer(BlockPos controllerPos, byte type, int a, int b, int c) {
        Minecraft mc = Minecraft.getInstance();
        UUID pid = mc.player != null ? mc.player.getUUID() : new UUID(0L, 0L);
        PacketDistributor.sendToServer(new DisplayInputPayload(controllerPos, type, a, b, c, pid));
    }

    // ---- Per-Frame Amplified Delta Mouse Movement (Bare-Hand Only in Mouse Control Mode!) ----

    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        if (!isControlModeActive() || !activeHasMouse) return;

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) return;

        float currentYaw = player.getYRot();
        float currentPitch = player.getXRot();

        // Pause cursor delta if GUI is open OR player is holding an item (not bare-handed)
        if (mc.screen != null || !isPlayerBareHanded(player)) {
            lastPlayerYaw = currentYaw;
            lastPlayerPitch = currentPitch;
            return;
        }

        if (!hasPrevRotation) {
            lastPlayerYaw = currentYaw;
            lastPlayerPitch = currentPitch;
            hasPrevRotation = true;
            return;
        }

        double dYaw = Mth.wrapDegrees(currentYaw - lastPlayerYaw);
        double dPitch = currentPitch - lastPlayerPitch;
        lastPlayerYaw = currentYaw;
        lastPlayerPitch = currentPitch;

        if (Math.abs(dYaw) < 1e-4 && Math.abs(dPitch) < 1e-4) {
            return;
        }

        if (!(level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl)
                || !ctrl.isController() || !ctrl.isScreenPowered()) {
            return;
        }

        double sensitivity = getMouseSensitivity();
        double aspect = (double) ctrl.getScreenWidth() / Math.max(1, ctrl.getScreenHeight());
        double sqrtAspect = Math.sqrt(aspect);
        double spanDegH = (BASE_DEGREES_AT_1X / sensitivity) * sqrtAspect;
        double spanDegV = (BASE_DEGREES_AT_1X / sensitivity) / sqrtAspect;

        cursorU = Mth.clamp(cursorU + (dYaw / spanDegH), 0.0, 1.0);
        cursorV = Mth.clamp(cursorV + (dPitch / spanDegV), 0.0, 1.0);

        updateControlCursor(ctrl, false, true);
    }

    private static void updateControlCursor(DisplayBlockEntity ctrl, boolean forceSend, boolean broadcastThrottled) {
        int resW = Math.max(1, ctrl.getResWidth());
        int resH = Math.max(1, ctrl.getResHeight());
        int px = Mth.clamp((int) Math.round(cursorU * (resW - 1)), 0, resW - 1);
        int py = Mth.clamp((int) Math.round(cursorV * (resH - 1)), 0, resH - 1);

        controlCursor = new DisplayInteractionMath.ScreenHit(
                ctrl.getBlockPos(), cursorU, cursorV, px, py, 0.0
        );

        if (forceSend || px != lastPixelX || py != lastPixelY) {
            lastPixelX = px;
            lastPixelY = py;
            MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
            if (browser != null) {
                browser.sendMouseMove(lastPixelX, lastPixelY);
            }
            if (broadcastThrottled) {
                long now = System.currentTimeMillis();
                if (forceSend || now - lastMoveSyncMs >= MOUSE_MOVE_SYNC_INTERVAL_MS) {
                    lastMoveSyncMs = now;
                    sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.MOUSE_MOVE, lastPixelX, lastPixelY, 0);
                }
            }
        }
    }

    // ---- Client Tick: Browser Audio/Auto-Sleep Maintenance & Session Validation ----

    public static void onClientTick(ClientTickEvent.Post event) {
        BrowserManager.tickMaintenance();

        Minecraft mc = Minecraft.getInstance();
        Player player = mc.player;
        Level level = mc.level;
        if (player == null || level == null) {
            if (active) clearLocalSessionState();
            return;
        }

        if (isControlModeActive()) {
            validateActiveControlMode(level, player);
        }
    }

    private static void validateActiveControlMode(Level level, Player player) {
        if (activePeripheralPos != null) {
            BlockState pState = level.getBlockState(activePeripheralPos);
            if (!(pState.getBlock() instanceof PeripheralBlock)
                    || SableCompat.distanceSquared(level, activePeripheralPos, player) > MAX_CONTROL_DISTANCE * MAX_CONTROL_DISTANCE) {
                exitControlMode(true);
                return;
            }
        }
        if (!(level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl)
                || !ctrl.isController() || !ctrl.isScreenPowered()) {
            exitControlMode(true);
        }
    }

    // ---- Mouse Click & Scroll Interception in Control Mode ----

    public static void onMouseButtonPre(InputEvent.MouseButton.Pre event) {
        if (!isControlModeActive()) return;

        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.level == null || mc.player == null) return;

        int button = event.getButton();
        int action = event.getAction();

        if (action == GLFW.GLFW_RELEASE) {
            if (!CAPTURED_MOUSE_BUTTONS.remove(button)) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) mc.options.keyUse.setDown(false);
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) mc.options.keyAttack.setDown(false);
                return;
            }
            if (activeHasMouse && (button == 0 || button == 1 || button == 2)) {
                if (mc.level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl && ctrl.isScreenPowered()) {
                    MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
                    if (browser != null) {
                        browser.sendMouseRelease(lastPixelX, lastPixelY, button);
                        sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.MOUSE_RELEASE, lastPixelX, lastPixelY, button);
                    }
                }
            }
            event.setCanceled(true);
            return;
        }

        if (action != GLFW.GLFW_PRESS) return;

        // Looking at any PeripheralBlock and clicking toggles / releases Control Mode
        BlockPos lookedPeripheral = getLookedAtPeripheralPos(mc);
        if (lookedPeripheral != null && (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT || button == GLFW.GLFW_MOUSE_BUTTON_LEFT)) {
            BlockState pState = mc.level.getBlockState(lookedPeripheral);
            if (pState.getBlock() instanceof PeripheralBlock pb) {
                CAPTURED_MOUSE_BUTTONS.add(button);
                event.setCanceled(true);
                requestPeripheralToggle(lookedPeripheral, pb.getPeripheralType());
                return;
            }
        }

        // Bare-hand ONLY mouse control inside Mouse Control Mode!
        // Holding any item is NOT recognized as browser mouse interaction.
        if (activeHasMouse && isPlayerBareHanded(mc.player) && (button == 0 || button == 1 || button == 2)) {
            CAPTURED_MOUSE_BUTTONS.add(button);
            if (mc.level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl && ctrl.isScreenPowered()) {
                MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
                if (browser != null) {
                    updateControlCursor(ctrl, false, false);
                    browser.setFocus(true);
                    browser.sendMouseMove(lastPixelX, lastPixelY);
                    browser.sendMousePress(lastPixelX, lastPixelY, button);
                    BrowserManager.markLocalInteraction(ctrl.getBlockPos());
                    sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.MOUSE_PRESS, lastPixelX, lastPixelY, button);
                }
            }
            event.setCanceled(true);
        }
    }

    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        if (!isControlModeActive() || !activeHasMouse) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.level == null || !isPlayerBareHanded(mc.player)) return;

        if (mc.level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl && ctrl.isScreenPowered()) {
            MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
            if (browser != null) {
                double delta = event.getScrollDeltaY();
                browser.sendMouseWheel(lastPixelX, lastPixelY, delta, 0);
                BrowserManager.markLocalInteraction(ctrl.getBlockPos());
                sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.MOUSE_WHEEL,
                        lastPixelX, lastPixelY, (int) Math.round(delta * 100.0));
            }
        }
        event.setCanceled(true);
    }

    @Nullable
    private static BlockPos getLookedAtPeripheralPos(Minecraft mc) {
        if (mc.level == null) return null;
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = bhr.getBlockPos();
            if (mc.level.getBlockState(pos).getBlock() instanceof PeripheralBlock) {
                return pos;
            }
        }
        return null;
    }

    // ---- Keyboard Interception (called from KeyboardHandlerMixin) ----

    public static boolean handleKeyPress(int key, int scanCode, int action, int modifiers) {
        if (!isControlModeActive()) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.level == null) return false;

        if (key == GLFW.GLFW_KEY_ESCAPE && action == GLFW.GLFW_PRESS) {
            exitControlMode(true);
            return true;
        }

        if (!activeHasKeyboard) {
            return false;
        }

        if (mc.level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl && ctrl.isScreenPowered()) {
            MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
            if (browser != null) {
                browser.setFocus(true);
                if (action == GLFW.GLFW_PRESS || action == GLFW.GLFW_REPEAT) {
                    browser.sendKeyPress(key, scanCode, modifiers);
                    BrowserManager.markLocalInteraction(ctrl.getBlockPos());
                    sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.KEY_PRESS, key, scanCode, modifiers);
                } else if (action == GLFW.GLFW_RELEASE) {
                    browser.sendKeyRelease(key, scanCode, modifiers);
                    sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.KEY_RELEASE, key, scanCode, modifiers);
                }
            }
        }
        return true;
    }

    public static boolean handleCharTyped(int codePoint, int modifiers) {
        if (!isControlModeActive() || !activeHasKeyboard) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null || mc.level == null) return false;

        if (mc.level.getBlockEntity(activeDisplayControllerPos) instanceof DisplayBlockEntity ctrl && ctrl.isScreenPowered()) {
            MCEFBrowser browser = BrowserManager.getOrCreate(ctrl);
            if (browser != null) {
                for (char ch : Character.toChars(codePoint)) {
                    browser.sendKeyTyped(ch, modifiers);
                }
                BrowserManager.markLocalInteraction(ctrl.getBlockPos());
                sendInputToServer(ctrl.getBlockPos(), DisplayInputPayload.CHAR_TYPED, codePoint, modifiers, 0);
            }
        }
        return true;
    }

    // ---- Subtle HUD Status Pill ----

    public static void onRenderGui(RenderGuiEvent.Post event) {
        if (!isControlModeActive()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;

        GuiGraphics gui = event.getGuiGraphics();
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        BlockPos looked = getLookedAtPeripheralPos(mc);
        boolean aimingActivePeripheral = looked != null && looked.equals(activePeripheralPos);
        Component text;
        int bg;
        if (aimingActivePeripheral) {
            text = Component.translatable("hud.powerdisplay.click_to_release").withStyle(ChatFormatting.GOLD);
            bg = 0xC8332408;
        } else if (activeHasMouse && !isPlayerBareHanded(mc.player)) {
            text = Component.translatable("hud.powerdisplay.bare_hand_paused").withStyle(ChatFormatting.YELLOW);
            bg = 0xB82B240E;
        } else {
            text = Component.translatable("hud.powerdisplay.controlling", getActiveModeLabel())
                    .withStyle(ChatFormatting.AQUA);
            bg = 0xB80E1824;
        }

        int textW = mc.font.width(text);
        int x = (sw - textW) / 2;
        int y = sh - 54;

        gui.fill(x - 6, y - 3, x + textW + 6, y + 11, bg);
        gui.drawString(mc.font, text, x, y, 0xFFFFFF);
    }

    private ControlModeManager() {}
}
