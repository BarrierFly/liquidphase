package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.element.ElementBlocks;
import org.liquidphase.phase.PhaseExtra;
import org.liquidphase.phase.PhaseExtras;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DiodeBlock.class)
public abstract class VanillaElementPriorityMixin {

    @Inject(method = "shouldPrioritize", at = @At("HEAD"), cancellable = true)
    private void liquidphase$shouldPrioritize(BlockGetter level, BlockPos pos, BlockState state,
                                              CallbackInfoReturnable<Boolean> cir) {
        int extra = PhaseExtras.get(level, pos);
        if (!PhaseExtra.isEmpty(extra) && level instanceof Level mutableLevel) {
            cir.setReturnValue(ElementBlocks.shouldPrioritize(mutableLevel, pos, extra));
        }
    }
}
