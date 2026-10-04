package com.m13.egghunt.managers;

import com.m13.egghunt.EggHuntPlugin;
import com.m13.egghunt.models.EggTier;
import com.m13.egghunt.models.PlacedEgg;
import com.nexomc.nexo.api.NexoFurniture;
import org.bukkit.*;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Mode 2: Nexo furniture eggs that auto-spawn near players.
 * Single-use -- removed from the world on claim or after timeout.
 */
public class PlayerEggSpawner {

    private final EggHuntPlugin plugin;
    private final TierManager tierManager;
    private final Map<UUID, PlacedEgg> eggs = new ConcurrentHashMap<>();

    private BukkitTask spawnTask;
    private BukkitTask despawnTask;
    private BukkitTask particleTask;
    private BukkitTask soundTask;

    public PlayerEggSpawner(EggHuntPlugin plugin, TierManager tierManager) {
        this.plugin = plugin;
        this.tierManager = tierManager;
    }

    // ---- Lifecycle ----

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("player-spawning.enabled", true)) return;

        long spawnTicks = plugin.getConfig().getInt("player-spawning.interval-seconds", 300) * 20L;

        spawnTask = Bukkit.getScheduler().runTaskTimer(plugin, this::rollForAll, spawnTicks, spawnTicks);
        despawnTask = Bukkit.getScheduler().runTaskTimer(plugin, this::checkDespawns, 100L, 100L);

        // Optional ambient effects to help players spot nearby eggs
        int particleTicks = plugin.getConfig().getInt("player-spawning.particle-interval-ticks", 30);
        if (particleTicks > 0) {
            particleTask = Bukkit.getScheduler().runTaskTimer(plugin, this::pulseParticles, particleTicks, particleTicks);
        }
        int soundTicks = plugin.getConfig().getInt("player-spawning.sound-interval-ticks", 100);
        if (soundTicks > 0) {
            soundTask = Bukkit.getScheduler().runTaskTimer(plugin, this::pulseSound, soundTicks, soundTicks);
        }

        plugin.getLogger().info("Player egg spawner started.");
    }

    public void stop() {
        if (spawnTask != null) { spawnTask.cancel(); spawnTask = null; }
        if (despawnTask != null) { despawnTask.cancel(); despawnTask = null; }
        if (particleTask != null) { particleTask.cancel(); particleTask = null; }
        if (soundTask != null) { soundTask.cancel(); soundTask = null; }
    }

    // ---- Spawn Logic ----

    private void rollForAll() {
        if (!plugin.isEventActive()) return;
        int max = plugin.getConfig().getInt("player-spawning.max-active-eggs", 50);
        if (eggs.size() >= max) return;
        double chance = plugin.getConfig().getDouble("player-spawning.chance-per-player", 0.35);
        boolean debug = plugin.getConfig().getBoolean("player-spawning.debug", false);

        if (debug) plugin.getLogger().info("[debug] rollForAll: active=" + eggs.size() + "/" + max
                + " chance=" + chance + " players=" + Bukkit.getOnlinePlayers().size());

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.hasPermission("egghunt.collect")) {
                if (debug) plugin.getLogger().info("[debug] skip " + player.getName() + ": no permission");
                continue;
            }
            if (!plugin.isInEventWorld(player)) {
                if (debug) plugin.getLogger().info("[debug] skip " + player.getName()
                        + ": not in event world (" + player.getWorld().getName() + ")");
                continue;
            }
            if (eggs.size() >= max) break;
            double roll = ThreadLocalRandom.current().nextDouble();
            if (roll < chance) {
                if (debug) plugin.getLogger().info("[debug] roll passed for " + player.getName()
                        + " (" + String.format("%.2f", roll) + " < " + chance + ")");
                spawnNear(player);
            } else if (debug) {
                plugin.getLogger().info("[debug] roll failed for " + player.getName()
                        + " (" + String.format("%.2f", roll) + " >= " + chance + ")");
            }
        }
    }

    private void spawnNear(Player player) {
        Location origin = player.getLocation();
        int minDist = plugin.getConfig().getInt("player-spawning.min-distance", 8);
        int maxDist = plugin.getConfig().getInt("player-spawning.max-distance", 30);
        boolean debug = plugin.getConfig().getBoolean("player-spawning.debug", false);

        Location spawnLoc = null;
        int attempts = 25;
        for (int attempt = 0; attempt < attempts; attempt++) {
            double angle = ThreadLocalRandom.current().nextDouble(2 * Math.PI);
            int dist = ThreadLocalRandom.current().nextInt(minDist, maxDist + 1);
            int x = origin.getBlockX() + (int) (Math.cos(angle) * dist);
            int z = origin.getBlockZ() + (int) (Math.sin(angle) * dist);

            Block highest = origin.getWorld().getHighestBlockAt(x, z);
            Material type = highest.getType();
            // Reject liquids, non-solid, and non-occluding (leaves, slabs, snow layers, fences)
            if (!type.isSolid()) continue;
            if (!type.isOccluding()) continue;
            if (highest.isLiquid()) continue;
            if (!highest.getRelative(BlockFace.UP).getType().isAir()) continue;
            spawnLoc = highest.getRelative(BlockFace.UP).getLocation().add(0.5, 0, 0.5);
            break;
        }
        if (spawnLoc == null) {
            if (debug) plugin.getLogger().info("[debug] no valid spawn location for "
                    + player.getName() + " after " + attempts + " attempts");
            return;
        }

        EggTier tier = tierManager.randomTier();
        String nexoId = tier.randomNexoId();
        float yaw = ThreadLocalRandom.current().nextFloat() * 360f;

        try {
            Entity entity = NexoFurniture.place(nexoId, spawnLoc, yaw, BlockFace.UP);
            if (entity == null) {
                plugin.getLogger().warning("Nexo returned null for player egg: " + nexoId);
                return;
            }
            entity.setInvulnerable(true);
            // Ephemeral: vanish on chunk unload / server restart so they can never become orphans
            entity.setPersistent(false);

            eggs.put(entity.getUniqueId(), new PlacedEgg(
                    entity.getUniqueId(), tier.key(), spawnLoc, System.currentTimeMillis()));

            if (plugin.getConfig().getBoolean("player-spawning.notify-player", true)) {
                player.sendMessage(plugin.playerMsg("spawned-near"));
            }
            if (debug) plugin.getLogger().info("[debug] spawned " + nexoId + " for "
                    + player.getName() + " at " + spawnLoc.getBlockX() + "," + spawnLoc.getBlockY()
                    + "," + spawnLoc.getBlockZ());
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to spawn player egg: " + e.getMessage());
        }
    }

    // ---- Ambient Effects (optional hints) ----

    private void pulseParticles() {
        String pStr = plugin.getConfig().getString("player-spawning.particle", "ENCHANT");
        if (pStr.equalsIgnoreCase("NONE")) return;
        Particle particle;
        try { particle = Particle.valueOf(pStr.toUpperCase()); }
        catch (IllegalArgumentException e) { particle = Particle.ENCHANT; }

        for (PlacedEgg egg : eggs.values()) {
            Location loc = egg.location();
            if (loc == null || loc.getWorld() == null) continue;
            boolean nearby = false;
            for (Player p : loc.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(loc) < 1024) { nearby = true; break; }
            }
            if (!nearby) continue;
            loc.getWorld().spawnParticle(particle, loc.clone().add(0, 0.6, 0), 5, 0.2, 0.2, 0.2, 0.02);
        }
    }

    private void pulseSound() {
        String sStr = plugin.getConfig().getString("player-spawning.ambient-sound", "block.amethyst_block.chime");
        if (sStr.equalsIgnoreCase("NONE")) return;
        Sound sound = EggHuntPlugin.resolveSound(sStr);
        if (sound == null) return;
        float vol = (float) plugin.getConfig().getDouble("player-spawning.sound-volume", 0.3);
        float pitch = (float) plugin.getConfig().getDouble("player-spawning.sound-pitch", 1.5);

        for (PlacedEgg egg : eggs.values()) {
            Location loc = egg.location();
            if (loc == null || loc.getWorld() == null) continue;
            for (Player p : loc.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(loc) < 256) p.playSound(loc, sound, vol, pitch);
            }
        }
    }

    // ---- Despawn ----

    private void checkDespawns() {
        int despawnMs = plugin.getConfig().getInt("player-spawning.despawn-seconds", 180) * 1000;
        long now = System.currentTimeMillis();

        var it = eggs.entrySet().iterator();
        while (it.hasNext()) {
            PlacedEgg egg = it.next().getValue();
            if ((now - egg.placedAt()) > despawnMs) {
                Location loc = egg.location();
                final UUID uuid = egg.entityUuid();
                if (loc != null && loc.getWorld() != null) {
                    World w = loc.getWorld();
                    Entity entity = w.getEntity(uuid);
                    if (entity != null && entity.isValid()) {
                        removeRandomEntity(w, entity);
                        notifyNearby(loc);
                    } else {
                        // Chunk likely unloaded -- async-load and remove there to prevent orphans
                        w.getChunkAtAsync(loc).thenAccept(chunk -> {
                            Entity e2 = w.getEntity(uuid);
                            if (e2 != null && e2.isValid()) {
                                removeRandomEntity(w, e2);
                            }
                            notifyNearby(loc);
                        });
                    }
                }
                it.remove();
            }
        }
    }

    private void removeRandomEntity(World world, Entity entity) {
        world.spawnParticle(Particle.CLOUD,
                entity.getLocation().add(0, 0.3, 0), 8, 0.2, 0.2, 0.2, 0.02);
        NexoFurniture.remove(entity, null);
    }

    private void notifyNearby(Location loc) {
        if (loc == null || loc.getWorld() == null) return;
        String despawnMsg = plugin.playerMsg("egg-despawned");
        for (Player p : loc.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(loc) < 1024) { // 32 blocks
                p.sendMessage(despawnMsg);
            }
        }
    }

    // ---- Lookup ----

    public PlacedEgg getEgg(UUID uuid) { return eggs.get(uuid); }
    public PlacedEgg removeEgg(UUID uuid) { return eggs.remove(uuid); }
    public boolean isPlayerEgg(UUID uuid) { return eggs.containsKey(uuid); }
    public int count() { return eggs.size(); }

    public int clearAll() {
        int c = eggs.size();
        for (PlacedEgg egg : eggs.values()) {
            if (egg.location() != null && egg.location().getWorld() != null) {
                Entity e = egg.location().getWorld().getEntity(egg.entityUuid());
                if (e != null && e.isValid()) NexoFurniture.remove(e, null);
            }
        }
        eggs.clear();
        return c;
    }
}
