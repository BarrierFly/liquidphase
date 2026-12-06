package org.liquidphase.mixin;

import net.minecraft.world.level.block.PointedDripstoneBlock;
import net.minecraft.world.level.material.Fluid;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 滴石：填充按 EMPTY 处理，保留原维度回落（D14）。 */
@Mixin(PointedDripstoneBlock.class)
public abstract class PointedDripstoneBlockMixin {

    //? if 1.21.11 || 26.3 {
    @Redirect(
        method = "getDripParticle",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/Fluid;isSame(Lnet/minecraft/world/level/material/Fluid;)Z"))
    private static boolean liquidphase$phaseAsEmpty(Fluid fluid, Fluid other) {
        return FillingFluids.isFilling(fluid) || fluid.isSame(other);
    }
    //?} else {
    /*@Redirect(
        method = "getDripFluid",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/Fluid;isSame(Lnet/minecraft/world/level/material/Fluid;)Z"))
    private static boolean liquidphase$phaseAsEmpty(Fluid fluid, Fluid other) {
        return FillingFluids.isFilling(fluid) || fluid.isSame(other);
    }
     *///?}
}