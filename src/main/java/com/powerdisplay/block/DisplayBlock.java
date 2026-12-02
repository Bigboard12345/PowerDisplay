package com.powerdisplay.block;

import com.powerdisplay.PowerDisplayConfig;
import com.powerdisplay.client.ClientHooks;
import com.powerdisplay.registry.ModBlockEntities;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.MethodsReturnNonnullByDefault;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.electricity.base.HorizontalElectricBlock;
import org.patryk3211.powergrid.electricity.deviceconnector.IAcceptConnector;
import org.patryk3211.powergrid.electricity.info.IHaveElectricProperties;
import org.patryk3211.powergrid.electricity.info.Resistance;
import org.patryk3211.powergrid.electricity.info.Voltage;

import javax.annotation.ParametersAreNonnullByDefault;
import java.util.List;

/**
 * Multiblock Web Display powered exclusively through a Power Grid Device Connector
 * (no electrodes protruding from the monitor itself).
 */
@MethodsReturnNonnullByDefault
@ParametersAreNonnullByDefault
public class DisplayBlock extends HorizontalElectricBlock
        implements IBE<DisplayBlockEntity>, IHaveElectricProperties, IAcceptConnector {

    public static final BooleanProperty POWERED = BooleanProperty.create("powered");

    public DisplayBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState()
                .setValue(HORIZONTAL_FACING, Direction.NORTH)
                .setValue(POWERED, false));
        // Deliberately NO setTerminalCollection(...):
        // Power is supplied cleanly via Power Grid's Device Connector attached to any non-screen face!
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(POWERED);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction front = ctx.getHorizontalDirection().getOpposite();
        return defaultBlockState().setValue(HORIZONTAL_FACING, front).setValue(POWERED, false);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter world, BlockPos pos, CollisionContext context) {
        return Shapes.block();
    }

    /**
     * Allow attaching Power Grid's Device Connector to the back, sides, top, or bottom
     * — anywhere except the front glass screen face.
     */
    @Override
    public boolean canConnect(LevelReader world, BlockPos pos, BlockState state, Direction side) {
        return side != state.getValue(HORIZONTAL_FACING);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide) {
            DisplayBlockEntity.recomputeMultiblock(level, pos, state.getValue(HORIZONTAL_FACING));
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean isMoving) {
        boolean sameBlock = state.is(newState.getBlock());
        Direction oldFacing = state.getValue(HORIZONTAL_FACING);
        if (!sameBlock) {
            if (level.isClientSide) {
                ClientHooks.onDisplayRemoved(pos);
            } else if (level.getBlockEntity(pos) instanceof DisplayBlockEntity dbe) {
                dbe.releaseAllControlSessions();
            }
        }
        super.onRemove(state, level, pos, newState, isMoving);
        if (!sameBlock && !level.isClientSide) {
            DisplayBlockEntity.recomputeNeighborsAfterRemoval(level, pos, oldFacing);
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        // When holding an item (not bare-handed), NEVER treat clicking as browser mouse control.
        if (!stack.isEmpty()) {
            return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }

        // Shift + Right-Click -> Open Resolution, URL & Volume Configuration GUI
        if (player.isShiftKeyDown()) {
            if (level.isClientSide) {
                ClientHooks.openDisplayConfig(pos);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }

        // No direct touchscreen interaction on the Display — mouse input is ONLY via the Mouse / Keyboard & Mouse peripheral!
        return InteractionResult.PASS;
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Direction oldFacing = state.getValue(HORIZONTAL_FACING);
        InteractionResult result = super.onWrenched(state, context);
        if (result.consumesAction() && !context.getLevel().isClientSide) {
            BlockPos pos = context.getClickedPos();
            DisplayBlockEntity.recomputeNeighborsAfterRemoval(context.getLevel(), pos, oldFacing);
            BlockState updated = context.getLevel().getBlockState(pos);
            if (updated.getBlock() instanceof DisplayBlock) {
                DisplayBlockEntity.recomputeMultiblock(context.getLevel(), pos, updated.getValue(HORIZONTAL_FACING));
            }
        }
        return result;
    }

    @Override
    public float resistance() {
        return PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.resistancePerTile.get().floatValue()
                : 600.0f;
    }

    @Override
    public Class<DisplayBlockEntity> getBlockEntityClass() {
        return DisplayBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends DisplayBlockEntity> getBlockEntityType() {
        return ModBlockEntities.DISPLAY.get();
    }

    @Override
    public void appendProperties(ItemStack stack, Player player, List<Component> tooltip) {
        float minV = PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.minVoltage.get().floatValue() : 100.0f;
        float ratedV = PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.ratedVoltage.get().floatValue() : 220.0f;
        float maxV = PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.maxVoltage.get().floatValue() : 250.0f;
        Voltage.min(minV, player, tooltip);
        Voltage.rated(ratedV, player, tooltip);
        Voltage.max(maxV, player, tooltip);
        Resistance.series(resistance(), player, tooltip);
    }

    public static Direction screenRight(Direction facing) {
        return facing.getCounterClockWise();
    }
}
