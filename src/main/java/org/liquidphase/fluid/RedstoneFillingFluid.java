package org.liquidphase.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.filling.Filling;

/** 红石填充：只带 POWER（0–15）一个属性，高度按红石线的一像素档。 */
public final class RedstoneFillingFluid extends FillingFluid {

    public static final IntegerProperty POWER = BlockStateProperties.POWER;

    public RedstoneFillingFluid() {
        super(Filling.NONE);
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(POWER);
    }

    @Override
    protected float height(FluidState state) {
        return 1.0F / 16.0F;
    }

    @Override
    public boolean isWashable() {
        return true;
    }

    @Override
    public Item itemForm() {
        return Items.REDSTONE;
    }
}