package org.liquidphase.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.liquidphase.filling.FillingCapable;
import org.liquidphase.filling.FillingHelper;
import org.liquidphase.fluid.FillingFluids;

/**
 * {@code /liquidphase get|set|clear}：仅服务端、权限等级 2。
 * <p>
 * 参数用填充流体状态的字符串写法（{@code namespace:path[prop=value,...]}），
 * 与 F3、日志、自检共用同一套 {@link FillingFluids#describe}/{@link FillingFluids#parse}。
 */
public final class FillingCommand {

    private static final DynamicCommandExceptionType ERROR_PARSE =
        new DynamicCommandExceptionType(value -> Component.literal("无效的填充流体状态: " + value));
    private static final DynamicCommandExceptionType ERROR_NOT_HOST =
        new DynamicCommandExceptionType(value -> Component.literal("该格不是相容宿主: " + value));
    private static final DynamicCommandExceptionType ERROR_REJECTED =
        new DynamicCommandExceptionType(value -> Component.literal("宿主拒绝该填充: " + value));

    private static final List<String> FLUID_IDS = List.of(
        "minecraft:water", "minecraft:lava",
        "liquidphase:obsidian", "liquidphase:ice", "liquidphase:frosted_ice",
        "liquidphase:redstone", "liquidphase:repeater", "liquidphase:comparator",
        "liquidphase:observer");

    private FillingCommand() {
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) ->
            register(dispatcher));
    }

    private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("liquidphase")
            //? if 1.21.11 || 26.3 {
            .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
            //?} else {
            /*.requires(source -> source.hasPermission(2))
             *///?}
            .then(Commands.literal("get")
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .executes(context -> get(context.getSource(),
                        BlockPosArgument.getLoadedBlockPos(context, "pos")))))
            .then(Commands.literal("set")
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .then(Commands.argument("filling", StringArgumentType.greedyString())
                        .suggests((context, builder) -> {
                            for (String id : FLUID_IDS) {
                                builder.suggest(id);
                            }
                            return builder.buildFuture();
                        })
                        .executes(context -> set(context.getSource(),
                            BlockPosArgument.getLoadedBlockPos(context, "pos"),
                            StringArgumentType.getString(context, "filling"))))))
            .then(Commands.literal("clear")
                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                    .executes(context -> clear(context.getSource(),
                        BlockPosArgument.getLoadedBlockPos(context, "pos"))))));
    }

    private static int get(CommandSourceStack source, BlockPos pos) {
        ServerLevel level = source.getLevel();
        FluidState state = FillingFluids.stateAt(level, pos);
        success(source, FillingFluids.describe(state));
        return 1;
    }

    private static int set(CommandSourceStack source, BlockPos pos, String text) throws CommandSyntaxException {
        ServerLevel level = source.getLevel();
        BlockState host = level.getBlockState(pos);
        if (!(host.getBlock() instanceof FillingCapable) && !FillingHelper.hasFillingProperty(host)) {
            throw ERROR_NOT_HOST.create(pos.toShortString());
        }
        FluidState fluid;
        try {
            fluid = FillingFluids.parse(text);
        } catch (IllegalArgumentException e) {
            throw ERROR_PARSE.create(e.getMessage());
        }
        if (!FillingHelper.writeFluidState(level, pos, level.getBlockState(pos), fluid)) {
            throw ERROR_REJECTED.create(text);
        }
        success(source, "set " + pos.toShortString() + " -> " + FillingFluids.describe(FillingFluids.stateAt(level, pos)));
        return 1;
    }

    private static int clear(CommandSourceStack source, BlockPos pos) throws CommandSyntaxException {
        ServerLevel level = source.getLevel();
        BlockState host = level.getBlockState(pos);
        if (!(host.getBlock() instanceof FillingCapable) && !FillingHelper.hasFillingProperty(host)) {
            throw ERROR_NOT_HOST.create(pos.toShortString());
        }
        FillingHelper.clearFilling(level, pos, host);
        success(source, "cleared " + pos.toShortString());
        return 1;
    }

    private static void success(CommandSourceStack source, String message) {
        //? if 1.19.4 {
        /*source.sendSuccess(Component.literal(message), false);
         *///?} else {
        source.sendSuccess(() -> Component.literal(message), false);
        //?}
    }
}