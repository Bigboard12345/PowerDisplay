package com.powerdisplay.ponder;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.registry.ModBlocks;
import com.powerdisplay.registry.ModItems;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import org.patryk3211.powergrid.ponder.PowerGridPonderTags;

public final class PowerDisplayPonderTags {
    public static final ResourceLocation WEB_DISPLAYS = PowerDisplayMod.id("web_displays");

    public static void register(PonderTagRegistrationHelper<ResourceLocation> helper) {
        helper.registerTag(WEB_DISPLAYS)
                .title("Power Displays")
                .description("Multiblock web displays powered by realistic Power Grid electricity and desk peripherals")
                .item(ModItems.DISPLAY.get(), true, false)
                .addToIndex()
                .register();

        helper.addToTag(WEB_DISPLAYS)
                .add(ModBlocks.DISPLAY.getId())
                .add(ModBlocks.KEYBOARD.getId())
                .add(ModBlocks.MOUSE.getId())
                .add(ModBlocks.KEYBOARD_MOUSE.getId());

        // Also list the Display directly inside Create: Power Grid's Electric Devices category!
        helper.addToTag(PowerGridPonderTags.ELECTRIC_DEVICES)
                .add(ModBlocks.DISPLAY.getId());
    }

    private PowerDisplayPonderTags() {}
}
