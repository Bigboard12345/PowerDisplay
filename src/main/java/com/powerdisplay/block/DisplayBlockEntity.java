package com.powerdisplay.block;

import com.powerdisplay.PowerDisplayConfig;
import com.powerdisplay.compat.SableCompat;
import com.powerdisplay.network.PeripheralControlPayload;
import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;
import org.patryk3211.powergrid.electricity.base.ElectricBlockEntity;
import org.patryk3211.powergrid.electricity.base.ThermalBehaviour;
import org.patryk3211.powergrid.electricity.sim.ElectricWire;

import java.util.*;

public class DisplayBlockEntity extends ElectricBlockEntity implements IHaveGoggleInformation {

    public enum PowerStatus {
        OFF,
        UNDERVOLTAGE,
        POWERED,
        OVERVOLTAGE,
        STANDBY
    }

    public static final int DEFAULT_RES_WIDTH = 1280;
    public static final int DEFAULT_RES_HEIGHT = 720;
    public static final int MIN_RES_WIDTH = 240;
    public static final int MIN_RES_HEIGHT = 160;
    public static final int MAX_RES_WIDTH = 3840;
    public static final int MAX_RES_HEIGHT = 2160;

    // Internal electrical load proxied via Power Grid's Device Connector (IAcceptConnector)
    private ElectricWire wire;

    // Multiblock state (stores translation & rotation-invariant local offset from controller for Sable/Aeronautics!)
    private BlockPos controllerPos;
    private boolean isController = true;
    private int offsetU = 0;
    private int offsetV = 0;
    private int screenWidth = 1;
    private int screenHeight = 1;

    // Browser settings (authoritative on controller)
    private String url = "https://www.google.com";
    private int resWidth = DEFAULT_RES_WIDTH;
    private int resHeight = DEFAULT_RES_HEIGHT;
    private float volume = 1.0f;
    private int navRevision = 0;
    private String pendingNavAction = "";
    @Nullable
    private UUID lastUrlAuthor = null;

    // Electrical telemetry (synced from server to client)
    private float measuredVoltage = 0f;
    private float measuredCurrent = 0f;
    private float measuredPower = 0f;
    private PowerStatus powerStatus = PowerStatus.OFF;
    private boolean playerNearby = false;

    // Multi-peripheral / Multi-player control sessions (authoritative on controller, synced for Goggles)
    @Nullable
    private UUID keyboardUserId = null;
    private String keyboardUserName = "";
    @Nullable
    private BlockPos keyboardPeripheralPos = null;

    @Nullable
    private UUID mouseUserId = null;
    private String mouseUserName = "";
    @Nullable
    private BlockPos mousePeripheralPos = null;

    // Sync & validation tickers
    private int syncTicker = 0;
    private int sessionCheckTicker = 0;

