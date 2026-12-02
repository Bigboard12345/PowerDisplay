package com.powerdisplay.client;

import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.block.PeripheralType;
import com.powerdisplay.network.DisplayInputPayload;
import com.powerdisplay.network.PeripheralControlPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;

/**
 * Safe bridge from common block/network code to client-only classes.
 */
public final class ClientHooks {

    public static void openDisplayConfig(BlockPos clickedPos) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        ClientOnly.openDisplayConfig(clickedPos);
    }

    public static void requestPeripheralToggle(BlockPos peripheralPos, PeripheralType type) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        ClientOnly.requestPeripheralToggle(peripheralPos, type);
    }

    public static void handlePeripheralSessionPacket(PeripheralControlPayload payload) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        ClientOnly.handlePeripheralSessionPacket(payload);
    }

    public static void handleRemoteDisplayInput(DisplayInputPayload payload) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        ClientOnly.handleRemoteDisplayInput(payload);
    }

    public static void onDisplayRemoved(BlockPos pos) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        ClientOnly.onDisplayRemoved(pos);
    }

    public static void onPeripheralRemoved(BlockPos pos) {
        if (FMLEnvironment.dist != Dist.CLIENT) return;
        ClientOnly.onPeripheralRemoved(pos);
    }

    private static final class ClientOnly {
        static void openDisplayConfig(BlockPos clickedPos) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.level == null) return;
            if (mc.level.getBlockEntity(clickedPos) instanceof DisplayBlockEntity dbe) {
                DisplayBlockEntity ctrl = dbe.getController();
                if (ctrl != null) {
                    mc.setScreen(new DisplayConfigScreen(ctrl));
                }
            }
        }

        static void requestPeripheralToggle(BlockPos peripheralPos, PeripheralType type) {
            ControlModeManager.requestPeripheralToggle(peripheralPos, type);
        }

        static void handlePeripheralSessionPacket(PeripheralControlPayload payload) {
            ControlModeManager.handleSessionPacket(payload);
        }

        static void handleRemoteDisplayInput(DisplayInputPayload payload) {
            ControlModeManager.applyRemoteInput(payload);
        }

        static void onDisplayRemoved(BlockPos pos) {
            BrowserManager.destroyBrowser(pos);
            ControlModeManager.onDisplayRemoved(pos);
        }

        static void onPeripheralRemoved(BlockPos pos) {
            ControlModeManager.onPeripheralRemoved(pos);
        }
    }

    private ClientHooks() {}
}
