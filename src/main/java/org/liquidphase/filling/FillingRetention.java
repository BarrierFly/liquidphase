package org.liquidphase.filling;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.scheduledtick.ScheduledTickComponents;
import org.liquidphase.redstone.RedstoneBlocks;

/**
 * 宿主破坏时的“填充原位保留”统一入口。
 * <p>
 * 旧实现按“材料填充一定实体化、计划刻元件一定掉物品”分流，导致对支撑有要求的红石线/计划刻元件
 * 在支撑已经消失时仍被强行放回，或者在本可存活时被强行变成掉落物。现在只做一件事：
 * <ol>
 *   <li>先求出该填充/条目实体化后的真实方块状态（材料填充 → 真实材料方块，红石填充 →
 *       对应功率的红石线，计划刻元件填充 → 对应参数的原版计划刻元件方块）；</li>
 *   <li>再用 {@link BlockState#canSurvive} 判断它能否留在原格；</li>
 *   <li>能留就写回，不能留（或写回失败）才按 {@link FillingDrops} 掉落对应物品。</li>
 * </ol>
 * 因此红石线/中继器/比较器/侦测器这类需要下方支撑的“计划刻元件”既不会被强制保留，
 * 也不会被强制掉落；材料填充（冰/霜冰/黑曜石/熔岩）通常能存活，行为与旧版一致。
 * <p>
 * 只由“普通破坏 / 活塞拉动清格”分支调用；活塞推动覆盖、破坏列表和“被另一个方块
 * 直接替换”走各自的弹物品/静默清理路径。
 */
public final class FillingRetention {

    private FillingRetention() {
    }

    /**
     * 尝试把填充留在原格；不能存活时掉落。
     *
     * @param hostState 被移除的宿主状态（含材料填充，或为普通宿主）
     * @param extra     被移除格子的旁路条目
     */
    public static void retainOrDrop(Level level, BlockPos pos, BlockState hostState, int extra) {
        if (FillingExtra.isEmpty(extra) && FillingHelper.getFilling(hostState) == Filling.NONE) {
            return;
        }
        BlockState target = materializedState(hostState, extra);
        BlockState current = level.getBlockState(pos);
        if (target != null && current == target) {
            // Level.destroyBlock/removeBlock 已经用 createLegacyBlock 自动实体化了。
            // 能存活就保持；不能存活（红石线/计划刻元件失去支撑）才换回空气并掉落。
            if (target.canSurvive(level, pos)) {
                return;
            }
            level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        } else if (target != null && current.isAir() && target.canSurvive(level, pos)) {
            if (level.setBlock(pos, target, Block.UPDATE_ALL)) {
                return;
            }
            // 同状态写入返回 false：目标已经在原格也算成功。
            if (level.getBlockState(pos) == target) {
                return;
            }
        }
        ItemStack drop = FillingDrops.droppedItem(FillingHelper.getFilling(hostState), extra);
        if (!drop.isEmpty()) {
            Block.popResource(level, pos, drop);
        }
    }

    /**
     * {@return 该填充/条目实体化后的真实方块状态；无填充返回 {@code null}}
     * <p>
     * 计划刻元件不保留“计划刻元件贴附”表示法，而是还原成原版计划刻元件方块；它能否留下由调用方用
     * {@code canSurvive} 决定。材料填充与原版方块完全一致；红石填充保留功率。
     */
    public static BlockState materializedState(BlockState hostState, int extra) {
        return org.liquidphase.fluid.FillingFluids.materialized(hostState, extra);
    }
}