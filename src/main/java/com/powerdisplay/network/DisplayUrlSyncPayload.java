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

/**
 * Syncs client-side browser URL navigation (clicking hyperlinks, searching, etc.)
 * back to the server so late-joining players and chunk reloads open the exact same page.
 */
public record DisplayUrlSyncPayload(
        BlockPos controllerPos,
        String url
) implements CustomPacketPayload {

    public static final Type<DisplayUrlSyncPayload> TYPE =
            new Type<>(PowerDisplayMod.id("display_url_sync"));

    public static final StreamCodec<FriendlyByteBuf, DisplayUrlSyncPayload> STREAM_CODEC =
            StreamCodec.composite(
                    BlockPos.STREAM_CODEC, DisplayUrlSyncPayload::controllerPos,
                    ByteBufCodecs.stringUtf8(512), DisplayUrlSyncPayload::url,
                    DisplayUrlSyncPayload::new
            );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handleOnServer(DisplayUrlSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer sender)) return;
            var level = sender.serverLevel();
            if (!level.isLoaded(payload.controllerPos)) return;
            if (SableCompat.distanceSquared(level, payload.controllerPos, sender) > 26.0 * 26.0) return;

            if (level.getBlockEntity(payload.controllerPos) instanceof DisplayBlockEntity dbe) {
                DisplayBlockEntity ctrl = dbe.getController();
                if (ctrl != null && ctrl.isScreenPowered()) {
                    ctrl.syncNavigatedUrl(payload.url, sender.getUUID());
                }
            }
        });
    }
}
