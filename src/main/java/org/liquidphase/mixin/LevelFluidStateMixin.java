package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 坐标入口：{@code Level.getFluidState(pos)} 在原版结果为空时，依次查旁路表与材料填充。
 * <p>
 * 原版结果优先（水、熔岩或第三方流体），其次旁路表，最后材料填充；开关关闭时直接返回原版。
 * 不在注入处理器里调用 {@code level.getFluidState(pos)}，避免递归。
 */
@Mixin(Level.class)
public abstract class LevelFluidStateMixin {

    @Inject(method = "getFluidState", at = @At("RETURN"), cancellable = true)
    private void liquidphase$fillingFluidState(BlockPos pos, CallbackInfoReturnable<FluidState> cir) {
        if (!FillingFluids.isExposed()) {
            return;
        }
        Level level = (Level) (Object) this;
        FluidState vanilla = cir.getReturnValue();
        FluidState resolved = FillingFluids.resolve(level, pos, vanilla);
        if (resolved != vanilla) {
            cir.setReturnValue(resolved);
        }
    }
}