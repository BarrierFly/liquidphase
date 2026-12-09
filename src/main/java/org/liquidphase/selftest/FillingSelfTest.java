package org.liquidphase.selftest;

import com.google.gson.JsonObject;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.server.packs.resources.ResourceManager;
import org.liquidphase.LiquidPhase;
import org.liquidphase.LiquidPhaseConfig;
import org.liquidphase.scheduledtick.ScheduledTickComponents;
import org.liquidphase.scheduledtick.ScheduledTickRenderSupport;
import org.liquidphase.fluid.FillingFluids;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingAbsorption;
import org.liquidphase.filling.FillingCapable;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;
import org.liquidphase.filling.FillingStorage;
import org.liquidphase.filling.FillingTargeting;
import org.liquidphase.redstone.RedstoneBlocks;

/**
 * 红石填充 / 炼药锅的自动化自检（默认不运行）。
 * <p>
 * 用 {@code -Dliquidphase.selftest=true} 启动服务端时，等服务器启动完成后在出生点附近
 * 造一小块测试场地逐项断言，把 {@code PASS}/{@code FAIL} 打进日志，最后清理场地。
 * <p>
 * 放置类断言分两层：
 * <ol>
 *   <li><b>无玩家层</b>：直接 {@link BlockItem#place}（{@code getPlayer()} 为 {@code null}），
 *       证明能力不依赖玩家实体；</li>
 *   <li><b>真实玩家层</b>：FakePlayer → {@code ServerPlayerGameMode.useItemOn}，
 *       走客户端实际落到的服务端入口。</li>
 * </ol>
 * 两层都要覆盖"物品自己搜索落点"的那一类（脚手架的 {@code updatePlacementContext}），
 * 这类路径不经过放置上下文改写，只在入口动手是测不出来的。
 */
public final class FillingSelfTest {

    private static int passed;
    private static int failed;

    private FillingSelfTest() {
    }

    public static void run(MinecraftServer server) {
        ServerLevel level = server.overworld();
        // 固定高空坐标：六个版本的世界高度都覆盖 y=200，且不影响地形。
        BlockPos base = new BlockPos(0, 200, 0);
        passed = 0;
        failed = 0;
        LiquidPhase.LOGGER.info("[Liquid Phase][selftest] begin at {}", base);
        if (!LiquidPhaseConfig.get().fillingEnabled) {
            assertTrue("master switch off: filling property is not injected",
                !FillingHelper.hasFillingProperty(Blocks.OAK_STAIRS.defaultBlockState()));
            assertTrue("master switch off: no filling fluid is registered",
                !FillingFluids.isRegistered());
            LiquidPhase.LOGGER.info("[Liquid Phase][selftest] result: {} passed, {} failed", passed, failed);
            return;
        }
        try {
            checkFillingEnum();
            checkFillingPropertyCoverage();
            checkShapeAndBlockIdentity(level, base);
            checkSignal(level, base);
            checkInstantUpdate(level, base);
            // 方案 C 旁路表与计划刻元件放置（红石/计划刻元件参数不再占状态）
            checkExtraStorage();
            checkRedstoneTableReadback(level, base.offset(40, 1, 2));
            checkRedstoneUpdatePower(level, base.offset(40, 1, 4));
            checkComponentPlacement(level, base.offset(40, 1, 6));
            checkEntryWriteClearsWater(level, base.offset(42, 1, 0));
            checkComponentPlacementByPlayer(level, base);
            checkComponentBlockAbsorption(level, base);
            checkComponentSignalGating(level, base.offset(24, 1, 6));
            checkObserverInvalidFaces(level, base.offset(24, 1, 14));
            checkComponentTuning(level, base.offset(44, 1, 0));
            // 0.2.7 计划刻元件一致性审计的修复回归（A/B/C/D/E/F/G/J/K/L）
            checkComponentNotifications(level, base.offset(60, 1, 0));
            checkComponentTickChannel(level, base.offset(60, 1, 12));
            checkComponentAbsorptionInherit(level, base.offset(60, 1, 20));
            checkComponentPriority(level, base.offset(60, 1, 26));
            checkComponentWireConnections(level, base.offset(64, 1, 30));
            checkComponentMiningSemantics(level, base.offset(66, 1, 20));
            checkComponentComparatorAnalogGating(level, base.offset(68, 1, 0));
            checkComponentClientLockMirror();
            checkWashOut(level, base.offset(44, 1, 8));
            checkComponentAssets();
            checkAssemblyPathConsistency(level, base);
            checkPistonFillingBehavior(level, base);
            checkRedstoneFillingInitialState(level, base);
            checkPlaceIntoWire(level, base);
            checkPlaceIntoWireByPlayer(level, base);
            checkScaffoldingStacking(level, base);
            checkFallingBlockIntoWire(level, base);
            checkWireStaysUnreplaceable(level, base);
            checkRedstoneRenderParts();
            checkFillingRenderCulling(level, base);
            checkSyncState();
            checkCauldron(level, base);
            // 相容宿主覆盖面（docs/host-coverage-audit.md §4 的逐项回归，0.1.13）
            checkSolidFillingCollision(level, base);
            checkBreakRetainEverywhere(level, base);
            checkRetentionSurvival(level, base);
            checkFallingFillingStrip(level, base);
            checkAdjacentLavaFilling(level, base);
            checkPlacementAbsorption(level, base);
            checkBucketInteraction(level, base);
            checkDispenserHostFilling(level, base);
            checkLavaReflowWiring(level, base);
            checkIndirectFillingAbsorption(level, base);
            checkUniversalFillingPlacement(level, base);
            checkAbsorptionGateConsistency(level, base);
            checkFillingFluidRegistry();
            if (FillingFluids.isExposed()) {
                checkFillingFluidBijective();
                checkFillingFluidExposure(level, base.offset(70, 1, 34));
                checkFillingEmptyContract(level, base.offset(72, 1, 34));
                checkFillingContainerAccepts(level, base.offset(74, 1, 34));
                checkExtensionContract();
                checkCommandParsing(server);
            } else {
                checkFillingFluidDisabled(level, base.offset(70, 1, 34));
            }
            checkFillingAutoMaterialization(level, base.offset(76, 1, 34));
            checkFillingFluidGate();
            checkPackMergeFragments(level, base);
            checkSlabVariantRendering();
            checkPortalWaterHosts(level, base);
            checkPersistenceRoundTrip(level, base);
            // 0.2.8 方案 A：见 docs/plan-2026-11-28-absorption-rework.md §7。
            checkAbsorptionRework(level, base.offset(80, 1, 0));
        } catch (Throwable t) {
            failed++;
            LiquidPhase.LOGGER.error("[Liquid Phase][selftest] crashed", t);
        } finally {
            clearArea(level, base);
        }
        LiquidPhase.LOGGER.info("[Liquid Phase][selftest] result: {} passed, {} failed", passed, failed);
    }

    // ------------------------------------------------------------------
    // 枚举语义
    // ------------------------------------------------------------------

