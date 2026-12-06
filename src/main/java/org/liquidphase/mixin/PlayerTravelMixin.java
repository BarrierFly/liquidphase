package org.liquidphase.mixin;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.fluid.FillingFluids;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 游泳上浮：1.21.10 起原版改读坐标入口；填充按 EMPTY 处理，保持 0.2.9。
 * 旧版本读方块状态入口，本来就看不到填充，重定向无行为变化。
 */
@Mixin(Player.class)
public abstract class PlayerTravelMixin {

    @Redirect(
        method = "travel",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/material/FluidState;isEmpty()Z"))
    private boolean liquidphase$phaseNotSwimming(FluidState state) {
        return state.isEmpty() || FillingFluids.isFilling(state);
    }
}