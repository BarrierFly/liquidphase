package org.liquidphase.fluid;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ComparatorMode;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.liquidphase.LiquidPhaseConfig;
import org.liquidphase.element.ElementBlocks;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingExtras;
import org.liquidphase.filling.FillingHelper;
import org.liquidphase.redstone.RedstoneBlocks;
import org.liquidphase.sync.FillingIds;

/**
 * 填充流体的唯一登记处，也是存储与 {@link FluidState} 互转的唯一实现。
 * <p>
 * 水与熔岩沿用原版流体；另外 7 个流体只在 {@code fillingEnabled && fillingFluidState} 时
 * 构造并注册。未注册时所有返回流体的查询都返回空，不抛异常。
 */
public final class FillingFluids {

    private static ObsidianFillingFluid OBSIDIAN;
    private static IceFillingFluid ICE;
    private static FrostedIceFillingFluid FROSTED_ICE;
    private static RedstoneFillingFluid REDSTONE;
    private static RepeaterFillingFluid REPEATER;
    private static ComparatorFillingFluid COMPARATOR;
    private static ObserverFillingFluid OBSERVER;
    private static SelftestFillingFluid SELFTEST;

    private static boolean registered;

    /** 旁路表 348 个合法取值的 FluidState 缓存；坐标入口每次只做一次查表。 */
    private static final Map<Integer, FluidState> EXTRA_STATES = new ConcurrentHashMap<>();

    private FillingFluids() {
    }

    // ------------------------------------------------------------------
    // 登记
    // ------------------------------------------------------------------

    public static void register() {
        if (registered) {
            return;
        }
        LiquidPhaseConfig config = LiquidPhaseConfig.get();
        if (config == null || !config.fillingEnabled || !config.fillingFluidState) {
            return;
        }
        EXTRA_STATES.clear();
        OBSIDIAN = register("obsidian", new ObsidianFillingFluid());
        ICE = register("ice", new IceFillingFluid());
        FROSTED_ICE = register("frosted_ice", new FrostedIceFillingFluid());
        REDSTONE = register("redstone", new RedstoneFillingFluid());
        REPEATER = register("repeater", new RepeaterFillingFluid());
        COMPARATOR = register("comparator", new ComparatorFillingFluid());
        OBSERVER = register("observer", new ObserverFillingFluid());
        if (selftestEnabled()) {
            SELFTEST = register("selftest", new SelftestFillingFluid());
        }
        registered = true;
    }

    private static <T extends FillingFluid> T register(String path, T fluid) {
        return Registry.register(BuiltInRegistries.FLUID, FillingIds.id(path), fluid);
    }

    /** 配置有效（两个开关都开）。 */
    public static boolean isEnabled() {
        LiquidPhaseConfig config = LiquidPhaseConfig.get();
        return config != null && config.fillingEnabled && config.fillingFluidState;
    }

    /** 流体已注册且配置有效：坐标入口此时才暴露填充流体。 */
    public static boolean isExposed() {
        return registered && isEnabled();
    }

    public static boolean isRegistered() {
        return registered;
    }

    // ------------------------------------------------------------------
    // 识别
    // ------------------------------------------------------------------

    /** {@return 是否为本 mod 登记的填充流体（不包括水与熔岩）} */
    public static boolean isFilling(Fluid fluid) {
        return fluid instanceof FillingFluid;
    }

    public static boolean isFilling(FluidState state) {
        return state != null && isFilling(state.getType());
    }

    /** {@return 是否是可经容器接口放入的填充流体；熔岩沿用原版流体，也算在内} */
    public static boolean isPlaceableFilling(Fluid fluid) {
        return fluid == Fluids.LAVA || isFilling(fluid);
    }

    public static boolean isPlaceableFilling(FluidState state) {
        return state != null && isPlaceableFilling(state.getType());
    }

    public static Filling fillingOf(Fluid fluid) {
        if (fluid == Fluids.LAVA) {
            return Filling.LAVA;
        }
        if (fluid instanceof FillingFluid fillingFluid) {
            return fillingFluid.filling();
        }
        return Filling.NONE;
    }

    public static Fluid fluidOf(Filling filling) {
        if (filling == null) {
            return Fluids.EMPTY;
        }
        return switch (filling) {
            case NONE -> Fluids.EMPTY;
            case LAVA -> Fluids.LAVA;
            case OBSIDIAN -> OBSIDIAN == null ? Fluids.EMPTY : OBSIDIAN;
            case ICE -> ICE == null ? Fluids.EMPTY : ICE;
            case FROSTED_0, FROSTED_1, FROSTED_2, FROSTED_3 ->
                FROSTED_ICE == null ? Fluids.EMPTY : FROSTED_ICE;
        };
    }

