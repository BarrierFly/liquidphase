package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** B6：vanilla 读取方复用 ScheduledTickComponents 的泛化 controlInput。 */
//? if 1.19.4 {
/*@Mixin(DiodeBlock.class)
public abstract class VanillaScheduledTickSignalMixin {

    @Inject(method = "getAlternateSignalAt", at = @At("HEAD"), cancellable = true)
    private void liquidphase$alternateSignal(LevelReader level, BlockPos pos, Direction side,
                                             CallbackInfoReturnable<Integer> cir) {
        boolean diodesOnly = (Object) this instanceof RepeaterBlock;
        // 原版首参是被读取的源格；旁路条目就在源格本身。
        if (!FillingExtra.isEmpty(FillingExtras.get(level, pos))) {
            // controlInput 的 pos 是读取方（计划刻元件宿主）格，这里从源格回退一格。
            BlockPos reader = pos.relative(side.getOpposite());
            cir.setReturnValue(liquidphase$controlInput(level, reader, side, diodesOnly));
        }
    }

    private static int liquidphase$controlInput(BlockGetter level, BlockPos reader, Direction side,
                                                boolean diodesOnly) {
        return level instanceof Level mutableLevel
            ? ScheduledTickComponentsControlInputAccessor.liquidphase$controlInput(mutableLevel, reader,
                level.getBlockState(reader), side, diodesOnly) : 0;
    }
}
 *///?} else {
@Mixin(targets = "net.minecraft.world.level.SignalGetter")
public interface VanillaScheduledTickSignalMixin {

    @Inject(method = "getControlInputSignal", at = @At("HEAD"), cancellable = true)
    private void liquidphase$controlInput(BlockPos pos, Direction side, boolean diodesOnly,
                                          CallbackInfoReturnable<Integer> cir) {
        BlockGetter level = (BlockGetter) (Object) this;
        // 原版首参是被读取的源格；旁路条目就在源格本身。
        if (FillingExtra.isEmpty(FillingExtras.get(level, pos))) {
            return;
        }
        // controlInput 的 pos 是读取方（计划刻元件宿主）格，这里从源格回退一格。
        BlockPos reader = pos.relative(side.getOpposite());
        cir.setReturnValue(liquidphase$controlInput(level, reader, side, diodesOnly));
    }

    private static int liquidphase$controlInput(BlockGetter level, BlockPos reader, Direction side,
                                                boolean diodesOnly) {
        return level instanceof Level mutableLevel
            ? ScheduledTickComponentsControlInputAccessor.liquidphase$controlInput(mutableLevel, reader,
                level.getBlockState(reader), side, diodesOnly) : 0;
    }
}
//?}
