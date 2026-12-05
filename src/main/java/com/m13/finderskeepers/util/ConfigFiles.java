package com.m13.finderskeepers.util;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * Config files are never replaced on update. {@link #mergeMissing} only adds keys that a newer
 * plugin version introduced, and skips "content" sections (reward lists, tiers, messages the
 * owner trimmed on purpose) so nothing the owner wrote is touched.
 */
public final class ConfigFiles {

    private ConfigFiles() {}

    /** Copies a bundled resource to the data folder if the file doesn't exist yet. @return true if written */
    public static boolean seed(JavaPlugin plugin, String resource, File target) {
        if (target.exists()) return false;
        try (InputStream in = plugin.getResource(resource)) {
            if (in == null) return false;
            target.getParentFile().mkdirs();
            java.nio.file.Files.copy(in, target.toPath());
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Could not write " + target.getName() + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Adds keys present in the bundled resource but missing from the file. Keys under any of
     * {@code contentRoots} are left alone entirely. Comments in the file are kept.
     *
     * @return number of keys added
     */
    public static int mergeMissing(JavaPlugin plugin, String resource, File target, Set<String> contentRoots) {
        if (!target.exists()) return 0;
        YamlConfiguration defaults;
        try (InputStream in = plugin.getResource(resource)) {
            if (in == null) return 0;
            defaults = YamlConfiguration.loadConfiguration(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            return 0;
        }
        YamlConfiguration current = YamlConfiguration.loadConfiguration(target);
        int added = 0;
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key)) continue;
            String root = key.contains(".") ? key.substring(0, key.indexOf('.')) : key;
            if (contentRoots.contains(root) && current.contains(root)) continue;
            if (!current.contains(key)) {
                current.set(key, defaults.get(key));
                java.util.List<String> comments = defaults.getComments(key);
                if (!comments.isEmpty()) current.setComments(key, comments);
                added++;
            }
        }
        if (added > 0) {
            try {
                current.save(target);
                plugin.getLogger().info("Added " + added + " new setting(s) to " + target.getName() + ".");
            } catch (IOException e) {
                plugin.getLogger().warning("Could not update " + target.getName() + ": " + e.getMessage());
            }
        }
        return added;
    }

    public static String string(ConfigurationSection s, String key, String def) {
        if (s == null) return def;
        String v = s.getString(key);
        return v == null ? def : v;
    }
}
