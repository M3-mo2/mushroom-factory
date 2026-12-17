package com.m3mo2.mushroomfactory.client;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;

/**
 * Drives the player the way a human would, so the farm runs on a server that knows nothing about this mod.
 *
 * <p>Everything here goes through the ordinary client interaction path: it turns the camera toward the block,
 * swings the arm and lets {@code ClientPlayerInteractionManager} build the vanilla attack/use packets. The server
 * only ever sees a player looking at a block and hitting it - no custom payloads, no server-side hooks.
 *
 * <p>Consequences worth knowing: it obeys the vanilla block reach (about 4.5 blocks, so the player has to stand in
 * the farm), it refuses to act through a GUI, and it cannot repair the axe - an anvil is a vanilla block, not
 * something a client can fake. Server-side anti-cheat that inspects rotation speed or click timing can and will
 * react to it; that is a property of the server, not something a client mod can decide.
 */
public final class ClientFarmBot {
    private static final int USE_PAUSE_TICKS = 4;

    private static boolean running;
    private static BlockPos breaking;
    private static Direction breakingSide = Direction.UP;
    private static int usePause;

    private ClientFarmBot() {
    }

    public static boolean isRunning() {
        return running;
    }

    /** Test hook and future config entry point; the keybind calls {@link #toggle}. */
    public static void setRunning(boolean value) {
        running = value;
        breaking = null;
        usePause = 0;
    }

    public static void stop() {
        running = false;
        breaking = null;
        usePause = 0;
    }

    public static void toggle(ClientPlayerEntity player) {
        running = !running;
        breaking = null;
        usePause = 0;
        player.sendMessage(Text.literal(running
                ? "[Mushroom Factory] client-side farm ON - this server has no mod, so the player does the work"
                : "[Mushroom Factory] client-side farm OFF"), true);
    }

    /** Called once per client tick from the key handler. */
    public static void tick(MinecraftClient client) {
        if (!running) {
            return;
        }

        ClientPlayerEntity player = client.player;
        ClientWorld world = client.world;

        if (player == null || world == null || client.interactionManager == null) {
            stop();
            return;
        }

        // Never click through a screen: the server would see a use packet it did not expect.
        if (client.currentScreen != null || player.isSpectator() || player.isDead()) {
            return;
        }

        double reach = player.getBlockInteractionRange();

        if (breaking != null) {
            if (stillBreakable(world, breaking) && withinReach(player, breaking, reach) && canSee(player, breaking)) {
                face(player, breaking);
                client.interactionManager.updateBlockBreakingProgress(breaking, breakingSide);
                player.swingHand(Hand.MAIN_HAND);
                return;
            }

            breaking = null;
        }

        if (usePause > 0) {
            usePause--;
            return;
        }

        BlockPos harvest = find(player, world, reach, ClientFarmBot::isMushroomPart);
        if (harvest != null) {
            breaking = harvest;
            breakingSide = Direction.UP;
            face(player, harvest);
            client.interactionManager.attackBlock(harvest, breakingSide);
            player.swingHand(Hand.MAIN_HAND);
            return;
        }

        if (hasItem(player, Items.BROWN_MUSHROOM)) {
            BlockPos site = find(player, world, reach, ClientFarmBot::isPlantSite);
            if (site != null && useOn(client, player, site, Direction.UP)) {
                usePause = USE_PAUSE_TICKS;
                return;
            }
        }

        if (hasItem(player, Items.BONE_MEAL)) {
            BlockPos small = find(player, world, reach, ClientFarmBot::isSmallMushroom);
            if (small != null && useOn(client, player, small, Direction.UP)) {
                usePause = USE_PAUSE_TICKS;
            }
        }
    }

    // ---------------------------------------------------------------- finding work

