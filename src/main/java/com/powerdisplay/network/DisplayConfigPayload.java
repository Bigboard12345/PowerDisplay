package com.powerdisplay.network;

import com.powerdisplay.PowerDisplayMod;
import com.powerdisplay.block.DisplayBlockEntity;
import com.powerdisplay.compat.SableCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record DisplayConfigPayload(
        BlockPos controllerPos,
        String url,
        int resWidth,
        int resHeight,
        float volume,
        String navAction
) implements CustomPacketPayload {

    public static final Type<DisplayConfigPayload> TYPE =
            new Type<>(PowerDisplayMod.id("display_config"));

    public static final StreamCodec<FriendlyByteBuf, DisplayConfigPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, DisplayConfigPayload::controllerPos,
                    ByteBufCodecs.stringUtf8(512), DisplayConfigPayload::url,
                    ByteBufCodecs.VAR_INT, DisplayConfigPayload::resWidth,
                    ByteBufCodecs.VAR_INT, DisplayConfigPayload::resHeight,
                    ByteBufCodecs.FLOAT, DisplayConfigPayload::volume,
                    ByteBufCodecs.stringUtf8(32), DisplayConfigPayload::navAction,
                    DisplayConfigPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(DisplayConfigPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) return;
            var level = player.serverLevel();
            if (!level.isLoaded(payload.controllerPos)) return;
            if (SableCompat.distanceSquared(level, payload.controllerPos, player) > 16.0 * 16.0) return;

            if (level.getBlockEntity(payload.controllerPos) instanceof DisplayBlockEntity dbe) {
                dbe.applySettings(payload.url, payload.resWidth, payload.resHeight, payload.volume, payload.navAction);
            }
        });
    }
}
