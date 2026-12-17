package com.m3mo2.mushroomfactory;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/**
 * The full control chain, exercised the way a player does it: a real client, a real integrated server, and the
 * physical B key routed through the game's own input system.
 *
 * <p>B press -> {@code KeyBinding.wasPressed()} -> {@code /mf toggle} -> the command runs on the server -> the
 * player's farm flips. If any link in that chain breaks, this test fails.
 *
 * <p>The key is pressed by code (66 = GLFW_KEY_B) rather than through the keybinding object, because this source set
 * is the server-side game test set and has no client classes on its classpath.
 */
public final class ToggleKeyClientTest implements FabricClientGameTest {
    private static final int KEY_B = 66;

    @Override
    public void runTest(ClientGameTestContext context) {
        try (TestSingleplayerContext world = context.worldBuilder().create()) {
            world.getClientWorld().waitForChunksRender();

            context.runOnClient(client -> assertFarm(client.getServer(), false, "before any key press"));

            context.getInput().pressKey(KEY_B);
            context.waitTicks(6);
            context.runOnClient(client -> assertFarm(client.getServer(), true, "after the first B press"));

            context.getInput().pressKey(KEY_B);
            context.waitTicks(6);
            context.runOnClient(client -> assertFarm(client.getServer(), false, "after the second B press"));

            MushroomFactory.LOG.info("[gametest] B press -> /mf toggle -> farm flipped on and off again");
        }
    }

    private static void assertFarm(MinecraftServer server, boolean expected, String when) {
        if (server.getPlayerManager().getPlayerList().isEmpty()) {
            throw new AssertionError("no player on the server " + when);
        }

        ServerPlayerEntity player = server.getPlayerManager().getPlayerList().get(0);
        FarmState state = FarmManager.peek(player.getUuid());
        boolean actual = state != null && state.enabled;

        if (actual != expected) {
            throw new AssertionError("farm enabled=" + actual + " " + when + ", expected " + expected);
        }
    }
}