    private static BlockPos find(ClientPlayerEntity player, ClientWorld world, double reach, Matcher matcher) {
        BlockPos origin = player.getBlockPos();
        int radius = (int) Math.ceil(reach);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -radius, -radius), origin.add(radius, radius, radius))) {
            if (!matcher.matches(world.getBlockState(pos))) {
                continue;
            }

            double distance = pos.getSquaredDistance(player.getEntityPos());
            if (distance > reach * reach || distance >= bestDistance || !canSee(player, pos)) {
                continue;
            }

            best = pos.toImmutable();
            bestDistance = distance;
        }

        return best;
    }

    private static boolean canSee(ClientPlayerEntity player, BlockPos pos) {
        if (player.getEntityWorld() instanceof ClientWorld world) {
            HitResult hit = world.raycast(new RaycastContext(player.getEyePos(), Vec3d.ofCenter(pos),
                    RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
            return hit.getType() == HitResult.Type.BLOCK
                    && hit instanceof BlockHitResult block && block.getBlockPos().equals(pos);
        }

        return false;
    }

    private static boolean isMushroomPart(BlockState state) {
        return state.isOf(Blocks.BROWN_MUSHROOM_BLOCK) || state.isOf(Blocks.MUSHROOM_STEM);
    }

    private static boolean isSmallMushroom(BlockState state) {
        return state.isOf(Blocks.BROWN_MUSHROOM);
    }

    private static boolean isPlantSite(BlockState state) {
        return state.isOf(Blocks.DIRT) || state.isOf(Blocks.GRASS_BLOCK)
                || state.isOf(Blocks.PODZOL) || state.isOf(Blocks.COARSE_DIRT) || state.isOf(Blocks.ROOTED_DIRT);
    }

    private static boolean stillBreakable(ClientWorld world, BlockPos pos) {
        return !world.getBlockState(pos).isAir();
    }

    private static boolean withinReach(ClientPlayerEntity player, BlockPos pos, double reach) {
        return pos.getSquaredDistance(player.getEntityPos()) <= reach * reach;
    }

    // ---------------------------------------------------------------- acting

    private static boolean useOn(MinecraftClient client, ClientPlayerEntity player, BlockPos pos, Direction side) {
        if (!selectItemFor(player, pos, client)) {
            return false;
        }

        face(player, pos);

        Vec3d hit = Vec3d.ofCenter(pos).add(side.getOffsetX() * 0.5, side.getOffsetY() * 0.5, side.getOffsetZ() * 0.5);
        BlockHitResult result = new BlockHitResult(hit, side, pos, false);

        return client.interactionManager != null
                && client.interactionManager.interactBlock(player, Hand.MAIN_HAND, result).isAccepted();
    }

    /** Picks the slot the block needs and tells the server, exactly like a player pressing a hotbar key. */
    private static boolean selectItemFor(ClientPlayerEntity player, BlockPos pos, MinecraftClient client) {
        net.minecraft.item.Item wantedItem = isPlantSite(client.world.getBlockState(pos))
                ? Items.BROWN_MUSHROOM : Items.BONE_MEAL;
        int wanted = findSlot(player, wantedItem);

        if (wanted < 0) {
            return false;
        }

        var inventory = player.getInventory();
        if (wanted < 9) {
            if (inventory.getSelectedSlot() != wanted) {
                inventory.setSelectedSlot(wanted);
                if (player.networkHandler != null) {
                    player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(wanted));
                }
            }
        } else if (client.interactionManager != null) {
            // Same thing vanilla does when you press a number key over an inventory slot.
            client.interactionManager.clickSlot(player.playerScreenHandler.syncId, wanted,
                    inventory.getSelectedSlot(), net.minecraft.screen.slot.SlotActionType.SWAP, player);
        }

        return true;
    }

    private static int findSlot(ClientPlayerEntity player, net.minecraft.item.Item item) {
        var inventory = player.getInventory();

        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getStack(slot).isOf(item)) {
                return slot;
            }
        }

        return -1;
    }

    private static boolean hasItem(ClientPlayerEntity player, net.minecraft.item.Item item) {
        var inventory = player.getInventory();

        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getStack(slot).isOf(item)) {
                return true;
            }
        }

        return false;
    }

    private static void face(ClientPlayerEntity player, BlockPos pos) {
        Vec3d eye = player.getEyePos();
        Vec3d center = Vec3d.ofCenter(pos);
        double dx = center.x - eye.x;
        double dy = center.y - eye.y;
        double dz = center.z - eye.z;
        double flat = Math.sqrt(dx * dx + dz * dz);

        player.setYaw((float) (MathHelper.atan2(dz, dx) * 180.0 / Math.PI) - 90.0f);
        player.setPitch((float) -(Math.atan2(dy, flat) * 180.0 / Math.PI));
    }

    @FunctionalInterface
    private interface Matcher {
        boolean matches(BlockState state);
    }
}
