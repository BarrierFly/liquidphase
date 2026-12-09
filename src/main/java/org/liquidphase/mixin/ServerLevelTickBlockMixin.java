package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 计划刻元件的计划刻**执行点**（0.2.7，根因 B）。
 * <p>
 * 计划刻元件的计划刻用原版计划刻元件方块本身当 tick key（{@code REPEATER}/{@code COMPARATOR}/{@code OBSERVER}），
 * 由 {@code ScheduledTickAccess.scheduleTick(pos, block, ...)} 排进原版容器。原版
 * {@code ServerLevel.tickBlock} 只判 {@code blockState.is(type)} 就调 {@code blockState.tick(...)}，
 * 而本 mod 的计划刻元件不占方块（宿主从来不是计划刻元件方块），所以那条路径永远不会执行到我们这里。
 * <p>
 * 注入点选在 {@code tickBlock} 的 HEAD：**先**看这一格有没有与该 tick 类型匹配的计划刻元件条目，
 * 有就执行计划刻元件的计划刻并取消原版调用；没有就原样放行。
 * <ul>
 *   <li>宿主自己的计划刻用 {@code (pos, hostBlock)} 槽位，与计划刻元件槽位互不影响；</li>
 *   <li>原版计划刻元件方块（真方块）排下的刻在"该格已经是计划刻元件填充"之后也会走这里——吸收真实计划刻元件时
 *       正是靠这一点让"填充形态直接照常继承"（正在脉冲的侦测器会在原定时刻复位）；</li>
 *   <li>没有匹配条目的刻（例如真计划刻元件方块自己排的刻而那一格还没被吸收）原样放行给原版。</li>
 * </ul>
 * 六版本的 {@code tickBlock} 都是私有、同名同描述符 {@code (BlockPos, Block)V}。
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelTickBlockMixin {

    @Inject(method = "tickBlock", at = @At("HEAD"), cancellable = true)
    private void liquidphase$tickComponent(BlockPos pos, net.minecraft.world.level.block.Block type, CallbackInfo ci) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (type == net.minecraft.world.level.block.Blocks.FROSTED_ICE) {
            BlockState frostedState = level.getBlockState(pos);
            if (org.liquidphase.filling.FillingHelper.getFilling(frostedState).isFrosted()) {
                // 霜冰推进用原版 FrostedIce 方块当 tick key，与宿主自己的计划刻分槽（D7）。
                org.liquidphase.filling.FillingHelper.frostedScheduledTick(level, pos, frostedState, level.getRandom());
                ci.cancel();
            }
            return;
        }
        int extra = FillingExtras.get(level, pos);
        if (!FillingExtra.isScheduledTickComponent(extra)) {
            return;
        }
        net.minecraft.world.level.block.Block key = org.liquidphase.scheduledtick.ScheduledTickComponents.tickKey(extra);
        if (key == null || key != type) {
            return;
        }
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            // 条目还在但方块没了：清掉，避免僵尸刻。
            FillingExtras.set(level, pos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
            return;
        }
        org.liquidphase.scheduledtick.ScheduledTickComponents.tick(level, pos, state, extra);
        ci.cancel();
    }
}
