package com.powerdisplay.network;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.block.PeripheralBlock;
import com.powerdisplay.block.PeripheralBlockEntity;
import com.powerdisplay.block.PeripheralType;
import com.powerdisplay.client.ClientHooks;
import com.powerdisplay.compat.SableCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Coordinates multi-peripheral and multi-player control sessions on a single Display.
 * Separate keyboard and mouse channels allow co-op (e.g. Player A on Keyboard #1, Player B on Mouse #2)
 * as well as clean handoff when another player takes over the same channel on another desk.
 */
public record PeripheralControlPayload(
        byte action,
        BlockPos peripheralPos,
        BlockPos controllerPos,
        boolean hasKeyboard,
        boolean hasMouse,
        String reasonOrActor
) implements CustomPacketPayload {

    // C2S actions
    public static final byte REQUEST_TOGGLE = 0;
    public static final byte RELEASE_ALL = 1;

    // S2C actions
    public static final byte SESSION_UPDATE = 10;
    public static final byte SESSION_REVOKED = 11;

    public static final Type<PeripheralControlPayload> TYPE =
            new Type<>(PowerDisplayMod.id("peripheral_control"));

    public static final StreamCodec<FriendlyByteBuf, PeripheralControlPayload> STREAM_CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.BYTE, PeripheralControlPayload::action,
                    BlockPos.STREAM_CODEC, PeripheralControlPayload::peripheralPos,
                    BlockPos.STREAM_CODEC, PeripheralControlPayload::controllerPos,
                    ByteBufCodecs.BOOL, PeripheralControlPayload::hasKeyboard,
                    ByteBufCodecs.BOOL, PeripheralControlPayload::hasMouse,
                    ByteBufCodecs.stringUtf8(128), PeripheralControlPayload::reasonOrActor,
                    PeripheralControlPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(PeripheralControlPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            ServerLevel level = player.serverLevel();

            if (payload.action == RELEASE_ALL) {
                if (level.isLoaded(payload.controllerPos)
                        && level.getBlockEntity(payload.controllerPos) instanceof DisplayBlockEntity dbe) {
                    DisplayBlockEntity ctrl = dbe.getController();
                    if (ctrl != null) {
                        ctrl.releasePlayerControl(player.getUUID());
                    }
                }
                return;
            }

            if (payload.action == REQUEST_TOGGLE) {
                if (!level.isLoaded(payload.peripheralPos)) return;
                if (SableCompat.distanceSquared(level, payload.peripheralPos, player) > 16.0 * 16.0) return;

                var state = level.getBlockState(payload.peripheralPos);
                if (!(state.getBlock() instanceof PeripheralBlock pb)) return;
                if (!(level.getBlockEntity(payload.peripheralPos) instanceof PeripheralBlockEntity pbe)) return;

                DisplayBlockEntity ctrl = pbe.resolveLinkedDisplay(true);
                if (ctrl == null) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                            new PeripheralControlPayload(SESSION_REVOKED, payload.peripheralPos, BlockPos.ZERO,
                                    false, false, "no_display"));
                    return;
                }
                if (!ctrl.isScreenPowered()) {
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                            new PeripheralControlPayload(SESSION_REVOKED, payload.peripheralPos, ctrl.getControllerPos(),
                                    false, false, "no_power"));
                    return;
                }

                PeripheralType type = pb.getPeripheralType();
                ctrl.togglePeripheralSession(player, payload.peripheralPos, type);
            }
        });
    }

    public static void handleOnClient(PeripheralControlPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientHooks.handlePeripheralSessionPacket(payload));
    }
}
