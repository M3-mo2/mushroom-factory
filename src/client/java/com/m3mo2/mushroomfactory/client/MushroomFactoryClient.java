package com.m3mo2.mushroomfactory.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One key, two ways of working.
 *
 * <p>If the server has the mod, the key sends {@code /mf toggle} and the server runs the farm itself - cheaper,
 * exact, and able to repair the axe.
 *
 * <p>If the server has no mod (any vanilla or plugin server), the client runs {@link ClientFarmBot} instead: it
 * turns the camera, swings and right-clicks through the ordinary interaction path, so the server only ever sees a
 * player looking at blocks and hitting them.
 */
public final class MushroomFactoryClient implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("mushroomfactory/client");

    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        try {
            toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                    "key.mushroomfactory.toggle",
                    InputUtil.Type.KEYSYM,
                    GLFW.GLFW_KEY_B,
                    KeyBinding.Category.MISC));

            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                while (toggleKey.wasPressed()) {
                    if (client.player == null || client.currentScreen != null) continue;

                    ClientPlayNetworkHandler handler = client.player.networkHandler;
                    boolean serverHasMod = handler.getCommandDispatcher() != null
                            && handler.getCommandDispatcher().getRoot().getChild("mf") != null;

                    if (serverHasMod) {
                        // The server runs the farm itself: cheaper, exact, and it can repair the axe.
                        handler.sendChatCommand("mf toggle");
                    } else {
                        // No mod on the server: drive this player through ordinary vanilla interactions instead.
                        ClientFarmBot.toggle(client.player);
                    }
                }
            });

            // The client-side bot needs a tick of its own; it is inert unless it has been switched on.
            ClientTickEvents.END_CLIENT_TICK.register(ClientFarmBot::tick);

            LOG.info("[MushroomFactory] key bound: B (rebindable under Controls > Misc)");
        } catch (Throwable t) {
            LOG.error("[MushroomFactory] client wiring failed; the /mf command still works", t);
        }
    }

    /** Used by the keybinding's own tooltip line in the Controls screen. */
    public static KeyBinding key() {
        return toggleKey;
    }

    @SuppressWarnings("unused")
    private static MinecraftClient client() {
        return MinecraftClient.getInstance();
    }
}
