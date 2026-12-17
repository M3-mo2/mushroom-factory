package com.m3mo2.mushroomfactory;

import com.m3mo2.mushroomfactory.client.ClientFarmBot;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.block.Blocks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.GameMode;

/**
 * The two ways the key can work, both driven through a real client and a real integrated server.
 *
 * <p><b>Mode 1 - the server has the mod.</b> A physical B press goes through the game's input system, becomes
 * {@code /mf toggle}, and the server flips the farm. Twice, to prove it toggles both ways.
 *
 * <p><b>Mode 2 - the server has no mod.</b> The client bot is allowed to drive the player with ordinary vanilla
 * interactions; a mushroom block two blocks away must disappear without any server-side code doing it.
 *
 * <p>Both live in one test on purpose: every world creation costs a full client startup under software GL, and the
 * first attempt with two separate tests timed out loading the world.
 *
 * <p>Server work always goes through {@code getServer().runOnServer}. Touching server state from the render thread
 * deadlocks the integrated server.
 *
 * <p>No step here assumes a packet lands on a particular tick. The CI runner is slow and software-rendered, so every
 * "has it happened yet" check is a bounded poll of the real server state rather than a fixed {@code waitTicks}: the
 * test is about the chain from key press to farm state, not about how many ticks the chain takes.
 */
public final class ControlChainTest implements FabricClientGameTest {
    private static final int KEY_B = 66;
    /** How long a key press may take to reach the server and come back as farm state. */
    private static final int PRESS_TIMEOUT_TICKS = 60;
    /** How long the client-only bot may take to break the block once it is running. */
    private static final int BOT_TIMEOUT_TICKS = 200;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getClientWorld().waitForChunksRender();

            // ---- Mode 1: the key sends the command the server understands
            assertFarm(world, false, "before any key press");

            context.getInput().pressKey(KEY_B);
            awaitFarm(context, world, true, "after the first B press");

            context.getInput().pressKey(KEY_B);
            awaitFarm(context, world, false, "after the second B press");

            MushroomFactory.LOG.info("[gametest] key press -> /mf toggle -> farm flipped on and off again");

            // ---- Mode 2: no server mod, so the client does the work itself
            BlockPos[] target = new BlockPos[1];

            try {
                world.getServer().runOnServer(server -> {
                    ServerPlayerEntity player = firstPlayer(server);
                    player.changeGameMode(GameMode.SURVIVAL);

                    target[0] = player.getBlockPos().add(2, 0, 0);
                    server.getOverworld().setBlockState(target[0], Blocks.BROWN_MUSHROOM_BLOCK.getDefaultState());
                });

                context.runOnClient(client -> ClientFarmBot.setRunning(true));
                awaitBlockBroken(context, world, target[0]);
            } finally {
                context.runOnClient(client -> ClientFarmBot.stop());
            }

            world.getServer().runOnServer(server -> {
                if (!server.getOverworld().getBlockState(target[0]).isAir()) {
                    throw new AssertionError("the client alone did not break the block at " + target[0]
                            + " (still " + server.getOverworld().getBlockState(target[0]) + ")");
                }
            });

            MushroomFactory.LOG.info("[gametest] client-only mode: the player broke the block with no server mod doing it");
        }
    }

    /** Ticks until the farm reports {@code expected}, then asserts it really got there. */
    private static void awaitFarm(ClientGameTestContext context, TestSingleplayerContext world, boolean expected,
            String when) {
        for (int i = 0; i < PRESS_TIMEOUT_TICKS; i++) {
            if (farmEnabled(world) == expected) {
                return;
            }

            context.waitTick();
        }

        assertFarm(world, expected, when + " (" + PRESS_TIMEOUT_TICKS + " ticks after the press)");
    }

    /** Ticks until the server no longer has a block at {@code pos}. */
    private static void awaitBlockBroken(ClientGameTestContext context, TestSingleplayerContext world, BlockPos pos) {
        for (int i = 0; i < BOT_TIMEOUT_TICKS; i++) {
            if (blockIsAir(world, pos)) {
                return;
            }

            context.waitTick();
        }
    }

    private static boolean farmEnabled(TestSingleplayerContext world) {
        return world.getServer().computeOnServer(server -> {
            ServerPlayerEntity player = firstPlayer(server);
            FarmState state = FarmManager.peek(player.getUuid());
            return state != null && state.enabled;
        });
    }

    private static boolean blockIsAir(TestSingleplayerContext world, BlockPos pos) {
        return world.getServer().computeOnServer(server -> server.getOverworld().getBlockState(pos).isAir());
    }

    private static void assertFarm(TestSingleplayerContext world, boolean expected, String when) {
        boolean actual = farmEnabled(world);

        if (actual != expected) {
            throw new AssertionError("farm enabled=" + actual + " " + when + ", expected " + expected);
        }
    }

    private static ServerPlayerEntity firstPlayer(MinecraftServer server) {
        if (server.getPlayerManager().getPlayerList().isEmpty()) {
            throw new AssertionError("no player on the integrated server");
        }

        return server.getPlayerManager().getPlayerList().get(0);
    }
}
