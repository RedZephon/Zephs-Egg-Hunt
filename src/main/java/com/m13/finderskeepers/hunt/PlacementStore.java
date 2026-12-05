package com.m13.finderskeepers.hunt;

import com.m13.finderskeepers.FindersKeepers;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Hidden presents placed with the wand, one file per theme in {@code data/placements/}. These
 * outlive a season: when the theme runs again next year, the same presents come back.
 */
public final class PlacementStore {

    private final FindersKeepers plugin;
    private final File dir;
    private final Map<String, Map<String, Placement>> byTheme = new HashMap<>();
    private final Map<String, Placement> byBlock = new HashMap<>();
    private final Map<String, Map<Long, List<Placement>>> byChunk = new HashMap<>();
    private final Set<String> dirty = new HashSet<>();

    public PlacementStore(FindersKeepers plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "data/placements");
    }

    public void loadAll() {
        byTheme.clear();
        byBlock.clear();
        byChunk.clear();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return;
        int total = 0;
        for (File f : files) {
            String theme = f.getName().substring(0, f.getName().length() - 4).toLowerCase(Locale.ROOT);
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            ConfigurationSection s = y.getConfigurationSection("presents");
            if (s == null) continue;
            for (String id : s.getKeys(false)) {
                ConfigurationSection p = s.getConfigurationSection(id);
                if (p == null) continue;
                try {
                    index(new Placement(id, theme, p.getString("tier"), p.getString("model"), p.getString("world"),
                            p.getInt("x"), p.getInt("y"), p.getInt("z"),
                            BlockFace.valueOf(p.getString("face", "UP")),
                            BlockFace.valueOf(p.getString("rotation", "SOUTH")),
                            (float) p.getDouble("yaw", 0), p.getString("original"), false));
                    total++;
                } catch (RuntimeException e) {
                    plugin.getLogger().warning("Skipped bad present " + id + " in " + f.getName() + ": " + e.getMessage());
                }
            }
        }
        plugin.getLogger().info("Loaded " + total + " hidden present spot(s).");
    }

    private void index(Placement p) {
        byTheme.computeIfAbsent(p.theme(), k -> new LinkedHashMap<>()).put(p.id(), p);
        byBlock.put(p.blockKey(), p);
        byChunk.computeIfAbsent(p.world(), k -> new HashMap<>())
                .computeIfAbsent(p.chunkKey(), k -> new ArrayList<>()).add(p);
    }

    public void add(Placement p) {
        index(p);
        dirty.add(p.theme());
    }

    public void remove(Placement p) {
        Map<String, Placement> m = byTheme.get(p.theme());
        if (m != null) m.remove(p.id());
        byBlock.remove(p.blockKey());
        Map<Long, List<Placement>> w = byChunk.get(p.world());
        if (w != null) {
            List<Placement> l = w.get(p.chunkKey());
            if (l != null) l.removeIf(x -> x.id().equals(p.id()));
        }
        dirty.add(p.theme());
    }

    public Placement at(String blockKey) {
        return byBlock.get(blockKey);
    }

    public Placement get(String theme, String id) {
        Map<String, Placement> m = byTheme.get(theme);
        return m == null ? null : m.get(id);
    }

    public List<Placement> inChunk(String world, long chunkKey) {
        Map<Long, List<Placement>> w = byChunk.get(world);
        if (w == null) return List.of();
        List<Placement> l = w.get(chunkKey);
        return l == null ? List.of() : List.copyOf(l);
    }

    public Collection<Placement> forTheme(String theme) {
        Map<String, Placement> m = byTheme.get(theme);
        return m == null ? List.of() : List.copyOf(m.values());
    }

    public int count(String theme) {
        Map<String, Placement> m = byTheme.get(theme);
        return m == null ? 0 : m.size();
    }

    public void saveDirty() {
        for (String theme : new ArrayList<>(dirty)) save(theme);
    }

    public void save(String theme) {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of(
                "Hidden " + theme + " presents placed with /hunt wand. Edit with the wand, not by hand."));
        for (Placement p : forTheme(theme)) {
            String b = "presents." + p.id() + ".";
            y.set(b + "tier", p.tier());
            y.set(b + "model", p.model());
            y.set(b + "world", p.world());
            y.set(b + "x", p.x());
            y.set(b + "y", p.y());
            y.set(b + "z", p.z());
            y.set(b + "face", p.face().name());
            y.set(b + "rotation", p.rotation().name());
            y.set(b + "yaw", (double) p.yaw());
            if (p.original() != null) y.set(b + "original", p.original());
        }
        try {
            dir.mkdirs();
            y.save(new File(dir, theme + ".yml"));
            dirty.remove(theme);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save " + theme + " presents: " + e.getMessage());
        }
    }
}
