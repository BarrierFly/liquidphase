package org.liquidphase.sync;

//? if !(1.19.4 || 1.20.1) {

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Server-to-client capability handshake payload (the {@code CustomPacketPayload} era).
 * <p>
 * {@code bits} is the capability mask (see {@link FillingHandshake}):
 * <ul>
 *   <li>bit 0: server {@code fillingEnabled};</li>
 *   <li>bit 1: server {@code liquidInteraction};</li>
 *   <li>bit 2: server {@code fillingFluidState} (diagnostic mismatch check).</li>
 * </ul>
 * The client only enables client-side filling features after receiving this, so a vanilla
 * server (which never sends it) keeps the client on vanilla behaviour.
 */
public record FillingHandshakePayload(int bits) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<FillingHandshakePayload> TYPE =
        new CustomPacketPayload.Type<>(FillingIds.handshake());

    public static final StreamCodec<FriendlyByteBuf, FillingHandshakePayload> CODEC =
        StreamCodec.<FriendlyByteBuf, FillingHandshakePayload>of(
            (buf, payload) -> buf.writeVarInt(payload.bits()),
            buf -> new FillingHandshakePayload(buf.readVarInt()));

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

//?}
