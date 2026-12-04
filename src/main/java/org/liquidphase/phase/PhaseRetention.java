package org.liquidphase.phase;

import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.element.ElementBlocks;
import org.liquidphase.redstone.RedstoneBlocks;

/**
 * 宿主破坏时的“相原位保留”统一入口。
 * <p>
 * 旧实现按“材料相一定实体化、元件一定掉物品”分流，导致对支撑有要求的红石线/元件
 * 在支撑已经消失时仍被强行放回，或者在本可存活时被强行变成掉落物。现在只做一件事：
 * <ol>
 *   <li>先求出该相/条目实体化后的真实方块状态（材料相 → 真实材料方块，红石相 →
 *       对应功率的红石线，元件相 → 对应参数的原版元件方块）；</li>
 *   <li>再用 {@link BlockState#canSurvive} 判断它能否留在原格；</li>
 *   <li>能留就写回，不能留（或写回失败）才按 {@link PhaseDrops} 掉落对应物品。</li>
 * </ol>
 * 因此红石线/中继器/比较器/侦测器这类需要下方支撑的“元件”既不会被强制保留，
 * 也不会被强制掉落；材料相（冰/霜冰/黑曜石/熔岩）通常能存活，行为与旧版一致。
 * <p>
 * 只由“普通破坏 / 活塞拉动清格”分支调用；活塞推动覆盖、破坏列表和“被另一个方块
 * 直接替换”走各自的弹物品/静默清理路径。
 */
public final class PhaseRetention {

    private PhaseRetention() {
    }

    /**
     * 尝试把相留在原格；不能存活时掉落。
     *
     * @param hostState 被移除的宿主状态（含材料相，或为普通宿主）
     * @param extra     被移除格子的旁路条目
     */
    public static void retainOrDrop(Level level, BlockPos pos, BlockState hostState, int extra) {
        if (PhaseExtra.isEmpty(extra) && PhaseHelper.getPhase(hostState) == Phase.NONE) {
            return;
        }
        BlockState target = materializedState(hostState, extra);
        if (target != null && level.getBlockState(pos).isAir() && target.canSurvive(level, pos)) {
            if (level.setBlock(pos, target, Block.UPDATE_ALL)) {
                return;
            }
        }
        ItemStack drop = PhaseDrops.droppedItem(PhaseHelper.getPhase(hostState), extra);
        if (!drop.isEmpty()) {
            Block.popResource(level, pos, drop);
        }
    }

    /**
     * {@return 该相/条目实体化后的真实方块状态；无相返回 {@code null}}
     * <p>
     * 元件不保留“元件贴附”表示法，而是还原成原版元件方块；它能否留下由调用方用
     * {@code canSurvive} 决定。材料相与原版方块完全一致；红石相保留功率。
     */
    public static BlockState materializedState(BlockState hostState, int extra) {
        if (PhaseExtra.isElement(extra)) {
            return ElementBlocks.materializedState(extra);
        }
        if (PhaseExtra.isRedstone(extra)) {
            return RedstoneBlocks.wireState(PhaseExtra.power(extra));
        }
        if (PhaseHelper.getPhase(hostState) == Phase.NONE) {
            return null;
        }
        return PhaseHelper.materializedPhase(hostState);
    }
}