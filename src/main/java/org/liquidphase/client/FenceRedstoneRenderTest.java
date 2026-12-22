//? if 1.21.11 {
package org.liquidphase.client;

import java.util.ArrayList;
import java.util.List;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableMesh;
import net.fabricmc.fabric.api.renderer.v1.model.FabricBlockStateModel;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.sprite.FabricSpriteAtlasTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.block.model.BlockStateModel;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionBuffers;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.liquidphase.LiquidPhase;
import org.liquidphase.scheduledtick.ScheduledTickComponents;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;
import org.liquidphase.filling.FillingStorage;
import org.liquidphase.filling.FillingTargeting;
import org.liquidphase.redstone.RedstoneBlocks;
import org.liquidphase.sync.FillingExtraClientSync;
import org.liquidphase.sync.FillingExtraSync;
import org.liquidphase.sync.FillingHandshake;
import org.liquidphase.sync.FillingSyncState;

/**
 * 客户端渲染回归：含红石填充的**栅栏**必须真的画得出来。
 * <p>
 * 栅栏是"形状表型宿主"（{@code FenceBlock} 自建 occlusion 形状表，1.21.10+ 由
 * {@code getOcclusionShape} 手工缓存），含填充时最容易渲染不出来；这里用**真实客户端**
 * 把它钉住，而不是只看 jar 里的 blockstate JSON。
 * <p>
 * 断言（任一条失败即让 run 失败并逐条打印 FAIL 行）：
 * <ol>
 *   <li>客户端烘焙模型里**既有宿主 quad、也有** {@code redstone_filling_*} 外壳 quad
 *       （外壳没丢，宿主也没被外壳顶掉）；方案 C 下外壳由动态模型在带坐标的
 *       {@code emitQuads} 里按旁路表发射，所以这里走 FRAPI 的发射结果而不是静态 part</li>
 *   <li>宿主状态的区块图层不是 {@code SOLID}（外壳是透明底贴图，SOLID 会丢弃透明像素）</li>
 *   <li>外壳 quad 顶点不越出本格（方块空间 0..1，允许 0.01px 外扩）</li>
 * </ol>
 * 同时落三张截图到运行目录的 {@code screenshots/}：斜视、俯视、0 档对照。
 * <p>
 * 跑法：{@code ./gradlew :1.21.11:runClientGameTest}（run config 见 {@code build.gradle.kts}）。
 * 运行目录 {@code versions/<版本>/run-clientgametest/} 与常规 {@code run/} 刻意分开：
 * 新目录里没有 {@code resourcepacks/}，等于"无资源包"的干净客户端。
 * <p>
 * 只在 1.21.11 接线：{@code FabricBlockStateModel.emitQuads} / {@code SpriteFinder} /
 * {@code ChunkSectionLayer} 是这一版起的 API（1.21.10 的动态模型还没有带坐标的
 * {@code emitQuads}）。其它版本的渲染覆盖由服务端自检与 {@code tools/verify_jars.py} 承担。
 */
public final class FenceRedstoneRenderTest implements FabricClientGameTest {

    /** 含填充栅栏的格数（每格功率递减 1）。 */
    private static final int FENCE_COUNT = 6;
    /** 外壳几何允许的越界量（方块空间）：生成器按 0.01px 外扩。 */
    private static final double SHELL_SLACK = 0.02;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitTicks(20);
        context.runOnClient(client -> client.options.hideGui = true);

