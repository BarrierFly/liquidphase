package org.liquidphase.fluid;

import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.scheduledtick.ScheduledTickComponents;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;

/** 中继器填充：朝向、延迟（1–4）、锁存、供电；高度按中继器两像素档。 */
public final class RepeaterFillingFluid extends FillingFluid {

    public static final net.minecraft.world.level.block.state.properties.EnumProperty<net.minecraft.core.Direction>
        FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final net.minecraft.world.level.block.state.properties.IntegerProperty DELAY = BlockStateProperties.DELAY;
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty LOCKED = BlockStateProperties.LOCKED;
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty POWERED = BlockStateProperties.POWERED;

    public RepeaterFillingFluid() {
        super(Filling.NONE);
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(FACING, DELAY, LOCKED, POWERED);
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
        return Items.REPEATER;
    }

    @Override
    protected void animateTick(Level level, BlockPos pos, FluidState state, RandomSource random) {
        int extra = FillingFluids.extraOf(state);
        ScheduledTickComponents.animateTick(level.getBlockState(pos), level, pos, random, extra);
    }
}