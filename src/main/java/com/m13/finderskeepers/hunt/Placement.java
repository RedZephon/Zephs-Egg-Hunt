package com.m13.finderskeepers.hunt;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.BlockFace;

/**
 * A present's spot in the world. Hidden presents (placed with the wand) are saved per theme and
 * come back every season; random presents use the same record but live only until found or
 * despawned.
 *
 * @param face     UP for a standing head (or furniture), NORTH/EAST/SOUTH/WEST for a wall head
 * @param rotation standing-head rotation
 * @param yaw      furniture yaw
 * @param original block data that was there before (restored on removal), or null for air
 */
public record Placement(String id, String theme, String tier, String model, String world, int x, int y, int z,
                        BlockFace face, BlockFace rotation, float yaw, String original, boolean random) {

    public Location location() {
        World w = Bukkit.getWorld(world);
        return w == null ? null : new Location(w, x, y, z);
    }

    /** Centre of the block, for effects and furniture. */
    public Location center() {
        Location l = location();
        return l == null ? null : l.add(0.5, 0, 0.5);
    }

    public String blockKey() {
        return blockKey(world, x, y, z);
    }

    public long chunkKey() {
        return chunkKey(x >> 4, z >> 4);
    }

    public static String blockKey(String world, int x, int y, int z) {
        return world + ":" + x + ":" + y + ":" + z;
    }

    public static String blockKey(Location l) {
        return blockKey(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ());
    }

    public static long chunkKey(int cx, int cz) {
        return ((long) cx & 0xffffffffL) | (((long) cz & 0xffffffffL) << 32);
    }
}
