package com.m13.egghunt.commands;

import com.m13.egghunt.EggHuntPlugin;
import com.m13.egghunt.managers.*;
import com.m13.egghunt.ui.EggHuntDialogs;
import com.nexomc.nexo.api.NexoFurniture;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;

public class EggHuntCommand implements CommandExecutor, TabCompleter {

    private final EggHuntPlugin plugin;
    private final TierManager tierManager;
    private final AdminEggManager adminManager;
    private final PlayerEggSpawner playerSpawner;
    private final LeaderboardManager leaderboard;

    private static final List<String> ADMIN_SUBCOMMANDS =
            List.of("start", "stop", "wand", "clear", "cleanup", "reload", "status");
    private static final List<String> ALL_SUBCOMMANDS =
            List.of("menu", "leaderboard", "stats", "start", "stop", "wand",
                    "clear", "cleanup", "reload", "status");

    public EggHuntCommand(EggHuntPlugin plugin, TierManager tierManager,
                          AdminEggManager adminManager, PlayerEggSpawner playerSpawner,
                          LeaderboardManager leaderboard) {
        this.plugin = plugin;
        this.tierManager = tierManager;
        this.adminManager = adminManager;
        this.playerSpawner = playerSpawner;
        this.leaderboard = leaderboard;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // No-arg: open the dialog hub for players (or text usage for console)
        if (args.length == 0) {
            if (sender instanceof Player p && p.hasPermission("egghunt.menu")) {
                EggHuntDialogs.showMain(p);
            } else {
                sendUsage(sender);
            }
            return true;
        }

        String sub = args[0].toLowerCase();

        // Player-accessible subcommands
        switch (sub) {
            case "menu" -> {
                if (sender instanceof Player p && p.hasPermission("egghunt.menu")) {
                    EggHuntDialogs.showMain(p);
                } else {
                    sendUsage(sender);
                }
                return true;
            }
            case "leaderboard", "lb", "top" -> {
                if (sender instanceof Player p && p.hasPermission("egghunt.menu")) {
                    EggHuntDialogs.showLeaderboard(p);
                } else {
                    handleLeaderboard(sender);
                }
                return true;
            }
            case "stats" -> { handleStats(sender, args); return true; }
        }

        // Admin-only subcommands
        if (!sender.hasPermission("egghunt.admin")) {
            sender.sendMessage(plugin.msg("no-permission"));
            return true;
        }
        switch (sub) {
            case "start" -> handleStart(sender);
            case "stop" -> handleStop(sender);
            case "wand" -> handleWand(sender);
            case "clear" -> handleClear(sender, args);
            case "cleanup" -> handleCleanup(sender, args);
            case "reload" -> handleReload(sender);
            case "status" -> handleStatus(sender);
            default -> sendUsage(sender);
        }
        return true;
    }

    private void handleStats(CommandSender sender, String[] args) {
        OfflinePlayer target;
        if (args.length >= 2) {
            if (!sender.hasPermission("egghunt.stats.others")) {
                sender.sendMessage(plugin.msg("no-permission"));
                return;
            }
            target = Bukkit.getOfflinePlayer(args[1]);
            if (!target.hasPlayedBefore() && !target.isOnline()) {
                sender.sendMessage(EggHuntPlugin.colorize("&cUnknown player: &f" + args[1]));
                return;
            }
        } else if (sender instanceof Player p) {
            target = p;
        } else {
            sender.sendMessage(EggHuntPlugin.colorize("&cConsole must specify a player: /egghunt stats <name>"));
            return;
        }

        if (sender instanceof Player viewer && viewer.hasPermission("egghunt.menu")) {
            EggHuntDialogs.showStats(viewer, target);
            return;
        }

        // Console / no-menu fallback: text output
        java.util.UUID id = target.getUniqueId();
        sender.sendMessage(EggHuntPlugin.colorize("&6Stats for &f" + target.getName()));
        sender.sendMessage(EggHuntPlugin.colorize("  &eTotal: &f" + leaderboard.getCount(id)));
        sender.sendMessage(EggHuntPlugin.colorize("  &bAdmin: &f" + leaderboard.getAdminCount(id)));
        sender.sendMessage(EggHuntPlugin.colorize("  &dRandom: &f" + leaderboard.getRandomCount(id)));
    }

    private void handleStart(CommandSender sender) {
        if (plugin.isEventActive()) {
            sender.sendMessage(plugin.msg("already-active"));
            return;
        }
        plugin.setEventActive(true);
        leaderboard.reset();
        playerSpawner.start();

        String startMsg = plugin.msg("event-started");
        Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(startMsg));

