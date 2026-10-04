package com.m13.egghunt.listeners;

import com.destroystokyo.paper.event.entity.EntityAddToWorldEvent;
import com.m13.egghunt.EggHuntPlugin;
import com.m13.egghunt.managers.AdminEggManager;
import com.m13.egghunt.models.AdminEgg;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

/**
 * Keeps admin-egg entity IDs in sync. When chunks/worlds reload, Bukkit
 * assigns the (same UUID) entity a NEW runtime entity id. Without this
 * the ProtocolLib packet listener can't recognize it and the per-player
 * "claimed" texture swap silently fails.
 *
 * Also re-applies claim visuals to nearby players when an egg loads.
 */
public class AdminEggEntityListener implements Listener {

    private final EggHuntPlugin plugin;
    private final AdminEggManager adminManager;

    public AdminEggEntityListener(EggHuntPlugin plugin, AdminEggManager adminManager) {
        this.plugin = plugin;
        this.adminManager = adminManager;
    }

    @EventHandler
    public void onEntityLoad(EntityAddToWorldEvent event) {
        Entity ent = event.getEntity();
        if (!(ent instanceof ItemDisplay)) return;
        AdminEgg egg = adminManager.getByEntityUuid(ent.getUniqueId());
        if (egg == null) return;

        adminManager.updateEntityId(egg, ent.getEntityId());

        // Push claimed visual to nearby online players who already claimed this egg.
        // Run on next tick so client has the new entity id.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            var visuals = plugin.getEggVisualManager();
            if (visuals == null) return;
            AdminEgg current = adminManager.getByEntityUuid(ent.getUniqueId());
            if (current == null) return;
            for (Player p : ent.getWorld().getPlayers()) {
                if (current.hasClaimed(p.getUniqueId())) {
                    visuals.sendClaimedVisual(p, current);
                }
            }
        }, 2L);
    }
}
