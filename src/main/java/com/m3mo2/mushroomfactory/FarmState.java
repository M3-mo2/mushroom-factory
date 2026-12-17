package com.m3mo2.mushroomfactory;

import java.util.UUID;

import net.minecraft.util.math.BlockPos;

/** Per-player farm settings and the little bit of state the worker needs between ticks. */
public final class FarmState {
    public final UUID player;

    /** Master switch, flipped by the keybind or {@code /mf toggle}. */
    public boolean enabled;

    /** How far from the player the farm looks, in blocks. */
    public int radius = 6;

    /** How many mushroom sites the farm tries to keep planted at once. */
    public int targetPlants = 3;

    /** Move harvested mushrooms into a nearby chest. */
    public boolean autoDeposit = true;

    /** Spend experience levels to repair the axe. */
    public boolean autoRepair = true;

    /** Cached chest position: a full radius sweep through block entities is the worker's most expensive action. */
    public BlockPos chestPos;

    /** True once the "no experience levels" line has been sent, so it does not repeat every two seconds. */
    public boolean warnedNoXp;

    /** Counts worker cycles, used to throttle the chest pass and the chatty messages. */
    public int cycles;

    /** Last time a status line was sent, in world ticks, so failures cannot spam the action bar. */
    public long lastMessageTick;

    public FarmState(UUID player) {
        this.player = player;
    }
}
