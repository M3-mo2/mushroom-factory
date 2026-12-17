package com.m3mo2.mushroomfactory.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One key, one command. The client sends {@code /mf toggle} instead of a custom packet: it works with any server
 * that has the mod, it survives command-permission checks the server already understands, and there is no packet
 * surface to keep in sync between client and server versions.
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

                    // The farm itself runs on whichever server owns the world. In single player that is this very
                    // client's integrated server, so the jar alone is enough; on a remote server without the mod the
                    // command would not exist, and saying so beats an "unknown command" in chat.
                    if (handler.getCommandDispatcher() == null || handler.getCommandDispatcher().getRoot().getChild("mf") == null) {
                        client.player.sendMessage(Text.literal("[Mushroom Factory] this world has no farm to toggle - "
                                + "the mod is not installed on the server"), true);
                        continue;
                    }

                    handler.sendChatCommand("mf toggle");
                }
            });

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
