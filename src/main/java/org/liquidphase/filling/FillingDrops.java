package org.liquidphase.filling;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.liquidphase.fluid.FillingFluids;

/**
 * 填充的"弹出物品"口径。
 * <p>
 * 用于两类场景：
 * <ul>
 *   <li>活塞"挤掉/摧毁"复合方块（推动覆盖、破坏列表摧毁）时，填充不随方块移动，在原格弹出；</li>
 *   <li>{@code FillingRetention} 判定实体化后的方块无法在原格存活时，掉对应物品。</li>
 * </ul>
 * 口径：
 * <ul>
 *   <li>固体填充：黑曜石掉黑曜石；冰/霜冰**无物品**（原版冰没有物品形态，霜冰同样没有）；</li>
 *   <li>熔岩填充：液体物品功能开启时掉熔岩物品（沿用桶物品 id），关闭时消失（与原版"关闭功能三
 *       时熔岩填充只能靠桶收"的口径一致）；</li>
 *   <li>红石填充：掉红石粉；</li>
 *   <li>计划刻元件填充：掉对应计划刻元件物品。</li>
 * </ul>
 * 纯函数（不读世界），服务端自检直接对账；实际生成走 {@code Block.popResource}。
 */
public final class FillingDrops {

    private FillingDrops() {
    }

    /** {@return 该填充/条目弹出时的物品；无物品返回 {@code EMPTY}} */
    public static ItemStack droppedItem(Filling filling, int extra) {
        // 流体出口可用时，物品形态由流体回答；未注册时回退到下面的静态映射，
        // 保证 fillingFluidState=false 时掉落规则不变。
        if (FillingFluids.isRegistered()) {
            FluidState state = null;
            if (!FillingExtra.isEmpty(extra)) {
                state = FillingFluids.stateOf(null, extra);
            } else {
                Fluid fluid = FillingFluids.fluidOf(filling);
                if (fluid != Fluids.EMPTY) {
                    state = fluid.defaultFluidState();
                }
            }
            if (state != null) {
                Item item = FillingFluids.itemOf(state);
                return item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
            }
        }
        if (FillingExtra.isRedstone(extra)) {
            return new ItemStack(Items.REDSTONE);
        }
        if (FillingExtra.isScheduledTickComponent(extra)) {
            return org.liquidphase.scheduledtick.ScheduledTickComponents.itemFor(FillingExtra.kind(extra));
        }
        if (filling == Filling.OBSIDIAN) {
            return new ItemStack(Items.OBSIDIAN);
        }
        if (filling == Filling.LAVA) {
            return org.liquidphase.LiquidPhaseConfig.get().liquidInteraction
                ? new ItemStack(Items.LAVA_BUCKET)
                : ItemStack.EMPTY;
        }
        // 冰/霜冰无物品（原版冰靠精准采集/融化，这里按"没有掉落物"处理）。
        return ItemStack.EMPTY;
    }
}
