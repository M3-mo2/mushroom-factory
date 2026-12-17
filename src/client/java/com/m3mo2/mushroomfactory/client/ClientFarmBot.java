package com.m3mo2.mushroomfactory.client;

import java.util.OptionalInt;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.AxeItem;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.UpdateSelectedSlotC2SPacket;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.screen.AnvilScreenHandler;
import net.minecraft.screen.GenericContainerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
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
 * <p>The same is true of the two "housekeeping" jobs: a chest is opened by right-clicking it and the stacks are
 * shift-clicked into it, and an anvil is opened by right-clicking it and filled/emptied with shift-clicks. Those are
 * plain {@code ClickSlotC2SPacket}s against the container's own sync id, which is exactly what a player's clicks
 * produce. Walking is simulated by setting the player's horizontal velocity toward the target each tick - the vanilla
 * client then moves (with collision) and reports its position, so the server sees an ordinary walking player, never a
 * teleport.
 *
 * <p>Consequences worth knowing: it obeys the vanilla block reach (about 4.5 blocks, so the player has to stand in
 * the farm or next to the chest/anvil), it refuses to act through a GUI it did not open, and it gives up quietly when
 * a straight-line walk stops making progress.
 */
public final class ClientFarmBot {
    private static final int USE_PAUSE_TICKS = 4;

    /** Off switches; both features are on by default and can be flipped independently of {@link #running}. */
    public static boolean depositEnabled = true;
    public static boolean anvilRepairEnabled = true;

    private static final int CHEST_SEARCH_RANGE = 6;
    private static final int ANVIL_SEARCH_RANGE = 4;
    private static final double WALK_ARRIVE_DISTANCE = 2.5;
    private static final double WALK_SPEED = 0.13;
    private static final int WALK_TIMEOUT_TICKS = 120;
    private static final int WALK_STALL_TICKS = 25;
    private static final int SCREEN_TIMEOUT_TICKS = 40;
    private static final int CLICK_INTERVAL_TICKS = 2;
    private static final int SLOT_TIMEOUT_TICKS = 20;
    private static final int DEPOSIT_COOLDOWN_TICKS = 200;
    private static final int ANVIL_COOLDOWN_TICKS = 100;
    private static final int BONE_MEAL_FLOOR = 4;
    private static final float AXE_DAMAGE_FRACTION = 0.25f;

    private static boolean running;
    private static BlockPos breaking;
    private static Direction breakingSide = Direction.UP;
    private static int usePause;

    // ---------------------------------------------------------------- task state

    private static Phase phase = Phase.IDLE;
    private static Phase walkGoal = Phase.IDLE;
    private static BlockPos station;
    private static int phaseTicks;
    private static double lastWalkDistance = Double.MAX_VALUE;
    private static int stalledTicks;
    private static int depositCooldown;
    private static int anvilCooldown;
    private static int scanIndex;
    private static int axeSlotHint = -1;
    private static int materialSlotHint = -1;
    private static Item axeItemBefore;
    private static int axeDamageTotalBefore = -1;
    private static boolean anvilFailureLogged;

    private ClientFarmBot() {
    }

    public static boolean isRunning() {
        return running;
    }

    /** Test hook and future config entry point; the keybind calls {@link #toggle}. */
    public static void setRunning(boolean value) {
        running = value;
        resetTask();
        depositCooldown = 0;
        anvilCooldown = 0;
        anvilFailureLogged = false;
    }

    public static void stop() {
        running = false;
        resetTask();
    }

    public static void toggle(ClientPlayerEntity player) {
        running = !running;
        resetTask();
        depositCooldown = 0;
        anvilCooldown = 0;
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

        if (player.isSpectator() || player.isDead()) {
            return;
        }

        if (depositCooldown > 0) {
            depositCooldown--;
        }

        if (anvilCooldown > 0) {
            anvilCooldown--;
        }

        // A container we opened is handled first; it is expected to be on screen until we close it.
        if (phase != Phase.IDLE) {
            try {
                step(client, player, world);
            } catch (RuntimeException exception) {
                // Never let a half-finished chest/anvil trip take the game down with it.
                closeScreen(player);
                resetTask();
                depositCooldown = DEPOSIT_COOLDOWN_TICKS;
                anvilCooldown = ANVIL_COOLDOWN_TICKS;
            }

            return;
        }

        // Never click through somebody else's screen: the server would see a use packet it did not expect.
        if (client.currentScreen != null) {
            return;
        }

        if (depositEnabled && depositCooldown == 0 && needsDeposit(player) && hasDepositable(player)
                && startDeposit(client, player, world)) {
            return;
        }

        if (anvilRepairEnabled && anvilCooldown == 0 && startAnvil(client, player, world)) {
            return;
        }

        farm(client, player, world);
    }

