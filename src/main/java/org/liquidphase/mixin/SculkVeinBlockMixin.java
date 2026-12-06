package org.liquidphase.mixin;

import net.minecraft.world.level.block.SculkVeinBlock;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Sculk 脉络放电：填充按空处理；水/熔岩/第三方流体保持原判（D14）。 */
@Mixin(SculkVeinBlock.class)
public abstract class SculkVeinBlockMixin {

    @Redirect(
        method = "onDischarged",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isEmpty()Z"))
    private boolean liquidphase$phaseAsEmpty(FluidState state) {
        return state.isEmpty() || FillingFluids.isFilling(state);
    }
}