package org.liquidphase.client;

//? if 1.21.10 || 1.21.11 || 26.3 {

import java.util.List;
import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.CompositeModel;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.resources.model.ResolvableModel;
//? if 1.21.10 {
/*import net.minecraft.resources.ResourceLocation;
*///?} else {
import net.minecraft.resources.Identifier;
//?}
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
//? if 26.3 {
/*import org.joml.Matrix4fc;
*///?}

/**
 * Client-side water/lava bucket model switch for 1.21.10+ (item-model era).
 * <p>
 * The {@code items/water_bucket.json} override is a composite of the liquid-drop model (first) and
 * the vanilla bucket model (second), so both are discovered and baked by the normal item-model
 * loader. Before baking we replace that composite with this switch, which picks one child from the
 * handshake state on every item-model update: liquid on a server with feature 3, vanilla otherwise.
 */
public final class BucketItemModelModern {

    //? if 1.21.10 {
    /*private static final ResourceLocation WATER_ITEM = id("minecraft", "water_bucket");
    private static final ResourceLocation LAVA_ITEM = id("minecraft", "lava_bucket");
    *///?} else {
    private static final Identifier WATER_ITEM = id("minecraft", "water_bucket");
    private static final Identifier LAVA_ITEM = id("minecraft", "lava_bucket");
    //?}

    private BucketItemModelModern() {
    }

    //? if 1.21.10 {
    /*private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }
    *///?} else {
    private static Identifier id(String namespace, String path) {
        return Identifier.fromNamespaceAndPath(namespace, path);
    }
    //?}

    public static void register() {
        ModelLoadingPlugin.register(context -> context.modifyItemModelBeforeBake().register(
            ModelModifier.WRAP_PHASE,
            (model, ctx) -> {
                if (WATER_ITEM.equals(ctx.itemId()) || LAVA_ITEM.equals(ctx.itemId())) {
                    return switchModel(model);
                }
                return model;
            }));
    }

    private static ItemModel.Unbaked switchModel(ItemModel.Unbaked model) {
        if (model instanceof CompositeModel.Unbaked composite) {
            List<ItemModel.Unbaked> models = composite.models();
            if (models.size() >= 2) {
                return new SwitchableUnbaked(models.get(0), models.get(1));
            }
        }
        return model;
    }

    private record SwitchableUnbaked(ItemModel.Unbaked liquid, ItemModel.Unbaked vanilla)
            implements ItemModel.Unbaked {

        @Override
        public void resolveDependencies(ResolvableModel.Resolver resolver) {
            liquid.resolveDependencies(resolver);
            vanilla.resolveDependencies(resolver);
        }

        @Override
        public MapCodec<? extends ItemModel.Unbaked> type() {
            return liquid.type();
        }

        //? if 26.3 {
        /*@Override
        public ItemModel bake(ItemModel.BakingContext context, Matrix4fc transform) {
            return new SwitchableItemModel(liquid.bake(context, transform), vanilla.bake(context, transform));
        }
         *///?} else {
        @Override
        public ItemModel bake(ItemModel.BakingContext context) {
            return new SwitchableItemModel(liquid.bake(context), vanilla.bake(context));
        }
        //?}
    }

    private record SwitchableItemModel(ItemModel liquid, ItemModel vanilla) implements ItemModel {

        @Override
        public void update(ItemStackRenderState state, ItemStack stack, ItemModelResolver resolver,
                           ItemDisplayContext displayContext, ClientLevel level, ItemOwner owner, int seed) {
            (BucketLiquidAppearance.useLiquidItem() ? liquid : vanilla)
                .update(state, stack, resolver, displayContext, level, owner, seed);
        }
    }
}

//?}
