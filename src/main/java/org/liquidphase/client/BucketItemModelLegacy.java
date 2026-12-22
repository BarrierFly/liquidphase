package org.liquidphase.client;

//? if 1.19.4 || 1.20.1 || 1.21.1 {
/*
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

// Client-side water/lava bucket model switch for 1.19.4–1.21.1.
// The static resource override maps the vanilla bucket item models to the mod's liquid-drop
// models. This wrapper keeps the liquid model for servers that announced feature 3 and falls back
// to the vanilla bucket geometry (rebuilt from the vanilla texture in
// liquidphase:item/vanilla_*_bucket) everywhere else.
public final class BucketItemModelLegacy {

    private static final ResourceLocation WATER_MODEL = rl("minecraft", "item/water_bucket");
    private static final ResourceLocation LAVA_MODEL = rl("minecraft", "item/lava_bucket");
    private static final ResourceLocation LIQUID_WATER = rl("liquidphase", "item/liquid_water");
    private static final ResourceLocation LIQUID_LAVA = rl("liquidphase", "item/liquid_lava");
    private static final ResourceLocation VANILLA_WATER = rl("liquidphase", "item/vanilla_water_bucket");
    private static final ResourceLocation VANILLA_LAVA = rl("liquidphase", "item/vanilla_lava_bucket");

    private BucketItemModelLegacy() {
    }

    private static ResourceLocation rl(String namespace, String path) {
        try {
            Method of = ResourceLocation.class.getMethod("fromNamespaceAndPath", String.class, String.class);
            return (ResourceLocation) of.invoke(null, namespace, path);
        } catch (ReflectiveOperationException ignored) {
        }
        try {
            Constructor<ResourceLocation> ctor = ResourceLocation.class.getConstructor(String.class, String.class);
            return ctor.newInstance(namespace, path);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("liquidphase: cannot create ResourceLocation", e);
        }
    }

    public static void register() {
        ModelLoadingPlugin.register(context -> context.resolveModel().register(modelContext -> {
            if (WATER_MODEL.equals(modelContext.id())) {
                return new SwitchableUnbaked(LIQUID_WATER, VANILLA_WATER);
            }
            if (LAVA_MODEL.equals(modelContext.id())) {
                return new SwitchableUnbaked(LIQUID_LAVA, VANILLA_LAVA);
            }
            return null;
        }));
    }

    private record SwitchableUnbaked(ResourceLocation liquid, ResourceLocation vanilla)
            implements UnbakedModel {

        @Override
        public Collection<ResourceLocation> getDependencies() {
            return List.of(liquid, vanilla);
        }

        @Override
        public void resolveParents(Function<ResourceLocation, UnbakedModel> resolver) {
            resolver.apply(liquid);
            resolver.apply(vanilla);
        }

        public BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> textureGetter,
                               ModelState state) {
            return new SwitchableBaked(baker.bake(liquid, state), baker.bake(vanilla, state));
        }

        public BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> textureGetter,
                               ModelState state, ResourceLocation modelId) {
            return this.bake(baker, textureGetter, state);
        }
    }

    private record SwitchableBaked(BakedModel liquid, BakedModel vanilla) implements BakedModel {

        private BakedModel selected() {
            return BucketLiquidAppearance.useLiquidItem() ? liquid : vanilla;
        }

        @Override
        public List<BakedQuad> getQuads(BlockState state, Direction face, RandomSource random) {
            return selected().getQuads(state, face, random);
        }

        @Override
        public boolean useAmbientOcclusion() {
            return selected().useAmbientOcclusion();
        }

        @Override
        public boolean isGui3d() {
            return selected().isGui3d();
        }

        @Override
        public boolean usesBlockLight() {
            return selected().usesBlockLight();
        }

        @Override
        public boolean isCustomRenderer() {
            return selected().isCustomRenderer();
        }

        @Override
        public TextureAtlasSprite getParticleIcon() {
            return selected().getParticleIcon();
        }

        @Override
        public ItemTransforms getTransforms() {
            return selected().getTransforms();
        }

        @Override
        public ItemOverrides getOverrides() {
            return selected().getOverrides();
        }
    }
}
*///?}
