package org.liquidphase.mixin.client;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.item.ItemStack;
import org.liquidphase.client.BucketLiquidAppearance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Renames the water/lava buckets to the liquid-item names only while the connected server
 * supports feature 3. On a vanilla server the vanilla translation key is left untouched so the
 * normal "Water Bucket" / "Lava Bucket" name shows in every language. Custom names are not
 * translatable bucket keys and pass through unchanged.
 */
@Mixin(ItemStack.class)
public abstract class BucketItemNameMixin {

    @Inject(method = "getHoverName", at = @At("RETURN"), cancellable = true)
    private void liquidphase$bucketName(CallbackInfoReturnable<Component> cir) {
        Component name = cir.getReturnValue();
        if (name == null || !(name.getContents() instanceof TranslatableContents contents)) {
            return;
        }
        String key = contents.getKey();
        String liquidKey;
        if ("item.minecraft.water_bucket".equals(key)) {
            liquidKey = "item.liquidphase.liquid_water";
        } else if ("item.minecraft.lava_bucket".equals(key)) {
            liquidKey = "item.liquidphase.liquid_lava";
        } else {
            return;
        }
        if (BucketLiquidAppearance.useLiquidItem()) {
            cir.setReturnValue(Component.translatable(liquidKey));
        }
    }
}
