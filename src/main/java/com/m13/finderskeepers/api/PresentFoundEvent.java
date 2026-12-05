package com.m13.finderskeepers.api;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
import org.bukkit.event.player.PlayerEvent;
import org.jetbrains.annotations.NotNull;

/** A player is about to open a present. Cancel to stop it (no rewards, not counted). */
public final class PresentFoundEvent extends PlayerEvent implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String theme;
    private final String season;
    private final String presentId;
    private final String tier;
    private final boolean random;
    private final Location location;
    private boolean cancelled;

    public PresentFoundEvent(Player player, String theme, String season, String presentId, String tier,
                             boolean random, Location location) {
        super(player);
        this.theme = theme;
        this.season = season;
        this.presentId = presentId;
        this.tier = tier;
        this.random = random;
        this.location = location;
    }

    public String getTheme() { return theme; }

    public String getSeason() { return season; }

    public String getPresentId() { return presentId; }

    public String getTier() { return tier; }

    /** True for a random spawn, false for a hidden (wand-placed) present. */
    public boolean isRandom() { return random; }

    public Location getLocation() { return location == null ? null : location.clone(); }

    @Override
    public boolean isCancelled() { return cancelled; }

    @Override
    public void setCancelled(boolean cancel) { this.cancelled = cancel; }

    @Override
    public @NotNull HandlerList getHandlers() { return HANDLERS; }

    public static HandlerList getHandlerList() { return HANDLERS; }
}
