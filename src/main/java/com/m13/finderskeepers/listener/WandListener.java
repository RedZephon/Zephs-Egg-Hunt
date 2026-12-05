package com.m13.finderskeepers.listener;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.Placement;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Hiding and removing presents with the admin wand. */
public final class WandListener implements Listener {

    private final FindersKeepers plugin;

    public WandListener(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (plugin.wand().themeOf(hand) == null) return;
        e.setCancelled(true);
        if (!p.hasPermission("finderskeepers.admin")) return;
        Action a = e.getAction();
        if (a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null) {
            Placement existing = plugin.placements().at(Placement.blockKey(e.getClickedBlock().getLocation()));
            if (existing != null) {
                p.sendMessage(com.m13.finderskeepers.util.Text.parse("<gray>" + existing.theme() + " present #" + existing.id()
                        + ", tier " + existing.tier() + ", model " + existing.model()));
                return;
            }
            plugin.wand().place(p, hand, e.getClickedBlock(), e.getBlockFace());
        } else if (a == Action.LEFT_CLICK_BLOCK || a == Action.LEFT_CLICK_AIR) {
            plugin.wand().removeLookedAt(p, hand);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (plugin.wand().themeOf(e.getPlayer().getInventory().getItemInMainHand()) != null) e.setCancelled(true);
    }
}
