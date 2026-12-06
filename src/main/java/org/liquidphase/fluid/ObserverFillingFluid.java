package org.liquidphase.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.filling.Filling;

/** 侦测器填充：六朝向、供电；整格高度。 */
public final class ObserverFillingFluid extends FillingFluid {

    public static final net.minecraft.world.level.block.state.properties.EnumProperty<net.minecraft.core.Direction>
        FACING = BlockStateProperties.FACING;
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty POWERED = BlockStateProperties.POWERED;

    public ObserverFillingFluid() {
        super(Filling.NONE);
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(FACING, POWERED);
    }

    @Override
    public boolean isWashable() {
        return true;
    }

    @Override
    public Item itemForm() {
        return Items.OBSERVER;
    }
}