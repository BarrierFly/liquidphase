//? if 1.21.11 {
package org.liquidphase.client;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.liquidphase.LiquidPhase;
import org.liquidphase.scheduledtick.ScheduledTickComponents;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;
import org.liquidphase.redstone.RedstoneBlocks;

/**
 * 功能展示截图（不是回归）：在 1.21.11 的真实客户端里搭一个"展厅"，逐项拍静态可展示的功能。
 * <p>
 * 用法：{@code ./gradlew :1.21.11:runClientGameTest}，截图落在
 * {@code versions/1.21.11/run-clientgametest/screenshots/}（文件名不带计数器前缀）。
 * 运行目录与常规 {@code run/} 分开，等于"无资源包"的干净客户端。
 * <p>
 * 范围与取舍（与人员 2026-12-08 确认）：
 * <ul>
 *   <li>只拍静态状态。熔岩流动、水冲落、冻结/融化/凝固、桶左键挖/倾倒、炼药锅转化、
 *       右键调档、活塞、红石逐 tick 时序等纯动态功能不拍；索引里逐条注明。</li>
 *   <li>场景统一：正午、晴天、{@code randomTickSpeed=0}（含冰/霜冰不会在拍摄期间融化）、
 *       无 HUD/手持物（三张 UI 图除外）、1920×1080。</li>
 *   <li>材料只用水以外能被玩家拿到的状态：普通、熔岩、黑曜石、冰、霜冰 0–3。
 *       不摆"仅含水"样本——那是原版含水，且水源会流进相邻的熔岩格把它变成黑曜石。</li>
 * </ul>
 * 结构：{@link #buildStudio} 一次性搭好全部场景；每张图只传送相机、必要时改时间/开关界面，
 * 然后截图。最后 {@link #verify} 把每个场景的关键状态读回来断言，避免"拍到的是错的"。
 */
public final class FeatureShowcaseTest implements FabricClientGameTest {

    private static final int WIDTH = 1920;
    private static final int HEIGHT = 1080;
    /** 世界画面的视场角；UI 图用 70，接近正常游玩。 */
    private static final int WORLD_FOV = 50;
    private static final int UI_FOV = 70;

    /** 材料总览的顺序：普通石台阶、含熔岩、含黑曜石、含冰、霜冰 0–3。 */
    private static final Filling[] MATERIAL_ORDER = {
        Filling.NONE, Filling.LAVA, Filling.OBSIDIAN, Filling.ICE,
        Filling.FROSTED_0, Filling.FROSTED_1, Filling.FROSTED_2, Filling.FROSTED_3,
    };
    private static final int MATERIAL_X0 = -60;

    /** 场景统一摆在离背景墙 5 格的一行上。 */
    private static final int ROW_Z = -5;
    private static final int WALL_Z = -10;
    private static final int FLOOR_MIN_X = -64;
    private static final int FLOOR_MAX_X = 52;
    private static final int FLOOR_MIN_Z = -12;
    private static final int FLOOR_MAX_Z = 10;

    private static final int LAVA_POOL_X = -46;
    private static final int ICE_LEAF_X = -38;
    private static final int FROSTED_X0 = -32;
    private static final int OVERLAY_X = -24;
    private static final int RAMP_X0 = -18;
    private static final int HOST_GEOMETRY_X = -6;
    private static final int CIRCUIT_X = 0;
    private static final int COMPONENTS_X = 10;
    private static final int REPEATER_STAIR_X = 17;
    private static final int COMPARATOR_X = 21;
    private static final int LOCKED_X = 27;
    private static final int OBSERVER_X = 33;
    private static final int CAULDRON_X = 40;
    /** 瞄准图用的水池，放在场景行前方、远离其他格子。 */
    private static final int WATER_POOL_X = 49;
    private static final int WATER_POOL_Z = 5;

    private final List<String> failures = new ArrayList<>();
    private static final List<Path> screenshots = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitTicks(20);
        context.runOnClient(client -> {
            client.options.hideGui = true;
            client.options.fov().set(WORLD_FOV);
            client.options.guiScale().set(2);
            // 调试界面开关会随 options 留存；先关掉，免得 UI 图左上角带一行 Targeted Fluid。
            client.debugEntries.setStatus(DebugScreenEntries.LOOKING_AT_FLUID, DebugScreenEntryStatus.NEVER);
            client.debugEntries.setOverlayVisible(false);
        });
        // 只改一次窗口大小：TakeScreenshot.withSize 会临时改渲染目标，但 GUI 的
        // guiScaledWidth 不会跟着重排，热栏/准星/调试界面会缩在左上角。
        context.getInput().resizeWindow(WIDTH, HEIGHT);
        context.waitTicks(5);

