package com.powerdisplay.block;

import com.powerdisplay.client.ClientHooks;
import com.powerdisplay.registry.ModBlockEntities;
import com.powerdisplay.registry.ModBlocks;
import com.powerdisplay.registry.ModDataComponents;
import com.powerdisplay.registry.ModItems;
import com.simibubi.create.foundation.block.IBE;
import net.createmod.catnip.math.VoxelShaper;
import net.minecraft.ChatFormatting;
import net.minecraft.MethodsReturnNonnullByDefault;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import javax.annotation.ParametersAreNonnullByDefault;

@MethodsReturnNonnullByDefault
@ParametersAreNonnullByDefault
public class PeripheralBlock extends HorizontalDirectionalBlock implements IBE<PeripheralBlockEntity> {

    public static final com.mojang.serialization.MapCodec<PeripheralBlock> CODEC =
            simpleCodec(props -> new PeripheralBlock(props, PeripheralType.KEYBOARD));

    private static final VoxelShaper KEYBOARD_SHAPE =
            VoxelShaper.forHorizontal(box(1, 0, 4, 15, 2, 12), Direction.NORTH);
    private static final VoxelShaper MOUSE_SHAPE =
            VoxelShaper.forHorizontal(box(5, 0, 4, 11, 2, 12), Direction.NORTH);
    private static final VoxelShaper COMBINED_SHAPE =
            VoxelShaper.forHorizontal(box(0.5, 0, 3, 15.5, 2.2, 13), Direction.NORTH);

    private final PeripheralType peripheralType;

    public PeripheralBlock(Properties properties, PeripheralType peripheralType) {
        super(properties);
        this.peripheralType = peripheralType;
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected com.mojang.serialization.MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    public PeripheralType getPeripheralType() {
        return peripheralType;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Direction dir = state.getValue(FACING);
        return switch (peripheralType) {
            case KEYBOARD -> KEYBOARD_SHAPE.get(dir);
            case MOUSE -> MOUSE_SHAPE.get(dir);
            case KEYBOARD_MOUSE -> COMBINED_SHAPE.get(dir);
        };
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PeripheralBlockEntity pbe) {
            BlockPos bound = stack.get(ModDataComponents.LINKED_DISPLAY.get());
            if (bound != null) {
                pbe.setLinkedDisplay(bound);
            } else {
                pbe.autoLinkNearestDisplay();
            }
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        if (!state.is(newState.getBlock())) {
            if (level.isClientSide) {
                ClientHooks.onPeripheralRemoved(pos);
            } else if (level.getBlockEntity(pos) instanceof PeripheralBlockEntity pbe) {
                DisplayBlockEntity ctrl = pbe.resolveLinkedDisplay(false);
                if (ctrl != null) {
                    ctrl.releasePeripheral(pos);
                }
            }
        }
        super.onRemove(state, level, pos, newState, isMoving);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        // Combine Keyboard + Mouse into a single KEYBOARD_MOUSE block!
        boolean canCombine = (peripheralType == PeripheralType.KEYBOARD && stack.is(ModItems.MOUSE.get()))
                || (peripheralType == PeripheralType.MOUSE && stack.is(ModItems.KEYBOARD.get()));

        if (canCombine) {
            if (!level.isClientSide) {
                BlockPos existingLink = null;
                BlockEntity oldBe = level.getBlockEntity(pos);
                if (oldBe instanceof PeripheralBlockEntity oldPbe) {
                    existingLink = oldPbe.getLinkedDisplayPos();
                }
                BlockPos itemLink = stack.get(ModDataComponents.LINKED_DISPLAY.get());
                BlockPos finalLink = existingLink != null ? existingLink : itemLink;

                Direction facing = state.getValue(FACING);
                level.setBlock(pos, ModBlocks.KEYBOARD_MOUSE.get().defaultBlockState().setValue(FACING, facing), Block.UPDATE_ALL);

                if (level.getBlockEntity(pos) instanceof PeripheralBlockEntity newPbe) {
                    if (finalLink != null) {
                        newPbe.setLinkedDisplay(finalLink);
                    } else {
                        newPbe.autoLinkNearestDisplay();
                    }
                }

                if (!player.getAbilities().instabuild) {
                    stack.shrink(1);
                }
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.7f, 1.25f);
                player.displayClientMessage(
                        Component.translatable("message.powerdisplay.combined_peripherals").withStyle(ChatFormatting.GREEN),
                        true
                );
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }

        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos,
                                               Player player, BlockHitResult hit) {
        if (player.isShiftKeyDown()) {
            // Shift + Right-Click: auto-relink and show connection info
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof PeripheralBlockEntity pbe) {
                DisplayBlockEntity linked = pbe.resolveLinkedDisplay(true);
                if (linked != null) {
                    BlockPos cp = linked.getControllerPos();
                    player.displayClientMessage(
                            Component.translatable("message.powerdisplay.linked_status",
                                    cp.getX(), cp.getY(), cp.getZ()).withStyle(ChatFormatting.AQUA),
                            true
                    );
                } else {
                    player.displayClientMessage(
                            Component.translatable("message.powerdisplay.no_display_found").withStyle(ChatFormatting.RED),
                            true
                    );
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // Normal Right-Click -> Toggle Free-Camera Control Mode via Server Session Coordinator!
        if (level.isClientSide) {
            ClientHooks.requestPeripheralToggle(pos, peripheralType);
        } else if (level.getBlockEntity(pos) instanceof PeripheralBlockEntity pbe) {
            pbe.resolveLinkedDisplay(true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public Class<PeripheralBlockEntity> getBlockEntityClass() {
        return PeripheralBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends PeripheralBlockEntity> getBlockEntityType() {
        return ModBlockEntities.PERIPHERAL.get();
    }
}
