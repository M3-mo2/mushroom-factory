package com.m3mo2.mushroomfactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;

/** Owns one {@link FarmState} per player and drives the worker once every few ticks. */
public final class FarmManager {
    /** The worker runs four times a second: fast enough to look alive, slow enough to stay cheap on a server. */
    private static final int INTERVAL_TICKS = 5;

    private static final Map<UUID, FarmState> STATES = new HashMap<>();

    private FarmManager() {
    }

    public static FarmState state(ServerPlayerEntity player) {
        return STATES.computeIfAbsent(player.getUuid(), FarmState::new);
    }

    public static FarmState peek(UUID id) {
        return STATES.get(id);
    }

    public static void forget(UUID id) {
        STATES.remove(id);
    }

    public static void tickAll(MinecraftServer server) {
        if (server.getTicks() % INTERVAL_TICKS != 0) return;

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            FarmState state = STATES.get(player.getUuid());
            if (state == null || !state.enabled) continue;

            try {
                FarmWorker.step(player, state, server.getTicks());
            } catch (Exception t) {
                // One broken action must never take the server tick down, and it must say so once.
                state.enabled = false;
                MushroomFactory.LOG.error("[MushroomFactory] farm stopped for {} after a failure", player.getName().getString(), t);
                player.sendMessage(net.minecraft.text.Text.literal("[MushroomFactory] stopped after an error - see the server log"), true);
            }
        }
    }
}
