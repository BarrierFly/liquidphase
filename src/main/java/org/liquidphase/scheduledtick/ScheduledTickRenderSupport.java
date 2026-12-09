package org.liquidphase.scheduledtick;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.liquidphase.filling.Filling;
import org.liquidphase.filling.FillingExtra;
import org.liquidphase.filling.FillingHelper;

/**
 * 计划刻元件/红石/材料填充的渲染选择（纯逻辑，服务端也安全：不引用任何客户端类）。
 * <p>
 * 动态模型在区块构建期按坐标查旁路表与状态，选出要发射的子模型 id 与旋转角：
 * <ul>
 *   <li>红石：{@code liquidphase:block/redstone_filling_<power>}（16 档颜色），不旋转、不抬升；</li>
 *   <li>中继器：{@code liquidphase:block/scheduled_tick_repeater_<n>tick[_on][_locked]}；
 *       子模型只含杆与红条，按 1/16 像素分列，运行时逐列贴到宿主顶面；</li>
 *   <li>比较器：{@code liquidphase:block/scheduled_tick_comparator[_on][_subtract]}，同上；</li>
 *   <li>侦测器：{@code liquidphase:block/scheduled_tick_observer[_<facing>][_on]}；16×16 正常比例、
 *       固定在方块内（不抬升），只含侦测面五官与输出面输出口两个平面。
 *       **六个朝向各自预烘焙**，运行期不旋转（单面平面转向后容易被区块网格按旧朝向剔除）。
 *       观察面/输出面被宿主整面盖住（无法输入/输出）时，该面改用叉形"无效"贴图：
 *       模型 id 追加 {@code _front_invalid} / {@code _port_invalid} / {@code _invalid}。</li>
 *   <li>材料填充（0.2.5 起）：{@code liquidphase:block/filling_<obsidian|ice|frosted_0..3>}
 *       ——内缩 0.25px 的覆盖立方体。它不再写进 blockstate，而是由动态模型发射：
 *       这样每个 quad 可以**各自**按材质透明度选渲染图层，宿主几何保持原图层。</li>
 * </ul>
 * 中继器/比较器的 y 轴旋转按原版 blockstate 的 {@code y} 值。
 */
public final class ScheduledTickRenderSupport {

    /** 材料填充覆盖层的内缩量（方块空间）：0.25px。 */
    public static final double OVERLAY_INSET = 0.25 / 16.0;
    private ScheduledTickRenderSupport() {
    }

    /** {@return 需要动态几何的条目} */
    public static boolean hasGeometry(int extra) {
        return FillingExtra.isRedstone(extra) || FillingExtra.isScheduledTickComponent(extra);
    }

    /** {@return 该状态是否要在动态模型里画材料填充覆盖层（黑曜石/冰/霜冰）} */
    public static boolean hasMaterialOverlay(BlockState state) {
        if (state == null || !state.hasProperty(FillingHelper.FILLING)) {
            return false;
        }
        Filling filling = state.getValue(FillingHelper.FILLING);
        return filling == Filling.OBSIDIAN || filling.isFrozen();
    }

    /** {@return 材料填充覆盖层的子模型 id；无材料填充返回 null} */
    public static String overlayModelId(BlockState state) {
        if (!hasMaterialOverlay(state)) {
            return null;
        }
        Filling filling = state.getValue(FillingHelper.FILLING);
        return "liquidphase:block/filling_" + filling.getSerializedName();
    }

    /**
     * {@return 该材料填充覆盖层应该用的渲染图层}
     * <p>
     * 冰/霜冰的原版贴图是**半透明**的（{@code ice.png} 整图 alpha=190，我实测过），
     * 必须走 {@code TRANSLUCENT}；黑曜石是不透明贴图，走 {@code CUTOUT} 保持与其它
     * cutout 面一致（也避免不透明面被丢进排序层）。0.2.5 起这是逐 quad 选择的，
     * 所以同一格里的"不透明宿主 + 半透明填充"能各自正确显示。
     */
    public static OverlayLayer overlayLayer(BlockState state) {
        Filling filling = state == null || !state.hasProperty(FillingHelper.FILLING)
            ? Filling.NONE : state.getValue(FillingHelper.FILLING);
        return filling.isFrozen() ? OverlayLayer.TRANSLUCENT : OverlayLayer.CUTOUT;
    }

