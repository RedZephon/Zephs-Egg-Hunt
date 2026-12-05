package com.m13.finderskeepers.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/** A hunt ended. */
public final class HuntStopEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String theme;
    private final String season;

    public HuntStopEvent(String theme, String season) {
        this.theme = theme;
        this.season = season;
    }

    public String getTheme() { return theme; }

    public String getSeason() { return season; }

    @Override
    public @NotNull HandlerList getHandlers() { return HANDLERS; }

    public static HandlerList getHandlerList() { return HANDLERS; }
}
