package com.powerdisplay.client;

import com.powerdisplay.PowerDisplayConfig;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.network.DisplayConfigPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

public class DisplayConfigScreen extends Screen {
    private final BlockPos controllerPos;
    private final int screenBlocksW;
    private final int screenBlocksH;
    private final float voltage;
    private final float power;
    private final DisplayBlockEntity.PowerStatus powerStatus;

    private final String initialUrl;
    private final int initialResW;
    private final int initialResH;
    private float currentVolume;
    private float preMuteVolume = 1.0f;

    private EditBox urlBox;
    private EditBox widthBox;
    private EditBox heightBox;
    private Button volLabelBtn;
    private Button sensLabelBtn;

    private int panelLeft;
    private int panelTop;
    private static final int PANEL_W = 310;
    private static final int PANEL_H = 252;

    public DisplayConfigScreen(DisplayBlockEntity controller) {
        super(Component.translatable("screen.powerdisplay.display_config.title"));
        this.controllerPos = controller.getControllerPos();
        this.screenBlocksW = controller.getScreenWidth();
        this.screenBlocksH = controller.getScreenHeight();
        this.voltage = controller.getMeasuredVoltage();
        this.power = controller.getMeasuredPower();
        this.powerStatus = controller.getPowerStatus();
        this.initialUrl = controller.getUrl();
        this.initialResW = controller.getResWidth();
        this.initialResH = controller.getResHeight();
        this.currentVolume = Mth.clamp(controller.getVolume(), 0.0f, 1.0f);
        if (this.currentVolume > 0.01f) {
            this.preMuteVolume = this.currentVolume;
        }
    }