    /** 材料填充覆盖层可选的渲染图层（与版本无关的极小枚举，避免纯逻辑类引用客户端类型）。 */
    public enum OverlayLayer {
        CUTOUT,
        TRANSLUCENT
    }

    /** {@return 该条目是否按"每个 1/16 像素列各自贴到宿主顶面"处理（中继器/比较器）} */
    public static boolean terrainLift(int extra) {
        FillingExtra.Kind kind = FillingExtra.kind(extra);
        return kind == FillingExtra.Kind.REPEATER || kind == FillingExtra.Kind.COMPARATOR;
    }

    /** {@return 子模型 id（{@code namespace:path}，不带 {@code .json}）} */
    public static String subModelId(int extra) {
        return subModelId(extra, false, false);
    }

    /**
     * {@return 子模型 id；侦测器按两个面各自是否"无效"（宿主整面盖住）选叉形贴图变体}
     * <p>
     * 只有侦测器有"无效面"：中继器/比较器的 I/O 面被盖住只是不工作，几何上没有对应的
     * 叉形贴图。{@code frontInvalid} = 观察面（五官）被整面盖住，{@code portInvalid} =
     * 输出面（输出口）被整面盖住。
     */
    public static String subModelId(int extra, boolean frontInvalid, boolean portInvalid) {
        FillingExtra.Kind kind = FillingExtra.kind(extra);
        return switch (kind) {
            case REDSTONE -> "liquidphase:block/redstone_filling_" + FillingExtra.power(extra);
            case REPEATER -> "liquidphase:block/scheduled_tick_repeater_" + (FillingExtra.delay(extra) + 1) + "tick"
                + (FillingExtra.powered(extra) ? "_on" : "")
                + (FillingExtra.locked(extra) ? "_locked" : "");
            case COMPARATOR -> "liquidphase:block/scheduled_tick_comparator"
                + (FillingExtra.powered(extra) ? "_on" : "")
                + (FillingExtra.subtractMode(extra) ? "_subtract" : "");
            case OBSERVER -> "liquidphase:block/scheduled_tick_observer"
                + (FillingExtra.facing(extra) == Direction.NORTH ? "" : "_" + FillingExtra.facing(extra).getName())
                + (FillingExtra.powered(extra) ? "_on" : "")
                + (frontInvalid && portInvalid ? "_invalid"
                    : frontInvalid ? "_front_invalid"
                    : portInvalid ? "_port_invalid" : "");
            default -> "liquidphase:block/dynamic";
        };
    }

    /** {@return 子模型路径（去掉 {@code liquidphase:} 前缀，动态模型表用它做键）} */
    public static String subModelPath(int extra) {
        return subModelPath(extra, false, false);
    }

    /** {@return 子模型路径（去掉 {@code liquidphase:} 前缀）；侦测器按无效面选变体} */
    public static String subModelPath(int extra, boolean frontInvalid, boolean portInvalid) {
        return stripNamespace(subModelId(extra, frontInvalid, portInvalid));
    }

    /**
     * {@return 观察面（五官）是否"无效"：宿主在这一面有完整整面，无法观测}
     * <p>
     * 与 I/O 门控同一口径（{@code RedstoneBlocks.exposed} 的整面判定）。只对侦测器有意义。
     */
    public static boolean observerFrontInvalid(BlockState host, int extra) {
        return FillingExtra.kind(extra) == FillingExtra.Kind.OBSERVER
            && !org.liquidphase.redstone.RedstoneBlocks.exposed(host, FillingExtra.facing(extra));
    }

    /** {@return 输出面（输出口）是否"无效"：宿主在这一面有完整整面，无法输出} */
    public static boolean observerPortInvalid(BlockState host, int extra) {
        return FillingExtra.kind(extra) == FillingExtra.Kind.OBSERVER
            && !org.liquidphase.redstone.RedstoneBlocks.exposed(host,
                FillingExtra.facing(extra).getOpposite());
    }