    // ---------------------------------------------------------------- farm work

    private static void farm(MinecraftClient client, ClientPlayerEntity player, ClientWorld world) {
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

    // ---------------------------------------------------------------- deposit

    /** No brown mushrooms to plant and almost no bone meal left: the useful thing is to empty the inventory. */
    private static boolean needsDeposit(ClientPlayerEntity player) {
        return !hasItem(player, Items.BROWN_MUSHROOM) && count(player, Items.BONE_MEAL) < BONE_MEAL_FLOOR;
    }

    private static boolean startDeposit(MinecraftClient client, ClientPlayerEntity player, ClientWorld world) {
        BlockPos chest = nearest(player, world, CHEST_SEARCH_RANGE, state -> state.isOf(Blocks.CHEST));

        if (chest == null) {
            return false;
        }

        freeHand(player);
        beginWalk(Phase.CHEST_OPEN, chest);
        return true;
    }

    /**
     * Puts an empty (or at least unplaceable) item in the player's hand before a container click, so the right-click
     * cannot turn into "place a mushroom block next to the chest" instead of "open the chest".
     */
    private static void freeHand(ClientPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();

        if (!(inventory.getStack(selected).getItem() instanceof BlockItem)) {
            return;
        }

        int empty = -1;
        int plain = -1;

        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getStack(slot);

            if (stack.isEmpty()) {
                empty = slot;
                break;
            }

            if (plain < 0 && !(stack.getItem() instanceof BlockItem)) {
                plain = slot;
            }
        }

        int target = empty >= 0 ? empty : plain;

        if (target >= 0 && target != selected) {
            inventory.setSelectedSlot(target);

            if (player.networkHandler != null) {
                player.networkHandler.sendPacket(new UpdateSelectedSlotC2SPacket(target));
            }
        }
    }

    private static void stepChestOpen(MinecraftClient client, ClientPlayerEntity player) {
        if (phaseTicks == 0) {
            phaseTicks = 1;

            if (!interact(client, player, station)) {
                giveUp(DEPOSIT_COOLDOWN_TICKS);
            }

            return;
        }

        phaseTicks++;

        ScreenHandler handler = currentHandler(client);

        if (handler instanceof GenericContainerScreenHandler) {
            phase = Phase.CHEST_MOVE;
            phaseTicks = 0;
            scanIndex = 0;
            return;
        }

        if (handler != null) {
            // Some other container answered - not ours to use.
            closeScreen(player);
            giveUp(DEPOSIT_COOLDOWN_TICKS);
            return;
        }

        if (phaseTicks > SCREEN_TIMEOUT_TICKS) {
            giveUp(DEPOSIT_COOLDOWN_TICKS);
        }
    }

