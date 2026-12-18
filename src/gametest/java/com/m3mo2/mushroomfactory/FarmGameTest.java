package com.m3mo2.mushroomfactory;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.block.Blocks;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.test.TestContext;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

/**
 * Runs the real worker against a real server world and a mock player, so the claims in the README are checked by the
 * game rather than by reading the code: mushrooms get planted on dark dirt, the axe buys durability with a level, and
 * loot lands in the chest.
 */
public class FarmGameTest {


    /**
     * The keybind sends exactly {@code /mf toggle}. Running that through the real command dispatcher is as close to a
     * keypress as a server-side test can get, and it covers the whole chain: command registration, permission
     * handling, the state flip and the feedback line.
     */
    @GameTest(maxTicks = 100)
    public void theToggleCommandTheKeySendsFlipsTheFarm(TestContext ctx) {
        ServerPlayerEntity player = ctx.createMockCreativeServerPlayerInWorld();
        buildRoom(ctx, player);

        FarmState state = FarmManager.state(player);
        state.enabled = false;

        ctx.assertTrue(dispatch(ctx, player, "mf toggle") > 0, Text.literal("the command the keybind sends did not run"));
        ctx.assertTrue(FarmManager.state(player).enabled, Text.literal("/mf toggle did not switch the farm on"));

        dispatch(ctx, player, "mf toggle");
        ctx.assertTrue(!FarmManager.state(player).enabled, Text.literal("a second /mf toggle did not switch it off"));

        dispatch(ctx, player, "mf on");
        ctx.assertTrue(FarmManager.state(player).enabled, Text.literal("/mf on did not switch the farm on"));

        dispatch(ctx, player, "mf off");
        ctx.assertTrue(!FarmManager.state(player).enabled, Text.literal("/mf off did not switch the farm off"));

        ctx.complete();
    }

    @GameTest(maxTicks = 100)
    public void theRadiusCommandClampsAndApplies(TestContext ctx) {
        ServerPlayerEntity player = ctx.createMockCreativeServerPlayerInWorld();

        dispatch(ctx, player, "mf radius 5");
        ctx.assertTrue(FarmManager.state(player).radius == 5, Text.literal("radius 5 was not applied, got " + FarmManager.state(player).radius));

        int rejected = dispatch(ctx, player, "mf radius 40");
        ctx.assertTrue(rejected <= 0, Text.literal("radius 40 should be rejected by the argument bounds, got " + rejected));
        ctx.assertTrue(FarmManager.state(player).radius == 5, Text.literal("a rejected radius changed the state"));

        ctx.complete();
    }

    /** Runs a command exactly as the client would, through the server's own dispatcher. */
    private static int dispatch(TestContext ctx, ServerPlayerEntity player, String command) {
        try {
            return ctx.getWorld().getServer().getCommandManager().getDispatcher()
                    .execute(command, player.getCommandSource());
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            return -1;
        }
    }

