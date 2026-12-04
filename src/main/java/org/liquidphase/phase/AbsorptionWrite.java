package org.liquidphase.phase;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.liquidphase.element.ElementBlocks;

/** 方案 A 的预写、合成路径与回滚助手。 */
public final class AbsorptionWrite {
    private AbsorptionWrite() {}

    /** 在 setBlockState 删除 BE 之前读取比较器当前输出。 */
    public static int observedElement(Level level, BlockPos pos, BlockState source, int extra) {
        if (PhaseExtra.kind(extra) == PhaseExtra.Kind.COMPARATOR
            && level.getBlockEntity(pos) instanceof ComparatorBlockEntity entity) {
            extra = PhaseExtra.withPower(extra, entity.getOutputSignal());
        }
        return extra;
    }

    public static int observedWire(BlockState source) {
        return source.hasProperty(BlockStateProperties.POWER)
            ? source.getValue(BlockStateProperties.POWER) : 0;
    }

    public static int correctPower(int extra) {
        return PhaseExtra.power(extra) > 0 && !PhaseExtra.powered(extra)
            ? PhaseExtra.withPowered(extra, true) : extra;
    }

    /** 预写条目并执行原版写入；失败/中止且条目未被其他写入改变时回滚。 */
    public static boolean writeHost(Level level, BlockPos pos, BlockState newState, int entry,
                                    Function<BlockState, Boolean> write) {
        int previous = PhaseExtras.set(level, pos, entry, PhaseExtras.Notify.NONE);
        boolean success = write.apply(PhaseHelper.withoutFillingAndWater(newState));
        if (!success && PhaseExtras.get(level, pos) == entry) {
            PhaseExtras.set(level, pos, previous, PhaseExtras.Notify.NONE);
        } else if (success) {
            int corrected = correctPower(entry);
            if (corrected != entry && PhaseExtras.get(level, pos) == entry) {
                // B8：异常输出在条目落表后走正常 diff 通知。
                PhaseExtras.set(level, pos, corrected);
            }
        }
        return success;
    }

    /** B7：真实元件/线写进宿主格，不替换宿主，按凭空出现处理。 */
    public static boolean synthesize(Level level, BlockPos pos, BlockState host, PhaseAbsorption.Cell cell) {
        if (cell.isRedstone()) {
            org.liquidphase.redstone.RedstoneBlocks.setRedstonePhase(level, pos, host);
            return true;
        }
        if (!cell.isElement()) {
            return false;
        }
        int extra = PhaseExtra.element(PhaseExtra.kind(cell.element()), PhaseExtra.facing(cell.element()),
            PhaseExtra.delay(cell.element()), PhaseExtra.subtractMode(cell.element()), false);
        extra = PhaseExtra.withLocked(extra, PhaseExtra.locked(cell.element()));
        PhaseExtras.set(level, pos, extra, PhaseExtras.Notify.WORLD);
        if (level instanceof ServerLevel serverLevel && ElementBlocks.shouldTurnOnOnPlace(serverLevel, pos, host, extra)) {
            serverLevel.scheduleTick(pos, ElementBlocks.tickKey(extra), 1);
        }
        return true;
    }
}
