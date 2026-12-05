package com.m13.finderskeepers.listener;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.Placement;
import net.momirealms.craftengine.bukkit.api.event.FurnitureBreakEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureHitEvent;
import net.momirealms.craftengine.bukkit.api.event.FurnitureInteractEvent;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/** Opening and protecting CraftEngine furniture presents. Registered only when CraftEngine is installed. */
public final class CraftEngineListener implements Listener {

    private final FindersKeepers plugin;

    public CraftEngineListener(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    private String keyOf(BukkitFurniture f) {
        Entity base = f.bukkitEntity();
        return base == null ? null : plugin.models().blockKeyOfFurniture(base);
    }

    private boolean holdingWand(Player p) {
        return plugin.wand().themeOf(p.getInventory().getItemInMainHand()) != null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(FurnitureInteractEvent e) {
        String key = keyOf(e.furniture());
        if (key == null) return;
        e.setCancelled(true);
        if (holdingWand(e.player())) {
            Placement p = plugin.placements().at(key);
            if (p != null) e.player().sendMessage(com.m13.finderskeepers.util.Text.parse("<gray>" + p.theme()
                    + " present #" + p.id() + ", tier " + p.tier() + ", model " + p.model()));
            return;
        }
        plugin.hunts().handleClick(e.player(), key);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onHit(FurnitureHitEvent e) {
        String key = keyOf(e.furniture());
        if (key == null) return;
        e.setCancelled(true);
        if (holdingWand(e.player())) {
            if (!e.player().hasPermission("finderskeepers.admin")) return;
            Placement p = plugin.placements().at(key);
            if (p != null) plugin.wand().remove(e.player(), p);
            return;
        }
        plugin.hunts().handleClick(e.player(), key);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBreak(FurnitureBreakEvent e) {
        if (keyOf(e.furniture()) != null) e.setCancelled(true);
    }
}
