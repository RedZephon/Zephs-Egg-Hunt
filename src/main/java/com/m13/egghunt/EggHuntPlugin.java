package com.m13.egghunt;

import com.m13.egghunt.commands.EggHuntCommand;
import com.m13.egghunt.listeners.AdminEggEntityListener;
import com.m13.egghunt.listeners.AdminWandListener;
import com.m13.egghunt.listeners.EggCollectListener;
import com.m13.egghunt.listeners.PlayerJoinListener;
import com.m13.egghunt.managers.*;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class EggHuntPlugin extends JavaPlugin {

    private static EggHuntPlugin instance;
    private static final int CONFIG_VERSION = 4; // bumped for action-bar + event-world

    private TierManager tierManager;
    private PrizeManager prizeManager;
    private AdminEggManager adminEggManager;
    private PlayerEggSpawner playerEggSpawner;
    private LeaderboardManager leaderboardManager;
    private EggVisualManager eggVisualManager;
    private ActionBarManager actionBarManager;

    @Override
    public void onEnable() {
        instance = this;
        migrateConfig();

        tierManager = new TierManager(this);
        prizeManager = new PrizeManager(this);
        leaderboardManager = new LeaderboardManager(this);
        adminEggManager = new AdminEggManager(this, tierManager);
        playerEggSpawner = new PlayerEggSpawner(this, tierManager);

        // ProtocolLib visual manager -- must init after adminEggManager
        eggVisualManager = new EggVisualManager(this);

        actionBarManager = new ActionBarManager(this);

        // Re-index entity IDs after world load (IDs change across restarts)
        Bukkit.getScheduler().runTaskLater(this, () -> {
            adminEggManager.reindexEntityIds();
        }, 5L);

        // Register listeners
        var pm = getServer().getPluginManager();
        pm.registerEvents(new EggCollectListener(
                this, tierManager, prizeManager,
                adminEggManager, playerEggSpawner, leaderboardManager), this);
        pm.registerEvents(new AdminWandListener(this, adminEggManager), this);
        pm.registerEvents(new PlayerJoinListener(this), this);
        pm.registerEvents(new AdminEggEntityListener(this, adminEggManager), this);

        // Register command
        var cmd = getCommand("egghunt");
        if (cmd != null) {
            var handler = new EggHuntCommand(
                    this, tierManager, adminEggManager, playerEggSpawner, leaderboardManager);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        // Resume spawner if event was active
        if (isEventActive() && getConfig().getBoolean("player-spawning.enabled", true)) {
            playerEggSpawner.start();
        }

        actionBarManager.start();

        getLogger().info("EggHunt enabled -- ProtocolLib visual swapping active");
    }

    @Override
    public void onDisable() {
        if (actionBarManager != null) actionBarManager.stop();
        if (playerEggSpawner != null) playerEggSpawner.stop();
        if (eggVisualManager != null) eggVisualManager.shutdown();
        if (adminEggManager != null) adminEggManager.saveData();
        if (leaderboardManager != null) leaderboardManager.saveData();
        getLogger().info("EggHunt disabled.");
    }

    // ---- Config Migration ----

    private void migrateConfig() {
        saveDefaultConfig();
        int fileVersion = getConfig().getInt("config-version", -1);
        if (fileVersion == CONFIG_VERSION) return;

        File configFile = new File(getDataFolder(), "config.yml");
        if (configFile.exists()) {
            String timestamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
            String backupName = "config-v" + (fileVersion == -1 ? "old" : fileVersion)
                    + "-" + timestamp + ".yml.bak";
            File backup = new File(getDataFolder(), backupName);
            if (configFile.renameTo(backup)) {
                getLogger().warning("Config outdated (v" + fileVersion + " -> v" + CONFIG_VERSION
                        + "). Backed up to " + backupName);
            } else {
                getLogger().severe("Failed to back up old config!");
                configFile.delete();
            }
        }
        saveDefaultConfig();
        reloadConfig();
        getLogger().info("Fresh config.yml (v" + CONFIG_VERSION + ") written.");
    }

    // ---- Convenience ----

    public static EggHuntPlugin getInstance() { return instance; }

    public boolean isEventActive() { return getConfig().getBoolean("event-active", false); }

    /** Empty config value means "all worlds" (legacy). */
    public String getEventWorldName() {
        String n = getConfig().getString("event-world", "");
        return n == null ? "" : n;
    }

    public boolean isInEventWorld(World world) {
        if (world == null) return false;
        String name = getEventWorldName();
        return name.isEmpty() || world.getName().equalsIgnoreCase(name);
    }

    public boolean isInEventWorld(Player player) {
        return player != null && isInEventWorld(player.getWorld());
    }

    public void setEventActive(boolean active) {
        getConfig().set("event-active", active);
        saveConfig();
    }

    /** Admin/command message with [EggHunt] prefix */
    public String msg(String key) {
        String prefix = getConfig().getString("messages.prefix", "");
        String raw = getConfig().getString("messages." + key, "&cMissing: " + key);
        return colorize(prefix + raw);
    }

    /** Player-facing message with player-prefix (default: no prefix) */
    public String playerMsg(String key) {
        String prefix = getConfig().getString("messages.player-prefix", "");
        String raw = getConfig().getString("messages." + key, "&cMissing: " + key);
        return colorize(prefix + raw);
    }

    public String msgRaw(String key) {
        return colorize(getConfig().getString("messages." + key, "&cMissing: " + key));
    }

    public static String colorize(String text) {
        return text == null ? "" : text.replace('&', '\u00A7');
    }

    /**
     * Resolves a config sound string to a registry Sound. Accepts a namespaced key
     * ("block.amethyst_block.chime", "minecraft:entity.player.levelup") or a legacy
     * enum-style name ("BLOCK_AMETHYST_BLOCK_CHIME"). Returns null if unknown.
     */
    public static Sound resolveSound(String name) {
        if (name == null || name.isBlank()) return null;
        String lower = name.trim().toLowerCase(Locale.ROOT);
        NamespacedKey key = NamespacedKey.fromString(lower);
        if (key != null) {
            Sound sound = Registry.SOUND_EVENT.get(key);
            if (sound != null) return sound;
        }
        // Legacy enum-style name: dots were written as underscores
        String legacy = lower.replace('.', '_');
        return Registry.SOUND_EVENT.keyStream()
                .filter(k -> k.getKey().replace('.', '_').equals(legacy))
                .findFirst()
                .map(Registry.SOUND_EVENT::get)
                .orElse(null);
    }

    // ---- Getters ----

    public TierManager getTierManager() { return tierManager; }
    public PrizeManager getPrizeManager() { return prizeManager; }
    public AdminEggManager getAdminEggManager() { return adminEggManager; }
    public PlayerEggSpawner getPlayerEggSpawner() { return playerEggSpawner; }
    public LeaderboardManager getLeaderboardManager() { return leaderboardManager; }
    public EggVisualManager getEggVisualManager() { return eggVisualManager; }
    public ActionBarManager getActionBarManager() { return actionBarManager; }
}
