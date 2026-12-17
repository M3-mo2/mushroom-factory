package com.m3mo2.mushroomfactory;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.ChestBlockEntity;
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
 * <p>One worker cycle does one kind of work, cheapest first: repair, harvest, grow, plant, then (occasionally) store
 * and restock. A cycle that already harvested does not also bone-meal, so the farm cannot fight itself.
 */
final class FarmWorker {
    /** Blocks broken per cycle. Twelve is a whole huge-mushroom cap in one pass without a visible freeze. */
    private static final int HARVEST_PER_CYCLE = 12;

    /** Experience levels are precious; one level buys a quarter of the axe. */
    private static final int REPAIR_LEVEL_COST = 1;
    private static final float REPAIR_FRACTION = 0.25f;

    /** Fraction of the axe's durability that has to be gone before a level is spent. */
    private static final float REPAIR_THRESHOLD = 0.15f;

    private FarmWorker() {
    }

    static void step(ServerPlayerEntity player, FarmState state, long ticks) {
        if (player.isSpectator()) return;

        ServerWorld world = (ServerWorld) player.getEntityWorld();
        BlockPos center = player.getBlockPos();
        state.cycles++;

        if (state.autoRepair) repairAxe(player, state, ticks);

        int harvested = harvest(world, player, center, state);
        int grown = harvested == 0 ? boneMealOne(world, player, center, state, ticks) : 0;
        int planted = harvested == 0 && grown == 0 ? plantOne(world, player, center, state, ticks) : 0;

        if (state.autoDeposit && (state.cycles % 20 == 0 || countMushroomItems(player) >= 24)) {
            deposit(world, player, center, state);
        }

        if (harvested == 0 && grown == 0 && planted == 0) {
            restock(world, center, player, state);
        }
    }

    // ---------------------------------------------------------------- harvest

    private static int harvest(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state) {
        List<BlockPos> caps = new ArrayList<>();
        for (BlockPos pos : BlockPos.iterateOutwards(center, state.radius, 4, state.radius)) {
            if (caps.size() >= HARVEST_PER_CYCLE) break;
            if (world.getBlockState(pos).isOf(Blocks.BROWN_MUSHROOM_BLOCK)) caps.add(pos.toImmutable());
        }

        if (caps.isEmpty()) return 0;

        ItemStack tool = findAxe(player);
        int broken = 0;
        for (BlockPos pos : caps) {
            BlockState blockState = world.getBlockState(pos);
            if (!blockState.isOf(Blocks.BROWN_MUSHROOM_BLOCK)) continue;

            BlockEntity blockEntity = world.getBlockEntity(pos);
            List<ItemStack> drops = net.minecraft.block.Block.getDroppedStacks(blockState, world, pos, blockEntity, player, tool);
            if (!world.breakBlock(pos, false)) continue;

            for (ItemStack drop : drops) give(player, drop);
            if (tool != null && tool.isDamageable()) {
                // The vanilla damage path, so an axe that runs out actually breaks instead of going negative.
                tool.damage(1, world, player, item -> player.sendEquipmentBreakStatus(item, net.minecraft.entity.EquipmentSlot.MAINHAND));
            }
            broken++;
        }

        return broken;
    }

    // ---------------------------------------------------------------- grow

    private static int boneMealOne(ServerWorld world, ServerPlayerEntity player, BlockPos center, FarmState state, long ticks) {
        ItemStack boneMeal = findItem(player, Items.BONE_MEAL);
        if (boneMeal == null) {
            say(player, state, ticks, "no bone meal - waiting for the chest to refill");
            return 0;
        }

        for (BlockPos pos : BlockPos.iterateOutwards(center, state.radius, 4, state.radius)) {
            if (!world.getBlockState(pos).isOf(Blocks.BROWN_MUSHROOM)) continue;

            ItemStack use = new ItemStack(Items.BONE_MEAL, 1);
            ItemPlacementContext context = new ItemPlacementContext(player, Hand.MAIN_HAND, use, hit(pos, Direction.UP));
            ((BoneMealItem) Items.BONE_MEAL).useOnBlock(context);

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
        if (countPlanted(world, center, state.radius) >= state.targetPlants) return 0;

        ItemStack mushrooms = findItem(player, Items.BROWN_MUSHROOM);
        if (mushrooms == null) {
            say(player, state, ticks, "no brown mushrooms left - check the chest");
            return 0;
        }

        for (BlockPos support : BlockPos.iterateOutwards(center, state.radius, 3, state.radius)) {
            BlockPos above = support.up();
            if (!world.getBlockState(above).isAir()) continue;

            BlockState ground = world.getBlockState(support);
            if (!isPlantableGround(ground)) continue;

            // Vanilla only asks for darkness on ordinary soil: mycelium and podzol grow mushrooms in full light.
            if (!growsInAnyLight(ground) && world.getLightLevel(above) >= 13) continue;

            ItemStack use = new ItemStack(Items.BROWN_MUSHROOM, 1);
            ItemPlacementContext context = new ItemPlacementContext(player, Hand.MAIN_HAND, use, hit(support, Direction.UP));
            Items.BROWN_MUSHROOM.useOnBlock(context);

            if (use.isEmpty() && world.getBlockState(above).isOf(Blocks.BROWN_MUSHROOM)) {
                consume(player, Items.BROWN_MUSHROOM, 1);
                return 1;
            }
        }

        return 0;
    }

    /** Mycelium and podzol do not care about light level; every other soil does. */
    private static boolean growsInAnyLight(BlockState state) {
        return state.isOf(Blocks.MYCELIUM) || state.isOf(Blocks.PODZOL);
    }

    private static boolean isPlantableGround(BlockState state) {
        return state.isOf(Blocks.DIRT)
                || state.isOf(Blocks.COARSE_DIRT)
                || state.isOf(Blocks.GRASS_BLOCK)
                || state.isOf(Blocks.PODZOL)
                || state.isOf(Blocks.MYCELIUM);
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
        Inventory chest = nearestChest(world, center, state.radius);
        if (chest == null) return;

        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (!isLoot(stack)) continue;

            ItemStack remainder = insert(chest, stack);
            inventory.setStack(slot, remainder);
        }
    }

