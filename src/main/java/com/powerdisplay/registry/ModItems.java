package com.powerdisplay.registry;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.PeripheralType;
import com.powerdisplay.item.PeripheralBlockItem;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(PowerDisplayMod.MOD_ID);

    public static final DeferredItem<BlockItem> DISPLAY = ITEMS.register("display", () ->
            new BlockItem(ModBlocks.DISPLAY.get(), new Item.Properties())
    );

    public static final DeferredItem<PeripheralBlockItem> KEYBOARD = ITEMS.register("keyboard", () ->
            new PeripheralBlockItem(ModBlocks.KEYBOARD.get(), new Item.Properties(), PeripheralType.KEYBOARD)
    );

    public static final DeferredItem<PeripheralBlockItem> MOUSE = ITEMS.register("mouse", () ->
            new PeripheralBlockItem(ModBlocks.MOUSE.get(), new Item.Properties(), PeripheralType.MOUSE)
    );

    public static final DeferredItem<PeripheralBlockItem> KEYBOARD_MOUSE = ITEMS.register("keyboard_mouse", () ->
            new PeripheralBlockItem(ModBlocks.KEYBOARD_MOUSE.get(), new Item.Properties(), PeripheralType.KEYBOARD_MOUSE)
    );

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
    }

    private ModItems() {}
}
