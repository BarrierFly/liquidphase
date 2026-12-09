package org.liquidphase.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DiodeBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 画等 {@link HangingEntity} 直接子类按完整实体方块支撑，而非宿主轮廓判定。
 * <p>
 * {@link VanillaScheduledTickSupportMixin} 只覆盖覆写了 {@code survives()} 的 {@code ItemFrame}；
 * {@code Painting} 等直接走基类 {@code HangingEntity.survives()}，因此单独挂在这里。
 * 两者目标类不同，不会重复触发。
 */
@Mixin(HangingEntity.class)
public abstract class VanillaScheduledTickHangingSupportMixin {

    @Inject(method = "survives", at = @At("RETURN"), cancellable = true)
    private void liquidphase$survives(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            return;
        }
        HangingEntity self = (HangingEntity) (Object) this;
        //? if 1.19.4 {
        /*Level level = self.getLevel();
         *///?} else {
        Level level = self.level();
        //?}
        if (liquidphase$hasCollision(level, self)) {
            return;
        }
        Direction direction = self.getDirection();
        BlockPos support = self.blockPosition().relative(direction.getOpposite());
        BlockState state = level.getBlockState(support);
        if (!liquidphase$isSupport(state, level, support, direction)) {
            return;
        }
        cir.setReturnValue(true);
    }

    //? if 1.21.10 || 1.21.11 || 26.3 {
    /*private static boolean liquidphase$hasCollision(Level level, HangingEntity self) {
        return !level.noBlockCollision((Entity) (Object) self, self.getBoundingBox());
    }
     *///?} else {
    private static boolean liquidphase$hasCollision(Level level, HangingEntity self) {
        return !level.noCollision((Entity) (Object) self, self.getBoundingBox());
    }
    //?}

    private static boolean liquidphase$isSupport(BlockState state, BlockGetter level, BlockPos pos,
                                                 Direction direction) {
        //? if 1.19.4 {
        /*boolean solid = state.getMaterial().isSolid();
         *///?} else {
        boolean solid = state.isSolid();
        //?}
        return solid || (direction.getAxis().isHorizontal() && DiodeBlock.isDiode(state))
            || !FillingExtra.isEmpty(FillingExtras.get(level, pos))
            || FillingHelper.getFilling(state) != Filling.NONE;
    }
}
