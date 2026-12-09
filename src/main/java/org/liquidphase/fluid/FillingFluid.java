package org.liquidphase.fluid;

import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.liquidphase.filling.Filling;

/**
 * 填充流体的基类：一种静态流体，留在所在格并保持原状。
 * <p>
 * 这是存储的对外出口视图，不承担写入。身份、参数和默认行为由子类声明；需要刻的填充
 * （冰融化、中继器粒子）由子类覆写对应方法或薄委托到现有行为类。
 * <p>
 * {@code isEmpty()} 按决策点 D13 的口径 A 保持原版默认（{@code false}）：填充算作“有填充”。
 * “是否有填充”请用 {@link FillingFluids#hasFilling}，“是否充水”请用
 * {@link FillingFluids#isWater}，不要用 {@code isEmpty} 代替。
 */
public abstract class FillingFluid extends Fluid {

    private final Filling filling;

    protected FillingFluid(Filling filling) {
        this.filling = filling;
    }

    /** {@return 该流体对应的存储类别；红石/计划刻元件流体返回 {@link Filling#NONE}} */
    public final Filling filling() {
        return this.filling;
    }

    @Override
    public Item getBucket() {
        // 只有水和熔岩有桶形态；固体/红石/计划刻元件填充不能靠桶收。
        return Items.AIR;
    }

    @Override
    protected boolean canBeReplacedWith(FluidState state, BlockGetter level, BlockPos pos, Fluid other,
                                        Direction direction) {
        // 填充流体声明挡住任何想来替换它的流体；真正的写入门控在 FillingHelper。
        return false;
    }

    @Override
    protected Vec3 getFlow(BlockGetter level, BlockPos pos, FluidState state) {
        return Vec3.ZERO;
    }

    @Override
    public int getTickDelay(LevelReader level) {
        return 5;
    }

    @Override
    protected float getExplosionResistance() {
        return 0.0F;
    }

    @Override
    public float getHeight(FluidState state, BlockGetter level, BlockPos pos) {
        return this.height(state);
    }

    @Override
    public float getOwnHeight(FluidState state) {
        return this.height(state);
    }

    /** {@return 独立放置时的碰撞箱最高处（决策点 D10）} */
    protected float height(FluidState state) {
        return 1.0F;
    }

    @Override
    protected BlockState createLegacyBlock(FluidState state) {
        return FillingFluids.materializedFromFluid(state);
    }

    @Override
    public boolean isSource(FluidState state) {
        // 填充相是一个整体单位：一格里要么是完整的一份，要么是空的（D10）。
        return true;
    }

    @Override
    public int getAmount(FluidState state) {
        return 8;
    }

    @Override
    public VoxelShape getShape(FluidState state, BlockGetter level, BlockPos pos) {
        // 空形状：实体与填充之间只有宿主自己的碰撞，流体射线也不会命中填充。
        return Shapes.empty();
    }

    @Override
    public Optional<SoundEvent> getPickupSound() {
        return Optional.empty();
    }

    /** {@return 该填充被水冲落时是否弹出物品（目前只有红石与计划刻元件）} */
    public boolean isWashable() {
        return false;
    }

    /** {@return 该填充的“弹出物品”形态；无物品返回 {@code Items.AIR}} */
    public Item itemForm() {
        return Items.AIR;
    }

    //? if 1.21.10 || 1.21.11 || 26.3 {
    @Override
    public net.minecraft.world.phys.AABB getAABB(FluidState state, BlockGetter level, BlockPos pos) {
        // D13-A 下 isEmpty()==false，原版默认会按 getHeight 造碰撞盒；填充不参与实体流体检测。
        return null;
    }
    //?}
}