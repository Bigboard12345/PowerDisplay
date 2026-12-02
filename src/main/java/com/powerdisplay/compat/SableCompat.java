package com.powerdisplay.compat;

import dev.ryanhcode.sable.companion.ClientSubLevelAccess;
import dev.ryanhcode.sable.companion.SableCompanion;
import dev.ryanhcode.sable.companion.SubLevelAccess;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Safe compatibility bridge for Sable / Create: Aeronautics physics SubLevels.
 * Uses sable-companion when available and gracefully falls back to vanilla coordinates otherwise.
 */
public final class SableCompat {

    public record LocalRay(Vec3 origin, Vec3 direction) {}

    /**
     * Computes squared 3D distance between a block position (which may live inside a Sable SubLevel plot)
     * and an entity's world position.
     */
    public static double distanceSquared(@Nullable Level level, BlockPos blockPos, Entity entity) {
        Vec3 blockCenter = Vec3.atCenterOf(blockPos);
        Vec3 entityPos = entity.position();
        if (level == null) {
            return blockCenter.distanceToSqr(entityPos);
        }
        try {
            return SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, blockCenter, entityPos);
        } catch (Throwable ignored) {
            return blockCenter.distanceToSqr(entityPos);
        }
    }

    /**
     * Gets an entity's world-space interpolated eye position (accounting for Sable tracking sublevels).
     */
    public static Vec3 getEyePosition(Entity entity, float partialTick) {
        try {
            return SableCompanion.INSTANCE.getEyePositionInterpolated(entity, partialTick);
        } catch (Throwable ignored) {
            return entity.getEyePosition(partialTick);
        }
    }

    /**
     * Transforms a world-space ray (eyePos, lookVec) into the local coordinate frame of {@code blockPos}.
     * If {@code blockPos} is on a moving/rotated Sable SubLevel (e.g., Create: Aeronautics airship),
     * inverse-transforms both origin and direction through the SubLevel's Pose3dc so screen plane math
     * hits the exact pixel on the tilted display!
     */
    public static LocalRay toBlockLocalRay(@Nullable Level level, BlockPos blockPos, Vec3 worldOrigin, Vec3 worldDir) {
        if (level == null) {
            return new LocalRay(worldOrigin, worldDir);
        }
        try {
            SubLevelAccess subLevel = SableCompanion.INSTANCE.getContaining(level, blockPos);
            if (subLevel != null) {
                Pose3dc pose = (level.isClientSide && subLevel instanceof ClientSubLevelAccess clientSub)
                        ? clientSub.renderPose()
                        : subLevel.logicalPose();
                Vec3 localOrigin = pose.transformPositionInverse(worldOrigin);
                Vec3 localDir = pose.transformNormalInverse(worldDir).normalize();
                return new LocalRay(localOrigin, localDir);
            }
        } catch (Throwable ignored) {
        }
        return new LocalRay(worldOrigin, worldDir);
    }

    /**
     * Checks whether two block positions belong to the same SubLevel (or both in the main world).
     */
    public static boolean sameSubLevel(@Nullable Level level, BlockPos a, BlockPos b) {
        if (level == null) return true;
        try {
            return SableCompanion.INSTANCE.getContaining(level, a) == SableCompanion.INSTANCE.getContaining(level, b);
        } catch (Throwable ignored) {
            return true;
        }
    }

    private SableCompat() {}
}
