package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerPlayerGameMode;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.LiquidPhaseConfig;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingCapable;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;
import org.liquidphase.filling.FillingRetention;
import org.liquidphase.filling.FillingTargeting;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 功能三（服务端权威）+ 决策点 D8：
 * <ul>
 *   <li>左键"挖掘液体"：手持空桶对真实水/熔岩源或熔岩填充宿主 → 移除并掉落液体物品
 *       （客户端经流体射线指到液体后按瞬挖流程发包，服务端在此收口）。</li>
 *   <li>直接挖填充：破坏完成（destroyBlock）时若瞄准的是固体填充区域 → 只移除填充、掉落填充材料，
 *       宿主保留；挖掘速度已由 BlockStateBaseMixin 的 getDestroyProgress 按伪状态同步。</li>
 *   <li>拆计划刻元件（0.2.7，G）：按"是否瞄准计划刻元件"决定拆计划刻元件还是拆宿主；计划刻元件按自身硬度/工具/创造口径
 *       掉落（与 {@code ScheduledTickComponents.mine} 同源）。</li>
 * </ul>
 * <p>
 * 计划刻元件与宿主同格：改写后的判定顺序是
 * ① 瞄准计划刻元件（侦测器整格 / 中继器·比较器命中朝上的面）→ 拆计划刻元件、宿主保留；
 * ② 否则瞄准确实是固体填充/红石填充 → 挖填充；
 * ③ 都不是 → 原版破坏宿主（计划刻元件按实体化后能否存活留下真实计划刻元件方块或掉物品）。
 */
@Mixin(ServerPlayerGameMode.class)
public abstract class ServerPlayerGameModeMixin {

    @Shadow
    public ServerPlayer player;

    /** 目标类里的实际字段名是 level（没有 getLevel() 方法）。 */
    @Shadow
    private net.minecraft.server.level.ServerLevel level;

    private Level liquidphase$level() {
        return this.level;
    }

    @Inject(method = "handleBlockBreakAction", at = @At("HEAD"), cancellable = true)
    private void liquidphase$mineLiquid(BlockPos pos, ServerboundPlayerActionPacket.Action action, Direction direction, int maxY, int sequence, CallbackInfo ci) {
        if (action != ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
            || !LiquidPhaseConfig.get().liquidInteraction
            || !FillingTargeting.holdingEmptyBucket(this.player)) {
            return;
        }
        Level level = this.liquidphase$level();
        if (!FillingTargeting.withinRange(this.player, pos) || !FillingTargeting.isLiquidMineTarget(level, pos)) {
            return;
        }
        FillingTargeting.mineLiquid(this.player, level, pos);
        // 同步该格新状态给客户端（锅还在，只是内部液体被取走）。
        // 注意：不能用 destroyAndAck —— 它会再调一次 destroyBlock，把刚恢复的空锅连锅砸掉。
        // 序列应答由 ServerGamePacketListenerImpl.handlePlayerAction 在返回后统一处理（ackBlockChangesUpTo）。
        this.player.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(level, pos));
        level.destroyBlockProgress(this.player.getId(), pos, -1);
        ci.cancel();
    }

    @Inject(method = "destroyBlock", at = @At("HEAD"), cancellable = true)
    private void liquidphase$mineFilling(BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        Level level = this.liquidphase$level();
        BlockState state = level.getBlockState(pos);

        // ① 瞄准计划刻元件 → 拆计划刻元件、宿主保留。遮挡判断用"计划刻元件是否被瞄准"而不是"格子里有没有计划刻元件"，
        //    这样拆宿主不再需要点两次（G-瞄准 (c)）。
        if (FillingTargeting.isComponentMineable(level, pos) && FillingTargeting.isComponentTarget(this.player, level, pos)) {
            FillingTargeting.mineFilling(this.player, level, pos, state);
            cir.setReturnValue(true);
            return;
        }
        // ② 瞄准固体填充/红石填充区域 → 只挖填充。
        if (FillingTargeting.isFillingMineable(level, pos, state)
            && FillingTargeting.isFillingTarget(this.player, level, pos)) {
            FillingTargeting.mineFilling(this.player, level, pos, state);
            cir.setReturnValue(true);
        }
    }

    /**
     * 普通宿主破坏时保持原版宿主掉落。
     * <p>
     * 原位保留填充会在移除回调里用 {@code setBlock} 把冰/黑曜石/红石线/计划刻元件写回同一格；
     * {@code LevelChunk.setBlockState} 随后发现格子已不是刚写入的空气，返回 null，
     * 于是 {@code Level.removeBlock} 返回 false，原版 {@code destroyBlock} 会跳过
     * {@code block.playerDestroy}（宿主战利品）。
     * <p>
     * 这里只把“移除回调确实把方块换成了填充实体化结果”的 false 纠正成 true；真正的
     * 移除失败（例如受保护、已经变回原方块）仍返回 false。
     */
    @Redirect(
        method = "destroyBlock",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/server/level/ServerLevel;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z"))
    private boolean liquidphase$keepHostLoot(ServerLevel level, BlockPos pos, boolean movedByPiston) {
        BlockState before = level.getBlockState(pos);
        int extra = FillingExtras.get(level, pos);
        boolean removed = level.removeBlock(pos, movedByPiston);
        if (removed) {
            return true;
        }
        BlockState after = level.getBlockState(pos);
        if (before.getBlock() instanceof FillingCapable
            && (FillingHelper.getFilling(before) != Filling.NONE || !FillingExtra.isEmpty(extra))) {
            BlockState target = FillingRetention.materializedState(before, extra);
            if (target != null && after.getBlock() == target.getBlock()) {
                // 移除回调把填充实体化/写成红石线或真实计划刻元件了；按原版“移除成功”继续走宿主掉落。
                return true;
            }
        }
        return false;
    }
}
