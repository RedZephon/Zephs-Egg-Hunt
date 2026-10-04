package com.m13.egghunt.managers;

import com.m13.egghunt.EggHuntPlugin;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

public class ActionBarManager {

    private final EggHuntPlugin plugin;
    private BukkitTask task;

    public ActionBarManager(EggHuntPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        stop();
        if (!plugin.getConfig().getBoolean("action-bar.enabled", true)) return;

        long interval = Math.max(1L, plugin.getConfig().getInt("action-bar.update-ticks", 20));
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, interval, interval);
        plugin.getLogger().info("Action bar started (every " + interval + " ticks).");
    }

    public void stop() {
        if (task != null) { task.cancel(); task = null; }
    }

    public void reload() {
        start();
    }

    private void tick() {
        boolean onlyActive = plugin.getConfig().getBoolean("action-bar.only-when-event-active", true);
        if (onlyActive && !plugin.isEventActive()) return;

        String fmt = plugin.getConfig().getString("action-bar.format",
                "&a&l{found}&7/&f{total} &eAdmin Eggs Found");
        int total = plugin.getAdminEggManager().count();
        LeaderboardManager lb = plugin.getLeaderboardManager();

        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!plugin.isInEventWorld(player)) continue;
            int found = lb.getAdminCount(player.getUniqueId());
            String text = fmt
                    .replace("{found}", String.valueOf(found))
                    .replace("{total}", String.valueOf(total));
            player.sendActionBar(LegacyComponentSerializer.legacyAmpersand().deserialize(text));
        }
    }
}