    @Override
    protected void init() {
        panelLeft = (this.width - PANEL_W) / 2;
        panelTop = (this.height - PANEL_H) / 2;

        // URL input
        urlBox = new EditBox(this.font, panelLeft + 14, panelTop + 46, PANEL_W - 28, 20,
                Component.translatable("screen.powerdisplay.url"));
        urlBox.setMaxLength(512);
        urlBox.setValue(initialUrl);
        addRenderableWidget(urlBox);

        // Quick browser navigation buttons
        int navY = panelTop + 72;
        addRenderableWidget(Button.builder(Component.literal("←"), b -> sendConfig("back"))
                .bounds(panelLeft + 14, navY, 28, 18).build());
        addRenderableWidget(Button.builder(Component.literal("→"), b -> sendConfig("forward"))
                .bounds(panelLeft + 46, navY, 28, 18).build());
        addRenderableWidget(Button.builder(Component.literal("↻"), b -> sendConfig("reload"))
                .bounds(panelLeft + 78, navY, 28, 18).build());
        addRenderableWidget(Button.builder(Component.translatable("screen.powerdisplay.go"), b -> sendConfig(""))
                .bounds(panelLeft + 112, navY, 64, 18).build());

        // Resolution Width & Height EditBoxes
        int resY = panelTop + 112;
        widthBox = new EditBox(this.font, panelLeft + 14, resY, 72, 18,
                Component.translatable("screen.powerdisplay.width"));
        widthBox.setMaxLength(4);
        widthBox.setFilter(s -> s.chars().allMatch(Character::isDigit));
        widthBox.setValue(String.valueOf(initialResW));
        addRenderableWidget(widthBox);

        heightBox = new EditBox(this.font, panelLeft + 106, resY, 72, 18,
                Component.translatable("screen.powerdisplay.height"));
        heightBox.setMaxLength(4);
        heightBox.setFilter(s -> s.chars().allMatch(Character::isDigit));
        heightBox.setValue(String.valueOf(initialResH));
        addRenderableWidget(heightBox);

        // Aspect ratio helper button
        addRenderableWidget(Button.builder(Component.translatable("screen.powerdisplay.fit_ratio"), b -> {
            int baseH = parseRes(heightBox.getValue(), 720, DisplayBlockEntity.MIN_RES_HEIGHT, DisplayBlockEntity.MAX_RES_HEIGHT);
            int computedW = Mth.clamp((int) Math.round(baseH * ((double) screenBlocksW / Math.max(1, screenBlocksH))),
                    DisplayBlockEntity.MIN_RES_WIDTH, DisplayBlockEntity.MAX_RES_WIDTH);
            widthBox.setValue(String.valueOf(computedW));
        }).bounds(panelLeft + 186, resY, 110, 18).build());

        // Resolution presets
        int presetY = panelTop + 136;
        addPresetButton(panelLeft + 14, presetY, 66, "640x360", 640, 360);
        addPresetButton(panelLeft + 85, presetY, 66, "854x480", 854, 480);
        addPresetButton(panelLeft + 156, presetY, 68, "1280x720", 1280, 720);
        addPresetButton(panelLeft + 229, presetY, 67, "1920x1080", 1920, 1080);

        // Volume controls (live synced to server & distance-attenuated audio!)
        int volY = panelTop + 166;
        addRenderableWidget(Button.builder(Component.literal("-"), b -> adjustVolume(-0.10f))
                .bounds(panelLeft + 160, volY, 24, 18).build());
        volLabelBtn = Button.builder(formatVolumeLabel(), b -> toggleMute())
                .bounds(panelLeft + 188, volY, 80, 18).build();
        addRenderableWidget(volLabelBtn);
        addRenderableWidget(Button.builder(Component.literal("+"), b -> adjustVolume(0.10f))
                .bounds(panelLeft + 272, volY, 24, 18).build());

        // Mouse sensitivity controls (client-side live tuning)
        int sensY = panelTop + 190;
        addRenderableWidget(Button.builder(Component.literal("-"), b -> adjustSensitivity(-0.25))
                .bounds(panelLeft + 160, sensY, 24, 18).build());
        sensLabelBtn = Button.builder(formatSensitivityLabel(), b -> adjustSensitivity(2.5 - ControlModeManager.getMouseSensitivity()))
                .bounds(panelLeft + 188, sensY, 80, 18).build();
        addRenderableWidget(sensLabelBtn);
        addRenderableWidget(Button.builder(Component.literal("+"), b -> adjustSensitivity(0.25))
                .bounds(panelLeft + 272, sensY, 24, 18).build());

        // Save & Cancel buttons
        int footerY = panelTop + PANEL_H - 28;
        addRenderableWidget(Button.builder(Component.translatable("screen.powerdisplay.apply"), b -> {
            sendConfig("");
            onClose();
        }).bounds(panelLeft + 14, footerY, 136, 20).build());

        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(panelLeft + PANEL_W - 150, footerY, 136, 20).build());
    }

    private void addPresetButton(int x, int y, int w, String label, int resW, int resH) {
        addRenderableWidget(Button.builder(Component.literal(label), b -> {
            widthBox.setValue(String.valueOf(resW));
            heightBox.setValue(String.valueOf(resH));
        }).bounds(x, y, w, 18).build());
    }

    private void adjustVolume(float delta) {
        currentVolume = Math.round(Mth.clamp(currentVolume + delta, 0.0f, 1.0f) * 100.0f) / 100.0f;
        if (currentVolume > 0.01f) {
            preMuteVolume = currentVolume;
        }
        if (volLabelBtn != null) {
            volLabelBtn.setMessage(formatVolumeLabel());
        }
        sendConfig("");
    }

    private void toggleMute() {
        if (currentVolume > 0.01f) {
            preMuteVolume = currentVolume;
            currentVolume = 0.0f;
        } else {
            currentVolume = preMuteVolume > 0.01f ? preMuteVolume : 1.0f;
        }
        if (volLabelBtn != null) {
            volLabelBtn.setMessage(formatVolumeLabel());
        }
        sendConfig("");
    }

    private Component formatVolumeLabel() {
        int pct = Math.round(currentVolume * 100f);
        return pct == 0
                ? Component.translatable("screen.powerdisplay.muted")
                : Component.literal(pct + "%");
    }

    private void adjustSensitivity(double delta) {
        if (!PowerDisplayConfig.CLIENT_SPEC.isLoaded()) return;
        double current = PowerDisplayConfig.CLIENT.mouseSensitivity.get();
        double next = Math.round(Mth.clamp(current + delta, 0.5, 10.0) * 100.0) / 100.0;
        PowerDisplayConfig.CLIENT.mouseSensitivity.set(next);
        PowerDisplayConfig.CLIENT_SPEC.save();
        if (sensLabelBtn != null) {
            sensLabelBtn.setMessage(formatSensitivityLabel());
        }
    }

    private Component formatSensitivityLabel() {
        return Component.literal(String.format("%.2fx", ControlModeManager.getMouseSensitivity()));
    }

    private void sendConfig(String navAction) {
        int resW = parseRes(widthBox.getValue(), initialResW, DisplayBlockEntity.MIN_RES_WIDTH, DisplayBlockEntity.MAX_RES_WIDTH);
        int resH = parseRes(heightBox.getValue(), initialResH, DisplayBlockEntity.MIN_RES_HEIGHT, DisplayBlockEntity.MAX_RES_HEIGHT);
        String url = urlBox.getValue().trim();
        PacketDistributor.sendToServer(new DisplayConfigPayload(
                controllerPos, url, resW, resH, currentVolume, navAction
        ));
    }

    private static int parseRes(String text, int fallback, int min, int max) {
        try {
            return Mth.clamp(Integer.parseInt(text.trim()), min, max);
        } catch (NumberFormatException e) {
            return Mth.clamp(fallback, min, max);
        }
    }

    @Override
    public void render(GuiGraphics gui, int mouseX, int mouseY, float partialTick) {
        renderBackground(gui, mouseX, mouseY, partialTick);

        // Panel background & border
        gui.fill(panelLeft - 2, panelTop - 2, panelLeft + PANEL_W + 2, panelTop + PANEL_H + 2, 0xFF1A222E);
        gui.fill(panelLeft, panelTop, panelLeft + PANEL_W, panelTop + PANEL_H, 0xF0101620);
        gui.fill(panelLeft, panelTop, panelLeft + PANEL_W, panelTop + 26, 0xFF1F2D40);

        // Title
        gui.drawString(this.font, this.title, panelLeft + 12, panelTop + 9, 0xFFFFFF);

        // Power telemetry badge on top-right
        int statusColor = switch (powerStatus) {
            case POWERED -> 0x4CE670;
            case STANDBY -> 0x55B8FF;
            case UNDERVOLTAGE -> 0xF5C242;
            case OVERVOLTAGE -> 0xFF4545;
            case OFF -> 0x8892A0;
        };
        String telemetry = String.format("%.0fV | %.0fW | %dx%d", voltage, power, screenBlocksW, screenBlocksH);
        int tw = this.font.width(telemetry);
        gui.drawString(this.font, telemetry, panelLeft + PANEL_W - tw - 10, panelTop + 9, statusColor);

        // Labels
        gui.drawString(this.font, Component.translatable("screen.powerdisplay.url_label"),
                panelLeft + 14, panelTop + 34, 0xB8C7D9);
        gui.drawString(this.font, Component.translatable("screen.powerdisplay.resolution_label"),
                panelLeft + 14, panelTop + 99, 0xB8C7D9);
        gui.drawString(this.font, "×", panelLeft + 92, panelTop + 117, 0xFFFFFF);
        gui.drawString(this.font, Component.translatable("screen.powerdisplay.volume_label"),
                panelLeft + 14, panelTop + 171, 0xB8C7D9);
        gui.drawString(this.font, Component.translatable("screen.powerdisplay.mouse_sensitivity_label"),
                panelLeft + 14, panelTop + 195, 0xB8C7D9);

        if (powerStatus != DisplayBlockEntity.PowerStatus.POWERED && powerStatus != DisplayBlockEntity.PowerStatus.STANDBY) {
            Component warn = Component.translatable("screen.powerdisplay.power_warning")
                    .withStyle(ChatFormatting.YELLOW);
            gui.drawString(this.font, warn, panelLeft + 184, panelTop + 77, 0xFFD055);
        }

        super.render(gui, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            sendConfig("");
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
