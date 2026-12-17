package com.m3mo2.mushroomfactory;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;

/** {@code /mf ...} - the same switches the keybind drives, plus the numbers behind them. */
final class FarmCommand {
    private FarmCommand() {
    }

    static void register(CommandDispatcher<ServerCommandSource> dispatcher) {
        dispatcher.register(CommandManager.literal("mf")
                .then(CommandManager.literal("toggle").executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                    FarmState state = FarmManager.state(player);
                    state.enabled = !state.enabled;
                    ctx.getSource().sendFeedback(() -> status(state), false);
                    return 1;
                }))
                .then(CommandManager.literal("on").executes(ctx -> set(ctx.getSource(), true)))
                .then(CommandManager.literal("off").executes(ctx -> set(ctx.getSource(), false)))
                .then(CommandManager.literal("status").executes(ctx -> {
                    ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                    ctx.getSource().sendFeedback(() -> status(FarmManager.state(player)), false);
                    return 1;
                }))
                .then(CommandManager.literal("radius")
                        .then(CommandManager.argument("blocks", IntegerArgumentType.integer(2, 16)).executes(ctx -> {
                            ServerPlayerEntity player = ctx.getSource().getPlayerOrThrow();
                            FarmState state = FarmManager.state(player);
                            state.radius = IntegerArgumentType.getInteger(ctx, "blocks");
                            ctx.getSource().sendFeedback(() -> Text.literal("[Farm] radius " + state.radius + " blocks"), false);
                            return 1;
                        })))
                .then(CommandManager.literal("repair")
                        .then(CommandManager.literal("on").executes(ctx -> flip(ctx.getSource(), true)))
                        .then(CommandManager.literal("off").executes(ctx -> flip(ctx.getSource(), false))))
                .then(CommandManager.literal("deposit")
                        .then(CommandManager.literal("on").executes(ctx -> dep(ctx.getSource(), true)))
                        .then(CommandManager.literal("off").executes(ctx -> dep(ctx.getSource(), false))))
                .then(CommandManager.literal("help").executes(ctx -> {
                    ctx.getSource().sendFeedback(() -> Text.literal(
                            "§6Mushroom Factory§r - /mf toggle (or the key), /mf radius <2-16>, /mf repair on|off, /mf deposit on|off"), false);
                    return 1;
                })));
    }

    private static int set(ServerCommandSource source, boolean enabled) throws CommandSyntaxException {
        FarmState state = FarmManager.state(source.getPlayerOrThrow());
        state.enabled = enabled;
        source.sendFeedback(() -> status(state), false);
        return 1;
    }

    private static int flip(ServerCommandSource source, boolean on) throws CommandSyntaxException {
        FarmState state = FarmManager.state(source.getPlayerOrThrow());
        state.autoRepair = on;
        source.sendFeedback(() -> status(state), false);
        return 1;
    }

    private static int dep(ServerCommandSource source, boolean on) throws CommandSyntaxException {
        FarmState state = FarmManager.state(source.getPlayerOrThrow());
        state.autoDeposit = on;
        source.sendFeedback(() -> status(state), false);
        return 1;
    }

    private static Text status(FarmState state) {
        return Text.literal("[Farm] " + (state.enabled ? "§aON" : "§cOFF")
                + "§r radius=" + state.radius
                + " repair=" + (state.autoRepair ? "on" : "off")
                + " deposit=" + (state.autoDeposit ? "on" : "off")
                + " plants=" + state.targetPlants);
    }
}
