package org.liquidphase.mixin;

import net.minecraft.world.level.Level;
import org.liquidphase.scheduledtick.ScheduledTickComponents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** 保持唯一判定源在 ScheduledTickComponents，vanilla 读取方复用其泛化输入逻辑。 */
@Mixin(ScheduledTickComponents.class)
public interface ScheduledTickComponentsControlInputAccessor {

    @Invoker("controlInput")
    static int liquidphase$controlInput(Level level, net.minecraft.core.BlockPos pos,
                                        net.minecraft.world.level.block.state.BlockState host,
                                        net.minecraft.core.Direction side, boolean diodesOnly) {
        throw new AssertionError();
    }
}
