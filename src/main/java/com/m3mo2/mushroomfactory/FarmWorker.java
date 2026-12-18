package com.m3mo2.mushroomfactory;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.inventory.Inventory;
import net.minecraft.item.BoneMealItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/**
 * The farm itself. Every action goes through the vanilla item-use path or the vanilla drop table, so the result is
 * exactly what a player standing there with the item in hand would get - no hand-rolled growth rules to drift out of
 * sync with the game.
 *
 * <p>One cycle does one kind of work, cheapest first: repair, harvest, plant while below the target, otherwise grow.
 * Every block edit is checked against {@code canEntityModifyAt}, so spawn protection and claim mods are respected the
 * same way they are for a player.
 */
final class FarmWorker {
    /** Blocks broken per cycle. A huge mushroom is a cap plus a trunk; six per pass keeps the tick smooth. */
    private static final int HARVEST_PER_CYCLE = 6;

    /** Experience levels are precious; one level buys a quarter of the axe. */
    private static final int REPAIR_LEVEL_COST = 1;
    private static final float REPAIR_FRACTION = 0.25f;

    /** Fraction of the axe's durability that has to be gone before a level is spent. */
    private static final float REPAIR_THRESHOLD = 0.15f;

    /** A chest has to be this close to be used; anything further is somebody else's chest. */
    private static final double CHEST_REACH = 6.0;

    private FarmWorker() {
    }

    static void step(ServerPlayerEntity player, FarmState state, long ticks) {
        if (player.isSpectator()) return;

        ServerWorld world = (ServerWorld) player.getEntityWorld();
        BlockPos center = player.getBlockPos();
        state.cycles++;

        if (state.autoRepair) repairAxe(player, state, ticks);

        int harvested = harvest(world, player, center, state);

        int planted = 0;
        int grown = 0;
        if (harvested == 0) {
            // Plant first while the farm is short of sites, otherwise grow what is already planted.
            if (countPlanted(world, center, state.radius) < state.targetPlants) {
                planted = plantOne(world, player, center, state, ticks);
            }
            // A plant that could not happen must not cost the cycle its growth work: sunlit ordinary soil refuses a
            // mushroom by vanilla rule, so an if/else here left the farm doing nothing but harvesting.
            if (planted == 0) {
                grown = boneMealOne(world, player, center, state);
            }
        }

        if (state.autoDeposit && (state.cycles % 20 == 0 || countLoot(player) >= 24)) {
            deposit(world, player, center, state);
        }

        if (harvested == 0 && grown == 0 && planted == 0) {
            restock(world, player, center, state);
        }
    }

    // ---------------------------------------------------------------- harvest

    private static int harvest(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state) {
        List<BlockPos> targets = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterateOutwards(center, state.radius, 4, state.radius)) {
            if (targets.size() >= HARVEST_PER_CYCLE) break;

            if (!isMushroomPart(world.getBlockState(pos))) continue;
            if (!world.canEntityModifyAt(player, pos)) continue;

            targets.add(pos.toImmutable());
        }

        if (targets.isEmpty()) return 0;

        int broken = 0;
        for (BlockPos pos : targets) {
            BlockState blockState = world.getBlockState(pos);
            if (!isMushroomPart(blockState)) continue;
            if (!world.canEntityModifyAt(player, pos)) continue;

            // Re-resolved every block: an axe that broke on the previous block must not harvest the rest for free.
            ItemStack tool = findAxe(player);
            BlockEntity blockEntity = world.getBlockEntity(pos);
            List<ItemStack> drops = net.minecraft.block.Block.getDroppedStacks(blockState, world, pos, blockEntity, player, tool);
            if (!world.breakBlock(pos, false)) continue;

            for (ItemStack drop : drops) give(player, drop);
            if (tool != null && tool.isDamageable()) {
                // The vanilla damage path, so an axe that runs out actually breaks instead of going negative.
                tool.damage(1, world, player, item -> {
                });
            }
            broken++;
        }