    public static FillingFluid fillingFluidOf(Filling filling) {
        return fluidOf(filling) instanceof FillingFluid fluid ? fluid : null;
    }

    public static FrostedIceFillingFluid frostedIce() {
        return FROSTED_ICE;
    }

    public static RedstoneFillingFluid redstone() {
        return REDSTONE;
    }

    public static RepeaterFillingFluid repeater() {
        return REPEATER;
    }

    public static ComparatorFillingFluid comparator() {
        return COMPARATOR;
    }

    public static ObserverFillingFluid observer() {
        return OBSERVER;
    }

    public static SelftestFillingFluid selftest() {
        return SELFTEST;
    }

    private static boolean selftestEnabled() {
        return Boolean.getBoolean("liquidphase.selftest")
            || "true".equalsIgnoreCase(System.getenv("LIQUIDPHASE_SELFTEST"));
    }

    // ------------------------------------------------------------------
    // 存储 → FluidState
    // ------------------------------------------------------------------

    /** 看方块状态：带材料填充就给对应的 FluidState，否则为空。 */
    public static FluidState stateOf(BlockState host) {
        if (!registered || host == null) {
            return Fluids.EMPTY.defaultFluidState();
        }
        Filling filling = FillingHelper.getFilling(host);
        return switch (filling) {
            case NONE -> Fluids.EMPTY.defaultFluidState();
            case LAVA -> Fluids.LAVA.getSource(false);
            case OBSIDIAN -> OBSIDIAN.defaultFluidState();
            case ICE -> ICE.defaultFluidState();
            case FROSTED_0 -> FrostedIceFillingFluid.stateOfAge(0);
            case FROSTED_1 -> FrostedIceFillingFluid.stateOfAge(1);
            case FROSTED_2 -> FrostedIceFillingFluid.stateOfAge(2);
            case FROSTED_3 -> FrostedIceFillingFluid.stateOfAge(3);
        };
    }

    /** 纯函数：方块状态加旁路表条目，得到 FluidState。 */
    public static FluidState stateOf(BlockState host, int extra) {
        if (!FillingExtra.isEmpty(extra)) {
            return stateOfExtra(extra);
        }
        return stateOf(host);
    }

    private static FluidState stateOfExtra(int extra) {
        if (!registered) {
            return Fluids.EMPTY.defaultFluidState();
        }
        return EXTRA_STATES.computeIfAbsent(extra, FillingFluids::buildExtraState);
    }

    private static FluidState buildExtraState(int extra) {
        FillingExtra.Kind kind = FillingExtra.kind(extra);
        return switch (kind) {
            case REDSTONE -> REDSTONE.defaultFluidState()
                .setValue(RedstoneFillingFluid.POWER, FillingExtra.power(extra));
            case REPEATER -> REPEATER.defaultFluidState()
                .setValue(RepeaterFillingFluid.FACING, horizontal(FillingExtra.facing(extra)))
                .setValue(RepeaterFillingFluid.DELAY, clamp(FillingExtra.delayTicks(extra), 1, 4))
                .setValue(RepeaterFillingFluid.LOCKED, FillingExtra.locked(extra))
                .setValue(RepeaterFillingFluid.POWERED, FillingExtra.powered(extra));
            case COMPARATOR -> COMPARATOR.defaultFluidState()
                .setValue(ComparatorFillingFluid.FACING, horizontal(FillingExtra.facing(extra)))
                .setValue(ComparatorFillingFluid.MODE,
                    FillingExtra.subtractMode(extra) ? ComparatorMode.SUBTRACT : ComparatorMode.COMPARE)
                .setValue(ComparatorFillingFluid.POWERED, FillingExtra.powered(extra))
                .setValue(ComparatorFillingFluid.OUTPUT, FillingExtra.power(extra));
            case OBSERVER -> OBSERVER.defaultFluidState()
                .setValue(ObserverFillingFluid.FACING, FillingExtra.facing(extra))
                .setValue(ObserverFillingFluid.POWERED, FillingExtra.powered(extra));
            default -> Fluids.EMPTY.defaultFluidState();
        };
    }

    /** 坐标入口的解析：原版结果优先，其次旁路表，最后材料填充。 */
    public static FluidState resolve(BlockGetter level, BlockPos pos, FluidState vanilla) {
        if (!isExposed()) {
            return vanilla;
        }
        if (vanilla != null && !vanilla.isEmpty()) {
            return vanilla;
        }
        BlockState host = level.getBlockState(pos);
        int extra = FillingExtras.get(level, pos);
        if (!FillingExtra.isEmpty(extra)) {
            return stateOfExtra(extra);
        }
        return stateOf(host);
    }

    /** 与 {@code Level.getFluidState(pos)} 相同的出口。 */
    public static FluidState stateAt(BlockGetter level, BlockPos pos) {
        return level.getFluidState(pos);
    }

