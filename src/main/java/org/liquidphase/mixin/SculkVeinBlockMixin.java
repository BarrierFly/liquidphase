package org.liquidphase.mixin;

import net.minecraft.world.level.block.SculkVeinBlock;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Scull 脉络放电：只有水才留下水方块；填充按空处理（D14 的水专用点）。 */
@Mixin(SculkVeinBlock.class)
public abstract class SculkVeinBlockMixin {

    @Redirect(
        method = "onDischarged",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isEmpty()Z"))
    private boolean liquidphase$waterOnly(FluidState state) {
        return !FillingFluids.isWater(state);
    }
}