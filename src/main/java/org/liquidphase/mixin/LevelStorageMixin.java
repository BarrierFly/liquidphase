package org.liquidphase.mixin;

import net.minecraft.world.level.Level;
import org.liquidphase.filling.FillingStorage;
import org.liquidphase.filling.FillingStorageHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * 给每个 {@link Level} 挂一张旁路表（方案 C）。服务端权威、客户端由网络包镜像。
 */
@Mixin(Level.class)
public abstract class LevelStorageMixin implements FillingStorageHolder {

    @Unique
    private final FillingStorage liquidphase$storage = new FillingStorage();

    @Override
    public FillingStorage liquidphase$fillingStorage() {
        return this.liquidphase$storage;
    }
}
