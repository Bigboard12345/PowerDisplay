package com.powerdisplay.ponder;

import com.powerdisplay.registry.ModBlocks;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import org.patryk3211.powergrid.ponder.PowerGridPonderTags;

public final class PowerDisplayPonderScenes {

    public static void register(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        helper.forComponents(ModBlocks.DISPLAY.getId())
                .addStoryBoard("display/power_and_multiblock",
                        DisplayPonderScenes::powerAndMultiblock,
                        PowerDisplayPonderTags.WEB_DISPLAYS,
                        PowerGridPonderTags.ELECTRIC_DEVICES)
                .addStoryBoard("display/resolution_and_hand",
                        DisplayPonderScenes::resolutionAndHand,
                        PowerDisplayPonderTags.WEB_DISPLAYS)
                .addStoryBoard("display/peripherals",
                        DisplayPonderScenes::peripheralsAndControl,
                        PowerDisplayPonderTags.WEB_DISPLAYS);

        helper.forComponents(
                        ModBlocks.KEYBOARD.getId(),
                        ModBlocks.MOUSE.getId(),
                        ModBlocks.KEYBOARD_MOUSE.getId()
                )
                .addStoryBoard("display/peripherals",
                        DisplayPonderScenes::peripheralsAndControl,
                        PowerDisplayPonderTags.WEB_DISPLAYS);
    }

    private PowerDisplayPonderScenes() {}
}
