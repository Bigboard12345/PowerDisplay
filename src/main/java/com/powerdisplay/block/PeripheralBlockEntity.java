package com.powerdisplay.block;

import com.powerdisplay.compat.SableCompat;
import com.simibubi.create.foundation.blockEntity.SmartBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;

public class PeripheralBlockEntity extends SmartBlockEntity {
    public static final int AUTO_LINK_RADIUS = 16;

    @Nullable
    private BlockPos linkedDisplayPos;

    // Rotation & translation-invariant relative offset from peripheral to linked Display
    // so bindings survive Sable / Create: Aeronautics SubLevel assembly & disassembly!
    private boolean hasRelativeOffset = false;
    private int relForward = 0;
    private int relRight = 0;
    private int relUp = 0;

    public PeripheralBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void addBehaviours(List<BlockEntityBehaviour> behaviours) {
    }

    private Direction getSafeFacing() {
        BlockState state = getBlockState();
        return state.hasProperty(PeripheralBlock.FACING)
                ? state.getValue(PeripheralBlock.FACING)
                : Direction.NORTH;
    }

    @Nullable
    public BlockPos getLinkedDisplayPos() {
        return linkedDisplayPos;
    }

    public void setLinkedDisplay(@Nullable BlockPos pos) {
        if (level != null && pos != null && level.getBlockEntity(pos) instanceof DisplayBlockEntity dbe) {
            DisplayBlockEntity ctrl = dbe.getController();
            this.linkedDisplayPos = ctrl != null ? ctrl.getControllerPos() : pos;
        } else {
            this.linkedDisplayPos = pos;
        }
        updateRelativeOffsetFromLinkedPos();
        notifyUpdate();
    }

    private void updateRelativeOffsetFromLinkedPos() {
        if (linkedDisplayPos == null) {
            hasRelativeOffset = false;
            return;
        }
        Direction facing = getSafeFacing();
        Direction forward = facing.getOpposite();
        Direction right = facing.getCounterClockWise();
        BlockPos delta = linkedDisplayPos.subtract(worldPosition);
        relForward = delta.getX() * forward.getStepX() + delta.getZ() * forward.getStepZ();
        relRight = delta.getX() * right.getStepX() + delta.getZ() * right.getStepZ();
        relUp = delta.getY();
        hasRelativeOffset = true;
    }

    @Nullable
    private BlockPos computeFromRelativeOffset() {
        if (!hasRelativeOffset) return null;
        Direction facing = getSafeFacing();
        Direction forward = facing.getOpposite();
        Direction right = facing.getCounterClockWise();
        return worldPosition.relative(forward, relForward).relative(right, relRight).above(relUp);
    }

    @Nullable
    public DisplayBlockEntity resolveLinkedDisplay(boolean allowAutoLink) {
        if (level == null) return null;

        // 1. Try stored absolute position first (only if in same SubLevel / plot)
        if (linkedDisplayPos != null && SableCompat.sameSubLevel(level, worldPosition, linkedDisplayPos)) {
            if (level.isLoaded(linkedDisplayPos) && level.getBlockEntity(linkedDisplayPos) instanceof DisplayBlockEntity dbe) {
                DisplayBlockEntity ctrl = dbe.getController();
                if (ctrl != null) {
                    if (!ctrl.getControllerPos().equals(linkedDisplayPos)) {
                        linkedDisplayPos = ctrl.getControllerPos();
                        updateRelativeOffsetFromLinkedPos();
                        if (!level.isClientSide) notifyUpdate();
                    }
                    return ctrl;
                }
            }
        }

        // 2. If moved/rotated onto or off a Sable SubLevel, re-resolve via relative offset!
        BlockPos relativeCandidate = computeFromRelativeOffset();
        if (relativeCandidate != null
                && level.isLoaded(relativeCandidate)
                && level.getBlockEntity(relativeCandidate) instanceof DisplayBlockEntity dbe) {
            DisplayBlockEntity ctrl = dbe.getController();
            if (ctrl != null) {
                linkedDisplayPos = ctrl.getControllerPos();
                updateRelativeOffsetFromLinkedPos();
                if (!level.isClientSide) notifyUpdate();
                return ctrl;
            }
        }

        // 3. Stale link -> clear and optionally auto-link nearest display in the same SubLevel
        linkedDisplayPos = null;
        hasRelativeOffset = false;

        if (allowAutoLink) {
            return autoLinkNearestDisplay();
        }
        return null;
    }

    @Nullable
    public DisplayBlockEntity autoLinkNearestDisplay() {
        if (level == null) return null;

        Direction deskForward = getSafeFacing().getOpposite();

        DisplayBlockEntity best = null;
        double bestScore = Double.MAX_VALUE;

        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int r = AUTO_LINK_RADIUS;
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -4; dy <= 8; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    cursor.set(worldPosition.getX() + dx, worldPosition.getY() + dy, worldPosition.getZ() + dz);
                    if (!SableCompat.sameSubLevel(level, worldPosition, cursor)) continue;
                    if (level.getBlockEntity(cursor) instanceof DisplayBlockEntity dbe) {
                        DisplayBlockEntity ctrl = dbe.getController();
                        if (ctrl == null) continue;
                        double distSq = cursor.distSqr(worldPosition);
                        int forwardDot = dx * deskForward.getStepX() + dz * deskForward.getStepZ();
                        double score = distSq - (forwardDot > 0 ? 12.0 : 0.0);
                        if (score < bestScore) {
                            bestScore = score;
                            best = ctrl;
                        }
                    }
                }
            }
        }

        if (best != null) {
            this.linkedDisplayPos = best.getControllerPos();
            updateRelativeOffsetFromLinkedPos();
            if (!level.isClientSide) {
                notifyUpdate();
            }
        }
        return best;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (linkedDisplayPos != null) {
            tag.putLong("LinkedDisplay", linkedDisplayPos.asLong());
        }
        if (hasRelativeOffset) {
            tag.putBoolean("HasRelOffset", true);
            tag.putInt("RelF", relForward);
            tag.putInt("RelR", relRight);
            tag.putInt("RelU", relUp);
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        linkedDisplayPos = tag.contains("LinkedDisplay") ? BlockPos.of(tag.getLong("LinkedDisplay")) : null;
        hasRelativeOffset = tag.getBoolean("HasRelOffset");
        if (hasRelativeOffset) {
            relForward = tag.getInt("RelF");
            relRight = tag.getInt("RelR");
            relUp = tag.getInt("RelU");
        }
    }
}
