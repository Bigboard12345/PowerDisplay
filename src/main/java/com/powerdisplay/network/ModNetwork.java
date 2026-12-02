package com.powerdisplay.network;

import com.powerdisplay.PowerDisplayMod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class ModNetwork {
    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(PowerDisplayMod.MOD_ID).versioned("2");
        registrar.playToServer(
                DisplayConfigPayload.TYPE,
                DisplayConfigPayload.STREAM_CODEC,
                DisplayConfigPayload::handle
        );
        registrar.playToServer(
                DisplayUrlSyncPayload.TYPE,
                DisplayUrlSyncPayload.STREAM_CODEC,
                DisplayUrlSyncPayload::handleOnServer
        );
        registrar.playBidirectional(
                DisplayInputPayload.TYPE,
                DisplayInputPayload.STREAM_CODEC,
                (payload, ctx) -> {
                    if (ctx.flow().isServerbound()) {
                        DisplayInputPayload.handleOnServer(payload, ctx);
                    } else {
                        DisplayInputPayload.handleOnClient(payload, ctx);
                    }
                }
        );
        registrar.playBidirectional(
                PeripheralControlPayload.TYPE,
                PeripheralControlPayload.STREAM_CODEC,
                (payload, ctx) -> {
                    if (ctx.flow().isServerbound()) {
                        PeripheralControlPayload.handleOnServer(payload, ctx);
                    } else {
                        PeripheralControlPayload.handleOnClient(payload, ctx);
                    }
                }
        );
    }

    private ModNetwork() {}
}
