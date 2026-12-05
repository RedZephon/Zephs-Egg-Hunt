package com.m13.finderskeepers.theme;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.model.ModelSpec;
import com.m13.finderskeepers.reward.RewardTable;
import com.m13.finderskeepers.util.ConfigFiles;
import com.m13.finderskeepers.util.IntRange;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Loads every theme folder under {@code plugins/FindersKeepers/themes/}. Each folder holds a
 * {@code theme.yml} (looks, schedule, spawning, messages) and a {@code rewards.yml}.
 * The bundled themes are copied out once; deleting a folder later keeps it deleted.
 */
public final class ThemeRegistry {

    public static final List<String> BUNDLED = List.of("christmas", "easter", "halloween", "lunar-new-year");

    private final FindersKeepers plugin;
    private final File dir;
    private final Map<String, Theme> themes = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();

    public ThemeRegistry(FindersKeepers plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "themes");
    }

    public void load() {
        seedBundled();
        themes.clear();
        problems.clear();
        File[] folders = dir.listFiles(File::isDirectory);
        if (folders == null) return;
        java.util.Arrays.sort(folders);
        for (File f : folders) {
            String id = f.getName().toLowerCase(Locale.ROOT);
            File themeFile = new File(f, "theme.yml");
            if (!themeFile.exists()) continue;
            if (BUNDLED.contains(id)) {
                ConfigFiles.mergeMissing(plugin, "themes/" + id + "/theme.yml", themeFile, Set.of("tiers", "messages", "worlds"));
            }
            try {
                Theme t = parse(id, YamlConfiguration.loadConfiguration(themeFile),
                        YamlConfiguration.loadConfiguration(new File(f, "rewards.yml")));
                themes.put(id, t);
            } catch (IllegalArgumentException e) {
                problems.add(id + ": " + e.getMessage() + " (theme not loaded)");
            }
        }
        for (String p : problems) plugin.getLogger().warning("Theme problem: " + p);
        plugin.getLogger().info("Loaded " + themes.size() + " theme(s): " + String.join(", ", themes.keySet()));
    }

    private void seedBundled() {
        File marker = new File(dir, ".seeded");
        Set<String> seeded = new HashSet<>();
        try {
            if (marker.exists()) seeded.addAll(Files.readAllLines(marker.toPath()));
        } catch (IOException ignored) {
        }
        boolean changed = false;
        for (String id : BUNDLED) {
            if (seeded.contains(id)) continue;
            ConfigFiles.seed(plugin, "themes/" + id + "/theme.yml", new File(dir, id + "/theme.yml"));
            ConfigFiles.seed(plugin, "themes/" + id + "/rewards.yml", new File(dir, id + "/rewards.yml"));
            seeded.add(id);
            changed = true;
        }
        if (changed) {
            try {
                dir.mkdirs();
                Files.write(marker.toPath(), seeded);
            } catch (IOException e) {
                plugin.getLogger().warning("Could not write themes/.seeded: " + e.getMessage());
            }
        }
    }

    Theme parse(String id, ConfigurationSection y, ConfigurationSection rewardsYaml) {
        String display = y.getString("display-name", id);
        ConfigurationSection item = y.getConfigurationSection("item");
        String singular = item != null ? item.getString("singular", "present") : "present";
        String plural = item != null ? item.getString("plural", singular + "s") : singular + "s";

        Set<String> worlds = new HashSet<>();
        for (String w : y.getStringList("worlds")) worlds.add(w.toLowerCase(Locale.ROOT));

        ConfigurationSection sch = y.getConfigurationSection("schedule");
        Schedule schedule = sch == null ? Schedule.disabled()
                : new Schedule(sch.getBoolean("enabled", true), sch.getString("start"), sch.getString("end"),
                sch.getStringList("windows"));

        Map<String, Tier> tiers = new LinkedHashMap<>();
        ConfigurationSection ts = y.getConfigurationSection("tiers");
        if (ts == null) throw new IllegalArgumentException("theme.yml has no tiers:");
        for (String key : ts.getKeys(false)) {
            ConfigurationSection t = ts.getConfigurationSection(key);
            if (t == null) continue;
            List<String> models = new ArrayList<>(t.getStringList("models"));
            if (models.isEmpty() && t.isString("model")) models.add(t.getString("model"));
            List<String> valid = new ArrayList<>();
            for (String m : models) {
                try {
                    ModelSpec.parse(m);
                    valid.add(m);
                } catch (IllegalArgumentException e) {
                    problems.add(id + " tier " + key + ": " + e.getMessage());
                }
            }
            if (valid.isEmpty()) {
                problems.add(id + " tier " + key + " has no usable models (skipped)");
                continue;
            }
            IntRange rolls;
            try {
                rolls = IntRange.parse(t.get("rolls"), IntRange.ONE);
            } catch (IllegalArgumentException e) {
                problems.add(id + " tier " + key + " rolls " + e.getMessage() + "; using 1");
                rolls = IntRange.ONE;
            }
            String k = key.toLowerCase(Locale.ROOT);
            tiers.put(k, new Tier(k, t.getString("name", key), t.getInt("weight", 1), rolls, List.copyOf(valid)));
        }
        if (tiers.isEmpty()) throw new IllegalArgumentException("no usable tiers");

        String opened = y.getString("opened-model", "none");
        try {
            ModelSpec.parse(opened);
        } catch (IllegalArgumentException e) {
            problems.add(id + " opened-model: " + e.getMessage() + "; using none");
            opened = "none";
        }

        ConfigurationSection h = sec(y, "hidden");
        Theme.HiddenSettings hidden = new Theme.HiddenSettings(
                h.getBoolean("enabled", true),
                h.getBoolean("hint-particles", true),
                h.getString("hint-particle", "DUST"),
                h.getString("hint-color", "255,0,0"),
                h.getInt("hint-distance", 16),
                h.getInt("hint-ticks", 20));

        ConfigurationSection r = sec(y, "random");
        Theme.RandomSettings random = new Theme.RandomSettings(
                r.getBoolean("enabled", true),
                Math.max(10, r.getInt("interval-seconds", 300)),
                r.getDouble("chance-per-player", 0.35),
                Math.max(1, r.getInt("min-distance", 8)),
                Math.max(2, r.getInt("max-distance", 30)),
                Math.max(10, r.getInt("despawn-seconds", 180)),
                Math.max(1, r.getInt("max-active", 50)),
                r.getBoolean("notify-player", true),
                r.getString("particle", "HAPPY_VILLAGER"),
                r.getInt("particle-ticks", 30),
                r.getString("sound", "block.amethyst_block.chime"),
                (float) r.getDouble("sound-volume", 0.3),
                (float) r.getDouble("sound-pitch", 1.5),
                r.getInt("sound-ticks", 100));

        ConfigurationSection e = sec(y, "effects");
        Theme.Effects effects = new Theme.Effects(
                e.getString("found-sound", "entity.player.levelup"),
                e.getString("already-found-sound", "block.note_block.didgeridoo"),
                e.getString("found-particle", "TOTEM_OF_UNDYING"),
                e.getInt("particle-count", 25));

        ConfigurationSection ab = sec(y, "action-bar");
        Map<String, String> messages = new LinkedHashMap<>();
        ConfigurationSection ms = y.getConfigurationSection("messages");
        if (ms != null) for (String k : ms.getKeys(false)) messages.put(k, ms.getString(k));

        RewardTable rewards = RewardTable.parse(rewardsYaml);
        for (String p : rewards.problems()) problems.add(id + " rewards.yml " + p);
        for (String tier : tiers.keySet()) {
            if (!rewards.hasOddsFor(tier)) {
                problems.add(id + " rewards.yml: no odds row for tier '" + tier + "' (every rarity equally likely)");
            }
        }
        if (rewards.entries().isEmpty()) problems.add(id + " rewards.yml has no rewards");

        return new Theme(id, display, singular, plural, y.getInt("priority", 0), worlds, schedule, tiers, opened,
                hidden, random, effects, ab.getBoolean("enabled", true),
                ab.getString("format", "<green><b>{found}</b><gray>/<white>{total} <yellow>{Items} Found"),
                messages, rewards);
    }

    private static ConfigurationSection sec(ConfigurationSection y, String key) {
        ConfigurationSection s = y.getConfigurationSection(key);
        return s != null ? s : new YamlConfiguration();
    }

    public Theme get(String id) {
        return id == null ? null : themes.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<Theme> all() {
        return Collections.unmodifiableCollection(themes.values());
    }

    public Set<String> ids() {
        return Collections.unmodifiableSet(themes.keySet());
    }

    public List<String> problems() {
        return Collections.unmodifiableList(problems);
    }

    public File folder(String id) {
        return new File(dir, id);
    }
}
