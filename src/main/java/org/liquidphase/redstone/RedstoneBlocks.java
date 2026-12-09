package org.liquidphase.redstone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
//? if 26.3 {
/*import net.minecraft.world.level.block.RedstoneWireBlock;
 *///?} else {
import net.minecraft.world.level.block.RedStoneWireBlock;
//?}
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;

/**
 * 红石填充（方案 C）：宿主方块上的旁路条目 {@code kind=REDSTONE, power=0..15}。
 * <p>
 * 功率**不占方块状态**：{@code filling} 只有 8 个材料类别。凡是要用功率的入口
 * （{@code getSignal} / {@code getDirectSignal} / 邻居重算）都带坐标，从
 * {@link FillingExtras} 读。
 * <ul>
 *   <li>输出（{@code getSignal}）：镜像原版红石线（DOWN 不输出），被宿主覆盖的面不输出。</li>
 *   <li>接收：相邻红石线/红石填充宿主按"线规则"直读功率（-1 衰减），其他信号源经
 *       {@code level.getSignal} 指向暴露面时供电；邻居变化 → 立即重算。</li>
 *   <li>破坏保留：破坏含红石填充的宿主 → 掉宿主战利品；红石线能存活时留在原格，否则掉红石粉。</li>
 * </ul>
 * <b>0.2.7</b>：写表后的邻居通知统一由 {@code FillingNotifications} 按"原版一次 setBlock"口径发出
 * （放置 = {@code onPlace} + 形状；功率变化 = 形状 + 本格与 6 邻居；拆除 = 移除路径），
 * 本类不再自己调 {@code updateNeighborsAt}。
 */
public final class RedstoneBlocks {

    /**
     * 精确功率写入（指令 / 容器流体入口）期间，抑制本格的功率回算。
     * <p>
     * 写表后的邻居扇出会绕回本格（{@code updateNeighborsAt(pos.relative(d))} 的六个方向里
     * 总有一个重新通知 pos），本格的 {@code neighborChanged} 于是按周围电源重算，把调用方
     * 明确给定的功率覆盖成 0。用户在指令里给的功率不是物理推导值，原版也没有"给定功率"
     * 的对应路径，所以这次同步扇出必须跳过本格回算。
     * <p>
     * 抑制只覆盖 {@link #setRedstoneFillingExact} 内部的这一次同步调用；之后任何真实的
     * 邻居变化仍走 {@link #neighborChanged} → {@link #updatePower}，普通物理路径不变。
     */
    private static final ThreadLocal<BlockPos> EXACT_WRITE = new ThreadLocal<>();

    private RedstoneBlocks() {
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    /** {@return 该格是否含红石填充} */
    public static boolean hasRedstone(BlockGetter level, BlockPos pos) {
        return FillingExtra.isRedstone(FillingExtras.get(level, pos));
    }

    /** {@return 红石填充功率 0–15；非红石填充返回 0} */
    public static int getPower(BlockGetter level, BlockPos pos) {
        int extra = FillingExtras.get(level, pos);
        return FillingExtra.isRedstone(extra) ? FillingExtra.power(extra) : 0;
    }

    /** {@return 该状态是否是原版红石线} */
    public static boolean isWire(BlockState state) {
        //? if 26.3 {
        /*return state.getBlock() instanceof RedstoneWireBlock;
         *///?} else {
        return state.getBlock() instanceof RedStoneWireBlock;
        //?}
    }

    /**
     * {@return 宿主在该方向是否露出红石填充}
     * <p>
     * 用宿主轮廓（{@code filling=none} 的兄弟状态）判断"面是否被固体填充挡住"；
     * 红石填充本身不加碰撞，所以不能直接用含填充状态的碰撞形状。
     */
    public static boolean exposed(BlockState state, Direction direction) {
        VoxelShape host = hostOutline(state);
        return !Block.isFaceFull(host, direction);
    }

    /** {@return 宿主轮廓（{@code filling=none} 的兄弟状态）} */
    public static VoxelShape hostOutline(BlockState state) {
        BlockState host = FillingHelper.withFilling(state, Filling.NONE);
        VoxelShape shape = host.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
        if (shape == null || shape.isEmpty()) {
            VoxelShape visual = host.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, CollisionContext.empty());
            if (visual != null && !visual.isEmpty()) {
                shape = visual;
            }
        }
        return shape == null ? net.minecraft.world.phys.shapes.Shapes.empty() : shape;
    }

