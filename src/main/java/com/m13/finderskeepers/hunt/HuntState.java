package com.m13.finderskeepers.hunt;

import com.m13.finderskeepers.FindersKeepers;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * What survives a restart in {@code data/state.yml}: a manual start (/hunt start), schedule
 * windows an admin stopped early (/hunt stop), which hunt was running, and random presents still
 * in the world (so a crash can't leave them behind).
 */
public final class HuntState {

    /** Manual start: theme, season year, end time in epoch millis (0 = until /hunt stop). */
    public record Override(String theme, int year, long until) {}

    private final File file;
    private final FindersKeepers plugin;

    public Override override;
    /** theme -> epoch millis until which its scheduled window stays off. */
    public final Map<String, Long> suppressed = new HashMap<>();
    public String activeTheme;
    public String activeSeason;
    /** blockKey|original of random presents in the world. */
    public final List<String> randoms = new ArrayList<>();

    public HuntState(FindersKeepers plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "data/state.yml");
    }

    public void load() {
        override = null;
        suppressed.clear();
        randoms.clear();
        activeTheme = null;
        activeSeason = null;
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        if (y.isConfigurationSection("override")) {
            override = new Override(y.getString("override.theme"), y.getInt("override.year"), y.getLong("override.until"));
            if (override.theme() == null) override = null;
        }
        ConfigurationSection s = y.getConfigurationSection("suppressed");
        if (s != null) for (String k : s.getKeys(false)) suppressed.put(k, s.getLong(k));
        activeTheme = y.getString("active.theme");
        activeSeason = y.getString("active.season");
        randoms.addAll(y.getStringList("random-presents"));
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of("Finders Keepers runtime state. Use /hunt start, /hunt stop and /hunt schedule instead of editing."));
        if (override != null) {
            y.set("override.theme", override.theme());
            y.set("override.year", override.year());
            y.set("override.until", override.until());
        }
        long now = System.currentTimeMillis();
        suppressed.entrySet().removeIf(e -> e.getValue() < now);
        for (Map.Entry<String, Long> e : suppressed.entrySet()) y.set("suppressed." + e.getKey(), e.getValue());
        y.set("active.theme", activeTheme);
        y.set("active.season", activeSeason);
        y.set("random-presents", randoms);
        try {
            file.getParentFile().mkdirs();
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save state.yml: " + e.getMessage());
        }
    }
}
