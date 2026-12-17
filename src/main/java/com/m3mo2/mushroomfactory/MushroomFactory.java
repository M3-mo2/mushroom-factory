package com.m3mo2.mushroomfactory;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One key, one farm: plant brown mushrooms, bone-meal them into huge mushrooms, harvest the blocks, store the
 * loot in a chest next to the player and keep the axe alive with experience.
 *
 * <p>Everything runs on the server. The client only sends {@code /mf toggle}, so a vanilla-clean friend can run
 * the mod too, and a server owner can leave it installed without giving the client any packet surface.
 */
public final class MushroomFactory implements ModInitializer {
    public static final String MOD_ID = "mushroomfactory";
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        try {
            CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                    FarmCommand.register(dispatcher));
            ServerTickEvents.END_SERVER_TICK.register(FarmManager::tickAll);

            // A player who leaves takes their farm state with them; otherwise the map grows for the process lifetime.
            ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> FarmManager.forget(handler.player.getUuid()));
            LOG.info("[MushroomFactory] loaded - key bound to /mf toggle, command: /mf help");
        } catch (Throwable t) {
            // An exception escaping this method stops the whole game loading, not just the mod.
            LOG.error("[MushroomFactory] failed to initialise; the mod stays inert", t);
        }
    }
}