    // ------------------------------------------------------------------
    // 输出（由状态级 mixin 委托到这里）
    // ------------------------------------------------------------------

    public static int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        if (direction == Direction.DOWN || !exposed(state, direction.getOpposite())) {
            return 0;
        }
        int power = getPower(level, pos);
        if (power <= 0) {
            return 0;
        }
        // 红石线互相之间每格 -1（原版规则）。direction 是"接收方 → 本方块"的方向
        //（对齐 SignalGetter.getSignal 的语义），所以接收方在 direction.getOpposite()。
        // 只有接收方是原版红石线时才衰减，灯/活塞/比较器等元件读到的仍是满功率。
        if (isWire(level.getBlockState(pos.relative(direction.getOpposite())))) {
            return power - 1;
        }
        return power;
    }

    public static int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        // 红石线是弱信号源；含红石填充的宿主同型。
        return 0;
    }

    // ------------------------------------------------------------------
    // 供电重算（邻居变化即时结算，与原版红石线一致）
    // ------------------------------------------------------------------

    /**
     * 邻居变化 → 立即重算本格功率。
     * <p>
     * 与原版 {@code DefaultRedstoneWireEvaluator.updatePowerStrength} 同一手法：
     * 只有功率真的变了才写回；写回的通知（形状 + 本格与 6 邻居）由 {@code FillingExtras.set}
     * 的统一出口发出，于是递归自然终止。（原版的 {@code setBlock(..., 2)} 之后也是同样的
     * 6 邻居扇出，所以这里不需要额外调用。）
     */
    public static void neighborChanged(Level level, BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel serverLevel) {
            updatePower(serverLevel, pos, state);
        }
    }

    /** 立即结算：返回功率是否变化过。 */
    public static boolean updatePower(ServerLevel level, BlockPos pos, BlockState state) {
        if (pos.equals(EXACT_WRITE.get())) {
            // 正在执行 /liquidphase set 或容器流体写入的精确功率，不让回环扇出覆盖参数。
            return false;
        }
        int extra = FillingExtras.get(level, pos);
        if (!FillingExtra.isRedstone(extra)) {
            return false;
        }
        int newPower = computeTargetPower(level, pos, state);
        if (newPower == FillingExtra.power(extra)) {
            return false;
        }
        FillingExtras.set(level, pos, FillingExtra.withPower(extra, newPower));
        return true;
    }

    public static void tick(ServerLevel level, BlockPos pos, BlockState state) {
        updatePower(level, pos, state);
    }

    private static int computeTargetPower(ServerLevel level, BlockPos pos, BlockState state) {
        int power = 0;
        for (Direction direction : Direction.values()) {
            BlockPos neighbourPos = pos.relative(direction);
            BlockState neighbour = level.getBlockState(neighbourPos);
            if (!exposed(state, direction)) {
                // 被宿主覆盖的面既不接收也不输出。
                continue;
            }
            if (isWire(neighbour)) {
                // 线→线直读，-1 衰减（原版规则）。
                power = Math.max(power, neighbour.getValue(BlockStateProperties.POWER) - 1);
            } else if (FillingExtra.isRedstone(FillingExtras.get(level, neighbourPos))) {
                power = Math.max(power, getPower(level, neighbourPos) - 1);
            } else {
                // 原版电源/元件指向暴露面时供电。
                power = Math.max(power, level.getSignal(neighbourPos, direction));
            }
        }
        return Math.max(0, power);
    }

    // ------------------------------------------------------------------
    // 生成与破坏
    // ------------------------------------------------------------------

    /**
     * 把该格写成含红石填充的宿主（**新放置**路径：红石粉点相容宿主）。
     * <p>
     * 方块本身不变，只写旁路条目；初始功率一律为 0——与"单独放置一根红石粉"一致，
     * 落地后立即按邻居重算出真实功率（原版 {@code onPlace → updatePowerStrength}）。
     * 写入条目时宿主状态剥掉材料填充相与含水标志（0.2.3 清含水：一格只表达一个被含的填充，
     * 熔岩填充被红石粉覆盖时清回 none，含水宿主上的水一并清掉）。
     * <p>
     * 对比：**吸收**路径（把相容宿主放进红石线格）初始功率沿用原线
     * （{@code BlockItemMixin} / {@code FallingBlockIntoWireMixin}）。
     */
    public static boolean setRedstoneFilling(LevelAccessor level, BlockPos pos, BlockState state) {
        if (!FillingHelper.hasFillingProperty(state)) {
            return false;
        }
        BlockState stripped = FillingHelper.withoutFillingAndWater(state);
        if (stripped != state) {
            level.setBlock(pos, stripped, Block.UPDATE_ALL);
        }
        // 方块状态没变时 onPlace 不会触发：这次写表本身就是"放置"，统一出口会发原版
        // setBlock(..., 11) 的两条通道；随后那次 updatePower 各自成一次写入。
        FillingExtras.set(level, pos, FillingExtra.redstone(0));
        if (level instanceof ServerLevel serverLevel) {
            updatePower(serverLevel, pos, serverLevel.getBlockState(pos));
        }
        return true;
    }

    /**
     * 吸收红石线：初始功率沿用原线（{@code power}），随后立即按邻居重算。
     * <p>
     * 落位的宿主状态若带含水标志（如带水下落的相容宿主落进线格），先剥掉水（清含水）——
     * 条目本身就是一个被含的填充，水不能同时留在格内。
     * <p>
     * 这条路径发生在"宿主刚被写进线格"之后：那次 {@code setBlock} 已经发过邻居变化与形状更新，
     * 所以条目写入只发计划刻元件/红石填充特有的部分（这里红石填充没有额外通道，功率重算独立成一次写入）。
     */
    public static boolean setRedstoneFillingExact(LevelAccessor level, BlockPos pos, BlockState state, int power) {
        if (!FillingHelper.hasFillingProperty(state)) {
            return false;
        }
        BlockState stripped = FillingHelper.withoutFillingAndWater(state);
        if (stripped != state) {
            // 先让这次 setBlock 走完 onPlace 的常规重算，再把精确功率写回覆盖它。
            level.setBlock(pos, stripped, Block.UPDATE_ALL);
        }
        FillingExtras.set(level, pos, FillingExtra.redstone(power), FillingExtras.Notify.NONE);
        if (level instanceof ServerLevel serverLevel) {
            BlockPos previous = EXACT_WRITE.get();
            EXACT_WRITE.set(pos.immutable());
            try {
                org.liquidphase.filling.FillingNotifications.redstoneExactChanged(serverLevel, pos);
            } finally {
                if (previous == null) {
                    EXACT_WRITE.remove();
                } else {
                    EXACT_WRITE.set(previous);
                }
            }
        }
        return true;
    }

    public static void setRedstoneFilling(LevelAccessor level, BlockPos pos, int power) {
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
            && state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
            level.setBlock(pos, state.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false), Block.UPDATE_ALL);
        }
        FillingExtras.set(level, pos, FillingExtra.redstone(power), FillingExtras.Notify.INSIDE_BLOCK_WRITE);
        if (level instanceof ServerLevel serverLevel) {
            updatePower(serverLevel, pos, serverLevel.getBlockState(pos));
        }
    }

    /** 自检用：按本格状态现算目标功率（不写表）。 */
    public static int computeTargetPowerForTest(ServerLevel level, BlockPos pos) {
        return computeTargetPower(level, pos, level.getBlockState(pos));
    }

    /**
     * 直接挖红石填充（D8）：掉红石粉、填充清空、宿主保留。
     * <p>
     * 与计划刻元件同口径：创造模式不掉落（原版 {@code destroyBlock} 里 {@code preventsBlockDrops()} 直接返回）；
     * 红石粉没有"需要正确工具"约束（原版 {@code redstone_wire} 掉落恒可用）。
     */
    public static void mineRedstoneFilling(ServerLevel level, BlockPos pos, BlockState state, Player player) {
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        //? if 1.19.4 || 1.20.1 || 1.21.1 {
        /*if (player != null && player.isCreative()) {
            return;
        }
         *///?} else {
        if (player != null && player.preventsBlockDrops()) {
            return;
        }
        //?}
        Block.popResource(level, pos, new ItemStack(Items.REDSTONE));
    }
    /** {@return 对应功率的原版红石线状态；能否留在原格由 {@code canSurvive} 判定。 */
    public static BlockState wireState(int power) {
        return Blocks.REDSTONE_WIRE.defaultBlockState()
            .setValue(BlockStateProperties.POWER, power);
    }
}