    private static void stepChestMove(MinecraftClient client, ClientPlayerEntity player) {
        ScreenHandler handler = currentHandler(client);

        if (!(handler instanceof GenericContainerScreenHandler)) {
            // Screen vanished (server closed it, player pressed escape, chunk unloaded).
            resetTask();
            depositCooldown = DEPOSIT_COOLDOWN_TICKS;
            return;
        }

        // One shift-click every other tick; the server has to answer before the next one lands.
        if (phaseTicks++ % CLICK_INTERVAL_TICKS != 0) {
            return;
        }

        int slot = nextDepositSlot(player, handler, scanIndex);

        if (slot < 0) {
            phase = Phase.CHEST_CLOSE;
            phaseTicks = 0;
            return;
        }

        scanIndex = slot + 1;
        client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, player);
    }

    private static void stepChestClose(ClientPlayerEntity player) {
        closeScreen(player);
        resetTask();
        depositCooldown = DEPOSIT_COOLDOWN_TICKS;
    }

    /**
     * Finds the next player-inventory slot whose stack belongs in the chest, skipping the stack in the player's hand.
     *
     * @param from first handler slot index to look at, so a run of clicks marches forward instead of re-clicking
     */
    private static int nextDepositSlot(ClientPlayerEntity player, ScreenHandler handler, int from) {
        PlayerInventory inventory = player.getInventory();

        for (int index = from; index < handler.slots.size(); index++) {
            Slot slot = handler.slots.get(index);

            if (slot.inventory != inventory) {
                continue;
            }

            // The hotbar slot the player is holding is off limits, whatever it contains.
            if (slot.getIndex() == inventory.getSelectedSlot()) {
                continue;
            }

            if (isDepositable(slot.getStack())) {
                return index;
            }
        }

        return -1;
    }

    private static boolean isDepositable(ItemStack stack) {
        return stack.isOf(Items.BROWN_MUSHROOM) || stack.isOf(Items.RED_MUSHROOM)
                || stack.isOf(Items.BROWN_MUSHROOM_BLOCK) || stack.isOf(Items.MUSHROOM_STEM);
    }

    private static boolean hasDepositable(ClientPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();

        for (int slot = 0; slot < 36; slot++) {
            if (isDepositable(inventory.getStack(slot))) {
                return true;
            }
        }

        return false;
    }

    // ---------------------------------------------------------------- anvil repair

    private static boolean startAnvil(MinecraftClient client, ClientPlayerEntity player, ClientWorld world) {
        int axeSlot = findDamagedAxe(player);

        if (axeSlot < 0 || player.experienceLevel < 1) {
            return false;
        }

        int materialSlot = findRepairMaterial(player, player.getInventory().getStack(axeSlot));

        if (materialSlot < 0) {
            return false;
        }

        BlockPos anvil = nearest(player, world, ANVIL_SEARCH_RANGE, state -> state.isIn(BlockTags.ANVIL));

        if (anvil == null) {
            return false;
        }

        ItemStack axe = player.getInventory().getStack(axeSlot);
        axeSlotHint = axeSlot;
        materialSlotHint = materialSlot;
        axeItemBefore = axe.getItem();
        axeDamageTotalBefore = totalAxeDamage(player, axeItemBefore);
        freeHand(player);
        beginWalk(Phase.ANVIL_OPEN, anvil);
        return true;
    }

    private static void stepAnvilOpen(MinecraftClient client, ClientPlayerEntity player) {
        if (phaseTicks == 0) {
            phaseTicks = 1;

            if (!interact(client, player, station)) {
                failAnvil(player);
            }

            return;
        }

        phaseTicks++;

        ScreenHandler handler = currentHandler(client);

        if (handler instanceof AnvilScreenHandler) {
            if (!handler.getSlot(AnvilScreenHandler.INPUT_1_ID).getStack().isEmpty()
                    || !handler.getSlot(AnvilScreenHandler.INPUT_2_ID).getStack().isEmpty()) {
                // A fresh anvil is always empty; anything here means this screen is not ours.
                failAnvil(player);
                return;
            }

            phase = Phase.ANVIL_AXE;
            phaseTicks = 0;
            return;
        }

        if (handler != null) {
            failAnvil(player);
            return;
        }

        if (phaseTicks > SCREEN_TIMEOUT_TICKS) {
            failAnvil(player);
        }
    }

    private static void stepAnvilAxe(MinecraftClient client, ClientPlayerEntity player) {
        AnvilScreenHandler handler = anvilHandler(client);

        if (handler == null) {
            failAnvil(player);
            return;
        }

        if (phaseTicks == 0) {
            int slot = handlerSlot(player, handler, axeSlotHint, false);

            if (slot < 0) {
                failAnvil(player);
                return;
            }

            click(client, player, handler, slot);
            phaseTicks = 1;
            return;
        }

        phaseTicks++;

        if (!handler.getSlot(AnvilScreenHandler.INPUT_1_ID).getStack().isEmpty()) {
            phase = Phase.ANVIL_MATERIAL;
            phaseTicks = 0;
            return;
        }

        if (phaseTicks > SLOT_TIMEOUT_TICKS) {
            failAnvil(player);
        }
    }

    private static void stepAnvilMaterial(MinecraftClient client, ClientPlayerEntity player) {
        AnvilScreenHandler handler = anvilHandler(client);

        if (handler == null) {
            failAnvil(player);
            return;
        }

        if (phaseTicks == 0) {
            int slot = handlerSlot(player, handler, materialSlotHint, true);

            if (slot < 0) {
                failAnvil(player);
                return;
            }

            click(client, player, handler, slot);
            phaseTicks = 1;
            return;
        }

        phaseTicks++;

        if (!handler.getSlot(AnvilScreenHandler.INPUT_2_ID).getStack().isEmpty()) {
            phase = Phase.ANVIL_RESULT;
            phaseTicks = 0;
            return;
        }

        if (phaseTicks > SLOT_TIMEOUT_TICKS) {
            failAnvil(player);
        }
    }

    private static void stepAnvilResult(MinecraftClient client, ClientPlayerEntity player) {
        AnvilScreenHandler handler = anvilHandler(client);

        if (handler == null) {
            failAnvil(player);
            return;
        }

        phaseTicks++;

        if (handler.getSlot(AnvilScreenHandler.OUTPUT_ID).getStack().isEmpty()) {
            // The server has not produced a result yet (it answers a tick or two after the material lands).
            if (phaseTicks > SLOT_TIMEOUT_TICKS) {
                failAnvil(player);
            }

            return;
        }

        click(client, player, handler, AnvilScreenHandler.OUTPUT_ID);
        phase = Phase.ANVIL_CLOSE;
        phaseTicks = 0;
    }

    private static void stepAnvilClose(ClientPlayerEntity player) {
        // Give the server time to run the take and refill the inventory before the screen goes away.
        if (++phaseTicks < CLICK_INTERVAL_TICKS + 2) {
            return;
        }

        closeScreen(player);
        phase = Phase.ANVIL_VERIFY;
        phaseTicks = 0;
    }

    /**
     * Reads the axe back after the screen is gone. The server puts the repaired (or untouched) stack into the
     * inventory on close, so the damage is only meaningful a few ticks later.
     */
    private static void stepAnvilVerify(ClientPlayerEntity player) {
        if (++phaseTicks < CLICK_INTERVAL_TICKS + 6) {
            return;
        }

        int after = totalAxeDamage(player, axeItemBefore);
        boolean repaired = axeDamageTotalBefore >= 0 && after >= 0 && after < axeDamageTotalBefore;
        resetTask();
        axeDamageTotalBefore = -1;
        axeItemBefore = null;

        if (repaired) {
            anvilFailureLogged = false;
            anvilCooldown = 0;
            return;
        }

        anvilCooldown = ANVIL_COOLDOWN_TICKS;

        if (!anvilFailureLogged) {
            anvilFailureLogged = true;
            player.sendMessage(Text.literal(
                    "[Mushroom Factory] the anvil left the axe unchanged - backing off before trying again"), true);
        }
    }

    /**
     * Handler slot holding the player-inventory index we picked: the menu re-indexes the same stacks, so the index has
     * to be translated. Falls back to any stack that still fits when the inventory shifted while we walked.
     */
    private static int handlerSlot(ClientPlayerEntity player, ScreenHandler handler, int inventoryIndex,
            boolean material) {
        PlayerInventory inventory = player.getInventory();
        ItemStack axe = handler.getSlot(AnvilScreenHandler.INPUT_1_ID).getStack();

        if (inventoryIndex >= 0 && inventoryIndex < 36) {
            OptionalInt found = handler.getSlotIndex(inventory, inventoryIndex);

            if (found.isPresent()) {
                ItemStack stack = handler.slots.get(found.getAsInt()).getStack();

                if (material ? (!axe.isEmpty() && axe.canRepairWith(stack)) : isDamagedAxe(stack)) {
                    return found.getAsInt();
                }
            }
        }

        for (int index = 0; index < handler.slots.size(); index++) {
            Slot slot = handler.slots.get(index);

            if (slot.inventory != inventory) {
                continue;
            }

            ItemStack stack = slot.getStack();

            if (material ? (!axe.isEmpty() && axe.canRepairWith(stack)) : isDamagedAxe(stack)) {
                return index;
            }
        }

        return -1;
    }

    private static boolean isDamagedAxe(ItemStack stack) {
        return stack.getItem() instanceof AxeItem && stack.isDamageable() && stack.getDamage() > 0;
    }

    private static AnvilScreenHandler anvilHandler(MinecraftClient client) {
        return currentHandler(client) instanceof AnvilScreenHandler handler ? handler : null;
    }

    private static void failAnvil(ClientPlayerEntity player) {
        closeScreen(player);
        resetTask();
        anvilCooldown = ANVIL_COOLDOWN_TICKS;
        axeSlotHint = -1;
        materialSlotHint = -1;
        axeItemBefore = null;
        axeDamageTotalBefore = -1;
    }

    private static int findDamagedAxe(ClientPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();
        int best = -1;
        int worstDamage = -1;

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getStack(slot);

            if (!(stack.getItem() instanceof AxeItem) || !stack.isDamageable()) {
                continue;
            }

            int damage = stack.getDamage();

            if (damage > stack.getMaxDamage() * AXE_DAMAGE_FRACTION && damage > worstDamage) {
                best = slot;
                worstDamage = damage;
            }
        }

        return best;
    }

    private static int findRepairMaterial(ClientPlayerEntity player, ItemStack axe) {
        PlayerInventory inventory = player.getInventory();

        if (axe.isEmpty()) {
            return -1;
        }

        for (int slot = 0; slot < 36; slot++) {
            if (axe.canRepairWith(inventory.getStack(slot))) {
                return slot;
            }
        }

        return -1;
    }

    /** Total damage carried by every axe of one kind - the repair must make this number smaller. */
    private static int totalAxeDamage(ClientPlayerEntity player, Item item) {
        PlayerInventory inventory = player.getInventory();
        int total = 0;
        int found = 0;

        if (item == null) {
            return -1;
        }

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getStack(slot);

            if (stack.isOf(item) && stack.isDamageable()) {
                total += stack.getDamage();
                found++;
            }
        }

        // No such axe in hand: the stack is still somewhere else (anvil, cursor, in flight), so nothing to verify.
        return found == 0 ? -1 : total;
    }

    // ---------------------------------------------------------------- walking

    private static void beginWalk(Phase goal, BlockPos target) {
        breaking = null;
        station = target.toImmutable();
        walkGoal = goal;
        phase = Phase.WALK;
        phaseTicks = 0;
        stalledTicks = 0;
        lastWalkDistance = Double.MAX_VALUE;
    }

    /**
     * Straight-line approach: aim at the block and let the player walk there.
     *
     * <p>The velocity is what a player's own movement produces - the vanilla client integrates it, resolves
     * collisions and reports the resulting position, so nothing ever jumps. A wall simply stops the player, which
     * shows up as "distance stopped shrinking" and ends the trip quietly.
     */
    private static void stepWalk(ClientPlayerEntity player) {
        if (station == null) {
            resetTask();
            return;
        }

        Vec3d center = Vec3d.ofCenter(station);
        Vec3d position = player.getEntityPos();
        double dx = center.x - position.x;
        double dz = center.z - position.z;
        double distance = Math.sqrt(dx * dx + dz * dz);

        if (distance <= WALK_ARRIVE_DISTANCE) {
            Vec3d velocity = player.getVelocity();
            player.setVelocity(0.0, velocity.y, 0.0);
            face(player, station);
            phase = walkGoal;
            phaseTicks = 0;
            return;
        }

        if (phaseTicks++ > WALK_TIMEOUT_TICKS) {
            abandonWalk();
            return;
        }

        if (distance > lastWalkDistance - 0.01) {
            stalledTicks++;
        } else {
            stalledTicks = 0;
        }

        lastWalkDistance = distance;

        if (stalledTicks > WALK_STALL_TICKS) {
            // Blocked path: no jumping, no detours, just stop.
            abandonWalk();
            return;
        }

        face(player, station);

        double speed = Math.min(WALK_SPEED, 0.05 + distance * 0.15);
        Vec3d velocity = player.getVelocity();
        player.setVelocity(dx / distance * speed, velocity.y, dz / distance * speed);
    }

    // ---------------------------------------------------------------- task plumbing

    private static void step(MinecraftClient client, ClientPlayerEntity player, ClientWorld world) {
        switch (phase) {
            case WALK -> stepWalk(player);
            case CHEST_OPEN -> stepChestOpen(client, player);
            case CHEST_MOVE -> stepChestMove(client, player);
            case CHEST_CLOSE -> stepChestClose(player);
            case ANVIL_OPEN -> stepAnvilOpen(client, player);
            case ANVIL_AXE -> stepAnvilAxe(client, player);
            case ANVIL_MATERIAL -> stepAnvilMaterial(client, player);
            case ANVIL_RESULT -> stepAnvilResult(client, player);
            case ANVIL_CLOSE -> stepAnvilClose(player);
            case ANVIL_VERIFY -> stepAnvilVerify(player);
            default -> resetTask();
        }
    }

    private static void giveUp(int cooldown) {
        resetTask();
        depositCooldown = Math.max(depositCooldown, cooldown);
    }

    /** The walk to a chest or anvil made no progress: forget the trip and leave that job alone for a while. */
    private static void abandonWalk() {
        Phase goal = walkGoal;
        resetTask();

        if (goal == Phase.ANVIL_OPEN) {
            anvilCooldown = ANVIL_COOLDOWN_TICKS;
        } else {
            depositCooldown = DEPOSIT_COOLDOWN_TICKS;
        }
    }

    private static void resetTask() {
        phase = Phase.IDLE;
        walkGoal = Phase.IDLE;
        station = null;
        phaseTicks = 0;
        stalledTicks = 0;
        lastWalkDistance = Double.MAX_VALUE;
        scanIndex = 0;
    }

    private static ScreenHandler currentHandler(MinecraftClient client) {
        return client.currentScreen instanceof HandledScreen<?> screen ? screen.getScreenHandler() : null;
    }

    private static void closeScreen(ClientPlayerEntity player) {
        if (player.currentScreenHandler != player.playerScreenHandler) {
            player.closeHandledScreen();
        }
    }

    private static void click(MinecraftClient client, ClientPlayerEntity player, ScreenHandler handler, int slot) {
        client.interactionManager.clickSlot(handler.syncId, slot, 0, SlotActionType.QUICK_MOVE, player);
    }

    private static boolean interact(MinecraftClient client, ClientPlayerEntity player, BlockPos pos) {
        if (pos == null) {
            return false;
        }

        face(player, pos);

        BlockHitResult hit = raycastBlock(player, pos);

        if (hit == null) {
            // No clean outline hit (odd shape, or the eye ray clips a neighbour): aim at the face the player is on.
            Vec3d eye = player.getEyePos();
            Direction side = Direction.getFacing(Vec3d.ofCenter(pos).subtract(eye));
            Vec3d point = Vec3d.ofCenter(pos).add(side.getOffsetX() * 0.5, side.getOffsetY() * 0.5,
                    side.getOffsetZ() * 0.5);
            hit = new BlockHitResult(point, side, pos, false);
        }

        return client.interactionManager.interactBlock(player, Hand.MAIN_HAND, hit).isAccepted();
    }

    private static BlockHitResult raycastBlock(ClientPlayerEntity player, BlockPos pos) {
        if (player.getEntityWorld() instanceof ClientWorld world) {
            HitResult hit = world.raycast(new RaycastContext(player.getEyePos(), Vec3d.ofCenter(pos),
                    RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));

            if (hit instanceof BlockHitResult block && block.getBlockPos().equals(pos)) {
                return block;
            }
        }

        return null;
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

    private static BlockPos nearest(ClientPlayerEntity player, ClientWorld world, double range, Matcher matcher) {
        BlockPos origin = player.getBlockPos();
        int radius = (int) Math.ceil(range);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos pos : BlockPos.iterate(origin.add(-radius, -radius, -radius), origin.add(radius, radius, radius))) {
            if (!matcher.matches(world.getBlockState(pos))) {
                continue;
            }

            double distance = Vec3d.ofCenter(pos).squaredDistanceTo(player.getEntityPos());

            if (distance > range * range || distance >= bestDistance) {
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
        Item wantedItem = isPlantSite(client.world.getBlockState(pos))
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
                    inventory.getSelectedSlot(), SlotActionType.SWAP, player);
        }

        return true;
    }

    private static int findSlot(ClientPlayerEntity player, Item item) {
        var inventory = player.getInventory();

        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getStack(slot).isOf(item)) {
                return slot;
            }
        }

        return -1;
    }

    private static boolean hasItem(ClientPlayerEntity player, Item item) {
        var inventory = player.getInventory();

        for (int slot = 0; slot < 36; slot++) {
            if (inventory.getStack(slot).isOf(item)) {
                return true;
            }
        }

        return false;
    }

    private static int count(ClientPlayerEntity player, Item item) {
        var inventory = player.getInventory();
        int total = 0;

        for (int slot = 0; slot < 36; slot++) {
            ItemStack stack = inventory.getStack(slot);

            if (stack.isOf(item)) {
                total += stack.getCount();
            }
        }

        return total;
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

    /** What the bot is in the middle of; IDLE means the ordinary farm loop runs. */
    private enum Phase {
        IDLE,
        WALK,
        CHEST_OPEN,
        CHEST_MOVE,
        CHEST_CLOSE,
        ANVIL_OPEN,
        ANVIL_AXE,
        ANVIL_MATERIAL,
        ANVIL_RESULT,
        ANVIL_CLOSE,
        ANVIL_VERIFY
    }
}