        try (TestSingleplayerContext sp = context.worldBuilder()
                .adjustSettings(settings -> settings.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE))
                .create()) {
            sp.getClientWorld().waitForChunksRender();
            context.waitFor(client -> client.player != null);

            BlockPos feet = context.computeOnClient(client -> client.player.blockPosition());
            sp.getServer().runCommand("time set noon");
            sp.getServer().runCommand("weather clear");

            BlockPos bright = feet;
            BlockPos dark = feet.offset(0, 0, 40);

            sp.getServer().runOnServer(server -> {
                buildScene(server, bright, true);
                buildScene(server, dark, false);
                buildScheduledTickScene(server, bright);
                buildOverlayScene(server, bright);
            });
            // 侦测器是 2 tick 开、2 tick 关的脉冲：必须在脉冲窗口内读（中继器 2 tick 后也亮了）。
            context.waitTicks(3);
            for (String line : sp.getServer().computeOnServer(server -> readBackComponents(server, bright))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
            }
            context.waitTicks(9);

            for (String line : sp.getServer().computeOnServer(server -> readBackFillings(server, bright))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
            }

            List<String> failures = new ArrayList<>();
            for (String line : context.computeOnClient(client -> inspect(client, bright))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }
            for (String line : context.computeOnClient(client -> inspectComponents(client, bright))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }
            for (String line : context.computeOnClient(client -> inspectLockedRepeater(client, bright))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }
            for (String line : context.computeOnClient(client -> inspectOverlay(client, bright))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }

            String rebuildFailure = runSectionRebuildRegression(context, sp, bright.offset(36, 0, 20));
            if (rebuildFailure != null) {
                LiquidPhase.LOGGER.info("[gametest] {}", rebuildFailure);
                failures.add(rebuildFailure);
            }

            // 场景六（0.3.0，挖掘移除后的 section 重画回归）：用真实客户端挖掘链
            // （gameMode.startDestroyBlock → 预测 + 网络包 + 服务端权威移除）拆掉三种填充，
            // 断言数据正确之后该 section 的最终网格已经按新数据重建（覆盖层不再是旧的）。
            for (String line : runMiningRemovalRegression(context, sp, bright)) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }

            // 场景七（0.3.0）：旁路表区块回包 REPLACE 自愈 + requiresRender 补门。
            for (String line : runChunkSnapshotRegression(context, sp, bright)) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }
            for (String line : runRequiresRenderRegression(context, sp, bright.offset(116, 0, 4))) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }
            // 场景八（0.3.1）：侦测器"无效面"叉形贴图必须跟着宿主形状走。
            for (String line : runObserverInvalidFaceRegression(context, sp, bright)) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }

            // 侦测器脉冲用的东侧石头会挡住观察面五官；照片阶段移走（移除本身也会触发一次 updateShape）。
            sp.getServer().runOnServer(server -> {
                ServerLevel level = server.getLevel(Level.OVERWORLD);
                if (level != null) {
                    level.setBlockAndUpdate(
                        bright.offset(36, 0, 21).relative(net.minecraft.core.Direction.EAST),
                        Blocks.AIR.defaultBlockState());
                }
            });
            sp.getClientWorld().waitForChunksRender();

            shot(context, sp, bright, -3.5, 1.0, 1.2, 0.5, 1.0, 4.5, "fence_redstone_oblique");
            shot(context, sp, bright, 0.5, 3.2, 4.5, 0.5, 0.0, 4.5, "fence_redstone_topdown");
            shot(context, sp, dark, -3.5, 1.0, 1.2, 0.5, 1.0, 4.5, "fence_redstone_power0");
            // 计划刻元件场景（x+36, z+20..22）：斜视近景 + 俯视，便于人工复核杆/红条/五官/输出口。
            shot(context, sp, bright.offset(36, 0, 20), 2.0, 1.4, 3.0, 0.5, 0.55, 1.0,
                "scheduled_tick_oblique");
            shot(context, sp, bright.offset(36, 0, 20), 0.5, 2.6, 2.6, 0.5, 0.2, 1.0,
                "scheduled_tick_topdown");
            // 侦测器是 facing=east：从东侧看观察面（五官），从西侧看输出口。
            shot(context, sp, bright.offset(36, 0, 20), 3.0, 1.1, 1.5, 0.5, 0.6, 1.5,
                "observer_face_east");
            shot(context, sp, bright.offset(36, 0, 20), -2.0, 1.1, 1.5, 0.5, 0.6, 1.5,
                "observer_port_west");
            // 侦测器"无效面"（0.3.1）：下半楼梯朝北、观察面朝北 → 五官的眼睛换叉；
            // 另一格楼梯朝南 → 输出口换叉。两张图对照即可看出"变的是正确的那一面"。
            shot(context, sp, bright.offset(72, 0, 6), 0.5, 1.0, -2.2, 0.5, 0.85, 0.5,
                "observer_invalid_front");
            shot(context, sp, bright.offset(72, 0, 8), 0.5, 1.0, 2.2, 0.5, 0.85, 0.5,
                "observer_invalid_port");
            // 下半楼梯上的中继器：杆/红条横跨台阶，用于人工复核逐像素落差。
            shot(context, sp, bright.offset(36, 0, 23), 2.2, 1.4, 3.0, 0.5, 0.8, 0.5,
                "scheduled_tick_stair");
            // 锁定中继器（z+25）：原版锁形（基岩锁条 + 固定杆）近景，便于人工复核。
            shot(context, sp, bright.offset(36, 0, 25), 2.2, 1.4, 2.6, 0.5, 0.6, 0.5,
                "scheduled_tick_locked");
            // 透明度分离：冰（半透明填充）落在下半砖上、黑曜石（不透明填充）落在玻璃板上。
            shot(context, sp, bright.offset(36, 0, 30), 2.0, 1.4, 2.6, 0.5, 0.6, 1.0,
                "overlay_translucency");

            for (String line : runBucketAppearanceRegression(context)) {
                LiquidPhase.LOGGER.info("[gametest] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }

            if (!failures.isEmpty()) {
                throw new AssertionError("fence redstone filling rendering broken:\n  "
                        + String.join("\n  ", failures));
            }
            LiquidPhase.LOGGER.info("[gametest] fence redstone filling renders: host + shell quads, non-SOLID "
                    + "layer, shell inside block bounds");
        }
    }

    /**
     * 0.3.2 回归：液体桶外观/名称必须跟随握手状态。单人集成服握手后应显示本 mod 的液体物品；
     * 复位成“不支持”后应回到原版水桶/熔岩桶模型与名称，而不是继续显示散装液体滴。
     */
    private static List<String> runBucketAppearanceRegression(ClientGameTestContext context) {
        List<String> out = new ArrayList<>();
        context.runOnClient(client -> {
            if (!BucketLiquidAppearance.useLiquidItem()) {
                out.add("bucket appearance FAIL singleplayer handshake did not enable liquid items");
            }
            checkBucketAppearance(client, Items.WATER_BUCKET, "liquid_water", "Water", out, "modded water");
            checkBucketAppearance(client, Items.LAVA_BUCKET, "liquid_lava", "Lava", out, "modded lava");

            FillingSyncState.reset();
            if (BucketLiquidAppearance.useLiquidItem()) {
                out.add("bucket appearance FAIL reset left liquid item appearance enabled");
            }
            checkBucketAppearance(client, Items.WATER_BUCKET, "water_bucket", "Water Bucket", out, "vanilla water");
            checkBucketAppearance(client, Items.LAVA_BUCKET, "lava_bucket", "Lava Bucket", out, "vanilla lava");

            try {
                java.lang.reflect.Method update = FillingSyncState.class.getDeclaredMethod("update", int.class);
                update.setAccessible(true);
                update.invoke(null, FillingHandshake.currentBits());
            } catch (ReflectiveOperationException e) {
                out.add("bucket appearance FAIL could not restore handshake state: " + e);
            }
            if (out.stream().noneMatch(line -> line.contains("FAIL"))) {
                out.add("bucket appearance: modded liquid models/names, vanilla bucket models/names");
            }
        });
        return out;
    }

    private static void checkBucketAppearance(Minecraft client, Item item, String expectedSprite,
                                              String expectedName, List<String> out, String label) {
        ItemStack stack = new ItemStack(item);
        ItemStackRenderState state = new ItemStackRenderState();
        client.getItemModelResolver().updateForNonLiving(state, stack, ItemDisplayContext.GUI, client.player);
        TextureAtlasSprite sprite = state.pickParticleIcon(RandomSource.create(1L));
        String spriteName = sprite == null ? "" : sprite.contents().name().toString();
        if (!spriteName.contains(expectedSprite)) {
            out.add("bucket appearance FAIL " + label + " sprite=" + spriteName
                + " expected contains " + expectedSprite);
        }
        String name = stack.getHoverName().getString();
        if (!expectedName.equals(name)) {
            out.add("bucket appearance FAIL " + label + " name=" + name + " expected " + expectedName);
        }
    }

    /**
     * 场景：地板 + 一列含填充栅栏 + 紧邻的一列红石线。
     *
     * @param wire true 时栅栏先写红石填充（旁路表，0 档），再由真实红石线算出功率（走完整生成链路）；
     *             false 时不放线，栅栏停在 0 档（外壳为暗红，用作对比截图）
     */
    private static void buildScene(MinecraftServer server, BlockPos origin, boolean wire) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) {
            throw new IllegalStateException("no overworld");
        }
        for (int x = -6; x <= 6; x++) {
            for (int z = -3; z <= 12; z++) {
                level.setBlockAndUpdate(origin.offset(x, -1, z), Blocks.SMOOTH_STONE.defaultBlockState());
            }
        }
        for (int i = 0; i < FENCE_COUNT; i++) {
            BlockPos pos = origin.offset(0, 0, 2 + i);
            level.setBlockAndUpdate(pos, Blocks.OAK_FENCE.defaultBlockState());
            // 方案 C：红石填充写旁路表（服务端权威），不动方块状态。
            RedstoneBlocks.setRedstoneFilling(level, pos, 0);
        }
        // 对照组：同一列后面放两段无填充栅栏
        for (int i = 0; i < 2; i++) {
            level.setBlockAndUpdate(origin.offset(0, 0, 2 + FENCE_COUNT + i),
                    Blocks.OAK_FENCE.defaultBlockState());
        }
        if (wire) {
            for (int i = 0; i < FENCE_COUNT; i++) {
                level.setBlockAndUpdate(origin.offset(-1, 0, 2 + i), Blocks.REDSTONE_WIRE.defaultBlockState());
            }
            // 电源最后放：每次放置都会 notify 邻居，栅栏于是按真实功率结算
            level.setBlockAndUpdate(origin.offset(-1, 0, 1), Blocks.REDSTONE_BLOCK.defaultBlockState());
        }
    }

    private static List<String> readBackFillings(MinecraftServer server, BlockPos origin) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        List<String> out = new ArrayList<>();
        for (int i = 0; i < FENCE_COUNT + 2; i++) {
            BlockPos pos = origin.offset(0, 0, 2 + i);
            BlockState state = level.getBlockState(pos);
            out.add("z=%d block=%s filling=%s extra=%s".formatted(
                    2 + i, BuiltInRegistries.BLOCK.getKey(state.getBlock()), FillingHelper.getFilling(state),
                    FillingExtra.describe(FillingExtras.get(level, pos))));
        }
        return out;
    }

    private static List<String> inspect(Minecraft mc, BlockPos origin) {
        List<String> out = new ArrayList<>();
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        SpriteFinder spriteFinder = atlas instanceof FabricSpriteAtlasTexture fabricAtlas
            ? fabricAtlas.spriteFinder() : null;
        MutableMesh mesh;
        try {
            mesh = Renderer.get().mutableMesh();
        } catch (RuntimeException e) {
            mesh = null;
        }
        for (int i = 0; i < FENCE_COUNT + 2; i++) {
            BlockPos pos = origin.offset(0, 0, 2 + i);
            BlockState state = mc.level.getBlockState(pos);
            int extra = FillingExtras.get(mc.level, pos);
            boolean redstone = FillingExtra.isRedstone(extra);

            BlockStateModel model = shaper.getBlockModel(state);
            if (model == null) {
                out.add("z=%d FAIL null baked model".formatted(20 + i));
                continue;
            }
            if (spriteFinder == null || mesh == null) {
                out.add("z=%d FAIL dynamic model output unavailable (spriteFinder=%s, renderer=%s)"
                        .formatted(2 + i, spriteFinder != null, mesh != null));
                continue;
            }

            int[] hostQuads = {0};
            int[] shellQuads = {0};
            double[] bounds = {
                Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE,
                -Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE,
            };
            mesh.clear();
            RandomSource random = RandomSource.create();
            // 1.21.11 的动态模型在带坐标的 emitQuads 里按旁路表发射红石外壳/计划刻元件几何，
            // 不能用 collectParts（那一层拿不到坐标，只会返回宿主模型）。
            ((FabricBlockStateModel) model).emitQuads(mesh.emitter(), mc.level, pos, state, random,
                direction -> false);
            mesh.forEachMutable(quad -> {
                TextureAtlasSprite sprite = spriteFinder.find(quad);
                if (sprite == null || !sprite.contents().name().toString().contains("redstone_filling_")) {
                    hostQuads[0]++;
                    return;
                }
                shellQuads[0]++;
                for (int v = 0; v < 4; v++) {
                    bounds[0] = Math.min(bounds[0], quad.x(v));
                    bounds[1] = Math.min(bounds[1], quad.y(v));
                    bounds[2] = Math.min(bounds[2], quad.z(v));
                    bounds[3] = Math.max(bounds[3], quad.x(v));
                    bounds[4] = Math.max(bounds[4], quad.y(v));
                    bounds[5] = Math.max(bounds[5], quad.z(v));
                }
            });

            ChunkSectionLayer layer = ItemBlockRenderTypes.getChunkRenderType(state);
            out.add("z=%d extra=%s hostQuads=%d shellQuads=%d layer=%s".formatted(
                    2 + i, FillingExtra.describe(extra), hostQuads[0], shellQuads[0], layer));

            if (!redstone) {
                continue;   // 无填充对照组只打印，不做外壳断言
            }
            if (hostQuads[0] == 0) {
                out.add("z=%d FAIL host model disappeared under redstone filling".formatted(20 + i));
            }
            if (shellQuads[0] == 0) {
                out.add("z=%d FAIL no redstone_filling_* quad (shell invisible)".formatted(20 + i));
            }
            if (layer == ChunkSectionLayer.SOLID) {
                out.add("z=%d FAIL filling host still on SOLID layer (transparent shell pixels dropped)"
                        .formatted(20 + i));
            }
            if (shellQuads[0] > 0 && (bounds[0] < -SHELL_SLACK || bounds[1] < -SHELL_SLACK
                    || bounds[2] < -SHELL_SLACK || bounds[3] > 1 + SHELL_SLACK
                    || bounds[4] > 1 + SHELL_SLACK || bounds[5] > 1 + SHELL_SLACK)) {
                out.add("z=%d FAIL shell quads escape the block: x=[%.4f,%.4f] y=[%.4f,%.4f] z=[%.4f,%.4f]"
                        .formatted(2 + i, bounds[0], bounds[3], bounds[1], bounds[4], bounds[2], bounds[5]));
            }
        }
        return out;
    }

    /** 计划刻元件场景：三个下半砖，各放一个侦测器/中继器/比较器计划刻元件（方案 C）。 */
    private static void buildScheduledTickScene(MinecraftServer server, BlockPos origin) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) {
            return;
        }
        org.liquidphase.filling.FillingExtra.Kind[] kinds = {
            org.liquidphase.filling.FillingExtra.Kind.REPEATER,
            org.liquidphase.filling.FillingExtra.Kind.OBSERVER,
            org.liquidphase.filling.FillingExtra.Kind.COMPARATOR,
        };
        net.minecraft.core.Direction[] facings = {
            net.minecraft.core.Direction.NORTH,
            net.minecraft.core.Direction.EAST,
            net.minecraft.core.Direction.WEST,
        };
        for (int i = 0; i < kinds.length; i++) {
            BlockPos pos = origin.offset(36, 0, 20 + i);
            // 薄地板：只为截图有参照，不影响计划刻元件信号。
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlockAndUpdate(pos.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
            BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
            level.setBlockAndUpdate(pos, slab);
            org.liquidphase.scheduledtick.ScheduledTickComponents.place(level, pos, slab, kinds[i], facings[i]);
        }
        // 第 4 个：下半楼梯（台阶升向北侧）。中继器朝 EAST，两根杆与红条横跨台阶边界，
        // 用来验证"每个 1/16 像素列各自搭在宿主顶面"（北侧杆/红条应抬到 y=1.0）。
        BlockPos stairPos = origin.offset(36, 0, 23);
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        level.setBlockAndUpdate(stairPos.below(), Blocks.SMOOTH_STONE.defaultBlockState());
        level.setBlockAndUpdate(stairPos, stair);
        org.liquidphase.scheduledtick.ScheduledTickComponents.place(
            level, stairPos, stair, org.liquidphase.filling.FillingExtra.Kind.REPEATER, Direction.EAST);
        // 中继器输入：facing 侧放红石块，2 tick 后 powered。
        BlockPos repeaterPos = origin.offset(36, 0, 20);
        level.setBlockAndUpdate(repeaterPos.relative(net.minecraft.core.Direction.NORTH),
            Blocks.REDSTONE_BLOCK.defaultBlockState());
        level.updateNeighborsAt(repeaterPos, Blocks.SMOOTH_STONE_SLAB);
        // 侦测器观察面（EAST）邻居变化：updateShape → 2 tick 后 powered。
        // 坐标必须与上面计划刻元件场景一致（x+36）；旧值 x+4 差 32 格，邻居变化从未落到侦测器上。
        BlockPos observerPos = origin.offset(36, 0, 21);
        level.setBlockAndUpdate(observerPos.relative(net.minecraft.core.Direction.EAST),
            Blocks.STONE.defaultBlockState());

        // 第 5/6 个：锁定 / 未锁定中继器对照（锁定显示原版锁形：基岩锁存条 + 固定杆）。
        // 锁定由侧向二极管提供（原版 sideInputDiodesOnly=true 只认二极管）：
        // 东侧中继器 FACING=EAST 时输出面朝 WEST，正对本格；先放填充再放侧向二极管，
        // 放置时 onPlace 的 updateNeighborsInFront 会把本格条目刷成 locked=true。
        // 与未锁定对照同为主机下半砖、同为未点亮（#unlit），便于逐贴图统计杆面数。
        BlockPos lockedPos = origin.offset(36, 0, 25);
        BlockPos plainPos = origin.offset(36, 0, 26);
        for (BlockPos pos : new BlockPos[]{lockedPos, plainPos}) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlockAndUpdate(pos.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(pos, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        }
        ScheduledTickComponents.place(level, lockedPos, level.getBlockState(lockedPos),
            org.liquidphase.filling.FillingExtra.Kind.REPEATER, Direction.NORTH);
        ScheduledTickComponents.place(level, plainPos, level.getBlockState(plainPos),
            org.liquidphase.filling.FillingExtra.Kind.REPEATER, Direction.NORTH);
        level.setBlockAndUpdate(lockedPos.east().below(), Blocks.SMOOTH_STONE.defaultBlockState());
        level.setBlockAndUpdate(lockedPos.east(), Blocks.REPEATER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.EAST)
            .setValue(BlockStateProperties.POWERED, true));
    }

    /**
     * 透明度分离场景（0.2.5）：一列两种材料填充——冰（半透明贴图 alpha=190）落在不透明的下半砖上，
     * 黑曜石（不透明）落在半透明玻璃板上。覆盖层由动态模型逐 quad 选图层，
     * 所以"一种填充有透明度、一种填充不透明"应当各自正确显示。
     */
    private static void buildOverlayScene(MinecraftServer server, BlockPos origin) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) {
            return;
        }
        BlockPos floor = origin.offset(36, -1, 30);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 3; dz++) {
                level.setBlockAndUpdate(floor.offset(dx, 0, dz), Blocks.SMOOTH_STONE.defaultBlockState());
            }
        }
        level.setBlockAndUpdate(origin.offset(36, 0, 30),
            org.liquidphase.filling.FillingHelper.withFilling(Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
                org.liquidphase.filling.Filling.ICE));
        level.setBlockAndUpdate(origin.offset(36, 0, 31),
            org.liquidphase.filling.FillingHelper.withFilling(Blocks.GLASS_PANE.defaultBlockState(),
                org.liquidphase.filling.Filling.OBSIDIAN));
    }

    /**
     * 断言覆盖层几何真的由动态模型发出，并且按填充选对了图层。
     * <p>
     * 冰的贴图是半透明的（alpha=190），走 CUTOUT 会被画成不透明死白；黑曜石是不透明贴图，
     * 走 TRANSLUCENT 会被拖进排序层。0.2.4 及以前覆盖层是静态 blockstate part，
     * 整块状态只有一个图层，做不到这一点。
     */
    private static List<String> inspectOverlay(Minecraft mc, BlockPos origin) {
        List<String> out = new ArrayList<>();
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        SpriteFinder spriteFinder = atlas instanceof FabricSpriteAtlasTexture fabricAtlas
            ? fabricAtlas.spriteFinder() : null;
        if (spriteFinder == null) {
            out.add("overlay FAIL no sprite finder");
            return out;
        }
        MutableMesh mesh = Renderer.get().mutableMesh();
        String[][] cases = {
            {"30", "ice", "TRANSLUCENT"},
            {"31", "obsidian", "CUTOUT"},
        };
        for (String[] c : cases) {
            BlockPos pos = origin.offset(36, 0, Integer.parseInt(c[0]));
            BlockState state = mc.level.getBlockState(pos);
            BlockStateModel model = shaper.getBlockModel(state);
            int[] overlayQuads = {0};
            double[] minY = {Double.MAX_VALUE};
            double[] maxY = {-Double.MAX_VALUE};
            java.util.Set<String> layers = new java.util.HashSet<>();
            mesh.clear();
            ((FabricBlockStateModel) model).emitQuads(mesh.emitter(), mc.level, pos, state,
                RandomSource.create(), direction -> false);
            mesh.forEachMutable(quad -> {
                TextureAtlasSprite sprite = spriteFinder.find(quad);
                String name = sprite == null ? "" : sprite.contents().name().toString();
                if (!name.contains(c[1])) {
                    return;
                }
                overlayQuads[0]++;
                //? if 26.3 {
                /*if (quad.chunkLayer() != null) {
                    layers.add(quad.chunkLayer().name());
                }
                 *///?} else {
                if (quad.renderLayer() != null) {
                    layers.add(quad.renderLayer().name());
                }
                //?}
                for (int v = 0; v < 4; v++) {
                    minY[0] = Math.min(minY[0], quad.y(v));
                    maxY[0] = Math.max(maxY[0], quad.y(v));
                }
            });
            out.add("overlay %s filling=%s quads=%d layers=%s y=[%.4f,%.4f]"
                .formatted(c[1], state.getValue(org.liquidphase.filling.FillingHelper.FILLING),
                    overlayQuads[0], layers, minY[0], maxY[0]));
            if (overlayQuads[0] == 0) {
                out.add("overlay %s FAIL no overlay quad emitted".formatted(c[1]));
                continue;
            }
            if (!layers.contains(c[2])) {
                out.add("overlay %s FAIL wrong chunk layer (expected %s, got %s)"
                    .formatted(c[1], c[2], layers));
            }
            if (minY[0] < -SHELL_SLACK || maxY[0] > 1 + SHELL_SLACK) {
                out.add("overlay %s FAIL overlay escapes the block (y=[%.4f,%.4f])"
                    .formatted(c[1], minY[0], maxY[0]));
            }
        }
        return out;
    }

    private static List<String> readBackComponents(MinecraftServer server, BlockPos origin) {        ServerLevel level = server.getLevel(Level.OVERWORLD);
        List<String> out = new ArrayList<>();
        if (level == null) {
            return out;
        }
        for (int i = 0; i < 4; i++) {
            BlockPos pos = origin.offset(36, 0, 20 + i);
            int extra = FillingExtras.get(level, pos);
            out.add("component z=%d block=%s extra=%s".formatted(
                20 + i, BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()),
                FillingExtra.describe(extra)));
            if (!FillingExtra.isScheduledTickComponent(extra)) {
                out.add("component z=%d FAIL no component entry".formatted(20 + i));
            }
            if (i == 0 && !FillingExtra.powered(extra)) {
                out.add("component z=%d FAIL repeater did not turn on (input redstone block)".formatted(20 + i));
            }
            if (i == 1 && !FillingExtra.powered(extra)) {
                out.add("component z=%d FAIL observer did not flip on a facing-neighbour change".formatted(20 + i));
            }
        }
        return out;
    }

    private static List<String> inspectComponents(Minecraft mc, BlockPos origin) {
        List<String> out = new ArrayList<>();
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        SpriteFinder spriteFinder = atlas instanceof FabricSpriteAtlasTexture fabricAtlas
            ? fabricAtlas.spriteFinder() : null;
        MutableMesh mesh = Renderer.get().mutableMesh();
        for (int i = 0; i < 4; i++) {
            BlockPos pos = origin.offset(36, 0, 20 + i);
            BlockState state = mc.level.getBlockState(pos);
            BlockStateModel model = shaper.getBlockModel(state);
            int[] hostQuads = {0};
            int[] componentQuads = {0};
            double[] minY = {Double.MAX_VALUE};
            double[] maxY = {-Double.MAX_VALUE};
            boolean[] hasRod = {false};
            boolean[] hasBar = {false};
            boolean[] hasObserverFront = {false};
            boolean[] hasObserverPort = {false};
            // 双面平面回归：记录五官/输出口 quad 的 nominal face（场景侦测器朝 EAST）。
            java.util.Set<Direction> frontFaces = new java.util.HashSet<>();
            java.util.Set<Direction> portFaces = new java.util.HashSet<>();
            java.util.Set<Integer> levels = new java.util.HashSet<>();
            List<String> hostSprites = new ArrayList<>();
            List<String> componentSprites = new ArrayList<>();
            double[] hostMinY = {Double.MAX_VALUE};
            double[] hostMaxY = {-Double.MAX_VALUE};
            List<String> forbidden = new ArrayList<>();
            mesh.clear();
            ((FabricBlockStateModel) model).emitQuads(mesh.emitter(), mc.level, pos, state,
                RandomSource.create(), direction -> false);
            String[] expected = {"repeater", "observer_", "comparator", "repeater"};
            final int index = i;
            mesh.forEachMutable(quad -> {
                TextureAtlasSprite sprite = spriteFinder.find(quad);
                String name = sprite == null ? "" : sprite.contents().name().toString();
                boolean componentSprite = name.contains(expected[index])
                    || ((index != 1) && name.contains("redstone_torch"));
                if (!componentSprite) {
                    hostQuads[0]++;
                    if (!hostSprites.contains(name)) {
                        hostSprites.add(name);
                    }
                    for (int v = 0; v < 4; v++) {
                        hostMinY[0] = Math.min(hostMinY[0], quad.y(v));
                        hostMaxY[0] = Math.max(hostMaxY[0], quad.y(v));
                    }
                    return;
                }
                componentQuads[0]++;
                if (!componentSprites.contains(name)) {
                    componentSprites.add(name);
                }
                hasRod[0] |= name.contains("redstone_torch");
                hasBar[0] |= name.contains("_bar");
                hasObserverFront[0] |= name.contains("observer_front");
                hasObserverPort[0] |= name.contains("observer_port");
                if (index == 1) {
                    if (name.contains("observer_front")) {
                        frontFaces.add(quad.nominalFace());
                    } else if (name.contains("observer_port")) {
                        portFaces.add(quad.nominalFace());
                    }
                }
                // 只允许杆/红条/五官/输出口：底板、锁存条、侦测器侧面顶面都不该出现。
                if (name.contains("smooth_stone") || name.contains("bedrock")
                    || name.contains("observer_side") || name.contains("observer_top")) {
                    forbidden.add(name);
                }
                double quadMinY = Double.MAX_VALUE;
                for (int v = 0; v < 4; v++) {
                    minY[0] = Math.min(minY[0], quad.y(v));
                    maxY[0] = Math.max(maxY[0], quad.y(v));
                    quadMinY = Math.min(quadMinY, quad.y(v));
                }
                levels.add((int) Math.round(quadMinY * 16.0));
            });
            int clientExtra = FillingExtras.get(mc.level, pos);
            out.add(("component z=%d pos=%s clientExtra=%s hostQuads=%d componentQuads=%d y=[%.4f,%.4f]"
                    + " hostSprites=%s componentSprites=%s hostY=[%.4f,%.4f]")
                .formatted(20 + i, pos, FillingExtra.describe(clientExtra), hostQuads[0],
                    componentQuads[0], minY[0], maxY[0], hostSprites, componentSprites,
                    hostMinY[0], hostMaxY[0]));
            if (componentQuads[0] == 0) {
                out.add("component z=%d FAIL no component quad emitted".formatted(20 + i));
            }
            if (!forbidden.isEmpty()) {
                out.add("component z=%d FAIL renders a forbidden base/side face %s"
                    .formatted(20 + i, forbidden));
            }
            if (i == 1) {
                // 侦测器：16×16 面固定在方块内，不做地形抬升。
                if (!hasObserverFront[0] || !hasObserverPort[0]) {
                    out.add("component z=%d FAIL observer must render both 五官 and 输出口 (front=%s port=%s)"
                        .formatted(20 + i, hasObserverFront[0], hasObserverPort[0]));
                }
                if (minY[0] < -SHELL_SLACK || minY[0] > 0.05) {
                    out.add("component z=%d FAIL observer geometry must stay fixed in the block (minY=%.4f)"
                        .formatted(20 + i, minY[0]));
                }
                // 双面平面：五官与输出口都必须同时发朝外 + 朝内两个 quad
                //（场景 facing=east：五官朝外=EAST/朝内=WEST，输出口朝外=WEST/朝内=EAST）。
                if (!frontFaces.contains(Direction.EAST) || !frontFaces.contains(Direction.WEST)) {
                    out.add("component z=%d FAIL observer front plane must be double-sided (nominal faces=%s)"
                        .formatted(20 + i, frontFaces));
                }
                if (!portFaces.contains(Direction.EAST) || !portFaces.contains(Direction.WEST)) {
                    out.add("component z=%d FAIL observer port plane must be double-sided (nominal faces=%s)"
                        .formatted(20 + i, portFaces));
                }
            } else {
                // 中继器/比较器：杆 + 红条，逐像素坐在宿主顶面上。
                if (!hasRod[0] || !hasBar[0]) {
                    out.add("component z=%d FAIL repeater/comparator must render rods and the red bar (rod=%s bar=%s)"
                        .formatted(20 + i, hasRod[0], hasBar[0]));
                }
                if (minY[0] < 0.5 - SHELL_SLACK) {
                    out.add("component z=%d FAIL component geometry sank into the host (minY=%.4f)"
                        .formatted(20 + i, minY[0]));
                }
            }
            if (i == 3) {
                // 下半楼梯：北侧（高半格）的杆/红条必须被抬到 y=1.0，南侧留在 y=0.5。
                if (maxY[0] <= 1.0) {
                    out.add("component z=%d FAIL stair upper-step pixels were not lifted (maxY=%.4f)"
                        .formatted(20 + i, maxY[0]));
                }
                if (levels.size() < 2) {
                    out.add("component z=%d FAIL stair component has a single height level %s"
                        .formatted(20 + i, levels));
                }
                if (maxY[0] > 1.0 + 7.0 / 16.0 + SHELL_SLACK) {
                    out.add("component z=%d FAIL stair component overshoots its rod height (maxY=%.4f)"
                        .formatted(20 + i, maxY[0]));
                }
            } else if (maxY[0] > 1.0 + SHELL_SLACK) {
                out.add("component z=%d FAIL component geometry escapes the block (maxY=%.4f)"
                    .formatted(20 + i, maxY[0]));
            }
        }
        return out;
    }

    /**
     * 锁定中继器视觉回归（0.3.0）：锁定变体必须是原版锁形——基岩锁存条（#lock）+ 固定杆，
     * 活动杆被锁条替换；未锁定变体仍是两根杆、没有锁存条。
     * <p>
     * 直接对客户端烘焙模型 {@code emitQuads} 并按贴图统计：{@code redstone_torch}（杆/光晕）
     * 与 {@code bedrock}（锁条）。两组同为未点亮（#unlit），未锁定版的杆面数应正好是锁定版的
     * 2 倍——这条能直接抓住"locked 又变回两根杆"的回归。
     */
    private static List<String> inspectLockedRepeater(Minecraft mc, BlockPos origin) {
        List<String> out = new ArrayList<>();
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        SpriteFinder spriteFinder = atlas instanceof FabricSpriteAtlasTexture fabricAtlas
            ? fabricAtlas.spriteFinder() : null;
        if (spriteFinder == null) {
            out.add("locked-repeater FAIL no sprite finder");
            return out;
        }
        MutableMesh mesh = Renderer.get().mutableMesh();
        BlockPos lockedPos = origin.offset(36, 0, 25);
        BlockPos plainPos = origin.offset(36, 0, 26);
        int[] lockedTorch = {0};
        int[] lockedBedrock = {0};
        int[] plainTorch = {0};
        int[] plainBedrock = {0};
        double[] minY = {Double.MAX_VALUE};
        double[] maxY = {-Double.MAX_VALUE};
        List<String> lockedSprites = new ArrayList<>();
        for (int which = 0; which < 2; which++) {
            BlockPos pos = which == 0 ? lockedPos : plainPos;
            BlockState state = mc.level.getBlockState(pos);
            int extra = FillingExtras.get(mc.level, pos);
            out.add("locked-repeater %s pos=%s extra=%s".formatted(
                which == 0 ? "locked" : "plain", pos, FillingExtra.describe(extra)));
            if (which == 0 && (!FillingExtra.isScheduledTickComponent(extra) || !FillingExtra.locked(extra))) {
                out.add("locked-repeater locked FAIL entry is not locked (got "
                    + FillingExtra.describe(extra) + ")");
            }
            BlockStateModel model = shaper.getBlockModel(state);
            mesh.clear();
            ((FabricBlockStateModel) model).emitQuads(mesh.emitter(), mc.level, pos, state,
                RandomSource.create(), direction -> false);
            final int side = which;
            mesh.forEachMutable(quad -> {
                TextureAtlasSprite sprite = spriteFinder.find(quad);
                String name = sprite == null ? "" : sprite.contents().name().toString();
                boolean torch = name.contains("redstone_torch");
                boolean bedrock = name.contains("bedrock");
                if (side == 0) {
                    if (!lockedSprites.contains(name)) {
                        lockedSprites.add(name);
                    }
                    if (torch) {
                        lockedTorch[0]++;
                    }
                    if (bedrock) {
                        lockedBedrock[0]++;
                    }
                    if (torch || bedrock) {
                        for (int v = 0; v < 4; v++) {
                            minY[0] = Math.min(minY[0], quad.y(v));
                            maxY[0] = Math.max(maxY[0], quad.y(v));
                        }
                    }
                } else {
                    if (torch) {
                        plainTorch[0]++;
                    }
                    if (bedrock) {
                        plainBedrock[0]++;
                    }
                }
            });
        }
        out.add("locked-repeater locked torchQuads=%d bedrockQuads=%d y=[%.4f,%.4f] sprites=%s"
            .formatted(lockedTorch[0], lockedBedrock[0], minY[0], maxY[0], lockedSprites));
        out.add("locked-repeater plain torchQuads=%d bedrockQuads=%d"
            .formatted(plainTorch[0], plainBedrock[0]));
        if (lockedBedrock[0] == 0) {
            out.add("locked-repeater locked FAIL no bedrock lock bar quad emitted");
        }
        if (lockedTorch[0] == 0) {
            out.add("locked-repeater locked FAIL no fixed torch quad emitted");
        }
        if (plainBedrock[0] != 0) {
            out.add("locked-repeater plain FAIL unlocked repeater rendered a lock bar");
        }
        // 同为未点亮：未锁定两根杆、锁定只剩固定杆 → 杆面数正好一半（活动杆被锁条替换）。
        if (lockedTorch[0] <= 0 || plainTorch[0] != 2 * lockedTorch[0]) {
            out.add("locked-repeater FAIL movable torch not replaced by the lock bar (locked="
                + lockedTorch[0] + ", plain=" + plainTorch[0] + ")");
        }
        if (minY[0] < 0.5 - SHELL_SLACK || maxY[0] > 1.0 + SHELL_SLACK) {
            out.add("locked-repeater FAIL lock bar/torch not on the host top surface (y=[%.4f,%.4f])"
                .formatted(minY[0], maxY[0]));
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 场景六（0.3.0）：真实挖掘链移除填充后的 section 重画回归
    // ------------------------------------------------------------------

    private enum RemovalKind {
        MATERIAL,
        REDSTONE,
        SCHEDULED_TICK
    }

    /**
     * 用**真实客户端挖掘链**拆填充，然后验证"数据已经正确之后，该 section 的最终网格确实按新数据重建"。
     * <p>
     * 这条回归在本轮抓到的根因：0.3.0 的填充流体出口让客户端挖掘预测解析出真实填充方块，
     * ack 还原（{@code ClientLevel.syncBlockState(pos, 预测前宿主, 19)}）走 3 参
     * {@code Level.setBlock} 时被 {@code FillingPlacementMixin} 当成普通写入二次吸收，
     * 把服务端刚移除的填充写了回去（材料回退成 {@code filling=obsidian}，红石/计划刻元件条目复活）。
     * 所以除了网格断言，这里还必须同时断言**客户端数据收敛**，否则"网格按错误数据重建"也会
     * 被 indexCount 对比判为通过。
     * <p>
     * 观测手法：记录目标 section 当前 {@link SectionMesh} 的所有图层 indexCount，再对"当前数据"
     * 强制重建一次并记录同一口径的 indexCount。两者不一致 ⇒ 最终网格仍是旧的（预测态）网格，
     * 即"数据正确但网格没重画"的客户端 desync。
     * <p>
     * 为什么不能只看 mesh 引用是否变化：客户端挖掘预测本身就会标脏并重画一次（预测态是真实
     * 冰/黑曜石/红石线/计划刻元件方块）；即使最终 ack 还原没有标脏，引用也已经换过一次，断言会假通过。
     */
    private static List<String> runMiningRemovalRegression(ClientGameTestContext context,
            TestSingleplayerContext sp, BlockPos origin) {
        List<String> out = new ArrayList<>();
        out.addAll(runRemovalCase(context, sp, origin.offset(-32, 0, 0),
            RemovalKind.MATERIAL, "material-obsidian-slab"));
        out.addAll(runRemovalCase(context, sp, origin.offset(-32, 0, 16),
            RemovalKind.REDSTONE, "redstone-slab"));
        out.addAll(runRemovalCase(context, sp, origin.offset(-32, 0, 32),
            RemovalKind.SCHEDULED_TICK, "repeater-slab"));
        out.addAll(runRemoteRemovalCase(context, sp, origin.offset(-32, 0, 48),
            "remote-clear-obsidian"));
        return out;
    }

    private static void buildRemovalScene(MinecraftServer server, BlockPos pos, RemovalKind kind) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) {
            throw new IllegalStateException("no overworld");
        }
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                level.setBlockAndUpdate(pos.below().offset(dx, 0, dz), Blocks.SMOOTH_STONE.defaultBlockState());
            }
        }
        // 目标列清空，避免地形残留影响瞄准/预测（玩家悬停在 y+2，身体到 y+4）。
        for (int dy = 0; dy <= 4; dy++) {
            level.setBlockAndUpdate(pos.above(dy), Blocks.AIR.defaultBlockState());
        }
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        BlockState host = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        level.setBlockAndUpdate(pos, host);
        switch (kind) {
            case MATERIAL -> level.setBlockAndUpdate(pos, FillingHelper.withFilling(host, Filling.OBSIDIAN));
            case REDSTONE -> RedstoneBlocks.setRedstoneFillingExact(level, pos, host, 7);
            case SCHEDULED_TICK -> ScheduledTickComponents.place(level, pos, host, FillingExtra.Kind.REPEATER, Direction.NORTH);
        }
    }

    private static void aimDownAt(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos pos) {
        double x = pos.getX() + 0.5;
        double y = pos.getY() + 2.0;
        double z = pos.getZ() + 0.5;
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            player.teleportTo(x, y, z);
            player.setYRot(0.0F);
            player.setXRot(90.0F);
            player.setOldPosAndRot();
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        });
        context.runOnClient(client -> {
            client.player.setYRot(0.0F);
            client.player.setXRot(90.0F);
            client.player.setOldPosAndRot();
            client.player.getAbilities().flying = true;
        });
        context.waitTicks(4);
        sp.getClientWorld().waitForChunksRender();
    }

    private static boolean clientHasHostFilling(Minecraft client, BlockPos pos, RemovalKind kind) {
        BlockState state = client.level.getBlockState(pos);
        int extra = FillingExtras.get(client.level, pos);
        if (state.getBlock() != Blocks.SMOOTH_STONE_SLAB) {
            return false;
        }
        return switch (kind) {
            case MATERIAL -> FillingHelper.getFilling(state) == Filling.OBSIDIAN;
            case REDSTONE -> FillingExtra.isRedstone(extra);
            case SCHEDULED_TICK -> FillingExtra.isScheduledTickComponent(extra);
        };
    }

    private static boolean clientRemovalApplied(Minecraft client, BlockPos pos) {
        BlockState state = client.level.getBlockState(pos);
        return state.getBlock() == Blocks.SMOOTH_STONE_SLAB
            && FillingHelper.getFilling(state) == Filling.NONE
            && FillingExtra.isEmpty(FillingExtras.get(client.level, pos));
    }

    private static List<String> runRemovalCase(ClientGameTestContext context, TestSingleplayerContext sp,
            BlockPos pos, RemovalKind kind, String name) {
        List<String> out = new ArrayList<>();
        sp.getServer().runOnServer(server -> buildRemovalScene(server, pos, kind));
        context.waitTicks(3);
        aimDownAt(context, sp, pos);
        context.waitFor(client -> clientHasHostFilling(client, pos, kind), 100);
        long node = SectionPos.asLong(pos);

        SectionMesh before = awaitStableMesh(context, node, 100);
        if (before == null) {
            out.add("removal " + name + " FAIL target section not visible");
            return out;
        }
        int countBefore = meshIndexCount(before);

        boolean target = sp.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            return switch (kind) {
                case MATERIAL, REDSTONE -> FillingTargeting.isFillingTarget(player, level, pos);
                case SCHEDULED_TICK -> FillingTargeting.isComponentTarget(player, level, pos);
            };
        });
        out.add("removal " + name + " before: state=" + context.computeOnClient(client ->
            describeState(client.level.getBlockState(pos), FillingExtras.get(client.level, pos)))
            + " meshIndexCount=" + countBefore + " serverTargetsFilling=" + target);
        if (!target) {
            out.add("removal " + name + " FAIL server did not target the filling part (aim is wrong)");
            return out;
        }
        out.add("removal " + name + " positions: client=" + context.computeOnClient(client ->
            client.player.position().toString()) + " server=" + sp.getServer().computeOnServer(server ->
            server.getPlayerList().getPlayers().get(0).position().toString()));

        // 真实客户端挖掘链：预测 + 网络包 + 服务端 ServerPlayerGameMode#destroyBlock。
        context.runOnClient(client -> {
            client.gameMode.startDestroyBlock(pos, Direction.UP);
        });

        // 数据落定前逐 tick 记录（诊断用）：预测态 / ack 还原 / section 网格引用。
        int afterSettleTick = -1;
        for (int tick = 0; tick < 50; tick++) {
            String snapshot = context.computeOnClient(client ->
                describeState(client.level.getBlockState(pos), FillingExtras.get(client.level, pos))
                    + " mesh=" + meshId(client, node) + " count=" + meshIndexCount(sectionMesh(client, node)));
            String serverSnapshot = sp.getServer().computeOnServer(server -> {
                ServerLevel level = server.getLevel(Level.OVERWORLD);
                return describeState(level.getBlockState(pos), FillingExtras.get(level, pos));
            });
            boolean applied = context.computeOnClient(client -> clientRemovalApplied(client, pos));
            if (tick < 3 || (afterSettleTick >= 0 && tick <= afterSettleTick + 2)) {
                out.add("removal " + name + " tick=" + tick + " client=" + snapshot
                    + " server=" + serverSnapshot + (applied ? " [data-correct]" : ""));
            }
            if (applied && afterSettleTick < 0) {
                afterSettleTick = tick;
            }
            if (afterSettleTick >= 0 && tick >= afterSettleTick + 8) {
                break;
            }
            context.waitTicks(1);
        }
        if (!context.computeOnClient(client -> clientRemovalApplied(client, pos))) {
            out.add("removal " + name + " FAIL client data never converged to host/filling=none/empty extra");
            return out;
        }

        SectionMesh after = awaitStableMesh(context, node, 100);
        if (after == null) {
            out.add("removal " + name + " FAIL target section disappeared after mining");
            return out;
        }
        int countAfter = meshIndexCount(after);
        if (countAfter < 0) {
            out.add("removal " + name + " FAIL target section has no compiled mesh after mining");
            return out;
        }

        // 强制按"当前数据"重建，取得正确网格的 indexCount。
        context.runOnClient(client -> client.levelRenderer.setSectionDirtyWithNeighbors(
            pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4));
        SectionMesh forced = awaitRebuiltMesh(context, node, after, 100);
        int countForced = meshIndexCount(forced);
        out.add("removal " + name + " after: meshIndexCount=" + countAfter
            + " forcedRebuildIndexCount=" + countForced);
        if (countForced < 0) {
            out.add("removal " + name + " FAIL forced rebuild produced no compiled mesh");
            return out;
        }
        if (countAfter != countForced) {
            out.add("removal " + name + " FAIL stale section mesh: final mesh indexCount=" + countAfter
                + " but rebuild from current data=" + countForced + " (data was correct)");
        } else {
            out.add("removal " + name + " OK mesh rebuilt from current data (indexCount=" + countAfter + ")");
        }
        return out;
    }

    /**
     * 远程移除对照：服务端直接清填充（无客户端预测、无 ack）。用于区分"本地挖掘预测/还原"
     * 与"普通 extra_update 标脏"两条链路。
     */
    private static List<String> runRemoteRemovalCase(ClientGameTestContext context, TestSingleplayerContext sp,
            BlockPos pos, String name) {
        List<String> out = new ArrayList<>();
        sp.getServer().runOnServer(server -> buildRemovalScene(server, pos, RemovalKind.MATERIAL));
        context.waitTicks(3);
        aimDownAt(context, sp, pos);
        context.waitFor(client -> clientHasHostFilling(client, pos, RemovalKind.MATERIAL), 100);
        long node = SectionPos.asLong(pos);
        SectionMesh before = awaitStableMesh(context, node, 100);
        if (before == null) {
            out.add("removal " + name + " FAIL target section not visible");
            return out;
        }
        // /liquidphase clear：服务端 setBlock + extra_update 广播，客户端没有本地预测。
        sp.getServer().runCommand("liquidphase clear %d %d %d".formatted(pos.getX(), pos.getY(), pos.getZ()));
        context.waitFor(client -> clientRemovalApplied(client, pos), 100);
        context.waitTicks(6);
        SectionMesh after = awaitStableMesh(context, node, 100);
        if (after == null) {
            out.add("removal " + name + " FAIL target section disappeared after clear");
            return out;
        }
        int countAfter = meshIndexCount(after);
        context.runOnClient(client -> client.levelRenderer.setSectionDirtyWithNeighbors(
            pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4));
        SectionMesh forced = awaitRebuiltMesh(context, node, after, 100);
        int countForced = meshIndexCount(forced);
        out.add("removal " + name + " after: meshIndexCount=" + countAfter
            + " forcedRebuildIndexCount=" + countForced);
        if (countForced < 0) {
            out.add("removal " + name + " FAIL forced rebuild produced no compiled mesh");
            return out;
        }
        if (countAfter != countForced) {
            out.add("removal " + name + " FAIL stale section mesh: final=" + countAfter
                + " rebuild=" + countForced);
        } else {
            out.add("removal " + name + " OK mesh rebuilt from current data (indexCount=" + countAfter + ")");
        }
        return out;
    }

    private static String describeState(BlockState state, int extra) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()) + "[filling="
            + FillingHelper.getFilling(state) + ",extra=" + FillingExtra.describe(extra) + "]";
    }

    private static SectionRenderDispatcher.RenderSection section(Minecraft client, long node) {
        return findSection(client, node);
    }

    private static SectionMesh sectionMesh(Minecraft client, long node) {
        SectionRenderDispatcher.RenderSection section = section(client, node);
        return section == null ? null : section.getSectionMesh();
    }

    private static String meshId(Minecraft client, long node) {
        SectionMesh mesh = sectionMesh(client, node);
        return mesh == null ? "none" : mesh.getClass().getSimpleName() + "@"
            + Integer.toHexString(System.identityHashCode(mesh));
    }

    /** 该 section 已上传网格的 index 总数（跨全部图层）；非 CompiledSectionMesh 返回 -1。 */
    private static int meshIndexCount(SectionMesh mesh) {
        if (!(mesh instanceof CompiledSectionMesh)) {
            return -1;
        }
        int total = 0;
        for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
            SectionBuffers buffers = mesh.getBuffers(layer);
            if (buffers != null) {
                total += buffers.getIndexCount();
            }
        }
        return total;
    }

    /** 等到该 section 的网格引用连续 3 tick 不变（且已编译），返回该引用。 */
    private static SectionMesh awaitStableMesh(ClientGameTestContext context, long node, int maxTicks) {
        SectionMesh previous = null;
        int stable = 0;
        for (int i = 0; i < maxTicks; i++) {
            SectionMesh current = context.computeOnClient(client -> sectionMesh(client, node));
            if (current != null && current == previous && current != CompiledSectionMesh.UNCOMPILED) {
                if (++stable >= 3) {
                    return current;
                }
            } else {
                stable = 0;
            }
            previous = current;
            context.waitTicks(1);
        }
        return previous;
    }

    /** 等到该 section 的网格引用被替换（且有编译产物），再等它稳定。 */
    private static SectionMesh awaitRebuiltMesh(ClientGameTestContext context, long node,
            SectionMesh previous, int maxTicks) {
        for (int i = 0; i < maxTicks; i++) {
            SectionMesh current = context.computeOnClient(client -> sectionMesh(client, node));
            if (current != null && current != previous && current != CompiledSectionMesh.UNCOMPILED) {
                return awaitStableMesh(context, node, 60);
            }
            context.waitTicks(1);
        }
        return context.computeOnClient(client -> sectionMesh(client, node));
    }

    /**
     * markDirty 回归：**只写旁路表、不动方块状态**的写入必须真的触发该 section 重画。
     * <p>
     * 0.2.0 曾把标脏写成 {@code setBlockDirty(pos, state, state)}：原版
     * {@code ModelManager.requiresRender(old, new)} 对同一状态对象直接返回 {@code false}，
     * 调用静默失效（1.19.4–26.3 全版本都有这道门），表现为"红石填充有时显示有时不显示"
     * ——只有恰逢同 section 其它方块状态变化（邻线功率、放/挖方块）或区块重载时才重画。
     * <p>
     * 0.2.7 起"写表"也会按原版一次 {@code setBlock} 的通知口径走，所以用**红石功率**做观测对象
     * 会被邻居重算回真实值（这正是 A 修好的行为）。这里改成写一个**不会被重算**的计划刻元件参数
     * （中继器 DELAY 1 → 3）：它同样只改旁路表、不改方块状态，用来继续钉住"表写入必须重画"。
     * <p>
     * 观测对象是该 section 已上传的 {@link SectionMesh} 引用：重画完成后引用必然被替换。
     * 场景内没有其它重画源——计划刻元件场景放在 x+36（隔开两个 section），观测窗内时间固定在正午、
     * 玩家静止、无方块更新。
     *
     * @return 失败描述；{@code null} = 通过（档位已恢复，不影响后续截图）
     */
    private static String runSectionRebuildRegression(ClientGameTestContext context, TestSingleplayerContext sp,
            BlockPos pos) {
        long node = SectionPos.asLong(pos);
        SectionMesh meshBefore = context.computeOnClient(client -> {
            SectionRenderDispatcher.RenderSection section = findSection(client, node);
            return section == null ? null : section.getSectionMesh();
        });
        if (meshBefore == null) {
            return "rebuild FAIL target section not visible (pos=" + pos + ")";
        }
        int before = sp.getServer().computeOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            return level == null ? FillingExtra.EMPTY : FillingExtras.get(level, pos);
        });
        if (!FillingExtra.isScheduledTickComponent(before)) {
            return "rebuild FAIL no component entry at " + pos + " (got " + FillingExtra.describe(before) + ")";
        }
        // 服务端只改旁路表里的计划刻元件参数（DELAY）：不改方块状态、不写死任何会被邻居重算的字段。
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level != null) {
                int extra = FillingExtras.get(level, pos);
                if (FillingExtra.kind(extra) == FillingExtra.Kind.REPEATER) {
                    FillingExtras.set(level, pos, FillingExtra.withDelay(extra, 2));
                }
            }
        });
        context.waitFor(client -> FillingExtra.kind(FillingExtras.get(client.level, pos)) == FillingExtra.Kind.REPEATER
            && FillingExtra.delay(FillingExtras.get(client.level, pos)) == 2);
        context.waitFor(client -> {
            SectionRenderDispatcher.RenderSection section = findSection(client, node);
            return section != null && section.getSectionMesh() != meshBefore;
        }, 100);
        // 恢复原档位（同样只走旁路表），等重画稳定后再进入截图环节。
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level != null) {
                int extra = FillingExtras.get(level, pos);
                if (FillingExtra.kind(extra) == FillingExtra.Kind.REPEATER) {
                    FillingExtras.set(level, pos, FillingExtra.withDelay(extra, FillingExtra.delay(before)));
                }
            }
        });
        context.waitFor(client -> FillingExtra.delay(FillingExtras.get(client.level, pos)) == FillingExtra.delay(before));
        context.waitTicks(4);
        LiquidPhase.LOGGER.info("[gametest] table-only bypass write re-rendered its section (markDirty ok)");
        return null;
    }

    /**
     * 侦测器"无效面"客户端回归（0.3.1）：宿主整面遮住观察面/输出面时，该面必须用叉形贴图；
     * **宿主形状变化后**（在这里是把旁边的遮挡方块挖掉/放回）该面必须立刻换回/换成叉形，
     * 并且只有被遮住的那一面变。
     * <p>
     * 直接读客户端烘焙模型的贴图名（{@code scheduled_tick_observer_front_invalid} /
     * {@code ..._port_invalid}），再对"当前客户端数据"强制重建一次 section 比对 indexCount，
     * 确保网格真的按新数据重建（而不是靠旧缓存继续画）。
     */
    private static List<String> runObserverInvalidFaceRegression(ClientGameTestContext context,
            TestSingleplayerContext sp, BlockPos origin) {
        List<String> out = new ArrayList<>();
        // 独立 section（x+72）里的下半楼梯：朝北 = 高半格在北 → 北脸整面（观察面被盖住），
        // 南脸只有半格（输出口露出）。侦测器 facing=north。
        BlockPos pos = origin.offset(72, 0, 6);
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level == null) {
                return;
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlockAndUpdate(pos.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
            BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
            level.setBlockAndUpdate(pos, stair);
            org.liquidphase.scheduledtick.ScheduledTickComponents.place(
                level, pos, stair, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        });
        context.waitTicks(3);

        // 1) 观察面被整面盖住 → 五官换成叉；输出口露出 → 正常。
        out.addAll(context.computeOnClient(client -> inspectObserverFaceSprites(client, pos)));
        // 2) 宿主形状变化（楼梯朝向翻到南）：北脸露出、南脸整面 → 两面角色对调。
        //    这一条钉住"宿主形状变化时及时更新，并且更新的是正确的那一面"。
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level == null) {
                return;
            }
            BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
            level.setBlockAndUpdate(pos, stair);
            org.liquidphase.scheduledtick.ScheduledTickComponents.place(
                level, pos, stair, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        });
        context.waitTicks(3);
        out.addAll(context.computeOnClient(client -> inspectObserverFaceSprites(client, pos)));
        // 3) 恢复成"观察面被盖住"的状态，供截图（叉形眼睛）。
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level == null) {
                return;
            }
            BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
            level.setBlockAndUpdate(pos, stair);
            org.liquidphase.scheduledtick.ScheduledTickComponents.place(
                level, pos, stair, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        });
        // 4) 另一格：楼梯朝南（南脸整面）→ 输出口换叉，用来对照"变的是另一面"。
        BlockPos portPos = origin.offset(72, 0, 8);
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level == null) {
                return;
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlockAndUpdate(portPos.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
            BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
            level.setBlockAndUpdate(portPos, stair);
            org.liquidphase.scheduledtick.ScheduledTickComponents.place(
                level, portPos, stair, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        });
        context.waitTicks(3);
        out.addAll(context.computeOnClient(client -> inspectObserverFaceSprites(client, portPos)));
        return out;
    }

    /** 读该格侦测器发出的两个面贴图名，断言"无效面"与宿主遮挡一致。 */
    private static List<String> inspectObserverFaceSprites(Minecraft mc, BlockPos pos) {
        List<String> out = new ArrayList<>();
        BlockState state = mc.level.getBlockState(pos);
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        SpriteFinder spriteFinder = atlas instanceof FabricSpriteAtlasTexture fabricAtlas
            ? fabricAtlas.spriteFinder() : null;
        if (spriteFinder == null) {
            out.add("invalid face FAIL no sprite finder");
            return out;
        }
        MutableMesh mesh = Renderer.get().mutableMesh();
        mesh.clear();
        ((FabricBlockStateModel) shaper.getBlockModel(state))
            .emitQuads(mesh.emitter(), mc.level, pos, state, RandomSource.create(), direction -> false);
        java.util.Set<String> sprites = new java.util.HashSet<>();
        mesh.forEachMutable(quad -> {
            TextureAtlasSprite sprite = spriteFinder.find(quad);
            if (sprite != null) {
                sprites.add(sprite.contents().name().toString());
            }
        });
        int extra = FillingExtras.get(mc.level, pos);
        boolean frontBlocked = !RedstoneBlocks.exposed(state, FillingExtra.facing(extra));
        boolean portBlocked = !RedstoneBlocks.exposed(state, FillingExtra.facing(extra).getOpposite());
        boolean frontInvalidSprite = sprites.stream()
            .anyMatch(name -> name.contains("scheduled_tick_observer_front_invalid"));
        boolean portInvalidSprite = sprites.stream()
            .anyMatch(name -> name.contains("scheduled_tick_observer_port_invalid"));
        boolean frontNormal = sprites.stream().anyMatch(name -> name.endsWith("scheduled_tick_observer_front"));
        boolean portNormal = sprites.stream().anyMatch(
            name -> name.endsWith("scheduled_tick_observer_port") || name.endsWith("scheduled_tick_observer_port_on"));
        out.add(("invalid face pos=%s host=%s extra=%s frontBlocked=%s portBlocked=%s sprites=%s")
            .formatted(pos, BuiltInRegistries.BLOCK.getKey(state.getBlock()),
                FillingExtra.describe(extra), frontBlocked, portBlocked, sprites));
        if (frontBlocked != frontInvalidSprite || frontBlocked == frontNormal) {
            out.add("invalid face FAIL observation face sprite does not follow the host shape (blocked="
                + frontBlocked + ", invalidSprite=" + frontInvalidSprite
                + ", normalSprite=" + frontNormal + ")");
        }
        if (portBlocked != portInvalidSprite || portBlocked == portNormal) {
            out.add("invalid face FAIL output face sprite does not follow the host shape (blocked="
                + portBlocked + ", invalidSprite=" + portInvalidSprite
                + ", normalSprite=" + portNormal + ")");
        }
        return out;
    }

    // ------------------------------------------------------------------
    // 场景七（0.3.0）：旁路表区块回包 REPLACE 自愈 + requiresRender 补门
    // ------------------------------------------------------------------

    /**
     * 区块回包 REPLACE 自愈回归：客户端本地残留一条服务端不存在的旁路条目，
     * 一次权威空区块回包必须把它清掉，**并且**因为被清除的位置也被标脏，section 会重画到
     * "没有残留外壳"的状态。
     * <p>
     * 有效性依赖 §双端同步 记录的顺序不变量：回包是完整快照、与 extra_update 同一条有序连接、
     * 构建与写表都在服务端主线程。这里直接投递与 {@code sendChunk} 完全相同口径的
     * {@link FillingExtraSync.ChunkPayload}（而不是调私有方法），走真实客户端接收器。
     * <p>
     * 对照组：同一机制下的正常回包仍必须把服务端条目填进客户端（基本同步不回归）。
     */
    private static List<String> runChunkSnapshotRegression(ClientGameTestContext context,
            TestSingleplayerContext sp, BlockPos origin) {
        List<String> out = new ArrayList<>();
        BlockPos stalePos = origin.offset(84, 0, 4);
        BlockPos normalPos = origin.offset(100, 0, 4);

        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level == null) {
                return;
            }
            for (BlockPos pos : new BlockPos[]{stalePos, normalPos}) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        level.setBlockAndUpdate(pos.offset(dx, -1, dz),
                            Blocks.SMOOTH_STONE.defaultBlockState());
                    }
                }
                level.setBlockAndUpdate(pos, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
                FillingExtras.storage(level).put(pos, FillingExtra.EMPTY);
            }
            // normalPos 用 raw 写入（不广播 extra_update）：客户端只能从区块回包学到它。
            FillingExtras.storage(level).put(normalPos, FillingExtra.redstone(4));
        });
        context.waitTicks(3);
        aimDownAt(context, sp, stalePos);
        context.waitFor(client ->
            client.level.getBlockState(stalePos).getBlock() == Blocks.SMOOTH_STONE_SLAB, 100);

        // 先投递一次权威空快照，排空"区块加载时自己发的请求"的在途回包（同一条有序连接）。
        // 用一个临时客户端标记 + 等待它被清掉来确认回包已真正处理；否则 waitFor 会在
        // "本来就是空"的瞬间直接返回，后续注入的残留又会被在途空包洗掉。
        context.runOnClient(client -> FillingExtras.storage(client.level).put(stalePos, FillingExtra.redstone(5)));
        sendChunkSnapshot(sp, stalePos);
        context.waitFor(client -> FillingExtra.isEmpty(FillingExtras.get(client.level, stalePos)), 100);
        if (!context.computeOnClient(client ->
                FillingExtra.isEmpty(FillingExtras.get(client.level, stalePos)))) {
            out.add("chunk-replace FAIL authoritative snapshot did not clear the drain marker");
            return out;
        }

        // 注入客户端本地残留（服务端不知道），并标脏：外壳应真的出现在网格里。
        context.runOnClient(client -> {
            FillingExtras.storage(client.level).put(stalePos, FillingExtra.redstone(5));
            FillingExtraClientSync.markDirty(stalePos);
        });
        context.waitTicks(4);
        sp.getClientWorld().waitForChunksRender();
        int shellQuads = context.computeOnClient(client ->
            countSpriteQuads(client, stalePos, "redstone_filling"));
        long node = SectionPos.asLong(stalePos);
        SectionMesh before = awaitStableMesh(context, node, 100);
        int countBefore = before == null ? -1 : meshIndexCount(before);
        if (before == null || countBefore < 0 || shellQuads <= 0) {
            out.add("chunk-replace FAIL stale entry setup invalid (mesh=" + (before != null)
                + ", indexCount=" + countBefore + ", shellQuads=" + shellQuads + ")");
            return out;
        }
        out.add("chunk-replace before: meshIndexCount=" + countBefore + " shellQuads=" + shellQuads);

        // 权威空快照：REPLACE 必须清掉本地残留，并因被清除位置标脏而重画网格。
        sendChunkSnapshot(sp, stalePos);
        context.waitFor(client -> FillingExtra.isEmpty(FillingExtras.get(client.level, stalePos)), 100);
        if (!context.computeOnClient(client ->
                FillingExtra.isEmpty(FillingExtras.get(client.level, stalePos)))) {
            out.add("chunk-replace FAIL stale entry survived the authoritative empty chunk reply");
            return out;
        }
        SectionMesh after = awaitRebuiltMesh(context, node, before, 100);
        int countAfter = meshIndexCount(after);
        out.add("chunk-replace after: sameMesh=" + (after == before) + " meshIndexCount=" + countAfter);
        if (after == before) {
            out.add("chunk-replace FAIL removed positions were not marked dirty (section never rebuilt)");
            return out;
        }
        if (countBefore == countAfter) {
            out.add("chunk-replace FAIL rebuilt mesh still contains the stale shell (indexCount unchanged "
                + countAfter + ")");
        }
        context.runOnClient(client -> client.levelRenderer.setSectionDirtyWithNeighbors(
            stalePos.getX() >> 4, stalePos.getY() >> 4, stalePos.getZ() >> 4));
        SectionMesh forced = awaitRebuiltMesh(context, node, after, 100);
        int countForced = meshIndexCount(forced);
        if (countForced != countAfter) {
            out.add("chunk-replace FAIL mesh did not converge to current data (final=" + countAfter
                + ", forced=" + countForced + ")");
        } else {
            out.add("chunk-replace OK authoritative empty reply cleared the stale entry and rebuilt the mesh");
        }

        // 对照组：正常回包仍能把服务端条目填进客户端（基本同步不回归）。
        context.runOnClient(client -> FillingExtras.storage(client.level).put(normalPos, FillingExtra.EMPTY));
        sendChunkSnapshot(sp, normalPos);
        context.waitFor(client -> FillingExtra.isRedstone(FillingExtras.get(client.level, normalPos)), 100);
        int normalExtra = context.computeOnClient(client -> FillingExtras.get(client.level, normalPos));
        if (FillingExtra.isRedstone(normalExtra) && FillingExtra.power(normalExtra) == 4) {
            out.add("chunk-replace OK normal chunk reply populated the client table");
        } else {
            out.add("chunk-replace FAIL normal chunk reply did not populate the table (got "
                + FillingExtra.describe(normalExtra) + ")");
        }
        return out;
    }

    /**
     * requiresRender 补门回归：一次**不带 UPDATE_CLIENTS(2)、不带 UPDATE_IMMEDIATE(8)** 的
     * 客户端 filling-only 写入走 {@code Level.setBlock(pos, state, 16)}。这条写入不会被
     * {@code FillingPlacementMixin} 的客户端改写门接管（只改写预测写入），状态被直接写入；
     * 但 {@code Level.setBlock} 仍会调 {@code setBlocksDirty → LevelRenderer.setBlockDirty(old,new)}，
     * 由 {@code ModelManager.requiresRender} 决定是否重画。
     * <p>
     * 同一宿主的所有 {@code filling} 状态共用一个 model group、fluid state 也不变，所以没有
     * {@code FillingRequiresRenderMixin} 时返回 false、section 永不重画；本断言会超时失败。
     */
    private static List<String> runRequiresRenderRegression(ClientGameTestContext context,
            TestSingleplayerContext sp, BlockPos pos) {
        List<String> out = new ArrayList<>();
        sp.getServer().runOnServer(server -> {
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (level == null) {
                return;
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    level.setBlockAndUpdate(pos.offset(dx, -1, dz), Blocks.SMOOTH_STONE.defaultBlockState());
                }
            }
            level.setBlockAndUpdate(pos, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
            FillingExtras.set(level, pos, FillingExtra.EMPTY);
        });
        context.waitTicks(3);
        aimDownAt(context, sp, pos);
        context.waitFor(client ->
            client.level.getBlockState(pos).getBlock() == Blocks.SMOOTH_STONE_SLAB, 100);
        long node = SectionPos.asLong(pos);
        SectionMesh before = awaitStableMesh(context, node, 100);
        if (before == null) {
            out.add("requires-render FAIL target section not visible");
            return out;
        }
        context.runOnClient(client -> {
            BlockState old = client.level.getBlockState(pos);
            client.level.setBlock(pos, FillingHelper.withFilling(old, Filling.ICE), 16);
        });
        boolean applied = context.computeOnClient(client ->
            FillingHelper.getFilling(client.level.getBlockState(pos)) == Filling.ICE);
        if (!applied) {
            out.add("requires-render FAIL client flags=16 write did not apply filling=ice");
            return out;
        }
        SectionMesh after = awaitRebuiltMesh(context, node, before, 100);
        out.add("requires-render flags=16 filling-only write: meshRebuilt=" + (after != before));
        if (after == before) {
            out.add("requires-render FAIL filling-only change did not mark the section dirty "
                + "(requiresRender returned false)");
        }
        // 还原客户端状态（同样是 direct write），不影响后续截图。
        context.runOnClient(client -> {
            client.level.setBlock(pos, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), 16);
            FillingExtraClientSync.markDirty(pos);
        });
        context.waitTicks(3);
        return out;
    }

    /** {@return 该格烘焙模型发出的、贴图名包含 needle 的 quad 数} */
    private static int countSpriteQuads(Minecraft mc, BlockPos pos, String needle) {
        BlockModelShaper shaper = mc.getBlockRenderer().getBlockModelShaper();
        TextureAtlas atlas = (TextureAtlas) mc.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS);
        SpriteFinder spriteFinder = atlas instanceof FabricSpriteAtlasTexture fabricAtlas
            ? fabricAtlas.spriteFinder() : null;
        if (spriteFinder == null) {
            return -1;
        }
        BlockState state = mc.level.getBlockState(pos);
        BlockStateModel model = shaper.getBlockModel(state);
        MutableMesh mesh = Renderer.get().mutableMesh();
        int[] count = {0};
        mesh.clear();
        ((FabricBlockStateModel) model).emitQuads(mesh.emitter(), mc.level, pos, state,
            RandomSource.create(), direction -> false);
        mesh.forEachMutable(quad -> {
            TextureAtlasSprite sprite = spriteFinder.find(quad);
            String name = sprite == null ? "" : sprite.contents().name().toString();
            if (name.contains(needle)) {
                count[0]++;
            }
        });
        return count[0];
    }

    /** 用与 {@code FillingExtraSync.sendChunk} 相同口径把该格的区块快照发给客户端。 */
    private static void sendChunkSnapshot(TestSingleplayerContext sp, BlockPos pos) {
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().isEmpty()
                ? null : server.getPlayerList().getPlayers().get(0);
            ServerLevel level = server.getLevel(Level.OVERWORLD);
            if (player == null || level == null) {
                return;
            }
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;
            Long2IntMap cells = FillingExtras.storage(level).chunk(FillingStorage.chunkKey(pos));
            int size = cells == null ? 0 : cells.size();
            long[] positions = new long[size];
            int[] values = new int[size];
            if (cells != null) {
                int index = 0;
                for (Long2IntMap.Entry entry : cells.long2IntEntrySet()) {
                    positions[index] = entry.getLongKey();
                    values[index] = entry.getIntValue();
                    index++;
                }
            }
            ServerPlayNetworking.send(player, new FillingExtraSync.ChunkPayload(
                chunkX, chunkZ, positions, values));
        });
    }

    private static SectionRenderDispatcher.RenderSection findSection(Minecraft client, long sectionNode) {
        for (SectionRenderDispatcher.RenderSection section : client.levelRenderer.getVisibleSections()) {
            if (section.getSectionNode() == sectionNode) {
                return section;
            }
        }
        return null;
    }

    /** 把玩家放到相对 feet 的偏移处，看向相对 feet 的目标点，然后截图。 */
    private static void shot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos feet,
                             double dx, double dy, double dz,
                             double tx, double ty, double tz, String name) {
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
            player.teleportTo(feet.getX() + dx, feet.getY() + dy, feet.getZ() + dz);
        });
        context.waitTicks(2);
        context.runOnClient(client -> {
            double ex = feet.getX() + dx;
            double ey = feet.getY() + dy + 1.62;   // 眼高
            double ez = feet.getZ() + dz;
            double vx = feet.getX() + tx - ex;
            double vy = feet.getY() + ty - ey;
            double vz = feet.getZ() + tz - ez;
            double horizontal = Math.sqrt(vx * vx + vz * vz);
            client.player.setYRot((float) (Math.toDegrees(Math.atan2(vz, vx)) - 90.0));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(vy, horizontal)));
            client.player.setOldPosAndRot();
        });
        context.waitTicks(4);
        sp.getClientWorld().waitForChunksRender();
        LiquidPhase.LOGGER.info("[gametest] screenshot -> {}", context.takeScreenshot(name));
    }
}
//?}
