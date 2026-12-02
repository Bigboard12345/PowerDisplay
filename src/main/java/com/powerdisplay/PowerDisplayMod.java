package com.powerdisplay;

import com.powerdisplay.network.ModNetwork;
import com.powerdisplay.registry.*;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Mod(PowerDisplayMod.MOD_ID)
public class PowerDisplayMod {
    public static final String MOD_ID = "powerdisplay";
    public static final Logger LOGGER = LoggerFactory.getLogger("PowerDisplay");

    public PowerDisplayMod(IEventBus modEventBus, ModContainer modContainer) {
        LOGGER.info("Initializing Create: Power Display");

        modContainer.registerConfig(ModConfig.Type.SERVER, PowerDisplayConfig.SERVER_SPEC);
        modContainer.registerConfig(ModConfig.Type.CLIENT, PowerDisplayConfig.CLIENT_SPEC);

        ModDataComponents.register(modEventBus);
        ModBlocks.register(modEventBus);
        ModItems.register(modEventBus);
        ModBlockEntities.register(modEventBus);
        ModCreativeTabs.register(modEventBus);

        modEventBus.addListener(ModNetwork::register);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            PowerDisplayClient.init(modEventBus);
        }
    }

    public static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
    }
}
