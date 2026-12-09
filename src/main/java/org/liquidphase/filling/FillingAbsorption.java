package org.liquidphase.filling;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FrostedIceBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * 填充材料的物品↔方块映射（规划 §3.0.2 放置吸收）与"填充材料格"的唯一口径。
 * <p>
 * 拿填充材料物品指向可 log 方块 → 填充写入该格；拿可 log 方块指向填充材料方块本体 → 填充被吸收。
 * <p>
 * <b>0.2.6：填充种类不再由各调用点手写分支</b>。以前"这一格装着什么"在
 * {@code BlockItemMixin}、{@code FillingPlacementMixin}、{@code FallingBlockIntoWireMixin}、
 * {@code FillingCellReplaceMixin} 里各写一份 {@code wire / material / scheduled-tick component} 三分支，
 * 结果是计划刻元件（中继器/比较器/侦测器）被逐个调用点打补丁，任何一处漏改就少一条组装路径。
 * 现在统一到 {@link Cell} + {@link #cellOf(BlockState)}：判定与门控只有
 * {@link #cellOf(BlockState)} + {@link #canAbsorbCell}；写入由 {@link AbsorptionWrite#writeHost}
 * （吸收）/ {@link AbsorptionWrite#synthesize}（合成）与 {@link FillingHelper#fillWithFilling}、
 * {@link org.liquidphase.redstone.RedstoneBlocks#setRedstoneFilling}（物品直写）负责。
 */
public final class FillingAbsorption {

    private FillingAbsorption() {
    }

    /**
     * 填充材料格的四种内容。
     * <ul>
     *   <li>{@code MATERIAL}：冰/霜冰/黑曜石（占 {@link Filling} 取值）；</li>
     *   <li>{@code LAVA}：熔岩源（流体形态，占 {@link Filling#LAVA}）；</li>
     *   <li>{@code REDSTONE}：原版红石线（不占 {@code filling}，写在旁路表）；</li>
     *   <li>{@code SCHEDULED_TICK}：真实中继器/比较器/侦测器方块（不占 {@code filling}，写在旁路表）。</li>
     * </ul>
     */
    public enum CellKind {
        MATERIAL,
        LAVA,
        REDSTONE,
        SCHEDULED_TICK
    }

    /**
     * 一格"填充材料格"的内容。
     *
     * @param kind    种类
     * @param filling 该格贡献的填充相（{@code REDSTONE}/{@code SCHEDULED_TICK} 为 {@link Filling#NONE}）
     * @param scheduledTick 该格贡献的计划刻元件条目（仅 {@code SCHEDULED_TICK} 非空，其余为 {@link FillingExtra#EMPTY}）
     */
    public record Cell(CellKind kind, Filling filling, int scheduledTick) {

        public boolean isMaterial() {
            return this.kind == CellKind.MATERIAL;
        }

        public boolean isLava() {
            return this.kind == CellKind.LAVA;
        }

        public boolean isRedstone() {
            return this.kind == CellKind.REDSTONE;
        }

        public boolean isScheduledTickComponent() {
            return this.kind == CellKind.SCHEDULED_TICK;
        }
    }

    /** {@return 填充材料物品的 BlockItem 对应写入的填充；非填充材料返回 null} */
    public static Filling fillingOfItem(Block block) {
        if (block == Blocks.ICE) {
            return Filling.ICE;
        }
        if (block instanceof FrostedIceBlock) {
            return Filling.FROSTED_0;
        }
        if (block == Blocks.OBSIDIAN) {
            return Filling.OBSIDIAN;
        }
        return null;
    }

    /** {@return 真实填充材料方块状态对应被吸收的填充；非填充材料方块返回 null} */
    public static Filling fillingOfBlock(BlockState state) {
        Block block = state.getBlock();
        if (block == Blocks.ICE) {
            return Filling.ICE;
        }
        if (block == Blocks.FROSTED_ICE) {
            int age = state.hasProperty(BlockStateProperties.AGE_3) ? state.getValue(BlockStateProperties.AGE_3) : 0;
            return Filling.frosted(age);
        }
        if (block == Blocks.OBSIDIAN) {
            return Filling.OBSIDIAN;
        }
        return null;
    }

    /** {@return 该状态是否是熔岩源（流动熔岩不算）} */
    public static boolean isLavaSource(BlockState state) {
        FluidState fluid = state.getFluidState();
        return fluid.is(Fluids.LAVA) && fluid.isSource();
    }

    /**
     * {@return 该格作为"填充材料格"贡献的内容；不是填充材料格返回 {@code null}}
     * <p>
     * <b>唯一判定源</b>：接受层（{@code FillingCellReplaceMixin}）、交互层
     * （{@code BlockItemMixin}）、改写层（{@code FillingPlacementMixin}）、下落方块
     * （{@code FallingBlockIntoWireMixin}）判定一律走这里；新增填充种类的判定只改这一处。
     * 写入不在本类，见 {@link #canAbsorbCell} 的说明。
     * <p>
     * 顺序有意义：材料/线/计划刻元件都是"方块形态"，熔岩源是"流体形态"，放最后以免
     * 被同时带流体的宿主抢先判定。
     */
    public static Cell cellOf(BlockState state) {
        Filling material = fillingOfBlock(state);
        if (material != null) {
            return new Cell(CellKind.MATERIAL, material, FillingExtra.EMPTY);
        }
        if (state.is(Blocks.REDSTONE_WIRE)) {
            return new Cell(CellKind.REDSTONE, Filling.NONE, FillingExtra.EMPTY);
        }
        int scheduledTick = org.liquidphase.scheduledtick.ScheduledTickComponents.extraOfBlock(state);
        if (!FillingExtra.isEmpty(scheduledTick)) {
            return new Cell(CellKind.SCHEDULED_TICK, Filling.NONE, scheduledTick);
        }
        if (!(state.getBlock() instanceof FillingCapable) && isLavaSource(state)) {
            return new Cell(CellKind.LAVA, Filling.LAVA, FillingExtra.EMPTY);
        }
        return null;
    }

    /**
     * {@return 该宿主格现在能否吸收 {@code cell} 的内容}（<b>唯一门控选择源</b>）
     * <p>
     * 判定/门控只有 {@link #cellOf(BlockState)} + 本方法；写入不在本类，吸收走
     * {@link AbsorptionWrite#writeHost}、合成走 {@link AbsorptionWrite#synthesize}，
     * 物品直写走 {@link FillingHelper#fillWithFilling} /
     * {@link org.liquidphase.redstone.RedstoneBlocks#setRedstoneFilling}。
     * <p>
     * 材料/熔岩走 {@link FillingHelper#canAcceptFilling}（现有填充相可替换性），
     * 红石/计划刻元件走 {@link FillingHelper#canAcceptExtra}（条目为空 + 填充相为 none 或熔岩）。
     * 0.2.6 之前这套"哪种格子用哪条门控"在四个调用点各写一遍，这就是"新加一种填充
     * 只对某几个路径生效"的来源。
     */
    public static boolean canAbsorbCell(net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                        BlockState host, Cell cell) {
        if (cell == null) {
            return false;
        }
        return switch (cell.kind()) {
            case MATERIAL, LAVA -> FillingHelper.canAcceptFilling(host, level, pos, cell.filling());
            case REDSTONE, SCHEDULED_TICK -> FillingHelper.canAcceptExtra(level, pos, host);
        };
    }

    /**
     * {@return 手持物品对应的填充相；非填充相材料返回 null}
     * <p>
     * 填充相材料的物品形态 → 填充的唯一映射（0.1.17 起供接受层/改写层共用作门控入参，
     * 防止两处各写一份"物品 → 填充"映射造成漂移）：红石粉 → {@code redstone_15}
     * （接受判定与功率无关，实际功率由写入路径决定）；其余走 {@link #fillingOfItem}。
     */
    public static Filling fillingOfItem(ItemStack stack) {
        if (!(stack.getItem() instanceof BlockItem item)) {
            return null;
        }
        return fillingOfItem(item.getBlock());
    }
}
