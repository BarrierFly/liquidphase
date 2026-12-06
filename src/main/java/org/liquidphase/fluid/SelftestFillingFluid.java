package org.liquidphase.fluid;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.filling.Filling;

/**
 * 只在 {@code -Dliquidphase.selftest=true} 的服务端注册的示例流体：
 * 用它验证“新增一种填充只需登记一次”的扩展契约（3.10 情形 A 的登记步骤），
 * 与正式玩法隔绝。参数故意取 5 bit（0–31），超出当前旁路表 4 bit 的功率容量。
 */
public final class SelftestFillingFluid extends FillingFluid {

    public static final IntegerProperty LEVEL = IntegerProperty.create("level", 0, 31);

    public SelftestFillingFluid() {
        super(Filling.NONE);
    }

    @Override
    protected void createFluidStateDefinition(StateDefinition.Builder<Fluid, FluidState> builder) {
        super.createFluidStateDefinition(builder);
        builder.add(LEVEL);
    }

    @Override
    protected BlockState createLegacyBlock(FluidState state) {
        return Blocks.STONE.defaultBlockState();
    }

    @Override
    public Item itemForm() {
        return Items.STONE;
    }
}