package org.liquidphase.filling;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.liquidphase.scheduledtick.ScheduledTickComponents;

/** 方案 A 的预写、合成路径与回滚助手。 */
public final class AbsorptionWrite {
    private AbsorptionWrite() {}

    /** 在 setBlockState 删除 BE 之前读取比较器当前输出。 */
    public static int observedComponent(Level level, BlockPos pos, BlockState source, int extra) {
        if (FillingExtra.kind(extra) == FillingExtra.Kind.COMPARATOR
            && level.getBlockEntity(pos) instanceof ComparatorBlockEntity entity) {
            extra = FillingExtra.withPower(extra, entity.getOutputSignal());
        }
        return extra;
    }

    public static int observedWire(BlockState source) {
        return source.hasProperty(BlockStateProperties.POWER)
            ? source.getValue(BlockStateProperties.POWER) : 0;
    }

    public static int correctPower(int extra) {
        return FillingExtra.power(extra) > 0 && !FillingExtra.powered(extra)
            ? FillingExtra.withPowered(extra, true) : extra;
    }

    /** 预写条目并执行原版写入；失败/中止且条目未被其他写入改变时回滚。 */
    public static boolean writeHost(Level level, BlockPos pos, BlockState newState, int entry,
                                    Function<BlockState, Boolean> write) {
        int previous = FillingExtras.set(level, pos, entry, FillingExtras.Notify.NONE);
        boolean success = write.apply(FillingHelper.withoutFillingAndWater(newState));
        if (!success && FillingExtras.get(level, pos) == entry) {
            FillingExtras.set(level, pos, previous, FillingExtras.Notify.NONE);
        } else if (success) {
            int corrected = correctPower(entry);
            if (corrected != entry && FillingExtras.get(level, pos) == entry) {
                // B8：异常输出在条目落表后走正常 diff 通知。
                FillingExtras.set(level, pos, corrected);
            }
        }
        return success;
    }

    /** B7：真实计划刻元件/线写进宿主格，不替换宿主，按凭空出现处理。 */
    public static boolean synthesize(Level level, BlockPos pos, BlockState host, FillingAbsorption.Cell cell) {
        if (cell.isRedstone()) {
            org.liquidphase.redstone.RedstoneBlocks.setRedstoneFilling(level, pos, host);
            return true;
        }
        if (!cell.isScheduledTickComponent()) {
            return false;
        }
        int extra = FillingExtra.scheduledTickComponent(FillingExtra.kind(cell.scheduledTick()), FillingExtra.facing(cell.scheduledTick()),
            FillingExtra.delay(cell.scheduledTick()), FillingExtra.subtractMode(cell.scheduledTick()), false);
        extra = FillingExtra.withLocked(extra, FillingExtra.locked(cell.scheduledTick()));
        FillingExtras.set(level, pos, extra, FillingExtras.Notify.WORLD);
        if (level instanceof ServerLevel serverLevel && ScheduledTickComponents.shouldTurnOnOnPlace(serverLevel, pos, host, extra)) {
            serverLevel.scheduleTick(pos, ScheduledTickComponents.tickKey(extra), 1);
        }
        return true;
    }
}
