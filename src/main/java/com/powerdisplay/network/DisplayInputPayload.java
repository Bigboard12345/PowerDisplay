package com.powerdisplay.network;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.client.ClientHooks;
import com.powerdisplay.compat.SableCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.UUID;

/**
 * Synchronizes browser mouse & keyboard interactions across all players watching a Display in multiplayer.
 */
public record DisplayInputPayload(
        BlockPos controllerPos,
        byte inputType,
        int a,
        int b,
        int c,
        UUID actorId
) implements CustomPacketPayload {

    public static final byte MOUSE_MOVE = 0;
    public static final byte MOUSE_PRESS = 1;
    public static final byte MOUSE_RELEASE = 2;
    public static final byte MOUSE_WHEEL = 3;
    public static final byte KEY_PRESS = 4;
    public static final byte KEY_RELEASE = 5;
    public static final byte CHAR_TYPED = 6;

    public static final Type<DisplayInputPayload> TYPE =
            new Type<>(PowerDisplayMod.id("display_input"));

    public static final StreamCodec<FriendlyByteBuf, DisplayInputPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, DisplayInputPayload::controllerPos,
                    ByteBufCodecs.BYTE, DisplayInputPayload::inputType,
                    ByteBufCodecs.VAR_INT, DisplayInputPayload::a,
                    ByteBufCodecs.VAR_INT, DisplayInputPayload::b,
                    ByteBufCodecs.VAR_INT, DisplayInputPayload::c,
                    UUIDUtil.STREAM_CODEC, DisplayInputPayload::actorId,
                    DisplayInputPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(DisplayInputPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer sender)) return;
            ServerLevel level = sender.serverLevel();
            if (!level.isLoaded(payload.controllerPos)) return;
            if (SableCompat.distanceSquared(level, payload.controllerPos, sender) > 26.0 * 26.0) return;

            if (!(level.getBlockEntity(payload.controllerPos) instanceof DisplayBlockEntity dbe)) return;
            DisplayBlockEntity ctrl = dbe.getController();
            if (ctrl == null || !ctrl.isScreenPowered()) return;

            // Validate channel authorization when another player owns the channel
            boolean isKeyboardEvent = payload.inputType == KEY_PRESS
                    || payload.inputType == KEY_RELEASE
                    || payload.inputType == CHAR_TYPED;
            if (isKeyboardEvent && !ctrl.canUseKeyboard(sender.getUUID())) return;
            if (!isKeyboardEvent && !ctrl.canUseMouse(sender.getUUID())) return;

            DisplayInputPayload relay = new DisplayInputPayload(
                    ctrl.getControllerPos(),
                    payload.inputType,
                    payload.a,
                    payload.b,
                    payload.c,
                    sender.getUUID()
            );

            // Relay to every other player within viewing distance (Sable SubLevel-aware!)
            BlockPos ctrlPos = ctrl.getControllerPos();
            for (ServerPlayer watcher : level.players()) {
                if (!watcher.getUUID().equals(sender.getUUID())
                        && SableCompat.distanceSquared(level, ctrlPos, watcher) <= 72.0 * 72.0) {
                    PacketDistributor.sendToPlayer(watcher, relay);
                }
            }
        });
    }

    public static void handleOnClient(DisplayInputPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientHooks.handleRemoteDisplayInput(payload));
    }
}
