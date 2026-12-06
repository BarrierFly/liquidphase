package org.liquidphase.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.filling.Filling;

/** 比较器填充：朝向、比较模式、供电、输出强度（0–15）。 */
public final class ComparatorFillingFluid extends FillingFluid {

    public static final net.minecraft.world.level.block.state.properties.EnumProperty<net.minecraft.core.Direction>
        FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final net.minecraft.world.level.block.state.properties.EnumProperty<
        net.minecraft.world.level.block.state.properties.ComparatorMode> MODE = BlockStateProperties.MODE_COMPARATOR;
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final IntegerProperty OUTPUT = IntegerProperty.create("output", 0, 15);

    public ComparatorFillingFluid() {
        super(Filling.NONE);
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(FACING, MODE, POWERED, OUTPUT);
    }

    @Override
    protected float height(FluidState state) {
        return 2.0F / 16.0F;
    }

    @Override
    public boolean isWashable() {
        return true;
    }

    @Override
    public Item itemForm() {
        return Items.COMPARATOR;
    }
}