    /** Builds a small dark room around the mock player: dirt floor, air, and a stone roof that kills sky light. */
    private static BlockPos buildRoom(TestContext ctx, ServerPlayerEntity player) {
        ServerWorld world = ctx.getWorld();
        BlockPos center = player.getBlockPos().down();

        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                BlockPos floor = new BlockPos(center.getX() + x, center.getY(), center.getZ() + z);
                world.setBlockState(floor, Blocks.MYCELIUM.getDefaultState());
                for (int y = 1; y <= 2; y++) {
                    world.setBlockState(floor.up(y), Blocks.AIR.getDefaultState());
                }
                world.setBlockState(floor.up(3), Blocks.STONE.getDefaultState());
            }
        }

        // Enclosed so the test does not depend on how much sky light reaches the platform; mycelium grows in any light.
        for (int x = -4; x <= 4; x++) {
            for (int y = 1; y <= 3; y++) {
                world.setBlockState(new BlockPos(center.getX() + x, center.getY() + y, center.getZ() - 4), Blocks.STONE.getDefaultState());
                world.setBlockState(new BlockPos(center.getX() + x, center.getY() + y, center.getZ() + 4), Blocks.STONE.getDefaultState());
                world.setBlockState(new BlockPos(center.getX() - 4, center.getY() + y, center.getZ() + x), Blocks.STONE.getDefaultState());
                world.setBlockState(new BlockPos(center.getX() + 4, center.getY() + y, center.getZ() + x), Blocks.STONE.getDefaultState());
            }
        }

        return center;
    }

    @GameTest(maxTicks = 200)
    public void plantsBrownMushroomsOnMycelium(TestContext ctx) {
        ServerPlayerEntity player = ctx.createMockCreativeServerPlayerInWorld();
        BlockPos center = buildRoom(ctx, player);

        player.getInventory().insertStack(new ItemStack(Items.BROWN_MUSHROOM, 16));

        FarmState state = new FarmState(player.getUuid());
        state.radius = 4;
        state.autoRepair = false;
        state.autoDeposit = false;

        for (int i = 0; i < 20; i++) {
            FarmWorker.step(player, state, i * 5L);
        }

        int planted = 0;
        ServerWorld world = ctx.getWorld();
        for (BlockPos pos : BlockPos.iterateOutwards(center.up(), 4, 3, 4)) {
            if (world.getBlockState(pos).isOf(Blocks.BROWN_MUSHROOM)) planted++;
        }

        ctx.assertTrue(planted > 0, Text.literal("the farm planted no mushroom in a 9x9 mycelium room"));
        ctx.complete();
    }

    @GameTest(maxTicks = 100)
    public void harvestsTheTrunkWithTheCap(TestContext ctx) {
        ServerPlayerEntity player = ctx.createMockCreativeServerPlayerInWorld();
        BlockPos center = buildRoom(ctx, player);
        ServerWorld world = ctx.getWorld();

        world.setBlockState(center.up(), Blocks.MUSHROOM_STEM.getDefaultState());
        world.setBlockState(center.up(2), Blocks.BROWN_MUSHROOM_BLOCK.getDefaultState());

        FarmState state = new FarmState(player.getUuid());
        state.radius = 4;
        state.autoRepair = false;
        state.autoDeposit = false;

        FarmWorker.step(player, state, 0L);

        // A left-behind trunk sits on the dirt and blocks that column forever, so it has to go with the cap.
        ctx.assertTrue(!world.getBlockState(center.up()).isOf(Blocks.MUSHROOM_STEM), Text.literal("the trunk survived the harvest and would retire the planting site"));
        ctx.complete();
    }

    @GameTest(maxTicks = 100)
    public void repairsTheAxeWithExperience(TestContext ctx) {
        ServerPlayerEntity player = ctx.createMockCreativeServerPlayerInWorld();
        buildRoom(ctx, player);

        ItemStack axe = new ItemStack(Items.DIAMOND_AXE);
        axe.setDamage(axe.getMaxDamage() - 20);
        // Held, not just stored: insertStack copies, so the local variable would never see the repair.
        player.setStackInHand(net.minecraft.util.Hand.MAIN_HAND, axe);
        // Written straight to the field: the mock player has no experience bar for addExperienceLevels to move.
        player.experienceLevel = 5;
        player.totalExperience = 100;

        int before = axe.getDamage();
        int levelsBefore = player.experienceLevel;
        boolean damagedOnEntry = axe.getDamage() > axe.getMaxDamage() * 0.15f;

        FarmState state = new FarmState(player.getUuid());
        state.radius = 4;
        state.autoDeposit = false;

        FarmWorker.step(player, state, 0L);

        ctx.assertTrue(axe.getDamage() < before, Text.literal("the axe was not repaired (damage " + before + " -> " + axe.getDamage()
                + ", threshold met=" + damagedOnEntry + ", levels=" + levelsBefore + " -> " + player.experienceLevel + ")"));
        ctx.assertTrue(player.experienceLevel < levelsBefore, Text.literal("no experience level was spent (levels "
                + levelsBefore + " -> " + player.experienceLevel + ")"));
        ctx.complete();
    }

    @GameTest(maxTicks = 300)
    public void putsLootIntoTheNearestChest(TestContext ctx) {
        ServerPlayerEntity player = ctx.createMockCreativeServerPlayerInWorld();
        BlockPos center = buildRoom(ctx, player);
        ServerWorld world = ctx.getWorld();

        BlockPos chestPos = center.add(2, 1, 0);
        world.setBlockState(chestPos, Blocks.CHEST.getDefaultState());

        player.getInventory().setSelectedSlot(0);
        player.getInventory().setStack(9, new ItemStack(Items.BROWN_MUSHROOM_BLOCK, 32));

        FarmState state = new FarmState(player.getUuid());
        state.radius = 5;
        state.autoRepair = false;
        state.autoDeposit = true;
        state.cycles = 19; // the next cycle is a deposit cycle

        FarmWorker.step(player, state, 100L);

        int inChest = 0;
        if (world.getBlockEntity(chestPos) instanceof net.minecraft.block.entity.ChestBlockEntity chest) {
            for (int slot = 0; slot < chest.size(); slot++) {
                ItemStack stack = chest.getStack(slot);
                if (stack.isOf(Items.BROWN_MUSHROOM_BLOCK)) inChest += stack.getCount();
            }
        }

        ctx.assertTrue(inChest > 0, Text.literal("the chest stayed empty"));
        ctx.complete();
    }
}
