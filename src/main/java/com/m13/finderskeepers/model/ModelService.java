package com.m13.finderskeepers.model;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.Placement;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Skull;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Puts presents into the world and takes them out again.
 *
 * <p>Head presents are real player-head blocks, so every client (Bedrock through Geyser too) sees
 * them. The per-player "opened" look is a fake block sent only to that player.
 *
 * <p>CraftEngine presents are furniture placed when their chunk loads and removed when the hunt
 * stops. They're tracked by block key; the furniture entity itself is not saved by the plugin.
 */
public final class ModelService {

    private final FindersKeepers plugin;
    /** blockKey -> furniture base entity for CraftEngine presents currently in the world. */
    private final Map<String, UUID> furniture = new HashMap<>();
    /** blockKey -> overlay furniture entity (opened look, shown only to finders). */
    private final Map<String, UUID> overlays = new HashMap<>();

    public ModelService(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    // ---------------- placing ----------------

    /**
     * Places the present's model at its spot. The chunk must be loaded.
     *
     * @return false if the model can't be built (missing texture, unknown furniture, CraftEngine absent)
     */
    public boolean materialize(Placement p) {
        Location loc = p.location();
        if (loc == null) return false;
        ModelSpec spec;
        try {
            spec = ModelSpec.parse(p.model());
        } catch (IllegalArgumentException e) {
            plugin.getLogger().warning("Present " + p.id() + ": " + e.getMessage());
            return false;
        }
        Block block = loc.getBlock();
        switch (spec) {
            case ModelSpec.Head head -> {
                String b64 = Heads.texture(head, plugin.getLogger());
                if (b64 == null) return false;
                BlockData data = Heads.blockData(p.face(), p.rotation());
                if (!block.getBlockData().matches(data) || !(block.getState() instanceof Skull)) {
                    block.setBlockData(data, false);
                }
                if (block.getState() instanceof Skull skull) {
                    skull.setProfile(Heads.resolvable(b64));
                    skull.update(true, false);
                }
                return true;
            }
            case ModelSpec.Furniture f -> {
                if (!CraftEngineHook.available()) {
                    plugin.getLogger().warning("Present " + p.id() + " uses " + f.id() + " but CraftEngine isn't running.");
                    return false;
                }
                if (isFurniturePresent(p.blockKey())) return true;
                Entity e = CraftEngineHook.placeFurniture(p.center(), f.id(), p.yaw());
                if (e == null) {
                    plugin.getLogger().warning("Present " + p.id() + ": CraftEngine has no furniture called " + f.id());
                    return false;
                }
                e.setPersistent(false);
                furniture.put(p.blockKey(), e.getUniqueId());
                return true;
            }
            default -> {
                plugin.getLogger().warning("Present " + p.id() + " has model '" + p.model() + "', which only works as opened-model.");
                return false;
            }
        }
    }

    private boolean isFurniturePresent(String key) {
        UUID id = furniture.get(key);
        if (id == null) return false;
        Entity e = Bukkit.getEntity(id);
        return e != null && e.isValid();
    }

    /** Takes the present out of the world, putting back whatever block was there. Chunk must be loaded. */
    public void dematerialize(Placement p) {
        removeOverlay(p.blockKey());
        UUID fid = furniture.remove(p.blockKey());
        if (fid != null) {
            Entity e = Bukkit.getEntity(fid);
            if (e != null && CraftEngineHook.available()) CraftEngineHook.removeFurniture(e);
            else if (e != null) e.remove();
            return;
        }
        World w = Bukkit.getWorld(p.world());
        if (w == null) return;
        restoreBlock(w.getBlockAt(p.x(), p.y(), p.z()), p.original());
    }

    /** Restores a head block to what it was before (air if unknown). Leaves non-head blocks alone. */
    public void restoreBlock(Block b, String original) {
        if (!Heads.isHead(b.getType())) return;
        BlockData data = Material.AIR.createBlockData();
        if (original != null) {
            try {
                data = Bukkit.createBlockData(original);
            } catch (IllegalArgumentException ignored) {
            }
        }
        b.setBlockData(data, false);
    }

    /** True if the spot currently shows this present (a head block, or tracked furniture). */
    public boolean isMaterialized(Placement p) {
        if (furniture.containsKey(p.blockKey())) return isFurniturePresent(p.blockKey());
        Location l = p.location();
        return l != null && l.isChunkLoaded() && Heads.isHead(l.getBlock().getType());
    }

    /** Placement whose furniture is this entity (base or overlay), or null. */
    public String blockKeyOfFurniture(Entity e) {
        UUID id = e.getUniqueId();
        for (Map.Entry<String, UUID> en : furniture.entrySet()) if (en.getValue().equals(id)) return en.getKey();
        for (Map.Entry<String, UUID> en : overlays.entrySet()) if (en.getValue().equals(id)) return en.getKey();
        return null;
    }

    // ---------------- per-player opened look ----------------

    /**
     * Shows a found present as opened to one player only: a different head, the present hidden,
     * or (furniture) the present swapped for the opened furniture.
     */
    public void showOpened(Player player, Placement p, String openedModel) {
        ModelSpec spec;
        try {
            spec = ModelSpec.parse(openedModel);
        } catch (IllegalArgumentException e) {
            return;
        }
        if (spec instanceof ModelSpec.Same) return;
        Location loc = p.location();
        if (loc == null || !loc.getWorld().equals(player.getWorld())) return;
        if (!loc.isChunkLoaded()) return;

        UUID fid = furniture.get(p.blockKey());
        if (fid != null) {
            Entity base = Bukkit.getEntity(fid);
            if (base == null) return;
            switch (spec) {
                case ModelSpec.Hide h -> hideFurniture(player, base);
                case ModelSpec.Furniture f -> {
                    hideFurniture(player, base);
                    Entity overlay = overlay(p, f.id());
                    if (overlay != null) showFurniture(player, overlay);
                }
                case ModelSpec.Head head -> {
                    // furniture present with a head as the opened look: hide the furniture, show a fake head
                    hideFurniture(player, base);
                    sendFakeHead(player, p, head);
                }
                default -> {}
            }
            return;
        }

        switch (spec) {
            case ModelSpec.Hide h -> player.sendBlockChange(loc, Material.AIR.createBlockData());
            case ModelSpec.Head head -> sendFakeHead(player, p, head);
            case ModelSpec.Furniture f -> {
                Entity overlay = overlay(p, f.id());
                if (overlay != null) {
                    player.sendBlockChange(loc, Material.AIR.createBlockData());
                    showFurniture(player, overlay);
                }
            }
            default -> {}
        }
    }

    private void sendFakeHead(Player player, Placement p, ModelSpec.Head head) {
        String b64 = Heads.texture(head, plugin.getLogger());
        if (b64 == null) return;
        Location loc = p.location();
        BlockData data = Heads.blockData(p.face(), p.rotation());
        player.sendBlockChange(loc, data);
        Skull fake = Heads.fakeSkull(data, b64);
        // a detached state has no location; sendBlockUpdate takes the location separately
        player.sendBlockUpdate(loc, fake);
    }

    private void hideFurniture(Player player, Entity base) {
        player.hideEntity(plugin, base);
        for (Entity passenger : base.getPassengers()) player.hideEntity(plugin, passenger);
    }

    private void showFurniture(Player player, Entity e) {
        player.showEntity(plugin, e);
        for (Entity passenger : e.getPassengers()) player.showEntity(plugin, passenger);
    }

    /** Opened-look furniture at the present's spot, hidden from everyone by default. */
    private Entity overlay(Placement p, String id) {
        UUID existing = overlays.get(p.blockKey());
        if (existing != null) {
            Entity e = Bukkit.getEntity(existing);
            if (e != null && e.isValid()) return e;
        }
        if (!CraftEngineHook.available()) return null;
        Entity e = CraftEngineHook.placeFurniture(p.center(), id, p.yaw());
        if (e == null) return null;
        e.setPersistent(false);
        e.setVisibleByDefault(false);
        for (Entity passenger : e.getPassengers()) passenger.setVisibleByDefault(false);
        overlays.put(p.blockKey(), e.getUniqueId());
        return e;
    }

    private void removeOverlay(String key) {
        UUID id = overlays.remove(key);
        if (id == null) return;
        Entity e = Bukkit.getEntity(id);
        if (e == null) return;
        if (CraftEngineHook.available()) CraftEngineHook.removeFurniture(e);
        else e.remove();
    }

    /** Forget furniture whose chunk unloaded (it wasn't saved, so it's gone). */
    public void forgetChunk(String world, long chunkKey, java.util.Collection<Placement> placements) {
        for (Placement p : placements) {
            furniture.remove(p.blockKey());
            overlays.remove(p.blockKey());
        }
    }

    /** True if a block state at this spot is one of our heads, for safety checks. */
    public static boolean isHeadState(BlockState s) {
        return s instanceof Skull;
    }
}
