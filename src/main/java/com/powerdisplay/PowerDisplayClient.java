package com.powerdisplay;

import com.powerdisplay.client.ControlModeManager;
import com.powerdisplay.client.DisplayRenderer;
import com.powerdisplay.ponder.PowerDisplayPonderPlugin;
import com.powerdisplay.registry.ModBlockEntities;
import net.createmod.ponder.foundation.PonderIndex;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.common.NeoForge;

public final class PowerDisplayClient {
    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(PowerDisplayClient::registerRenderers);
        modEventBus.addListener(PowerDisplayClient::onClientSetup);

        IEventBus gameBus = NeoForge.EVENT_BUS;
        gameBus.addListener(ControlModeManager::onClientTick);
        gameBus.addListener(ControlModeManager::onRenderFramePre);
        gameBus.addListener(ControlModeManager::onMouseButtonPre);
        gameBus.addListener(ControlModeManager::onMouseScroll);
        gameBus.addListener(ControlModeManager::onRenderGui);
        gameBus.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> ControlModeManager.onDisconnect());
    }

    private static void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> PonderIndex.addPlugin(new PowerDisplayPonderPlugin()));
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(ModBlockEntities.DISPLAY.get(), DisplayRenderer::new);
    }

    private PowerDisplayClient() {}
}
