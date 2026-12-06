package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** 睡莲上方：填充按空处理，水/熔岩/第三方流体保持原判（D14）。 */
//? if 26.3 {
/*@Mixin(net.minecraft.world.level.block.LilyPadBlock.class)
*///?} else {
@Mixin(net.minecraft.world.level.block.WaterlilyBlock.class)
//?}
public abstract class WaterlilyBlockMixin {

    @Redirect(
        method = "mayPlaceOn",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/BlockGetter;getFluidState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/material/FluidState;",
            ordinal = 1))
    private FluidState liquidphase$aboveFillingIsEmpty(BlockGetter level, BlockPos pos) {
        FluidState state = level.getFluidState(pos);
        return FillingFluids.isFilling(state) ? Fluids.EMPTY.defaultFluidState() : state;
    }
}