package com.powerdisplay.registry;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.DisplayBlock;
import com.powerdisplay.block.PeripheralBlock;
import com.powerdisplay.block.PeripheralType;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(PowerDisplayMod.MOD_ID);

    public static final DeferredBlock<DisplayBlock> DISPLAY = BLOCKS.register("display", () ->
            new DisplayBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_BLACK)
                    .strength(2.0f, 6.0f)
                    .sound(SoundType.METAL)
                    .noOcclusion()
                    .lightLevel(state -> state.getValue(DisplayBlock.POWERED) ? 10 : 0)
            )
    );

    public static final DeferredBlock<PeripheralBlock> KEYBOARD = BLOCKS.register("keyboard", () ->
            new PeripheralBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.8f, 3.0f)
                    .sound(SoundType.METAL)
                    .noOcclusion(),
                    PeripheralType.KEYBOARD
            )
    );

    public static final DeferredBlock<PeripheralBlock> MOUSE = BLOCKS.register("mouse", () ->
            new PeripheralBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.8f, 3.0f)
                    .sound(SoundType.METAL)
                    .noOcclusion(),
                    PeripheralType.MOUSE
            )
    );

    public static final DeferredBlock<PeripheralBlock> KEYBOARD_MOUSE = BLOCKS.register("keyboard_mouse", () ->
            new PeripheralBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.COLOR_GRAY)
                    .strength(0.8f, 3.0f)
                    .sound(SoundType.METAL)
                    .noOcclusion(),
                    PeripheralType.KEYBOARD_MOUSE
            )
    );

    public static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    private ModBlocks() {}
}