        // Re-apply claim visuals for all online players (fresh event)
        EggVisualManager visuals = plugin.getEggVisualManager();
        if (visuals != null) {
            for (Player p : Bukkit.getOnlinePlayers()) visuals.applyAllForPlayer(p);
        }

        sender.sendMessage(EggHuntPlugin.colorize("&aEvent started."));
    }

    private void handleStop(CommandSender sender) {
        if (!plugin.isEventActive()) {
            sender.sendMessage(plugin.msg("not-active"));
            return;
        }
        plugin.setEventActive(false);
        playerSpawner.stop();

        String stopMsg = plugin.msg("event-stopped");
        Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(stopMsg));

        if (plugin.getConfig().getBoolean("leaderboard.enabled", true)) {
            int topN = plugin.getConfig().getInt("leaderboard.announce-top", 5);
            List<Map.Entry<String, Integer>> top = leaderboard.getTopCollectors(topN);
            if (!top.isEmpty()) {
                String header = EggHuntPlugin.colorize("&6&l--- Top Egg Hunters ---");
                Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(header));
                for (int i = 0; i < top.size(); i++) {
                    var e = top.get(i);
                    String line = EggHuntPlugin.colorize(
                            "&e#" + (i + 1) + " &f" + e.getKey() + " &8- &a" + e.getValue() + " eggs");
                    Bukkit.getOnlinePlayers().forEach(p -> p.sendMessage(line));
                }
            }
        }

        sender.sendMessage(EggHuntPlugin.colorize("&aEvent stopped. Admin eggs stay in world."));
    }

    private void handleWand(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(EggHuntPlugin.colorize("&cPlayers only."));
            return;
        }
        adminManager.giveWand(player);
        player.sendMessage(plugin.msg("wand-given"));
    }

    private void handleClear(CommandSender sender, String[] args) {
        String target = args.length > 1 ? args[1].toLowerCase() : "all";
        int a = 0, p = 0;
        if (target.equals("admin") || target.equals("all")) a = adminManager.clearAll();
        if (target.equals("player") || target.equals("all")) p = playerSpawner.clearAll();
        sender.sendMessage(EggHuntPlugin.colorize(
                plugin.getConfig().getString("messages.prefix", "")
                        + "&cCleared &f" + a + " &cadmin + &f" + p + " &cplayer eggs."));
    }

    private void handleCleanup(CommandSender sender, String[] args) {
        String mode = args.length > 1 ? args[1].toLowerCase() : "all";
        boolean doClaimed = mode.equals("claimed") || mode.equals("all");
        boolean doRandom  = mode.equals("random")  || mode.equals("all");
        boolean doAdmin   = mode.equals("admin")   || mode.equals("all");

        String claimedId = plugin.getConfig().getString("claimed-egg-id", "claimed_easter_egg");
        java.util.Set<String> tierIds = tierManager.allNexoIds();
        String prefix = plugin.getConfig().getString("messages.prefix", "");

        sender.sendMessage(EggHuntPlugin.colorize(prefix + "&eCleanup mode: &f" + mode));

        int rClaimed = 0, rRandom = 0, rAdmin = 0;

        for (World world : Bukkit.getWorlds()) {
            for (Entity entity : world.getEntities()) {
                if (!(entity instanceof ItemDisplay)) continue;

                var mech = NexoFurniture.furnitureMechanic(entity);
                if (mech == null) continue;
                String furnitureId = mech.getItemID();
                if (furnitureId == null) continue;

                java.util.UUID uuid = entity.getUniqueId();

                if (doClaimed && claimedId.equals(furnitureId)
                        && !adminManager.isAdminEgg(uuid)) {
                    NexoFurniture.remove(entity, null);
                    rClaimed++;
                    continue;
                }

                if (!tierIds.contains(furnitureId)) continue;

                // It's a tier egg -- decide if it's a tracked or orphaned admin/random
                if (adminManager.isAdminEgg(uuid)) {
                    // Tracked admin egg -- never sweep
                    continue;
                }
                if (playerSpawner.isPlayerEgg(uuid)) {
                    // Tracked random egg -- never sweep
                    continue;
                }
                // Untracked tier egg = orphan. We don't know which source, so attribute by mode flags:
                // prefer "random" semantics (more common), fall back to "admin" if random isn't enabled.
                if (doRandom) {
                    NexoFurniture.remove(entity, null);
                    rRandom++;
                } else if (doAdmin) {
                    NexoFurniture.remove(entity, null);
                    rAdmin++;
                }
            }
        }

        sender.sendMessage(EggHuntPlugin.colorize(prefix
                + "&aRemoved &f" + rClaimed + " &aclaimed, &f" + rRandom
                + " &arandom, &f" + rAdmin + " &aadmin orphans."));
    }

    private void handleReload(CommandSender sender) {
        plugin.reloadConfig();
        tierManager.loadTiers();
        plugin.getPrizeManager().loadPrizes();
        if (plugin.getEggVisualManager() != null) {
            plugin.getEggVisualManager().reload();
        }
        // Restart spawner so interval/enabled changes take effect
        playerSpawner.stop();
        if (plugin.isEventActive()
                && plugin.getConfig().getBoolean("player-spawning.enabled", true)) {
            playerSpawner.start();
        }
        if (plugin.getActionBarManager() != null) {
            plugin.getActionBarManager().reload();
        }
        sender.sendMessage(plugin.msg("reload"));
    }

    private void handleStatus(CommandSender sender) {
        String msg = plugin.msgRaw("status")
                .replace("{active}", plugin.isEventActive() ? "&aYES" : "&cNO")
                .replace("{admin_count}", String.valueOf(adminManager.count()))
                .replace("{player_count}", String.valueOf(playerSpawner.count()))
                .replace("{total_collected}", String.valueOf(leaderboard.getTotalCollected()));
        String prefix = plugin.getConfig().getString("messages.prefix", "");
        sender.sendMessage(EggHuntPlugin.colorize(prefix + msg));

        String world = plugin.getEventWorldName();
        sender.sendMessage(EggHuntPlugin.colorize(prefix + "&7Event world: &f"
                + (world.isEmpty() ? "(all worlds)" : world)));

        EggVisualManager visuals = plugin.getEggVisualManager();
        if (visuals != null && !visuals.isClaimedItemLoaded()) {
            String claimedId = plugin.getConfig().getString("claimed-egg-id", "claimed_easter_egg");
            sender.sendMessage(EggHuntPlugin.colorize(prefix
                    + "&cWARNING: claimed-egg-id '&f" + claimedId
                    + "&c' did not resolve in Nexo. Claimed-texture swap is disabled."));
        }
    }

    private void handleLeaderboard(CommandSender sender) {
        int topN = plugin.getConfig().getInt("leaderboard.announce-top", 5);
        List<Map.Entry<String, Integer>> top = leaderboard.getTopCollectors(topN);
        if (top.isEmpty()) {
            sender.sendMessage(EggHuntPlugin.colorize("&7No eggs collected yet."));
            return;
        }
        sender.sendMessage(EggHuntPlugin.colorize("&6&l--- Top Egg Hunters ---"));
        for (int i = 0; i < top.size(); i++) {
            var e = top.get(i);
            sender.sendMessage(EggHuntPlugin.colorize(
                    "&e#" + (i + 1) + " &f" + e.getKey() + " &8- &a" + e.getValue() + " eggs"));
        }
    }

    private void sendUsage(CommandSender sender) {
        sender.sendMessage(EggHuntPlugin.colorize("&6&lEggHunt Commands:"));
        sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt &8- &7Open menu"));
        sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt leaderboard &8- &7Top collectors"));
        sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt stats [player] &8- &7Player stats"));
        if (sender.hasPermission("egghunt.admin")) {
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt start &8- &7Start the event"));
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt stop &8- &7End event + show leaderboard"));
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt wand &8- &7Get egg placement wand"));
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt clear [admin|player|all] &8- &7Remove eggs"));
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt cleanup [claimed|random|admin|all] &8- &7Sweep orphans"));
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt reload &8- &7Reload config"));
            sender.sendMessage(EggHuntPlugin.colorize("&e/egghunt status &8- &7Event info"));
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        boolean isAdmin = sender.hasPermission("egghunt.admin");
        if (args.length == 1) {
            List<String> base = isAdmin ? ALL_SUBCOMMANDS
                    : List.of("menu", "leaderboard", "stats");
            return base.stream().filter(s -> s.startsWith(args[0].toLowerCase())).toList();
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (sub.equals("clear") && isAdmin) {
                return List.of("admin", "player", "all").stream()
                        .filter(s -> s.startsWith(args[1].toLowerCase())).toList();
            }
            if (sub.equals("cleanup") && isAdmin) {
                return List.of("claimed", "random", "admin", "all").stream()
                        .filter(s -> s.startsWith(args[1].toLowerCase())).toList();
            }
            if (sub.equals("stats")) {
                return Bukkit.getOnlinePlayers().stream()
                        .map(Player::getName)
                        .filter(s -> s.toLowerCase().startsWith(args[1].toLowerCase()))
                        .toList();
            }
        }
        return List.of();
    }
}