        return broken;
    }

    /** Cap or trunk: a huge brown mushroom is both, and leaving the trunk behind retires the planting site. */
    private static boolean isMushroomPart(BlockState state) {
        return state.isOf(Blocks.BROWN_MUSHROOM_BLOCK) || state.isOf(Blocks.MUSHROOM_STEM);
    }

    // ---------------------------------------------------------------- grow

    private static int boneMealOne(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state) {
        if (findItem(player, Items.BONE_MEAL) == null) return 0;

        for (BlockPos pos : BlockPos.iterateOutwards(center, state.radius, 4, state.radius)) {
            if (!world.getBlockState(pos).isOf(Blocks.BROWN_MUSHROOM)) continue;
            if (!world.canEntityModifyAt(player, pos)) continue;

            // A huge mushroom needs room for its trunk. Vanilla consumes the bone meal even when growth fails, so
            // using it under a low ceiling is a silent four-per-second drain that grows nothing.
            if (!world.getBlockState(pos.up()).isAir() || !world.getBlockState(pos.up(2)).isAir()) continue;

            // BoneMealItem.useOnBlock acts on the *placement* position, which is the block above the target, so
            // pointing it at a mushroom feeds the air above it and returns PASS. This is the entry point that acts on
            // the mushroom itself.
            ItemStack use = new ItemStack(Items.BONE_MEAL, 1);
            BoneMealItem.useOnFertilizable(use, world, pos);

            if (use.isEmpty()) {
                consume(player, Items.BONE_MEAL, 1);
                return 1;
            }

            return 0;
        }

        return 0;
    }

    // ---------------------------------------------------------------- plant

    private static int plantOne(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state, long ticks) {
        if (findItem(player, Items.BROWN_MUSHROOM) == null) {
            say(player, state, ticks, "no brown mushrooms left - check the chest");
            return 0;
        }

        boolean sawTooBrightGround = false;
        for (BlockPos support : BlockPos.iterateOutwards(center, state.radius, 3, state.radius)) {
            BlockPos above = support.up();
            if (!world.getBlockState(above).isAir()) continue;
            if (!world.canEntityModifyAt(player, support)) continue;

            BlockState ground = world.getBlockState(support);
            if (!ground.isOpaqueFullCube()) continue;

            // Vanilla only asks for darkness on ordinary soil: mycelium and podzol grow mushrooms in full light.
            if (!growsInAnyLight(ground) && world.getLightLevel(above) >= 13) {
                sawTooBrightGround = true;
                continue;
            }

            ItemStack use = new ItemStack(Items.BROWN_MUSHROOM, 1);
            ItemPlacementContext context = new ItemPlacementContext(player, Hand.MAIN_HAND, use, hit(support, Direction.UP));
            Items.BROWN_MUSHROOM.useOnBlock(context);

            if (use.isEmpty() && world.getBlockState(above).isOf(Blocks.BROWN_MUSHROOM)) {
                consume(player, Items.BROWN_MUSHROOM, 1);
                return 1;
            }
        }

        // Refusing to plant is vanilla's rule, but staying silent about it looked like a broken farm. One line per
        // two seconds at most, and the bright-ground case names the fix the player actually has.
        say(player, state, ticks, sawTooBrightGround
                ? "cannot plant here - ordinary ground needs light below 13; use mycelium/podzol or shade the ground"
                : "cannot plant here - no open ground in range");
        return 0;
    }

    /** Mycelium and podzol do not care about light level; every other soil does. */
    private static boolean growsInAnyLight(BlockState state) {
        return state.isOf(Blocks.MYCELIUM) || state.isOf(Blocks.PODZOL);
    }

    private static int countPlanted(ServerWorld world, BlockPos center, int radius) {
        int n = 0;
        for (BlockPos pos : BlockPos.iterateOutwards(center, radius, 3, radius)) {
            if (world.getBlockState(pos).isOf(Blocks.BROWN_MUSHROOM)) n++;
        }

        return n;
    }

    // ---------------------------------------------------------------- chest

    private static void deposit(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state) {
        Inventory chest = chest(world, player, center, state);
        if (chest == null) return;

        PlayerInventory inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();

        for (int slot = 0; slot < PlayerInventory.MAIN_SIZE; slot++) {
            if (slot == selected) continue; // never pull the stack the player is holding mid-swing

            ItemStack stack = inventory.getStack(slot);
            if (!isLoot(stack)) continue;

            ItemStack remainder = insert(chest, stack);
            inventory.setStack(slot, remainder);
        }
    }

    private static void restock(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state) {
        if (findItem(player, Items.BONE_MEAL) != null && findItem(player, Items.BROWN_MUSHROOM) != null) return;

        Inventory chest = chest(world, player, center, state);
        if (chest == null) return;

        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < chest.size(); slot++) {
            ItemStack stack = chest.getStack(slot);
            if (stack.isEmpty()) continue;
            if (!stack.isOf(Items.BONE_MEAL) && !stack.isOf(Items.BROWN_MUSHROOM)) continue;

            ItemStack remainder = insert(inventory, stack);
            chest.setStack(slot, remainder);
        }
    }

    /** Merges into the target inventory: matching stacks first, then empty slots the player can actually reach. */
    private static ItemStack insert(Inventory target, ItemStack stack) {
        ItemStack rest = stack.copy();

        // A player inventory's slot count includes armour, offhand, body and saddle; filling those loses the item.
        int limit = target instanceof PlayerInventory ? PlayerInventory.MAIN_SIZE : target.size();

        for (int i = 0; i < limit && !rest.isEmpty(); i++) {
            ItemStack existing = target.getStack(i);
            if (existing.isEmpty() || !ItemStack.areItemsAndComponentsEqual(existing, rest)) continue;

            int room = existing.getMaxCount() - existing.getCount();
            if (room <= 0) continue;

            int moved = Math.min(room, rest.getCount());
            existing.increment(moved);
            rest.decrement(moved);
            target.setStack(i, existing);
        }

        for (int i = 0; i < limit && !rest.isEmpty(); i++) {
            if (!target.getStack(i).isEmpty()) continue;
            if (!target.isValid(i, rest)) continue;

            target.setStack(i, rest.copy());
            rest.setCount(0);
        }

        return rest;
    }

    /**
     * The chest this farm uses. The position is cached in the player's state: a radius sweep through
     * {@code getBlockEntity} is the most expensive thing the worker can do, and it needs the answer twice a cycle.
     */
    private static Inventory chest(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state) {
        if (state.chestPos != null) {
            Inventory cached = inventoryAt(world, player, state.chestPos);
            if (cached != null) return cached;
            state.chestPos = null;
        }

        for (BlockPos pos : BlockPos.iterateOutwards(center, state.radius, 3, state.radius)) {
            Inventory found = inventoryAt(world, player, pos);
            if (found == null) continue;

            state.chestPos = pos.toImmutable();
            return found;
        }

        return null;
    }

    private static Inventory inventoryAt(ServerWorld world, ServerPlayerEntity player, BlockPos pos) {
        if (player.getEyePos().squaredDistanceTo(Vec3d.ofCenter(pos)) > CHEST_REACH * CHEST_REACH) return null;

        BlockState blockState = world.getBlockState(pos);
        if (!(blockState.getBlock() instanceof ChestBlock chestBlock)) return null;
        if (ChestBlock.isChestBlocked(world, pos)) return null;

        // A double chest is one inventory through ChestBlock; asking the block entity alone only ever fills one half.
        return ChestBlock.getInventory(chestBlock, blockState, world, pos, true);
    }

    // ---------------------------------------------------------------- axe

    private static void repairAxe(ServerPlayerEntity player, FarmState state, long ticks) {
        // No creative check on purpose: creative breaking never wears a tool, so a creative player's axe is already
        // whole and the level guard below is what stops a repair. A mode check would only hide that from the tests.
        ItemStack axe = findAxe(player);
        if (axe == null || !axe.isDamageable()) return;

        int missing = axe.getMaxDamage() - axe.getDamage();
        if (missing <= 0) return;

        if (axe.getDamage() < axe.getMaxDamage() * REPAIR_THRESHOLD) return;

        if (player.experienceLevel < REPAIR_LEVEL_COST) {
            if (!state.warnedNoXp) {
                state.warnedNoXp = true;
                player.sendMessage(Text.literal("[Farm] axe is wearing out and there are no experience levels to spend"), true);
            }
            return;
        }

        player.addExperienceLevels(-REPAIR_LEVEL_COST);
        int repaired = Math.min(missing, Math.max(1, (int) (axe.getMaxDamage() * REPAIR_FRACTION)));
        axe.setDamage(axe.getDamage() - repaired);
        state.warnedNoXp = false;
        say(player, state, ticks, "axe repaired +" + repaired + " durability for " + REPAIR_LEVEL_COST + " level");
    }

    private static ItemStack findAxe(ServerPlayerEntity player) {
        ItemStack held = player.getMainHandStack();
        if (held.isIn(ItemTags.AXES)) return held;

        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < PlayerInventory.MAIN_SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isIn(ItemTags.AXES)) return stack;
        }

        return null;
    }

    // ---------------------------------------------------------------- items

    private static ItemStack findItem(ServerPlayerEntity player, net.minecraft.item.Item item) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < PlayerInventory.MAIN_SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isOf(item)) return stack;
        }

        return null;
    }

    private static void consume(ServerPlayerEntity player, net.minecraft.item.Item item, int amount) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < PlayerInventory.MAIN_SIZE && amount > 0; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!stack.isOf(item)) continue;

            int taken = Math.min(amount, stack.getCount());
            stack.decrement(taken);
            amount -= taken;
        }
    }

    private static void give(ServerPlayerEntity player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!player.getInventory().insertStack(stack)) player.dropItem(stack, false);
    }

    /** Only what the farm produces. Red mushrooms and the player's own building stock stay where they are. */
    private static boolean isLoot(ItemStack stack) {
        return stack.isOf(Items.BROWN_MUSHROOM_BLOCK)
                || stack.isOf(Items.MUSHROOM_STEM)
                || stack.isOf(Items.BROWN_MUSHROOM);
    }

    private static int countLoot(ServerPlayerEntity player) {
        int n = 0;
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < PlayerInventory.MAIN_SIZE; slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (isLoot(stack)) n += stack.getCount();
        }

        return n;
    }

    // ---------------------------------------------------------------- util

    private static BlockHitResult hit(BlockPos pos, Direction side) {
        return new BlockHitResult(Vec3d.ofCenter(pos), side, pos, false);
    }

    /** One action-bar line per player per two seconds at most: enough feedback without becoming noise. */
    private static void say(ServerPlayerEntity player, FarmState state, long ticks, String message) {
        if (ticks - state.lastMessageTick < 40) return;
        state.lastMessageTick = ticks;
        player.sendMessage(Text.literal("[Farm] " + message), true);
    }
}