    public DisplayBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
        this.controllerPos = pos;
        if (PowerDisplayConfig.SERVER_SPEC.isLoaded()) {
            this.url = PowerDisplayConfig.SERVER.defaultUrl.get();
        }
    }

    @Override
    public @Nullable ThermalBehaviour specifyThermalBehaviour() {
        float maxV = getMaxVoltage();
        float r = getBaseResistance();
        return ThermalBehaviour.forVoltageAtResistance(this, maxV, r, 2.5f);
    }

    @Override
    public void buildCircuit(CircuitBuilder builder) {
        builder.setTerminalCount(2);
        wire = builder.connect(getBaseResistance(), builder.terminalNode(0), builder.terminalNode(1));
    }

    @Override
    public float resistance() {
        return getBaseResistance();
    }

    private float getMinVoltage() {
        return PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.minVoltage.get().floatValue() : 100.0f;
    }

    private float getMaxVoltage() {
        return PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.maxVoltage.get().floatValue() : 250.0f;
    }

    private float getBaseResistance() {
        return PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.resistancePerTile.get().floatValue() : 600.0f;
    }

    @Override
    public boolean isNoisy() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (level != null && !level.isClientSide && isController && !isVirtual()) {
            sessionCheckTicker++;
            if (sessionCheckTicker >= 10) {
                sessionCheckTicker = 0;
                updatePlayerProximity();
                validateActiveSessions();
            }
        }
    }

    private void updatePlayerProximity() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        double radius = PowerDisplayConfig.SERVER_SPEC.isLoaded()
                ? PowerDisplayConfig.SERVER.autoSleepRadius.get()
                : 16.0;
        double radiusSq = radius * radius;
        BlockPos centerPos = getScreenCenterBlockPos();
        boolean found = false;
        for (ServerPlayer player : serverLevel.players()) {
            if (!player.isSpectator() && SableCompat.distanceSquared(serverLevel, centerPos, player) <= radiusSq) {
                found = true;
                break;
            }
        }
        this.playerNearby = found;
    }

    public BlockPos getScreenCenterBlockPos() {
        Direction right = DisplayBlock.screenRight(getFacing());
        return worldPosition.relative(right, Math.max(0, (screenWidth - 1) / 2))
                .above(Math.max(0, (screenHeight - 1) / 2));
    }

    @Override
    public void electricalTick() {
        if (wire == null || level == null || isVirtual()) return;

        DisplayBlockEntity controller = getController();
        int tileCount = (controller != null) ? Math.max(1, controller.screenWidth * controller.screenHeight) : 1;

        double localV = Math.abs(wire.potentialDifference());

        // Adjust resistance dynamically so a Device Connector attached to any tile draws power proportional to screen area
        if (controller != null && localV > 1.0) {
            int activeFeeders = Math.max(1, controller.countActiveFeederTiles());
            double effectiveR = Math.max(10.0, (getBaseResistance() * activeFeeders) / tileCount);
            if (Math.abs(wire.getResistance() - effectiveR) > 0.5) {
                wire.setResistance(effectiveR);
            }
        } else if (Math.abs(wire.getResistance() - getBaseResistance()) > 0.5) {
            wire.setResistance(getBaseResistance());
        }

        // Apply thermal load when voltage exceeds maximum safe threshold (>250V)
        if (localV > getMaxVoltage()) {
            applyPower(wire);
        }

        if (isController) {
            updateControllerPowerState();
        }
    }

    private int countActiveFeederTiles() {
        if (level == null || !isController) return 1;
        Direction facing = getFacing();
        Direction right = DisplayBlock.screenRight(facing);
        int count = 0;
        for (int u = 0; u < screenWidth; u++) {
            for (int v = 0; v < screenHeight; v++) {
                BlockPos p = worldPosition.relative(right, u).above(v);
                if (level.getBlockEntity(p) instanceof DisplayBlockEntity tile && tile.wire != null) {
                    if (Math.abs(tile.wire.potentialDifference()) > 1.0) {
                        count++;
                    }
                }
            }
        }
        return count;
    }

    private void updateControllerPowerState() {
        if (level == null || !getBlockState().hasProperty(DisplayBlock.HORIZONTAL_FACING)) return;
        Direction facing = getFacing();
        Direction right = DisplayBlock.screenRight(facing);

        double maxV = 0.0;
        double sumI = 0.0;
        double sumP = 0.0;

        for (int u = 0; u < screenWidth; u++) {
            for (int v = 0; v < screenHeight; v++) {
                BlockPos p = worldPosition.relative(right, u).above(v);
                if (level.getBlockEntity(p) instanceof DisplayBlockEntity tile && tile.wire != null) {
                    double tv = Math.abs(tile.wire.potentialDifference());
                    if (tv > maxV) maxV = tv;
                    sumI += Math.abs(tile.wire.current());
                    sumP += Math.abs(tile.wire.power());
                }
            }
        }

        float minV = getMinVoltage();
        float maxSafeV = getMaxVoltage();

        PowerStatus newStatus;
        if (maxV < 5.0) {
            newStatus = PowerStatus.OFF;
        } else if (maxV < minV) {
            newStatus = PowerStatus.UNDERVOLTAGE;
        } else if (maxV > maxSafeV) {
            newStatus = PowerStatus.OVERVOLTAGE;
        } else if (!playerNearby) {
            // Auto-sleep when no player is within 1 chunk (16 blocks) — anti-spam & server-friendly!
            newStatus = PowerStatus.STANDBY;
        } else {
            newStatus = PowerStatus.POWERED;
        }

        boolean statusChanged = newStatus != this.powerStatus;
        boolean significantChange = Math.abs((float) maxV - this.measuredVoltage) > 1.5f
                || Math.abs((float) sumP - this.measuredPower) > 2.0f;

        this.measuredVoltage = (float) maxV;
        this.measuredCurrent = (float) sumI;
        this.measuredPower = (float) sumP;
        this.powerStatus = newStatus;

        boolean isPoweredBlockState = (newStatus == PowerStatus.POWERED);
        if (statusChanged) {
            if (!isPoweredBlockState) {
                releaseAllControlSessions();
            }
            for (int u = 0; u < screenWidth; u++) {
                for (int v = 0; v < screenHeight; v++) {
                    BlockPos p = worldPosition.relative(right, u).above(v);
                    BlockState bs = level.getBlockState(p);
                    if (bs.getBlock() instanceof DisplayBlock && bs.getValue(DisplayBlock.POWERED) != isPoweredBlockState) {
                        level.setBlock(p, bs.setValue(DisplayBlock.POWERED, isPoweredBlockState), Block.UPDATE_CLIENTS);
                    }
                }
            }
            notifyUpdate();
        } else {
            syncTicker++;
            if (significantChange && syncTicker >= 10) {
                syncTicker = 0;
                notifyUpdate();
            }
        }
    }

    // ---- Multi-Peripheral & Multi-Player Control Sessions ----

    public boolean canUseKeyboard(UUID playerId) {
        return keyboardUserId == null || keyboardUserId.equals(playerId);
    }

    public boolean canUseMouse(UUID playerId) {
        return mouseUserId == null || mouseUserId.equals(playerId);
    }

    public void togglePeripheralSession(ServerPlayer player, BlockPos peripheralPos, PeripheralType type) {
        if (!(level instanceof ServerLevel serverLevel)) return;

        UUID pid = player.getUUID();
        String pname = player.getGameProfile().getName();

        boolean alreadyHasKbOnThis = type.hasKeyboard() && pid.equals(keyboardUserId) && peripheralPos.equals(keyboardPeripheralPos);
        boolean alreadyHasMouseOnThis = type.hasMouse() && pid.equals(mouseUserId) && peripheralPos.equals(mousePeripheralPos);

        // If the player clicked the SAME peripheral they are already controlling -> toggle OFF those channel(s)!
        if ((type.hasKeyboard() && alreadyHasKbOnThis) || (type.hasMouse() && alreadyHasMouseOnThis)) {
            if (alreadyHasKbOnThis) {
                keyboardUserId = null;
                keyboardUserName = "";
                keyboardPeripheralPos = null;
            }
            if (alreadyHasMouseOnThis) {
                mouseUserId = null;
                mouseUserName = "";
                mousePeripheralPos = null;
            }
            sendSessionStateToPlayer(player, peripheralPos, "released");
            notifyUpdate();
            return;
        }

        // Otherwise, claim the requested channel(s) — cleanly handing off if another player held them!
        Set<UUID> displacedPlayers = new HashSet<>();

        if (type.hasKeyboard()) {
            if (keyboardUserId != null && !keyboardUserId.equals(pid)) {
                displacedPlayers.add(keyboardUserId);
            }
            keyboardUserId = pid;
            keyboardUserName = pname;
            keyboardPeripheralPos = peripheralPos.immutable();
        }

        if (type.hasMouse()) {
            if (mouseUserId != null && !mouseUserId.equals(pid)) {
                displacedPlayers.add(mouseUserId);
            }
            mouseUserId = pid;
            mouseUserName = pname;
            mousePeripheralPos = peripheralPos.immutable();
        }

        // Notify any displaced previous user(s) of their updated (or fully revoked) session
        for (UUID displacedId : displacedPlayers) {
            ServerPlayer displaced = serverLevel.getServer().getPlayerList().getPlayer(displacedId);
            if (displaced != null) {
                sendSessionStateToPlayer(displaced, peripheralPos, "handoff:" + pname);
            }
        }

        sendSessionStateToPlayer(player, peripheralPos, "granted");
        notifyUpdate();
    }

    public void releasePlayerControl(UUID playerId) {
        boolean changed = false;
        if (playerId.equals(keyboardUserId)) {
            keyboardUserId = null;
            keyboardUserName = "";
            keyboardPeripheralPos = null;
            changed = true;
        }
        if (playerId.equals(mouseUserId)) {
            mouseUserId = null;
            mouseUserName = "";
            mousePeripheralPos = null;
            changed = true;
        }
        if (changed) {
            notifyUpdate();
        }
    }

    public void releasePeripheral(BlockPos brokenPeripheralPos) {
        if (!(level instanceof ServerLevel serverLevel)) return;
        Set<UUID> affected = new HashSet<>();
        if (brokenPeripheralPos.equals(keyboardPeripheralPos)) {
            if (keyboardUserId != null) affected.add(keyboardUserId);
            keyboardUserId = null;
            keyboardUserName = "";
            keyboardPeripheralPos = null;
        }
        if (brokenPeripheralPos.equals(mousePeripheralPos)) {
            if (mouseUserId != null) affected.add(mouseUserId);
            mouseUserId = null;
            mouseUserName = "";
            mousePeripheralPos = null;
        }
        if (!affected.isEmpty()) {
            for (UUID uid : affected) {
                ServerPlayer sp = serverLevel.getServer().getPlayerList().getPlayer(uid);
                if (sp != null) {
                    sendSessionStateToPlayer(sp, brokenPeripheralPos, "peripheral_broken");
                }
            }
            notifyUpdate();
        }
    }

    public void releaseAllControlSessions() {
        if (level instanceof ServerLevel serverLevel) {
            Set<UUID> affected = new HashSet<>();
            if (keyboardUserId != null) affected.add(keyboardUserId);
            if (mouseUserId != null) affected.add(mouseUserId);
            keyboardUserId = null;
            keyboardUserName = "";
            keyboardPeripheralPos = null;
            mouseUserId = null;
            mouseUserName = "";
            mousePeripheralPos = null;
            for (UUID uid : affected) {
                ServerPlayer sp = serverLevel.getServer().getPlayerList().getPlayer(uid);
                if (sp != null) {
                    PacketDistributor.sendToPlayer(sp, new PeripheralControlPayload(
                            PeripheralControlPayload.SESSION_REVOKED, BlockPos.ZERO, getControllerPos(),
                            false, false, "display_off"));
                }
            }
            if (!affected.isEmpty()) notifyUpdate();
        }
    }

    private void validateActiveSessions() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        boolean changed = false;

        if (keyboardUserId != null) {
            ServerPlayer sp = serverLevel.getServer().getPlayerList().getPlayer(keyboardUserId);
            boolean valid = sp != null
                    && sp.level() == serverLevel
                    && keyboardPeripheralPos != null
                    && serverLevel.getBlockState(keyboardPeripheralPos).getBlock() instanceof PeripheralBlock
                    && SableCompat.distanceSquared(serverLevel, keyboardPeripheralPos, sp) <= 18.0 * 18.0;
            if (!valid) {
                BlockPos oldPos = keyboardPeripheralPos != null ? keyboardPeripheralPos : BlockPos.ZERO;
                keyboardUserId = null;
                keyboardUserName = "";
                keyboardPeripheralPos = null;
                changed = true;
                if (sp != null) sendSessionStateToPlayer(sp, oldPos, "out_of_range");
            }
        }

        if (mouseUserId != null) {
            ServerPlayer sp = serverLevel.getServer().getPlayerList().getPlayer(mouseUserId);
            boolean valid = sp != null
                    && sp.level() == serverLevel
                    && mousePeripheralPos != null
                    && serverLevel.getBlockState(mousePeripheralPos).getBlock() instanceof PeripheralBlock
                    && SableCompat.distanceSquared(serverLevel, mousePeripheralPos, sp) <= 18.0 * 18.0;
            if (!valid) {
                BlockPos oldPos = mousePeripheralPos != null ? mousePeripheralPos : BlockPos.ZERO;
                mouseUserId = null;
                mouseUserName = "";
                mousePeripheralPos = null;
                changed = true;
                if (sp != null) sendSessionStateToPlayer(sp, oldPos, "out_of_range");
            }
        }

        if (changed) notifyUpdate();
    }

    private void sendSessionStateToPlayer(ServerPlayer player, BlockPos triggerPos, String reason) {
        UUID pid = player.getUUID();
        boolean hasKb = pid.equals(keyboardUserId);
        boolean hasMouse = pid.equals(mouseUserId);
        BlockPos primaryPos = hasKb && keyboardPeripheralPos != null ? keyboardPeripheralPos
                : (hasMouse && mousePeripheralPos != null ? mousePeripheralPos : triggerPos);

        if (hasKb || hasMouse) {
            PacketDistributor.sendToPlayer(player, new PeripheralControlPayload(
                    PeripheralControlPayload.SESSION_UPDATE,
                    primaryPos,
                    getControllerPos(),
                    hasKb,
                    hasMouse,
                    reason
            ));
        } else {
            PacketDistributor.sendToPlayer(player, new PeripheralControlPayload(
                    PeripheralControlPayload.SESSION_REVOKED,
                    triggerPos,
                    getControllerPos(),
                    false,
                    false,
                    reason
            ));
        }
    }

    // ---- Multiblock Accessors ----

    public boolean isController() {
        return isController;
    }

    public BlockPos getControllerPos() {
        if (isController) return worldPosition;
        // Derive controller position from rotation/translation-invariant (offsetU, offsetV)
        // so multiblocks stay intact across Sable / Create: Aeronautics SubLevel assembly & disassembly!
        if (offsetU > 0 || offsetV > 0) {
            Direction left = DisplayBlock.screenRight(getFacing()).getOpposite();
            controllerPos = worldPosition.relative(left, offsetU).below(offsetV);
            return controllerPos;
        }
        return controllerPos != null ? controllerPos : worldPosition;
    }

    @Nullable
    public DisplayBlockEntity getController() {
        if (isController) return this;
        if (level == null) return null;
        BlockPos resolved = getControllerPos();
        BlockEntity be = level.getBlockEntity(resolved);
        if (be instanceof DisplayBlockEntity dbe && dbe.isController) {
            return dbe;
        }
        return null;
    }

    public int getScreenWidth() {
        return screenWidth;
    }

    public int getScreenHeight() {
        return screenHeight;
    }

    public Direction getFacing() {
        BlockState state = getBlockState();
        return state.hasProperty(DisplayBlock.HORIZONTAL_FACING)
                ? state.getValue(DisplayBlock.HORIZONTAL_FACING)
                : Direction.NORTH;
    }

    public String getUrl() {
        return url;
    }

    @Nullable
    public UUID getLastUrlAuthor() {
        return lastUrlAuthor;
    }

    public int getResWidth() {
        return resWidth;
    }

    public int getResHeight() {
        return resHeight;
    }

    public float getVolume() {
        return volume;
    }

    public int getNavRevision() {
        return navRevision;
    }

    public String getPendingNavAction() {
        return pendingNavAction;
    }

    public float getMeasuredVoltage() {
        return measuredVoltage;
    }

    public float getMeasuredCurrent() {
        return measuredCurrent;
    }

    public float getMeasuredPower() {
        return measuredPower;
    }

    public PowerStatus getPowerStatus() {
        return powerStatus;
    }

    public boolean isScreenPowered() {
        if (isVirtual()) {
            BlockState state = getBlockState();
            return powerStatus == PowerStatus.POWERED
                    || (state.hasProperty(DisplayBlock.POWERED) && state.getValue(DisplayBlock.POWERED));
        }
        return powerStatus == PowerStatus.POWERED;
    }

    public void applySettings(String newUrl, int newWidth, int newHeight, float newVolume, String navAction) {
        DisplayBlockEntity ctrl = getController();
        if (ctrl == null) return;

        if (newUrl != null && !newUrl.isBlank()) {
            String trimmed = newUrl.trim();
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://") && !trimmed.startsWith("mod://")) {
                trimmed = "https://" + trimmed;
            }
            ctrl.url = trimmed;
            ctrl.lastUrlAuthor = null; // Explicit config change should navigate everyone including sender
        }
        ctrl.resWidth = Mth.clamp(newWidth, MIN_RES_WIDTH, MAX_RES_WIDTH);
        ctrl.resHeight = Mth.clamp(newHeight, MIN_RES_HEIGHT, MAX_RES_HEIGHT);
        ctrl.volume = Mth.clamp(newVolume, 0.0f, 1.0f);
        if (navAction != null && !navAction.isEmpty()) {
            ctrl.pendingNavAction = navAction;
            ctrl.navRevision++;
        } else {
            ctrl.pendingNavAction = "";
        }
        ctrl.notifyUpdate();
    }

    public void syncNavigatedUrl(String navigatedUrl, UUID authorId) {
        if (navigatedUrl == null || navigatedUrl.isBlank() || navigatedUrl.equals(this.url)) return;
        if (!navigatedUrl.startsWith("http://") && !navigatedUrl.startsWith("https://")) return;
        this.url = navigatedUrl;
        this.lastUrlAuthor = authorId;
        notifyUpdate();
    }

    public void setPonderDemoPower(PowerStatus status, float voltage, float power) {
        this.powerStatus = status;
        this.measuredVoltage = voltage;
        this.measuredPower = power;
        this.measuredCurrent = voltage > 0 ? power / voltage : 0f;
    }

    private void configureAsTile(BlockPos newControllerPos, boolean controller, int u, int v, int width, int height,
                                 @Nullable String inheritedUrl, int inheritedResW, int inheritedResH, float inheritedVol) {
        this.controllerPos = newControllerPos;
        this.isController = controller;
        this.offsetU = u;
        this.offsetV = v;
        this.screenWidth = width;
        this.screenHeight = height;
        if (controller) {
            if (inheritedUrl != null && !inheritedUrl.isBlank()) {
                this.url = inheritedUrl;
            }
            this.resWidth = inheritedResW;
            this.resHeight = inheritedResH;
            this.volume = inheritedVol;
        }
        notifyUpdate();
    }

    // ---- Multiblock Formation & Partitioning ----

    public static void recomputeMultiblock(Level level, BlockPos seedPos, Direction facing) {
        if (level.isClientSide) return;
        int maxW = PowerDisplayConfig.SERVER_SPEC.isLoaded() ? PowerDisplayConfig.SERVER.maxScreenWidth.get() : 16;
        int maxH = PowerDisplayConfig.SERVER_SPEC.isLoaded() ? PowerDisplayConfig.SERVER.maxScreenHeight.get() : 10;

        Direction right = DisplayBlock.screenRight(facing);
        Direction left = right.getOpposite();

        Set<BlockPos> component = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        if (isMatchingDisplay(level, seedPos, facing)) {
            component.add(seedPos);
            queue.add(seedPos);
        }

        while (!queue.isEmpty()) {
            BlockPos curr = queue.poll();
            BlockPos[] neighbors = new BlockPos[]{
                    curr.relative(right), curr.relative(left), curr.above(), curr.below()
            };
            for (BlockPos next : neighbors) {
                if (!component.contains(next) && isMatchingDisplay(level, next, facing)) {
                    component.add(next);
                    queue.add(next);
                }
            }
        }

        if (component.isEmpty()) return;

        Map<Long, BlockPos> uvToPos = new HashMap<>();
        int minU = Integer.MAX_VALUE, maxU = Integer.MIN_VALUE;
        int minV = Integer.MAX_VALUE, maxV = Integer.MIN_VALUE;

        DisplayBlockEntity bestOldCtrl = null;
        int bestOldArea = -1;

        for (BlockPos p : component) {
            int du = projectAxis(p.subtract(seedPos), right);
            int dv = p.getY() - seedPos.getY();
            uvToPos.put(packUV(du, dv), p);
            if (du < minU) minU = du;
            if (du > maxU) maxU = du;
            if (dv < minV) minV = dv;
            if (dv > maxV) maxV = dv;

            if (level.getBlockEntity(p) instanceof DisplayBlockEntity dbe && dbe.isController) {
                int area = dbe.screenWidth * dbe.screenHeight;
                if (area > bestOldArea) {
                    bestOldArea = area;
                    bestOldCtrl = dbe;
                }
            }
        }

        int totalW = maxU - minU + 1;
        int totalH = maxV - minV + 1;

        if (totalW <= maxW && totalH <= maxH && component.size() == totalW * totalH) {
            BlockPos origin = uvToPos.get(packUV(minU, minV));
            assignRectangle(level, origin, right, totalW, totalH, bestOldCtrl);
            return;
        }

        Set<Long> remaining = new HashSet<>(uvToPos.keySet());
        while (!remaining.isEmpty()) {
            int bestRectU = 0, bestRectV = 0, bestRectW = 1, bestRectH = 1, bestArea = 0;

            for (long key : remaining) {
                int startU = unpackU(key);
                int startV = unpackV(key);

                int maxExpandW = 0;
                while (maxExpandW < maxW && remaining.contains(packUV(startU + maxExpandW, startV))) {
                    maxExpandW++;
                }

                int curMinW = maxExpandW;
                for (int h = 1; h <= maxH; h++) {
                    int rowW = 0;
                    while (rowW < curMinW && remaining.contains(packUV(startU + rowW, startV + h - 1))) {
                        rowW++;
                    }
                    if (rowW == 0) break;
                    curMinW = rowW;
                    int area = curMinW * h;
                    if (area > bestArea) {
                        bestArea = area;
                        bestRectU = startU;
                        bestRectV = startV;
                        bestRectW = curMinW;
                        bestRectH = h;
                    }
                }
            }

            DisplayBlockEntity localCtrl = null;
            int localBestArea = -1;
            for (int u = 0; u < bestRectW; u++) {
                for (int v = 0; v < bestRectH; v++) {
                    long k = packUV(bestRectU + u, bestRectV + v);
                    remaining.remove(k);
                    BlockPos p = uvToPos.get(k);
                    if (level.getBlockEntity(p) instanceof DisplayBlockEntity dbe && dbe.isController) {
                        int a = dbe.screenWidth * dbe.screenHeight;
                        if (a > localBestArea) {
                            localBestArea = a;
                            localCtrl = dbe;
                        }
                    }
                }
            }

            BlockPos origin = uvToPos.get(packUV(bestRectU, bestRectV));
            assignRectangle(level, origin, right, bestRectW, bestRectH, localCtrl != null ? localCtrl : bestOldCtrl);
        }
    }

    public static void recomputeNeighborsAfterRemoval(Level level, BlockPos removedPos, Direction facing) {
        if (level.isClientSide) return;
        Direction right = DisplayBlock.screenRight(facing);
        BlockPos[] neighbors = new BlockPos[]{
                removedPos.relative(right),
                removedPos.relative(right.getOpposite()),
                removedPos.above(),
                removedPos.below()
        };
        Set<BlockPos> processed = new HashSet<>();
        for (BlockPos n : neighbors) {
            if (!processed.contains(n) && isMatchingDisplay(level, n, facing)) {
                recomputeMultiblock(level, n, facing);
                if (level.getBlockEntity(n) instanceof DisplayBlockEntity dbe) {
                    DisplayBlockEntity ctrl = dbe.getController();
                    if (ctrl != null) {
                        for (int u = 0; u < ctrl.screenWidth; u++) {
                            for (int v = 0; v < ctrl.screenHeight; v++) {
                                processed.add(ctrl.worldPosition.relative(right, u).above(v));
                            }
                        }
                    }
                }
            }
        }
    }

    private static void assignRectangle(Level level, BlockPos origin, Direction right, int width, int height,
                                        @Nullable DisplayBlockEntity sourceSettings) {
        String inheritedUrl = sourceSettings != null ? sourceSettings.url :
                (PowerDisplayConfig.SERVER_SPEC.isLoaded() ? PowerDisplayConfig.SERVER.defaultUrl.get() : "https://www.google.com");
        int inheritedW = sourceSettings != null ? sourceSettings.resWidth : DEFAULT_RES_WIDTH;
        int inheritedH = sourceSettings != null ? sourceSettings.resHeight : DEFAULT_RES_HEIGHT;
        float inheritedVol = sourceSettings != null ? sourceSettings.volume : 1.0f;

        for (int u = 0; u < width; u++) {
            for (int v = 0; v < height; v++) {
                BlockPos p = origin.relative(right, u).above(v);
                if (level.getBlockEntity(p) instanceof DisplayBlockEntity dbe) {
                    boolean isCtrl = (u == 0 && v == 0);
                    dbe.configureAsTile(origin, isCtrl, u, v, width, height, inheritedUrl, inheritedW, inheritedH, inheritedVol);
                }
            }
        }
    }

    private static boolean isMatchingDisplay(Level level, BlockPos pos, Direction facing) {
        BlockState state = level.getBlockState(pos);
        return state.getBlock() instanceof DisplayBlock
                && state.getValue(DisplayBlock.HORIZONTAL_FACING) == facing;
    }

    private static int projectAxis(BlockPos delta, Direction dir) {
        return delta.getX() * dir.getStepX() + delta.getY() * dir.getStepY() + delta.getZ() * dir.getStepZ();
    }

    private static long packUV(int u, int v) {
        return (((long) u) << 32) | (v & 0xFFFFFFFFL);
    }

    private static int unpackU(long key) {
        return (int) (key >> 32);
    }

    private static int unpackV(long key) {
        return (int) key;
    }

    // ---- NBT Serialization ----

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        tag.putBoolean("IsController", isController);
        tag.putLong("ControllerPos", getControllerPos().asLong());
        tag.putInt("OffsetU", offsetU);
        tag.putInt("OffsetV", offsetV);
        tag.putInt("ScreenW", screenWidth);
        tag.putInt("ScreenH", screenHeight);
        if (isController) {
            tag.putString("Url", url);
            tag.putInt("ResW", resWidth);
            tag.putInt("ResH", resHeight);
            tag.putFloat("Volume", volume);
            tag.putInt("NavRev", navRevision);
            tag.putString("NavAction", pendingNavAction);
            tag.putFloat("Voltage", measuredVoltage);
            tag.putFloat("Current", measuredCurrent);
            tag.putFloat("Power", measuredPower);
            tag.putInt("PowerStatus", powerStatus.ordinal());
            if (clientPacket) {
                if (lastUrlAuthor != null) tag.putUUID("UrlAuthor", lastUrlAuthor);
                tag.putString("KbUser", keyboardUserName);
                tag.putString("MouseUser", mouseUserName);
            }
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        isController = tag.getBoolean("IsController");
        offsetU = Math.max(0, tag.getInt("OffsetU"));
        offsetV = Math.max(0, tag.getInt("OffsetV"));
        if (isController) {
            controllerPos = worldPosition;
        } else if (tag.contains("OffsetU") || tag.contains("OffsetV")) {
            Direction left = DisplayBlock.screenRight(getFacing()).getOpposite();
            controllerPos = worldPosition.relative(left, offsetU).below(offsetV);
        } else {
            controllerPos = tag.contains("ControllerPos") ? BlockPos.of(tag.getLong("ControllerPos")) : worldPosition;
        }
        screenWidth = Math.max(1, tag.getInt("ScreenW"));
        screenHeight = Math.max(1, tag.getInt("ScreenH"));
        if (isController) {
            if (tag.contains("Url")) url = tag.getString("Url");
            if (tag.contains("ResW")) resWidth = Mth.clamp(tag.getInt("ResW"), MIN_RES_WIDTH, MAX_RES_WIDTH);
            if (tag.contains("ResH")) resHeight = Mth.clamp(tag.getInt("ResH"), MIN_RES_HEIGHT, MAX_RES_HEIGHT);
            if (tag.contains("Volume")) volume = Mth.clamp(tag.getFloat("Volume"), 0f, 1f);
            navRevision = tag.getInt("NavRev");
            pendingNavAction = tag.getString("NavAction");
            measuredVoltage = tag.getFloat("Voltage");
            measuredCurrent = tag.getFloat("Current");
            measuredPower = tag.getFloat("Power");
            int statusOrd = tag.getInt("PowerStatus");
            PowerStatus[] vals = PowerStatus.values();
            powerStatus = (statusOrd >= 0 && statusOrd < vals.length) ? vals[statusOrd] : PowerStatus.OFF;
            if (clientPacket) {
                lastUrlAuthor = tag.hasUUID("UrlAuthor") ? tag.getUUID("UrlAuthor") : null;
                keyboardUserName = tag.getString("KbUser");
                mouseUserName = tag.getString("MouseUser");
            }
        }
    }

    // ---- Create Engineers' Goggles ----

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        DisplayBlockEntity ctrl = getController();
        if (ctrl == null) ctrl = this;

        tooltip.add(Component.literal("    ").append(
                Component.translatable("tooltip.powerdisplay.goggles.header").withStyle(ChatFormatting.WHITE)));

        ChatFormatting statusColor = switch (ctrl.powerStatus) {
            case POWERED -> ChatFormatting.GREEN;
            case STANDBY -> ChatFormatting.AQUA;
            case UNDERVOLTAGE -> ChatFormatting.YELLOW;
            case OVERVOLTAGE -> ChatFormatting.RED;
            case OFF -> ChatFormatting.DARK_GRAY;
        };
        String statusKey = switch (ctrl.powerStatus) {
            case POWERED -> "tooltip.powerdisplay.status.powered";
            case STANDBY -> "tooltip.powerdisplay.status.standby";
            case UNDERVOLTAGE -> "tooltip.powerdisplay.status.undervoltage";
            case OVERVOLTAGE -> "tooltip.powerdisplay.status.overvoltage";
            case OFF -> "tooltip.powerdisplay.status.off";
        };
        tooltip.add(Component.literal("     ")
                .append(Component.translatable("tooltip.powerdisplay.goggles.status").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(" "))
                .append(Component.translatable(statusKey).withStyle(statusColor)));

        tooltip.add(Component.literal("     ")
                .append(Component.translatable("tooltip.powerdisplay.goggles.voltage").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(" %.1f V", ctrl.measuredVoltage)).withStyle(statusColor))
                .append(Component.literal(String.format(" (%.0f–%.0f V)", getMinVoltage(), getMaxVoltage())).withStyle(ChatFormatting.DARK_GRAY)));

        tooltip.add(Component.literal("     ")
                .append(Component.translatable("tooltip.powerdisplay.goggles.power").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(" %.1f W  (%.2f A)", ctrl.measuredPower, ctrl.measuredCurrent)).withStyle(ChatFormatting.AQUA)));

        tooltip.add(Component.literal("     ")
                .append(Component.translatable("tooltip.powerdisplay.goggles.screen").withStyle(ChatFormatting.GRAY))
                .append(Component.literal(String.format(" %dx%d (%dx%d px)", ctrl.screenWidth, ctrl.screenHeight, ctrl.resWidth, ctrl.resHeight))
                        .withStyle(ChatFormatting.GOLD)));

        if (!ctrl.keyboardUserName.isEmpty() || !ctrl.mouseUserName.isEmpty()) {
            String users;
            if (ctrl.keyboardUserName.equals(ctrl.mouseUserName)) {
                users = ctrl.keyboardUserName + " (KB+M)";
            } else {
                StringBuilder sb = new StringBuilder();
                if (!ctrl.keyboardUserName.isEmpty()) sb.append("KB: ").append(ctrl.keyboardUserName);
                if (!ctrl.mouseUserName.isEmpty()) {
                    if (!sb.isEmpty()) sb.append(", ");
                    sb.append("M: ").append(ctrl.mouseUserName);
                }
                users = sb.toString();
            }
            tooltip.add(Component.literal("     ")
                    .append(Component.translatable("tooltip.powerdisplay.goggles.active_users").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(" " + users).withStyle(ChatFormatting.LIGHT_PURPLE)));
        }

        if (isPlayerSneaking) {
            String displayUrl = ctrl.url.length() > 36 ? ctrl.url.substring(0, 33) + "..." : ctrl.url;
            tooltip.add(Component.literal("     ")
                    .append(Component.literal("URL: ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(displayUrl).withStyle(ChatFormatting.DARK_AQUA)));
        }

        return true;
    }
}
