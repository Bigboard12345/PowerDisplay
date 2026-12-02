package com.powerdisplay.registry;

import com.powerdisplay.PowerDisplayMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, PowerDisplayMod.MOD_ID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB =
            CREATIVE_TABS.register("main", () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.powerdisplay"))
                    .icon(() -> new ItemStack(ModItems.DISPLAY.get()))
                    .displayItems((params, output) -> {
                        output.accept(ModItems.DISPLAY.get());
                        output.accept(ModItems.KEYBOARD.get());
                        output.accept(ModItems.MOUSE.get());
                    })
                    .build()
            );

    public static void register(IEventBus bus) {
        CREATIVE_TABS.register(bus);
    }

    private ModCreativeTabs() {}
}