    private static void restock(ServerWorld world, BlockPos center, ServerPlayerEntity player, FarmState state) {
        if (findItem(player, Items.BONE_MEAL) != null && findItem(player, Items.BROWN_MUSHROOM) != null) return;

        Inventory chest = nearestChest(world, center, state.radius);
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

    /** Merges into the target inventory, first into matching stacks, then into empty (or valid) slots. */
    private static ItemStack insert(Inventory target, ItemStack stack) {
        ItemStack rest = stack.copy();

        for (int i = 0; i < target.size() && !rest.isEmpty(); i++) {
            ItemStack existing = target.getStack(i);
            if (existing.isEmpty() || !ItemStack.areItemsAndComponentsEqual(existing, rest)) continue;

            int room = existing.getMaxCount() - existing.getCount();
            if (room <= 0) continue;

            int moved = Math.min(room, rest.getCount());
            existing.increment(moved);
            rest.decrement(moved);
            target.setStack(i, existing);
        }

        for (int i = 0; i < target.size() && !rest.isEmpty(); i++) {
            if (!target.getStack(i).isEmpty()) continue;
            if (!target.isValid(i, rest)) continue;

            target.setStack(i, rest.copy());
            rest.setCount(0);
        }

        return rest;
    }

    private static Inventory nearestChest(ServerWorld world, BlockPos center, int radius) {
        Inventory best = null;
        double bestDistance = Double.MAX_VALUE;

        for (BlockPos pos : BlockPos.iterateOutwards(center, radius, 3, radius)) {
            BlockEntity blockEntity = world.getBlockEntity(pos);
            if (!(blockEntity instanceof ChestBlockEntity chest)) continue;

            double distance = center.getSquaredDistance(pos);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = chest;
            }
        }

        return best;
    }

    // ---------------------------------------------------------------- axe

    private static void repairAxe(ServerPlayerEntity player, FarmState state, long ticks) {
        ItemStack axe = findAxe(player);
        if (axe == null || !axe.isDamageable()) return;

        int missing = axe.getMaxDamage() - axe.getDamage();
        if (missing <= 0) return;

        if (axe.getDamage() < axe.getMaxDamage() * REPAIR_THRESHOLD) return;

        if (player.experienceLevel < REPAIR_LEVEL_COST) {
            say(player, state, ticks, "axe is wearing out and there are no experience levels to spend");
            return;
        }

        player.addExperienceLevels(-REPAIR_LEVEL_COST);
        int repaired = Math.min(missing, Math.max(1, (int) (axe.getMaxDamage() * REPAIR_FRACTION)));
        axe.setDamage(axe.getDamage() - repaired);
        say(player, state, ticks, "axe repaired +" + repaired + " durability for " + REPAIR_LEVEL_COST + " level");
    }

    private static ItemStack findAxe(ServerPlayerEntity player) {
        PlayerInventory inventory = player.getInventory();

        ItemStack held = player.getMainHandStack();
        if (held.isIn(ItemTags.AXES)) return held;

        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isIn(ItemTags.AXES)) return stack;
        }

        return null;
    }

    // ---------------------------------------------------------------- items

    private static ItemStack findItem(ServerPlayerEntity player, net.minecraft.item.Item item) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (stack.isOf(item)) return stack;
        }

        return null;
    }

    private static void consume(ServerPlayerEntity player, net.minecraft.item.Item item, int amount) {
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.size() && amount > 0; slot++) {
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

    private static boolean isLoot(ItemStack stack) {
        return stack.isOf(Items.BROWN_MUSHROOM_BLOCK)
                || stack.isOf(Items.RED_MUSHROOM_BLOCK)
                || stack.isOf(Items.BROWN_MUSHROOM)
                || stack.isOf(Items.RED_MUSHROOM);
    }

    private static int countMushroomItems(ServerPlayerEntity player) {
        int n = 0;
        PlayerInventory inventory = player.getInventory();
        for (int slot = 0; slot < inventory.size(); slot++) {
            ItemStack stack = inventory.getStack(slot);
            if (isLoot(stack)) n += stack.getCount();
        }

        return n;
    }

    // ---------------------------------------------------------------- util

    private static BlockHitResult hit(BlockPos pos, Direction side) {
        Vec3d center = Vec3d.ofCenter(pos);
        return new BlockHitResult(center, side, pos, false);
    }

    /** One action-bar line per player per two seconds at most: enough feedback without becoming noise. */
    private static void say(ServerPlayerEntity player, FarmState state, long ticks, String message) {
        if (ticks - state.lastMessageTick < 40) return;
        state.lastMessageTick = ticks;
        player.sendMessage(Text.literal("[Farm] " + message), true);
    }
}
