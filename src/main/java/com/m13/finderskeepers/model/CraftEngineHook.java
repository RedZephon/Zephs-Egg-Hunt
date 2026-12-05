package com.m13.finderskeepers.model;

import net.momirealms.craftengine.bukkit.api.CraftEngineFurniture;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import net.momirealms.craftengine.core.util.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.inventory.ItemStack;

/**
 * All CraftEngine calls live here. Callers check {@link #available()} first, so this class (and
 * CraftEngine's) is only loaded when CraftEngine is installed.
 */
public final class CraftEngineHook {

    private CraftEngineHook() {}

    public static boolean available() {
        return Bukkit.getPluginManager().isPluginEnabled("CraftEngine");
    }

    /** @return the furniture's base entity, or null if the id is unknown */
    public static Entity placeFurniture(Location loc, String id, float yaw) {
        Location at = loc.clone();
        at.setYaw(yaw);
        Key key = Key.of(id);
        if (CraftEngineFurniture.byId(key) == null) return null;
        BukkitFurniture f = CraftEngineFurniture.place(at, key);
        return f == null ? null : f.bukkitEntity();
    }

    public static boolean furnitureExists(String id) {
        return CraftEngineFurniture.byId(Key.of(id)) != null;
    }

    public static void removeFurniture(Entity base) {
        if (base == null || !base.isValid()) return;
        // no loot drop, no break effects
        CraftEngineFurniture.remove(base, false, false);
    }

    public static ItemStack buildItem(String id) {
        BukkitItemDefinition def = CraftEngineItems.byId(Key.of(id));
        return def == null ? null : def.buildBukkitItem();
    }

    public static boolean itemExists(String id) {
        return CraftEngineItems.byId(Key.of(id)) != null;
    }
}
