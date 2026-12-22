package org.liquidphase.client;

import net.fabricmc.api.ClientModInitializer;

/**
 * Client entrypoint.
 * <p>
 * The redstone shell texture is transparent-backed (about 29% opaque pixels), so filled
 * states must draw on a cutout layer instead of SOLID (SOLID drops transparent pixels
 * entirely). That is handled by {@code FillingRenderLayerMixin} on
 * {@code ItemBlockRenderTypes.getChunkRenderType}, <b>not</b> here: the
 * {@code BlockRenderLayerMap} table is rebuilt by the vanilla resource reload, so mappings
 * written during {@code onInitializeClient} get overwritten back to SOLID (verified in a real
 * client run). 26.3 derives the layer from texture transparency and needs no handling.
 * <p>
 * This entrypoint only installs the capability handshake receiver.
 */
public final class LiquidPhaseClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        // Capability handshake: a vanilla server never sends it, so client features stay off.
        new org.liquidphase.sync.FillingHandshakeClient().onInitializeClient();
        // 方案 C：旁路表同步 + section 标脏。总开关关闭时服务端不注册 payload 类型，
// 客户端也不能注册 receiver，否则 1.21.1+ 会因引用未注册的 payload type 启动失败。
        if (org.liquidphase.LiquidPhaseConfig.get().fillingEnabled) {
            org.liquidphase.sync.FillingExtraClientSync.register();
        }
        // 方案 C：按坐标发射红石外壳/计划刻元件几何。
        //? if 1.19.4 || 1.20.1 || 1.21.1 {
        /*FillingDynamicModelLegacy.register();
        BucketItemModelLegacy.register();
         *///?} else {
        FillingDynamicModelModern.register();
        BucketItemModelModern.register();
        //?}
    }
}
