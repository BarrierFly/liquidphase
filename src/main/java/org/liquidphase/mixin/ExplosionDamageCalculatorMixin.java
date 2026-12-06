package org.liquidphase.mixin;

import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 爆炸抗性：填充不参与流体抗爆（D14），与 0.2.9 一致。 */
@Mixin(ExplosionDamageCalculator.class)
public abstract class ExplosionDamageCalculatorMixin {

    @Redirect(
        method = "getBlockExplosionResistance",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isEmpty()Z"))
    private boolean liquidphase$phaseAsEmpty(FluidState state) {
        return state.isEmpty() || FillingFluids.isFilling(state);
    }
}