package org.liquidphase.sync;

import net.fabricmc.api.ClientModInitializer;

/**
 * Client half of the capability handshake (a separate {@link ClientModInitializer} so the
 * server never loads client-only networking classes).
 * <p>
 * On receiving the handshake it flips {@link FillingSyncState} to "supported"; disconnects and
 * new joins reset it so the next server has to re-announce itself. A vanilla server never
 * sends the packet, so client-side filling features stay off there.
 * <p>
 * Version split: 1.19.4/1.20.1 use the raw {@code FriendlyByteBuf} channel overloads;
 * 1.21.1+ use {@code CustomPacketPayload} (Fabric networking 4.x dropped the channel API).
 */
public final class FillingHandshakeClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        //? if 1.19.4 || 1.20.1 {
        /*net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
            FillingIds.handshake(), (client, handler, buf, responseSender) -> {
                int bits = buf.readVarInt();
                client.execute(() -> {
                    checkMismatch(bits);
                    FillingSyncState.update(FillingHandshake.hasFilling(bits));
                    if (FillingHandshake.hasFilling(bits)
                        && org.liquidphase.LiquidPhaseConfig.get().fillingEnabled) {
                        FillingExtraClientSync.requestLoadedNearPlayer();
                    }
                });
            });
         *///?} else {
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(
            FillingHandshakePayload.TYPE, (payload, context) ->
                context.client().execute(() -> {
                    checkMismatch(payload.bits());
                    FillingSyncState.update(FillingHandshake.hasFilling(payload.bits()));
                    if (FillingHandshake.hasFilling(payload.bits())
                        && org.liquidphase.LiquidPhaseConfig.get().fillingEnabled) {
                        FillingExtraClientSync.requestLoadedNearPlayer();
                    }
                }));
        //?}
        // Reset on both edges: leaving a server, and (re)joining one (single player restarts
        // the integrated server, so the old "supported" flag would otherwise leak through).
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register(
            (handler, client) -> FillingSyncState.reset());
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register(
            (handler, sender, client) -> FillingSyncState.reset());
    }

    /** 两侧配置不一致时给出明确日志；服务端以自身配置为权威。 */
    private static void checkMismatch(int bits) {
        boolean local = org.liquidphase.LiquidPhaseConfig.get().fillingEnabled;
        boolean remote = FillingHandshake.hasFilling(bits);
        if (local != remote) {
            org.liquidphase.LiquidPhase.LOGGER.warn(
                "[Liquid Phase] fillingEnabled mismatch: client={}, server={}; enable the same value on both sides",
                local, remote);
        } else if (local) {
            boolean localFluid = org.liquidphase.LiquidPhaseConfig.get().fillingFluidState;
            boolean remoteFluid = FillingHandshake.hasFillingFluid(bits);
            if (localFluid != remoteFluid) {
                org.liquidphase.LiquidPhase.LOGGER.warn(
                    "[Liquid Phase] fillingFluidState mismatch: client={}, server={}; enable the same value on both sides",
                    localFluid, remoteFluid);
            }
        }
    }
}
