package com.m13.finderskeepers.hunt;

import com.m13.finderskeepers.FindersKeepers;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Present heads that should be taken out of the world but sit in chunks that aren't loaded.
 * They're removed the next time their chunk loads (no forced chunk loading when a hunt ends).
 * Saved to {@code data/pending-removals.yml} so it survives restarts.
 */
public final class PendingRemovals {

    public record Entry(String world, int x, int y, int z, String original) {
        String key() {
            return Placement.blockKey(world, x, y, z);
        }
    }

    private final FindersKeepers plugin;
    private final File file;
    private final Map<String, Map<Long, Map<String, Entry>>> byChunk = new HashMap<>();
    private boolean dirty;

    public PendingRemovals(FindersKeepers plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data/pending-removals.yml");
    }

    public void load() {
        byChunk.clear();
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String line : y.getStringList("blocks")) {
            String[] p = line.split("\\|", 2);
            String[] c = p[0].split(":");
            if (c.length != 4) continue;
            try {
                put(new Entry(c[0], Integer.parseInt(c[1]), Integer.parseInt(c[2]), Integer.parseInt(c[3]),
                        p.length > 1 && !p[1].isEmpty() ? p[1] : null));
            } catch (NumberFormatException ignored) {
            }
        }
    }

    public void add(Placement p) {
        put(new Entry(p.world(), p.x(), p.y(), p.z(), p.original()));
        dirty = true;
    }

    private void put(Entry e) {
        byChunk.computeIfAbsent(e.world(), k -> new HashMap<>())
                .computeIfAbsent(Placement.chunkKey(e.x() >> 4, e.z() >> 4), k -> new HashMap<>())
                .put(e.key(), e);
    }

    /** Removes and returns the entries in a chunk. */
    public List<Entry> takeChunk(String world, long chunkKey) {
        Map<Long, Map<String, Entry>> w = byChunk.get(world);
        if (w == null) return List.of();
        Map<String, Entry> m = w.remove(chunkKey);
        if (m == null) return List.of();
        dirty = true;
        return new ArrayList<>(m.values());
    }

    /** Forget a pending removal (the spot is in use again). */
    public void cancel(String world, int x, int y, int z) {
        Map<Long, Map<String, Entry>> w = byChunk.get(world);
        if (w == null) return;
        Map<String, Entry> m = w.get(Placement.chunkKey(x >> 4, z >> 4));
        if (m != null && m.remove(Placement.blockKey(world, x, y, z)) != null) dirty = true;
    }

    public int size() {
        int n = 0;
        for (Map<Long, Map<String, Entry>> w : byChunk.values()) for (Map<String, Entry> m : w.values()) n += m.size();
        return n;
    }

    public void save() {
        if (!dirty) return;
        List<String> lines = new ArrayList<>();
        for (Map<Long, Map<String, Entry>> w : byChunk.values()) {
            for (Map<String, Entry> m : w.values()) {
                for (Entry e : m.values()) lines.add(e.key() + "|" + (e.original() == null ? "" : e.original()));
            }
        }
        YamlConfiguration y = new YamlConfiguration();
        y.set("blocks", lines);
        try {
            file.getParentFile().mkdirs();
            y.save(file);
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save pending removals: " + e.getMessage());
        }
    }
}
