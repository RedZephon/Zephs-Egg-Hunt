package com.m13.egghunt.listeners;

import com.m13.egghunt.EggHuntPlugin;
import com.m13.egghunt.managers.EggVisualManager;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;

/**
 * Re-sends claimed egg visuals via ProtocolLib on join AND on world change.
 * World change is needed because entity IDs change across world unloads,
 * and chunks load fresh after dimension travel.
 */
public class PlayerJoinListener implements Listener {

    private static final long DELAY_TICKS = 10L;

    private final EggHuntPlugin plugin;

    public PlayerJoinListener(EggHuntPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        scheduleApply(event.getPlayer());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent event) {
        scheduleApply(event.getPlayer());
    }

    private void scheduleApply(Player player) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            EggVisualManager visualManager = plugin.getEggVisualManager();
            if (visualManager != null) {
                visualManager.applyAllForPlayer(player);
            }
        }, DELAY_TICKS);
    }
}
