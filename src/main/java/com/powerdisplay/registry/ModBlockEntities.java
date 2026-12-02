package com.powerdisplay.registry;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.block.PeripheralBlockEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlockEntities {
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, PowerDisplayMod.MOD_ID);

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DisplayBlockEntity>> DISPLAY =
            BLOCK_ENTITIES.register("display", () ->
                    BlockEntityType.Builder.of(
                            (pos, state) -> new DisplayBlockEntity(ModBlockEntities.DISPLAY.get(), pos, state),
                            ModBlocks.DISPLAY.get()
                    ).build(null)
            );

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PeripheralBlockEntity>> PERIPHERAL =
            BLOCK_ENTITIES.register("peripheral", () ->
                    BlockEntityType.Builder.of(
                            (pos, state) -> new PeripheralBlockEntity(ModBlockEntities.PERIPHERAL.get(), pos, state),
                            ModBlocks.KEYBOARD.get(),
                            ModBlocks.MOUSE.get(),
                            ModBlocks.KEYBOARD_MOUSE.get()
                    ).build(null)
            );

    public static void register(IEventBus bus) {
        BLOCK_ENTITIES.register(bus);
    }

    private ModBlockEntities() {}
}
