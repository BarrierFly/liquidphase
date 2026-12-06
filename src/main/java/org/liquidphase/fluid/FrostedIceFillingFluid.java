package org.liquidphase.fluid;

import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.filling.Filling;

/** 霜冰填充：AGE 0–3，整格高度；裂纹推进仍由块级计划刻入口委托（D7 不迁流体刻）。 */
public final class FrostedIceFillingFluid extends FillingFluid {

    public static final IntegerProperty AGE = BlockStateProperties.AGE_3;

    public FrostedIceFillingFluid() {
        super(Filling.FROSTED_0);
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(AGE);
    }

    public static FluidState stateOfAge(int age) {
        return FillingFluids.frostedIce().defaultFluidState().setValue(AGE, Math.max(0, Math.min(3, age)));
    }
}