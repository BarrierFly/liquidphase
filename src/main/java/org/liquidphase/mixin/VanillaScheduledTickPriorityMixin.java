package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DiodeBlock.class)
public abstract class VanillaScheduledTickPriorityMixin {

    /**
     * 补上"正前方是朝向不同的填充态中继器/比较器"这一分支。
     * <p>
     * 不复用 {@code ScheduledTickComponents.shouldPrioritize}：那里以条目自身的 facing 推正前方，
     * 而原版二极管的正前方由宿主方块的 FACING 决定（{@code pos} 是二极管自身）。
     */
    @Inject(method = "shouldPrioritize", at = @At("HEAD"), cancellable = true)
    private void liquidphase$shouldPrioritize(BlockGetter level, BlockPos pos, BlockState state,
                                              CallbackInfoReturnable<Boolean> cir) {
        Direction front = state.getValue(HorizontalDirectionalBlock.FACING).getOpposite();
        BlockPos frontPos = pos.relative(front);
        int frontExtra = FillingExtras.get(level, frontPos);
        FillingExtra.Kind kind = FillingExtra.kind(frontExtra);
        if ((kind == FillingExtra.Kind.REPEATER || kind == FillingExtra.Kind.COMPARATOR)
            && FillingExtra.facing(frontExtra) != front) {
            cir.setReturnValue(true);
        }
    }
}
