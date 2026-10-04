package com.m13.egghunt.managers;

import com.m13.egghunt.EggHuntPlugin;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class LeaderboardManager {

    public enum Source { ADMIN, RANDOM }

    private final EggHuntPlugin plugin;
    private final File dataFile;
    /** Combined per-player count (admin + random). Source of truth for leaderboard ranking. */
    private final Map<UUID, Integer> counts = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> adminCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> randomCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> cooldowns = new ConcurrentHashMap<>();
    private int totalCollected = 0;

    public LeaderboardManager(EggHuntPlugin plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "leaderboard.yml");
        loadData();
    }

    public void recordCollection(Player player, Source source) {
        UUID id = player.getUniqueId();
        counts.merge(id, 1, Integer::sum);
        if (source == Source.ADMIN) adminCounts.merge(id, 1, Integer::sum);
        else randomCounts.merge(id, 1, Integer::sum);
        cooldowns.put(id, System.currentTimeMillis());
        totalCollected++;
    }

    public int getCount(UUID playerId) {
        return counts.getOrDefault(playerId, 0);
    }

    public int getAdminCount(UUID playerId) {
        return adminCounts.getOrDefault(playerId, 0);
    }

    public int getRandomCount(UUID playerId) {
        return randomCounts.getOrDefault(playerId, 0);
    }

    public int getTotalCollected() {
        return totalCollected;
    }

    public Long getLastCollectionAt(UUID playerId) {
        return cooldowns.get(playerId);
    }

    public boolean isOnCooldown(Player player) {
        long cooldownMs = plugin.getConfig().getInt("limits.cooldown-seconds", 3) * 1000L;
        Long last = cooldowns.get(player.getUniqueId());
        return last != null && (System.currentTimeMillis() - last) < cooldownMs;
    }

    public boolean hasReachedLimit(Player player) {
        int max = plugin.getConfig().getInt("limits.max-per-player", -1);
        if (max <= 0) return false;
        return getCount(player.getUniqueId()) >= max;
    }

    public int uniquePlayerCount() {
        return counts.size();
    }

    public List<Map.Entry<String, Integer>> getTopCollectors(int n) {
        List<Map.Entry<String, Integer>> entries = new ArrayList<>();
        for (var e : counts.entrySet()) {
            OfflinePlayer op = Bukkit.getOfflinePlayer(e.getKey());
            String name = op.getName() != null ? op.getName() : e.getKey().toString().substring(0, 8);
            entries.add(Map.entry(name, e.getValue()));
        }
        entries.sort(Map.Entry.<String, Integer>comparingByValue().reversed());
        return entries.subList(0, Math.min(n, entries.size()));
    }

    /** Full sorted leaderboard (UUID + combined count), used for paginated dialog. */
    public List<Map.Entry<UUID, Integer>> getAllSorted() {
        List<Map.Entry<UUID, Integer>> entries = new ArrayList<>(counts.entrySet());
        entries.sort(Map.Entry.<UUID, Integer>comparingByValue().reversed());
        return entries;
    }

    public void reset() {
        counts.clear();
        adminCounts.clear();
        randomCounts.clear();
        cooldowns.clear();
        totalCollected = 0;
        saveData();
    }

    public void saveData() {
        YamlConfiguration data = new YamlConfiguration();
        data.set("total-collected", totalCollected);
        Set<UUID> all = new HashSet<>();
        all.addAll(counts.keySet());
        all.addAll(adminCounts.keySet());
        all.addAll(randomCounts.keySet());
        for (UUID id : all) {
            String base = "players." + id;
            data.set(base + ".total", counts.getOrDefault(id, 0));
            data.set(base + ".admin", adminCounts.getOrDefault(id, 0));
            data.set(base + ".random", randomCounts.getOrDefault(id, 0));
        }
        try { data.save(dataFile); }
        catch (IOException ex) { plugin.getLogger().severe("Failed to save leaderboard: " + ex.getMessage()); }
    }

    public void loadData() {
        if (!dataFile.exists()) return;
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        totalCollected = data.getInt("total-collected", 0);
        ConfigurationSection section = data.getConfigurationSection("players");
        if (section == null) return;
        for (String key : section.getKeys(false)) {
            try {
                UUID id = UUID.fromString(key);
                Object raw = section.get(key);
                if (raw instanceof Number n) {
                    // Legacy format: single int per player. Migrate into the random bucket.
                    int v = n.intValue();
                    counts.put(id, v);
                    randomCounts.put(id, v);
                } else if (section.isConfigurationSection(key)) {
                    int admin  = section.getInt(key + ".admin", 0);
                    int random = section.getInt(key + ".random", 0);
                    int total  = section.getInt(key + ".total", admin + random);
                    if (admin > 0) adminCounts.put(id, admin);
                    if (random > 0) randomCounts.put(id, random);
                    if (total > 0) counts.put(id, total);
                }
            } catch (Exception ignored) {}
        }
    }
}
