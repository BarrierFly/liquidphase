package org.liquidphase.mixin.client;

import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.FillingHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 材料填充**状态变化**的区块重画门（0.3.0 补）。
 * <p>
 * {@code ModelManager.requiresRender(old, new)} 是区块重画的唯一模型组门控：同一宿主的
 * 所有 {@code filling} 状态共用一个 model group（方案 C 的 blockstate 不引用 filling），
 * 且 {@code BlockState.getFluidState()} 不随材料填充变化，所以 filling-only 的状态变化
 * 会被判成"不需要重画"，唯一的调用方 {@code LevelRenderer.setBlockDirty(pos, old, new)}
 * （26.3 是 {@code LevelExtractor}）于是静默失效。
 * <p>
 * 旁路表条目（红石/计划刻元件）的写入不伴随状态变化、走的是 {@code setSectionDirtyWithNeighbors}
 * （见 {@code FillingExtraClientSync.markDirty}），不经过这里；材料填充（冰/霜冰/黑曜石）
 * 则是真实状态变化，正是本注入要兜住的部分。强制返回 {@code true} 只会多触发重建，不会
 * 改变原版剔除/渲染语义。
 * <p>
 * 目标方法在 1.19.4–26.3 的类名/方法名/描述符完全一致（26.3 只改了调用方
 * {@code LevelRenderer → LevelExtractor}，没有改 {@code ModelManager.requiresRender}），
 * 因此不需要 stonecutter 分支。与 {@code FillingLoaderMixin} 挂的是不同方法，可共存。
 */
@Mixin(net.minecraft.client.resources.model.ModelManager.class)
public abstract class FillingRequiresRenderMixin {

    @Inject(method = "requiresRender", at = @At("RETURN"), cancellable = true)
    private void liquidphase$fillingChanged(BlockState old, BlockState neu,
                                            CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && FillingHelper.getFilling(old) != FillingHelper.getFilling(neu)) {
            cir.setReturnValue(true);
        }
    }
}