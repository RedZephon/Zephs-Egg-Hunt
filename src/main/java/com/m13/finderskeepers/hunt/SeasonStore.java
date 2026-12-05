package com.m13.finderskeepers.hunt;

import com.m13.finderskeepers.FindersKeepers;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Per-season progress and leaderboards, one file per season in {@code data/seasons/}
 * ({@code christmas-2026.yml}). A season is one run of a theme; hidden presents can be found
 * again next season.
 */
public final class SeasonStore {

    /** One player's progress in one season. */
    public static final class Progress {
        public String name;
        public final Set<String> hidden = new HashSet<>();
        public int random;
        /** Count carried over from an import (the old EggHunt leaderboard). */
        public int imported;

        public int total() {
            return hidden.size() + random + imported;
        }
    }

    public static final class Season {
        public final String id;
        public final String theme;
        public final int year;
        public final Map<UUID, Progress> players = new LinkedHashMap<>();
        boolean dirty;

        Season(String id, String theme, int year) {
            this.id = id;
            this.theme = theme;
            this.year = year;
        }

        public Progress progress(UUID player) {
            return players.get(player);
        }

        public Progress progressOrCreate(UUID player, String name) {
            Progress p = players.computeIfAbsent(player, k -> new Progress());
            if (name != null) p.name = name;
            dirty = true;
            return p;
        }

        public int count(UUID player) {
            Progress p = players.get(player);
            return p == null ? 0 : p.total();
        }

        public int totalFound() {
            int n = 0;
            for (Progress p : players.values()) n += p.total();
            return n;
        }

        /** Players with at least one find, best first (ties by name). */
        public List<Map.Entry<UUID, Progress>> ranked() {
            List<Map.Entry<UUID, Progress>> out = new ArrayList<>();
            for (Map.Entry<UUID, Progress> e : players.entrySet()) if (e.getValue().total() > 0) out.add(e);
            out.sort(Comparator.<Map.Entry<UUID, Progress>>comparingInt(e -> e.getValue().total()).reversed()
                    .thenComparing(e -> e.getValue().name == null ? "" : e.getValue().name, String.CASE_INSENSITIVE_ORDER));
            return out;
        }

        /** 1-based rank, or 0 if the player has no finds. */
        public int rank(UUID player) {
            List<Map.Entry<UUID, Progress>> r = ranked();
            for (int i = 0; i < r.size(); i++) if (r.get(i).getKey().equals(player)) return i + 1;
            return 0;
        }

        public void markDirty() {
            dirty = true;
        }
    }

    private final FindersKeepers plugin;
    private final File dir;
    private final Map<String, Season> seasons = new LinkedHashMap<>();

    public SeasonStore(FindersKeepers plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "data/seasons");
    }

    public static String seasonId(String theme, int year) {
        return theme + "-" + year;
    }

    public void loadAll() {
        seasons.clear();
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return;
        java.util.Arrays.sort(files);
        for (File f : files) {
            String id = f.getName().substring(0, f.getName().length() - 4);
            YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
            Season s = new Season(id, y.getString("theme", id.replaceAll("-\\d+$", "")), y.getInt("year", 0));
            ConfigurationSection ps = y.getConfigurationSection("players");
            if (ps != null) {
                for (String key : ps.getKeys(false)) {
                    UUID uuid;
                    try {
                        uuid = UUID.fromString(key);
                    } catch (IllegalArgumentException e) {
                        continue;
                    }
                    ConfigurationSection p = ps.getConfigurationSection(key);
                    if (p == null) continue;
                    Progress pr = new Progress();
                    pr.name = p.getString("name");
                    pr.hidden.addAll(p.getStringList("hidden"));
                    pr.random = p.getInt("random");
                    pr.imported = p.getInt("imported");
                    s.players.put(uuid, pr);
                }
            }
            seasons.put(id, s);
        }
    }

    public Season get(String id) {
        return id == null ? null : seasons.get(id);
    }

    public Season getOrCreate(String theme, int year) {
        String id = seasonId(theme, year);
        return seasons.computeIfAbsent(id, k -> {
            Season s = new Season(k, theme, year);
            s.dirty = true;
            return s;
        });
    }

    public Collection<Season> all() {
        return seasons.values();
    }

    /** Seasons of one theme, newest first. */
    public List<Season> forTheme(String theme) {
        List<Season> out = new ArrayList<>();
        for (Season s : seasons.values()) if (s.theme.equals(theme)) out.add(s);
        out.sort(Comparator.comparingInt((Season s) -> s.year).reversed());
        return out;
    }

    /** All-time finds for a player, across every season (optionally one theme). */
    public int lifetime(UUID player, String themeOrNull) {
        int n = 0;
        for (Season s : seasons.values()) {
            if (themeOrNull != null && !s.theme.equals(themeOrNull)) continue;
            n += s.count(player);
        }
        return n;
    }

    public void saveDirty() {
        for (Season s : seasons.values()) if (s.dirty) save(s);
    }

    public void save(Season s) {
        YamlConfiguration y = new YamlConfiguration();
        y.set("theme", s.theme);
        y.set("year", s.year);
        for (Map.Entry<UUID, Progress> e : s.players.entrySet()) {
            Progress p = e.getValue();
            String b = "players." + e.getKey() + ".";
            if (p.name != null) y.set(b + "name", p.name);
            if (!p.hidden.isEmpty()) y.set(b + "hidden", new ArrayList<>(p.hidden));
            if (p.random > 0) y.set(b + "random", p.random);
            if (p.imported > 0) y.set(b + "imported", p.imported);
            y.set(b + "total", p.total());
        }
        try {
            dir.mkdirs();
            y.save(new File(dir, s.id + ".yml"));
            s.dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().severe("Could not save season " + s.id + ": " + ex.getMessage());
        }
    }

    /** Removes one hidden present id from everyone's progress (the present was deleted). */
    public void forgetHidden(String theme, String presentId) {
        for (Season s : seasons.values()) {
            if (!s.theme.equals(theme)) continue;
            for (Progress p : s.players.values()) if (p.hidden.remove(presentId)) s.dirty = true;
        }
    }

    /**
     * Imports the old EggHunt {@code leaderboard.yml} into a season. Counts go into
     * {@code imported}, replacing any earlier import for the same player.
     *
     * @return number of players imported
     */
    public int importEggHunt(File leaderboard, String theme, int year) {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(leaderboard);
        ConfigurationSection ps = y.getConfigurationSection("players");
        if (ps == null) return 0;
        Season s = getOrCreate(theme, year);
        int n = 0;
        for (String key : ps.getKeys(false)) {
            UUID uuid;
            try {
                uuid = UUID.fromString(key);
            } catch (IllegalArgumentException e) {
                continue;
            }
            int total;
            if (ps.isConfigurationSection(key)) {
                int admin = ps.getInt(key + ".admin", 0);
                int random = ps.getInt(key + ".random", 0);
                total = ps.getInt(key + ".total", admin + random);
            } else {
                total = ps.getInt(key, 0);
            }
            if (total <= 0) continue;
            String name = org.bukkit.Bukkit.getOfflinePlayer(uuid).getName();
            Progress p = s.progressOrCreate(uuid, name);
            p.imported = total;
            n++;
        }
        s.dirty = true;
        save(s);
        return n;
    }
}
