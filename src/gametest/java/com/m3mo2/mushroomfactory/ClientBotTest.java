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
 * Proves the no-mod-on-the-server mode: the client alone has to turn, swing and break, using only the ordinary
 * interactions a vanilla client sends.
 *
 * <p>The test flips the bot on, places a mushroom block two blocks away in the integrated server's world and waits.
 * If the block disappears, those packets really did the work.
 *
 * <p>Server work goes through {@code getServer().runOnServer}, never through the client thread: touching server
 * state from the render thread deadlocks the integrated server, which is exactly what happened the first time.
 */
public final class ClientBotTest implements FabricClientGameTest {
    private static final int WAIT_TICKS = 140;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getClientWorld().waitForChunksRender();

            BlockPos[] target = new BlockPos[1];

            try {
                world.getServer().runOnServer(server -> {
                    ServerPlayerEntity player = firstPlayer(server);
                    player.changeGameMode(GameMode.SURVIVAL);

                    target[0] = player.getBlockPos().add(2, 0, 0);
                    server.getOverworld().setBlockState(target[0], Blocks.BROWN_MUSHROOM_BLOCK.getDefaultState());

                    if (!server.getOverworld().getBlockState(target[0]).isOf(Blocks.BROWN_MUSHROOM_BLOCK)) {
                        throw new AssertionError("the test block was not placed at " + target[0]);
                    }
                });

                context.runOnClient(client -> ClientFarmBot.setRunning(true));
                context.waitTicks(WAIT_TICKS);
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

    private static ServerPlayerEntity firstPlayer(MinecraftServer server) {
        if (server.getPlayerManager().getPlayerList().isEmpty()) {
            throw new AssertionError("no player on the integrated server");
        }

        return server.getPlayerManager().getPlayerList().get(0);
    }
}