    // ------------------------------------------------------------------
    // FluidState → 存储
    // ------------------------------------------------------------------

    /** FluidState 还原成旁路表条目；旁路表以外的流体得到 EMPTY。 */
    public static int extraOf(FluidState state) {
        if (state == null || !registered) {
            return FillingExtra.EMPTY;
        }
        Fluid fluid = state.getType();
        if (fluid == REDSTONE) {
            return FillingExtra.redstone(state.getValue(RedstoneFillingFluid.POWER));
        }
        if (fluid == REPEATER) {
            return FillingExtra.encode(FillingExtra.Kind.REPEATER, 0,
                state.getValue(RepeaterFillingFluid.FACING),
                state.getValue(RepeaterFillingFluid.DELAY) - 1,
                false,
                state.getValue(RepeaterFillingFluid.LOCKED),
                state.getValue(RepeaterFillingFluid.POWERED));
        }
        if (fluid == COMPARATOR) {
            return FillingExtra.encode(FillingExtra.Kind.COMPARATOR,
                state.getValue(ComparatorFillingFluid.OUTPUT),
                state.getValue(ComparatorFillingFluid.FACING), 0,
                state.getValue(ComparatorFillingFluid.MODE) == ComparatorMode.SUBTRACT,
                false,
                state.getValue(ComparatorFillingFluid.POWERED));
        }
        if (fluid == OBSERVER) {
            return FillingExtra.encode(FillingExtra.Kind.OBSERVER, 0,
                state.getValue(ObserverFillingFluid.FACING), 0, false, false,
                state.getValue(ObserverFillingFluid.POWERED));
        }
        return FillingExtra.EMPTY;
    }

    // ------------------------------------------------------------------
    // 实体化 / 物品形态
    // ------------------------------------------------------------------

    /** 实体化：该填充单独成方块时的状态；无相返回 {@code null}。 */
    public static BlockState materialized(BlockState host, int extra) {
        if (!FillingExtra.isEmpty(extra)) {
            return materializedExtra(extra);
        }
        Filling filling = FillingHelper.getFilling(host);
        return materializedFilling(filling);
    }

