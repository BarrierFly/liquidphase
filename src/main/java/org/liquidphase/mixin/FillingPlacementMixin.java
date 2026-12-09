package org.liquidphase.mixin;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingAbsorption;
import org.liquidphase.filling.FillingCapable;
import org.liquidphase.filling.FillingHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 填充材料放置的**改写层**：任何来源（{@code Level.setBlock} 是所有方块写入的唯一汇聚点——
 * 玩家放置、发射器、命令、下落方块、任意 mod）向已有相容宿主格写入填充材料方块
 * （冰/霜冰/黑曜石/红石线/真实中继器·比较器·侦测器）时，改写为"宿主 + 对应填充相"，
 * 而不是用材料覆盖宿主。
 * <p>
 * <b>0.2.6：判定/门控统走 {@link FillingAbsorption#cellOf} +
 * {@link FillingAbsorption#canAbsorbCell}；吸收写入由
 * {@link org.liquidphase.filling.AbsorptionWrite#writeHost} /
 * {@link org.liquidphase.filling.AbsorptionWrite#synthesize} 接管。</b>
 * 以前这里对红石线与计划刻元件各写一份分支，于是"新增一种填充相"必须在四个 mixin 各补一遍，
 * 漏掉一处就少一条组装路径——用户反馈的"冰/黑曜石好了但中继器/比较器/侦测器填充不全"
 * 正是这个结构问题的表现。
 * <p>
 * 水/熔岩**不在**材料口径：它们走流体容器路径（{@code LiquidBlockContainer.placeLiquid}，
 * 熔岩填充由那里处理；{@code Level.setBlock(熔岩源)} 是"破坏并铺流体"的原版语义，不改写）。
 * 改写后的目标仍是宿主状态（非材料），再次进入本注入点不会递归。
 * <p>
 * 红石填充的初始功率与重算口径（0.1.22）：改写层写入线状态属于"重新放置红石粉"，
 * 初始功率 0；宿主落进线格属于"吸收已存在的线"，初始功率沿用原线
 * （{@code BlockItemMixin} / {@code FallingBlockIntoWireMixin}）。
 * 两条路径落地后都由 {@code BlockStateBaseMixin.liquidphase$onPlace} 立即按邻居重算。
 * <p>
 * 版本差异：≤1.21.11 的 {@code Level} 声明 3 参 {@code setBlock(pos, state, flags)}
 * （委托 4 参）；26.3 只有 4 参 {@code setBlock(pos, state, flags, limit)}。
 */
@Mixin(Level.class)
public abstract class FillingPlacementMixin {

    //? if 26.3 {
    /*@Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z",
            at = @At("HEAD"), cancellable = true)
    private void liquidphase$fillingPlacement(BlockPos pos, BlockState newState, int flags, int limit,
                                              CallbackInfoReturnable<Boolean> cir) {
        Level level = (Level) (Object) this;
        if (!org.liquidphase.sync.FillingSyncState.canMutateWorld(level)) {
            return;
        }
        if (!liquidphase$shouldRewrite(level, flags)) {
            return;
        }
        Boolean handled = liquidphase$rewrite(level, pos, newState, state -> level.setBlock(pos, state, flags, limit));
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }
     *///?} else {
    @Inject(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z",
            at = @At("HEAD"), cancellable = true)
    private void liquidphase$fillingPlacement(BlockPos pos, BlockState newState, int flags,
                                              CallbackInfoReturnable<Boolean> cir) {
        Level level = (Level) (Object) this;
        if (!org.liquidphase.sync.FillingSyncState.canMutateWorld(level)) {
            return;
        }
        if (!liquidphase$shouldRewrite(level, flags)) {
            return;
        }
        Boolean handled = liquidphase$rewrite(level, pos, newState, state -> level.setBlock(pos, state, flags));
        if (handled != null) {
            cir.setReturnValue(handled);
        }
    }
    //?}

    /**
     * {@return 这次 {@code setBlock} 是否应当进入改写层}
     * <p>
     * <b>0.3.0 根因</b>：客户端挖掘预测在 0.3.0 起会把 {@code MultiPlayerGameMode.destroyBlock} 的
     * {@code getFluidState(pos).createLegacyBlock()} 解析成真实的冰/黑曜石/红石线/计划刻元件方块
     * （{@code FillingFluid.createLegacyBlock} → {@code FillingFluids.materializedFromFluid}）。
     * 服务端随后只移除填充、保留宿主；客户端收到 ack 后
     * {@code BlockStatePredictionHandler.endPredictionsUpTo → ClientLevel.syncBlockState(pos, host, 19)}
     * 用**预测前的宿主状态**还原该格。这次还原走 3 参 {@code Level.setBlock}（flags 19），
     * 而本 mixin 的 3 参 HEAD 注入会把它当成一次普通方块写入：
     * {@code FillingAbsorption.cellOf(当前=预测态的真实填充方块)} 得到材料/红石/计划刻元件格，
     * 于是又把"宿主 + 刚被服务端移除的填充"写了回去（材料）或把旁路条目重新塞回客户端表
     * （红石/计划刻元件）——表现就是移除后填充仍在的客户端 desync。
     * <p>
     * 网络包与预测还原都带 {@link Block#UPDATE_KNOWN_SHAPE}（1.21.11 实测 flags=19），
     * 只有本地预测的写入带 {@link Block#UPDATE_IMMEDIATE}（预测放置/破坏 flags=11）。
     * <b>客户端只允许改写本地预测写入</b>；服务端权威结果（block update / ack 还原）必须
     * 原样应用，否则客户端会用自己的预测态覆盖服务端刚做出的移除。
     * <p>
     * 服务端侧不受影响（{@code isClientSide()==false}）：那里没有预测，所有写入都需要改写。
     */
    private static boolean liquidphase$shouldRewrite(Level level, int flags) {
        return !level.isClientSide() || (flags & Block.UPDATE_IMMEDIATE) != 0;
    }

    /**
     * 共用的改写主体（两个版本的注入体只差在"怎么写回状态"）。
     * <ol>
     *   <li>其它方块（含石头、水、熔岩源本身）→ {@code null}（走原版覆盖）；</li>
     *   <li>材料填充写进宿主格 → 用 {@code writeState} 写成"宿主 + 该填充相"；</li>
     *   <li>红石线 / 真实计划刻元件方块写进宿主格 → 只写旁路表，方块状态不变，返回 {@code true}。</li>
     * </ol>
     * 三种都问同一个 {@link FillingAbsorption#cellOf}：不再出现"某条路径只认某几种填充"。
     *
     * @return {@code null} = 不接管；否则是本次 {@code setBlock} 的返回值
     */
    private static Boolean liquidphase$rewrite(Level level, BlockPos pos, BlockState newState,
                                               Function<BlockState, Boolean> writeState) {
        BlockState current = level.getBlockState(pos);
        // B11：先做不查表的廉价预筛。
        if (!(current.getBlock() instanceof FillingCapable)
            && !(newState.getBlock() instanceof FillingCapable)) {
            return null;
        }
        FillingAbsorption.Cell cell = FillingAbsorption.cellOf(newState);
        if (cell != null && !cell.isLava()) {
            if (!(current.getBlock() instanceof FillingCapable)
                || !FillingAbsorption.canAbsorbCell(level, pos, current, cell)) {
                return null;
            }
            if (cell.isMaterial()) {
                return writeState.apply(FillingHelper.withFilling(current, cell.filling()));
            }
            // B7：真实计划刻元件/线凭空出现在宿主格，方块状态不变。
            return org.liquidphase.filling.AbsorptionWrite.synthesize(level, pos, current, cell);
        }
        if (!(newState.getBlock() instanceof FillingCapable)
            || FillingHelper.getFilling(newState) != Filling.NONE) {
            return null;
        }
        FillingAbsorption.Cell source = FillingAbsorption.cellOf(current);
        if (source == null || !FillingAbsorption.canAbsorbCell(level, pos, newState, source)) {
            return null;
        }
        if (source.isMaterial() || source.isLava()) {
            return writeState.apply(FillingHelper.withFilling(newState, source.filling()));
        }
        int entry = source.isRedstone()
            ? org.liquidphase.filling.FillingExtra.redstone(
                org.liquidphase.filling.AbsorptionWrite.observedWire(current))
            : org.liquidphase.filling.AbsorptionWrite.observedComponent(level, pos, current, source.scheduledTick());
        // B8：正常 diff 通知只补一次异常 POWERED 校正。
        return org.liquidphase.filling.AbsorptionWrite.writeHost(level, pos, newState, entry, writeState);
    }
}