        try (TestSingleplayerContext sp = context.worldBuilder()
                .adjustSettings(settings -> {
                    settings.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                    settings.setAllowCommands(true);
                })
                .create()) {
            sp.getClientWorld().waitForChunksRender();
            context.waitFor(client -> client.player != null);

            BlockPos origin = context.computeOnClient(client -> client.player.blockPosition().immutable());
            // 1.21.11 的 gamerule 改成了 registry 名（doDaylightCycle → ADVANCE_TIME 等），
            // `/gamerule randomTickSpeed 0` 这类旧写法会被命令解析器拒绝；直接走 API。
            sp.getServer().runOnServer(server -> {
                ServerLevel level = server.getLevel(Level.OVERWORLD);
                if (level == null) {
                    throw new IllegalStateException("no overworld");
                }
                GameRules rules = level.getGameRules();
                rules.set(GameRules.RANDOM_TICK_SPEED, 0, server);
                rules.set(GameRules.ADVANCE_TIME, false, server);
                rules.set(GameRules.ADVANCE_WEATHER, false, server);
                rules.set(GameRules.SPAWN_MOBS, false, server);
                rules.set(GameRules.SEND_COMMAND_FEEDBACK, true, server);
                rules.set(GameRules.SHOW_ADVANCEMENT_MESSAGES, false, server);
                LiquidPhase.LOGGER.info("[showcase] gamerules randomTick={} advanceTime={} advanceWeather={} spawnMobs={}",
                    rules.get(GameRules.RANDOM_TICK_SPEED),
                    rules.get(GameRules.ADVANCE_TIME),
                    rules.get(GameRules.ADVANCE_WEATHER),
                    rules.get(GameRules.SPAWN_MOBS));
            });
            // 1.21.11 的命令名也改成了 snake_case；再兜底跑一遍，保证冰/霜冰不会在
            // 拍摄期间因随机刻融化（随机刻 0 是这批静态图的硬前提）。
            sp.getServer().runCommand("gamerule random_tick_speed 0");
            sp.getServer().runCommand("time set noon");
            sp.getServer().runCommand("weather clear");

            // 相机常在高处：关掉重力并开启飞行，避免 6 tick 的传送等待期间下坠。
            sp.getServer().runOnServer(server -> {
                ServerPlayer player = firstPlayer(server);
                player.getAbilities().mayfly = true;
                player.getAbilities().flying = true;
                player.onUpdateAbilities();
                player.setNoGravity(true);
            });

            sp.getServer().runOnServer(server -> buildStudio(server, origin));
            sp.getClientWorld().waitForChunksRender();
            // 含熔岩的方块会按宿主形状流出；这里等围堰里的熔岩真正积起来，再拍含熔岩图。
            context.waitTicks(40);

            for (String line : sp.getServer().computeOnServer(server -> verify(server, origin))) {
                LiquidPhase.LOGGER.info("[showcase] {}", line);
                if (line.contains("FAIL")) {
                    failures.add(line);
                }
            }

            // ---- 01 材料填充总览 ----
            shot(context, sp, origin, -56.5, 0.0, 1.0, -56.5, 0.45, ROW_Z,
                WORLD_FOV, "01_material_overview", true);

            // ---- 02/03 含熔岩楼梯：白天 + 夜间发光 ----
            shot(context, sp, origin, LAVA_POOL_X, 0.0, 0.5, LAVA_POOL_X, 0.25, ROW_Z,
                WORLD_FOV, "02_lava_stairs_day", true);
            sp.getServer().runCommand("time set midnight");
            context.waitTicks(40);
            shot(context, sp, origin, LAVA_POOL_X, 0.0, 0.5, LAVA_POOL_X, 0.25, ROW_Z,
                WORLD_FOV, "03_lava_stairs_night", true);
            sp.getServer().runCommand("time set noon");
            context.waitTicks(20);

            // ---- 04 含冰树叶 vs 普通树叶 ----
            shot(context, sp, origin, ICE_LEAF_X + 0.5, 0.0, -3.0, ICE_LEAF_X + 0.5, 0.55, ROW_Z,
                WORLD_FOV, "04_ice_leaves_vs_plain", true);

            // ---- 05 霜冰 0→3 四阶段 ----
            shot(context, sp, origin, FROSTED_X0 + 1.5, 3.0, -0.5, FROSTED_X0 + 1.5, 0.3, ROW_Z,
                WORLD_FOV, "05_frosted_stages", true);

            // ---- 06 材料覆盖层透明度 ----
            shot(context, sp, origin, OVERLAY_X + 0.5, 0.0, -2.9, OVERLAY_X + 0.5, 0.45, ROW_Z,
                WORLD_FOV, "06_overlay_transparency", true);

            // ---- 07 红石填充 16 档功率色阶 ----
            shot(context, sp, origin, RAMP_X0 + 3.5, 1.5, 1.5, RAMP_X0 + 3.5, 0.2, ROW_Z + 1,
                WORLD_FOV, "07_redstone_power_ramp", true);

            // ---- 08 不同宿主上的红石填充（宿主几何保留 + 外壳） ----
            shot(context, sp, origin, HOST_GEOMETRY_X + 1.0, 0.0, -2.2,
                HOST_GEOMETRY_X + 1.0, 0.5, ROW_Z, WORLD_FOV, "08_redstone_host_geometry", true);

            // ---- 09 红石线 → 含红石填充宿主 → 红石线 → 灯 ----
            shot(context, sp, origin, CIRCUIT_X + 2.0, 0.0, -0.8, CIRCUIT_X + 2.0, 0.45, ROW_Z,
                WORLD_FOV, "09_redstone_circuit", true);

            // ---- 10 计划刻元件总览：中继器 / 比较器 / 侦测器 ----
            shot(context, sp, origin, COMPONENTS_X + 1.0, 0.0, -2.6, COMPONENTS_X + 1.0, 0.55, ROW_Z,
                WORLD_FOV, "10_scheduled_tick_overview", true);

            // ---- 11 下半楼梯上的中继器（逐像素抬升） ----
            shot(context, sp, origin, REPEATER_STAIR_X - 2.0, 0.0, -3.3,
                REPEATER_STAIR_X, 0.6, ROW_Z, WORLD_FOV, "11_repeater_on_stairs", true);

            // ---- 12 比较器：比较 / 减法 ----
            shot(context, sp, origin, COMPARATOR_X + 0.5, 0.0, -2.6,
                COMPARATOR_X + 0.5, 0.55, ROW_Z, WORLD_FOV, "12_comparator_modes", true);

            // ---- 13 锁定中继器（基岩锁条 + 固定杆） ----
            shot(context, sp, origin, LOCKED_X - 0.9, 0.0, -3.4, LOCKED_X + 0.6, 0.55, ROW_Z,
                WORLD_FOV, "13_locked_repeater", true);

            // ---- 14 侦测器观察面 / 输出口 ----
            shot(context, sp, origin, OBSERVER_X + 0.5, 0.0, ROW_Z + 2.5,
                OBSERVER_X + 0.5, 0.5, ROW_Z, WORLD_FOV, "14_observer_faces", true);

            // ---- 15 炼药锅静态状态 ----
            shot(context, sp, origin, CAULDRON_X + 2.5, 0.0, 0.5,
                CAULDRON_X + 2.5, 0.4, ROW_Z, WORLD_FOV, "15_cauldron_lineup", true);

            // ---- 16 液体物品（桶的物品形态） ----
            liquidItemsShot(context, sp, origin);

            // ---- 17 F3 填充流体 ----
            f3Shot(context, sp, origin);

            // ---- 18 /liquidphase get 的输出 ----
            commandShot(context, sp, origin);

            // ---- 19 手持空桶瞄准液体（UI 可选图） ----
            targetingShot(context, sp, origin);

            for (String failure : failures) {
                LiquidPhase.LOGGER.info("[showcase] {}", failure);
            }
            if (!failures.isEmpty()) {
                throw new AssertionError("feature showcase produced wrong scenes: " + failures);
            }
            LiquidPhase.LOGGER.info("[showcase] done: {} screenshots", screenshots.size());
        }
    }

    // ------------------------------------------------------------------
    // 展厅
    // ------------------------------------------------------------------

    private static void buildStudio(MinecraftServer server, BlockPos o) {
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) {
            throw new IllegalStateException("no overworld");
        }
        // 纯色地板与背景墙：没有网格/砖缝，主体更清楚。
        for (int x = FLOOR_MIN_X; x <= FLOOR_MAX_X; x++) {
            for (int z = FLOOR_MIN_Z; z <= FLOOR_MAX_Z; z++) {
                set(level, o.offset(x, -1, z), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
            }
            for (int y = 0; y <= 7; y++) {
                set(level, o.offset(x, y, WALL_Z), Blocks.GRAY_CONCRETE.defaultBlockState());
            }
        }

        buildMaterialLineup(level, o);
        buildLavaPool(level, o);
        buildIceLeaves(level, o);
        buildFrostedStages(level, o);
        buildOverlayComparison(level, o);
        buildRedstoneRamp(level, o);
        buildHostGeometry(level, o);
        buildRedstoneCircuit(level, o);
        buildScheduledTickOverview(level, o);
        buildRepeaterStair(level, o);
        buildComparatorModes(level, o);
        buildLockedRepeater(level, o);
        buildObserverFaces(level, o);
        buildCauldrons(level, o);
        buildWaterPool(level, o);
        clearFrostTicks(level, o);
    }

    /**
     * 霜冰的 0→3 裂纹在 1.21.1+ 由计划刻推进（不是随机刻），几十秒就会走到融化。
     * 静态展示要的是四个阶段同时在场，所以搭完场景后把这两处霜冰附近的计划刻清掉。
     * 只清霜冰所在的区域，不碰中继器/比较器/侦测器自己的计划刻。
     */
    private static void clearFrostTicks(ServerLevel level, BlockPos o) {
        level.getBlockTicks().clearArea(BoundingBox.fromCorners(
            o.offset(MATERIAL_X0 - 1, -1, ROW_Z - 3),
            o.offset(MATERIAL_X0 + MATERIAL_ORDER.length + 1, 2, ROW_Z + 3)));
        level.getBlockTicks().clearArea(BoundingBox.fromCorners(
            o.offset(FROSTED_X0 - 1, -1, ROW_Z - 3),
            o.offset(FROSTED_X0 + 5, 2, ROW_Z + 3)));
    }

    /**
     * 材料填充总览：同一宿主（下半石台阶）上依次是普通、熔岩、黑曜石、冰、霜冰 0–3。
     * 相邻的台阶都是固体，熔岩那一格不会向两侧流出。
     */
    private static void buildMaterialLineup(ServerLevel level, BlockPos o) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        for (int i = 0; i < MATERIAL_ORDER.length; i++) {
            BlockState state = i == 0 ? slab : FillingHelper.withFilling(slab, MATERIAL_ORDER[i]);
            set(level, o.offset(MATERIAL_X0 + i, 0, ROW_Z), state);
        }
        // 熔岩那一格的前后各挡一块玻璃：玻璃是透明固体，熔岩按宿主形状流不出来，
        // 也仍然看得见。相邻的台阶本身挡住左右两侧。
        BlockPos lava = o.offset(MATERIAL_X0 + 1, 0, ROW_Z);
        set(level, lava.north(), Blocks.GLASS.defaultBlockState());
        set(level, lava.south(), Blocks.GLASS.defaultBlockState());
    }

    /**
     * 含熔岩楼梯：放在 3×3 的石头围堰里，让熔岩按宿主形状流出的行为停在围堰内，
     * 既拍到"熔岩填充会流出"，也不会烧到旁边的场景。
     */
    private static void buildLavaPool(ServerLevel level, BlockPos o) {
        BlockPos center = o.offset(LAVA_POOL_X, 0, ROW_Z);
        // 3×3 石砖台座 + 玻璃罩：台座让熔岩楼梯离开地面，玻璃挡住熔岩按形状流出，
        // 同时透明可见。夜拍时整格光从玻璃里透出来。
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                set(level, center.offset(dx, -1, dz), Blocks.STONE_BRICKS.defaultBlockState());
            }
        }
        BlockState stair = Blocks.STONE_STAIRS.defaultBlockState()
            .setValue(StairBlock.FACING, Direction.WEST);
        set(level, center, FillingHelper.withFilling(stair, Filling.LAVA));
        for (Direction direction : Direction.Plane.HORIZONTAL) {
            set(level, center.relative(direction), Blocks.GLASS.defaultBlockState());
        }
    }

    private static void buildIceLeaves(ServerLevel level, BlockPos o) {
        BlockState leaves = Blocks.OAK_LEAVES.defaultBlockState()
            .setValue(LeavesBlock.PERSISTENT, true)
            .setValue(LeavesBlock.DISTANCE, 7);
        set(level, o.offset(ICE_LEAF_X, 0, ROW_Z), FillingHelper.withFilling(leaves, Filling.ICE));
        set(level, o.offset(ICE_LEAF_X + 1, 0, ROW_Z), leaves);
    }

    private static void buildFrostedStages(ServerLevel level, BlockPos o) {
        BlockState slab = Blocks.POLISHED_BLACKSTONE_SLAB.defaultBlockState();
        for (int age = 0; age <= 3; age++) {
            set(level, o.offset(FROSTED_X0 + age, 0, ROW_Z),
                FillingHelper.withFilling(slab, Filling.frosted(age)));
        }
    }

    /** 冰落在不透明台阶、黑曜石落在半透明玻璃板上：覆盖层逐 quad 选图层。 */
    private static void buildOverlayComparison(ServerLevel level, BlockPos o) {
        set(level, o.offset(OVERLAY_X, 0, ROW_Z),
            FillingHelper.withFilling(Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Filling.ICE));
        set(level, o.offset(OVERLAY_X + 1, 0, ROW_Z),
            FillingHelper.withFilling(Blocks.GLASS_PANE.defaultBlockState(), Filling.OBSIDIAN));
    }

    /**
     * 16 档红石填充：两行各 8 格。这里刻意用静默写表（{@code Notify.NONE}）：
     * 相邻红石填充会按"线→线 -1"互相重算，一张相邻的 0–15 色阶图不可能同时是真实电路；
     * 每格的功率本身是 {@code /liquidphase set ... redstone[power=N]} 能写出的合法状态。
     */
    private static void buildRedstoneRamp(ServerLevel level, BlockPos o) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        for (int i = 0; i < 16; i++) {
            int x = RAMP_X0 + (i % 8);
            int z = ROW_Z + (i / 8 == 0 ? 0 : 2);
            set(level, o.offset(x, 0, z), slab);
        }
        for (int i = 0; i < 16; i++) {
            int x = RAMP_X0 + (i % 8);
            int z = ROW_Z + (i / 8 == 0 ? 0 : 2);
            FillingExtras.set(level, o.offset(x, 0, z), FillingExtra.redstone(i), FillingExtras.Notify.NONE);
        }
    }

    /** 楼梯 / 台阶 / 栅栏三种宿主都铺满 15 档红石外壳，用来对照"外壳按方块边界"的口径。 */
    private static void buildHostGeometry(ServerLevel level, BlockPos o) {
        BlockPos x = o.offset(HOST_GEOMETRY_X, 0, ROW_Z);
        set(level, x, Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(StairBlock.FACING, Direction.EAST));
        RedstoneBlocks.setRedstoneFillingExact(level, x, level.getBlockState(x), 15);
        set(level, x.east(), Blocks.OAK_SLAB.defaultBlockState());
        RedstoneBlocks.setRedstoneFillingExact(level, x.east(), level.getBlockState(x.east()), 15);
        set(level, x.east(2), Blocks.OAK_FENCE.defaultBlockState());
        RedstoneBlocks.setRedstoneFillingExact(level, x.east(2), level.getBlockState(x.east(2)), 15);
    }

    /**
     * 红石线 → 含红石填充的台阶 → 红石线 → 红石灯。
     * 电源最后放，让线/宿主的功率由真实邻居结算（不是手写 15）。
     * 宿主用下半砖而不是楼梯：楼梯的某一侧整面被台阶本身盖住，会按"露出面"规则拒绝输入；
     * 下半砖的四个侧面都露出，输入/输出都不受朝向影响。
     */
    private static void buildRedstoneCircuit(ServerLevel level, BlockPos o) {
        BlockPos blockPos = o.offset(CIRCUIT_X, 0, ROW_Z);
        BlockPos wireIn = blockPos.east();
        BlockPos hostPos = wireIn.east();
        BlockPos wireOut = hostPos.east();
        BlockPos lampPos = wireOut.east();

        BlockState host = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        set(level, hostPos, host);
        RedstoneBlocks.setRedstoneFilling(level, hostPos, 0);
        set(level, wireIn, Blocks.REDSTONE_WIRE.defaultBlockState());
        set(level, wireOut, Blocks.REDSTONE_WIRE.defaultBlockState());
        set(level, lampPos, Blocks.REDSTONE_LAMP.defaultBlockState());
        // 最后放电源：邻居变化会让上面三格重新结算。
        set(level, blockPos, Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    /** 三个下半砖：中继器 / 比较器 / 侦测器。 */
    private static void buildScheduledTickOverview(ServerLevel level, BlockPos o) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        placeScheduledTick(level, o.offset(COMPONENTS_X, 0, ROW_Z), slab,
            FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false);
        placeScheduledTick(level, o.offset(COMPONENTS_X + 1, 0, ROW_Z), slab,
            FillingExtra.Kind.COMPARATOR, Direction.NORTH, 0, false);
        placeScheduledTick(level, o.offset(COMPONENTS_X + 2, 0, ROW_Z), slab,
            FillingExtra.Kind.OBSERVER, Direction.SOUTH, 0, false);
    }

    /** 下半楼梯上的中继器：杆与红条要逐 1/16 像素列搭在台阶顶面。 */
    private static void buildRepeaterStair(ServerLevel level, BlockPos o) {
        BlockPos pos = o.offset(REPEATER_STAIR_X, 0, ROW_Z);
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(StairBlock.FACING, Direction.NORTH);
        set(level, pos, stair);
        ScheduledTickComponents.place(level, pos, stair, FillingExtra.Kind.REPEATER, Direction.EAST);
        // 东侧电源：中继器 FACING=EAST 的输入面朝东。
        set(level, pos.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    /** 两个比较器：左边比较模式、右边减法模式（模式差异体现在前端火把）。 */
    private static void buildComparatorModes(ServerLevel level, BlockPos o) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        placeScheduledTickWithMode(level, o.offset(COMPARATOR_X, 0, ROW_Z), slab, false);
        placeScheduledTickWithMode(level, o.offset(COMPARATOR_X + 1, 0, ROW_Z), slab, true);
    }

    /**
     * 锁定中继器：侧向真实中继器（朝东、由红石块供电）从西侧输出，把填充中继器锁住。
     * 与现有渲染回归同一套搭法——锁存只认二极管，不认红石块/红石线。
     */
    private static void buildLockedRepeater(ServerLevel level, BlockPos o) {
        BlockPos pos = o.offset(LOCKED_X, 0, ROW_Z);
        set(level, pos, Blocks.SMOOTH_STONE_SLAB.defaultBlockState());
        placeScheduledTick(level, pos, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(),
            FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false);
        BlockPos side = pos.east();
        set(level, side, Blocks.REPEATER.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST));
        set(level, side.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
    }

    /**
     * 两个侦测器：左朝南（观察面/五官朝相机），右朝北（输出口朝相机）。
     * 一个画面同时说明"五官在哪一面、输出口在哪一面"。
     */
    private static void buildObserverFaces(ServerLevel level, BlockPos o) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        // 左：观察面朝南（五官朝相机）；右：观察面朝北（输出口朝相机）。
        placeScheduledTick(level, o.offset(OBSERVER_X, 0, ROW_Z), slab,
            FillingExtra.Kind.OBSERVER, Direction.SOUTH, 0, false);
        placeScheduledTick(level, o.offset(OBSERVER_X + 1, 0, ROW_Z), slab,
            FillingExtra.Kind.OBSERVER, Direction.NORTH, 0, false);
    }

    /** 空锅 / 水锅 1–3 级 / 熔岩锅 / 细雪锅。 */
    private static void buildCauldrons(ServerLevel level, BlockPos o) {
        BlockPos x = o.offset(CAULDRON_X, 0, ROW_Z);
        set(level, x, Blocks.CAULDRON.defaultBlockState());
        for (int levelValue = 1; levelValue <= 3; levelValue++) {
            set(level, x.east(levelValue), Blocks.WATER_CAULDRON.defaultBlockState()
                .setValue(LayeredCauldronBlock.LEVEL, levelValue));
        }
        set(level, x.east(4), Blocks.LAVA_CAULDRON.defaultBlockState());
        set(level, x.east(5), Blocks.POWDER_SNOW_CAULDRON.defaultBlockState());
    }

    /** 瞄准用的水池：石头围住 1 格水源，不会流走。 */
    private static void buildWaterPool(ServerLevel level, BlockPos o) {
        BlockPos center = waterPoolCenter(o);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                set(level, center.offset(dx, 0, dz), Blocks.STONE_BRICKS.defaultBlockState());
            }
        }
        set(level, center, Blocks.WATER.defaultBlockState());
    }

    // ------------------------------------------------------------------
    // 平面图辅助
    // ------------------------------------------------------------------

    private static void placeScheduledTick(ServerLevel level, BlockPos pos, BlockState host,
                                     FillingExtra.Kind kind, Direction facing, int delay, boolean subtractMode) {
        set(level, pos, host);
        int extra = FillingExtra.scheduledTickComponent(kind, facing, delay, subtractMode, false);
        if (!ScheduledTickComponents.install(level, pos, host, extra)) {
            throw new IllegalStateException("cannot install " + kind + " at " + pos);
        }
    }

    private static void placeScheduledTickWithMode(ServerLevel level, BlockPos pos, BlockState host, boolean subtractMode) {
        set(level, pos, host);
        int extra = FillingExtra.scheduledTickComponent(FillingExtra.Kind.COMPARATOR, Direction.NORTH, 0, subtractMode, false);
        if (!ScheduledTickComponents.install(level, pos, host, extra)) {
            throw new IllegalStateException("cannot install comparator at " + pos);
        }
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
    }

    private static BlockPos waterPoolCenter(BlockPos o) {
        return o.offset(WATER_POOL_X, 0, WATER_POOL_Z);
    }

    // ------------------------------------------------------------------
    // 断言与诊断
    // ------------------------------------------------------------------

    private static List<String> verify(MinecraftServer server, BlockPos o) {
        List<String> out = new ArrayList<>();
        ServerLevel level = server.getLevel(Level.OVERWORLD);
        if (level == null) {
            out.add("FAIL no overworld");
            return out;
        }
        verifyMaterials(level, o, out);
        verifyLavaPool(level, o, out);
        verifyRamp(level, o, out);
        verifyCircuit(level, o, out);
        verifyScheduledTicks(level, o, out);
        verifyCauldrons(level, o, out);
        BlockPos poolCenter = o.offset(LAVA_POOL_X, 0, ROW_Z);
        int blockLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(poolCenter);
        if (blockLight < 15) {
            out.add("FAIL lava pool light=" + blockLight + " (expected 15)");
        }
        return out;
    }

    private static void verifyMaterials(ServerLevel level, BlockPos o, List<String> out) {
        for (int i = 0; i < MATERIAL_ORDER.length; i++) {
            BlockPos pos = o.offset(MATERIAL_X0 + i, 0, ROW_Z);
            Filling actual = FillingHelper.getFilling(level.getBlockState(pos));
            Filling expected = MATERIAL_ORDER[i];
            if (actual != expected) {
                out.add("FAIL material i=%d expected %s got %s".formatted(i, expected, actual));
            }
        }
    }

    private static void verifyLavaPool(ServerLevel level, BlockPos o, List<String> out) {
        BlockPos center = o.offset(LAVA_POOL_X, 0, ROW_Z);
        BlockState state = level.getBlockState(center);
        if (FillingHelper.getFilling(state) != Filling.LAVA) {
            out.add("FAIL lava pool center is not a lava filling: " + FillingHelper.getFilling(state));
        }
        if (!state.is(Blocks.STONE_STAIRS)) {
            out.add("FAIL lava pool center host is not stairs: " + state);
        }
    }

    private static void verifyRamp(ServerLevel level, BlockPos o, List<String> out) {
        for (int i = 0; i < 16; i++) {
            int x = RAMP_X0 + (i % 8);
            int z = ROW_Z + (i / 8 == 0 ? 0 : 2);
            int extra = FillingExtras.get(level, o.offset(x, 0, z));
            if (!FillingExtra.isRedstone(extra) || FillingExtra.power(extra) != i) {
                out.add("FAIL ramp i=%d extra=%s".formatted(i, FillingExtra.describe(extra)));
            }
        }
    }

    private static void verifyCircuit(ServerLevel level, BlockPos o, List<String> out) {
        BlockPos host = o.offset(CIRCUIT_X + 2, 0, ROW_Z);
        int extra = FillingExtras.get(level, host);
        if (!FillingExtra.isRedstone(extra)) {
            out.add("FAIL circuit host has no redstone filling: " + FillingExtra.describe(extra));
        } else if (FillingExtra.power(extra) <= 0) {
            out.add("FAIL circuit host power is 0");
        }
        BlockPos lamp = o.offset(CIRCUIT_X + 4, 0, ROW_Z);
        if (!level.getBlockState(lamp).getValue(BlockStateProperties.LIT)) {
            out.add("FAIL circuit lamp is not lit (host power=" + FillingExtra.power(extra) + ")");
        }
    }

    private static void verifyScheduledTicks(ServerLevel level, BlockPos o, List<String> out) {
        checkKind(level, o.offset(COMPONENTS_X, 0, ROW_Z), FillingExtra.Kind.REPEATER, out, "overview repeater");
        checkKind(level, o.offset(COMPONENTS_X + 1, 0, ROW_Z), FillingExtra.Kind.COMPARATOR, out, "overview comparator");
        checkKind(level, o.offset(COMPONENTS_X + 2, 0, ROW_Z), FillingExtra.Kind.OBSERVER, out, "overview observer");

        int stairExtra = FillingExtras.get(level, o.offset(REPEATER_STAIR_X, 0, ROW_Z));
        if (!FillingExtra.isScheduledTickComponent(stairExtra) || FillingExtra.kind(stairExtra) != FillingExtra.Kind.REPEATER) {
            out.add("FAIL stair repeater missing: " + FillingExtra.describe(stairExtra));
        }

        int compare = FillingExtras.get(level, o.offset(COMPARATOR_X, 0, ROW_Z));
        int subtract = FillingExtras.get(level, o.offset(COMPARATOR_X + 1, 0, ROW_Z));
        if (!FillingExtra.isScheduledTickComponent(compare) || FillingExtra.subtractMode(compare)) {
            out.add("FAIL compare-mode comparator wrong: " + FillingExtra.describe(compare));
        }
        if (!FillingExtra.isScheduledTickComponent(subtract) || !FillingExtra.subtractMode(subtract)) {
            out.add("FAIL subtract-mode comparator wrong: " + FillingExtra.describe(subtract));
        }

        int locked = FillingExtras.get(level, o.offset(LOCKED_X, 0, ROW_Z));
        if (!FillingExtra.isScheduledTickComponent(locked) || !FillingExtra.locked(locked)) {
            out.add("FAIL locked repeater not locked: " + FillingExtra.describe(locked));
        }
        // 取一帧：锁定之后不要被后面的邻居变化改回去，重复读一次。
        int lockedAgain = FillingExtras.get(level, o.offset(LOCKED_X, 0, ROW_Z));
        if (FillingExtra.locked(lockedAgain) != FillingExtra.locked(locked)) {
            out.add("FAIL locked repeater lock changed between reads");
        }

        int faceSouth = FillingExtras.get(level, o.offset(OBSERVER_X, 0, ROW_Z));
        int portSouth = FillingExtras.get(level, o.offset(OBSERVER_X + 1, 0, ROW_Z));
        if (FillingExtra.facing(faceSouth) != Direction.SOUTH) {
            out.add("FAIL observer face south facing=" + FillingExtra.describe(faceSouth));
        }
        if (FillingExtra.facing(portSouth) != Direction.NORTH) {
            out.add("FAIL observer port south facing=" + FillingExtra.describe(portSouth));
        }
    }

    private static void checkKind(ServerLevel level, BlockPos pos, FillingExtra.Kind kind,
                                  List<String> out, String label) {
        int extra = FillingExtras.get(level, pos);
        if (!FillingExtra.isScheduledTickComponent(extra) || FillingExtra.kind(extra) != kind) {
            out.add("FAIL %s missing: %s".formatted(label, FillingExtra.describe(extra)));
        }
    }

    private static void verifyCauldrons(ServerLevel level, BlockPos o, List<String> out) {
        BlockPos x = o.offset(CAULDRON_X, 0, ROW_Z);
        if (!level.getBlockState(x).is(Blocks.CAULDRON)) {
            out.add("FAIL empty cauldron missing");
        }
        for (int levelValue = 1; levelValue <= 3; levelValue++) {
            BlockState state = level.getBlockState(x.east(levelValue));
            if (!state.is(Blocks.WATER_CAULDRON)
                || state.getValue(LayeredCauldronBlock.LEVEL) != levelValue) {
                out.add("FAIL water cauldron level %d: %s".formatted(levelValue, state));
            }
        }
        if (!level.getBlockState(x.east(4)).is(Blocks.LAVA_CAULDRON)) {
            out.add("FAIL lava cauldron missing");
        }
        if (!level.getBlockState(x.east(5)).is(Blocks.POWDER_SNOW_CAULDRON)) {
            out.add("FAIL powder snow cauldron missing");
        }
    }

    // ------------------------------------------------------------------
    // 相机与特殊截图
    // ------------------------------------------------------------------

    private static void shot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos origin,
                             double dx, double dy, double dz, double tx, double ty, double tz,
                             int fov, String name, boolean hideHud) {
        shot(context, sp, origin, dx, dy, dz, tx, ty, tz, fov, name, hideHud, false);
    }

    /** 把玩家放到相对 origin 的偏移处，看向相对 origin 的目标点，然后截图。 */
    private static void shot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos origin,
                             double dx, double dy, double dz, double tx, double ty, double tz,
                             int fov, String name, boolean hideHud, boolean clearToasts) {
        context.runOnClient(client -> {
            client.options.hideGui = hideHud;
            client.options.fov().set(fov);
        });
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = firstPlayer(server);
            player.teleportTo(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
        });
        context.waitTicks(2);
        context.runOnClient(client -> {
            double ex = origin.getX() + dx;
            double ey = origin.getY() + dy + 1.62;
            double ez = origin.getZ() + dz;
            double vx = origin.getX() + tx - ex;
            double vy = origin.getY() + ty - ey;
            double vz = origin.getZ() + tz - ez;
            double horizontal = Math.sqrt(vx * vx + vz * vz);
            client.player.setYRot((float) (Math.toDegrees(Math.atan2(vz, vx)) - 90.0));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(vy, horizontal)));
            client.player.setOldPosAndRot();
        });
        context.waitTicks(4);
        sp.getClientWorld().waitForChunksRender();
        if (clearToasts) {
            context.runOnClient(client -> client.getToastManager().clear());
        }
        capture(context, name);
    }

    /** 热栏里的水/熔岩"液体物品"（桶的物品形态被本 mod 换成水滴贴图）与空桶对照。 */
    private static void liquidItemsShot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos origin) {
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = firstPlayer(server);
            player.getInventory().setItem(0, new ItemStack(Items.WATER_BUCKET));
            player.getInventory().setItem(1, new ItemStack(Items.LAVA_BUCKET));
            player.getInventory().setItem(2, new ItemStack(Items.BUCKET));
            player.getInventory().setItem(4, new ItemStack(Items.GLASS_BOTTLE));
            player.getInventory().setSelectedSlot(0);
        });
        context.runOnClient(client -> {
            client.setScreen(null);
            client.options.hideGui = false;
            client.options.guiScale().set(3);
            client.options.fov().set(UI_FOV);
            client.debugEntries.setOverlayVisible(false);
            client.getToastManager().clear();
            client.gui.getChat().clearMessages(true);
        });
        // 热栏 + 手持水物品（液体物品的物品形态）一起入镜；背景仍取材料总览，读者能对上同一批方块。
        shot(context, sp, origin, -56.5, 0.0, 1.5, -56.5, 0.45, ROW_Z,
            UI_FOV, "16_liquid_items", false, true);
    }

    /** F3：把"看向的流体"这一项固定显示，再瞄准含黑曜石填充的石台阶。 */
    private static void f3Shot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos origin) {
        context.runOnClient(client -> {
            client.options.hideGui = false;
            client.options.fov().set(UI_FOV);
            client.options.guiScale().set(2);
            client.getToastManager().clear();
            client.gui.getChat().clearMessages(true);
            client.debugEntries.loadProfile(DebugScreenProfile.DEFAULT);
            client.debugEntries.setStatus(DebugScreenEntries.LOOKING_AT_FLUID, DebugScreenEntryStatus.ALWAYS_ON);
            client.debugEntries.setOverlayVisible(true);
        });
        shot(context, sp, origin, OVERLAY_X, 0.0, -2.0, OVERLAY_X, 0.3, ROW_Z,
            UI_FOV, "17_f3_fluid_state", false, true);
        context.runOnClient(client -> {
            client.debugEntries.setStatus(DebugScreenEntries.LOOKING_AT_FLUID, DebugScreenEntryStatus.NEVER);
            client.debugEntries.setOverlayVisible(false);
        });
    }

    /** 以玩家身份执行 /liquidphase get，拍命令输出（聊天栏）。 */
    private static void commandShot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos origin) {
        context.runOnClient(client -> {
            client.options.hideGui = false;
            client.options.fov().set(UI_FOV);
            client.options.guiScale().set(2);
            client.getToastManager().clear();
            client.gui.getChat().clearMessages(true);
        });
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = firstPlayer(server);
            BlockPos target = origin.offset(MATERIAL_X0 + 2, 0, ROW_Z);
            int result;
            try {
                result = server.getCommands().getDispatcher().execute(
                    "liquidphase get %d %d %d".formatted(target.getX(), target.getY(), target.getZ()),
                    player.createCommandSourceStack());
            } catch (CommandSyntaxException e) {
                throw new IllegalStateException("liquidphase get failed", e);
            }
            LiquidPhase.LOGGER.info("[showcase] /liquidphase get returned {}", result);
        });
        shot(context, sp, origin, MATERIAL_X0 + 4.0, 0.0, 1.0, MATERIAL_X0 + 3.5, 0.4, ROW_Z,
            UI_FOV, "18_command_get", false, true);
    }

    /** 手持空桶瞄准水源：演示"流体射线"的静态构图（射线本身是动态判定）。 */
    private static void targetingShot(ClientGameTestContext context, TestSingleplayerContext sp, BlockPos origin) {
        BlockPos water = waterPoolCenter(origin);
        context.runOnClient(client -> {
            client.options.hideGui = false;
            client.options.fov().set(UI_FOV);
            client.options.guiScale().set(2);
            client.getToastManager().clear();
            client.gui.getChat().clearMessages(true);
        });
        sp.getServer().runOnServer(server -> {
            ServerPlayer player = firstPlayer(server);
            player.getInventory().setItem(0, new ItemStack(Items.BUCKET));
            player.getInventory().setSelectedSlot(0);
            player.teleportTo(water.getX() + 0.5, origin.getY(), water.getZ() + 2.2);
        });
        context.waitTicks(2);
        context.runOnClient(client -> {
            double ex = water.getX() + 0.5;
            double ey = origin.getY() + 1.62;
            double ez = water.getZ() + 2.2;
            double vx = water.getX() + 0.5 - ex;
            double vy = origin.getY() + 1.2 - ey;
            double vz = water.getZ() + 0.5 - ez;
            double horizontal = Math.sqrt(vx * vx + vz * vz);
            client.player.setYRot((float) (Math.toDegrees(Math.atan2(vz, vx)) - 90.0));
            client.player.setXRot((float) -Math.toDegrees(Math.atan2(vy, horizontal)));
            client.player.setOldPosAndRot();
        });
        context.waitTicks(4);
        sp.getClientWorld().waitForChunksRender();
        capture(context, "19_liquid_targeting");
    }

    private static void capture(ClientGameTestContext context, String name) {
        Path path = context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix());
        LiquidPhase.LOGGER.info("[showcase] screenshot -> {}", path);
        screenshots.add(path);
    }

    private static ServerPlayer firstPlayer(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty()) {
            throw new IllegalStateException("no player");
        }
        return players.get(0);
    }
}
//?}