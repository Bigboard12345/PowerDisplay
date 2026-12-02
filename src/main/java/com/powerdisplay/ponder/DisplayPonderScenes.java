package com.powerdisplay.ponder;

import com.powerdisplay.block.DisplayBlock;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.block.PeripheralBlock;
import com.powerdisplay.registry.ModBlocks;
import com.powerdisplay.registry.ModItems;
import net.createmod.catnip.math.Pointing;
import net.createmod.ponder.api.PonderPalette;
import net.createmod.ponder.api.scene.SceneBuilder;
import net.createmod.ponder.api.scene.SceneBuildingUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.patryk3211.powergrid.ponder.base.PowerGridSceneBuilder;

public final class DisplayPonderScenes {

    /**
     * Scene 1: Multiblock expansion + Power Grid realistic mains voltage supply (100V-250V, rated 220V).
     */
    public static void powerAndMultiblock(SceneBuilder builder, SceneBuildingUtil util) {
        var scene = new PowerGridSceneBuilder(builder);
        scene.title("display_power_and_multiblock", "Powering & Expanding Web Displays");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        // Place first display block
        BlockPos origin = util.grid().at(1, 1, 2);
        scene.world().showSection(util.select().position(origin), Direction.DOWN);
        scene.idle(12);

        scene.overlay().showText(60)
                .text("Displays can be expanded by placing multiple Display blocks side by side.")
                .pointAt(util.vector().blockSurface(origin, Direction.SOUTH))
                .placeNearTarget();
        scene.idle(25);

        // Expand into a 3x2 multiblock screen!
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 2; y++) {
                if (x == 1 && y == 1) continue;
                scene.world().showSection(util.select().position(x, y, 2), Direction.DOWN);
                scene.idle(5);
            }
        }
        scene.world().modifyBlockEntity(origin, DisplayBlockEntity.class, be -> {
            // Configure multiblock dimensions on controller for Ponder preview
            var tag = be.saveWithoutMetadata(be.getLevel().registryAccess());
            tag.putBoolean("IsController", true);
            tag.putLong("ControllerPos", origin.asLong());
            tag.putInt("ScreenW", 3);
            tag.putInt("ScreenH", 2);
            be.loadWithComponents(tag, be.getLevel().registryAccess());
        });
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 2; y++) {
                if (x == 1 && y == 1) continue;
                BlockPos tilePos = util.grid().at(x, y, 2);
                scene.world().modifyBlockEntity(tilePos, DisplayBlockEntity.class, be -> {
                    var tag = be.saveWithoutMetadata(be.getLevel().registryAccess());
                    tag.putBoolean("IsController", false);
                    tag.putLong("ControllerPos", origin.asLong());
                    tag.putInt("ScreenW", 3);
                    tag.putInt("ScreenH", 2);
                    be.loadWithComponents(tag, be.getLevel().registryAccess());
                });
            }
        }
        scene.idle(35);
        scene.addKeyframe();

        // Rotate behind the screen to show attaching a Power Grid Device Connector
        scene.rotateCameraY(180);
        scene.idle(20);

        BlockPos connectorPos = util.grid().at(2, 1, 1);
        scene.world().showSection(util.select().position(connectorPos), Direction.SOUTH);
        scene.idle(15);

        scene.overlay().showText(75)
                .text("Attach a Power Grid Device Connector to the back, top, bottom, or side of any Display tile.")
                .pointAt(util.vector().centerOf(connectorPos))
                .placeNearTarget();
        scene.idle(80);

        scene.overlay().showText(75)
                .text("Supply realistic mains voltage (100V - 250V, rated 220V) through the Device Connector.")
                .colored(PonderPalette.GREEN)
                .pointAt(util.vector().centerOf(connectorPos))
                .placeNearTarget();
        scene.idle(30);

        // Power on the display!
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 2; y++) {
                BlockPos p = util.grid().at(x, y, 2);
                scene.world().modifyBlock(p, s -> s.setValue(DisplayBlock.POWERED, true), false);
            }
        }
        scene.world().modifyBlockEntity(origin, DisplayBlockEntity.class,
                be -> be.setPonderDemoPower(DisplayBlockEntity.PowerStatus.POWERED, 220f, 484f));
        scene.idle(40);

        // Rotate back to the front to show the powered multiblock browser screen!
        scene.rotateCameraY(-180);
        scene.idle(25);

        scene.overlay().showText(75)
                .text("Larger displays draw proportionally more power. Exceeding 250V causes overheating!")
                .colored(PonderPalette.RED)
                .pointAt(util.vector().centerOf(util.grid().at(2, 2, 2)))
                .placeNearTarget();
        scene.idle(80);
        scene.markAsFinished();
    }

    /**
     * Scene 2: Shift+Right-Click resolution adjustment & bare-hand vs holding-item mouse interaction rules.
     */
    public static void resolutionAndHand(SceneBuilder builder, SceneBuildingUtil util) {
        var scene = new PowerGridSceneBuilder(builder);
        scene.title("display_resolution_and_hand", "Resolution & Bare-Hand Interaction");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        BlockPos origin = util.grid().at(1, 1, 2);
        scene.world().showSection(util.select().fromTo(1, 1, 2, 3, 2, 2), Direction.DOWN);
        scene.world().modifyBlockEntity(origin, DisplayBlockEntity.class, be -> {
            var tag = be.saveWithoutMetadata(be.getLevel().registryAccess());
            tag.putBoolean("IsController", true);
            tag.putLong("ControllerPos", origin.asLong());
            tag.putInt("ScreenW", 3);
            tag.putInt("ScreenH", 2);
            be.loadWithComponents(tag, be.getLevel().registryAccess());
            be.setPonderDemoPower(DisplayBlockEntity.PowerStatus.POWERED, 220f, 484f);
        });
        for (int x = 1; x <= 3; x++) {
            for (int y = 1; y <= 2; y++) {
                BlockPos p = util.grid().at(x, y, 2);
                scene.world().modifyBlock(p, s -> s.setValue(DisplayBlock.POWERED, true), false);
                if (x == 1 && y == 1) continue;
                scene.world().modifyBlockEntity(p, DisplayBlockEntity.class, be -> {
                    var tag = be.saveWithoutMetadata(be.getLevel().registryAccess());
                    tag.putBoolean("IsController", false);
                    tag.putLong("ControllerPos", origin.asLong());
                    tag.putInt("ScreenW", 3);
                    tag.putInt("ScreenH", 2);
                    be.loadWithComponents(tag, be.getLevel().registryAccess());
                });
            }
        }
        scene.idle(20);

        Vec3 screenCenter = util.vector().blockSurface(util.grid().at(2, 2, 2), Direction.SOUTH);

        // Shift + Right-Click for Resolution, URL & Volume
        scene.overlay().showControls(screenCenter, Pointing.RIGHT, 55)
                .rightClick()
                .whileSneaking();
        scene.overlay().showText(75)
                .text("Shift + Right-Click a Display to adjust its pixel resolution, URL, volume, and mouse sensitivity.")
                .pointAt(screenCenter)
                .placeNearTarget();
        scene.idle(80);
        scene.addKeyframe();

        // No touchscreen: use Mouse peripheral with empty hand
        scene.overlay().showText(75)
                .text("The screen is NOT a touchscreen — use a linked Mouse or Keyboard & Mouse (with an empty hand) to click.")
                .colored(PonderPalette.GREEN)
                .pointAt(screenCenter)
                .placeNearTarget();
        scene.idle(85);
        scene.addKeyframe();

        // 1-chunk auto-sleep & 3D spatial audio
        scene.overlay().showText(80)
                .text("Audio fades smoothly with distance, and displays automatically sleep when no player is within 1 chunk (16 blocks).")
                .colored(PonderPalette.BLUE)
                .pointAt(screenCenter)
                .placeNearTarget();
        scene.idle(85);
        scene.markAsFinished();
    }

    /**
     * Scene 3: Keyboard, Mouse, combining into a single block, and Free-Camera Control Mode!
     */
    public static void peripheralsAndControl(SceneBuilder builder, SceneBuildingUtil util) {
        var scene = new PowerGridSceneBuilder(builder);
        scene.title("display_peripherals", "Keyboard, Mouse & Free-Camera Control");
        scene.configureBasePlate(0, 0, 5);
        scene.showBasePlate();
        scene.idle(10);

        // Show powered 3x2 display + desk
        BlockPos origin = util.grid().at(1, 2, 1);
        scene.world().showSection(util.select().fromTo(1, 2, 1, 3, 3, 1), Direction.DOWN);
        scene.world().showSection(util.select().fromTo(1, 1, 3, 3, 1, 3), Direction.UP);
        scene.world().modifyBlockEntity(origin, DisplayBlockEntity.class, be -> {
            var tag = be.saveWithoutMetadata(be.getLevel().registryAccess());
            tag.putBoolean("IsController", true);
            tag.putLong("ControllerPos", origin.asLong());
            tag.putInt("ScreenW", 3);
            tag.putInt("ScreenH", 2);
            be.loadWithComponents(tag, be.getLevel().registryAccess());
            be.setPonderDemoPower(DisplayBlockEntity.PowerStatus.POWERED, 220f, 484f);
        });
        for (int x = 1; x <= 3; x++) {
            for (int y = 2; y <= 3; y++) {
                BlockPos p = util.grid().at(x, y, 1);
                scene.world().modifyBlock(p, s -> s.setValue(DisplayBlock.POWERED, true), false);
                if (x == 1 && y == 2) continue;
                scene.world().modifyBlockEntity(p, DisplayBlockEntity.class, be -> {
                    var tag = be.saveWithoutMetadata(be.getLevel().registryAccess());
                    tag.putBoolean("IsController", false);
                    tag.putLong("ControllerPos", origin.asLong());
                    tag.putInt("ScreenW", 3);
                    tag.putInt("ScreenH", 2);
                    be.loadWithComponents(tag, be.getLevel().registryAccess());
                });
            }
        }
        scene.idle(20);

        // Place Keyboard on the desk
        BlockPos deskTop = util.grid().at(2, 2, 3);
        scene.world().showSection(util.select().position(deskTop), Direction.DOWN);
        scene.idle(15);

        scene.overlay().showText(65)
                .text("Place a Keyboard or Mouse in front of a Display. They auto-link, or Shift+Right-Click a Display to bind.")
                .pointAt(util.vector().topOf(deskTop))
                .placeNearTarget();
        scene.idle(75);
        scene.addKeyframe();

        // Combine Keyboard + Mouse on the same single block!
        scene.overlay().showControls(util.vector().topOf(deskTop), Pointing.DOWN, 45)
                .rightClick()
                .withItem(new ItemStack(ModItems.MOUSE.get()));
        scene.idle(20);

        scene.world().setBlock(deskTop,
                ModBlocks.KEYBOARD_MOUSE.get().defaultBlockState().setValue(PeripheralBlock.FACING, Direction.SOUTH),
                true);
        scene.overlay().showText(75)
                .text("Right-click a placed Keyboard while holding a Mouse to combine both into a single block!")
                .colored(PonderPalette.GREEN)
                .pointAt(util.vector().topOf(deskTop))
                .placeNearTarget();
        scene.idle(85);
        scene.addKeyframe();

        // Free-camera control & toggle release
        scene.overlay().showControls(util.vector().topOf(deskTop), Pointing.DOWN, 45)
                .rightClick();
        scene.overlay().showText(85)
                .text("Right-click the Keyboard & Mouse to start controlling. Your camera stays FREE so moving your view aims the mouse!")
                .colored(PonderPalette.BLUE)
                .pointAt(util.vector().centerOf(util.grid().at(2, 3, 1)))
                .placeNearTarget();
        scene.idle(90);

        scene.overlay().showControls(util.vector().topOf(deskTop), Pointing.DOWN, 45)
                .rightClick();
        scene.overlay().showText(75)
                .text("Look back down and click the Keyboard & Mouse block again (or press ESC) to release control.")
                .pointAt(util.vector().topOf(deskTop))
                .placeNearTarget();
        scene.idle(80);

        scene.markAsFinished();
    }

    private DisplayPonderScenes() {}
}
