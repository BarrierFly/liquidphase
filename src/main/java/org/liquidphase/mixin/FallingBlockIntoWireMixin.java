package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.DirectionalPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.FillingAbsorption;
import org.liquidphase.filling.FillingCapable;
import org.liquidphase.filling.PistonFillingOps;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 下落方块落位（{@code FallingBlockEntity.tick()}）落进"填充材料格"的放行判定（吸收见改写层）。
 * 填充材料格口径是 {@link FillingAbsorption#cellOf} 一份判定（冰/霜冰/黑曜石、红石线、
 * 真实计划刻元件方块、熔岩源全在内）。
 * <p>
 * <b>这条路径为什么单独处理</b>：下落方块落位<b>完全不经过</b> {@code BlockItem.place}，
 * 而是自己算一次
 * <pre>
 * landing.canBeReplaced(new DirectionalPlaceContext(level, pos, DOWN, ItemStack.EMPTY, UP))
 * </pre>
 * 然后直接 {@code level.setBlock(pos, this.blockState, flags)}（26.3 是 {@code setBlockAndUpdate}）。
 * 注意那个上下文装的是 <b>{@code ItemStack.EMPTY}</b>：它只问"这一格能不能被我落进去"，
 * 根本没有"手里的物品"，所以状态级 {@code canBeReplaced} 那边没法按物品判断。
 * <p>
 * <b>做法</b>：只在这一处、且<b>仅当</b>下落方块本身是相容宿主（{@link FillingCapable}）时，
 * 把"空物品上下文"换成"以下落方块自己的物品构造的上下文"，让状态级放行钩子能认出
 * "要放的是相容宿主"。其它下落方块（沙子、砂砾、混凝土粉末……）保持
 * {@code ItemStack.EMPTY}，行为与原版完全一致，仍然会在红石线上弹成物品。
 * <p>
 * 落位吸收由改写层 {@code FillingPlacementMixin} 的 {@code Level.setBlock} HEAD 方向 2 接管；
 * 本 mixin 负责"空物品上下文替换"的放行判定，并在 {@code fall} 入口剥掉下落状态携带的填充。
 * <p>
 * 注入用 {@code require = 1}：原版 {@code tick()} 每个版本都调这一处，
 * 万一某个版本没命中就该构建/启动失败，而不是静默退回"看起来正常、其实没生效"。
 */
@Mixin(FallingBlockEntity.class)
public abstract class FallingBlockIntoWireMixin {

    @Shadow
    public abstract BlockState getBlockState();

    /**
     * 填充不随下落方块移动：{@code fall} 的方块状态参数一律剥掉材料填充相，与活塞移动状态
     * （{@link PistonFillingOps#stripCarriedFilling}）同一口径。
     * <p>
     * 原格的移除钩子（{@code BlockStateBaseMixin.liquidphase$removed}）负责实体化/弹出填充，
     * 下落实体只携带无填充宿主。{@code stripCarriedFilling} 只改 {@code filling}，含水标志在底层
     * 逻辑里保留；而 {@code FallingBlockEntity.fall} 本来就会把 {@code WATERLOGGED} 清掉。
     * <p>
     * {@code fall} 是静态方法，因此处理器也必须是静态的。
     */
    @ModifyVariable(method = "fall", at = @At("HEAD"), argsOnly = true)
    private static BlockState liquidphase$stripCarriedFilling(BlockState state) {
        return PistonFillingOps.stripCarriedFilling(state);
    }

    /** {@return 落点格是不是"会被宿主吸收的填充材料格"} */
    private static boolean liquidphase$isFillingCell(Level level, BlockPos pos) {
        return FillingAbsorption.cellOf(level.getBlockState(pos)) != null;
    }

    /** 把落位判定用的空物品上下文换成"下落方块自己的物品"上下文。 */
    @Redirect(
        method = "tick",
        at = @At(value = "NEW", target = "net/minecraft/world/item/context/DirectionalPlaceContext"),
        require = 1)
    private DirectionalPlaceContext liquidphase$hostContext(Level level, BlockPos pos, Direction direction,
                                                            ItemStack stack, Direction horizontal) {
        if (!liquidphase$isFillingCell(level, pos)) {
            return new DirectionalPlaceContext(level, pos, direction, stack, horizontal);
        }
        // Client-side prediction must wait for the server handshake (vanilla keeps these cells).
        if (!org.liquidphase.sync.FillingSyncState.canMutateWorld(level)) {
            return new DirectionalPlaceContext(level, pos, direction, stack, horizontal);
        }
        ItemStack self = liquidphase$selfStack();
        return new DirectionalPlaceContext(level, pos, direction,
            self.isEmpty() ? stack : self, horizontal);
    }

    /** {@return 下落方块对应的物品栈；不是相容宿主时返回 {@code EMPTY}} */
    private ItemStack liquidphase$selfStack() {
        BlockState state = this.getBlockState();
        if (state == null || !(state.getBlock() instanceof FillingCapable)) {
            return ItemStack.EMPTY;
        }
        return state.getBlock().asItem() instanceof BlockItem item
            ? new ItemStack(item) : ItemStack.EMPTY;
    }
}