    public static BlockState materializedFilling(Filling filling) {
        if (filling == null || filling == Filling.NONE) {
            return null;
        }
        return switch (filling) {
            case LAVA -> Fluids.LAVA.defaultFluidState().createLegacyBlock();
            case OBSIDIAN -> Blocks.OBSIDIAN.defaultBlockState();
            case ICE -> Blocks.ICE.defaultBlockState();
            case FROSTED_0 -> Blocks.FROSTED_ICE.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.AGE_3, 0);
            case FROSTED_1 -> Blocks.FROSTED_ICE.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.AGE_3, 1);
            case FROSTED_2 -> Blocks.FROSTED_ICE.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.AGE_3, 2);
            case FROSTED_3 -> Blocks.FROSTED_ICE.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.AGE_3, 3);
            case NONE -> null;
        };
    }

    public static BlockState materializedExtra(int extra) {
        FillingExtra.Kind kind = FillingExtra.kind(extra);
        if (kind.isElement()) {
            return ElementBlocks.materializedState(extra);
        }
        if (kind == FillingExtra.Kind.REDSTONE) {
            return RedstoneBlocks.wireState(FillingExtra.power(extra));
        }
        return null;
    }

    /** {@link FillingFluid#createLegacyBlock} 的实现。 */
    public static BlockState materializedFromFluid(FluidState state) {
        int extra = extraOf(state);
        if (!FillingExtra.isEmpty(extra)) {
            return materializedExtra(extra);
        }
        if (state.getType() == FROSTED_ICE) {
            int age = state.getValue(FrostedIceFillingFluid.AGE);
            return Blocks.FROSTED_ICE.defaultBlockState().setValue(
                net.minecraft.world.level.block.state.properties.BlockStateProperties.AGE_3, age);
        }
        Filling filling = fillingOf(state.getType());
        BlockState materialized = materializedFilling(filling);
        return materialized == null ? Blocks.AIR.defaultBlockState() : materialized;
    }

    /** {@return 该填充的弹出物品；无物品返回 EMPTY} */
    public static Item itemOf(FluidState state) {
        if (state == null) {
            return Items.AIR;
        }
        Fluid fluid = state.getType();
        if (fluid == REDSTONE) {
            return Items.REDSTONE;
        }
        if (fluid == REPEATER) {
            return Items.REPEATER;
        }
        if (fluid == COMPARATOR) {
            return Items.COMPARATOR;
        }
        if (fluid == OBSERVER) {
            return Items.OBSERVER;
        }
        return switch (fillingOf(fluid)) {
            case OBSIDIAN -> Items.OBSIDIAN;
            case LAVA -> LiquidPhaseConfig.get().liquidInteraction ? Items.LAVA_BUCKET : Items.AIR;
            default -> Items.AIR;
        };
    }

    // ------------------------------------------------------------------
    // 判定
    // ------------------------------------------------------------------

    /** 是否有任一填充：水、熔岩、材料填充或旁路表条目。不经过 FluidState.isEmpty。 */
    public static boolean hasFilling(BlockGetter level, BlockPos pos) {
        if (level == null) {
            return false;
        }
        if (!FillingExtra.isEmpty(FillingExtras.get(level, pos))) {
            return true;
        }
        return hasFilling(level.getBlockState(pos), FillingExtra.EMPTY);
    }

    public static boolean hasFilling(BlockState host, int extra) {
        if (!FillingExtra.isEmpty(extra)) {
            return true;
        }
        if (host == null) {
            return false;
        }
        if (FillingHelper.getFilling(host) != Filling.NONE) {
            return true;
        }
        return !host.getFluidState().isEmpty();
    }

    /** 是否充水（只认水；熔岩与 7 种填充流体恒为 false）。 */
    public static boolean isWater(FluidState state) {
        return state != null && state.is(FluidTags.WATER);
    }

    public static boolean isWater(BlockState host) {
        return host != null && host.getFluidState().is(FluidTags.WATER);
    }

    /** 该条目能否被水冲落。 */
    public static boolean isWashable(int extra) {
        if (registered) {
            FluidState state = stateOfExtra(extra);
            if (isFilling(state)) {
                return isWashable(state);
            }
        }
        // fillingFluidState=false 时仍按存储种类判断，行为与 0.2.9 一致。
        return FillingExtra.isWashable(extra);
    }

    public static boolean isWashable(FluidState state) {
        return state != null && state.getType() instanceof FillingFluid fluid && fluid.isWashable();
    }

    // ------------------------------------------------------------------
    // 文本（指令 / 日志 / 自检共用）
    // ------------------------------------------------------------------

    public static String describe(FluidState state) {
        if (state == null || state.getType() == Fluids.EMPTY) {
            return "minecraft:empty";
        }
        String id = BuiltInRegistries.FLUID.getKey(state.getType()).toString();
        StringBuilder builder = new StringBuilder(id);
        var properties = state.getProperties();
        if (!properties.isEmpty()) {
            builder.append('[');
            boolean first = true;
            for (Property<?> property : properties) {
                if (!first) {
                    builder.append(',');
                }
                first = false;
                builder.append(property.getName()).append('=').append(valueName(state, property));
            }
            builder.append(']');
        }
        return builder.toString();
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String valueName(FluidState state, Property property) {
        return property.getName(state.getValue(property));
    }

    /**
     * 解析 {@code namespace:path[prop=value,...]}。
     *
     * @throws IllegalArgumentException 格式错误、流体不存在或属性取值非法
     */
    public static FluidState parse(String text) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("empty fluid state");
        }
        int bracket = value.indexOf('[');
        String idPart = bracket < 0 ? value : value.substring(0, bracket);
        String propertyPart = bracket < 0 ? "" : value.substring(bracket);
        var id = FillingIds.tryParse(idPart);
        if (id == null) {
            throw new IllegalArgumentException("invalid id: " + idPart);
        }
        //? if 1.21.10 || 1.21.11 || 26.3 {
        Fluid fluid = BuiltInRegistries.FLUID.getValue(id);
        //?} else {
        /*Fluid fluid = BuiltInRegistries.FLUID.get(id);
         *///?}
        if (fluid == null) {
            throw new IllegalArgumentException("unknown fluid: " + idPart);
        }
        FluidState state = fluid.defaultFluidState();
        if (propertyPart.isEmpty()) {
            return state;
        }
        if (!propertyPart.endsWith("]")) {
            throw new IllegalArgumentException("missing ']'");
        }
        String body = propertyPart.substring(1, propertyPart.length() - 1).trim();
        if (body.isEmpty()) {
            return state;
        }
        for (String entry : body.split(",")) {
            String[] parts = entry.trim().split("=", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("bad property: " + entry);
            }
            String key = parts[0].trim();
            String raw = parts[1].trim();
            Property<?> property = fluid.getStateDefinition().getProperty(key);
            if (property == null) {
                throw new IllegalArgumentException("unknown property: " + key);
            }
            state = setValue(state, property, raw);
        }
        return state;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static FluidState setValue(FluidState state, Property property, String raw) {
        Optional<?> parsed = property.getValue(raw);
        if (parsed.isEmpty()) {
            throw new IllegalArgumentException("bad value for " + property.getName() + ": " + raw);
        }
        return state.setValue(property, (Comparable) parsed.get());
    }

    private static Direction horizontal(Direction direction) {
        return direction != null && direction.getAxis().isHorizontal() ? direction : Direction.NORTH;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}