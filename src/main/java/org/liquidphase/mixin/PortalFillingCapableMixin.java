package org.liquidphase.mixin;

import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import org.liquidphase.filling.FillingCapable;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 传送门三件套作为"可含填充相"的宿主（方案 C / 0.2.0）。
 * <p>
 * 它们原版**没有** {@code WATERLOGGED} 属性、也不是 {@code SimpleWaterloggedBlock}。运行时
 * {@code LiquidPhase.injectFillingProperty} 会先给它们补上 {@code WATERLOGGED}，再补
 * {@code filling}，所以这里可以安全实现 {@link org.liquidphase.filling.WaterloggedFillingCapable}
 * 并保留含水语义。若未来取消这步注入，必须退回基接口 {@link FillingCapable}，否则读不存在的
 * 属性会抛 {@code IllegalArgumentException}（0.1.13 的 barrier 崩溃同型）。
 * <p>
 * 语义：方块本身不变（下界门仍可传送、末地门仍有星空渲染），填充是叠加层。
 * 固体填充（冰/霜冰/黑曜石）按本 mod 的通用规则给整格碰撞——含固体填充的传送门会被堵住，
 * 这是"固体填充 = 整格实心"的直接后果，写进 README。
 */
@Mixin({NetherPortalBlock.class, EndPortalBlock.class, EndGatewayBlock.class})
public abstract class PortalFillingCapableMixin implements org.liquidphase.filling.WaterloggedFillingCapable {
}