    /** {@return 任意 {@code liquidphase:} 模型 id 去掉前缀后的路径} */
    public static String stripNamespace(String id) {
        return id.startsWith("liquidphase:") ? id.substring("liquidphase:".length()) : id;
    }

    /**
     * {@return y 轴旋转角（度，按 {@code x' = x cosθ - z sinθ; z' = x sinθ + z cosθ} 绕方块中心旋转）}
     * <p>
     * 与原版 blockstate 的 {@code y} 值一致：中继器/比较器无旋转时 FACING=SOUTH。
     * 侦测器按朝向预烘焙，不走这条旋转。
     */
    public static float yawDegrees(int extra) {
        Direction facing = FillingExtra.facing(extra);
        return switch (facing) {
            case SOUTH -> 0.0F;
            case NORTH -> 180.0F;
            case EAST -> 270.0F;
            case WEST -> 90.0F;
            default -> 0.0F;
        };
    }

    /**
     * {@return 该列宿主顶面高度（0–1）；空列按 0 处理}
     * <p>
     * ⚠️ 参数顺序陷阱（0.2.5 修）：{@code VoxelShape.max(Axis, a, b)} 的两个坐标**不是 (x, z)**，
     * 而是按 {@code AxisCycle.FORWARD/BACKWARD} 相对该轴取其余两轴，对 {@code Axis.Y} 而言
     * 依次是 **Z、X**（源码：{@code findIndex(AxisCycle.FORWARD.cycle(Y)=Z, a)}、
     * {@code findIndex(BACKWARD.cycle(Y)=X, b)}；1.19.4 的等价入口 {@code getEndingCoord}
     * 用的是同一套 AxisCycle）。传成 (x, z) 时 x/z 不对称的宿主（栅栏柱、台阶、楼梯、墙）
     * 会取到相邻列的高度，计划刻元件几何出现错位/悬空/埋入。
     * 六版本口径一致，所以这里统一按 (z, x) 传。
     */
    public static double columnTop(VoxelShape shape, double x, double z) {
        if (shape == null || shape.isEmpty()) {
            return 0.0;
        }
        // 顶点正好落在方块边界（x/z = 0 或 1）时列索引会越界，返回 NEGATIVE_INFINITY
        // （= 空列）——那样同一块模型只有内部顶点被抬升，边缘顶点留在原地，几何被拉花。
        // 夹到格子内部再采样。
        double sx = Math.max(1.0E-4, Math.min(1.0 - 1.0E-4, x));
        double sz = Math.max(1.0E-4, Math.min(1.0 - 1.0E-4, z));
        // 注意实参顺序是 (z, x)，见方法注释。
        double top = shape.max(Direction.Axis.Y, sz, sx);
        if (top == Double.NEGATIVE_INFINITY) {
            return 0.0;
        }
        return Math.min(1.0, top);
    }

    /** 便捷：按存储取条目（异常/无存储返回 0）。 */
    public static int extraAt(BlockState state, net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos) {
        if (!state.hasProperty(org.liquidphase.filling.FillingHelper.FILLING)) {
            return FillingExtra.EMPTY;
        }
        return org.liquidphase.filling.FillingExtras.get(level, pos);
    }

    /**
     * 供渲染缓存键使用：宿主形状 + 条目 + 材料填充 + 侦测器无效面 → 稳定键。
     * <p>
     * {@code invalidFaces} 必须进键：侦测器的"叉形无效贴图"由**宿主当前形状**决定
     * （{@code Block.isFaceFull}），宿主形状变化（放/挖邻居方块、台阶朝向变化、活塞推动）
     * 会让同一份状态/同一条目渲染出不同子模型；漏掉它，区块网格会继续用旧缓存，
     * 叉形不出现或残留。
     */
    public record GeometryKey(int extra, long pos, int shapeIdentity, String overlay,
                              int invalidFaces) {
    }
}
