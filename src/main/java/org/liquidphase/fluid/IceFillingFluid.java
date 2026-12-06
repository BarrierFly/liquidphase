package org.liquidphase.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingHelper;

/** 冰填充：单一状态，整格高度；融化仍由块级随机刻入口委托。 */
public final class IceFillingFluid extends FillingFluid {

    public IceFillingFluid() {
        super(Filling.ICE);
    }

    //? if 1.21.10 || 1.21.11 || 26.3 {
    @Override
    protected void randomTick(ServerLevel level, BlockPos pos, net.minecraft.world.level.material.FluidState state,
                              RandomSource random) {
        FillingHelper.iceRandomTick(level, pos, level.getBlockState(pos), random);
    }
    //?} else {
    /*@Override
    protected void randomTick(net.minecraft.world.level.Level level, BlockPos pos,
                              net.minecraft.world.level.material.FluidState state, RandomSource random) {
        if (level instanceof ServerLevel serverLevel) {
            FillingHelper.iceRandomTick(serverLevel, pos, serverLevel.getBlockState(pos), random);
        }
    }
     *///?}
}