package com.powerdisplay.ponder;

import com.powerdisplay.PowerDisplayMod;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.createmod.ponder.api.level.PonderLevel;
import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.api.registration.PonderTagRegistrationHelper;
import net.minecraft.resources.ResourceLocation;
import org.patryk3211.powergrid.electricity.base.ElectricBehaviour;

public class PowerDisplayPonderPlugin implements PonderPlugin {

    @Override
    public String getModId() {
        return PowerDisplayMod.MOD_ID;
    }

    @Override
    public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
        PowerDisplayPonderScenes.register(helper);
    }

    @Override
    public void registerTags(PonderTagRegistrationHelper<ResourceLocation> helper) {
        PowerDisplayPonderTags.register(helper);
    }

    @Override
    public void onPonderLevelRestore(PonderLevel ponderLevel) {
        for (var be : ponderLevel.getBlockEntities()) {
            var electric = BlockEntityBehaviour.get(be, ElectricBehaviour.TYPE);
            if (electric != null) {
                electric.unpause();
            }
        }
    }
}
