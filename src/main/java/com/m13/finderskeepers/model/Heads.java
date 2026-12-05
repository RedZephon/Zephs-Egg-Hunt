package com.m13.finderskeepers.model;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Skull;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.block.data.Rotatable;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/** Builds textured player-head profiles and block data. HeadDatabase is reached by reflection. */
public final class Heads {

    private static final Map<String, PlayerProfile> PROFILES = new ConcurrentHashMap<>();
    private static final Map<String, ResolvableProfile> RESOLVABLE = new ConcurrentHashMap<>();
    private static final Map<String, String> HDB_CACHE = new ConcurrentHashMap<>();

    private Heads() {}

    /** Base64 texture for a head spec, resolving {@code hdb:} ids. Null if HeadDatabase can't supply it yet. */
    public static String texture(ModelSpec.Head spec, Logger log) {
        if (spec.base64() != null) return spec.base64();
        String cached = HDB_CACHE.get(spec.hdbId());
        if (cached != null) return cached;
        try {
            if (Bukkit.getPluginManager().getPlugin("HeadDatabase") == null) {
                log.warning("hdb:" + spec.hdbId() + " needs the HeadDatabase plugin.");
                return null;
            }
            Class<?> api = Class.forName("me.arcaniax.hdb.api.HeadDatabaseAPI");
            Object inst = api.getConstructor().newInstance();
            Object b64 = api.getMethod("getBase64", String.class).invoke(inst, spec.hdbId());
            if (b64 instanceof String s && !s.isBlank()) {
                HDB_CACHE.put(spec.hdbId(), s);
                return s;
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            log.warning("HeadDatabase lookup for " + spec.hdbId() + " failed: " + e.getMessage());
        }
        return null;
    }

    public static PlayerProfile profile(String base64) {
        return PROFILES.computeIfAbsent(base64, b -> {
            UUID id = UUID.nameUUIDFromBytes(b.getBytes(StandardCharsets.UTF_8));
            PlayerProfile p = Bukkit.createProfile(id, "fk_present");
            p.setProperty(new ProfileProperty("textures", b));
            return p;
        });
    }

    /** The skull-block form of a textured profile. */
    public static ResolvableProfile resolvable(String base64) {
        return RESOLVABLE.computeIfAbsent(base64, b -> ResolvableProfile.resolvableProfile(profile(b)));
    }

    /**
     * Head block data. {@code face} UP = standing head turned to {@code rotation};
     * NORTH/EAST/SOUTH/WEST = wall head facing that way.
     */
    public static BlockData blockData(BlockFace face, BlockFace rotation) {
        if (face == null || face == BlockFace.UP || face == BlockFace.DOWN) {
            BlockData d = Material.PLAYER_HEAD.createBlockData();
            if (d instanceof Rotatable r && rotation != null) {
                try {
                    r.setRotation(rotation);
                } catch (IllegalArgumentException ignored) {
                }
            }
            return d;
        }
        BlockData d = Material.PLAYER_WALL_HEAD.createBlockData();
        if (d instanceof Directional dir) {
            try {
                dir.setFacing(face);
            } catch (IllegalArgumentException ignored) {
            }
        }
        return d;
    }

    /** A detached skull state with a texture, for {@code Player#sendBlockUpdate}. */
    public static Skull fakeSkull(BlockData data, String base64) {
        Skull skull = (Skull) data.createBlockState();
        skull.setProfile(resolvable(base64));
        return skull;
    }

    public static boolean isHead(Material m) {
        return m == Material.PLAYER_HEAD || m == Material.PLAYER_WALL_HEAD;
    }

    /** One of the 16 standing-head rotations, from a player's yaw (head faces the player). */
    public static BlockFace rotationFromYaw(float yaw) {
        BlockFace[] faces = {
                BlockFace.SOUTH, BlockFace.SOUTH_SOUTH_WEST, BlockFace.SOUTH_WEST, BlockFace.WEST_SOUTH_WEST,
                BlockFace.WEST, BlockFace.WEST_NORTH_WEST, BlockFace.NORTH_WEST, BlockFace.NORTH_NORTH_WEST,
                BlockFace.NORTH, BlockFace.NORTH_NORTH_EAST, BlockFace.NORTH_EAST, BlockFace.EAST_NORTH_EAST,
                BlockFace.EAST, BlockFace.EAST_SOUTH_EAST, BlockFace.SOUTH_EAST, BlockFace.SOUTH_SOUTH_EAST};
        float y = ((yaw % 360) + 360) % 360;
        int i = Math.round(y / 22.5f) % 16;
        // face back towards the player
        return faces[(i + 8) % 16];
    }
}
