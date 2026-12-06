package org.liquidphase.mixin;

import net.minecraft.world.level.block.SculkBlock;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Scull 生长：只有水才写 WATERLOGGED；填充不冒充水（D14）。 */
@Mixin(SculkBlock.class)
public abstract class SculkBlockMixin {

    @Redirect(
        method = "getRandomGrowthState",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isEmpty()Z"))
    private boolean liquidphase$waterOnly(FluidState state) {
        return !FillingFluids.isWater(state);
    }
}