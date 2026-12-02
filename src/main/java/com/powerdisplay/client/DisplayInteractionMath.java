package com.powerdisplay.client;

import com.powerdisplay.block.DisplayBlock;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.compat.SableCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

public final class DisplayInteractionMath {
    public static final double BEZEL = 1.0 / 16.0;

    public record ScreenHit(
            BlockPos controllerPos,
            double u,
            double v,
            int pixelX,
            int pixelY,
            double distance
    ) {}

    /**
     * Local-space bottom-left corner of the front face of a multiblock display
     * whose controller is at {@code origin} facing {@code facing}.
     */
    public static Vec3 frontBottomLeft(BlockPos origin, Direction facing) {
        double x = origin.getX();
        double y = origin.getY();
        double z = origin.getZ();
        return switch (facing) {
            case SOUTH -> new Vec3(x, y, z + 1.0);
            case NORTH -> new Vec3(x + 1.0, y, z);
            case EAST -> new Vec3(x + 1.0, y, z + 1.0);
            case WEST -> new Vec3(x, y, z);
            default -> new Vec3(x, y, z);
        };
    }

    /**
     * Intersects a world-space ray (worldEyePos + t * worldLookVec) with the active screen plane
     * of the given Display controller, automatically accounting for Sable / Create: Aeronautics
     * SubLevel translation and 3D rotation!
     */
    @Nullable
    public static ScreenHit raycastScreen(DisplayBlockEntity controller, Vec3 worldEyePos, Vec3 worldLookVec,
                                          double maxDistance, boolean clampToScreen) {
        if (!controller.isController()) {
            controller = controller.getController();
            if (controller == null) return null;
        }

        // Transform world ray into SubLevel plot space if this Display is mounted on a moving ship/contraption
        SableCompat.LocalRay ray = SableCompat.toBlockLocalRay(
                controller.getLevel(), controller.getBlockPos(), worldEyePos, worldLookVec
        );
        Vec3 eyePos = ray.origin();
        Vec3 lookVec = ray.direction();

        Direction facing = controller.getFacing();
        Direction rightDir = DisplayBlock.screenRight(facing);

        Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
        double denom = lookVec.dot(normal);
        // Must be looking toward the front face of the screen
        if (denom >= -1e-5) {
            return null;
        }

        Vec3 bottomLeft = frontBottomLeft(controller.getBlockPos(), facing);
        double t = bottomLeft.subtract(eyePos).dot(normal) / denom;
        if (t <= 0.0 || t > maxDistance) {
            return null;
        }

        Vec3 hit = eyePos.add(lookVec.scale(t));
        Vec3 delta = hit.subtract(bottomLeft);
        Vec3 rightVec = Vec3.atLowerCornerOf(rightDir.getNormal());

        double localX = delta.dot(rightVec);
        double localY = delta.y;

        double activeW = controller.getScreenWidth() - 2.0 * BEZEL;
        double activeH = controller.getScreenHeight() - 2.0 * BEZEL;
        if (activeW <= 0.0 || activeH <= 0.0) return null;

        double rawU = (localX - BEZEL) / activeW;
        double rawV = 1.0 - (localY - BEZEL) / activeH;

        if (!clampToScreen) {
            if (rawU < 0.0 || rawU > 1.0 || rawV < 0.0 || rawV > 1.0) {
                return null;
            }
        } else {
            if (rawU < -0.35 || rawU > 1.35 || rawV < -0.35 || rawV > 1.35) {
                return null;
            }
        }

        double u = Mth.clamp(rawU, 0.0, 1.0);
        double v = Mth.clamp(rawV, 0.0, 1.0);

        int resW = Math.max(1, controller.getResWidth());
        int resH = Math.max(1, controller.getResHeight());
        int px = Mth.clamp((int) Math.round(u * (resW - 1)), 0, resW - 1);
        int py = Mth.clamp((int) Math.round(v * (resH - 1)), 0, resH - 1);

        return new ScreenHit(controller.getBlockPos(), u, v, px, py, t);
    }

    private DisplayInteractionMath() {}
}
