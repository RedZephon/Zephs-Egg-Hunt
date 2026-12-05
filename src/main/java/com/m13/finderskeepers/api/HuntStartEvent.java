package com.m13.finderskeepers.api;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jetbrains.annotations.NotNull;

/** A hunt started (by the calendar or /hunt start). */
public final class HuntStartEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();
    private final String theme;
    private final String season;
    private final boolean manual;

    public HuntStartEvent(String theme, String season, boolean manual) {
        this.theme = theme;
        this.season = season;
        this.manual = manual;
    }

    /** Theme id, e.g. {@code christmas}. */
    public String getTheme() { return theme; }

    /** Season id, e.g. {@code christmas-2026}. */
    public String getSeason() { return season; }

    public boolean isManual() { return manual; }

    @Override
    public @NotNull HandlerList getHandlers() { return HANDLERS; }

    public static HandlerList getHandlerList() { return HANDLERS; }
}