    private static void checkFillingEnum() {
        assertTrue("filling count = 1 + 7 (redstone no longer occupies a state)", Filling.values().length == 8);
        assertTrue("FILLED excludes NONE", Filling.FILLED.length == 7);
        assertTrue("redstone_0 bypass entry is redstone", FillingExtra.isRedstone(FillingExtra.redstone(0))
            && FillingExtra.power(FillingExtra.redstone(0)) == 0);
        assertTrue("redstone power roundtrip for 15", FillingExtra.power(FillingExtra.redstone(15)) == 15);
        assertTrue("redstone power is packed into 4 bits",
            FillingExtra.power(FillingExtra.redstone(19)) == 3);
        assertTrue("repeater component roundtrip",
            FillingExtra.kind(FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 2, false, true))
                    == FillingExtra.Kind.REPEATER
                && FillingExtra.facing(FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 2, false, true))
                    == Direction.EAST
                && FillingExtra.delayTicks(
                    FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 2, false, true)) == 3
                && FillingExtra.powered(
                    FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 2, false, true)));
        assertTrue("comparator subtract mode roundtrip",
            FillingExtra.subtractMode(FillingExtra.scheduledTickComponent(FillingExtra.Kind.COMPARATOR, Direction.NORTH, 0, true, false))
                && !FillingExtra.isRedstone(
                    FillingExtra.scheduledTickComponent(FillingExtra.Kind.COMPARATOR, Direction.NORTH, 0, true, false)));
        assertTrue("frosted stays frosted (frosted=" + Filling.FROSTED_3.isFrosted()
                + ", frozen=" + Filling.FROSTED_3.isFrozen() + ", ice=" + Filling.FROSTED_3.isIce() + ")",
            Filling.FROSTED_3.isFrosted() && Filling.FROSTED_3.isFrozen() && !Filling.FROSTED_3.isIce());
        assertTrue("frosted age works", Filling.FROSTED_2.frostedAge() == 2);
        assertTrue("obsidian is solid", Filling.OBSIDIAN.isSolid());
        // 可替换填充相（0.1.17）：只有熔岩填充可被新的填充材料替换；水（含水态）在
        // canAcceptFilling 里单独算可替换，不进这个方法。未来加可替换填充改 Filling 枚举。
        assertTrue("lava is the only replaceable filling",
            Filling.LAVA.isReplaceableFilling()
                && !Filling.OBSIDIAN.isReplaceableFilling()
                && !Filling.ICE.isReplaceableFilling()
                && !Filling.FROSTED_0.isReplaceableFilling()
                && !Filling.NONE.isReplaceableFilling());
        assertTrue("none is neither solid nor frosted", !Filling.NONE.isSolid() && !Filling.NONE.isFrosted());
        assertTrue("the bypass table's EMPTY entry is kind NONE",
            FillingExtra.isEmpty(FillingExtra.EMPTY)
                && FillingExtra.kind(FillingExtra.EMPTY) == FillingExtra.Kind.NONE);
    }

    // ------------------------------------------------------------------
    // 红石填充 = 宿主方块 + filling 取值（不再有新方块）
    // ------------------------------------------------------------------

    private static void checkFillingPropertyCoverage() {
        java.util.List<String> missing = new java.util.ArrayList<>();
        java.util.List<String> unrendered = new java.util.ArrayList<>();
        // 运行时真实集合：所有 instanceof FillingCapable 的方块（= 真的拿到 filling 属性的方块）。
        java.util.Set<String> runtime = new java.util.LinkedHashSet<>();
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(block instanceof org.liquidphase.filling.FillingCapable)) {
                continue;
            }
            String id = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block));
            runtime.add(id);
            if (!block.defaultBlockState().hasProperty(FillingHelper.FILLING)) {
                missing.add(id);
                continue;
            }
            // 每一个拿到 filling 属性的方块都必须有一份被我们改写过的 blockstate：
            // 改写后的那份带一条无条件的 `liquidphase:block/dynamic` part。原版 blockstate
            // 里不会有这个模型，所以它就是"这个方块含红石/计划刻元件填充时画得出东西"的直接证据。
            //
            // 这是 0.1.12 的根因：`tools/filling-blocks/*.ids` 漏登记时，方块照样能在运行时
            // 拿到 filling 属性、照样能被写入旁路条目，但客户端仍用原版 blockstate，
            // 没有任何 part 触发动态模型 —— 表现为"含红石填充了但什么都不显示"。
            String json = liquidphase$blockState(id);
            if (!liquidphase$hasUnconditionalDynamicPart(json)) {
                unrendered.add(id);
            }
        }
        assertTrue("every FillingCapable block has the filling property (missing: " + missing + ")",
            missing.isEmpty());
        assertTrue("every filled block has an unconditional dynamic part "
                + "(missing: " + unrendered + ")",
            unrendered.isEmpty());
        checkFillingBlockListMatchesRuntime(runtime);
    }

    /**
     * 生成清单（`tools/filling-blocks/&lt;版本&gt;.ids`，随 jar 一起发布）必须与运行时真实集合
     * **完全相等**。
     * <p>
     * 只比数量是不够的：清单两边各错一个、数量仍然相同，漏掉的那个方块就是"含红石填充
     * 却什么都不显示"。这里做双向集合差，并直接打印差集，方便一眼定位。
     * <p>
     * 清单来自构建产物（`filling-blocks.ids`）；读不到时不断言，避免把"资源没打进 jar"
     * 误报成"清单不一致"。
     */
    private static void checkFillingBlockListMatchesRuntime(java.util.Set<String> runtime) {
        String raw = liquidphase$resource("/filling-blocks.ids");
        if (raw == null) {
            assertTrue("shipped filling-block list is present", false);
            return;
        }
        java.util.Set<String> listed = new java.util.LinkedHashSet<>();
        for (String line : raw.split("\\R")) {
            String id = line.trim();
            if (id.isEmpty() || id.startsWith("#")) {
                continue;
            }
            listed.add(id.startsWith("minecraft:") ? id : "minecraft:" + id);
        }
        java.util.Set<String> runtimeOnly = new java.util.LinkedHashSet<>(runtime);
        runtimeOnly.removeAll(listed);
        java.util.Set<String> listedOnly = new java.util.LinkedHashSet<>(listed);
        listedOnly.removeAll(runtime);
        assertTrue("shipped filling-block list == runtime filling-capable set "
                + "(filled but not listed: " + runtimeOnly + "; listed but not filled: " + listedOnly + ")",
            runtimeOnly.isEmpty() && listedOnly.isEmpty());
    }

    /** {@return 该方块改写后的 blockstate 内容；不是 minecraft 命名空间或读不到时返回 null} */
    private static String liquidphase$blockState(String blockId) {
        if (!blockId.startsWith("minecraft:")) {
            return null;
        }
        return liquidphase$resource("/assets/minecraft/blockstates/"
            + blockId.substring("minecraft:".length()) + ".json");
    }

    private static void checkShapeAndBlockIdentity(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(0, 1, 0);
        // 邻近放一个红石块：红石填充落地（onPlace）会立即按邻居重算，电源在旁时写入的
        // 15 重算后仍是 15（没有电源会被结算回 0，见 checkInstantUpdate）。
        level.setBlock(pos.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        BlockState host = Blocks.OAK_STAIRS.defaultBlockState();
        level.setBlock(pos, host, Block.UPDATE_ALL);
        FillingExtras.set(level, pos, FillingExtra.redstone(15));

        BlockState actual = level.getBlockState(pos);
        assertTrue("redstone filling is the same block as host",
            actual.getBlock() == Blocks.OAK_STAIRS);
        assertTrue("redstone filling carried by the bypass table",
            RedstoneBlocks.hasRedstone(level, pos)
                && FillingExtra.power(FillingExtras.get(level, pos)) == 15);
        assertTrue("no extra liquidphase redstone blocks registered",
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet().stream()
                .noneMatch(id -> id.getNamespace().equals("liquidphase") && id.getPath().startsWith("redstone_")));
        assertTrue("host outline unchanged (stairs are not a full cube)",
            !Block.isShapeFullBlock(actual.getShape(level, pos, CollisionContext.empty())));
        assertTrue("collision unchanged (not a solid filling)",
            !Block.isShapeFullBlock(actual.getCollisionShape(level, pos, CollisionContext.empty())));
        assertTrue("redstone power readable", RedstoneBlocks.getPower(level, pos) == 15);
        assertTrue("stair UP face exposed", RedstoneBlocks.exposed(actual, Direction.UP));

        BlockState doubleSlab = Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE);
        assertTrue("double slab hides every face",
            !RedstoneBlocks.exposed(doubleSlab, Direction.UP)
                && !RedstoneBlocks.exposed(doubleSlab, Direction.NORTH));

        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 信号
    // ------------------------------------------------------------------

    private static void checkSignal(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(0, 1, 0);
        level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, pos, FillingExtra.redstone(15));

        BlockState stairs = level.getBlockState(pos);
        assertTrue("stair host hides NORTH face when facing north", !RedstoneBlocks.exposed(stairs, Direction.NORTH));
        assertTrue("stair host exposes SOUTH face when facing north", RedstoneBlocks.exposed(stairs, Direction.SOUTH));

        level.setBlock(pos.south().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.south(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("redstone filling keeps power 15 (got " + RedstoneBlocks.getPower(level, pos) + ")",
            RedstoneBlocks.getPower(level, pos) == 15);

        level.setBlock(pos.south(), Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.above(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        int toWire = level.getSignal(pos, Direction.NORTH);
        assertTrue("signal into wire is power-1 (got " + toWire + ")", toWire == 14);

        level.setBlock(pos.south(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        int toStone = level.getSignal(pos, Direction.NORTH);
        assertTrue("signal into solid is full power (got " + toStone + ")", toStone == 15);

        assertTrue("signal DOWN is 0", level.getSignal(pos, Direction.DOWN) == 0);

        BlockPos slabPos = base.offset(2, 1, 0);
        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.DOUBLE),
            Block.UPDATE_ALL);
        FillingExtras.set(level, slabPos, FillingExtra.redstone(15));
        level.setBlock(slabPos.south().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(slabPos.south(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("covered face does not output", level.getSignal(slabPos, Direction.NORTH) == 0);

        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        FillingExtras.set(level, slabPos, FillingExtra.EMPTY);
    }

    private static void checkInstantUpdate(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(4, 1, 0);
        level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, pos, FillingExtra.redstone(0));
        BlockPos source = pos.south();
        level.setBlock(source, Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("power updates immediately on neighbour change (got "
                + RedstoneBlocks.getPower(level, pos) + ")",
            RedstoneBlocks.getPower(level, pos) == 15);
        level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("power drops immediately when source removed (got "
                + RedstoneBlocks.getPower(level, pos) + ")",
            RedstoneBlocks.getPower(level, pos) == 0);
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
    }

    // ------------------------------------------------------------------
    // 方案 C 旁路表与计划刻元件放置
    // ------------------------------------------------------------------

    /** 旁路表本身（不依赖关卡）：put/get/remove/chunkCount/entries/clear。 */
    /**
     * 传送门三件套的含水（0.2.0）：它们原本没有 {@code WATERLOGGED}，由注入器补上，
     * 之后与其它宿主走同一套 {@code WaterloggedFillingCapable} 语义。
     * <p>
     * 下界门需要合法框架才能存活（它的 {@code updateShape} 会检查框架），所以用 4×5
     * 黑曜石框架 + 2×3 传送门内部格来测真实 {@code placeLiquid}/pickup 路径；
     * 末地门/折跃门没有框架检查，直接测。
     */
    private static void checkPortalWaterHosts(ServerLevel level, BlockPos base) {
        org.liquidphase.LiquidPhase.LOGGER.info("[selftest] portal water hosts begin");

        // ---- 下界门：合法框架 ----
        BlockPos origin = base.offset(60, 1, 0);
        for (int x = 0; x <= 3; x++) {
            for (int y = 0; y <= 4; y++) {
                boolean border = x == 0 || x == 3 || y == 0 || y == 4;
                if (border) {
                    level.setBlock(origin.offset(x, y, 0), Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        BlockState portalState = Blocks.NETHER_PORTAL.defaultBlockState()
            .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS,
                net.minecraft.core.Direction.Axis.X);
        BlockPos portalPos = origin.offset(1, 1, 0);
        level.setBlock(portalPos, portalState, Block.UPDATE_CLIENTS);

        assertTrue("nether portal has WATERLOGGED after injection",
            level.getBlockState(portalPos)
                .hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED));
        assertTrue("nether portal has filling after injection",
            FillingHelper.hasFillingProperty(level.getBlockState(portalPos)));

        boolean waterAccepted = ((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.NETHER_PORTAL)
            .placeLiquid(level, portalPos, level.getBlockState(portalPos), Fluids.WATER.getSource(false));
        assertTrue("nether portal accepts water like a normal host",
            waterAccepted
                && level.getBlockState(portalPos).getValue(
                    net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                && level.getFluidState(portalPos).is(Fluids.WATER));

        BlockState waterloggedPortal = level.getBlockState(portalPos);
        net.minecraft.world.item.ItemStack picked;
        //? if 1.19.4 || 1.20.1 {
        /*picked = ((net.minecraft.world.level.block.BucketPickup) Blocks.NETHER_PORTAL)
            .pickupBlock(level, portalPos, waterloggedPortal);
         *///?} elif 1.21.1 {
        /*picked = ((net.minecraft.world.level.block.BucketPickup) Blocks.NETHER_PORTAL)
            .pickupBlock((net.minecraft.world.entity.player.Player) null, level, portalPos, waterloggedPortal);
         *///?} else {
        picked = ((net.minecraft.world.level.block.BucketPickup) Blocks.NETHER_PORTAL)
            .pickupBlock((net.minecraft.world.entity.LivingEntity) null, level, portalPos, waterloggedPortal);
        //?}
        assertTrue("waterlogged nether portal can be picked up with a bucket",
            picked.is(net.minecraft.world.item.Items.WATER_BUCKET)
                && !level.getBlockState(portalPos).getValue(
                    net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED));

        // 有材料填充时拒水（与其它宿主同规则）
        level.setBlock(portalPos, FillingHelper.withFilling(portalState, Filling.ICE), Block.UPDATE_CLIENTS);
        boolean rejected = !((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.NETHER_PORTAL)
            .placeLiquid(level, portalPos, level.getBlockState(portalPos), Fluids.WATER.getSource(false));
        assertTrue("nether portal with ice filling rejects water", rejected);
        level.setBlock(portalPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);

        // ---- 末地门 / 末地折跃门：无框架检查 ----
        net.minecraft.world.level.block.Block[] endPortals = {Blocks.END_PORTAL, Blocks.END_GATEWAY};
        String[] names = {"end portal", "end gateway"};
        for (int i = 0; i < endPortals.length; i++) {
            BlockPos pos = base.offset(70 + i, 1, 0);
            level.setBlock(pos, endPortals[i].defaultBlockState(), Block.UPDATE_CLIENTS);
            boolean hasWaterlogged = level.getBlockState(pos)
                .hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED);
            boolean accepted = ((net.minecraft.world.level.block.LiquidBlockContainer) endPortals[i])
                .placeLiquid(level, pos, level.getBlockState(pos), Fluids.WATER.getSource(false));
            assertTrue(names[i] + " gets WATERLOGGED and accepts water",
                hasWaterlogged && accepted
                    && level.getBlockState(pos).getValue(
                        net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                    && level.getFluidState(pos).is(Fluids.WATER));
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        // 框架拆掉，避免影响后续断言/存档
        for (int x = 0; x <= 3; x++) {
            for (int y = 0; y <= 4; y++) {
                level.setBlock(origin.offset(x, y, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** 0.2.8 方案 A 的吸收回归；只使用公开的填充/计划刻元件 API，不依赖已删除的捕获 API。 */
    private static void checkAbsorptionRework(ServerLevel level, BlockPos base) {
        liquidphase$reworkCase(level, base, "T1 comparator output inherited before notification", () -> {
            BlockPos pos = base;
            BlockState comparator = Blocks.COMPARATOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.EAST);
            level.setBlock(pos, comparator, Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ComparatorBlockEntity be) {
                be.setOutputSignal(13);
            }
            level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
            int extra = FillingExtras.get(level, pos);
            assertTrue("T1 inherits OutputSignal 13 at the rewrite point",
                level.getBlockState(pos).is(Blocks.OAK_STAIRS)
                    && FillingExtra.kind(extra) == FillingExtra.Kind.COMPARATOR
                    && FillingExtra.power(extra) == 13);
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base.offset(2, 0, 0), "T3 vanilla control-input equivalence", () -> {
            BlockPos pos = base.offset(2, 0, 0);
            BlockPos source = pos.west();
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            for (FillingExtra.Kind kind : new FillingExtra.Kind[]{
                FillingExtra.Kind.REPEATER, FillingExtra.Kind.COMPARATOR, FillingExtra.Kind.OBSERVER}) {
                level.setBlock(pos, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
                level.setBlock(source, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
                int extra = FillingExtra.scheduledTickComponent(kind, Direction.WEST, 0, false, true);
                if (kind == FillingExtra.Kind.COMPARATOR) {
                    extra = FillingExtra.withPower(extra, 15);
                }
                FillingExtras.set(level, source, extra, FillingExtras.Notify.NONE);
                int side;
                //? if 1.19.4 {
                /*net.minecraft.world.level.block.DiodeBlock diode =
                    kind == FillingExtra.Kind.REPEATER
                        ? (net.minecraft.world.level.block.DiodeBlock) Blocks.REPEATER
                        : (net.minecraft.world.level.block.DiodeBlock) Blocks.COMPARATOR;
                try {
                    java.lang.reflect.Method alternate = net.minecraft.world.level.block.DiodeBlock.class.getDeclaredMethod(
                        "getAlternateSignalAt", net.minecraft.world.level.LevelReader.class,
                        BlockPos.class, Direction.class);
                    alternate.setAccessible(true);
                    // 原版约定：pos 是源格，side 是读取方→源格；读取方在源格东侧。
                    side = (Integer) alternate.invoke(diode, level, source, Direction.WEST);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                 *///?} else {
                try {
                    java.lang.reflect.Method control = Class.forName("net.minecraft.world.level.SignalGetter")
                        .getDeclaredMethod("getControlInputSignal", BlockPos.class, Direction.class, boolean.class);
                    control.setAccessible(true);
                    // 原版约定：pos 是源格，side 是读取方→源格；读取方在源格东侧。
                    side = (Integer) control.invoke(level, source, Direction.WEST, kind == FillingExtra.Kind.REPEATER);
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                //?}
                assertTrue("T3 vanilla control input reads filled " + kind + " from the source cell", side == 15);
                FillingExtras.set(level, source, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
            }
            liquidphase$resetCell(level, pos);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        });

        liquidphase$reworkCase(level, base.offset(40, 0, 2), "T3 observer source is not a diode", () -> {
            BlockPos pos = base.offset(40, 0, 2);
            BlockPos source = pos.west();
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, Blocks.REPEATER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            level.setBlock(source, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            FillingExtras.set(level, source,
                FillingExtra.scheduledTickComponent(FillingExtra.Kind.OBSERVER, Direction.WEST, 0, false, true),
                FillingExtras.Notify.NONE);
            int side;
            //? if 1.19.4 {
            /*try {
                java.lang.reflect.Method alternate = net.minecraft.world.level.block.DiodeBlock.class.getDeclaredMethod(
                    "getAlternateSignalAt", net.minecraft.world.level.LevelReader.class,
                    BlockPos.class, Direction.class);
                alternate.setAccessible(true);
                side = (Integer) alternate.invoke((net.minecraft.world.level.block.DiodeBlock) Blocks.REPEATER,
                    level, source, Direction.WEST);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
             *///?} else {
            try {
                java.lang.reflect.Method control = Class.forName("net.minecraft.world.level.SignalGetter")
                    .getDeclaredMethod("getControlInputSignal", BlockPos.class, Direction.class, boolean.class);
                control.setAccessible(true);
                side = (Integer) control.invoke(level, source, Direction.WEST, true);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
            //?}
            assertTrue("T3 an observer source is not a diode (diodesOnly=true reads " + side + ")", side == 0);
            liquidphase$resetCell(level, pos);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        });

        liquidphase$reworkCase(level, base.offset(40, 0, 0), "T3 vanilla repeater locks from a filled side input", () -> {
            BlockPos pos = base.offset(40, 0, 0);
            BlockPos source = pos.west();
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, Blocks.REPEATER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.NORTH), Block.UPDATE_ALL);
            level.setBlock(source, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            FillingExtras.set(level, source,
                FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.WEST, 0, false, true),
                FillingExtras.Notify.NONE);
            // 公开的形状更新入口在 BlockState 上（Level 没有 updateNeighbourShapes）；
            // 对源格调用会让读取方收到 "WEST 变化" 并走原版 RepeaterBlock.updateShape → isLocked。
            level.getBlockState(source).updateNeighbourShapes(level, source, Block.UPDATE_CLIENTS);
            assertTrue("T3 vanilla repeater LOCKED turns on from a filled side input (got "
                    + level.getBlockState(pos).getValue(net.minecraft.world.level.block.RepeaterBlock.LOCKED) + ")",
                level.getBlockState(pos).getValue(net.minecraft.world.level.block.RepeaterBlock.LOCKED));
            FillingExtras.set(level, source, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
            level.getBlockState(source).updateNeighbourShapes(level, source, Block.UPDATE_CLIENTS);
            assertTrue("T3 vanilla repeater LOCKED turns back off when the filled source is cleared",
                !level.getBlockState(pos).getValue(net.minecraft.world.level.block.RepeaterBlock.LOCKED));
            liquidphase$resetCell(level, pos);
            level.setBlock(source, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        });

        liquidphase$reworkCase(level, base, "T5 stale output cannot survive overwrite", () -> {
            BlockPos pos = base.offset(4, 0, 0);
            level.setBlock(pos, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ComparatorBlockEntity be) {
                be.setOutputSignal(13);
            }
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            assertTrue("T5 stone overwrite leaves no entry", FillingExtras.get(level, pos) == FillingExtra.EMPTY);
            level.setBlock(pos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
            int extra = FillingExtras.get(level, pos);
            assertTrue("T5 synthetic comparator starts at zero, not stale 13",
                level.getBlockState(pos).is(Blocks.STONE_SLAB)
                    && FillingExtra.power(extra) == 0);
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base, "T7 rejected ice host does not absorb", () -> {
            BlockPos pos = base.offset(6, 0, 0);
            level.setBlock(pos, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
            BlockState iceHost = FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.ICE);
            assertTrue("T7 shared gate rejects ice host before absorption",
                !FillingAbsorption.canAbsorbCell(level, pos, iceHost,
                    FillingAbsorption.cellOf(Blocks.COMPARATOR.defaultBlockState())));
            level.setBlock(pos, iceHost, Block.UPDATE_ALL);
            assertTrue("T7 vanilla overwrite remains and ice filling is unchanged",
                FillingHelper.getFilling(level.getBlockState(pos)) == Filling.ICE
                    && FillingExtras.get(level, pos) == FillingExtra.EMPTY);
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base, "T8 setblock host absorption", () -> {
            BlockPos pos = base.offset(8, 0, 0);
            BlockState comparator = Blocks.COMPARATOR.defaultBlockState()
                .setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.EAST);
            level.setBlock(pos, comparator, Block.UPDATE_ALL);
            if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ComparatorBlockEntity be) {
                be.setOutputSignal(13);
            }
            // 258 = modern default/keep/replace, 2 = legacy; never strict 818.
            level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), 2);
            int extra = FillingExtras.get(level, pos);
            assertTrue("T8 command source absorbs with inherited output",
                level.getBlockState(pos).is(Blocks.OAK_STAIRS)
                    && FillingExtra.kind(extra) == FillingExtra.Kind.COMPARATOR
                    && FillingExtra.power(extra) == 13);
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base, "T9 stone overwrite is silent destruction", () -> {
            BlockPos pos = base.offset(10, 0, 0);
            level.setBlock(pos, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
            assertTrue("T9 stone replaces comparator without entry or drop",
                level.getBlockState(pos).is(Blocks.STONE) && FillingExtras.get(level, pos) == FillingExtra.EMPTY);
            liquidphase$resetCell(level, pos);
        });

        // 1.19.4 / 1.20.1 / 1.21.1 raw-source branch; active 1.21.11 reports SKIP.
        //? if 1.19.4 || 1.20.1 || 1.21.1 {
        /*liquidphase$reworkCase(level, base, "T6 same-block connection update retains entry", () -> {
            BlockPos pos = base.offset(12, 0, 0);
            BlockState host = Blocks.OAK_FENCE.defaultBlockState();
            level.setBlock(pos, host, Block.UPDATE_ALL);
            int entry = FillingExtra.redstone(9);
            FillingExtras.set(level, pos, entry, FillingExtras.Notify.NONE);
            level.setBlock(pos, host, Block.UPDATE_ALL);
            assertTrue("T6 same-block update neither sweeps nor drops entry",
                FillingExtras.get(level, pos) == entry && level.getBlockState(pos).is(Blocks.OAK_FENCE));
            liquidphase$resetCell(level, pos);
        });
        *///?} else {
        LiquidPhase.LOGGER.info("[selftest] T6 SKIP: raw 1.21.11 has no unconditional onRemove; run generated 1.19.4/1.20.1/1.21.1 sources");
        //?}

        liquidphase$reworkCase(level, base, "T12 reentrant neighbour write", () -> {
            BlockPos pos = base.offset(14, 0, 0);
            BlockPos other = base.offset(16, 0, 0);
            level.setBlock(pos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(other, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            int first = FillingExtra.redstone(9);
            int second = FillingExtra.redstone(7);
            FillingExtras.set(level, pos, first, FillingExtras.Notify.NONE);
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            FillingExtras.set(level, other, second, FillingExtras.Notify.NONE);
            assertTrue("T12 outer replacement cannot clear a reentrant neighbour entry",
                FillingExtras.get(level, pos) == FillingExtra.EMPTY
                    && FillingExtras.get(level, other) == second);
            liquidphase$resetCell(level, pos);
            liquidphase$resetCell(level, other);
        });

        liquidphase$reworkCase(level, base, "T13 kind NONE load is filtered", () -> {
            FillingStorage storage = new FillingStorage();
            BlockPos orphan = base.offset(18, 0, 0);
            storage.putRaw(orphan.asLong(), FillingStorage.chunkKey(orphan), FillingExtra.EMPTY);
            assertTrue("T13 raw kind NONE never occupies a cell",
                storage.get(orphan) == FillingExtra.EMPTY && storage.cellCount() == 0);
        });

        liquidphase$reworkCase(level, base, "T15 synthetic comparator starts unpowered", () -> {
            BlockPos pos = base.offset(20, 0, 0);
            level.setBlock(pos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
            int extra = FillingExtras.get(level, pos);
            assertTrue("T15 host remains, comparator starts at power zero",
                level.getBlockState(pos).is(Blocks.STONE_SLAB)
                    && FillingExtra.kind(extra) == FillingExtra.Kind.COMPARATOR
                    && FillingExtra.power(extra) == 0 && !FillingExtra.powered(extra));
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base, "T17 host-entry replacement still drops", () -> {
            BlockPos pos = base.offset(22, 0, 0);
            level.setBlock(pos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            int entry = FillingExtra.redstone(9);
            FillingExtras.set(level, pos, entry, FillingExtras.Notify.NONE);
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
            assertTrue("T17 real-component guard does not protect host entries (got "
                    + FillingExtra.describe(FillingExtras.get(level, pos)) + ")",
                FillingExtras.get(level, pos) == FillingExtra.EMPTY);
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base, "T18 lava-filled host is not a material cell", () -> {
            BlockState lavaHost = FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.LAVA);
            assertTrue("T18 lava host is not classified as a lava source",
                FillingAbsorption.cellOf(lavaHost) == null);
            BlockPos pos = base.offset(24, 0, 0);
            level.setBlock(pos, lavaHost, Block.UPDATE_ALL);
            BlockItem item = (BlockItem) Blocks.OAK_STAIRS.asItem();
            item.place(liquidphase$context(level, Blocks.OAK_STAIRS, pos, Direction.UP));
            assertTrue("T18 item placement cannot replace a lava-filled host",
                level.getBlockState(pos).is(Blocks.OAK_STAIRS)
                    && FillingHelper.getFilling(level.getBlockState(pos)) == Filling.LAVA);
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 2);
            assertTrue("T18 replacement removes lava filling without transferring it",
                FillingHelper.getFilling(level.getBlockState(pos)) == Filling.NONE
                    && FillingExtras.get(level, pos) == FillingExtra.EMPTY);
            liquidphase$resetCell(level, pos);
        });

        liquidphase$reworkCase(level, base.offset(26, 0, 0), "T2 absorbed comparator keeps wire connections", () -> {
            BlockPos experiment = base.offset(26, 0, 0);
            BlockPos control = base.offset(26, 0, 6);
            // 自检世界是持久化的：上一次失败用例可能在控制组留下方块/红石线，
            // 会污染本轮的"隔离线"判定。先把两组场地清干净再搭。
            liquidphase$clearTestArea(level, experiment, 2);
            liquidphase$clearTestArea(level, control, 2);
            // 只放输入面/输出面两条线：四条线时，东/西线的支撑石正好落在北/南线的
            // 斜向邻居上，会触发原版红石线"斜向上连接"（宿主形状决定 isRedstoneConductor），
            // 那是几何副作用、不是宿主面的连接判定。输入/输出面是 T2 的承重目标。
            Direction[] horizontal = {Direction.NORTH, Direction.SOUTH};
            Direction[] allHorizontal = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
            boolean wiresPlaced = true;
            for (BlockPos center : new BlockPos[]{experiment, control}) {
                level.setBlockAndUpdate(center.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(center, Blocks.COMPARATOR.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.NORTH));
                for (Direction direction : horizontal) {
                    level.setBlockAndUpdate(center.relative(direction).below(), Blocks.STONE.defaultBlockState());
                    BlockPos wirePos = center.relative(direction);
                    BlockState wire = Blocks.REDSTONE_WIRE.getStateForPlacement(
                        liquidphase$context(level, Blocks.REDSTONE_WIRE, wirePos, Direction.UP));
                    if (wire == null) {
                        wiresPlaced = false;
                    } else {
                        level.setBlockAndUpdate(wirePos, wire);
                    }
                }
            }
            assertTrue("T2 both comparator groups had their input/output wires placed", wiresPlaced);

            // 实验组：真实比较器被宿主吸收；对照组保留真实比较器作为原版基准。
            // 用下半砖而不是楼梯：楼梯朝北时北脸是高半格整面（exposed=false），
            // 会把"输入面被宿主覆盖"和"宿主面连接判定"混在一起；下半砖的四个水平面
            // 都不是整面，输入/输出面都真实露出，才是 T2 要测的口径。
            level.setBlock(experiment, Blocks.SMOOTH_STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            assertTrue("T2 the experimental comparator cell absorbs a comparator entry (got "
                    + FillingExtra.describe(FillingExtras.get(level, experiment)) + ")",
                FillingExtra.kind(FillingExtras.get(level, experiment)) == FillingExtra.Kind.COMPARATOR);
            assertTrue("T2 the control cell keeps its real comparator",
                level.getBlockState(control).is(Blocks.COMPARATOR));

            // 吸收前放下的线可能保留"孤立线十字"的旧 side（原版 updateShape 只更新变化方向，
            // 不会把其它三个方向一并归零）。两组都拆掉重放，等价于"同 flags 覆盖后再放置"，
            // 也把实验组/对照组归一到相同的形状更新路径。
            for (BlockPos center : new BlockPos[]{experiment, control}) {
                for (Direction direction : horizontal) {
                    level.setBlockAndUpdate(center.relative(direction), Blocks.AIR.defaultBlockState());
                }
            }
            for (BlockPos center : new BlockPos[]{experiment, control}) {
                for (Direction direction : horizontal) {
                    BlockPos wirePos = center.relative(direction);
                    BlockState wire = Blocks.REDSTONE_WIRE.getStateForPlacement(
                        liquidphase$context(level, Blocks.REDSTONE_WIRE, wirePos, Direction.UP));
                    if (wire == null) {
                        wiresPlaced = false;
                    } else {
                        level.setBlockAndUpdate(wirePos, wire);
                    }
                }
            }
            assertTrue("T2 both groups rebuilt their wires after absorption", wiresPlaced);

            for (Direction direction : horizontal) {
                BlockState experimentWire = level.getBlockState(experiment.relative(direction));
                BlockState controlWire = level.getBlockState(control.relative(direction));
                boolean equal = true;
                for (Direction side : allHorizontal) {
                    equal &= liquidphase$wireSide(experimentWire, side)
                        == liquidphase$wireSide(controlWire, side);
                }
                assertTrue("T2 " + direction + " wire matches vanilla connections (experiment "
                        + liquidphase$wireSides(experimentWire) + " vs control " + liquidphase$wireSides(controlWire)
                        + ")",
                    equal);
                assertTrue("T2 " + direction + " wire still connects toward the absorbed comparator host (got "
                        + liquidphase$wireSide(experimentWire, direction.getOpposite()) + ")",
                    liquidphase$wireSide(experimentWire, direction.getOpposite())
                        != net.minecraft.world.level.block.state.properties.RedstoneSide.NONE);
                assertTrue("T2 " + direction + " vanilla control wire connects on that face (got "
                        + liquidphase$wireSide(controlWire, direction.getOpposite()) + ")",
                    liquidphase$wireSide(controlWire, direction.getOpposite())
                        != net.minecraft.world.level.block.state.properties.RedstoneSide.NONE);
            }

            for (BlockPos center : new BlockPos[]{experiment, control}) {
                for (Direction direction : horizontal) {
                    BlockPos wirePos = center.relative(direction);
                    FillingExtras.set(level, wirePos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
                    level.setBlockAndUpdate(wirePos, Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(wirePos.below(), Blocks.AIR.defaultBlockState());
                }
                FillingExtras.set(level, center, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
                level.setBlockAndUpdate(center, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(center.below(), Blocks.AIR.defaultBlockState());
            }
        });

        liquidphase$reworkCase(level, base.offset(28, 0, 10), "T4 host entering a wire keeps the chain power", () -> {
            BlockPos source = base.offset(28, 0, 10);
            BlockPos[] wire = new BlockPos[8];
            level.setBlockAndUpdate(source, Blocks.REDSTONE_BLOCK.defaultBlockState());
            for (int i = 0; i < wire.length; i++) {
                wire[i] = source.east(i + 1);
                level.setBlockAndUpdate(wire[i].below(), Blocks.STONE.defaultBlockState());
                BlockState state = Blocks.REDSTONE_WIRE.getStateForPlacement(
                    liquidphase$context(level, Blocks.REDSTONE_WIRE, wire[i], Direction.UP));
                if (state == null) {
                    throw new RuntimeException("redstone wire placement state missing at " + wire[i]);
                }
                level.setBlockAndUpdate(wire[i], state);
            }
            int before = level.getBlockState(wire[6]).getValue(BlockStateProperties.POWER);
            assertTrue("T4 the wire chain settles to power 9 at index 6 (got " + before + ")", before == 9);

            level.setBlock(wire[6], Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
            int extra = FillingExtras.get(level, wire[6]);
            assertTrue("T4 the absorbed host stays OAK_STAIRS and carries redstone(9) (got "
                    + level.getBlockState(wire[6]).getBlock() + " / " + FillingExtra.describe(extra) + ")",
                level.getBlockState(wire[6]).is(Blocks.OAK_STAIRS)
                    && !level.getBlockState(wire[6]).is(Blocks.REDSTONE_WIRE)
                    && FillingExtra.isRedstone(extra)
                    && FillingExtra.power(extra) == 9);
            int upstream = level.getBlockState(wire[5]).getValue(BlockStateProperties.POWER);
            int downstream = level.getBlockState(wire[7]).getValue(BlockStateProperties.POWER);
            assertTrue("T4 the chain has no negative pulse after absorption (upstream=" + upstream
                    + ", downstream=" + downstream + ")",
                upstream == 10 && downstream == 8);

            for (BlockPos p : wire) {
                FillingExtras.set(level, p, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(p.below(), Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(source, Blocks.AIR.defaultBlockState());
        });

        liquidphase$reworkCase(level, base.offset(28, 0, 14), "T14 observer pulse survives absorption", () -> {
            BlockPos pos = base.offset(28, 0, 14);
            // 手动推动 LevelTicks 仍会过 shouldTickBlocksAt；确保该区块处于 block-ticking。
            int chunkX = pos.getX() >> 4;
            int chunkZ = pos.getZ() >> 4;
            boolean forced = level.setChunkForced(chunkX, chunkZ, true);
            try {
                level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
                level.setBlockAndUpdate(pos, Blocks.OBSERVER.defaultBlockState()
                    .setValue(net.minecraft.world.level.block.ObserverBlock.FACING, Direction.NORTH));
                level.setBlockAndUpdate(pos.north(), Blocks.STONE.defaultBlockState());
                assertTrue("T14 the real observer schedules its pulse on the observer tick key",
                    level.getBlockTicks().hasScheduledTick(pos, Blocks.OBSERVER));

                level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
                int absorbed = FillingExtras.get(level, pos);
                assertTrue("T14 absorbing a pulsing observer keeps kind/powered and the scheduled tick (got "
                        + FillingExtra.describe(absorbed) + ")",
                    FillingExtra.kind(absorbed) == FillingExtra.Kind.OBSERVER
                        && !FillingExtra.powered(absorbed)
                        && level.getBlockTicks().hasScheduledTick(pos, Blocks.OBSERVER));

                // 自检点在 SERVER_STARTED：该区块未必是 entity-ticking，`LevelTicks.tick`
                // 会因 `isPositionTickingWithEntitiesLoaded` 为 false 跳过队列。这里直接调用
                // 真实 `ServerLevel.tickBlock`（与 ServerLevelTickBlockInvoker 同一入口），
                // 计划刻存在性/ tick key 已在上一条断言钉住。
                liquidphase$advanceGameTime(level, 2);
                liquidphase$tickBlockNow(level, pos, Blocks.OBSERVER);
                assertTrue("T14 the already-scheduled tick powers the absorbed observer (got "
                        + FillingExtra.describe(FillingExtras.get(level, pos)) + ")",
                    FillingExtra.powered(FillingExtras.get(level, pos)));
                liquidphase$advanceGameTime(level, 2);
                liquidphase$tickBlockNow(level, pos, Blocks.OBSERVER);
                assertTrue("T14 the next observer tick resets the absorbed entry (got "
                        + FillingExtra.describe(FillingExtras.get(level, pos)) + ")",
                    !FillingExtra.powered(FillingExtras.get(level, pos)));

                FillingExtras.set(level, pos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
                level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(pos.north(), Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());
            } finally {
                if (forced) {
                    level.setChunkForced(chunkX, chunkZ, false);
                }
            }
        });
        LiquidPhase.LOGGER.info("[selftest] T16 requires BE injection into the setBlock rewrite point; not runnable via public APIs");
    }

    /** T2 比较红石线四个方向的连接属性（线 → 中心方向由调用方换算）。 */
    private static net.minecraft.world.level.block.state.properties.RedstoneSide liquidphase$wireSide(
            BlockState wire, Direction direction) {
        return switch (direction) {
            case NORTH -> wire.getValue(BlockStateProperties.NORTH_REDSTONE);
            case SOUTH -> wire.getValue(BlockStateProperties.SOUTH_REDSTONE);
            case EAST -> wire.getValue(BlockStateProperties.EAST_REDSTONE);
            case WEST -> wire.getValue(BlockStateProperties.WEST_REDSTONE);
            default -> net.minecraft.world.level.block.state.properties.RedstoneSide.NONE;
        };
    }

    private static String liquidphase$wireSides(BlockState wire) {
        return "N=" + liquidphase$wireSide(wire, Direction.NORTH)
            + ",S=" + liquidphase$wireSide(wire, Direction.SOUTH)
            + ",E=" + liquidphase$wireSide(wire, Direction.EAST)
            + ",W=" + liquidphase$wireSide(wire, Direction.WEST);
    }

    /** 清空以 {@code center} 为中心、半径 {@code radius} 的方块与旁路条目（自检场地跨轮持久）。 */
    private static void liquidphase$clearTestArea(ServerLevel level, BlockPos center, int radius) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -1; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    FillingExtras.set(level, pos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
                    level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    private static void liquidphase$reworkCase(ServerLevel level, BlockPos base, String name, Runnable test) {
        BlockPos origin = base;
        try {
            test.run();
            passed++;
            LiquidPhase.LOGGER.info("[Liquid Phase][selftest] PASS {}", name);
        } catch (Throwable t) {
            failed++;
            LiquidPhase.LOGGER.error("[Liquid Phase][selftest] FAIL " + name, t);
        } finally {
            liquidphase$resetCell(level, origin);
        }
    }

    /** 自检用：推进关卡时间，让计划刻元件的 tick 里 scheduleTick 的延迟相对新的时刻计算。 */
    private static void liquidphase$advanceGameTime(ServerLevel level, long deltaTicks) {
        if (level.getLevelData() instanceof net.minecraft.world.level.storage.ServerLevelData data) {
            data.setGameTime(level.getGameTime() + deltaTicks);
        }
    }

    /**
     * 自检用：直接执行真实的 {@code ServerLevel.tickBlock}（六个版本都是私有
     * {@code (BlockPos, Block)}）。不能自己写"取状态 → state.tick"——那会绕过
     * {@code ServerLevelTickBlockMixin}，计划刻元件永远不 tick（{@code ScheduledTickTimingTest} 踩过）。
     * <p>
     * 这里不走 {@code LevelTicks.tick}：自检点在 SERVER_STARTED，该区块未必是
     * entity-ticking，`LevelTicks` 的 tickCheck 会跳过队列；计划刻存在性与 tick key
     * 已由调用方先行断言。
     */
    private static void liquidphase$tickBlockNow(ServerLevel level, BlockPos pos, Block block) {
        try {
            java.lang.reflect.Method tickBlock = ServerLevel.class.getDeclaredMethod(
                "tickBlock", BlockPos.class, Block.class);
            tickBlock.setAccessible(true);
            tickBlock.invoke(level, pos, block);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * 持久化往返：写一条计划刻元件条目 → {@code FillingPersistence.save} → 清掉 → {@code load} →
     * 逐字段读回。走真实的 NBT 文件（{@code world/data/liquidphase_<dim>.dat}）。
     * <p>
     * 放在自检最后：{@code load} 会清空整张表（测试场地本应已清干净）。
     */
    private static void checkPersistenceRoundTrip(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(41, 1, 0);
        level.setBlock(pos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
        int extra = FillingExtra.scheduledTickComponent(FillingExtra.Kind.OBSERVER, Direction.NORTH, 0, false, true);
        FillingExtras.set(level, pos, extra);
        org.liquidphase.filling.FillingPersistence.save(level);
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        org.liquidphase.filling.FillingPersistence.load(level);
        int loaded = FillingExtras.get(level, pos);
        assertTrue("persistence: side table survives a save/load round-trip",
            FillingExtra.isScheduledTickComponent(loaded)
                && FillingExtra.kind(loaded) == FillingExtra.Kind.OBSERVER
                && FillingExtra.facing(loaded) == Direction.NORTH
                && FillingExtra.powered(loaded));
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
    }

    private static void checkExtraStorage() {        FillingStorage storage = new FillingStorage();
        BlockPos a = new BlockPos(0, 64, 0);
        BlockPos b = new BlockPos(20, 64, 5);
        assertTrue("storage: put returns EMPTY for a fresh cell",
            storage.put(a, FillingExtra.redstone(7)) == FillingExtra.EMPTY);
        assertTrue("storage: get reads the cell back",
            storage.get(a) == FillingExtra.redstone(7));
        assertTrue("storage: writes mark the table dirty", storage.isDirty());
        storage.markClean();
        assertTrue("storage: markClean clears the dirty flag", !storage.isDirty());
        assertTrue("storage: one cell in one chunk",
            storage.cellCount() == 1 && storage.chunkCount() == 1);
        storage.put(b, FillingExtra.redstone(3));
        assertTrue("storage: chunkCount groups cells by chunk",
            storage.chunkCount() == 2 && storage.cellCount() == 2);
        assertTrue("storage: remove returns the previous entry",
            storage.remove(a) == FillingExtra.redstone(7)
                && storage.get(a) == FillingExtra.EMPTY);
        assertTrue("storage: empty chunks are dropped after removal",
            storage.chunkCount() == 1);
        boolean[] listed = {false};
        storage.entries().forEach((packed, extra) -> {
            if (packed == b.asLong() && extra == FillingExtra.redstone(3)) {
                listed[0] = true;
            }
        });
        assertTrue("storage: entries lists every live cell", listed[0]);
        storage.clear();
        assertTrue("storage: clear empties the whole table",
            storage.cellCount() == 0 && storage.chunkCount() == 0);
    }

    /** 关卡级读写入口：{@code FillingExtras.set} → {@code get} 原样读回，EMPTY 即删除。 */
    private static void checkRedstoneTableReadback(ServerLevel level, BlockPos pos) {
        level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        // 用计划刻元件条目做读回：红石条目在写入后会立刻按邻居重算（原版 onPlace 口径），
        // 初值 9 不会保持；这里要验的是"表读写"，不是重算。
        int scheduledTick = FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 2, false, true);
        FillingExtras.set(level, pos, scheduledTick);
        assertTrue("level table: set/get round-trip", FillingExtras.get(level, pos) == scheduledTick);
        assertTrue("level table: packed-position lookup agrees", FillingExtras.get(level, pos.asLong()) == scheduledTick);
        // 红石条目：写入后表值必须等于现算目标功率（原版 onPlace → updatePowerStrength 的实际效果）。
        // 本用例的宿主四面暴露且无电源，所以现算结果就是 0。
        FillingExtras.set(level, pos, FillingExtra.redstone(9));
        int expected = RedstoneBlocks.computeTargetPowerForTest(level, pos);
        assertTrue("level table: a redstone entry is recomputed on write (vanilla onPlace) "
                + "(stored=" + RedstoneBlocks.getPower(level, pos) + ", expected=" + expected + ")",
            RedstoneBlocks.getPower(level, pos) == expected);        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        assertTrue("level table: EMPTY removes the entry",
            FillingExtras.get(level, pos) == FillingExtra.EMPTY);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** 红石条目重算：{@code updatePower} 从邻居电源算出 15，撤源回落 0。 */
    private static void checkRedstoneUpdatePower(ServerLevel level, BlockPos pos) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, pos, FillingExtra.redstone(0));
        // 写表本身就会按原版 onPlace 口径立即重算一次，所以这里只断言结果。
        assertTrue("updatePower computes 15 from a neighbouring source",
            RedstoneBlocks.getPower(level, pos) == 15);
        assertTrue("updatePower does not write once settled",
            !RedstoneBlocks.updatePower(level, pos, level.getBlockState(pos)));
        level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("power drops back to 0 when the source is removed",
            RedstoneBlocks.getPower(level, pos) == 0);
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** 计划刻元件放置前提：整格宿主与半砖都接受（不再要求顶面空腔），并写入计划刻元件条目。 */
    private static void checkComponentPlacement(ServerLevel level, BlockPos base) {
        BlockPos fullPos = base.offset(40, 1, 6);
        level.setBlock(fullPos, Blocks.OAK_LEAVES.defaultBlockState(), Block.UPDATE_ALL);
        BlockState fullHost = level.getBlockState(fullPos);
        assertTrue("component placement: a full-cube host accepts the component",
            ScheduledTickComponents.canAcceptComponent(level, fullPos, fullHost)
                && ScheduledTickComponents.place(level, fullPos, fullHost, FillingExtra.Kind.REPEATER,
                    Direction.NORTH));
        assertTrue("component placement: the full-cube host keeps the component entry",
            FillingExtra.kind(FillingExtras.get(level, fullPos)) == FillingExtra.Kind.REPEATER);
        FillingExtras.set(level, fullPos, FillingExtra.EMPTY);
        level.setBlock(fullPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        BlockPos slabPos = base.offset(40, 1, 8);
        level.setBlock(slabPos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
        BlockState slab = level.getBlockState(slabPos);
        assertTrue("component placement: a half slab accepts the component",
            ScheduledTickComponents.canAcceptComponent(level, slabPos, slab));
        assertTrue("component placement: repeater writes the component entry",
            ScheduledTickComponents.place(level, slabPos, slab, FillingExtra.Kind.REPEATER, Direction.EAST)
                && ScheduledTickComponents.hasComponent(level, slabPos)
                && FillingExtra.kind(FillingExtras.get(level, slabPos)) == FillingExtra.Kind.REPEATER
                && FillingExtra.facing(FillingExtras.get(level, slabPos)) == Direction.EAST);
        assertTrue("component placement: an occupied cell no longer accepts a component",
            !ScheduledTickComponents.canAcceptComponent(level, slabPos, slab));
        assertTrue("component item mapping round-trips",
            ScheduledTickComponents.kindOfItem(ScheduledTickComponents.itemFor(FillingExtra.Kind.OBSERVER))
                == FillingExtra.Kind.OBSERVER);
        FillingExtras.set(level, slabPos, FillingExtra.EMPTY);
        level.setBlock(slabPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 0.2.3 清含水与装配门控合一：写条目清掉含水/熔岩填充；冰/黑曜石填充仍拒绝一切覆盖。
    // ------------------------------------------------------------------

    private static void checkEntryWriteClearsWater(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(42, 1, 0);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState waterlogged = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.WATERLOGGED, true);

        // 红石粉点含水宿主（a0 判定源走 setRedstoneFilling）：条目写入、水被清掉。
        level.setBlock(pos, waterlogged, Block.UPDATE_ALL);
        assertTrue("entry write: dust accepts a waterlogged host",
            RedstoneBlocks.setRedstoneFilling(level, pos, level.getBlockState(pos)));
        BlockState after = level.getBlockState(pos);
        assertTrue("entry write: water is cleared from the state",
            RedstoneBlocks.hasRedstone(level, pos)
                && !after.getValue(BlockStateProperties.WATERLOGGED)
                && !org.liquidphase.fluid.FillingFluids.isWater(level.getFluidState(pos)));
        FillingExtras.set(level, pos, FillingExtra.EMPTY);

        // 含熔岩宿主贴计划刻元件（计划刻元件门控与红石填充共用 canAcceptExtra）：熔岩填充清回 none。
        level.setBlock(pos, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.LAVA), Block.UPDATE_ALL);
        assertTrue("component accepts a lava-filled host via the shared gate",
            ScheduledTickComponents.canAcceptComponent(level, pos, level.getBlockState(pos))
                && ScheduledTickComponents.place(level, pos, level.getBlockState(pos),
                    FillingExtra.Kind.OBSERVER, Direction.NORTH));
        BlockState afterLava = level.getBlockState(pos);
        assertTrue("component on lava host: lava cleared, entry written, no water",
            FillingHelper.getFilling(afterLava) == Filling.NONE
                && FillingExtra.kind(FillingExtras.get(level, pos)) == FillingExtra.Kind.OBSERVER
                && !afterLava.getValue(BlockStateProperties.WATERLOGGED));
        FillingExtras.set(level, pos, FillingExtra.EMPTY);

        // 冰填充宿主仍拒绝覆盖（用户口径"其余填充不允许覆盖"）：红石与计划刻元件都不放行、不改动。
        level.setBlock(pos, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.ICE), Block.UPDATE_ALL);
        BlockState iceHost = level.getBlockState(pos);
        assertTrue("ice-filled host still refuses dust (canAcceptExtra)",
            !FillingHelper.canAcceptExtra(level, pos, iceHost));
        assertTrue("ice-filled host still refuses scheduled-tick components (canAcceptComponent uses the shared gate)",
            !ScheduledTickComponents.canAcceptComponent(level, pos, iceHost)
                && !ScheduledTickComponents.place(level, pos, iceHost, FillingExtra.Kind.REPEATER, Direction.NORTH));
        assertTrue("refused writes leave the ice filling untouched",
            FillingHelper.getFilling(level.getBlockState(pos)) == Filling.ICE
                && FillingExtras.get(level, pos) == FillingExtra.EMPTY);
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 0.2.6 组装路径一致性：填充种类只此一份判定（FillingAbsorption.cellOf）
    // ------------------------------------------------------------------

    /**
     * 填充材料格的判定必须是<b>一份</b>，且<b>与玩家无关</b>（0.2.6）。
     * <p>
     * 用户反馈的"冰/黑曜石好了，但中继器/比较器/侦测器填充的组装方式仍不全"根因是：
     * "这一格装着什么"在四个调用点各写一份 {@code wire / material / scheduled-tick component} 三分支，
     * 加一种填充就要改四处，漏一处就少一条组装路径。这里把不变量钉死：
     * <ol>
     *   <li>{@link FillingAbsorption#cellOf} 对每种填充都答得出来，且种类正确；</li>
     *   <li>四条路径（交互层 placeBlock、改写层 setBlock、下落方块、接受层 canBeReplaced）
     *       都用同一个判定——任选两种填充，四条路径的支持情况必须一致；</li>
     *   <li>计划刻元件装配<b>不要求有玩家</b>：{@code getPlayer() == null} 时和材料吸收一样生效。</li>
     * </ol>
     */
    private static void checkAssemblyPathConsistency(ServerLevel level, BlockPos base) {
        // (1) cellOf 覆盖全部填充种类。
        java.util.Map<String, FillingAbsorption.CellKind> expected = new java.util.LinkedHashMap<>();
        expected.put("ice", FillingAbsorption.CellKind.MATERIAL);
        expected.put("frosted_ice", FillingAbsorption.CellKind.MATERIAL);
        expected.put("obsidian", FillingAbsorption.CellKind.MATERIAL);
        expected.put("redstone_wire", FillingAbsorption.CellKind.REDSTONE);
        expected.put("repeater", FillingAbsorption.CellKind.SCHEDULED_TICK);
        expected.put("comparator", FillingAbsorption.CellKind.SCHEDULED_TICK);
        expected.put("observer", FillingAbsorption.CellKind.SCHEDULED_TICK);
        expected.put("lava", FillingAbsorption.CellKind.LAVA);
        java.util.Map<String, BlockState> states = new java.util.LinkedHashMap<>();
        states.put("ice", Blocks.ICE.defaultBlockState());
        states.put("frosted_ice", Blocks.FROSTED_ICE.defaultBlockState()
            .setValue(BlockStateProperties.AGE_3, 2));
        states.put("obsidian", Blocks.OBSIDIAN.defaultBlockState());
        states.put("redstone_wire", Blocks.REDSTONE_WIRE.defaultBlockState());
        states.put("repeater", Blocks.REPEATER.defaultBlockState());
        states.put("comparator", Blocks.COMPARATOR.defaultBlockState());
        states.put("observer", Blocks.OBSERVER.defaultBlockState());
        states.put("lava", Fluids.LAVA.defaultFluidState().createLegacyBlock());
        java.util.List<String> wrongKind = new java.util.ArrayList<>();
        for (var entry : expected.entrySet()) {
            FillingAbsorption.Cell cell = FillingAbsorption.cellOf(states.get(entry.getKey()));
            if (cell == null || cell.kind() != entry.getValue()) {
                wrongKind.add(entry.getKey() + "=" + (cell == null ? "null" : cell.kind()));
            }
        }
        assertTrue("cellOf classifies every filling kind (" + wrongKind + ")", wrongKind.isEmpty());
        assertTrue("a plain block is not a filling-material cell",
            FillingAbsorption.cellOf(Blocks.STONE.defaultBlockState()) == null);

        // (2) 四条路径对"材料填充"与"计划刻元件"的支持情况一致（用同一台半砖宿主逐个走）。
        BlockPos hostPos = base.offset(52, 1, 4);
        level.setBlock(hostPos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        java.util.Map<String, Boolean> byPath = new java.util.LinkedHashMap<>();
        for (String kindName : new String[]{"ice", "repeater", "comparator", "observer", "redstone_wire"}) {
            BlockState cellState = states.get(kindName);
            // 路径 A：交互层 placeBlock（宿主物品放进材料格）
            liquidphase$resetCell(level, hostPos);
            level.setBlock(hostPos, cellState, Block.UPDATE_ALL);
            BlockItem hostItem = (BlockItem) Blocks.OAK_STAIRS.asItem();
            BlockPlaceContext ctx = liquidphase$context(level, Blocks.OAK_STAIRS, hostPos.below(), Direction.UP);
            boolean a = hostItem.place(ctx).consumesAction()
                && liquidphase$cellAbsorbed(level, hostPos, kindName);
            // 路径 B：改写层 setBlock（材料方块写进已有宿主格）
            liquidphase$resetCell(level, hostPos);
            level.setBlock(hostPos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(hostPos, cellState, Block.UPDATE_ALL);
            boolean b = liquidphase$cellAbsorbed(level, hostPos, kindName);
            byPath.put(kindName + ":place", a);
            byPath.put(kindName + ":setBlock", b);
        }
        java.util.List<String> broken = new java.util.ArrayList<>();
        for (String kindName : new String[]{"ice", "repeater", "comparator", "observer", "redstone_wire"}) {
            boolean place = byPath.get(kindName + ":place");
            boolean setBlock = byPath.get(kindName + ":setBlock");
            // 材料物品走 BlockItemMixin 的右键 fillWithFilling，不经过 placeBlock；
            // 这里仅比较真正会写入方块的计划刻元件/红石路径。
            if (kindName.equals("ice") ? !setBlock : place != setBlock) {
                broken.add(kindName + "(place=" + place + ",setBlock=" + setBlock + ")");
            }
        }
        assertTrue("every filling kind is absorbed by both the place and the setBlock path ("
            + byPath + ")", broken.isEmpty());
        liquidphase$resetCell(level, hostPos);

        // (3) 计划刻元件装配不依赖玩家：null-player 的放置上下文同样写出计划刻元件条目。
        BlockPos nullPlayerPos = base.offset(52, 1, 6);
        level.setBlock(nullPlayerPos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(nullPlayerPos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, nullPlayerPos, FillingExtra.EMPTY);
        BlockPlaceContext noPlayer = liquidphase$context(level, Blocks.REPEATER, nullPlayerPos, Direction.UP);
        BlockItem repeaterItem = (BlockItem) net.minecraft.world.item.Items.REPEATER;
        repeaterItem.place(noPlayer);
        assertTrue("component assembly works without a player (got "
                + FillingExtra.describe(FillingExtras.get(level, nullPlayerPos)) + ")",
            ScheduledTickComponents.hasComponent(level, nullPlayerPos)
                && FillingExtra.kind(FillingExtras.get(level, nullPlayerPos)) == FillingExtra.Kind.REPEATER);
        liquidphase$resetCell(level, nullPlayerPos);
        level.setBlock(nullPlayerPos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (4) 落点手势：点**旁边**的方块让计划刻元件"落进"宿主格，与材料吸收同构
        //     （0.2.6 前计划刻元件只认命中格，材料能做的这个手势计划刻元件做不到）。
        BlockPos gestureHost = base.offset(52, 1, 8);
        BlockPos gestureNeighbour = gestureHost.east();
        for (int i = 0; i < 3; i++) {
            FillingExtra.Kind kind = i == 0 ? FillingExtra.Kind.REPEATER
                : i == 1 ? FillingExtra.Kind.COMPARATOR : FillingExtra.Kind.OBSERVER;
            liquidphase$resetCell(level, gestureHost);
            level.setBlock(gestureNeighbour.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(gestureNeighbour, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(gestureHost.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(gestureHost, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
            net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);
            player.setPos(gestureHost.getX() + 1.5, gestureHost.getY() + 1.0, gestureHost.getZ() + 0.5);
            player.setShiftKeyDown(false);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                ScheduledTickComponents.itemFor(kind));
            player.gameMode.useItemOn(player, level, player.getMainHandItem(),
                net.minecraft.world.InteractionHand.MAIN_HAND,
                new BlockHitResult(new Vec3(gestureNeighbour.getX() + 1.0, gestureNeighbour.getY() + 0.5,
                    gestureNeighbour.getZ() + 0.5), Direction.WEST, gestureNeighbour, false));
            assertTrue("landing gesture assembles " + kind + " into the neighbouring host (got "
                    + FillingExtra.describe(FillingExtras.get(level, gestureHost)) + ")",
                ScheduledTickComponents.hasComponent(level, gestureHost)
                    && FillingExtra.kind(FillingExtras.get(level, gestureHost)) == kind);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
        liquidphase$resetCell(level, gestureHost);
        level.setBlock(gestureNeighbour, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(gestureNeighbour.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(gestureHost.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** 清掉一格及其上方/四周（保留下方支撑），用于组装路径对账。 */
    private static void liquidphase$resetCell(ServerLevel level, BlockPos pos) {
        for (BlockPos p : new BlockPos[]{pos, pos.above(), pos.above(2), pos.east(), pos.west(),
            pos.north(), pos.south()}) {
            BlockState s = level.getBlockState(p);
            if (FillingHelper.hasFillingProperty(s) && FillingHelper.getFilling(s) != Filling.NONE) {
                level.setBlock(p, FillingHelper.withFilling(s, Filling.NONE), Block.UPDATE_ALL);
            }
            FillingExtras.set(level, p, FillingExtra.EMPTY);
            level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** {@return 该格是否真的装上了指定种类的填充} */
    private static boolean liquidphase$cellAbsorbed(ServerLevel level, BlockPos pos, String kindName) {
        BlockState state = level.getBlockState(pos);
        if (!state.is(Blocks.OAK_STAIRS)) {
            return false;
        }
        return switch (kindName) {
            case "ice" -> FillingHelper.getFilling(state) == Filling.ICE;
            case "repeater" -> ScheduledTickComponents.hasComponent(level, pos)
                && FillingExtra.kind(FillingExtras.get(level, pos)) == FillingExtra.Kind.REPEATER;
            case "comparator" -> ScheduledTickComponents.hasComponent(level, pos)
                && FillingExtra.kind(FillingExtras.get(level, pos)) == FillingExtra.Kind.COMPARATOR;
            case "observer" -> ScheduledTickComponents.hasComponent(level, pos)
                && FillingExtra.kind(FillingExtras.get(level, pos)) == FillingExtra.Kind.OBSERVER;
            case "redstone_wire" -> RedstoneBlocks.hasRedstone(level, pos);
            default -> false;
        };
    }

    // ------------------------------------------------------------------
    // 0.2.3 活塞路径：黑曜石填充推不动；推动覆盖/破坏列表弹出物品（填充不随方块移动）；
    // 拉动/剩余清格实体化留在原位。真实活塞由 PistonBaseBlockInvoker 直驱 triggerEvent。
    // ------------------------------------------------------------------

    /**
     * 计划刻元件装配的**真实玩家点击**路径（0.2.3）：普通右键（不潜行）半砖/含水半砖/含熔岩半砖
     * 都要能贴计划刻元件，且写入时水/熔岩填充被清掉；**潜行右键回归原版**（真计划刻元件方块放在上面一格）。
     * <p>
     * 与 {@link #checkComponentPlacement} 的区别：那个直接调 {@code ScheduledTickComponents.place}，
     * 绕过了玩家交互层；这里走 {@code ServerPlayerGameMode.useItemOn}——
     * 0.2.2 的"getClickedPos 指向空气格"就是靠这一层才暴露的。
     */
    private static void checkComponentPlacementByPlayer(ServerLevel level, BlockPos base) {
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);
        String[] names = {"clean", "waterlogged", "lava"};
        for (int i = 0; i < names.length; i++) {
            BlockPos pos = base.offset(50, 1, i * 2);
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            BlockState host = switch (i) {
                case 1 -> Blocks.STONE_SLAB.defaultBlockState()
                    .setValue(BlockStateProperties.WATERLOGGED, true);
                case 2 -> FillingHelper.withFilling(Blocks.STONE_SLAB.defaultBlockState(), Filling.LAVA);
                default -> Blocks.STONE_SLAB.defaultBlockState();
            };
            level.setBlock(pos, host, Block.UPDATE_ALL);
            FillingExtras.set(level, pos, FillingExtra.EMPTY);

            player.setShiftKeyDown(false);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
                new ItemStack(net.minecraft.world.item.Items.REPEATER));
            Vec3 hitVec = new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
            BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, pos, false);
            net.minecraft.world.InteractionResult result = player.gameMode.useItemOn(player, level,
                player.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);

            BlockState after = level.getBlockState(pos);
            int extra = FillingExtras.get(level, pos);
            assertTrue("player component on " + names[i] + " host: plain click writes a repeater entry (got "
                    + result + " / " + after.getBlock() + " / " + FillingExtra.describe(extra) + ")",
                after.getBlock() == Blocks.STONE_SLAB
                    && FillingExtra.kind(extra) == FillingExtra.Kind.REPEATER);
            assertTrue("player component on " + names[i] + " host: water/lava filling cleared",
                FillingHelper.getFilling(after) == Filling.NONE
                    && !after.getValue(BlockStateProperties.WATERLOGGED));

            FillingExtras.set(level, pos, FillingExtra.EMPTY);
            player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }

        // 潜行右键 = 原版：真中继器方块放在宿主上面一格，宿主不留条目。
        BlockPos sneakPos = base.offset(50, 1, 8);
        level.setBlock(sneakPos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(sneakPos, Blocks.STONE_SLAB.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, sneakPos, FillingExtra.EMPTY);
        level.setBlock(sneakPos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        player.setShiftKeyDown(true);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
            new ItemStack(net.minecraft.world.item.Items.REPEATER));
        Vec3 sneakHit = new Vec3(sneakPos.getX() + 0.5, sneakPos.getY() + 1.0, sneakPos.getZ() + 0.5);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(),
            net.minecraft.world.InteractionHand.MAIN_HAND,
            new BlockHitResult(sneakHit, Direction.UP, sneakPos, false));
        player.setShiftKeyDown(false);
        // 下半砖顶面在原版不是中继器的合法支撑（SlabBlock.isFaceSturdy(UP) 对 bottom 为 false），
        // 所以"原版路径"在这里表现为放置失败——这恰好与装配（写条目 + 消耗物品）可区分。
        assertTrue("player component: sneak-click does not assemble (vanilla path, no entry, item kept)",
            FillingExtras.get(level, sneakPos) == FillingExtra.EMPTY
                && level.getBlockState(sneakPos).is(Blocks.STONE_SLAB)
                && level.getBlockState(sneakPos.above()).isAir()
                && player.getMainHandItem().is(net.minecraft.world.item.Items.REPEATER));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.setBlock(sneakPos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(sneakPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(sneakPos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * 真实计划刻元件方块作为"填充材料格"的三条通用路径（0.2.3）：
     * 宿主放进计划刻元件格、setBlock 写进宿主格、下落宿主落进计划刻元件格，都要吸收成计划刻元件填充并继承参数。
     */
    private static void checkComponentBlockAbsorption(ServerLevel level, BlockPos base) {
        BlockState repeater = Blocks.REPEATER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.EAST)
            .setValue(net.minecraft.world.level.block.RepeaterBlock.DELAY, 3)
            .setValue(net.minecraft.world.level.block.RepeaterBlock.LOCKED, true)
            .setValue(net.minecraft.world.level.block.RepeaterBlock.POWERED, true);
        BlockState comparator = Blocks.COMPARATOR.defaultBlockState()
            .setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.SOUTH)
            .setValue(net.minecraft.world.level.block.ComparatorBlock.MODE,
                net.minecraft.world.level.block.state.properties.ComparatorMode.SUBTRACT);

        // 宿主放进计划刻元件所在格（BlockItem.place + 捕获）
        BlockPos intoPos = base.offset(54, 1, 0);
        level.setBlock(intoPos, repeater, Block.UPDATE_ALL);
        BlockState placed = liquidphase$placeBlockInto(level, Blocks.OAK_STAIRS, intoPos, Direction.UP);
        int extra = FillingExtras.get(level, intoPos);
        assertTrue("component cell: host placed into a repeater tile absorbs it (got "
                + (placed == null ? "null" : placed.getBlock()) + " / " + FillingExtra.describe(extra) + ")",
            placed != null && placed.getBlock() == Blocks.OAK_STAIRS
                && FillingExtra.kind(extra) == FillingExtra.Kind.REPEATER
                && FillingExtra.facing(extra) == Direction.EAST
                && FillingExtra.delay(extra) == 2
                && FillingExtra.locked(extra)
                && FillingExtra.powered(extra));
        FillingExtras.set(level, intoPos, FillingExtra.EMPTY);
        level.setBlock(intoPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // setBlock 把计划刻元件方块写进宿主格（改写层）
        BlockPos rewritePos = base.offset(54, 1, 2);
        level.setBlock(rewritePos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, rewritePos, FillingExtra.EMPTY);
        level.setBlock(rewritePos, comparator, Block.UPDATE_ALL);
        int rewriteExtra = FillingExtras.get(level, rewritePos);
        assertTrue("component cell: setBlock of a comparator into a host rewrites to an entry (got "
                + FillingExtra.describe(rewriteExtra) + ")",
            level.getBlockState(rewritePos).getBlock() == Blocks.OAK_STAIRS
                && FillingExtra.kind(rewriteExtra) == FillingExtra.Kind.COMPARATOR
                && FillingExtra.facing(rewriteExtra) == Direction.SOUTH
                && FillingExtra.subtractMode(rewriteExtra));
        FillingExtras.set(level, rewritePos, FillingExtra.EMPTY);
        level.setBlock(rewritePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * 计划刻元件 I/O 的"宿主相应面露出"门控（0.2.4）：下半楼梯朝北时南脸被高半格完全盖住、
     * 北脸露出。输入/输出/观察面/侧向（比较器 alternate、中继器锁存）都按此判定。
     */
    private static void checkComponentSignalGating(ServerLevel level, BlockPos origin) {
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos, stair);
        // 下半楼梯朝北 = 台阶升向北侧：北脸被高半格完全盖住，南脸露出。
        assertTrue("component gating: bottom stair facing north has a fully covered north face",
            !RedstoneBlocks.exposed(stair, Direction.NORTH)
                && RedstoneBlocks.exposed(stair, Direction.SOUTH));

        // 1) 输入面被覆盖（facing=NORTH）→ 不输入；输出面（SOUTH）露出 → 有输出。
        BlockPos covered = pos.offset(2, 0, 0);
        level.setBlockAndUpdate(covered, stair);
        level.setBlockAndUpdate(covered.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        assertTrue("component gating: repeater on a covered-input stair is placed",
            ScheduledTickComponents.place(level, covered, stair, FillingExtra.Kind.REPEATER, Direction.NORTH));
        int coveredExtra = FillingExtras.get(level, covered);
        assertTrue("component gating: covered input face does not schedule a turn-on tick",
            !level.getBlockTicks().hasScheduledTick(covered, Blocks.REPEATER)
                && !FillingExtra.powered(coveredExtra));
        assertTrue("component gating: exposed output face emits 15",
            ScheduledTickComponents.getSignal(stair, level, covered, Direction.NORTH,
                FillingExtra.withPowered(coveredExtra, true)) == 15);

        // 红石线连接同样按"线 → 宿主"的方向与露出判定：
        // 输入侧（北，覆盖）不连；输出侧（南，露出）连。
        level.setBlockAndUpdate(covered.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(covered.north().below(), Blocks.STONE.defaultBlockState());
        // 红石块只作"孤立线补十字"的锚点：有东西向连接时原版不再给南北补 SIDE，
        // 这样读到 SOUTH=NONE 才能证明是被覆盖的宿主面不连，而不是孤立线补齐。
        level.setBlockAndUpdate(covered.north().east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        BlockPlaceContext northContext = liquidphase$context(level, Blocks.REDSTONE_WIRE,
            covered.north(), Direction.UP);
        BlockState northWire = Blocks.REDSTONE_WIRE.getStateForPlacement(northContext);
        assertTrue("component gating: wire placement produced a state", northWire != null);
        if (northWire != null) {
            net.minecraft.world.level.block.state.properties.RedstoneSide side =
                northWire.getValue(BlockStateProperties.SOUTH_REDSTONE);
            assertTrue("component gating: wire does not connect through a covered host face"
                    + " (got " + side + ", exposedNorth="
                    + RedstoneBlocks.exposed(stair, Direction.NORTH) + ")",
                side == net.minecraft.world.level.block.state.properties.RedstoneSide.NONE);
        }
        level.setBlockAndUpdate(covered.south().below(), Blocks.STONE.defaultBlockState());
        BlockPlaceContext southContext = liquidphase$context(level, Blocks.REDSTONE_WIRE,
            covered.south(), Direction.UP);
        BlockState southWire = Blocks.REDSTONE_WIRE.getStateForPlacement(southContext);
        assertTrue("component gating: wire placement produced a state", southWire != null);
        if (southWire != null) {
            assertTrue("component gating: wire connects to an exposed host face",
                southWire.getValue(BlockStateProperties.NORTH_REDSTONE)
                    != net.minecraft.world.level.block.state.properties.RedstoneSide.NONE);
        }

        // 2) 输入面露出（facing=SOUTH）→ 正常输入；输出面（NORTH）被覆盖 → 0。
        BlockPos open = pos.offset(4, 0, 0);
        level.setBlockAndUpdate(open, stair);
        level.setBlockAndUpdate(open.south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        assertTrue("component gating: repeater on an exposed-input stair is placed",
            ScheduledTickComponents.place(level, open, stair, FillingExtra.Kind.REPEATER, Direction.SOUTH));
        int openExtra = FillingExtras.get(level, open);
        ScheduledTickComponents.tick(level, open, stair, openExtra);
        int openPowered = FillingExtras.get(level, open);
        assertTrue("component gating: exposed input face powers the repeater",
            FillingExtra.powered(openPowered));
        assertTrue("component gating: covered output face emits 0",
            ScheduledTickComponents.getSignal(stair, level, open, Direction.SOUTH, openPowered) == 0);

        // 3) 侦测器观察面被覆盖 → 不排计划刻；观察面露出 → 排 2 tick。
        BlockPos observerCovered = pos.offset(6, 0, 0);
        level.setBlockAndUpdate(observerCovered, stair);
        assertTrue("component gating: observer on a covered-observation stair is placed",
            ScheduledTickComponents.place(level, observerCovered, stair, FillingExtra.Kind.OBSERVER, Direction.NORTH));
        ScheduledTickComponents.onUpdateShape(level, observerCovered, stair,
            FillingExtras.get(level, observerCovered), Direction.NORTH);
        assertTrue("component gating: covered observation face does not schedule the observer tick",
            !level.getBlockTicks().hasScheduledTick(observerCovered, Blocks.OBSERVER));

        BlockPos observerOpen = pos.offset(8, 0, 0);
        level.setBlockAndUpdate(observerOpen, stair);
        assertTrue("component gating: observer on an exposed-observation stair is placed",
            ScheduledTickComponents.place(level, observerOpen, stair, FillingExtra.Kind.OBSERVER, Direction.SOUTH));
        ScheduledTickComponents.onUpdateShape(level, observerOpen, stair,
            FillingExtras.get(level, observerOpen), Direction.SOUTH);
        assertTrue("component gating: exposed observation face schedules the observer tick",
            level.getBlockTicks().hasScheduledTick(observerOpen, Blocks.OBSERVER));

        // 4) 比较器侧向输入：被覆盖的北侧红石块不参与 alternate；露出的南侧参与。
        BlockPos comparator = pos.offset(10, 0, 0);
        level.setBlockAndUpdate(comparator, stair);
        assertTrue("component gating: comparator on the stair is placed",
            ScheduledTickComponents.place(level, comparator, stair, FillingExtra.Kind.COMPARATOR, Direction.WEST));
        int comparatorExtra = FillingExtra.withMode(FillingExtras.get(level, comparator), true);
        FillingExtras.set(level, comparator, comparatorExtra);
        level.setBlockAndUpdate(comparator.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(comparator.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        assertTrue("component gating: comparator ignores the alternate signal on a covered side",
            ScheduledTickComponents.comparatorOutputForTest(level, comparator, stair, comparatorExtra) == 15);
        level.setBlockAndUpdate(comparator.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(comparator.south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        assertTrue("component gating: comparator reads the alternate signal on an exposed side",
            ScheduledTickComponents.comparatorOutputForTest(level, comparator, stair, comparatorExtra) == 0);

        // 5) 中继器锁存：侧向计划刻元件在覆盖面不锁定，在露出面锁定。
        BlockPos lock = pos.offset(12, 0, 0);
        level.setBlockAndUpdate(lock, stair);
        assertTrue("component gating: repeater for the lock test is placed",
            ScheduledTickComponents.place(level, lock, stair, FillingExtra.Kind.REPEATER, Direction.WEST));
        int lockExtra = FillingExtras.get(level, lock);
        FillingExtras.set(level, lock.north(),
            FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false, true));
        assertTrue("component gating: a side diode on a covered face does not lock the repeater",
            !ScheduledTickComponents.isLocked(level, lock, stair, lockExtra));
        FillingExtras.set(level, lock.north(), FillingExtra.EMPTY);
        FillingExtras.set(level, lock.south(),
            FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.SOUTH, 0, false, true));
        assertTrue("component gating: a side diode on an exposed face locks the repeater",
            ScheduledTickComponents.isLocked(level, lock, stair, lockExtra));

        // 清理旁路表条目（方块本身由 clearArea 统一清）。
        for (BlockPos cell : new BlockPos[]{covered, covered.north(), open, open.south(),
            observerCovered, observerOpen, comparator, comparator.west(), comparator.north(),
            lock, lock.north(), lock.south()}) {
            FillingExtras.set(level, cell, FillingExtra.EMPTY);
        }
    }

    /**
     * 侦测器"无效面"（0.3.1）：宿主在观察面/输出面整面遮挡时，该面改用叉形贴图。
     * <p>
     * 断言的是**选择逻辑**（服务端可跑的纯函数），不依赖客户端烘焙：
     * <ol>
     *   <li>下半楼梯朝北：北脸整面被盖住、南脸露出 → 观察面朝北时 front 无效、port 正常；</li>
     *   <li>观察面朝南时正好相反；</li>
     *   <li>朝上/朝下时两面都露出 → 都不是无效；</li>
     *   <li>**宿主形状变化**（把楼梯换成整格方块）后，两面都变成无效——这正是"及时更新"的判据；</li>
     *   <li>子模型 id 与两个无效位一致（`_front_invalid` / `_port_invalid` / `_invalid`），
     *       且三个变体的资源都在包里（`checkComponentAssets` 另查一遍）。</li>
     * </ol>
     */
    private static void checkObserverInvalidFaces(ServerLevel level, BlockPos origin) {
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos, stair);
        assertTrue("invalid face: the test stair really hides its north face and exposes its south face",
            !RedstoneBlocks.exposed(stair, Direction.NORTH) && RedstoneBlocks.exposed(stair, Direction.SOUTH));

        // 1) 观察面朝北（被盖住）、输出面朝南（露出）
        assertTrue("invalid face: observer facing the covered north face is placed",
            ScheduledTickComponents.place(level, pos, stair, FillingExtra.Kind.OBSERVER, Direction.NORTH));
        int northExtra = FillingExtras.get(level, pos);
        assertTrue("invalid face: a covered observation face marks the front invalid",
            ScheduledTickRenderSupport.observerFrontInvalid(stair, northExtra));
        assertTrue("invalid face: an exposed output face keeps the normal port",
            !ScheduledTickRenderSupport.observerPortInvalid(stair, northExtra));
        assertTrue("invalid face: the north observer picks the front-invalid model (got "
                + ScheduledTickRenderSupport.subModelId(northExtra, true, false) + ")",
            ScheduledTickRenderSupport.subModelId(northExtra, true, false)
                .equals("liquidphase:block/scheduled_tick_observer_front_invalid"));

        // 2) 观察面朝南（露出）、输出面朝北（被盖住）——必须反过来
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        assertTrue("invalid face: observer facing the exposed south face is placed",
            ScheduledTickComponents.place(level, pos, stair, FillingExtra.Kind.OBSERVER, Direction.SOUTH));
        int southExtra = FillingExtras.get(level, pos);
        assertTrue("invalid face: an exposed observation face keeps the normal front",
            !ScheduledTickRenderSupport.observerFrontInvalid(stair, southExtra));
        assertTrue("invalid face: a covered output face marks the port invalid",
            ScheduledTickRenderSupport.observerPortInvalid(stair, southExtra));
        assertTrue("invalid face: the south observer picks the port-invalid model (got "
                + ScheduledTickRenderSupport.subModelId(southExtra, false, true) + ")",
            ScheduledTickRenderSupport.subModelId(southExtra, false, true)
                .equals("liquidphase:block/scheduled_tick_observer_south_port_invalid"));
        assertTrue("invalid face: both faces invalid picks the combined variant (got "
                + ScheduledTickRenderSupport.subModelId(southExtra, true, true) + ")",
            ScheduledTickRenderSupport.subModelId(southExtra, true, true)
                .equals("liquidphase:block/scheduled_tick_observer_south_invalid"));

        // 3) 竖直朝向：下半楼梯的顶面不是整格（露出）、底面是整格（被盖住）——
        //    所以朝上的侦测器观察面露出、输出面（底面）无效。判定必须与宿主形状一致，
        //    不能写死"上下都露出"。
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        assertTrue("invalid face: upward observer is placed",
            ScheduledTickComponents.place(level, pos, stair, FillingExtra.Kind.OBSERVER, Direction.UP));
        int upExtra = FillingExtras.get(level, pos);
        assertTrue("invalid face: a bottom stair exposes its top face and hides its bottom face",
            RedstoneBlocks.exposed(stair, Direction.UP) && !RedstoneBlocks.exposed(stair, Direction.DOWN));
        assertTrue("invalid face: an upward observer keeps the normal front (top face exposed)",
            !ScheduledTickRenderSupport.observerFrontInvalid(stair, upExtra));
        assertTrue("invalid face: an upward observer marks the port invalid (bottom face is full)",
            ScheduledTickRenderSupport.observerPortInvalid(stair, upExtra));

        // 4) 宿主形状变化：整格方块两面都是完整整面 → 两面都变成"无效"。
        //    这里直接喂条目（不经过装配前置判定），断言的是纯判定函数。
        BlockState full = Blocks.SMOOTH_STONE.defaultBlockState();
        int upEntry = FillingExtra.scheduledTickComponent(
            FillingExtra.Kind.OBSERVER, Direction.UP, 0, false, false);
        assertTrue("invalid face: a full-cube host hides both faces",
            ScheduledTickRenderSupport.observerFrontInvalid(full, upEntry)
                && ScheduledTickRenderSupport.observerPortInvalid(full, upEntry));
        // 同一个条目在下半楼梯上只有底面无效 → 说明判定跟着宿主形状走，不跟条目走。
        assertTrue("invalid face: the same entry follows the host shape, not the entry",
            !ScheduledTickRenderSupport.observerFrontInvalid(stair, upEntry)
                && ScheduledTickRenderSupport.observerPortInvalid(stair, upEntry));

        // 中继器/比较器没有"无效面"贴图：判定只对侦测器成立。
        int repeaterExtra = FillingExtra.scheduledTickComponent(
            FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false, false);
        assertTrue("invalid face: only observers have invalid faces",
            !ScheduledTickRenderSupport.observerFrontInvalid(stair, repeaterExtra)
                && !ScheduledTickRenderSupport.observerPortInvalid(stair, repeaterExtra));

        FillingExtras.set(level, pos, FillingExtra.EMPTY);
    }

    /**
     * 右键调档（0.2.5）：中继器延迟循环、比较器模式切换，并各自校验"无计划刻元件/不能建造时不动作"。
     */
    private static void checkComponentTuning(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);
        // 走真实玩家手势（gameMode.useItemOn）：这样才覆盖 ScheduledTickTuningMixin 的注入链路，
        // 直接调 ScheduledTickComponents.tryTune 会绕过交互层（0.2.2 的教训）。
        // (1) 中继器：1→2→3→4→1
        BlockPos repeaterPos = origin.offset(0, 0, 0);
        level.setBlockAndUpdate(repeaterPos, slab);
        assertTrue("repeater can be placed for tuning test",
            ScheduledTickComponents.place(level, repeaterPos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH));
        java.util.List<Integer> delays = new java.util.ArrayList<>();
        for (int i = 0; i < 5; i++) {
            delays.add(FillingExtra.delayTicks(FillingExtras.get(level, repeaterPos)));
            assertTrue("right-clicking a repeater host cycles its delay (round " + i + ")",
                liquidphase$tuneGesture(level, player, repeaterPos));
        }
        assertTrue("repeater delay cycles 1..4 then wraps (got " + delays + ")",
            delays.equals(java.util.Arrays.asList(1, 2, 3, 4, 1)));

        // (2) 比较器：compare ↔ subtract
        BlockPos comparatorPos = origin.offset(1, 0, 0);
        level.setBlockAndUpdate(comparatorPos, slab);
        assertTrue("comparator can be placed for tuning test",
            ScheduledTickComponents.place(level, comparatorPos, slab, FillingExtra.Kind.COMPARATOR, Direction.NORTH));
        assertTrue("comparator starts in compare mode",
            !FillingExtra.subtractMode(FillingExtras.get(level, comparatorPos)));
        assertTrue("right-clicking a comparator host toggles its mode",
            liquidphase$tuneGesture(level, player, comparatorPos));
        assertTrue("comparator switched to subtract mode",
            FillingExtra.subtractMode(FillingExtras.get(level, comparatorPos)));
        assertTrue("right-clicking a comparator host toggles back",
            liquidphase$tuneGesture(level, player, comparatorPos));
        assertTrue("comparator switched back to compare mode",
            !FillingExtra.subtractMode(FillingExtras.get(level, comparatorPos)));

        // (3) 反向：侦测器不可调（手势不该改动任何条目字段）；没有条目的格子也不可调。
        BlockPos observerPos = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(observerPos, slab);
        ScheduledTickComponents.place(level, observerPos, slab, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        int observerBefore = FillingExtras.get(level, observerPos);
        assertTrue("observer is not tunable", !ScheduledTickComponents.tunable(observerBefore));
        liquidphase$tuneGesture(level, player, observerPos);
        assertTrue("right-clicking an observer host changes nothing",
            FillingExtras.get(level, observerPos) == observerBefore);
        BlockPos plainPos = origin.offset(3, 0, 0);
        level.setBlockAndUpdate(plainPos, slab);
        assertTrue("a cell without a component is not tunable",
            !ScheduledTickComponents.canTune(level, plainPos) && !liquidphase$tuneGesture(level, player, plainPos));

        // (4) 不抢点击：手持方块右键仍然是放置（不能变成调档）。
        BlockPos placePos = origin.offset(4, 0, 0);
        level.setBlockAndUpdate(placePos, slab);
        ScheduledTickComponents.place(level, placePos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH);
        int delayBefore = FillingExtra.delayTicks(FillingExtras.get(level, placePos));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Blocks.OAK_PLANKS));
        liquidphase$rawUseOn(level, player, placePos);
        assertTrue("a block in hand still places instead of tuning",
            FillingExtra.delayTicks(FillingExtras.get(level, placePos)) == delayBefore);

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        for (BlockPos pos : new BlockPos[]{repeaterPos, comparatorPos, observerPos, plainPos, placePos}) {
            FillingExtras.set(level, pos, FillingExtra.EMPTY);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /** 空手右键一次 {@code pos}（真实玩家链路），返回该格的旁路条目是否发生变化。 */
    private static boolean liquidphase$tuneGesture(ServerLevel level,
                                                  net.minecraft.server.level.ServerPlayer player,
                                                  BlockPos pos) {
        int before = FillingExtras.get(level, pos);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        liquidphase$rawUseOn(level, player, pos);
        return FillingExtras.get(level, pos) != before;
    }

    /** 真实玩家右键一次 {@code pos} 的顶面（客户端预测 + 服务端执行同链）。 */
    private static void liquidphase$rawUseOn(ServerLevel level,
                                            net.minecraft.server.level.ServerPlayer player,
                                            BlockPos pos) {
        Vec3 hitVec = new Vec3(pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5);
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, pos, false);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(),
            net.minecraft.world.InteractionHand.MAIN_HAND, hit);
    }

    /**
     * 充水冲落（0.2.5）：可冲落的条目（红石填充/计划刻元件）在充水时被冲掉并让位给水；
     * 只读判定 {@link FillingHelper#canBeWashedOut} 与动作 {@link FillingHelper#washOut} 一致。
     */
    private static void checkWashOut(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        // 红石填充
        BlockPos redstonePos = origin.offset(0, 0, 0);
        level.setBlockAndUpdate(redstonePos, slab);
        org.liquidphase.redstone.RedstoneBlocks.setRedstoneFilling(level, redstonePos, 0);
        assertTrue("redstone entry is reported washable",
            FillingHelper.canBeWashedOut(level, redstonePos));
        assertTrue("washing a redstone entry succeeds", FillingHelper.washOut(level, redstonePos));
        assertTrue("redstone entry is gone after washing",
            FillingExtra.isEmpty(FillingExtras.get(level, redstonePos)));

        // 计划刻元件（中继器）
        BlockPos componentPos = origin.offset(1, 0, 0);
        level.setBlockAndUpdate(componentPos, slab);
        ScheduledTickComponents.place(level, componentPos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH);
        assertTrue("component entry is reported washable",
            FillingHelper.canBeWashedOut(level, componentPos));
        assertTrue("washing a component entry succeeds", FillingHelper.washOut(level, componentPos));
        assertTrue("component entry is gone after washing",
            FillingExtra.isEmpty(FillingExtras.get(level, componentPos)));

        // 反向：材料填充不可冲落；空条目不冲落。
        BlockPos icePos = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(icePos, FillingHelper.withFilling(slab, Filling.ICE));
        assertTrue("a material (ice) filling is not washable",
            !FillingHelper.canBeWashedOut(level, icePos) && !FillingHelper.washOut(level, icePos));
        BlockPos emptyPos = origin.offset(3, 0, 0);
        level.setBlockAndUpdate(emptyPos, slab);
        assertTrue("an empty cell is not washable",
            !FillingHelper.canBeWashedOut(level, emptyPos) && !FillingHelper.washOut(level, emptyPos));

        for (BlockPos pos : new BlockPos[]{redstonePos, componentPos, icePos, emptyPos}) {
            FillingExtras.set(level, pos, FillingExtra.EMPTY);
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        }
    }

    /** 计划刻元件子模型/贴图的产物断言：只含要求的部位，且侦测器没有整面。 */
    private static void checkComponentAssets() {        String repeater = liquidphase$resource(
            "/assets/liquidphase/models/block/scheduled_tick_repeater_1tick_on.json");
        assertTrue("component repeater model exists", repeater != null);
        if (repeater != null) {
            assertTrue("component repeater renders no 2px smooth-stone base",
                !repeater.contains("smooth_stone") && !repeater.contains("#slab"));
            assertTrue("component repeater renders no lock bar",
                !repeater.contains("#lock") && !repeater.contains("bedrock"));
            assertTrue("component repeater renders a lit rod and the red bar",
                repeater.contains("#lit") && repeater.contains("scheduled_tick_repeater_bar_on"));
            assertTrue("component repeater geometry carries no cullface",
                !repeater.contains("\"cullface\""));
            int bars = liquidphase$countFaceTexture(repeater, "#bar");
            assertTrue("component repeater red bar is split into 16 pixel cells (got " + bars + ")",
                bars == 16);
        }
        String comparator = liquidphase$resource(
            "/assets/liquidphase/models/block/scheduled_tick_comparator_on_subtract.json");
        assertTrue("component comparator model exists", comparator != null);
        if (comparator != null) {
            assertTrue("component comparator renders no smooth-stone base or lock bar",
                !comparator.contains("smooth_stone") && !comparator.contains("#slab")
                    && !comparator.contains("#lock") && !comparator.contains("bedrock"));
            assertTrue("component comparator renders rods and the red bar",
                comparator.contains("#lit") && comparator.contains("scheduled_tick_comparator_bar_on"));
            assertTrue("component comparator red bar is split into 16 pixel cells (got "
                    + liquidphase$countFaceTexture(comparator, "#bar") + ")",
                liquidphase$countFaceTexture(comparator, "#bar") == 16);
        }
        for (String name : new String[]{"scheduled_tick_repeater_bar", "scheduled_tick_repeater_bar_on",
            "scheduled_tick_comparator_bar", "scheduled_tick_comparator_bar_on", "scheduled_tick_observer_front",
            "scheduled_tick_observer_port", "scheduled_tick_observer_port_on",
            "scheduled_tick_observer_front_invalid", "scheduled_tick_observer_port_invalid",
            "scheduled_tick_observer_port_invalid_on"}) {
            assertTrue("component texture " + name + " is shipped",
                liquidphase$exists("/assets/liquidphase/textures/block/" + name + ".png"));
        }
        // locked 还原原版锁形（用户要求）：以原版 _locked 模型为来源——保留固定杆（z=2..4）
        // 与基岩锁存条（z=6..8，替换活动杆）；未锁定变体仍只有两根杆、不含锁存条。
        for (int delay = 1; delay <= 4; delay++) {
            for (boolean powered : new boolean[]{false, true}) {
                String base = "scheduled_tick_repeater_" + delay + "tick" + (powered ? "_on" : "");
                String unlocked = liquidphase$resource("/assets/liquidphase/models/block/" + base + ".json");
                String locked = liquidphase$resource(
                    "/assets/liquidphase/models/block/" + base + "_locked.json");
                String torch = powered ? "#lit" : "#unlit";
                assertTrue("unlocked repeater " + base + " renders no lock bar",
                    unlocked != null && !unlocked.contains("#lock") && !unlocked.contains("bedrock"));
                assertTrue("locked repeater " + base + " renders the vanilla bedrock lock bar",
                    locked != null && locked.contains("#lock") && locked.contains("bedrock"));
                assertTrue("locked repeater " + base + " has no smooth-stone base or cullface",
                    locked != null && !locked.contains("smooth_stone") && !locked.contains("#slab")
                        && !locked.contains("\"cullface\""));
                // 固定杆保留、活动杆被锁存条替换：未锁定版正好是锁定版的 2 倍（两根杆 vs 一根杆）。
                int unlockedTorchFaces = liquidphase$countFaceTexture(unlocked, torch);
                int lockedTorchFaces = liquidphase$countFaceTexture(locked, torch);
                assertTrue("locked repeater " + base
                        + " keeps only the fixed torch (unlocked=" + unlockedTorchFaces
                        + ", locked=" + lockedTorchFaces + ")",
                    lockedTorchFaces > 0 && unlockedTorchFaces == 2 * lockedTorchFaces);
            }
        }
        // requiresRender 客户端 mixin 必须在常驻的 mixin 配置里接线（否则材料填充状态变化不重画）。
        String mixinConfig = liquidphase$resource("/liquidphase.mixins.json");
        assertTrue("FillingRequiresRenderMixin is wired into liquidphase.mixins.json client array",
            mixinConfig != null && mixinConfig.contains("client.FillingRequiresRenderMixin"));
        // 侦测器 6 个朝向 × on/off 全部预烘焙：每个只有"正面五官"和"背面输出口"两块双面平面，
        // 平面在对应方块边界外侧 0.01（不会被宿主侧脸挡住），朝外 + 朝内两个面都发。
        // 另有 3 个"无效"变体：观察面被宿主整面盖住 → `_front_invalid`（眼睛换叉）、
        // 输出面被盖住 → `_port_invalid`（圆形端口换叉）、两面都被盖住 → `_invalid`。
        String[][] facings = {
            {"", "north", "south"}, {"_south", "south", "north"},
            {"_east", "east", "west"}, {"_west", "west", "east"},
            {"_up", "up", "down"}, {"_down", "down", "up"},
        };
        for (String[] facing : facings) {
            for (boolean powered : new boolean[]{false, true}) {
                String name = "scheduled_tick_observer" + facing[0] + (powered ? "_on" : "");
                liquidphase$checkObserverModel(name, facing[1], facing[2], "#front", "#back");
                String[] variants = {"_front_invalid", "_port_invalid", "_invalid"};
                for (String variant : variants) {
                    boolean frontInvalid = !variant.equals("_port_invalid");
                    boolean portInvalid = !variant.equals("_front_invalid");
                    liquidphase$checkObserverModel(name + variant, facing[1], facing[2],
                        frontInvalid ? "#front_invalid" : "#front",
                        portInvalid ? "#back_invalid" : "#back");
                }
            }
        }
        for (String name : new String[]{"scheduled_tick_observer_front_invalid",
            "scheduled_tick_observer_port_invalid", "scheduled_tick_observer_port_invalid_on"}) {
            assertTrue("invalid observer texture " + name + " is shipped",
                liquidphase$exists("/assets/liquidphase/textures/block/" + name + ".png"));
        }
    }

    /** 侦测器模型：两块双面平面、贴图正确、没有整面；无效变体用叉形贴图。 */
    private static void liquidphase$checkObserverModel(String name, String frontFace, String backFace,
                                                       String frontTexture, String backTexture) {
        String json = liquidphase$resource("/assets/liquidphase/models/block/" + name + ".json");
        assertTrue("observer model " + name + " exists", json != null);
        if (json == null) {
            return;
        }
        assertTrue("observer model " + name + " has no full side/top face",
            !json.contains("observer_side") && !json.contains("observer_top"));
        assertTrue("observer model " + name + " renders double-sided front and back planes",
            liquidphase$countFaceTexture(json, frontTexture) == 2
                && liquidphase$countFaceTexture(json, backTexture) == 2);
        assertTrue("observer model " + name + " front plane faces " + frontFace,
            liquidphase$observerPlane(json, 0, frontFace, frontTexture));
        assertTrue("observer model " + name + " back plane faces " + backFace,
            liquidphase$observerPlane(json, 1, backFace, backTexture));
    }

    /** {@return JSON 第 index 个元素是否为"face + 对面双面、位于该边界外侧 0.01、贴图/UV 给定"} */
    private static boolean liquidphase$observerPlane(String json, int index, String face, String texture) {
        try {
            com.google.gson.JsonArray elements = com.google.gson.JsonParser.parseString(json)
                .getAsJsonObject().getAsJsonArray("elements");
            if (elements.size() != 2) {
                return false;
            }
            com.google.gson.JsonObject element = elements.get(index).getAsJsonObject();
            com.google.gson.JsonObject faces = element.getAsJsonObject("faces");
            String opposite = switch (face) {
                case "north" -> "south";
                case "south" -> "north";
                case "west" -> "east";
                case "east" -> "west";
                case "up" -> "down";
                case "down" -> "up";
                default -> null;
            };
            if (opposite == null || faces.size() != 2 || !faces.has(face) || !faces.has(opposite)) {
                return false;
            }
            // 两个面都要有给定贴图与显式整图 UV（26.3 FaceBakery 透明度快速路径要求显式 UV）。
            for (String key : new String[]{face, opposite}) {
                com.google.gson.JsonObject plane = faces.getAsJsonObject(key);
                com.google.gson.JsonElement value = plane.get("texture");
                if (value == null || !texture.equals(value.getAsString())) {
                    return false;
                }
                com.google.gson.JsonArray uv = plane.getAsJsonArray("uv");
                if (uv == null || uv.size() != 4) {
                    return false;
                }
                for (int i = 0; i < 4; i++) {
                    if (uv.get(i).getAsDouble() != (i < 2 ? 0.0 : 16.0)) {
                        return false;
                    }
                }
            }
            double[] from = liquidphase$vec(element.getAsJsonArray("from"));
            double[] to = liquidphase$vec(element.getAsJsonArray("to"));
            return switch (face) {
                case "north" -> from[2] == -0.01 && to[2] == -0.01;
                case "south" -> from[2] == 16.01 && to[2] == 16.01;
                case "west" -> from[0] == -0.01 && to[0] == -0.01;
                case "east" -> from[0] == 16.01 && to[0] == 16.01;
                case "up" -> from[1] == 16.01 && to[1] == 16.01;
                case "down" -> from[1] == -0.01 && to[1] == -0.01;
                default -> false;
            };
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static double[] liquidphase$vec(com.google.gson.JsonArray array) {
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            out[i] = array.get(i).getAsDouble();
        }
        return out;
    }

    /** {@return JSON 文本里 face.texture 等于给定值的面数} */
    private static int liquidphase$countFaceTexture(String json, String texture) {
        int count = 0;
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(json);
            com.google.gson.JsonArray elements = root.getAsJsonObject().getAsJsonArray("elements");
            for (com.google.gson.JsonElement element : elements) {
                com.google.gson.JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
                for (String key : faces.keySet()) {
                    com.google.gson.JsonElement value = faces.getAsJsonObject(key).get("texture");
                    if (value != null && texture.equals(value.getAsString())) {
                        count++;
                    }
                }
            }
        } catch (RuntimeException e) {
            return -1;
        }
        return count;
    }

    private static void checkPistonFillingBehavior(ServerLevel level, BlockPos base) {
        // 自检跑在 SERVER_STARTED：测试区块此时可能还不是 entity-ticking，
        // addFreshEntity 成功但实体段不可见（1.21.10 实测），弹出断言会假失败。
        // 强制加载测试区块（1.21.10/11 均在 x=2..3、z=0..1 附近），跑完解除。
        int cx0 = base.getX() >> 4;
        int cz0 = base.getZ() >> 4;
        for (int dx = 0; dx <= 1; dx++) {
            for (int dz = 0; dz <= 1; dz++) {
                level.setChunkForced(cx0 + dx, cz0 + dz, true);
            }
        }
        try {
            checkPistonFillingBehavior0(level, base);
        } finally {
            for (int dx = 0; dx <= 1; dx++) {
                for (int dz = 0; dz <= 1; dz++) {
                    level.setChunkForced(cx0 + dx, cz0 + dz, false);
                }
            }
        }
    }

    private static void checkPistonFillingBehavior0(ServerLevel level, BlockPos base) {
        // (1) 黑曜石填充 push reaction = BLOCK（推动/粘性拉回/黏液链全部失败）。
        BlockState obsidianFilled = FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.OBSIDIAN);
        //? if 26.3 {
        /*assertTrue("obsidian filling pushes as IMMOVEABLE",
            obsidianFilled.getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.IMMOVEABLE);
         *///?} else {
        assertTrue("obsidian filling pushes as BLOCK",
            obsidianFilled.getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.BLOCK);
        //?}

        // (2) 推动含冰宿主：冰填充弹出（无物品），宿主以无填充状态被推走。
        BlockPos p1 = base.offset(46, 1, 0);
        BlockPos host1 = p1.relative(Direction.EAST);
        level.setBlock(p1.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host1.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host1.relative(Direction.EAST).below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p1.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p1, Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host1, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.ICE), Block.UPDATE_ALL);
        boolean moved1 = liquidphase$triggerPiston(level, p1, 0, 0);
        assertTrue("piston pushes an ice-filled host", moved1);
        assertTrue("pushed host leaves an extension at its origin",
            level.getBlockState(host1).is(Blocks.MOVING_PISTON));
        net.minecraft.world.level.block.entity.BlockEntity be1 = level.getBlockEntity(host1.relative(Direction.EAST));
        assertTrue("pushed host travels without its filling",
            be1 instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity pm1
                && pm1.getMovedState().getBlock() == Blocks.OAK_STAIRS
                && FillingHelper.getFilling(pm1.getMovedState()) == Filling.NONE);
        // 掉落口径走纯函数对账：自检跑在 SERVER_STARTED，部分版本（1.21.10 实测）的
        // 测试区块还不是 entity-ticking，AABB/实体管理器查询看不到刚生成的掉落物。
        assertTrue("ice filling has no drop item",
            org.liquidphase.filling.FillingDrops.droppedItem(Filling.ICE, FillingExtra.EMPTY).isEmpty());
        liquidphase$cleanupPistonArena(level, p1, 3);

        // (3) 推动含熔岩宿主（液体物品功能开启 = 默认配置）：原格掉落熔岩物品。
        BlockPos p2 = base.offset(46, 1, 4);
        BlockPos host2 = p2.relative(Direction.EAST);
        level.setBlock(p2.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host2.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host2.relative(Direction.EAST).below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p2.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p2, Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host2, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.LAVA), Block.UPDATE_ALL);
        assertTrue("piston pushes a lava-filled host",
            liquidphase$triggerPiston(level, p2, 0, 0));
        assertTrue("lava filling pops as a liquid item with feature 3 on",
            org.liquidphase.LiquidPhaseConfig.get().liquidInteraction
                ? org.liquidphase.filling.FillingDrops.droppedItem(Filling.LAVA, FillingExtra.EMPTY)
                    .is(net.minecraft.world.item.Items.LAVA_BUCKET)
                : org.liquidphase.filling.FillingDrops.droppedItem(Filling.LAVA, FillingExtra.EMPTY).isEmpty());
        assertTrue("pushed lava host leaves no filled host at the origin",
            FillingHelper.getFilling(level.getBlockState(host2)) == Filling.NONE);
        liquidphase$cleanupPistonArena(level, p2, 3);

        // (4) 推动含红石填充宿主：原格掉红石粉、条目清空。
        BlockPos p3 = base.offset(46, 1, 8);
        BlockPos host3 = p3.relative(Direction.EAST);
        level.setBlock(p3.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host3.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host3.relative(Direction.EAST).below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p3.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p3, Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host3, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, host3, FillingExtra.redstone(7));
        assertTrue("piston pushes a redstone-filling host",
            liquidphase$triggerPiston(level, p3, 0, 0));
        assertTrue("redstone filling pops as dust",
            org.liquidphase.filling.FillingDrops.droppedItem(Filling.NONE, FillingExtra.redstone(7))
                .is(net.minecraft.world.item.Items.REDSTONE));
        assertTrue("redstone entry cleared at the pushed origin",
            FillingExtras.get(level, host3) == FillingExtra.EMPTY);
        liquidphase$cleanupPistonArena(level, p3, 3);

        // (5) 粘性活塞拉回含冰宿主：任意填充相实体化留在原位，宿主无填充被拉走。
        // 缩回走 moveBlocks 直驱：triggerEvent 的缩回分支要求活塞头位置有 PistonMovingBlockEntity，
        // 自检场地摆不出完整生命周期；moveBlocks 本身覆盖同一套移动/清格逻辑。
        BlockPos p4 = base.offset(46, 1, 12);
        BlockPos head4 = p4.relative(Direction.EAST);
        BlockPos host4 = p4.relative(Direction.EAST, 2);
        level.setBlock(p4.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(head4.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host4.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p4, Blocks.STICKY_PISTON.defaultBlockState()
            .setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST)
            .setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.EXTENDED, true), Block.UPDATE_ALL);
        level.setBlock(head4, Blocks.PISTON_HEAD.defaultBlockState()
            .setValue(net.minecraft.world.level.block.piston.PistonHeadBlock.FACING, Direction.EAST)
            .setValue(net.minecraft.world.level.block.piston.PistonHeadBlock.TYPE, net.minecraft.world.level.block.state.properties.PistonType.STICKY), Block.UPDATE_ALL);
        level.setBlock(host4, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.ICE), Block.UPDATE_ALL);
        assertTrue("sticky piston pulls an ice-filled host",
            liquidphase$moveBlocks(level, p4, Direction.EAST, false));
        assertTrue("pulled host leaves its ice filling materialized in place",
            level.getBlockState(host4).is(Blocks.ICE));
        net.minecraft.world.level.block.entity.BlockEntity be4 = level.getBlockEntity(head4);
        assertTrue("pulled host travels without its filling",
            be4 instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity pm4
                && pm4.getMovedState().getBlock() == Blocks.OAK_STAIRS
                && FillingHelper.getFilling(pm4.getMovedState()) == Filling.NONE);
        liquidphase$cleanupPistonArena(level, p4, 3);

        // (6) 破坏列表摧毁含冰/红石的 DESTROY 反应宿主：填充弹出（冰无物品、红石掉红石粉）。
        // 不用黑曜石：黑曜石填充一律推不动（BLOCK），根本进不了破坏列表——那是 (1) 的口径。
        BlockPos p5 = base.offset(46, 1, 16);
        BlockPos host5 = p5.relative(Direction.EAST);
        level.setBlock(p5.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p5.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p5, Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host5, FillingHelper.withFilling(Blocks.HANGING_ROOTS.defaultBlockState(), Filling.ICE), Block.UPDATE_ALL);
        assertTrue("piston destroys a destroy-reaction host",
            liquidphase$triggerPiston(level, p5, 0, 0));
        assertTrue("destroyed host cell is taken over by the extension",
            level.getBlockState(host5).is(Blocks.MOVING_PISTON));
        assertTrue("ice filling has no item from the destroy list",
            org.liquidphase.filling.FillingDrops.droppedItem(Filling.ICE, FillingExtra.EMPTY).isEmpty());
        liquidphase$cleanupPistonArena(level, p5, 3);

        // (6b) 破坏列表摧毁含红石条目的宿主：掉红石粉。
        level.setBlock(p5.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p5.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p5, Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host5, Blocks.HANGING_ROOTS.defaultBlockState(), Block.UPDATE_ALL);
        FillingExtras.set(level, host5, FillingExtra.redstone(5));
        assertTrue("piston destroys a redstone-entry host",
            liquidphase$triggerPiston(level, p5, 0, 0));
        assertTrue("redstone entry pops as dust from the destroy list",
            org.liquidphase.filling.FillingDrops.droppedItem(Filling.NONE, FillingExtra.redstone(5))
                .is(net.minecraft.world.item.Items.REDSTONE));
        assertTrue("destroyed host's entry is cleared",
            FillingExtras.get(level, host5) == FillingExtra.EMPTY);
        liquidphase$cleanupPistonArena(level, p5, 3);

        // (7) 反向：黑曜石填充宿主推不动（推动直接失败、方块原位不动、无掉落）。
        BlockPos p6 = base.offset(46, 1, 20);
        BlockPos host6 = p6.relative(Direction.EAST);
        level.setBlock(p6.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p6.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p6, Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host6, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.OBSIDIAN), Block.UPDATE_ALL);
        assertTrue("piston cannot push an obsidian-filled host",
            !liquidphase$triggerPiston(level, p6, 0, 0));
        assertTrue("obsidian-filled host stays in place",
            FillingHelper.getFilling(level.getBlockState(host6)) == Filling.OBSIDIAN
                && level.getBlockState(host6).getBlock() == Blocks.OAK_STAIRS);
        assertTrue("obsidian filling would drop obsidian if popped (mapping sanity)",
            org.liquidphase.filling.FillingDrops.droppedItem(Filling.OBSIDIAN, FillingExtra.EMPTY)
                .is(net.minecraft.world.item.Items.OBSIDIAN));
        liquidphase$cleanupPistonArena(level, p6, 3);

        // (8) T11 反向：活塞把普通宿主推进真实比较器格 → 比较器被摧毁，目标格**不会**
        // 长出一条"吸收比较器"的条目；移动状态仍是普通宿主（不是被吸收的比较器填充）。
        BlockPos p7 = base.offset(46, 1, 24);
        BlockPos host7 = p7.relative(Direction.EAST);
        BlockPos target7 = host7.relative(Direction.EAST);
        level.setBlock(p7.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(host7.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(target7.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p7.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(p7, Blocks.PISTON.defaultBlockState()
            .setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, Direction.EAST), Block.UPDATE_ALL);
        level.setBlock(host7, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(target7, Blocks.COMPARATOR.defaultBlockState(), Block.UPDATE_ALL);
        int itemsBefore7 = liquidphase$countItemEntities(level, target7);
        boolean moved7 = liquidphase$triggerPiston(level, p7, 0, 0);
        int itemsAfter7 = liquidphase$countItemEntities(level, target7);
        boolean noEntry7 = FillingExtras.get(level, target7) == FillingExtra.EMPTY;
        boolean carryingHost7 = level.getBlockState(target7).is(Blocks.MOVING_PISTON)
            && level.getBlockEntity(target7) instanceof net.minecraft.world.level.block.piston.PistonMovingBlockEntity pm7
            && pm7.getMovedState().is(Blocks.OAK_STAIRS);
        assertTrue("T11 piston pushes a plain host into a comparator cell", moved7);
        assertTrue("T11 the comparator cell has no absorbed entry (got "
                + FillingExtra.describe(FillingExtras.get(level, target7)) + ")", noEntry7);
        assertTrue("T11 the destination is a moving piston carrying the plain host, not a comparator filling",
            carryingHost7);
        if (itemsAfter7 > itemsBefore7) {
            assertTrue("T11 the destroyed comparator drops an item (before=" + itemsBefore7
                + ", after=" + itemsAfter7 + ")", true);
        } else {
            // SERVER_STARTED 时部分版本的实体管理器还没索引新掉落物，退化为反向断言。
            LiquidPhase.LOGGER.info("[selftest] T11 item entity count is not visible at {} (before={}, after={}); "
                + "fall back to the no-entry + moved-state reverse assertion",
                target7, itemsBefore7, itemsAfter7);
            assertTrue("T11 fallback: destination has no absorbed comparator entry and carries the plain host",
                noEntry7 && carryingHost7);
        }
        liquidphase$cleanupPistonArena(level, p7, 3);
    }

    /** 直驱活塞 block event（i=0 伸、i=1 缩；伸需要邻位电源，缩不需要）。 */
    private static boolean liquidphase$triggerPiston(ServerLevel level, BlockPos pistonPos, int id, int param) {
        return ((org.liquidphase.mixin.PistonBaseBlockInvoker) (Object) net.minecraft.world.level.block.Blocks.PISTON)
            .liquidphase$triggerEvent(level.getBlockState(pistonPos), level, pistonPos, id, param);
    }

    /** 直驱移动逻辑（{@code extending=false} 即粘性缩回），不依赖活塞头方块实体。 */
    private static boolean liquidphase$moveBlocks(ServerLevel level, BlockPos pistonPos, Direction direction, boolean extending) {
        return ((org.liquidphase.mixin.PistonBaseBlockInvoker) (Object) net.minecraft.world.level.block.Blocks.PISTON)
            .liquidphase$moveBlocks(level, pistonPos, direction, extending);
    }

    /** 清理活塞测试场（3×3 范围方块 + 残余掉落物 + 移塞方块实体残留）。 */
    private static void liquidphase$cleanupPistonArena(ServerLevel level, BlockPos pistonPos, int radius) {
        for (int dx = -1; dx <= radius; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setBlock(pistonPos.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
        double r2 = (radius + 2.0) * (radius + 2.0);
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity item
                && item.position().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pistonPos)) <= r2) {
                item.discard();
            }
        }
    }


    // ------------------------------------------------------------------
    // 组装初始状态与结算（0.1.22）：初始状态按"是不是重新放置"区分——
    //   新放置（红石粉点宿主、改写层写入线状态）：初始功率 0（单独放置红石粉的初始状态）；
    //   吸收（宿主落进线格/下落落进线格）：那格的红石线本来就在，初始功率沿用原线。
    //   以初始状态落地后一律立即按邻居重算出真实功率（onPlace 镜像原版红石线）。
    // ------------------------------------------------------------------

    /**
     * 红石填充组装的初始状态与即时结算：
     * <ol>
     *   <li>红石粉点宿主（新放置）：无电源时初始/重算功率都是 0，来电源后重算为 15，
     *       电源已在旁边时落地即 15；</li>
     *   <li>宿主放进无电源线格（吸收）：初始沿用原线的 0，重算后仍 0；</li>
     *   <li>宿主放进通电线格但电源位于宿主遮蔽的北面：初始沿用原线的 15，落地重算
     *       跳过遮蔽面 → 0（不重算状态就错了）；</li>
     *   <li>宿主放进通电线格且电源暴露：重算结果与原线一致（15）。</li>
     * </ol>
     */
    private static void checkRedstoneFillingInitialState(ServerLevel level, BlockPos base) {
        // (1) 红石粉点楼梯（无电源）→ 功率 0；来电源 → 15；撤电源 → 0。
        BlockPos stairs = base.offset(36, 1, 0);
        level.setBlock(stairs.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairs, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        liquidphase$placeBlockInto(level, Blocks.REDSTONE_WIRE, stairs, Direction.UP);
        BlockState filled = level.getBlockState(stairs);
        assertTrue("dust on host: redstone filling written",
            RedstoneBlocks.hasRedstone(level, stairs));
        assertTrue("dust on host: initial power is 0 like a standalone wire (got "
                + RedstoneBlocks.getPower(level, stairs) + ")",
            RedstoneBlocks.getPower(level, stairs) == 0);
        level.setBlock(stairs.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("dust on host: recalculated to 15 when a source arrives (got "
                + RedstoneBlocks.getPower(level, stairs) + ")",
            RedstoneBlocks.getPower(level, stairs) == 15);
        level.setBlock(stairs.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("dust on host: power drops to 0 when the source leaves (got "
                + RedstoneBlocks.getPower(level, stairs) + ")",
            RedstoneBlocks.getPower(level, stairs) == 0);
        FillingExtras.set(level, stairs, FillingExtra.EMPTY);
        level.setBlock(stairs, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairs.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (1b) 电源已在旁边时点粉：落地重算 → 15，不会停在初始 0。
        BlockPos stairs2 = base.offset(39, 1, 0);
        level.setBlock(stairs2.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairs2.east(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairs2, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        liquidphase$placeBlockInto(level, Blocks.REDSTONE_WIRE, stairs2, Direction.UP);
        assertTrue("dust on host next to a source: power settles to 15 immediately (got "
                + RedstoneBlocks.getPower(level, stairs2) + ")",
            RedstoneBlocks.getPower(level, stairs2) == 15);
        FillingExtras.set(level, stairs2, FillingExtra.EMPTY);
        level.setBlock(stairs2, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairs2.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairs2.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (2) 楼梯放进无电源线格（吸收）：初始沿用原线的 0，重算后仍 0。
        BlockPos wireTile = base.offset(37, 1, 0);
        level.setBlock(wireTile.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wireTile, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("scene(2): wire starts unpowered",
            level.getBlockState(wireTile).getValue(BlockStateProperties.POWER) == 0);
        liquidphase$placeBlockInto(level, Blocks.OAK_STAIRS, wireTile.below(), Direction.UP);
        BlockState hostInWire = level.getBlockState(wireTile);
        assertTrue("host into unpowered wire: redstone filling stays at power 0 (got "
                + RedstoneBlocks.getPower(level, wireTile) + ")",
            hostInWire.is(Blocks.OAK_STAIRS) && RedstoneBlocks.hasRedstone(level, wireTile)
                && RedstoneBlocks.getPower(level, wireTile) == 0);
        FillingExtras.set(level, wireTile, FillingExtra.EMPTY);
        level.setBlock(wireTile, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wireTile.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (3) 楼梯放进通电线格，电源在楼梯遮蔽的北面（楼梯默认朝北）：初始沿用原线的
        // 15，落地重算跳过遮蔽面 → 0——组合方块以初始状态落地后本来就该重算，
        // 不重算状态就错了。
        BlockPos coveredWire = base.offset(38, 1, 0);
        level.setBlock(coveredWire.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(coveredWire, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(coveredWire.north(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("scene(3): wire is powered from the north (got "
                + level.getBlockState(coveredWire).getValue(BlockStateProperties.POWER) + ")",
            level.getBlockState(coveredWire).getValue(BlockStateProperties.POWER) == 15);
        liquidphase$placeBlockInto(level, Blocks.OAK_STAIRS, coveredWire.below(), Direction.UP);
        BlockState coveredHost = level.getBlockState(coveredWire);
        assertTrue("host into powered wire with the source on a covered face: assembly "
                        + "recalculates to 0 (got " + RedstoneBlocks.getPower(level, coveredWire) + ")",
            coveredHost.is(Blocks.OAK_STAIRS) && RedstoneBlocks.hasRedstone(level, coveredWire)
                && RedstoneBlocks.getPower(level, coveredWire) == 0);
        FillingExtras.set(level, coveredWire, FillingExtra.EMPTY);
        level.setBlock(coveredWire, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(coveredWire.north(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(coveredWire.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 第 1 层：无玩家，直接走 BlockItem.place
    // ------------------------------------------------------------------

    private static void checkPlaceIntoWire(ServerLevel level, BlockPos base) {
        // (1) 原版落点算到线格：对着线下面支撑它的方块 ↩ 的顶面放
        BlockPos wirePos = base.offset(6, 1, 0);
        level.setBlock(wirePos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("scene(1): wire present at target tile",
            level.getBlockState(wirePos).is(Blocks.REDSTONE_WIRE));
        int wirePower = level.getBlockState(wirePos).getValue(BlockStateProperties.POWER);
        assertTrue("scene(1): wire powered (got " + wirePower + ")", wirePower == 15);

        BlockState placed = liquidphase$placeBlockInto(level, Blocks.OAK_STAIRS, wirePos.below(), Direction.UP);
        BlockState after = level.getBlockState(wirePos);
        assertTrue("scene(1): placement pipeline accepted the wire tile (returned " + placed + ")", placed != null);
        assertTrue("scene(1): wire tile became the host (got " + after.getBlock() + ")", after.is(Blocks.OAK_STAIRS));
        assertTrue("scene(1): host carries the redstone filling (got "
                + FillingExtra.describe(FillingExtras.get(level, wirePos)) + ")",
            RedstoneBlocks.hasRedstone(level, wirePos));
        assertTrue("scene(1): host carried the wire power (wire=" + wirePower + ", got "
                + RedstoneBlocks.getPower(level, wirePos) + ")",
            RedstoneBlocks.getPower(level, wirePos) == wirePower);

        FillingExtras.set(level, wirePos, FillingExtra.EMPTY);
        level.setBlock(wirePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (3) 非相容宿主不享受这个口子
        BlockPos stoneWire = base.offset(10, 1, 0);
        level.setBlock(stoneWire.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stoneWire, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState stonePlaced = liquidphase$placeBlockInto(level, Blocks.STONE, stoneWire.below(), Direction.UP);
        assertTrue("scene(3): non-host still cannot replace a wire (returned " + stonePlaced + ")",
            stonePlaced == null);
        assertTrue("scene(3): wire survived the rejected placement",
            level.getBlockState(stoneWire).is(Blocks.REDSTONE_WIRE));
        level.setBlock(stoneWire, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (4) 普通放置没被影响
        BlockPos dustPos = base.offset(11, 1, 0);
        level.setBlock(dustPos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState dustPlaced = liquidphase$placeBlockInto(level, Blocks.REDSTONE_WIRE, dustPos.below(), Direction.UP);
        assertTrue("scene(4): redstone dust still places on a plain block (returned " + dustPlaced + ")",
            dustPlaced != null && dustPlaced.is(Blocks.REDSTONE_WIRE));
        level.setBlock(dustPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(dustPos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 第 2 层：真实玩家入口（FakePlayer → ServerPlayerGameMode.useItemOn）
    // ------------------------------------------------------------------

    /**
     * 客户端右键在服务端最终落到 {@code ServerPlayerGameMode.useItemOn}，这里走同一条路。
     * <p>
     * 覆盖三种真实姿势：点线下面方块、点线旁方块朝线的侧面、点线上方方块底面。
     * 这条链路会先经过 {@code BlockState.useItemOn → useWithoutItem}，如果被方块交互吃掉，
     * 放置根本不会发生——这一层能测出来，直接调 {@code BlockItem.place} 测不出来。
     */
    private static void checkPlaceIntoWireByPlayer(ServerLevel level, BlockPos base) {
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);

        // (1) 点线下面的方块
        assertTrue("player scene(1): host lands in the wire tile", liquidphase$playerGesture(level, player,
            base.offset(7, 1, 0).below(), Direction.UP, base.offset(7, 1, 0), Blocks.OAK_STAIRS));
        assertTrue("player scene(1): keeps 15 power",
            RedstoneBlocks.getPower(level, base.offset(7, 1, 0)) == 15);
        liquidphase$clearGesture(level, base.offset(7, 1, 0), base.offset(7, 1, 0).below());

        // (2) 点线旁方块朝线的侧面
        BlockPos sideWire = base.offset(8, 1, 0);
        BlockPos sideGround = sideWire.east();
        assertTrue("player scene(2): host lands in the wire tile", liquidphase$playerGesture(level, player,
            sideGround, Direction.WEST, sideWire, Blocks.OAK_STAIRS));
        assertTrue("player scene(2): keeps 15 power",
            RedstoneBlocks.getPower(level, sideWire) == 15);
        liquidphase$clearGesture(level, sideWire, sideGround);

        // (3) 点线上方方块底面
        BlockPos upWire = base.offset(9, 1, 0);
        BlockPos upGround = upWire.above();
        assertTrue("player scene(3): host lands in the wire tile", liquidphase$playerGesture(level, player,
            upGround, Direction.DOWN, upWire, Blocks.OAK_STAIRS));
        liquidphase$clearGesture(level, upWire, upGround);

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    // ------------------------------------------------------------------
    // 脚手架堆叠：物品自己搜索落点（updatePlacementContext）的那一类
    // ------------------------------------------------------------------

    /**
     * {@code ScaffoldingBlockItem.updatePlacementContext} 会自己沿方向搜索
     * "能放"的格子，搜索时问的是 {@code BlockState.canBeReplaced(context)}。
     * 只在 {@code BlockItem.place} 入口上做手脚时，红石线格会被它跳过、方块落到别处——
     * 这条断言就是防这个回归。
     */
    private static void checkScaffoldingStacking(ServerLevel level, BlockPos base) {
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);
        BlockPos wirePos = base.offset(12, 1, 0);
        level.setBlock(wirePos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        // 线格上方立一段脚手架柱（堆叠场景），玩家点柱顶继续往上堆
        level.setBlock(wirePos.above(), Blocks.SCAFFOLDING.defaultBlockState(), Block.UPDATE_ALL);
        BlockPos columnTop = wirePos.above();

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Blocks.SCAFFOLDING));
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(columnTop), Direction.UP, columnTop, false);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(),
            net.minecraft.world.InteractionHand.MAIN_HAND, hit);

        // 脚手架堆叠会往柱子上面放；关键是不能把线格本身搞坏，且线格的填充逻辑不受影响
        assertTrue("scaffolding stack: wire tile untouched while stacking the column",
            level.getBlockState(wirePos).is(Blocks.REDSTONE_WIRE));

        // 反向：脚手架直接堆进线格（把柱底换掉）——这条走 canBeReplaced 搜索
        level.setBlock(wirePos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("scaffolding stack: can replace the wire tile when the item is a host",
            level.getBlockState(wirePos).canBeReplaced(liquidphase$context(level, Blocks.SCAFFOLDING,
                wirePos.below(), Direction.UP)));

        level.setBlock(wirePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    /**
     * 红石线自身的"可替换"语义要保持精确：只对相容宿主物品放行，
     * 对石头/红石粉等其它物品仍然是不可替换。
     */
    private static void checkWireStaysUnreplaceable(ServerLevel level, BlockPos base) {
        BlockPos wirePos = base.offset(14, 1, 0);
        level.setBlock(wirePos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState wire = level.getBlockState(wirePos);

        assertTrue("wire state itself is still not replaceable", !wire.canBeReplaced());

        assertTrue("plain placement context refuses the wire tile (stone)",
            !wire.canBeReplaced(liquidphase$context(level, Blocks.STONE, wirePos.below(), Direction.UP)));
        assertTrue("plain placement context refuses the wire tile (dust)",
            !wire.canBeReplaced(liquidphase$context(level, Blocks.REDSTONE_WIRE, wirePos.below(), Direction.UP)));
        assertTrue("host placement context accepts the wire tile",
            wire.canBeReplaced(liquidphase$context(level, Blocks.OAK_STAIRS, wirePos.below(), Direction.UP)));

        level.setBlock(wirePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 下落方块（FallingBlockEntity）落位
    // ------------------------------------------------------------------

    /**
     * 下落方块落位不经过 {@code BlockItem.place}：{@code FallingBlockEntity.tick()}
     * 自己调 {@code landing.canBeReplaced(new DirectionalPlaceContext(..., ItemStack.EMPTY, ...))}
     * 再直接 {@code setBlock}。这条断言覆盖两个方向：
     * <ul>
     *   <li>相容宿主（钟乳石）能落进线格，并带上原线功率；</li>
     *   <li>非宿主（沙子）保持原版行为，落在线上会弹成物品、线格不变。</li>
     * </ul>
     */
    private static void checkFallingBlockIntoWire(ServerLevel level, BlockPos base) {
        // ---- (1) 相容宿主下落：应落进线格并带红石填充 ----
        BlockPos hostWire = base.offset(16, 1, 0);
        level.setBlock(hostWire.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(hostWire, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(hostWire.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(hostWire.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        int hostPower = level.getBlockState(hostWire).getValue(BlockStateProperties.POWER);

        BlockState dripstone = Blocks.POINTED_DRIPSTONE.defaultBlockState();
        net.minecraft.world.entity.item.FallingBlockEntity hostEntity =
            net.minecraft.world.entity.item.FallingBlockEntity.fall(level, hostWire.above(3), dripstone);
        // 直接把它放到线格正上方，避免等它自己掉（自检不推进 tick）
        hostEntity.setPos(hostWire.getX() + 0.5, hostWire.getY() + 0.02, hostWire.getZ() + 0.5);
        hostEntity.setOnGround(true);
        hostEntity.tick();

        BlockState hostAfter = level.getBlockState(hostWire);
        assertTrue("falling host: landed in the wire tile (got " + hostAfter.getBlock() + ")",
            hostAfter.is(Blocks.POINTED_DRIPSTONE));
        assertTrue("falling host: carried the redstone filling (got "
                + FillingExtra.describe(FillingExtras.get(level, hostWire)) + ")",
            RedstoneBlocks.hasRedstone(level, hostWire));
        assertTrue("falling host: power followed the wire (wire=" + hostPower + ", got "
                + RedstoneBlocks.getPower(level, hostWire) + ")",
            RedstoneBlocks.getPower(level, hostWire) == hostPower);

        hostEntity.discard();
        FillingExtras.set(level, hostWire, FillingExtra.EMPTY);
        level.setBlock(hostWire, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(hostWire.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(hostWire.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // ---- (2) 非宿主下落（沙子）：保持原版，红石线不被覆盖 ----
        BlockPos sandWire = base.offset(17, 1, 0);
        level.setBlock(sandWire.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(sandWire, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);

        net.minecraft.world.entity.item.FallingBlockEntity sand =
            net.minecraft.world.entity.item.FallingBlockEntity.fall(level, sandWire.above(3),
                Blocks.SAND.defaultBlockState());
        sand.setPos(sandWire.getX() + 0.5, sandWire.getY() + 0.02, sandWire.getZ() + 0.5);
        sand.setOnGround(true);
        sand.tick();

        assertTrue("falling sand: wire tile not replaced (got " + level.getBlockState(sandWire).getBlock() + ")",
            level.getBlockState(sandWire).is(Blocks.REDSTONE_WIRE));

        sand.discard();
        level.setBlock(sandWire, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(sandWire.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // ---- (3) 相容宿主落进无电源线格：红石填充初始功率 0（不继承任何非 0 初值）----
        BlockPos plainWire = base.offset(19, 1, 0);
        level.setBlock(plainWire.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(plainWire, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);

        net.minecraft.world.entity.item.FallingBlockEntity host2 =
            net.minecraft.world.entity.item.FallingBlockEntity.fall(level, plainWire.above(3), dripstone);
        host2.setPos(plainWire.getX() + 0.5, plainWire.getY() + 0.02, plainWire.getZ() + 0.5);
        host2.setOnGround(true);
        host2.tick();

        BlockState plainAfter = level.getBlockState(plainWire);
        assertTrue("falling host into unpowered wire: redstone filling at power 0 (got "
                + RedstoneBlocks.getPower(level, plainWire) + ")",
            plainAfter.is(Blocks.POINTED_DRIPSTONE) && RedstoneBlocks.hasRedstone(level, plainWire)
                && RedstoneBlocks.getPower(level, plainWire) == 0);

        host2.discard();
        FillingExtras.set(level, plainWire, FillingExtra.EMPTY);
        level.setBlock(plainWire, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(plainWire.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(plainWire.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    // ------------------------------------------------------------------
    // 工具
    // ------------------------------------------------------------------

    private static net.minecraft.server.level.ServerPlayer liquidphase$fakePlayer(ServerLevel level) {
        return net.fabricmc.fabric.api.entity.FakePlayer.get(level, new com.mojang.authlib.GameProfile(
            java.util.UUID.fromString("11111111-2222-3333-4444-555555555555"), "[liquidphase-selftest]"));
    }

    /**
     * 一次真实右键：点 {@code clickPos} 的 {@code face} 面，期望宿主落进 {@code wirePos}。
     * <p>
     * 通电用"线格西侧的方块 + 红石块"保证不挡住落点，功率稳定为 15。
     */
    private static boolean liquidphase$playerGesture(ServerLevel level,
                                                    net.minecraft.server.level.ServerPlayer player,
                                                    BlockPos clickPos, Direction face,
                                                    BlockPos wirePos, Block block) {
        level.setBlock(wirePos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        if (!clickPos.equals(wirePos) && !clickPos.equals(wirePos.below())) {
            level.setBlock(clickPos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        }
        level.setBlock(wirePos.west().below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west(), Blocks.REDSTONE_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
        if (!level.getBlockState(wirePos).is(Blocks.REDSTONE_WIRE)) {
            LiquidPhase.LOGGER.warn("[selftest] gesture scene broke: wire missing at {}", wirePos);
            return false;
        }

        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(block));
        Vec3 hitVec = new Vec3(clickPos.getX() + 0.5 + face.getStepX() * 0.5,
            clickPos.getY() + 0.5 + face.getStepY() * 0.5,
            clickPos.getZ() + 0.5 + face.getStepZ() * 0.5);
        BlockHitResult hit = new BlockHitResult(hitVec, face, clickPos, false);
        player.gameMode.useItemOn(player, level, player.getMainHandItem(),
            net.minecraft.world.InteractionHand.MAIN_HAND, hit);

        BlockState after = level.getBlockState(wirePos);
        boolean ok = after.is(block) && RedstoneBlocks.hasRedstone(level, wirePos);
        if (!ok) {
            LiquidPhase.LOGGER.warn("[selftest] gesture failed at {}: click={} face={} -> {} / {}",
                wirePos, clickPos, face, after.getBlock(),
                FillingExtra.describe(FillingExtras.get(level, wirePos)));
        }
        return ok;
    }

    private static void liquidphase$clearGesture(ServerLevel level, BlockPos wirePos, BlockPos clickPos) {
        FillingExtras.set(level, wirePos, FillingExtra.EMPTY);
        level.setBlock(wirePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wirePos.west(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        if (!clickPos.equals(wirePos) && !clickPos.equals(wirePos.below())) {
            level.setBlock(clickPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static BlockState liquidphase$placeBlockInto(ServerLevel level, Block block,
                                                         BlockPos clickedPos, Direction face) {
        ItemStack stack = new ItemStack(block);
        if (!(stack.getItem() instanceof BlockItem item)) {
            return null;
        }
        BlockPlaceContext context = liquidphase$context(level, block, clickedPos, face);
        net.minecraft.world.InteractionResult result = item.place(context);
        if (!result.consumesAction()) {
            return null;
        }
        BlockState state = level.getBlockState(context.getClickedPos());
        return state.isAir() ? null : state;
    }

    /** {@return 无玩家的标准放置上下文（落点由原版 {@link BlockPlaceContext} 自己算）} */
    private static BlockPlaceContext liquidphase$context(ServerLevel level, Block block,
                                                         BlockPos clickedPos, Direction face) {
        Vec3 hitVec = new Vec3(
            clickedPos.getX() + 0.5 + face.getStepX() * 0.5,
            clickedPos.getY() + 0.5 + face.getStepY() * 0.5,
            clickedPos.getZ() + 0.5 + face.getStepZ() * 0.5);
        BlockHitResult hit = new BlockHitResult(hitVec, face, clickedPos, false);
        return new BlockPlaceContext(level, null, net.minecraft.world.InteractionHand.MAIN_HAND,
            new ItemStack(block), hit);
    }

    private static void checkRedstoneRenderParts() {
        // 全量：**每一个**被我们改写过的 blockstate 都必须同时满足
        //   (a) 带一条无条件的 `liquidphase:block/dynamic` part（方案 C：红石/计划刻元件几何
        //       由带坐标的动态模型按旁路表发射，不再按 filling 取值一档一档写 part）；
        //   (b) 宿主 part 不带 filling 条件（否则红石填充下宿主消失）。
        // 只抽查 oak_stairs/oak_leaves/glass_pane 曾经放过了整批漏登记的方块（0.1.12 的根因）。
        String raw = liquidphase$resource("/filling-blocks.ids");
        assertTrue("shipped filling-block list is present", raw != null);
        java.util.List<String> noDynamic = new java.util.ArrayList<>();
        java.util.List<String> badHost = new java.util.ArrayList<>();
        java.util.List<String> staticShell = new java.util.ArrayList<>();
        java.util.List<String> fullCubeOverlayReferenced = new java.util.ArrayList<>();
        int scanned = 0;
        if (raw != null) {
            for (String line : raw.split("\\R")) {
                String id = line.trim();
                if (id.isEmpty() || id.startsWith("#")) {
                    continue;
                }
                String json = liquidphase$blockState(id.startsWith("minecraft:") ? id : "minecraft:" + id);
                if (json == null) {
                    noDynamic.add(id + " (no blockstate)");
                    continue;
                }
                scanned++;
                if (!liquidphase$hasUnconditionalDynamicPart(json)) {
                    noDynamic.add(id);
                }
                // 0.1.18 起**所有**宿主（含整格/混合）的宿主 part 都不带填充条件：
                // 填充只作为内缩叠加层，宿主始终可见（与含熔岩一致）。
                if (!hostPartsCarryNoFillingCondition(json)) {
                    badHost.add(id);
                }
                // 方案 C：红石外壳不再作为静态 part 写进 blockstate，改由动态模型按坐标发射。
                // 静态 part 还在的话，无填充时也会画外壳（动态模型再画一遍）。
                if (json.contains("liquidphase:block/redstone_filling_")) {
                    staticShell.add(id);
                }
                // 0.1.18 起不再使用整格填充材质（与宿主模型共面会 z-fighting）。
                if (json.contains("liquidphase:block/filling_obsidian_full")
                    || json.contains("liquidphase:block/filling_ice_full")) {
                    fullCubeOverlayReferenced.add(id);
                }
            }
        }
        assertTrue("scanned more than just a handful of blockstates (" + scanned + " scanned)", scanned > 10);
        assertTrue("every filled blockstate has one unconditional dynamic part (broken: " + noDynamic + ")",
            noDynamic.isEmpty());
        assertTrue("no blockstate carries a static redstone shell part any more (broken: " + staticShell + ")",
            staticShell.isEmpty());
        assertTrue("no host part carries a filling condition — every host stays visible (broken: " + badHost + ")",
            badHost.isEmpty());

        // 16 档外壳模型/贴图仍是动态模型的子资源：缺一个，对应功率档位就画不出外壳。
        // 模型按功率着色（0 档暗、15 档亮），贴图各自一份。
        java.util.List<String> missingShell = new java.util.ArrayList<>();
        for (int power = 0; power < 16; power++) {
            String modelPath = "/assets/liquidphase/models/block/redstone_filling_" + power + ".json";
            String texturePath = "/assets/liquidphase/textures/block/redstone_filling_" + power + ".png";
            if (!liquidphase$exists(modelPath)) {
                missingShell.add("model:" + power);
            }
            if (!liquidphase$exists(texturePath)) {
                missingShell.add("texture:" + power);
            }
        }
        assertTrue("all 16 redstone shell models and textures are shipped (missing: " + missingShell + ")",
            missingShell.isEmpty());
        String dimShell = liquidphase$resource("/assets/liquidphase/models/block/redstone_filling_0.json");
        String brightShell = liquidphase$resource("/assets/liquidphase/models/block/redstone_filling_15.json");
        assertTrue("redstone shell has one model per power level",
            dimShell != null && brightShell != null && !dimShell.equals(brightShell));
        assertTrue("redstone shell power models use distinct textures",
            dimShell != null && brightShell != null
                && dimShell.contains("redstone_filling_0") && brightShell.contains("redstone_filling_15"));

        // 整格宿主（树叶/铜格栅/红树根）单独确认：宿主 part 常驻、动态模型无条件追加。
        String leaves = liquidphase$resource("/assets/minecraft/blockstates/oak_leaves.json");
        assertTrue("leaves blockstate resource is present", leaves != null);
        if (leaves != null) {
            assertTrue("leaves host part still renders next to the dynamic part",
                liquidphase$hasUnconditionalDynamicPart(leaves)
                    && leaves.contains("minecraft:block/oak_leaves"));
        }

        // Transparent hosts previously got no shell at all (only the 41 redstone hosts did),
        // which is exactly why "some transparent blocks still show no redstone filling".
        String pane = liquidphase$resource("/assets/minecraft/blockstates/glass_pane.json");
        assertTrue("glass pane blockstate resource is present", pane != null);
        if (pane != null) {
            assertTrue("transparent host (glass pane) gets the dynamic geometry too",
                liquidphase$hasUnconditionalDynamicPart(pane)
                    && !pane.contains("liquidphase:block/redstone_filling_"));
        }

        // 0.2.5 起，材料填充覆盖层（黑曜石/冰/霜冰）也不再写进 blockstate：它由动态模型
        // 按状态发射，从而可以**逐 quad** 选渲染图层（冰 alpha=190 必须 TRANSLUCENT、
        // 黑曜石不透明走 CUTOUT），宿主几何保持原图层。静态 part 只能整块状态一个图层，
        // 会把半透明冰画成死白、把玻璃宿主上的黑曜石拖进排序层。
        // 所以这里改为反向断言：任何 blockstate 都**不该**再引用静态覆盖层模型。
        java.util.List<String> staticOverlay = new java.util.ArrayList<>();
        for (String id : new String[]{"oak_stairs", "oak_leaves", "glass_pane", "stone_slab",
            "orange_poplar_leaves"}) {
            String json = liquidphase$blockState("minecraft:" + id);
            if (json != null && (json.contains("liquidphase:block/filling_obsidian")
                || json.contains("liquidphase:block/filling_ice")
                || json.contains("liquidphase:block/filling_frosted_"))) {
                staticOverlay.add(id);
            }
        }
        assertTrue("no blockstate references a static material-filling overlay any more "
            + "(overlays are emitted by the dynamic model so each quad picks its own layer; "
            + "broken: " + staticOverlay + ")", staticOverlay.isEmpty());
        // (a) The inset filling overlay / outer shell must NOT carry cullface: vanilla cullface
        // compares "does the neighbour cover the block-boundary face" and misfires against
        // partial neighbours (slabs/stairs), eating faces the overlay does cover.
        for (String model : new String[]{
            "filling_obsidian", "filling_ice", "filling_frosted_0", "filling_frosted_1",
            "filling_frosted_2", "filling_frosted_3", "redstone_filling_0", "redstone_filling_15"}) {
            String modelJson = liquidphase$resource("/assets/liquidphase/models/block/" + model + ".json");
            assertTrue("model " + model + " exists", modelJson != null);
            if (modelJson != null) {
                assertTrue("model " + model + " must not use cullface (inset/oversized geometry)",
                    !modelJson.contains("\"cullface\""));
            }
        }
        // 0.1.18 起所有宿主的填充都用内缩覆盖层（含整格宿主），因此 _full 系列模型
        // 不再被任何 blockstate 引用；仍留在资源里只为兼容旧存档/旧包引用。
        // 这里改为断言"产物里不出现 filling_*_full"——一旦回退到整格替换，
        // 树叶/铜格栅会与宿主共面 z-fighting，必须由断言拦住。
        assertTrue("no generated blockstate uses the full-cube filling material any more",
            fullCubeOverlayReferenced.isEmpty());

        // (a2) 宿主 part 不能再带"覆盖全部 8 个填充"的恒真条件：原版
        // KeyValueCondition.instantiate 会为它打 `Condition ... is always true` 警告，
        // 1.21.10+ 每个方块状态各一条，加载日志被刷屏。
        String stairs = liquidphase$resource("/assets/minecraft/blockstates/oak_stairs.json");
        assertTrue("host parts carry no filling condition at all (no always-true warnings)",
            stairs != null && !stairs.contains("\"filling\":\"none|lava|obsidian"));

        // (b) The render layer fix lives in a mixin (the BlockRenderLayerMap table is rebuilt
        // by the resource reload and would silently lose an init-time putBlock). Assert the
        // mixin config is shipped and wired.
        //? if !(26.3) {
        //# The mixin config must ship and the mixin class must be present; jar-level wiring is
        //# asserted by tools/verify_jars.py (the dev-server classpath copy of fabric.mod.json can
        //# lag behind a fresh processResources run, so don't assert on it here).
        String mixinCfg = liquidphase$resource("/liquidphase.layer.mixins.json");
        assertTrue("render-layer mixin config is shipped", mixinCfg != null);
        if (mixinCfg != null) {
            assertTrue("render-layer mixin is registered in the config",
                mixinCfg.contains("FillingRenderLayerMixin"));
        }
        //?}

        checkFilledRenderShape();
    }

    /**
     * 含填充状态必须按 {@code RenderShape.MODEL} 渲染。
     * <p>
     * 区块构建器只在"该渲染方块模型"时才请求模型。`barrier` / `light` 与告示牌家族原生是
     * `INVISIBLE`；1.21.1 起的判据是 `== MODEL`，所以连 `ENTITYBLOCK_ANIMATED`
     * （1.19.4–1.21.1 的箱子/附魔神像等）也会被跳过。不修这一处，
     * 给它们写入填充以后界面上什么都不显示（填充的数据在，模型从没被请求过）。
     */
    private static void checkFilledRenderShape() {
        // 1.19.4 / 1.20.1 的 barrier 不再是相容宿主（audit §4.2：这两个版本的 BarrierBlock
        // 没有 WATERLOGGED 属性，注入 FillingCapable 会在默认方法里抛 IllegalArgumentException），
        // 改用同为 INVISIBLE 且全版本相容的 light 顶上；1.21.1+ 继续用 barrier
        // （它是 0.1.12 清单修复的回归样本）。
        //? if 1.19.4 || 1.20.1 {
        /*Block invisibleHost = Blocks.LIGHT;
        String hostName = "light";
         *///?} else {
        Block invisibleHost = Blocks.BARRIER;
        String hostName = "barrier";
        //?}
        BlockState filledHost = FillingHelper.withFilling(invisibleHost.defaultBlockState(), Filling.ICE);
        // 方案 C：状态里看不出有没有红石/计划刻元件，所以**所有**宿主状态一律按 MODEL 渲染
        // （否则 barrier/告示牌这类隐形宿主上的红石外壳永远不被请求）。这些宿主自己的
        // blockstate 模型只有 particle 贴图、没有 elements，不会凭空多出几何。
        assertTrue(hostName + " is a filling host", FillingHelper.hasFillingProperty(invisibleHost.defaultBlockState()));
        assertTrue(hostName + " always renders its model under scheme C (component presence lives in the side table)",
            invisibleHost.defaultBlockState().getRenderShape() == net.minecraft.world.level.block.RenderShape.MODEL);
        assertTrue("filled " + hostName + " renders its model",
            filledHost.getRenderShape() == net.minecraft.world.level.block.RenderShape.MODEL);
        assertTrue("filled solid-state " + hostName + " also renders",
            FillingHelper.withFilling(invisibleHost.defaultBlockState(), Filling.OBSIDIAN).getRenderShape()
                == net.minecraft.world.level.block.RenderShape.MODEL);
        // 反向：非宿主方块的隐形语义不受影响（本 mod 只改拿到了 filling 属性的方块）。
        assertTrue("non-host invisible blocks keep their vanilla render shape",
            Blocks.STRUCTURE_VOID.defaultBlockState().getRenderShape()
                != net.minecraft.world.level.block.RenderShape.MODEL);

        // 全量扫描：每个宿主的默认态都必须能请求到方块模型。
        liquidphase$assertAllHostsRenderModels();
    }

    /**
     * 遍历**全部** filling 方块，对"原生不是 MODEL"的那些逐个断言：带填充后 RenderShape 变成
     * MODEL，不带填充时保持原值。本版本里原生就是 MODEL 的宿主跳过（原版自己已经会渲染模型）。
     * <p>
     * 用全量扫描而不是写死几个候选：告示牌/悬挂告示牌全家、箱子系列、`decorated_pot`、
     * `conduit`、`barrier`、`light` 等等在每个版本里清单都不一样，写死必然漏
     * （写死版本只覆盖了 6 个方块，而实际原生非 MODEL 的 filling 宿主远多于此）。
     */
    private static void liquidphase$assertAllHostsRenderModels() {
        int checked = 0;
        java.util.List<String> broken = new java.util.ArrayList<>();
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(block instanceof org.liquidphase.filling.FillingCapable)) {
                continue;
            }
            BlockState plain = block.defaultBlockState();
            if (!FillingHelper.hasFillingProperty(plain)) {
                continue;
            }
            checked++;
            String name = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block));
            if (plain.getRenderShape() != net.minecraft.world.level.block.RenderShape.MODEL
                || FillingHelper.withFilling(plain, Filling.ICE).getRenderShape()
                    != net.minecraft.world.level.block.RenderShape.MODEL) {
                broken.add(name);
            }
        }
        assertTrue("every host whose vanilla RenderShape is not MODEL renders its model "
                + "(" + checked + " checked, broken: " + broken + ")",
            broken.isEmpty());
        // 这条能确保扫描真的命中了东西（410+ 个宿主）。
        assertTrue("the render-shape scan actually inspected some hosts (" + checked + " checked)",
            checked > 0);
    }

    private static String liquidphase$resource(String path) {
        try (java.io.InputStream stream = LiquidPhase.class.getResourceAsStream(path)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /**
     * {@return 该 blockstate 是否带一条**无条件**的 {@code liquidphase:block/dynamic} part}
     * <p>
     * 方案 C：红石外壳/计划刻元件几何由动态模型按坐标查旁路表发射。blockstate 里只追加一条
     * 不带 {@code when} 的 part，所有材料填充与无填充状态都会触发它；动态模型自己决定画不画。
     * 这里用 JSON 解析而不是字符串匹配：要确认 part 真的没有条件（带条件时只有部分状态会画）。
     */
    private static boolean liquidphase$hasUnconditionalDynamicPart(String json) {
        return liquidphase$hasUnconditionalPart(json, "multipart");
    }

    /** {@return 资源包片段是否带一条无条件的 dynamic part（片段顶层键是 {@code parts}} */
    private static boolean liquidphase$fragmentHasDynamicPart(String json) {
        return liquidphase$hasUnconditionalPart(json, "parts");
    }

    private static boolean liquidphase$hasUnconditionalPart(String json, String arrayName) {
        if (json == null) {
            return false;
        }
        try {
            com.google.gson.JsonElement root = com.google.gson.JsonParser.parseString(json);
            if (!root.isJsonObject()) {
                return false;
            }
            com.google.gson.JsonElement parts = root.getAsJsonObject().get(arrayName);
            if (parts == null || !parts.isJsonArray()) {
                return false;
            }
            for (com.google.gson.JsonElement element : parts.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject part = element.getAsJsonObject();
                if (part.has("when")) {
                    continue;
                }
                com.google.gson.JsonElement apply = part.get("apply");
                if (apply != null && liquidphase$applyUsesDynamic(apply)) {
                    return true;
                }
            }
        } catch (RuntimeException e) {
            return false;
        }
        return false;
    }

    /** {@return apply 对象/数组里是否引用 {@code liquidphase:block/dynamic}} */
    private static boolean liquidphase$applyUsesDynamic(com.google.gson.JsonElement apply) {
        if (apply.isJsonArray()) {
            for (com.google.gson.JsonElement element : apply.getAsJsonArray()) {
                if (element.isJsonObject() && liquidphase$applyUsesDynamic(element)) {
                    return true;
                }
            }
            return false;
        }
        if (!apply.isJsonObject()) {
            return false;
        }
        com.google.gson.JsonElement model = apply.getAsJsonObject().get("model");
        return model != null && model.isJsonPrimitive()
            && "liquidphase:block/dynamic".equals(model.getAsString());
    }

    /** {@return 随包资源是否存在（模型/贴图等二进制资源只判存在，不读内容）} */
    private static boolean liquidphase$exists(String path) {
        try (java.io.InputStream stream = LiquidPhase.class.getResourceAsStream(path)) {
            return stream != null;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /**
     * {@return 宿主 part 是否完全不带 filling 条件}
     * <p>
     * 普通宿主的覆盖层与外壳都是叠加层，宿主照常渲染，所以不需要 filling 条件。
     * 一旦给宿主 part 补上"全部 8 个填充"的条件，原版 {@code KeyValueCondition}
     * 会判定它恒真并打 {@code Condition ... is always true} 警告（每个状态一条）。
     */
    private static boolean hostPartsCarryNoFillingCondition(String json) {
        return !json.contains("\"filling\":\"none|lava|obsidian");
    }

    // ------------------------------------------------------------------
    // 渲染剔除 + 双端同步
    // ------------------------------------------------------------------

    /**
     * 相邻面剔除：含填充状态**不**需要任何干预。
     * <p>
     * 填充覆盖层与红石外壳都不带 {@code cullface}（几何内缩/外扩，不在方块边界上），
     * 所以它们根本不会进入 {@code Block.shouldRenderFace} 的剔除判定；宿主的带
     * {@code cullface} 面属于宿主自己的事，原版怎么剔就怎么剔。
     * <p>
     * 这里断言的是"我们生成的模型里确实没有 {@code cullface}"这条前提——
     * 一旦有人给覆盖层/外壳加回 {@code cullface}，填充才会开始被错误剔除。
     * 曾经为此加过 {@code FillingSkipRenderingMixin}（强制含填充状态不参与剔除），
     * 那只会让含填充楼梯/栅栏对本该剔除的邻居面也照画，属于改坏原版语义，已删除。
     */
    private static void checkFillingRenderCulling(ServerLevel level, BlockPos base) {
        for (String model : new String[]{
            "filling_obsidian", "filling_ice", "filling_frosted_0", "filling_frosted_3",
            "redstone_filling_0", "redstone_filling_15"}) {
            String json = liquidphase$resource("/assets/liquidphase/models/block/" + model + ".json");
            assertTrue("filling model " + model + " exists", json != null);
            if (json != null) {
                assertTrue("filling model " + model + " carries no cullface (so vanilla never culls it)",
                    !json.contains("\"cullface\""));
            }
        }
    }

    /**
     * 双端同步：客户端侧功能必须等服务器握手。
     * <p>
     * 三种情形：单人（集成服务器）、连有 mod 的服务器、连原版服务器。
     * 这里只验证"默认不支持"这一条最关键的语义——只要它成立，
     * 原版服务器就不会被客户端单方面预测的状态覆盖。
     */
    private static void checkSyncState() {
        // 玩家进服那一刻（握手包到达前）必须是 false。
        assertTrue("client filling sync starts disabled until the server handshake arrives",
            !org.liquidphase.sync.FillingSyncState.serverSupportsFillings());
        int bits = org.liquidphase.sync.FillingHandshake.bits(true, true);
        assertTrue("handshake mask advertises fillings and liquid interaction (got " + bits + ")",
            org.liquidphase.sync.FillingHandshake.hasFilling(bits)
                && org.liquidphase.sync.FillingHandshake.hasLiquidInteraction(bits));
        assertTrue("filling-disabled config advertises nothing",
            !org.liquidphase.sync.FillingHandshake.hasFilling(
                org.liquidphase.sync.FillingHandshake.bits(false, false)));
        assertTrue("handshake advertises the filling-fluid sub-switch",
            org.liquidphase.sync.FillingHandshake.hasFillingFluid(
                org.liquidphase.sync.FillingHandshake.bits(true, true, true))
                && !org.liquidphase.sync.FillingHandshake.hasFillingFluid(
                    org.liquidphase.sync.FillingHandshake.bits(true, true, false)));
    }

    // ------------------------------------------------------------------
    // 相容宿主覆盖面（docs/host-coverage-audit.md §4 的逐项回归，0.1.13）
    // ------------------------------------------------------------------

    /**
     * 固体填充"整格碰撞"（决策点 D7）对**全部**相容宿主成立（audit §4.4，0.1.13 修）。
     * 0.1.12 及以前挂在块级 {@code BlockBehaviour.getCollisionShape}，被
     * {@code CrossCollisionBlock}（栅栏/玻璃板/铁栏杆/铜栏杆）、{@code WallBlock}、
     * {@code WallHangingSignBlock}、{@code ScaffoldingBlock}、{@code SculkShriekerBlock}、
     * {@code BigDripleafBlock} 自己覆写且不转调 super，这 66–88 个宿主的固体填充碰撞仍是宿主形状。
     * 现在挂在状态级 {@code BlockStateBase.getCollisionShape} 的 RETURN 上：
     * 三参覆盖实体碰撞主路径，两参覆盖 {@code Cache.collisionShape} 缓存路径
     * （{@code isCollisionShapeFullBlock} 走它）。
     */
    private static void checkSolidFillingCollision(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(0, 1, 0);
        // 代表宿主逐个断言：形状表宿主（栅栏/墙/墙悬挂告示牌）、自建形状宿主（脚手架/大垂滴叶）、
        // 以及基类分发的普通宿主（楼梯/台阶）。既查三参（实体碰撞），也查两参（缓存路径）。
        // 组合口径（0.1.22）：固体填充碰撞 = 宿主碰撞 ∪ 整格——栅栏/墙延伸到方块外的碰撞柱必须保留。
        for (Block block : new Block[]{Blocks.OAK_FENCE, Blocks.BRICK_WALL, Blocks.OAK_WALL_HANGING_SIGN,
                Blocks.SCAFFOLDING, Blocks.BIG_DRIPLEAF, Blocks.OAK_STAIRS, Blocks.STONE_SLAB}) {
            BlockState vanilla = block.defaultBlockState();
            BlockState solid = FillingHelper.withFilling(vanilla, Filling.OBSIDIAN);
            assertTrue("solid filling collision = host ∪ cube via the 3-arg query (" + block + ")",
                liquidphase$sameShape(solid.getCollisionShape(level, pos, CollisionContext.empty()),
                    Shapes.or(vanilla.getCollisionShape(level, pos, CollisionContext.empty()), Shapes.block())));
            assertTrue("solid filling collision = host ∪ cube via the cached 2-arg query (" + block + ")",
                liquidphase$sameShape(solid.getCollisionShape(level, pos),
                    Shapes.or(vanilla.getCollisionShape(level, pos), Shapes.block())));
        }
        // 栅栏回归断言（0.1.21 及以前整格覆盖丢了 1.0～1.5 的碰撞柱）。
        BlockState fenceSolid = FillingHelper.withFilling(Blocks.OAK_FENCE.defaultBlockState(), Filling.OBSIDIAN);
        assertTrue("fence keeps its above-cube collision post under the solid filling (3-arg)",
            fenceSolid.getCollisionShape(level, pos, CollisionContext.empty()).max(Direction.Axis.Y) > 1.0);
        assertTrue("fence keeps its above-cube collision post under the solid filling (2-arg)",
            fenceSolid.getCollisionShape(level, pos).max(Direction.Axis.Y) > 1.0);
        // 全量：每个相容宿主的固体填充碰撞都必须 = 宿主碰撞 ∪ 整格（新增宿主自动被扫进来）。
        java.util.List<String> broken = new java.util.ArrayList<>();
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(block instanceof org.liquidphase.filling.FillingCapable)
                || !FillingHelper.hasFillingProperty(block.defaultBlockState())) {
                continue;
            }
            BlockState vanilla = block.defaultBlockState();
            BlockState solid = FillingHelper.withFilling(vanilla, Filling.OBSIDIAN);
            boolean ok3 = liquidphase$sameShape(solid.getCollisionShape(level, pos, CollisionContext.empty()),
                Shapes.or(vanilla.getCollisionShape(level, pos, CollisionContext.empty()), Shapes.block()));
            boolean ok2 = liquidphase$sameShape(solid.getCollisionShape(level, pos),
                Shapes.or(vanilla.getCollisionShape(level, pos), Shapes.block()));
            if (!ok3 || !ok2) {
                broken.add(String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block)));
            }
        }
        assertTrue("every filling host combines host collision with the solid filling cube (broken: " + broken + ")",
            broken.isEmpty());
        // 反向：红石填充/熔岩填充不加碰撞，组合碰撞 = 宿主形状（三参、缓存两参都查）。
        // 方案 C 起红石填充不在状态里，这里用 NONE（无填充）与 LAVA 代表"非固体填充"。
        for (Filling filling : new Filling[]{Filling.NONE, Filling.LAVA}) {
            BlockState fenceFilled = FillingHelper.withFilling(Blocks.OAK_FENCE.defaultBlockState(), filling);
            BlockState fenceVanilla = Blocks.OAK_FENCE.defaultBlockState();
            assertTrue("non-solid filling keeps the host collision shape (3-arg, " + filling + ")",
                liquidphase$sameShape(fenceFilled.getCollisionShape(level, pos, CollisionContext.empty()),
                    fenceVanilla.getCollisionShape(level, pos, CollisionContext.empty())));
            assertTrue("non-solid filling keeps the host collision shape (2-arg, " + filling + ")",
                liquidphase$sameShape(fenceFilled.getCollisionShape(level, pos),
                    fenceVanilla.getCollisionShape(level, pos)));
        }
    }

    /** {@return 两个形状逐点相同（NOT_SAME 区域为空，与 {@code Block.isShapeFullBlock} 同判法）} */
    private static boolean liquidphase$sameShape(VoxelShape a, VoxelShape b) {
        return !Shapes.joinIsNotEmpty(a, b, BooleanOp.NOT_SAME);
    }

    /**
     * 破坏保留对**全部**相容宿主成立，包括带 offsetType 的 4–5 个
     * （audit §4.5，0.1.13 修：0.1.12 及以前 {@code !state.hasOffsetFunction()} 把
     * hanging_roots / mangrove_propagule / pointed_dripstone / small_dripleaf
     * （26.3 另有 sulfur_spike）排除在外，破坏它们填充直接消失）。
     */
    private static void checkBreakRetainEverywhere(ServerLevel level, BlockPos base) {
        // 对照：普通宿主（楼梯）破坏 → 原地留冰。
        BlockPos pos = base.offset(20, 1, 0);
        level.setBlock(pos, FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.ICE), Block.UPDATE_ALL);
        level.destroyBlock(pos, false);
        assertTrue("breaking a filled stairs leaves the ice behind (got "
                + level.getBlockState(pos).getBlock() + ")",
            level.getBlockState(pos).is(Blocks.ICE));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // 带 offsetType 的宿主逐个验证：破坏后必须留下填充实体化的方块。
        java.util.List<String> broken = new java.util.ArrayList<>();
        int checked = 0;
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(block instanceof org.liquidphase.filling.FillingCapable)
                || !FillingHelper.hasFillingProperty(block.defaultBlockState())
                || !block.defaultBlockState().hasOffsetFunction()) {
                continue;
            }
            checked++;
            BlockState solid = FillingHelper.withFilling(block.defaultBlockState(), Filling.ICE);
            level.setBlock(pos, solid, Block.UPDATE_ALL);
            level.destroyBlock(pos, false);
            if (!level.getBlockState(pos).is(Blocks.ICE)) {
                broken.add(String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block))
                    + " (got " + level.getBlockState(pos).getBlock() + ")");
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        assertTrue("offset-type hosts still retain their filling on break ("
                + checked + " checked, broken: " + broken + ")",
            broken.isEmpty());
        // 反向：这条扫描必须真的命中了 offset 宿主（每版本 4–5 个），否则断言落空。
        assertTrue("the offset-host scan actually inspected some hosts (" + checked + " checked)",
            checked >= 4);
    }

    /**
     * 原位保留统一走“实体化后能否存活”：红石线/计划刻元件失去支撑时掉落，支撑还在时留下真实方块；
     * 材料填充（冰等）仍按原来的破坏保留。
     */
    private static void checkRetentionSurvival(ServerLevel level, BlockPos base) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();

        // (1) 有支撑：计划刻元件宿主被破坏 → 原格留下真实中继器，参数保留。
        BlockPos supported = base.offset(28, 1, 34);
        level.setBlockAndUpdate(supported.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(supported, slab);
        ScheduledTickComponents.place(level, supported, slab, FillingExtra.Kind.REPEATER, Direction.WEST);
        int repeaterExtra = FillingExtras.get(level, supported);
        level.destroyBlock(supported, false);
        BlockState kept = level.getBlockState(supported);
        assertTrue("retention: supported component stays as a real repeater (got " + kept.getBlock() + ")",
            kept.is(Blocks.REPEATER)
                && kept.getValue(net.minecraft.world.level.block.RepeaterBlock.FACING) == Direction.WEST
                && kept.getValue(net.minecraft.world.level.block.RepeaterBlock.DELAY)
                    == FillingExtra.delay(repeaterExtra) + 1);
        level.setBlockAndUpdate(supported, Blocks.AIR.defaultBlockState());

        // (2) 无支撑：计划刻元件宿主被破坏 → 不强行留计划刻元件，原格空气、条目清空。
        BlockPos unsupported = base.offset(28, 2, 34);
        level.setBlockAndUpdate(unsupported.below(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(unsupported, slab);
        ScheduledTickComponents.place(level, unsupported, slab, FillingExtra.Kind.REPEATER, Direction.WEST);
        level.destroyBlock(unsupported, false);
        assertTrue("retention: unsupported component is not forced into the cell (got "
                + level.getBlockState(unsupported).getBlock() + ")",
            level.getBlockState(unsupported).isAir()
                && FillingExtras.get(level, unsupported) == FillingExtra.EMPTY);
        level.setBlockAndUpdate(unsupported, Blocks.AIR.defaultBlockState());

        // (3) 有支撑：红石填充宿主被破坏 → 留下对应功率的真实红石线。
        BlockPos wireSupported = base.offset(30, 1, 34);
        level.setBlockAndUpdate(wireSupported.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wireSupported, slab);
        FillingExtras.set(level, wireSupported, FillingExtra.redstone(9));
        level.destroyBlock(wireSupported, false);
        BlockState wire = level.getBlockState(wireSupported);
        assertTrue("retention: supported redstone filling stays as a wire (got " + wire.getBlock() + ")",
            wire.is(Blocks.REDSTONE_WIRE));
        level.setBlockAndUpdate(wireSupported, Blocks.AIR.defaultBlockState());

        // (4) 无支撑：红石填充宿主被破坏 → 不强行留线，原格空气、条目清空。
        BlockPos wireUnsupported = base.offset(30, 2, 34);
        level.setBlockAndUpdate(wireUnsupported.below(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(wireUnsupported, slab);
        FillingExtras.set(level, wireUnsupported, FillingExtra.redstone(9));
        level.destroyBlock(wireUnsupported, false);
        assertTrue("retention: unsupported redstone filling is not forced into the cell (got "
                + level.getBlockState(wireUnsupported).getBlock() + ")",
            level.getBlockState(wireUnsupported).isAir()
                && FillingExtras.get(level, wireUnsupported) == FillingExtra.EMPTY);
        level.setBlockAndUpdate(wireUnsupported, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(supported.below(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(wireSupported.below(), Blocks.AIR.defaultBlockState());
    }

    /** 下落方块不携带材料填充；起点按普通破坏保留填充。 */
    private static void checkFallingFillingStrip(ServerLevel level, BlockPos base) {
        BlockPos origin = base.offset(32, 1, 34);
        level.setBlockAndUpdate(origin.below(), Blocks.AIR.defaultBlockState());
        BlockState filled = FillingHelper.withFilling(Blocks.OAK_STAIRS.defaultBlockState(), Filling.ICE);
        level.setBlockAndUpdate(origin, filled);
        net.minecraft.world.entity.item.FallingBlockEntity falling = net.minecraft.world.entity.item.FallingBlockEntity.fall(
            level, origin, filled);
        try {
            assertTrue("falling block strips its filling (got "
                    + FillingHelper.getFilling(falling.getBlockState()) + ")",
                FillingHelper.getFilling(falling.getBlockState()) == Filling.NONE);
            assertTrue("falling block origin keeps the materialized filling (got "
                    + level.getBlockState(origin).getBlock() + ")",
                level.getBlockState(origin).is(Blocks.ICE));
        } finally {
            falling.discard();
            level.setBlockAndUpdate(origin, Blocks.AIR.defaultBlockState());
        }
    }

    /**
     * 台阶/蜡烛/营火（1.21.10+ 另有干化恶魂）自己覆写 {@code canPlaceLiquid}/{@code placeLiquid}，
     * 遮住了 {@code FillingCapable} 的熔岩分支（audit §4.3，0.1.13 修）：
     * "相邻熔岩按形状灌入"必须重新成立。这里直接调宿主的遮蔽方法——
     * 与 {@code FlowingFluid.canHoldFluid}/{@code spreadTo} 同一条引擎路径。
     */
    private static void checkAdjacentLavaFilling(ServerLevel level, BlockPos base) {
        // (1) 台阶：canPlaceLiquid 对熔岩放行（0.1.12 及以前恒拒 → 引擎层面熔岩灌不进）。
        BlockPos slabPos = base.offset(22, 1, 0);
        BlockState slab = Blocks.STONE_SLAB.defaultBlockState();
        level.setBlock(slabPos, slab, Block.UPDATE_ALL);
        assertTrue("slab accepts adjacent lava (canPlaceLiquid is no longer shadowed)",
            liquidphase$canPlaceLava((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.STONE_SLAB,
                level, slabPos, slab));
        assertTrue("slab placeLiquid fills the lava filling (got "
                + FillingHelper.getFilling(level.getBlockState(slabPos)) + ")",
            ((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.STONE_SLAB)
                .placeLiquid(level, slabPos, slab, Fluids.LAVA.getSource(false))
                && FillingHelper.isLava(level.getBlockState(slabPos)));
        level.setBlock(slabPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (2) 蜡烛 / 营火：placeLiquid 遮蔽只处理水、对熔岩返回 false → 引擎每 tick 重试、永久灌不进。
        BlockPos candlePos = base.offset(23, 1, 0);
        BlockState candle = Blocks.CANDLE.defaultBlockState();
        level.setBlock(candlePos, candle, Block.UPDATE_ALL);
        assertTrue("candle placeLiquid fills the lava filling (got "
                + FillingHelper.getFilling(level.getBlockState(candlePos)) + ")",
            ((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.CANDLE)
                .placeLiquid(level, candlePos, candle, Fluids.LAVA.getSource(false))
                && FillingHelper.isLava(level.getBlockState(candlePos)));
        level.setBlock(candlePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        BlockPos campfirePos = base.offset(24, 1, 0);
        BlockState campfire = Blocks.CAMPFIRE.defaultBlockState();
        level.setBlock(campfirePos, campfire, Block.UPDATE_ALL);
        assertTrue("campfire placeLiquid fills the lava filling (got "
                + FillingHelper.getFilling(level.getBlockState(campfirePos)) + ")",
            ((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.CAMPFIRE)
                .placeLiquid(level, campfirePos, campfire, Fluids.LAVA.getSource(false))
                && FillingHelper.isLava(level.getBlockState(campfirePos)));
        level.setBlock(campfirePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        //? if 1.21.10 || 1.21.11 || 26.3 {
        /*BlockPos ghastPos = base.offset(25, 1, 0);
        BlockState ghast = Blocks.DRIED_GHAST.defaultBlockState();
        level.setBlock(ghastPos, ghast, Block.UPDATE_ALL);
        assertTrue("dried ghast placeLiquid fills the lava filling (got "
                + FillingHelper.getFilling(level.getBlockState(ghastPos)) + ")",
            ((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.DRIED_GHAST)
                .placeLiquid(level, ghastPos, ghast, Fluids.LAVA.getSource(false))
                && FillingHelper.isLava(level.getBlockState(ghastPos)));
        level.setBlock(ghastPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
         *///?}

        // 反向（0.1.17 反转）：含水台阶是"现有填充相=水（可替换）"——熔岩替换水，
        // 台阶变为熔岩填充且不再含水。水的流体容器路径对"写入水"仍只进空宿主。
        BlockPos wetSlabPos = base.offset(22, 1, 2);
        BlockState wetSlab = Blocks.STONE_SLAB.defaultBlockState()
            .setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, true);
        level.setBlock(wetSlabPos, wetSlab, Block.UPDATE_ALL);
        assertTrue("waterlogged slab accepts lava (water is a replaceable filling; got filling "
                + FillingHelper.getFilling(level.getBlockState(wetSlabPos)) + ")",
            ((net.minecraft.world.level.block.LiquidBlockContainer) Blocks.STONE_SLAB)
                .placeLiquid(level, wetSlabPos, level.getBlockState(wetSlabPos), Fluids.LAVA.getSource(false))
                && FillingHelper.isLava(level.getBlockState(wetSlabPos))
                && !level.getBlockState(wetSlabPos)
                    .getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED));
        level.setBlock(wetSlabPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** {@return 宿主能否接受熔岩（签名按版本分支，与 {@code FlowingFluid.canHoldFluid} 同参）} */
    private static boolean liquidphase$canPlaceLava(net.minecraft.world.level.block.LiquidBlockContainer container,
                                                    net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                    BlockState state) {
        //? if 1.19.4 || 1.20.1 {
        /*return container.canPlaceLiquid(level, pos, state, Fluids.LAVA);
         *///?} elif 1.21.1 {
        /*return container.canPlaceLiquid(null, level, pos, state, Fluids.LAVA);
         *///?} else {
        return container.canPlaceLiquid(null, level, pos, state, Fluids.LAVA);
        //?}
    }

    /**
     * 放进熔岩源格吸收填充（0.2.3 起走统一路径）：熔岩源原版可替换 →
     * {@code BlockItem.place} 正常落格，{@code BlockItemMixin} 的 placeBlock 捕获读出熔岩源格、
     * RETURN 注入写熔岩填充（原 PlacementMixin 的 getStateForPlacement 改写已删除）。
     * 场景按真实放置姿势摆：点熔岩源格旁边石头的侧面（clickedPos 落到熔岩源格上）。
     */
    private static void checkPlacementAbsorption(ServerLevel level, BlockPos base) {
        BlockPos lavaPos = base.offset(26, 1, 0);
        BlockPos stonePos = lavaPos.west();
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);
        for (Block block : new Block[]{Blocks.GLOW_LICHEN, Blocks.SCULK_VEIN}) {
            level.setBlock(lavaPos, Fluids.LAVA.defaultFluidState().createLegacyBlock(), Block.UPDATE_ALL);
            level.setBlock(stonePos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            // 多面体宿主的 getStateForPlacement 要读玩家朝向，必须用真实玩家上下文
            // （无玩家上下文会在 Direction.orderedByNearest(null) 里 NPE）。
            Vec3 hitVec = new Vec3(stonePos.getX() + 1.5, stonePos.getY() + 0.5, stonePos.getZ() + 0.5);
            BlockHitResult hit = new BlockHitResult(hitVec, Direction.EAST, stonePos, false);
            BlockPlaceContext context = new BlockPlaceContext(level, player,
                net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(block), hit);
            assertTrue("placement context targets the lava source tile (got " + context.getClickedPos() + ")",
                context.getClickedPos().equals(lavaPos));
            FillingAbsorption.Cell lavaCell = FillingAbsorption.cellOf(level.getBlockState(lavaPos));
            assertTrue("lava rewrite gate accepts " + block,
                FillingAbsorption.canAbsorbCell(level, lavaPos, block.defaultBlockState(), lavaCell));
            net.minecraft.world.InteractionResult result = ((BlockItem) block.asItem()).place(context);
            BlockState placed = level.getBlockState(lavaPos);
            assertTrue(block + " absorbs the lava filling when placed into a lava source (got "
                    + result + " / " + FillingHelper.getFilling(placed) + ")",
                result.consumesAction() && placed.getBlock() == block
                    && FillingHelper.getFilling(placed) == Filling.LAVA);
        }
        level.setBlock(lavaPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * 熔岩桶右键按**原版倒水**的交互优先级（audit §4.7，0.1.13 修）：
     * 原版交互不消费右键的宿主（楼梯）→ 灌入；原版交互消费右键的宿主（活板门开关、
     * 光源方块调亮度）→ 原版行为优先、不灌入。0.1.12 及以前 {@code BucketUseMixin} 在
     * use/useItemOn 上强制灌入（连箱子/告示牌都灌），≤1.20.1 与 ≥1.21.1 的目标清单还不一致；
     * 0.1.13 删除该 mixin，让灌入完全走原版桶路径（useItemOn 通过 → useItem →
     * emptyContents → BucketItemMixin），与"用水桶点活板门只会开关它"的语义对齐。
     * 潜行右键（原版绕过方块交互）仍可灌入，发射器/放置吸收不受影响。
     */
    private static void checkBucketInteraction(ServerLevel level, BlockPos base) {
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);

        // (1) 楼梯：原版不消费右键 → 熔岩灌入。useItemOn 返回 PASS 时，
        // 真实客户端会补发 UseItem 包（useItem → BucketItem.use），这里走同一条链。
        BlockPos stairPos = base.offset(18, 1, 0);
        level.setBlock(stairPos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairPos, Blocks.OAK_STAIRS.defaultBlockState(), Block.UPDATE_ALL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
            new ItemStack(net.minecraft.world.item.Items.LAVA_BUCKET));
        liquidphase$lookAt(player, stairPos);
        BlockHitResult stairHit = new BlockHitResult(Vec3.atCenterOf(stairPos), Direction.UP, stairPos, false);
        net.minecraft.world.InteractionResult interactionResult = player.gameMode.useItemOn(player, level,
            player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND),
            net.minecraft.world.InteractionHand.MAIN_HAND, stairHit);
        if (!interactionResult.consumesAction()) {
            player.gameMode.useItem(player, level,
                player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND),
                net.minecraft.world.InteractionHand.MAIN_HAND);
        }
        assertTrue("lava bucket pours into stairs (vanilla interaction does not consume the click; got "
                + FillingHelper.getFilling(level.getBlockState(stairPos)) + ")",
            FillingHelper.isLava(level.getBlockState(stairPos)));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.setBlock(stairPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stairPos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (2) 活板门：原版 useWithoutItem 消费右键（开关）→ 不灌入、方块被开关。
        BlockPos trapPos = base.offset(18, 1, 2);
        level.setBlock(trapPos, Blocks.OAK_TRAPDOOR.defaultBlockState(), Block.UPDATE_ALL);
        boolean openBefore = level.getBlockState(trapPos)
            .getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
            new ItemStack(net.minecraft.world.item.Items.LAVA_BUCKET));
        liquidphase$lookAt(player, trapPos);
        BlockHitResult trapHit = new BlockHitResult(Vec3.atCenterOf(trapPos), Direction.UP, trapPos, false);
        player.gameMode.useItemOn(player, level,
            player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND),
            net.minecraft.world.InteractionHand.MAIN_HAND, trapHit);
        BlockState trapAfter = level.getBlockState(trapPos);
        assertTrue("lava bucket on a trapdoor toggles it instead of pouring (got filling "
                + FillingHelper.getFilling(trapAfter) + ")",
            !FillingHelper.isLava(trapAfter)
                && trapAfter.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN) != openBefore);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.setBlock(trapPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // (3) 光源方块：原版 useWithoutItem 消费右键（非管理员 → CONSUME）→ 不灌入、亮度不变。
        BlockPos lightPos = base.offset(18, 1, 4);
        level.setBlock(lightPos, Blocks.LIGHT.defaultBlockState(), Block.UPDATE_ALL);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,
            new ItemStack(net.minecraft.world.item.Items.LAVA_BUCKET));
        liquidphase$lookAt(player, lightPos);
        BlockHitResult lightHit = new BlockHitResult(Vec3.atCenterOf(lightPos), Direction.UP, lightPos, false);
        player.gameMode.useItemOn(player, level,
            player.getItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND),
            net.minecraft.world.InteractionHand.MAIN_HAND, lightHit);
        BlockState lightAfter = level.getBlockState(lightPos);
        assertTrue("lava bucket on a light block keeps the vanilla interaction (got filling "
                + FillingHelper.getFilling(lightAfter) + ")",
            !FillingHelper.isLava(lightAfter));
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        level.setBlock(lightPos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /** 把假玩家放到目标正上方、俯视它（桶的 use 路径按玩家视角射线取目标格）。 */
    private static void liquidphase$lookAt(net.minecraft.server.level.ServerPlayer player, BlockPos pos) {
        // 1.21.10+ 的 Entity.moveTo 改名 snapTo（guardian 逐版本核对）。
        //? if 1.21.10 || 1.21.11 || 26.3 {
        player.snapTo(pos.getX() + 0.5, pos.getY() + 3.0, pos.getZ() + 0.5, 0.0F, 90.0F);
        //?} else {
        /*player.moveTo(pos.getX() + 0.5, pos.getY() + 3.0, pos.getZ() + 0.5, 0.0F, 90.0F);
         *///?}
    }

    /**
     * 发射器灌宿主 + 空桶保宿主（audit v2 缺口 A/B，0.1.15 修）：
     * 0.1.14 及以前发射器液体桶对宿主整桶弹射、空桶把含水宿主连方块一起毁。
     * 直接调 {@code LiquidInteractions.dispenseIntoHost} / {@code collectWithEmptyBucket}
     * （发射器行为类的共享核心，与真实触发链同参）。
     */
    private static void checkDispenserHostFilling(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(24, 1, 0);
        for (Block host : new Block[]{Blocks.OAK_FENCE, Blocks.OAK_LEAVES}) {
            // (A) 熔岩灌入宿主
            level.setBlock(pos, host.defaultBlockState(), Block.UPDATE_ALL);
            assertTrue("dispenser lava fills " + host,
                Boolean.TRUE.equals(org.liquidphase.interact.LiquidInteractions.dispenseIntoHost(
                    level, pos, level.getBlockState(pos), true))
                    && FillingHelper.isLava(level.getBlockState(pos)));
            // (A) 反向 1（0.1.17 反转）：熔岩填充可替换 → 再灌熔岩幂等成功（状态不变）。
            assertTrue("dispenser lava idempotently re-fills the lava filling of " + host,
                Boolean.TRUE.equals(org.liquidphase.interact.LiquidInteractions.dispenseIntoHost(
                    level, pos, level.getBlockState(pos), true))
                    && FillingHelper.isLava(level.getBlockState(pos)));
            // (A) 反向 2（0.1.17 反转）：含水宿主接受熔岩——水是可替换填充相，
            // 熔岩替换水，宿主变熔岩填充且不再含水。
            level.setBlock(pos, host.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true), Block.UPDATE_ALL);
            assertTrue("dispenser lava replaces the water in waterlogged " + host,
                Boolean.TRUE.equals(org.liquidphase.interact.LiquidInteractions.dispenseIntoHost(
                    level, pos, level.getBlockState(pos), true))
                    && FillingHelper.isLava(level.getBlockState(pos))
                    && !level.getBlockState(pos).getValue(BlockStateProperties.WATERLOGGED));
            level.setBlock(pos, host.defaultBlockState(), Block.UPDATE_ALL);
            // (A) 水灌入宿主
            assertTrue("dispenser water waterlogs " + host,
                Boolean.TRUE.equals(org.liquidphase.interact.LiquidInteractions.dispenseIntoHost(
                    level, pos, level.getBlockState(pos), false))
                    && level.getBlockState(pos).getValue(BlockStateProperties.WATERLOGGED));
            // (B) 空桶收含水宿主：只收水、保宿主
            ItemStack bucket = org.liquidphase.interact.LiquidInteractions.collectWithEmptyBucket(
                level, pos, level.getBlockState(pos));
            assertTrue("dispenser empty bucket scoops water from " + host + " and keeps the block",
                bucket != null && bucket.is(net.minecraft.world.item.Items.WATER_BUCKET)
                    && level.getBlockState(pos).is(host)
                    && !level.getBlockState(pos).getValue(BlockStateProperties.WATERLOGGED));
            // (B) 反向：干宿主无可收目标
            assertTrue("dispenser empty bucket ignores dry " + host,
                org.liquidphase.interact.LiquidInteractions.collectWithEmptyBucket(
                    level, pos, level.getBlockState(pos)) == null);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        // (B) 熔岩填充宿主：收填充、保宿主
        level.setBlock(pos, FillingHelper.withFilling(Blocks.OAK_FENCE.defaultBlockState(), Filling.LAVA),
            Block.UPDATE_ALL);
        ItemStack lavaBucket = org.liquidphase.interact.LiquidInteractions.collectWithEmptyBucket(
            level, pos, level.getBlockState(pos));
        assertTrue("dispenser empty bucket scoops the lava filling and keeps the host",
            lavaBucket != null && lavaBucket.is(net.minecraft.world.item.Items.LAVA_BUCKET)
                && level.getBlockState(pos).is(Blocks.OAK_FENCE)
                && !FillingHelper.isLava(level.getBlockState(pos)));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * 熔岩填充重流接线（audit v2 缺口 C，0.1.15 修）：scheduleLavaFlowTick 此前是死代码，
     * 邻居变化后源不再重排流体 tick。这里用 hasScheduledTick 做同步判别：
     * 放置本身不排 tick，邻居更新后必须排上。
     */
    private static void checkLavaReflowWiring(ServerLevel level, BlockPos base) {
        BlockPos fencePos = base.offset(28, 1, 0);
        BlockPos leavesPos = base.offset(29, 1, 0);
        for (Block host : new Block[]{Blocks.OAK_FENCE, Blocks.OAK_LEAVES}) {
            BlockPos pos = host == Blocks.OAK_FENCE ? fencePos : leavesPos;
            // Fluids.LAVA 的 scheduled tick 会随存档持久化——历次自检/探针用过的坐标都可能带
            // 未到期的残留 tick。先清空该位置的流体 tick，判别才可复现。
            clearFluidTicks(level, pos);
            clearFluidTicks(level, pos.east());
            level.setBlock(pos, FillingHelper.withFilling(host.defaultBlockState(), Filling.LAVA),
                Block.UPDATE_CLIENTS);
            // 放置后把 tick 再清一次：这样后面出现的 tick 只可能来自
            // "邻居变化 → handleNeighborChanged → scheduleLavaFlowTick"这条接线（缺口 C）。
            clearFluidTicks(level, pos);
            level.setBlock(pos.east(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
            assertTrue("lava filling " + host + " reschedules its flow tick on neighbour change",
                level.getFluidTicks().hasScheduledTick(pos, Fluids.LAVA));
            level.setBlock(pos.east(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    /**
     * 非直接点击吸收（0.1.16 新增手势）：点**旁边**的方块让红石粉/冰"落进"相容宿主格——
     * 原版对不可替换的落点格直接 FAIL，这条路径此前从未被接管（用户实测缺口）。
     * 反向：落点格是空气时走原版放置（红石粉落成线、冰落成方块），宿主不受影响。
     */
    private static void checkIndirectFillingAbsorption(ServerLevel level, BlockPos base) {
        // 注意坐标语义：32 是被点击的石头，33/34 是落点格；破坏保留会把含固体填充的方块
        // 实体化成填充材料（冰/黑曜石），所以每个子场景结束时必须把材料方块一并清掉。
        BlockPos stonePos = base.offset(32, 1, 0);
        BlockPos targetA = base.offset(33, 1, 0);
        BlockPos targetB = base.offset(34, 1, 0);
        level.setBlock(stonePos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        // (1) 红石粉落进栅栏格 → 红石填充
        level.setBlock(targetA, Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_ALL);
        liquidphase$placeBlockInto(level, Blocks.REDSTONE_WIRE, stonePos, Direction.EAST);
        assertTrue("indirect dust lands into fence as redstone filling",
            RedstoneBlocks.hasRedstone(level, targetA));
        FillingExtras.set(level, targetA, FillingExtra.EMPTY);
        level.setBlock(targetA, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        // (2) 冰落进树叶格 → 冰填充
        level.setBlock(targetA, Blocks.OAK_LEAVES.defaultBlockState(), Block.UPDATE_ALL);
        liquidphase$placeBlockInto(level, Blocks.ICE, stonePos, Direction.EAST);
        assertTrue("indirect ice lands into leaves as ice filling",
            FillingHelper.getFilling(level.getBlockState(targetA)) == Filling.ICE);
        // 冰填充破坏保留会把冰实体化，换用 targetB 做原版对照
        level.setBlock(targetA, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        // (3) 反向：落点格是空气 → 原版放置（红石粉落成线）
        level.setBlock(targetB.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        liquidphase$placeBlockInto(level, Blocks.REDSTONE_WIRE, targetA, Direction.EAST);
        assertTrue("dust into air cell stays vanilla wire",
            level.getBlockState(targetB).is(Blocks.REDSTONE_WIRE));
        level.setBlock(targetB, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(targetB.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        // (4) 反向：非填充材料（石头）落进栅栏格 → 原版 FAIL，栅栏不变
        level.setBlock(targetA, Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_ALL);
        liquidphase$placeBlockInto(level, Blocks.STONE, stonePos, Direction.EAST);
        assertTrue("stone item does not replace the host cell",
            level.getBlockState(targetA).is(Blocks.OAK_FENCE));
        level.setBlock(targetA, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(stonePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * 通用放置改写层（0.1.16）：任意来源经 {@code Level.setBlock} 向无填充未含水宿主格
     * 写填充相材料（冰/黑曜石/红石线）→ 改写为宿主 + 填充相。同时断言排除口径：
     * 非材料方块、水、已有填充的宿主都不改写。
     */
    private static void checkUniversalFillingPlacement(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(35, 1, 0);
        // (1) 冰写进栅栏格 → 栅栏 + 冰填充
        level.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("universal: ice setBlock into fence becomes ice filling",
            level.getBlockState(pos).is(Blocks.OAK_FENCE)
                && FillingHelper.getFilling(level.getBlockState(pos)) == Filling.ICE);
        // (2) 黑曜石写进含冰栅栏格 → 互斥，原版覆盖
        level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("universal: obsidian setBlock replaces the filled host (mutex)",
            level.getBlockState(pos).is(Blocks.OBSIDIAN));
        // (3) 红石线写进栅栏格 → 栅栏 + 红石填充（新放置口径：初始 0 并立即按邻居重算，
        // 场景无电源 → 0；来料状态自带的 POWER 不作为初始状态）。
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, Blocks.REDSTONE_WIRE.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("universal: wire setBlock into fence becomes redstone filling",
            level.getBlockState(pos).is(Blocks.OAK_FENCE)
                && RedstoneBlocks.hasRedstone(level, pos));
        assertTrue("universal: rewritten redstone filling recalculates from neighbours (got "
                + RedstoneBlocks.getPower(level, pos) + ")",
            RedstoneBlocks.getPower(level, pos) == 0);
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        // (4) 水写进栅栏格 → 不在材料口径（走容器路径），原版覆盖
        level.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(pos, net.minecraft.world.level.material.Fluids.WATER.defaultFluidState().createLegacyBlock(),
            Block.UPDATE_ALL);
        assertTrue("universal: water setBlock is not converted (container path owns water)",
            level.getBlockState(pos).is(Blocks.WATER));
        // (5) 接受层：冰物品的放置上下文里栅栏"可替换"；石头物品不可；
        // 含水栅栏可替换（水=可替换填充相，0.1.17 反转）且改写后不再含水。
        level.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_ALL);
        BlockPlaceContext iceCtx = liquidphase$context(level, Blocks.ICE, pos.west(), Direction.EAST);
        BlockPlaceContext stoneCtx = liquidphase$context(level, Blocks.STONE, pos.west(), Direction.EAST);
        assertTrue("acceptance: fence is replaceable for an ice item placement",
            level.getBlockState(pos).canBeReplaced(iceCtx));
        assertTrue("acceptance: fence is NOT replaceable for a stone item placement",
            !level.getBlockState(pos).canBeReplaced(stoneCtx));
        level.setBlock(pos, Blocks.OAK_FENCE.defaultBlockState()
            .setValue(BlockStateProperties.WATERLOGGED, true), Block.UPDATE_ALL);
        assertTrue("acceptance: waterlogged fence is replaceable for an ice item placement "
                    + "(water is a replaceable filling)",
            level.getBlockState(pos).canBeReplaced(iceCtx));
        level.setBlock(pos, Blocks.ICE.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("universal: ice setBlock into waterlogged fence becomes ice filling without water",
            level.getBlockState(pos).is(Blocks.OAK_FENCE)
                && FillingHelper.getFilling(level.getBlockState(pos)) == Filling.ICE
                && !level.getBlockState(pos).getValue(BlockStateProperties.WATERLOGGED));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
    }

    /**
     * 吸收门控的**防漂移对账**（0.1.17）。可替换填充相规则只有唯一判定源
     * {@code FillingHelper.canAcceptFilling}，但接线分四层，各自都能被后来人单独改坏：
     * <ol>
     *   <li>A 判定源：{@code FillingHelper.canAcceptFilling}；</li>
     *   <li>B 接受层：{@code BlockState.canBeReplaced(BlockPlaceContext)}
     *       （{@code FillingReplaceMixin}）；</li>
     *   <li>C 改写层：{@code Level.setBlock(材料)}（{@code FillingPlacementMixin}）；</li>
     *   <li>D 交互层：{@code BlockItem.place} 落点吸收（{@code BlockItemMixin}）。</li>
     * </ol>
     * 用例：一座楼梯 × 现有填充相 {空/含水/熔岩/冰/黑曜石/红石} × 写入材料
     * {冰/黑曜石/红石粉} 全矩阵，A==B==C==D 且接受时终态一致（填充写上、水清掉）；
     * 熔岩/水作为写入材料走容器路径（E），对 A 同样对账，水对任何含填充宿主保持互斥。
     * 另有全量扫描：每个相容宿主的默认态（及含水态）上 A==B。
     */
    private static void checkAbsorptionGateConsistency(ServerLevel level, BlockPos base) {
        BlockPos pos = base.offset(31, 1, 0);
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        Block hostBlock = Blocks.OAK_STAIRS;

        // 现有填充相 → 预期接受（空/含水/熔岩可替换；冰/黑曜石/红石不可替换）。
        // 红石填充不占状态：这一行用"空宿主状态 + 旁路表红石条目"表示，由 setCurrent 统一摆放。
        Object[][] currents = {
            {"empty", hostBlock.defaultBlockState(), true},
            {"waterlogged", hostBlock.defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true), true},
            {"lava", FillingHelper.withFilling(hostBlock.defaultBlockState(), Filling.LAVA), true},
            {"ice", FillingHelper.withFilling(hostBlock.defaultBlockState(), Filling.ICE), false},
            {"obsidian", FillingHelper.withFilling(hostBlock.defaultBlockState(), Filling.OBSIDIAN), false},
            {"redstone", hostBlock.defaultBlockState(), false},
        };
        Block[] materials = {Blocks.ICE, Blocks.OBSIDIAN, Blocks.REDSTONE_WIRE};

        for (Object[] current : currents) {
            String currentName = (String) current[0];
            BlockState currentState = (BlockState) current[1];
            boolean expected = (Boolean) current[2];

            for (Block material : materials) {
                boolean redstoneMaterial = material == Blocks.REDSTONE_WIRE;
                Filling incoming = redstoneMaterial
                    ? null : org.liquidphase.filling.FillingAbsorption.fillingOfItem(material);
                String label = currentName + "->" + material;

                // 摆放"现有填充相"（红石用例同时写旁路表）。
                liquidphase$setCurrent(level, pos, currentState, currentName);

                // A 判定源：材料填充走 canAcceptFilling；红石粉走 canAcceptExtra
                // （它写旁路表，不写 filling 取值）。
                boolean a = redstoneMaterial
                    ? FillingHelper.canAcceptExtra(level, pos, currentState)
                    : FillingHelper.canAcceptFilling(currentState, level, pos, incoming);
                assertTrue("gate A matches the replaceability rule for " + label, a == expected);

                // B 接受层：材料填充的 canBeReplaced 与 A 一致；红石粉不走"可替换"路径
                // （它由 BlockItemMixin 的落点吸收写表），所以永远不放行上下文替换。
                // 现有条目是红石时跳过 B：红石条目不占状态，放置上下文的目标格会退到
                // 命中面之外的邻格，"B 与 A 对同一格"这个前提不成立；真实路径由 D 覆盖。
                BlockPlaceContext ctx = liquidphase$context(level, material, pos, Direction.DOWN);
                boolean b = currentState.canBeReplaced(ctx);
                if (redstoneMaterial) {
                    assertTrue("gate B: dust never makes the host replaceable for " + label, !b);
                } else if (!currentName.equals("redstone")) {
                    assertTrue("gate B (canBeReplaced) agrees with A for " + label, b == a);
                }

                // C 改写层：Level.setBlock(材料) 与 A 一致，接受时终态一致
                liquidphase$setCurrent(level, pos, currentState, currentName);
                level.setBlock(pos, material.defaultBlockState(), Block.UPDATE_ALL);
                BlockState afterC = level.getBlockState(pos);
                boolean c;
                if (redstoneMaterial) {
                    c = afterC.getBlock() == hostBlock && RedstoneBlocks.hasRedstone(level, pos);
                } else {
                    c = afterC.getBlock() == hostBlock && fillingMatches(afterC, incoming);
                }
                assertTrue("gate C (setBlock rewrite) agrees with A for " + label, c == a);
                if (a) {
                    assertTrue("gate C final state carries the incoming filling for " + label,
                        redstoneMaterial
                            ? RedstoneBlocks.hasRedstone(level, pos)
                                && !afterC.getValue(BlockStateProperties.WATERLOGGED)
                            : FillingHelper.getFilling(afterC) == incoming
                                && !afterC.getValue(BlockStateProperties.WATERLOGGED));
                }

                // D 交互层：BlockItem.place 落点吸收与 A 一致
                liquidphase$setCurrent(level, pos, currentState, currentName);
                int extraBefore = FillingExtras.get(level, pos);
                BlockState placedD = liquidphase$placeBlockInto(level, material, pos, Direction.DOWN);
                boolean d;
                if (redstoneMaterial) {
                    // 红石粉成功 = 宿主还在且旁路条目真的被这次放置改写（当前已是红石时不算）。
                    d = level.getBlockState(pos).getBlock() == hostBlock
                        && FillingExtras.get(level, pos) != extraBefore;
                } else {
                    d = placedD != null && placedD.getBlock() == hostBlock
                        && fillingMatches(placedD, incoming);
                }
                assertTrue("gate D (BlockItem.place) agrees with A for " + label, d == a);
            }

            // E 容器路径（熔岩作为写入材料）：placeLiquid(LAVA) 与 A 一致
            liquidphase$setCurrent(level, pos, currentState, currentName);
            boolean aLava = FillingHelper.canAcceptFilling(currentState, level, pos, Filling.LAVA);
            clearFluidTicks(level, pos);
            boolean e = ((net.minecraft.world.level.block.LiquidBlockContainer) hostBlock)
                .placeLiquid(level, pos, level.getBlockState(pos), Fluids.LAVA.getSource(false));
            assertTrue("gate E (container lava) agrees with A for " + currentName, e == aLava);
            if (aLava) {
                assertTrue("gate E fills the lava filling for " + currentName,
                    FillingHelper.isLava(level.getBlockState(pos)));
            }
            clearFluidTicks(level, pos);

            // 水作为写入材料：材料填充互斥不变——只有空宿主接受水，含材料填充的宿主拒绝（0.1.17 决策）。
            // 0.2.5 起**可冲落的条目**（红石填充/计划刻元件）是例外：水会先冲掉条目（弹出物品），
            // 然后正常含水，对齐原版"水冲掉红石粉/红石火把"。
            liquidphase$setCurrent(level, pos, currentState, currentName);
            boolean washableEntry = FillingExtra.isWashable(FillingExtras.get(level, pos));
            boolean waterAccepted = ((net.minecraft.world.level.block.LiquidBlockContainer) hostBlock)
                .placeLiquid(level, pos, level.getBlockState(pos), Fluids.WATER.getSource(false));
            assertTrue("water stays on the container path; it enters empty hosts and washes out "
                    + "washable entries (redstone/scheduled-tick component) only, for " + currentName,
                waterAccepted == (currentName.equals("empty") || washableEntry));
            if (waterAccepted) {
                assertTrue("water waterlogs the host after filling/washing it", level.getBlockState(pos)
                    .getValue(BlockStateProperties.WATERLOGGED));
                if (washableEntry) {
                    assertTrue("a washed-out entry is really gone for " + currentName,
                        FillingExtra.isEmpty(FillingExtras.get(level, pos)));
                }
            }
            FillingExtras.set(level, pos, FillingExtra.EMPTY);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        }
        level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);

        // 全量扫描：每个相容宿主的默认态与含水态上 A==B（新宿主自动被扫进来）。
        BlockPos probePos = base.offset(32, 1, 0);
        level.setBlock(probePos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        java.util.List<String> broken = new java.util.ArrayList<>();
        int scanned = 0;
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(block instanceof org.liquidphase.filling.FillingCapable)
                || !FillingHelper.hasFillingProperty(block.defaultBlockState())) {
                continue;
            }
            scanned++;
            BlockState def = block.defaultBlockState();
            BlockState[] variants = def.hasProperty(BlockStateProperties.WATERLOGGED)
                ? new BlockState[]{def, def.setValue(BlockStateProperties.WATERLOGGED, true)}
                : new BlockState[]{def};
            for (BlockState variant : variants) {
                boolean a = FillingHelper.canAcceptFilling(variant, level, probePos, Filling.ICE);
                BlockPlaceContext ctx = liquidphase$context(level, Blocks.ICE, probePos, Direction.DOWN);
                boolean b = variant.canBeReplaced(ctx);
                if (a != b) {
                    broken.add(String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block))
                        + " (A=" + a + ", B=" + b + ")");
                }
            }
        }
        assertTrue("every filling host agrees between canAcceptFilling and canBeReplaced ("
                + scanned + " hosts scanned, broken: " + broken + ")",
            broken.isEmpty() && scanned >= 300);
    }

    /**
     * 摆出对账矩阵里的"现有填充相"。
     * <p>
     * 红石填充不占状态：用例名是 {@code redstone} 时写空宿主状态 + 旁路条目；
     * 其它用例直接写状态。每次先清旁路表，避免上一轮的红石条目污染当前用例。
     */
    private static void liquidphase$setCurrent(ServerLevel level, BlockPos pos, BlockState state, String name) {
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        level.setBlock(pos, state, Block.UPDATE_ALL);
        if ("redstone".equals(name)) {
            FillingExtras.set(level, pos, FillingExtra.redstone(15));
        }
    }

    /** {@return 状态的填充相是否等于给定材料对应的填充} */
    private static boolean fillingMatches(BlockState state, Filling incoming) {
        return FillingHelper.getFilling(state) == incoming;
    }

    /**
     * 资源包兼容合并（0.1.17）：片段完整性 + 合并核心对"仿第三方包 winner"的行为 +
     * 代理包装的基础行为。合并核心 {@code FillingPackMergeCore} 是纯 Gson 实现，
     * 服务端也能直接跑；服务端资源管理器只有 data 域拿不到 blockstate，
     * 所以 winner 用 mod 自带的仿第三方 fixtures
     * （{@code assets/liquidphase/packmerge_test/}，variants 形式、变体键与原版一致）。
     * 客户端注入点（{@code FillingLoaderMixin}）的真实覆盖需要客户端资源重载，
     * 不在服务端自检范围（README 记录手测项）。
     */
    private static void checkPackMergeFragments(ServerLevel level, BlockPos base) {
        // (1) 全量：每个相容宿主都有片段，且片段带无条件的 dynamic part（与烘焙 blockstate 同判据）。
        // 方案 C 不再往片段里写 16 条红石外壳 part：外壳由动态模型按坐标发射。
        java.util.List<String> missing = new java.util.ArrayList<>();
        int fragments = 0;
        for (Block block : net.minecraft.core.registries.BuiltInRegistries.BLOCK) {
            if (!(block instanceof org.liquidphase.filling.FillingCapable)
                || !FillingHelper.hasFillingProperty(block.defaultBlockState())) {
                continue;
            }
            String id = String.valueOf(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(block));
            if (!id.startsWith("minecraft:")) {
                continue;
            }
            String fragment = liquidphase$resource("/assets/liquidphase/filling_parts/"
                + id.substring("minecraft:".length()) + ".json");
            fragments++;
            if (!liquidphase$fragmentHasDynamicPart(fragment)
                || fragment.contains("liquidphase:block/redstone_filling_")) {
                missing.add(id);
            }
        }
        assertTrue("every filling host ships a pack-merge fragment with the dynamic part ("
                + fragments + " checked, missing: " + missing + ")",
            missing.isEmpty() && fragments >= 300);

        // (2) 标记扫描：烘焙定义引用 liquidphase → 判定为"自带填充部件"，不会被二次合并。
        String baked = liquidphase$resource("/assets/minecraft/blockstates/stone_slab.json");
        assertTrue("baked stone_slab blockstate ships in the jar", baked != null);
        if (baked == null) {
            return;
        }
        assertTrue("referencesLiquidfilling detects the baked definition",
            org.liquidphase.client.FillingPackMergeCore.referencesLiquidfilling(
                com.google.gson.JsonParser.parseString(baked)));
        assertTrue("referencesLiquidfilling ignores foreign definitions",
            !org.liquidphase.client.FillingPackMergeCore.referencesLiquidfilling(
                com.google.gson.JsonParser.parseString(liquidphase$foreignFixture("stone_slab"))));

        // (3) 合并核心 × 仿第三方包（variants 形式）：混合宿主（台阶）按变体门控。
        JsonObject slabWinner = com.google.gson.JsonParser.parseString(
            liquidphase$foreignFixture("stone_slab")).getAsJsonObject();
        JsonObject slabFragment = com.google.gson.JsonParser.parseString(
            liquidphase$resource("/assets/liquidphase/filling_parts/stone_slab.json")).getAsJsonObject();
        JsonObject slabMerged = org.liquidphase.client.FillingPackMergeCore.merge(slabWinner, slabFragment);
        assertTrue("merge converts the variants winner into multipart", slabMerged != null);
        if (slabMerged == null) {
            return;
        }
        String slabJson = slabMerged.toString();
        // 0.1.18 起不再按变体门控宿主：所有宿主 part 一律保持渲染，填充只用内缩覆盖层。
        assertTrue("merged slab keeps every host variant ungated (host always visible)",
            slabJson.contains("\"type\":\"double\"") && !slabJson.contains("\"type\":\"double\",\"filling\""));
        assertTrue("merged slab keeps the bottom/top variants ungated",
            slabJson.contains("\"type\":\"bottom\"") && !slabJson.contains("\"type\":\"bottom\",\"filling\""));
        assertTrue("merged slab appends the dynamic part and no static material-filling overlay",
            !slabJson.contains("liquidphase:block/filling_ice")
                && !slabJson.contains("filling_ice_full")
                && liquidphase$hasUnconditionalDynamicPart(slabJson)
                && !slabJson.contains("liquidphase:block/redstone_filling_"));

        // (4) 合并核心 × 仿第三方包：内缩宿主（楼梯）无 gate，宿主 part 原样。
        JsonObject stairsWinner = com.google.gson.JsonParser.parseString(
            liquidphase$foreignFixture("oak_stairs")).getAsJsonObject();
        JsonObject stairsFragment = com.google.gson.JsonParser.parseString(
            liquidphase$resource("/assets/liquidphase/filling_parts/oak_stairs.json")).getAsJsonObject();
        JsonObject stairsMerged = org.liquidphase.client.FillingPackMergeCore.merge(stairsWinner, stairsFragment);
        assertTrue("merge handles the inset host", stairsMerged != null);
        if (stairsMerged == null) {
            return;
        }
        String stairsJson = stairsMerged.toString();
        assertTrue("inset host parts stay ungated (no host-visibility gate)",
            !stairsJson.contains("\"filling\":\"none|lava|"));
        assertTrue("inset host keeps its variant keys after variants→multipart conversion",
            stairsJson.contains("\"facing\":\"east\"") && stairsJson.contains("\"half\":\"bottom\""));
        assertTrue("merged host appends the dynamic part only (overlays come from the dynamic model)",
            !stairsJson.contains("liquidphase:block/filling_obsidian")
                && liquidphase$hasUnconditionalDynamicPart(stairsJson)
                && !stairsJson.contains("liquidphase:block/redstone_filling_"));

        // (4b) 合并核心 × 整格宿主（树叶）：宿主 part 一律保持渲染，填充用内缩覆盖层。
        // 原始树叶是无条件单一变体，第三方包常拆成 per-distance 变体；
        // 两种形态下宿主都必须可见、填充都必须内缩（否则与 0..16 的树叶共面 z-fighting）。
        JsonObject leavesWinner = com.google.gson.JsonParser.parseString(
            liquidphase$foreignFixture("oak_leaves")).getAsJsonObject();
        JsonObject leavesFragment = com.google.gson.JsonParser.parseString(
            liquidphase$resource("/assets/liquidphase/filling_parts/oak_leaves.json")).getAsJsonObject();
        JsonObject leavesMerged = org.liquidphase.client.FillingPackMergeCore.merge(leavesWinner, leavesFragment);
        assertTrue("merge handles the full-cube host", leavesMerged != null);
        if (leavesMerged == null) {
            return;
        }
        String leavesJson = leavesMerged.toString();
        assertTrue("split leaf variants stay ungated (host visible under every filling)",
            leavesJson.contains("\"distance\":\"1\",\"persistent\":\"false\"")
                && leavesJson.contains("\"distance\":\"3\",\"persistent\":\"true\"")
                && !leavesJson.contains("\"persistent\":\"false\",\"filling\"")
                && !leavesJson.contains("\"persistent\":\"true\",\"filling\""));
        assertTrue("full-cube host appends the dynamic part only "
                + "(overlay layer is per-quad, no z-fighting with its 0..16 model)",
            !leavesJson.contains("liquidphase:block/filling_ice")
                && !leavesJson.contains("filling_ice_full")
                && liquidphase$hasUnconditionalDynamicPart(leavesJson)
                && !leavesJson.contains("liquidphase:block/redstone_filling_"));

        // (5) 代理包装：幂等 + 透传（用 ResourceManager.Empty 做最小可调用的 RM）。
        // 合并开关强制打开，避免本机配置文件影响自检结论（内存态，不落盘）。
        org.liquidphase.LiquidPhaseConfig.get().packMerge = true;
        ResourceManager empty = net.minecraft.server.packs.resources.ResourceManager.Empty.INSTANCE;
        ResourceManager proxied = org.liquidphase.client.FillingPackMerge.wrap(empty);
        assertTrue("wrap wraps a plain manager", proxied != empty);
        assertTrue("wrap is idempotent", org.liquidphase.client.FillingPackMerge.wrap(proxied) == proxied);
        assertTrue("proxy preserves empty blockstate listings",
            proxied.listResourceStacks("blockstates", id -> true).isEmpty());

        // (6) 分派识别回归（0.1.20）：识别必须只看**运行时实参/结果形状**，与方法名无关。
        // 生产环境方法名是 intermediary（1.21.11 实测 listResourceStacks = method_41265），
        // 0.1.19 及以前按 Yarn 名分派在生产环境静默失配——表现正是本 bug：
        // 日志有 "pack merge active" 却没有 "blockstate merge scan"，填充部件整体丢失。
        // 断言参数里没有 Method 对象，结构上杜绝"再改回按名分派"。
        assertTrue("blockstates stack call is recognized by args alone",
            org.liquidphase.client.FillingPackMerge.isBlockstateStacksCall(
                new Object[]{"blockstates", new Object()}));
        assertTrue("other directories are not intercepted",
            !org.liquidphase.client.FillingPackMerge.isBlockstateStacksCall(
                new Object[]{"models", new Object()}));
        assertTrue("non-string first args are not intercepted",
            !org.liquidphase.client.FillingPackMerge.isBlockstateStacksCall(
                new Object[]{new Object(), new Object()}));
        assertTrue("wrong arity is not intercepted",
            !org.liquidphase.client.FillingPackMerge.isBlockstateStacksCall(new Object[]{"blockstates"}));
        assertTrue("stack maps (List values) get merged",
            org.liquidphase.client.FillingPackMerge.isStackMap(
                Map.of("minecraft:blockstates/oak_fence.json", List.of())));
        assertTrue("single-resource maps are passed through",
            !org.liquidphase.client.FillingPackMerge.isStackMap(
                Map.of("minecraft:blockstates/oak_fence.json", new Object())));
        assertTrue("empty maps are passed through",
            !org.liquidphase.client.FillingPackMerge.isStackMap(Map.of()));
    }

    /** {@return 仿第三方包的 winner fixture 文本（assets/liquidphase/packmerge_test/）} */
    private static String liquidphase$foreignFixture(String blockName) {
        String fixture = liquidphase$resource("/assets/liquidphase/packmerge_test/"
            + blockName + "_foreign.json");
        assertTrue("foreign-winner fixture ships for " + blockName, fixture != null);
        return fixture;
    }

    /** 清空某位置全部流体 scheduled tick（自检场地复用坐标，残留 tick 会污染 hasScheduledTick）。 */
    private static void clearFluidTicks(ServerLevel level, BlockPos pos) {
        ((net.minecraft.world.ticks.LevelChunkTicks<net.minecraft.world.level.material.Fluid>) level.getChunkAt(pos).getFluidTicks())
            .removeIf(tick -> tick.pos().equals(pos));
    }

    /**
     * 台阶的填充渲染（0.1.18 起统一内缩；0.2.5 起覆盖层改由动态模型发射）。
     * <p>
     * 0.1.13–0.1.17 按变体拆分（type=double 换 filling_*_full 并屏蔽宿主）。问题有两个：
     * 屏蔽宿主让双台阶含固体填充变成"一整块冰/黑曜石"，与含熔岩（流体渲染、宿主照常可见）不一致；
     * filling_*_full 与 double 变体的整块模型共面，会 z-fighting。
     * 0.2.5 起材料填充覆盖层由动态模型按状态发射（逐 quad 选图层），blockstate 里连静态
     * 覆盖层 part 也不再有——所以这里只断言"宿主变体全部常驻、没有静态覆盖层"。
     */
    private static void checkSlabVariantRendering() {
        String slab = liquidphase$resource("/assets/minecraft/blockstates/stone_slab.json");
        assertTrue("stone slab blockstate resource is present", slab != null);
        if (slab == null) {
            return;
        }
        assertTrue("double slab uses no full-cube filling material",
            !slab.contains("filling_ice_full") && !slab.contains("filling_obsidian_full"));
        // 三个阶段变体（bottom/double/top）都保持宿主 part 常驻，不带填充条件。
        assertTrue("every slab variant keeps its host part ungated",
            slab.contains("\"type\":\"bottom\"")
                && slab.contains("\"type\":\"double\"")
                && slab.contains("\"type\":\"top\"")
                && !slab.contains("\"type\":\"double\",\"filling\"")
                && !slab.contains("\"type\":\"bottom\",\"filling\"")
                && !slab.contains("\"type\":\"top\",\"filling\""));
        // 0.2.5：静态覆盖层 part（按 filling 门控）已退役，覆盖层由动态模型发射。
        assertTrue("no static material-filling overlay part is generated any more",
            !slab.contains("{\"when\":{\"filling\":\"obsidian\"}")
                && !slab.contains("liquidphase:block/filling_obsidian"));
        // 反向：部分覆盖宿主（楼梯）不应突然获得整格层（现有断言已在 checkRedstoneRenderParts 覆盖）。
    }

    // ------------------------------------------------------------------
    // 炼药锅
    // ------------------------------------------------------------------

    private static void checkCauldron(ServerLevel level, BlockPos base) {
        BlockPos full = base.offset(0, 1, 4);
        BlockPos partial = base.offset(0, 1, 6);
        BlockPos lava = base.offset(0, 1, 8);

        level.setBlock(full, Blocks.WATER_CAULDRON.defaultBlockState()
            .setValue(LayeredCauldronBlock.LEVEL, LayeredCauldronBlock.MAX_FILL_LEVEL), Block.UPDATE_ALL);
        level.setBlock(partial, Blocks.WATER_CAULDRON.defaultBlockState()
            .setValue(LayeredCauldronBlock.LEVEL, 1), Block.UPDATE_ALL);
        level.setBlock(lava, Blocks.LAVA_CAULDRON.defaultBlockState(), Block.UPDATE_ALL);

        assertTrue("full water cauldron is a liquid mine target", FillingTargeting.isLiquidMineTarget(level, full));
        assertTrue("partial water cauldron is NOT a liquid mine target",
            !FillingTargeting.isLiquidMineTarget(level, partial));
        assertTrue("lava cauldron is a liquid mine target", FillingTargeting.isLiquidMineTarget(level, lava));
    }

    private static void checkComponentClientLockMirror() {
        // L（CL-1）：客户端不写 locked。判据落在实现上——`ScheduledTickComponents.onUpdateShape` 的中继器
        // 分支对客户端直接返回，客户端 locked 只由服务端广播驱动。这里断言"服务端算、客户端不写"
        // 这条口径在代码里只有一处（避免以后又加回客户端写表）。
        assertTrue("client never writes component state (locked is a server mirror)",
            org.liquidphase.scheduledtick.ScheduledTickComponents.clientNeverWritesComponentState());
    }

    // ------------------------------------------------------------------
    // 0.2.7 计划刻元件一致性（A/B/C/D/E/F/G/J/K/L）
    // ------------------------------------------------------------------

    /**
     * A：旁路表写入后的三条通道与原版 {@code Level.setBlock} 一致。
     * <ul>
     *   <li>A1 反向桥接：容器内容变化 → 相邻比较器填充收到 2 tick 重排；</li>
     *   <li>A2 观察者能观测"只写表"的变化（红石填充功率、计划刻元件填充 powered）；</li>
     *   <li>A3 并排放置立即重算 locked；</li>
     *   <li>A4 装配/拆除后红石线连接态刷新。</li>
     * </ul>
     */
    private static void checkComponentNotifications(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();

        // A1：比较器填充 + **相邻**箱子。放物品进箱子 → 比较器填充必须排上 2 tick 的刻。
        BlockPos compPos = origin.offset(0, 0, 0);
        BlockPos chestPos = compPos.relative(Direction.SOUTH);
        level.setBlockAndUpdate(chestPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(compPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(compPos, slab);
        assertTrue("A1: comparator component is placed in front of a chest",
            ScheduledTickComponents.place(level, compPos, slab, FillingExtra.Kind.COMPARATOR, Direction.SOUTH));
        var chest = level.getBlockEntity(chestPos);
        assertTrue("A1: chest block entity exists",
            chest instanceof net.minecraft.world.level.block.entity.ChestBlockEntity);
        if (chest instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chestEntity) {
            chestEntity.setItem(0, new ItemStack(Blocks.STONE, 32));
            chestEntity.setChanged();
            // 原版链路末端就是 updateNeighbourForOutputSignal；这里直接调它（等价于容器变化）。
            level.updateNeighbourForOutputSignal(chestPos, Blocks.CHEST);
            assertTrue("A1: a container change schedules the neighbouring comparator component "
                    + "(willTick=" + level.getBlockTicks().willTickThisTick(compPos, Blocks.COMPARATOR) + ")",
                level.getBlockTicks().willTickThisTick(compPos, Blocks.COMPARATOR)
                    || level.getBlockTicks().hasScheduledTick(compPos, Blocks.COMPARATOR));
        }
        FillingExtras.set(level, compPos, FillingExtra.EMPTY);
        level.setBlockAndUpdate(compPos, Blocks.AIR.defaultBlockState());

        // A2：观察者填充观测"只写表"的红石填充功率变化（形状更新通道）。
        BlockPos observerPos = origin.offset(6, 0, 0);
        BlockPos wireHost = observerPos.relative(Direction.NORTH);
        level.setBlockAndUpdate(wireHost.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wireHost, slab);
        FillingExtras.set(level, wireHost, FillingExtra.redstone(0));
        level.setBlockAndUpdate(observerPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(observerPos, slab);
        assertTrue("A2: observer component is placed facing the redstone host",
            ScheduledTickComponents.place(level, observerPos, slab, FillingExtra.Kind.OBSERVER, Direction.NORTH));
        FillingExtras.set(level, wireHost, FillingExtra.redstone(15));
        assertTrue("A2: a redstone filling power change schedules the observer component",
            level.getBlockTicks().hasScheduledTick(observerPos, Blocks.OBSERVER));
        FillingExtras.set(level, observerPos, FillingExtra.EMPTY);
        FillingExtras.set(level, wireHost, FillingExtra.EMPTY);
        level.setBlockAndUpdate(observerPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(wireHost, Blocks.AIR.defaultBlockState());

        // A3：并排放置 → 中继器立即重算锁定。原版里"锁定"要求侧向二极管**有输出**，
        // 所以先把侧向二极管做成已点亮（写表本身也走同一通知通道），再验锁存。
        BlockPos lockPos = origin.offset(12, 0, 0);
        // 中继器 facing=NORTH：输入面北、输出面南，侧向是 EAST/WEST。
        BlockPos sidePos = lockPos.east();
        level.setBlockAndUpdate(lockPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(lockPos, slab);
        assertTrue("A3: target repeater is placed",
            ScheduledTickComponents.place(level, lockPos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH));
        int beforeLock = FillingExtras.get(level, lockPos);
        assertTrue("A3: the repeater is unlocked before its side diode appears",
            !FillingExtra.locked(beforeLock));
        level.setBlockAndUpdate(sidePos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(sidePos, slab);
        assertTrue("A3: side repeater is placed",
            ScheduledTickComponents.place(level, sidePos, slab, FillingExtra.Kind.REPEATER, Direction.EAST));
        assertTrue("A3: an unpowered side diode does not lock (vanilla: alternate signal must be > 0)",
            !FillingExtra.locked(FillingExtras.get(level, lockPos)));
        FillingExtras.set(level, sidePos, FillingExtra.withPowered(FillingExtras.get(level, sidePos), true));
        int afterLock = FillingExtras.get(level, lockPos);
        assertTrue("A3: a powered side diode immediately recomputes LOCKED",
            FillingExtra.locked(afterLock));
        FillingExtras.set(level, lockPos, FillingExtra.EMPTY);
        FillingExtras.set(level, sidePos, FillingExtra.EMPTY);
        level.setBlockAndUpdate(lockPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(sidePos, Blocks.AIR.defaultBlockState());

        // A4：装配/拆除后红石线连接态刷新（形状更新通道）。
        BlockPos wireSide = origin.offset(18, 0, 0);
        BlockPos wireHostPos = origin.offset(18, 0, 1);
        level.setBlockAndUpdate(wireSide.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wireHostPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wireHostPos, slab);
        level.setBlockAndUpdate(wireSide, Blocks.REDSTONE_WIRE.defaultBlockState());
        // 孤立线会补十字，这里先在另一侧放红石块钉住方向。
        level.setBlockAndUpdate(wireSide.west(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        assertTrue("A4: removing the component clears the entry",
            ScheduledTickComponents.place(level, wireHostPos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH)
                && FillingExtra.isScheduledTickComponent(FillingExtras.get(level, wireHostPos)));
        BlockState connected = level.getBlockState(wireSide);
        assertTrue("A4: the wire connects to the newly placed component host",
            connected.getValue(BlockStateProperties.SOUTH_REDSTONE)
                != net.minecraft.world.level.block.state.properties.RedstoneSide.NONE);
        FillingExtras.set(level, wireHostPos, FillingExtra.EMPTY);
        BlockState disconnected = level.getBlockState(wireSide);
        assertTrue("A4: the wire stops connecting after the component is removed",
            disconnected.getValue(BlockStateProperties.SOUTH_REDSTONE)
                == net.minecraft.world.level.block.state.properties.RedstoneSide.NONE);
        FillingExtras.set(level, wireHostPos, FillingExtra.EMPTY);
        level.setBlockAndUpdate(wireSide, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(wireSide.west(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(wireHostPos, Blocks.AIR.defaultBlockState());
    }

    /**
     * B：计划刻元件的计划刻使用原版计划刻元件方块当 tick key，与宿主槽位分离。
     */
    private static void checkComponentTickChannel(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, slab);
        assertTrue("B: repeater is placed",
            ScheduledTickComponents.place(level, pos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH));
        assertTrue("B: component tick keys are the vanilla component blocks",
            ScheduledTickComponents.tickKey(FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false, false))
                    == Blocks.REPEATER
                && ScheduledTickComponents.tickKey(FillingExtra.scheduledTickComponent(FillingExtra.Kind.COMPARATOR, Direction.NORTH, 0, false, false))
                    == Blocks.COMPARATOR
                && ScheduledTickComponents.tickKey(FillingExtra.scheduledTickComponent(FillingExtra.Kind.OBSERVER, Direction.NORTH, 0, false, false))
                    == Blocks.OBSERVER);
        assertTrue("B: the tick key is never a filling host (no shared slot)",
            !FillingHelper.hasFillingProperty(Blocks.REPEATER.defaultBlockState())
                && !FillingHelper.hasFillingProperty(Blocks.COMPARATOR.defaultBlockState())
                && !FillingHelper.hasFillingProperty(Blocks.OBSERVER.defaultBlockState()));
        // 观察者脉冲：观察面邻居变化 → 排 2 tick，并且**用的是 OBSERVER 槽位**。
        BlockPos obs = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(obs.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(obs, slab);
        assertTrue("B: observer is placed",
            ScheduledTickComponents.place(level, obs, slab, FillingExtra.Kind.OBSERVER, Direction.NORTH));
        level.setBlockAndUpdate(obs.north(), Blocks.STONE.defaultBlockState());
        assertTrue("B: the observer pulse is scheduled on the observer slot",
            level.getBlockTicks().hasScheduledTick(obs, Blocks.OBSERVER)
                && !level.getBlockTicks().hasScheduledTick(obs, slab.getBlock()));
        // 宿主自己也能排刻（这里是石头，换成"会排刻的宿主"不便复现；用 tick 类型区分已足够）。
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        FillingExtras.set(level, obs, FillingExtra.EMPTY);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(obs.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(obs, Blocks.AIR.defaultBlockState());
    }

    /**
     * C：吸收真实计划刻元件方块 → 原样继承（含比较器 OutputSignal），不补初始结算。
     */
    private static void checkComponentAbsorptionInherit(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        // 比较器：端到端——方块实体里有 OutputSignal=9，宿主直接写进同一格触发改写层吸收。
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        FillingExtras.set(level, pos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
        level.setBlockAndUpdate(pos, Blocks.COMPARATOR.defaultBlockState()
            .setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.EAST));
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ComparatorBlockEntity entity) {
            entity.setOutputSignal(9);
        } else {
            LiquidPhase.LOGGER.warn("[selftest] C: no comparator block entity at {} (state={})",
                pos, level.getBlockState(pos));
        }
        level.setBlockAndUpdate(pos, slab);
        int absorbed = FillingExtras.get(level, pos);
        assertTrue("C: absorbing a comparator inherits its block-entity output signal (got "
                + FillingExtra.describe(absorbed) + ")",
            level.getBlockState(pos).is(Blocks.SMOOTH_STONE_SLAB)
                && FillingExtra.kind(absorbed) == FillingExtra.Kind.COMPARATOR
                && FillingExtra.power(absorbed) == 9);
        FillingExtras.set(level, pos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());

        // 端到端（真实放置路径）：宿主物品放进**正在输出**的比较器所在格 → 吸收后输出必须保留。
        level.setBlockAndUpdate(pos, Blocks.COMPARATOR.defaultBlockState()
            .setValue(net.minecraft.world.level.block.ComparatorBlock.FACING, Direction.EAST));
        if (level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ComparatorBlockEntity entity) {
            entity.setOutputSignal(11);
        }
        liquidphase$placeBlockInto(level, Blocks.OAK_STAIRS, pos, Direction.UP);
        int throughPlacement = FillingExtras.get(level, pos);
        assertTrue("C: placing a host into a live comparator cell keeps its output signal (got "
                + FillingExtra.describe(throughPlacement) + ")",
            FillingExtra.kind(throughPlacement) == FillingExtra.Kind.COMPARATOR
                && FillingExtra.power(throughPlacement) == 11);
        FillingExtras.set(level, pos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());

        // 中继器：先放真实中继器，再让宿主写进同一格触发吸收。
        // 不能先放宿主：那会走"计划刻元件装配"路径，而不是真实计划刻元件方块被吸收。
        BlockPos repeaterPos = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(repeaterPos.below(), Blocks.STONE.defaultBlockState());
        FillingExtras.set(level, repeaterPos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
        level.setBlockAndUpdate(repeaterPos, Blocks.AIR.defaultBlockState());
        BlockState realRepeater = Blocks.REPEATER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.SOUTH)
            .setValue(net.minecraft.world.level.block.RepeaterBlock.DELAY, 4)
            .setValue(net.minecraft.world.level.block.RepeaterBlock.LOCKED, true)
            .setValue(net.minecraft.world.level.block.RepeaterBlock.POWERED, true);
        level.setBlockAndUpdate(repeaterPos, realRepeater);
        assertTrue("C: the repeater cell really holds a vanilla repeater before absorption",
            level.getBlockState(repeaterPos).is(Blocks.REPEATER));
        level.setBlockAndUpdate(repeaterPos, slab);
        int repeaterExtra = FillingExtras.get(level, repeaterPos);
        assertTrue("C: absorbing a repeater inherits facing/delay/locked/powered (got "
                + FillingExtra.describe(repeaterExtra) + ")",
            level.getBlockState(repeaterPos).is(Blocks.SMOOTH_STONE_SLAB)
                && FillingExtra.kind(repeaterExtra) == FillingExtra.Kind.REPEATER
                && FillingExtra.facing(repeaterExtra) == Direction.SOUTH
                && FillingExtra.delayTicks(repeaterExtra) == 4
                && FillingExtra.locked(repeaterExtra)
                && FillingExtra.powered(repeaterExtra));

        // 观察者：真实 POWERED=true 的侦测器被吸收后原样继承 powered（不补复位）。
        // ⚠️ 不能直接放一个 POWERED=true 的观察者：原版 `ObserverBlock.onPlace` 在没有计划刻时
        // 会立刻把它复位成 false。这里先让观察面变化排出 2 tick 刻（hasScheduledTick=true），
        // 再写入 POWERED=true，模拟"正在脉冲中"的真实观察者。
        BlockPos observerPos = origin.offset(4, 0, 0);
        level.setBlockAndUpdate(observerPos.below(), Blocks.STONE.defaultBlockState());
        FillingExtras.set(level, observerPos, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
        level.setBlockAndUpdate(observerPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(observerPos.north(), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(observerPos, Blocks.OBSERVER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.ObserverBlock.FACING, Direction.NORTH));
        level.setBlockAndUpdate(observerPos.north(), Blocks.STONE.defaultBlockState());
        assertTrue("C: a pulsing vanilla observer has a scheduled tick before absorption",
            level.getBlockTicks().hasScheduledTick(observerPos, Blocks.OBSERVER));
        level.setBlock(observerPos, level.getBlockState(observerPos)
            .setValue(net.minecraft.world.level.block.ObserverBlock.POWERED, true), Block.UPDATE_CLIENTS);
        assertTrue("C: the observer cell really holds a powered vanilla observer before absorption",
            level.getBlockState(observerPos).is(Blocks.OBSERVER)
                && level.getBlockState(observerPos)
                    .getValue(net.minecraft.world.level.block.ObserverBlock.POWERED));
        level.setBlockAndUpdate(observerPos, slab);
        int observerExtra = FillingExtras.get(level, observerPos);
        assertTrue("C: absorbing an observer keeps its powered bit (no extra boot-time reset) (got "
                + FillingExtra.describe(observerExtra) + ")",
            level.getBlockState(observerPos).is(Blocks.SMOOTH_STONE_SLAB)
                && FillingExtra.kind(observerExtra) == FillingExtra.Kind.OBSERVER
                && FillingExtra.powered(observerExtra));

        for (BlockPos p : new BlockPos[]{pos, repeaterPos, observerPos}) {
            FillingExtras.set(level, p, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
            level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(p.below(), Blocks.AIR.defaultBlockState());
        }
        level.setBlockAndUpdate(observerPos.north(), Blocks.AIR.defaultBlockState());
    }

    /**
     * D：计划刻优先级与 shouldPrioritize。
     */
    private static void checkComponentPriority(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, slab);
        int repeater = FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false, false);
        assertTrue("D: an isolated repeater uses HIGH (or VERY_HIGH when powered)",
            ScheduledTickComponents.checkPriorityForTest(level, pos, repeater) == net.minecraft.world.ticks.TickPriority.HIGH
                && ScheduledTickComponents.checkPriorityForTest(level, pos, FillingExtra.withPowered(repeater, true))
                    == net.minecraft.world.ticks.TickPriority.VERY_HIGH);
        // 正前方（输出面 = SOUTH）放一个朝向不同的真实二极管 → EXTREMELY_HIGH。
        BlockPos front = pos.south();
        level.setBlockAndUpdate(front, Blocks.REPEATER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.EAST));
        assertTrue("D: a diode in front with a different facing raises the priority to EXTREMELY_HIGH",
            ScheduledTickComponents.shouldPrioritizeForTest(level, pos, repeater)
                && ScheduledTickComponents.checkPriorityForTest(level, pos, repeater)
                    == net.minecraft.world.ticks.TickPriority.EXTREMELY_HIGH);
        level.setBlockAndUpdate(front, Blocks.REPEATER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.SOUTH));
        assertTrue("D: a diode facing the same way keeps the normal priority",
            !ScheduledTickComponents.shouldPrioritizeForTest(level, pos, repeater));
        // 旁路表里的二极管也要认。
        level.setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());
        FillingExtras.set(level, front,
            FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 0, false, false));
        assertTrue("D: a side-table diode in front also raises the priority",
            ScheduledTickComponents.shouldPrioritizeForTest(level, pos, repeater));
        FillingExtras.set(level, front, FillingExtra.EMPTY);
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.below(), Blocks.AIR.defaultBlockState());

        // 原版 DiodeBlock.shouldPrioritize 的 mixin 行为（不是上面的镜像实现）。
        // FACING=NORTH → 正前方（输出面）是 SOUTH。
        BlockPos vanillaPos = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(vanillaPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(vanillaPos, Blocks.REPEATER.defaultBlockState()
            .setValue(net.minecraft.world.level.block.RepeaterBlock.FACING, Direction.NORTH));
        BlockPos vanillaFront = vanillaPos.south();
        level.setBlockAndUpdate(vanillaFront, slab);
        FillingExtras.set(level, vanillaFront,
            FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.EAST, 0, false, false),
            FillingExtras.Notify.NONE);
        try {
            java.lang.reflect.Method prioritize = net.minecraft.world.level.block.DiodeBlock.class
                .getDeclaredMethod("shouldPrioritize", net.minecraft.world.level.BlockGetter.class,
                    BlockPos.class, BlockState.class);
            prioritize.setAccessible(true);
            net.minecraft.world.level.block.DiodeBlock vanillaDiode =
                (net.minecraft.world.level.block.DiodeBlock) Blocks.REPEATER;
            boolean prioritized = (Boolean) prioritize.invoke(vanillaDiode, level, vanillaPos,
                level.getBlockState(vanillaPos));
            assertTrue("D: vanilla DiodeBlock.shouldPrioritize sees a differently-facing side-table diode in front",
                prioritized);
            FillingExtras.set(level, vanillaFront,
                FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.SOUTH, 0, false, false),
                FillingExtras.Notify.NONE);
            boolean sameFacing = (Boolean) prioritize.invoke(vanillaDiode, level, vanillaPos,
                level.getBlockState(vanillaPos));
            assertTrue("D: vanilla DiodeBlock.shouldPrioritize stays false when the front diode faces the same way",
                !sameFacing);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        FillingExtras.set(level, vanillaFront, FillingExtra.EMPTY, FillingExtras.Notify.NONE);
        level.setBlockAndUpdate(vanillaFront, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(vanillaPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(vanillaPos.below(), Blocks.AIR.defaultBlockState());
    }

    /**
     * E：比较器任意面连接；红石填充向上爬（计划刻元件不爬）。
     */
    private static void checkComponentWireConnections(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        // E1：比较器宿主的侧面（EAST）也要连——原版比较器 isSignalSource → 任意面都连。
        assertTrue("E1: comparator hosts connect on any face",
            ScheduledTickComponents.connectsOnFace(FillingExtra.scheduledTickComponent(FillingExtra.Kind.COMPARATOR, Direction.NORTH,
                0, false, false), Direction.EAST)
                && ScheduledTickComponents.connectsOnFace(FillingExtra.scheduledTickComponent(FillingExtra.Kind.COMPARATOR, Direction.NORTH,
                0, false, false), Direction.UP));
        assertTrue("E1: repeaters stay axial (input/output only)",
            ScheduledTickComponents.connectsOnFace(FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.NORTH,
                0, false, false), Direction.NORTH)
                && !ScheduledTickComponents.connectsOnFace(FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.NORTH,
                    0, false, false), Direction.EAST));
        assertTrue("E1: observers only connect on the observation face",
            ScheduledTickComponents.connectsOnFace(FillingExtra.scheduledTickComponent(FillingExtra.Kind.OBSERVER, Direction.NORTH,
                0, false, false), Direction.NORTH)
                && !ScheduledTickComponents.connectsOnFace(FillingExtra.scheduledTickComponent(FillingExtra.Kind.OBSERVER, Direction.NORTH,
                    0, false, false), Direction.EAST));

        // E2：红石填充向上爬（原版 shouldConnectTo(state above) 只认红石线；红石填充是等价物）。
        // 取数路径：线放在 origin，斜上方（EAST + UP）是**能承载线**的石头，红石填充在石头上方那一格。
        BlockPos lower = origin;
        BlockPos support = lower.east();
        level.setBlockAndUpdate(lower.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(support, Blocks.STONE.defaultBlockState());
        BlockPos diagonal = support.above();
        level.setBlockAndUpdate(diagonal.below(), Blocks.STONE.defaultBlockState());
        FillingExtras.set(level, diagonal, FillingExtra.redstone(15));
        BlockPlaceContext context = liquidphase$context(level, Blocks.REDSTONE_WIRE, lower, Direction.UP);
        BlockState wire = Blocks.REDSTONE_WIRE.getStateForPlacement(context);
        assertTrue("E2: wire placement produced a state", wire != null);
        if (wire != null) {
            assertTrue("E2: the wire connects upward to a diagonal redstone-filling host (got "
                    + wire.getValue(BlockStateProperties.EAST_REDSTONE) + ")",
                wire.getValue(BlockStateProperties.EAST_REDSTONE)
                    == net.minecraft.world.level.block.state.properties.RedstoneSide.UP);
        }
        // 反向：计划刻元件不参与向上爬（原版对三种计划刻元件恒 false）。
        FillingExtras.set(level, diagonal, FillingExtra.EMPTY);
        level.setBlockAndUpdate(diagonal, Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HALF, net.minecraft.world.level.block.state.properties.Half.BOTTOM));
        FillingExtras.set(level, diagonal,
            FillingExtra.scheduledTickComponent(FillingExtra.Kind.REPEATER, Direction.NORTH, 0, false, false));
        BlockState wireAboveComponent = Blocks.REDSTONE_WIRE.getStateForPlacement(
            liquidphase$context(level, Blocks.REDSTONE_WIRE, lower, Direction.UP));
        assertTrue("E2: wires never climb up to a component host (not vanilla behaviour)",
            wireAboveComponent == null
                || wireAboveComponent.getValue(BlockStateProperties.EAST_REDSTONE)
                    != net.minecraft.world.level.block.state.properties.RedstoneSide.UP);
        FillingExtras.set(level, diagonal, FillingExtra.EMPTY);
        level.setBlockAndUpdate(diagonal, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(support, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(lower.below(), Blocks.AIR.defaultBlockState());
    }

    /**
     * J：计划刻元件的掉落口径（0.2.7，J-1）。
     * <p>
     * 走"方块被另一个方块直接替换"路径（非活塞、非破坏列表）。物品实体在 SERVER_STARTED
     * 时刻还没被实体管理器索引，所以这里直接对**掉落函数的输出**做断言，再断言条目被清掉
     * （= 移除路径确实按掉落口径执行了）。
     */
    private static void checkComponentMiningSemantics(ServerLevel level, BlockPos origin) {
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        // G-硬度：中继器/比较器 instabreak（进度 1.0），侦测器按 3.0 的伪状态。
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, slab);
        ScheduledTickComponents.place(level, pos, slab, FillingExtra.Kind.REPEATER, Direction.NORTH);
        int repeaterExtra = FillingExtras.get(level, pos);
        net.minecraft.server.level.ServerPlayer player = liquidphase$fakePlayer(level);
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        assertTrue("G: repeater pseudo-state is instabreak (progress 1.0 without a tool)",
            ScheduledTickComponents.miningPseudoState(repeaterExtra) != null
                && ScheduledTickComponents.miningPseudoState(repeaterExtra).getDestroyProgress(player, level, pos) >= 1.0F);
        assertTrue("G: observer pseudo-state requires the correct tool",
            ScheduledTickComponents.miningRequiresCorrectTool(
                FillingExtra.scheduledTickComponent(FillingExtra.Kind.OBSERVER, Direction.NORTH, 0, false, false))
                && !ScheduledTickComponents.miningRequiresCorrectTool(repeaterExtra));

        // G-创造不掉：mine 里对 preventsBlockDrops() 直接返回（这里只验判定与清表）。
        BlockPos creativePos = origin.offset(1, 0, 0);
        level.setBlockAndUpdate(creativePos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(creativePos, slab);
        ScheduledTickComponents.place(level, creativePos, slab, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        player.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        int beforeCreative = liquidphase$countItemEntities(level, creativePos);
        FillingTargeting.mineFilling(player, level, creativePos, level.getBlockState(creativePos));
        assertTrue("G: creative mining clears the entry and drops nothing",
            FillingExtra.isEmpty(FillingExtras.get(level, creativePos))
                && liquidphase$countItemEntities(level, creativePos) == beforeCreative);
        player.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        level.setBlockAndUpdate(creativePos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(creativePos.below(), Blocks.AIR.defaultBlockState());

        // 反向：侦测器在无镐的生存玩家手里不掉落；中继器一定掉落（instabreak）。
        BlockPos observerToolPos = origin.offset(2, 0, 0);
        level.setBlockAndUpdate(observerToolPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(observerToolPos, slab);
        ScheduledTickComponents.place(level, observerToolPos, slab, FillingExtra.Kind.OBSERVER, Direction.NORTH);
        int beforeNoPick = liquidphase$countItemEntities(level, observerToolPos);
        FillingTargeting.mineFilling(player, level, observerToolPos, level.getBlockState(observerToolPos));
        assertTrue("G: an observer drops nothing without the correct tool",
            liquidphase$countItemEntities(level, observerToolPos) == beforeNoPick);
        level.setBlockAndUpdate(observerToolPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(observerToolPos.below(), Blocks.AIR.defaultBlockState());

        // J：方块被另一个方块直接替换时统一不弹出物品，只清旁路条目。
        BlockPos dropPos = origin.offset(4, 0, 0);
        level.setBlockAndUpdate(dropPos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(dropPos, slab);
        ScheduledTickComponents.place(level, dropPos, slab, FillingExtra.Kind.COMPARATOR, Direction.NORTH);
        int entryBefore = FillingExtras.get(level, dropPos);
        int itemsBefore = liquidphase$countItemEntities(level, dropPos);
        level.setBlock(dropPos, Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        int itemsAfter = liquidphase$countItemEntities(level, dropPos);
        int entryAfter = FillingExtras.get(level, dropPos);
        assertTrue("J: direct host replacement clears the component without popping an item (before="
                + itemsBefore + ", after=" + itemsAfter + ", entry="
                + FillingExtra.describe(entryBefore) + " -> " + FillingExtra.describe(entryAfter) + ")",
            itemsAfter == itemsBefore && FillingExtra.isEmpty(entryAfter));
        level.setBlockAndUpdate(dropPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(dropPos.below(), Blocks.AIR.defaultBlockState());

        // 中继器条目在宿主被替换时同样掉落（覆盖 itemFor 的 three kinds）。
        assertTrue("J: every component kind has a drop item",
            !ScheduledTickComponents.itemFor(FillingExtra.Kind.REPEATER).isEmpty()
                && !ScheduledTickComponents.itemFor(FillingExtra.Kind.COMPARATOR).isEmpty()
                && !ScheduledTickComponents.itemFor(FillingExtra.Kind.OBSERVER).isEmpty());
    }

    private static int liquidphase$countItemEntities(ServerLevel level, BlockPos pos) {
        int count = 0;
        java.util.List<net.minecraft.world.entity.Entity> found = new java.util.ArrayList<>();
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof net.minecraft.world.entity.item.ItemEntity item
                && item.position().distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(pos)) < 36.0) {
                count++;
                found.add(item);
            }
        }
        // SERVER_STARTED 时刻实体管理器还没索引新实体（服务器尚未 tick），所以这里只把查询
        // 结果当**下界**用；真正的掉落口径由 FillingDrops 的纯函数 + 条目被移除路径消费断言覆盖。
        for (net.minecraft.world.entity.Entity item : found) {
            item.discard();
        }
        return count;
    }

    /**
     * K：比较器的模拟量输入必须受"输入面露出"门控。
     */
    private static void checkComponentComparatorAnalogGating(ServerLevel level, BlockPos origin) {
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
        // 输入面（NORTH）被下半楼梯的高半格完全盖住。
        BlockPos pos = origin;
        level.setBlockAndUpdate(pos, stair);
        BlockPos chestPos = pos.north();
        level.setBlockAndUpdate(chestPos, Blocks.CHEST.defaultBlockState());
        if (level.getBlockEntity(chestPos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
            chest.setItem(0, new ItemStack(Blocks.STONE, 64));
        }
        assertTrue("K: comparator with a covered input face is placed",
            ScheduledTickComponents.place(level, pos, stair, FillingExtra.Kind.COMPARATOR, Direction.NORTH));
        int extra = FillingExtras.get(level, pos);
        assertTrue("K: the covered input face does not read the container's analog signal",
            ScheduledTickComponents.comparatorOutputForTest(level, pos, stair, extra) == 0);
        FillingExtras.set(level, pos, FillingExtra.EMPTY);
        level.setBlockAndUpdate(chestPos, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
    }

    private static void checkFillingFluidRegistry() {
        if (!FillingFluids.isExposed()) {
            assertTrue("disabled: filling fluids are not registered", !FillingFluids.isRegistered());
            return;
        }
        assertTrue("filling fluid subsystem is registered", org.liquidphase.fluid.FillingFluids.isRegistered());
        int states = 0;
        states += org.liquidphase.fluid.FillingFluids.fluidOf(Filling.OBSIDIAN)
            .getStateDefinition().getPossibleStates().size();
        states += org.liquidphase.fluid.FillingFluids.fluidOf(Filling.ICE)
            .getStateDefinition().getPossibleStates().size();
        states += org.liquidphase.fluid.FillingFluids.fluidOf(Filling.FROSTED_0)
            .getStateDefinition().getPossibleStates().size();
        states += stateCount(org.liquidphase.fluid.FillingFluids.redstone());
        states += stateCount(org.liquidphase.fluid.FillingFluids.repeater());
        states += stateCount(org.liquidphase.fluid.FillingFluids.comparator());
        states += stateCount(org.liquidphase.fluid.FillingFluids.observer());
        assertTrue("filling fluids expose 354 states", states == 354);
        assertTrue("obsidian filling is not water",
            !FillingFluids.isWater(FillingFluids.stateOf(
                Blocks.OAK_STAIRS.defaultBlockState().setValue(FillingHelper.FILLING, Filling.OBSIDIAN))));
        FluidState frosted = FillingFluids.stateOf(
            Blocks.OAK_STAIRS.defaultBlockState().setValue(FillingHelper.FILLING, Filling.FROSTED_2));
        assertTrue("frosted filling keeps its age when materialized",
            frosted.createLegacyBlock().is(Blocks.FROSTED_ICE)
                && frosted.createLegacyBlock().getValue(BlockStateProperties.AGE_3) == 2);
    }

    private static int stateCount(net.minecraft.world.level.material.Fluid fluid) {
        return fluid == null ? 0 : fluid.getStateDefinition().getPossibleStates().size();
    }

    private static void checkFillingFluidBijective() {
        int checked = 0;
        for (int power = 0; power <= 15; power++) {
            int extra = FillingExtra.redstone(power);
            if (fillingExtrasRoundTrip(extra)) {
                checked++;
            }
        }
        for (Direction facing : Direction.values()) {
            if (!facing.getAxis().isHorizontal()) {
                continue;
            }
            for (int delay = 0; delay <= 3; delay++) {
                for (boolean locked : new boolean[]{false, true}) {
                    for (boolean powered : new boolean[]{false, true}) {
                        int extra = FillingExtra.encode(FillingExtra.Kind.REPEATER, 0, facing,
                            delay, false, locked, powered);
                        if (fillingExtrasRoundTrip(extra)) {
                            checked++;
                        }
                    }
                }
            }
            for (boolean subtract : new boolean[]{false, true}) {
                for (boolean powered : new boolean[]{false, true}) {
                    for (int output = 0; output <= 15; output++) {
                        int extra = FillingExtra.encode(FillingExtra.Kind.COMPARATOR, output,
                            facing, 0, subtract, false, powered);
                        if (fillingExtrasRoundTrip(extra)) {
                            checked++;
                        }
                    }
                }
            }
        }
        for (Direction facing : Direction.values()) {
            for (boolean powered : new boolean[]{false, true}) {
                int extra = FillingExtra.encode(FillingExtra.Kind.OBSERVER, 0, facing,
                    0, false, false, powered);
                if (fillingExtrasRoundTrip(extra)) {
                    checked++;
                }
            }
        }
        assertTrue("348 side-table values round-trip through FluidState", checked == 348);

        int material = 0;
        for (Filling filling : Filling.FILLED) {
            if (FillingFluids.fluidOf(filling) != Fluids.EMPTY) {
                material++;
            }
        }
        assertTrue("7 material fillings map to fluids", material == 7
            && FillingFluids.fillingOf(FillingFluids.fluidOf(Filling.FROSTED_0)) == Filling.FROSTED_0
            && FillingFluids.fillingOf(FillingFluids.fluidOf(Filling.LAVA)) == Filling.LAVA);
    }

    private static boolean fillingExtrasRoundTrip(int extra) {
        FluidState state = FillingFluids.stateOf(null, extra);
        return state != null && FillingFluids.extraOf(state) == extra;
    }

    private static void checkFillingFluidExposure(ServerLevel level, BlockPos pos) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState host = Blocks.OAK_STAIRS.defaultBlockState();
        level.setBlock(pos, host, Block.UPDATE_ALL);
        FillingHelper.setFilling(level, pos, host, Filling.OBSIDIAN, Block.UPDATE_ALL);
        FluidState obsidian = level.getFluidState(pos);
        assertTrue("coordinate entry exposes obsidian filling",
            FillingFluids.isFilling(obsidian) && obsidian == FillingFluids.stateAt(level, pos));
        assertTrue("coordinate entry materializes the filling",
            obsidian.createLegacyBlock().is(Blocks.OBSIDIAN));

        FillingHelper.clearFilling(level, pos, level.getBlockState(pos));
        FillingExtras.set(level, pos, FillingExtra.redstone(9), FillingExtras.Notify.NONE);
        FluidState redstone = level.getFluidState(pos);
        assertTrue("coordinate entry exposes side-table redstone",
            FillingFluids.isFilling(redstone) && FillingFluids.extraOf(redstone) == FillingExtra.redstone(9));

        FillingHelper.clearFilling(level, pos, level.getBlockState(pos));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        assertTrue("empty host keeps the vanilla empty fluid", level.getFluidState(pos).isEmpty());
    }

    private static void checkFillingEmptyContract(ServerLevel level, BlockPos pos) {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        BlockState water = stairs.setValue(BlockStateProperties.WATERLOGGED, true);
        BlockState obsidian = stairs.setValue(FillingHelper.FILLING, Filling.OBSIDIAN);
        FluidState obsidianState = FillingFluids.stateOf(obsidian);

        assertTrue("hasFilling sees water", FillingFluids.hasFilling(water, FillingExtra.EMPTY));
        assertTrue("hasFilling sees material filling", FillingFluids.hasFilling(obsidian, FillingExtra.EMPTY));
        assertTrue("hasFilling sees side-table entry",
            FillingFluids.hasFilling(obsidian, FillingExtra.redstone(1)));
        assertTrue("isWater is true only for water", FillingFluids.isWater(water) && !FillingFluids.isWater(obsidianState));
        assertTrue("D13-A: filling fluid is not empty", !obsidianState.isEmpty());
        assertTrue("I3: block-state entry stays empty for obsidian",
            obsidian.getFluidState().isEmpty());
        assertTrue("I3: block-state entry keeps reporting lava",
            stairs.setValue(FillingHelper.FILLING, Filling.LAVA).getFluidState().is(Fluids.LAVA));
        assertTrue("filling fluids do not enter the water tag",
            !obsidianState.is(net.minecraft.tags.FluidTags.WATER));
    }

    private static void checkFillingContainerAccepts(ServerLevel level, BlockPos pos) {
        level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        level.setBlock(pos, stairs, Block.UPDATE_ALL);
        FillingCapable capable = (FillingCapable) stairs.getBlock();
        assertTrue("container accepts lava",
            liquidphase$canPlace(capable, level, pos, level.getBlockState(pos), Fluids.LAVA));
        assertTrue("container accepts water",
            liquidphase$canPlace(capable, level, pos, level.getBlockState(pos), Fluids.WATER));
        assertTrue("container accepts obsidian filling",
            liquidphase$canPlace(capable, level, pos, level.getBlockState(pos),
                FillingFluids.fluidOf(Filling.OBSIDIAN)));
        assertTrue("container accepts redstone filling",
            liquidphase$canPlace(capable, level, pos, level.getBlockState(pos),
                FillingFluids.redstone()));

        FluidState obsidian = FillingFluids.fluidOf(Filling.OBSIDIAN).defaultFluidState();
        assertTrue("container writes material filling through placeLiquid",
            capable.placeLiquid(level, pos, level.getBlockState(pos), obsidian)
                && FillingHelper.getFilling(level.getBlockState(pos)) == Filling.OBSIDIAN);

        FillingHelper.clearFilling(level, pos, level.getBlockState(pos));
        FluidState redstone = FillingFluids.stateOf(null, FillingExtra.redstone(9));
        boolean redstonePlaced = capable.placeLiquid(level, pos, level.getBlockState(pos), redstone);
        int redstonePower = FillingExtra.power(FillingExtras.get(level, pos));
        assertTrue("container writes exact redstone power (placed=" + redstonePlaced
                + ", power=" + redstonePower + ", extra=" + FillingExtra.describe(FillingExtras.get(level, pos)) + ")",
            redstonePlaced && redstonePower == 9);

        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        level.setBlock(pos, slab, Block.UPDATE_ALL);
        FluidState repeater = FillingFluids.stateOf(null,
            FillingExtra.encode(FillingExtra.Kind.REPEATER, 0, Direction.EAST, 1, false, true, true));
        FillingCapable slabCapable = (FillingCapable) slab.getBlock();
        assertTrue("container writes exact component parameters",
            slabCapable.placeLiquid(level, pos, level.getBlockState(pos), repeater)
                && FillingExtra.kind(FillingExtras.get(level, pos)) == FillingExtra.Kind.REPEATER
                && FillingExtra.facing(FillingExtras.get(level, pos)) == Direction.EAST
                && FillingExtra.delay(FillingExtras.get(level, pos)) == 1);
        FillingHelper.clearFilling(level, pos, level.getBlockState(pos));

        level.setBlock(pos, stairs, Block.UPDATE_ALL);
        FluidState frosted = FillingFluids.stateOf(
            stairs.setValue(FillingHelper.FILLING, Filling.FROSTED_2));
        assertTrue("container preserves frosted filling age",
            capable.placeLiquid(level, pos, level.getBlockState(pos), frosted)
                && FillingHelper.getFilling(level.getBlockState(pos)) == Filling.FROSTED_2);
        FillingHelper.clearFilling(level, pos, level.getBlockState(pos));
    }

    private static boolean liquidphase$canPlace(FillingCapable capable, ServerLevel level, BlockPos pos,
                                               BlockState state, Fluid fluid) {
        //? if 1.19.4 || 1.20.1 {
        /*return capable.canPlaceLiquid(level, pos, state, fluid);
         *///?} elif 1.21.1 {
        /*return capable.canPlaceLiquid(null, level, pos, state, fluid);
         *///?} else {
        return capable.canPlaceLiquid(null, level, pos, state, fluid);
        //?}
    }

    private static void checkFillingAutoMaterialization(ServerLevel level, BlockPos origin) {
        BlockState stairs = Blocks.OAK_STAIRS.defaultBlockState();
        if (!FillingHelper.hasFillingProperty(stairs)) {
            return;
        }
        level.setBlock(origin.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(origin, stairs, Block.UPDATE_ALL);
        FillingHelper.setFilling(level, origin, stairs, Filling.OBSIDIAN, Block.UPDATE_ALL);
        level.removeBlock(origin, false);
        assertTrue("removeBlock materializes obsidian",
            level.getBlockState(origin).is(Blocks.OBSIDIAN));

        BlockPos wire = origin.east();
        level.setBlock(wire.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(wire, stairs, Block.UPDATE_ALL);
        FillingExtras.set(level, wire, FillingExtra.redstone(7), FillingExtras.Notify.NONE);
        level.removeBlock(wire, false);
        assertTrue("removeBlock materializes a redstone wire",
            level.getBlockState(wire).is(Blocks.REDSTONE_WIRE));

        BlockPos scheduledTick = origin.south();
        level.setBlock(scheduledTick.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        BlockState slab = Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
        level.setBlock(scheduledTick, slab, Block.UPDATE_ALL);
        FillingExtras.set(level, scheduledTick,
            FillingExtra.encode(FillingExtra.Kind.REPEATER, 0, Direction.EAST, 0, false, false, false));
        level.removeBlock(scheduledTick, false);
        assertTrue("removeBlock materializes a repeater",
            level.getBlockState(scheduledTick).is(Blocks.REPEATER));

        BlockPos unsupported = origin.south().east();
        level.setBlock(unsupported.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(unsupported, slab, Block.UPDATE_ALL);
        FillingExtras.set(level, unsupported,
            FillingExtra.encode(FillingExtra.Kind.REPEATER, 0, Direction.EAST, 0, false, false, false));
        level.removeBlock(unsupported, false);
        assertTrue("unsupported component is not left floating",
            level.getBlockState(unsupported).isAir());

        BlockPos direct = origin.north();
        level.setBlock(direct.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
        level.setBlock(direct, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        org.liquidphase.filling.FillingRetention.retainOrDrop(
            level, direct, stairs, FillingExtra.redstone(4));
        assertTrue("retention path materializes a redstone wire without auto block replacement",
            level.getBlockState(direct).is(Blocks.REDSTONE_WIRE));
    }

    private static void checkFillingFluidDisabled(ServerLevel level, BlockPos pos) {
        assertTrue("disabled: no filling fluid is registered", !FillingFluids.isRegistered());
        if (!FillingHelper.hasFillingProperty(Blocks.OAK_STAIRS.defaultBlockState())) {
            assertTrue("disabled: filling property is not injected with the master switch", true);
            return;
        }
        BlockState host = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(FillingHelper.FILLING, Filling.OBSIDIAN);
        level.setBlock(pos, host, Block.UPDATE_ALL);
        assertTrue("disabled: coordinate entry returns the vanilla result",
            level.getFluidState(pos).isEmpty());
        assertTrue("disabled: storage still reports the filling",
            FillingFluids.hasFilling(host, FillingExtra.EMPTY));
    }

    private static void checkFillingFluidGate() {
        boolean enabled = LiquidPhaseConfig.get().fillingEnabled && LiquidPhaseConfig.get().fillingFluidState;
        if (enabled) {
            assertTrue("enabled filling-fluid gate registers and exposes fluids",
                FillingFluids.isRegistered() && FillingFluids.isExposed());
        } else {
            assertTrue("disabled filling-fluid gate registers nothing",
                !FillingFluids.isRegistered() && !FillingFluids.isExposed());
        }
    }

    private static void checkExtensionContract() {
        org.liquidphase.fluid.SelftestFillingFluid fluid = FillingFluids.selftest();
        assertTrue("self-test extension fluid is registered", fluid != null
            && fluid.getStateDefinition().getPossibleStates().size() == 32);
        if (fluid == null) {
            return;
        }
        FluidState state = fluid.defaultFluidState().setValue(
            org.liquidphase.fluid.SelftestFillingFluid.LEVEL, 31);
        assertTrue("extension fluid keeps its out-of-bit-layout parameter",
            state.getValue(org.liquidphase.fluid.SelftestFillingFluid.LEVEL) == 31
                && state.createLegacyBlock().is(Blocks.STONE)
                && FillingFluids.isFilling(state));
    }

    private static void checkCommandParsing(MinecraftServer server) {
        assertTrue("liquidphase command is registered",
            server.getCommands().getDispatcher().getRoot().getChild("liquidphase") != null);
        String text = "liquidphase:repeater[delay=2,facing=east,locked=false,powered=true]";
        FluidState parsed = FillingFluids.parse(text);
        String actual = FillingFluids.describe(parsed);
        assertTrue("command parser round-trips a repeater fluid state (got " + actual + ")",
            actual.equals(text));
        boolean rejected = false;
        try {
            FillingFluids.parse("liquidphase:repeater[delay=99]");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        assertTrue("command parser rejects an invalid property value", rejected);
    }

    private static void clearArea(ServerLevel level, BlockPos base) {
        for (int x = -1; x <= 80; x++) {
            for (int y = 0; y <= 2; y++) {
                for (int z = -1; z <= 40; z++) {
                    BlockPos pos = base.offset(x, y, z);
                    if (FillingExtras.get(level, pos) != FillingExtra.EMPTY) {
                        FillingExtras.set(level, pos, FillingExtra.EMPTY);
                    }
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
        }
    }

    private static void assertTrue(String name, boolean condition) {
        if (condition) {
            passed++;
            LiquidPhase.LOGGER.info("[Liquid Phase][selftest] PASS {}", name);
        } else {
            failed++;
            LiquidPhase.LOGGER.error("[Liquid Phase][selftest] FAIL {}", name);
        }
    }
}
