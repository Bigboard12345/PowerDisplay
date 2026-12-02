package com.powerdisplay.item;

import com.powerdisplay.block.DisplayBlock;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.block.PeripheralType;
import com.powerdisplay.registry.ModDataComponents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

public class PeripheralBlockItem extends BlockItem {
    private final PeripheralType peripheralType;

    public PeripheralBlockItem(Block block, Properties properties, PeripheralType peripheralType) {
        super(block, properties);
        this.peripheralType = peripheralType;
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        Player player = context.getPlayer();
        BlockState clicked = level.getBlockState(pos);

        // Shift + Right-Click a Display block while holding Keyboard/Mouse to bind coordinates!
        if (player != null && player.isShiftKeyDown() && clicked.getBlock() instanceof DisplayBlock) {
            if (!level.isClientSide) {
                BlockPos target = pos;
                if (level.getBlockEntity(pos) instanceof DisplayBlockEntity dbe) {
                    DisplayBlockEntity ctrl = dbe.getController();
                    if (ctrl != null) target = ctrl.getControllerPos();
                }
                context.getItemInHand().set(ModDataComponents.LINKED_DISPLAY.get(), target);
                level.playSound(null, pos, SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.5f, 1.4f);
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.bound_to_display",
                                target.getX(), target.getY(), target.getZ()).withStyle(ChatFormatting.AQUA),
                        true
                );
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        return super.useOn(context);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        BlockPos bound = stack.get(ModDataComponents.LINKED_DISPLAY.get());
        if (bound != null) {
            tooltip.add(Component.translatable("tooltip.powerdisplay.bound_pos",
                    bound.getX(), bound.getY(), bound.getZ()).withStyle(ChatFormatting.AQUA));
        } else {
            tooltip.add(Component.translatable("tooltip.powerdisplay.auto_link_hint").withStyle(ChatFormatting.GRAY));
        }

        if (peripheralType == PeripheralType.KEYBOARD) {
            tooltip.add(Component.translatable("tooltip.powerdisplay.combine_with_mouse").withStyle(ChatFormatting.DARK_GRAY));
        } else if (peripheralType == PeripheralType.MOUSE) {
            tooltip.add(Component.translatable("tooltip.powerdisplay.combine_with_keyboard").withStyle(ChatFormatting.DARK_GRAY));
        }
    }
}
