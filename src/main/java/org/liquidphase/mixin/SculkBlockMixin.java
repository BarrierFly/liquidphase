package org.liquidphase.mixin;

import net.minecraft.world.level.block.SculkBlock;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Sculk 生长：填充按空处理；水/熔岩/第三方流体保持原判（D14）。 */
@Mixin(SculkBlock.class)
public abstract class SculkBlockMixin {

    @Redirect(
        method = "getRandomGrowthState",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isEmpty()Z"))
    private boolean liquidphase$phaseAsEmpty(FluidState state) {
        return state.isEmpty() || FillingFluids.isFilling(state);
    }
}