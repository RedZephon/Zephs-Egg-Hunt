package com.m13.finderskeepers.listener;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.Placement;
import com.m13.finderskeepers.model.Heads;
import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.List;

/** Opening presents, protecting them, and keeping them in step with chunk loading. */
public final class PresentListener implements Listener {

    private final FindersKeepers plugin;

    public PresentListener(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    private boolean isPresent(Block b) {
        if (!Heads.isHead(b.getType())) return false;
        String key = Placement.blockKey(b.getLocation());
        return plugin.placements().at(key) != null || plugin.hunts().randomAt(key) != null;
    }

    // ---------------- opening ----------------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || e.getHand() != EquipmentSlot.HAND) return;
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_BLOCK && a != Action.LEFT_CLICK_BLOCK) return;
        if (!Heads.isHead(b.getType())) return;
        if (plugin.wand().themeOf(e.getPlayer().getInventory().getItemInMainHand()) != null) return;
        if (plugin.hunts().handleClick(e.getPlayer(), Placement.blockKey(b.getLocation()))) e.setCancelled(true);
    }

    // ---------------- protection ----------------

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (isPresent(e.getBlock())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(this::isPresent);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(this::isPresent);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (anyPresent(e.getBlocks())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (anyPresent(e.getBlocks())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (isPresent(e.getToBlock())) e.setCancelled(true);
    }

    private boolean anyPresent(List<Block> blocks) {
        for (Block b : blocks) if (isPresent(b)) return true;
        return false;
    }

    // ---------------- chunks and players ----------------

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        plugin.hunts().onChunkLoad(e.getChunk());
    }

    @EventHandler
    public void onChunkUnload(ChunkUnloadEvent e) {
        plugin.hunts().onChunkUnload(e.getChunk());
    }

    @EventHandler
    public void onPlayerChunk(PlayerChunkLoadEvent e) {
        plugin.hunts().onPlayerChunk(e.getPlayer(), e.getChunk());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        int waiting = plugin.claims().count(p.getUniqueId());
        if (waiting > 0) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline()) plugin.messages().send(p, "claim-reminder", plugin.hunts().active(),
                        "count", Integer.toString(plugin.claims().count(p.getUniqueId())));
            }, 60L);
        }
    }
}
