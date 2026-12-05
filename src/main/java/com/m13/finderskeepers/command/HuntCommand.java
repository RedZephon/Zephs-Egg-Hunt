package com.m13.finderskeepers.command;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.hunt.Placement;
import com.m13.finderskeepers.hunt.SeasonStore;
import com.m13.finderskeepers.reward.RewardEntry;
import com.m13.finderskeepers.reward.RewardService;
import com.m13.finderskeepers.reward.RewardTable;
import com.m13.finderskeepers.theme.Schedule;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.theme.Tier;
import com.m13.finderskeepers.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {@code /hunt} (aliases /egghunt, /fk). */
public final class HuntCommand implements TabExecutor {

    private static final List<String> PLAYER_SUBS = List.of("menu", "top", "stats", "claim", "events");
    private static final List<String> ADMIN_SUBS = List.of("start", "stop", "resume", "status", "reload", "wand", "list",
            "tp", "clear", "rewards", "reward", "spawn", "schedule", "import");
    private static final Pattern DURATION = Pattern.compile("(\\d+)([dhm])");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm z");

    private final FindersKeepers plugin;

    public HuntCommand(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    private void msg(CommandSender s, String mini) {
        s.sendMessage(Text.parse(mini));
    }

    private boolean admin(CommandSender s) {
        if (s.hasPermission("finderskeepers.admin")) return true;
        plugin.messages().send(s, "no-permission", plugin.hunts().active());
        return false;
    }

    private Theme theme(CommandSender s, String id) {
        Theme t = plugin.themes().get(id);
        if (t == null) msg(s, "<red>No theme called '" + id + "'. Themes: " + String.join(", ", plugin.themes().ids()));
        return t;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String sub = a.length == 0 ? "menu" : a[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "menu" -> {
                if (s instanceof Player p) plugin.dialogs().menu(p);
                else status(s);
            }
            case "top", "leaderboard" -> {
                if (!(s instanceof Player p)) { status(s); return true; }
                String season = a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : null;
                int page = a.length > 2 ? parseInt(a[2], 1) - 1 : 0;
                if (season != null && plugin.seasons().get(season) == null) {
                    msg(s, "<red>No season '" + season + "'.");
                    return true;
                }
                plugin.dialogs().leaderboard(p, season, page);
            }
            case "stats" -> {
                if (!(s instanceof Player p)) return true;
                UUID who = p.getUniqueId();
                if (a.length > 1) {
                    OfflinePlayer op = Bukkit.getOfflinePlayerIfCached(a[1]);
                    if (op == null) { msg(s, "<red>Unknown player."); return true; }
                    who = op.getUniqueId();
                }
                plugin.dialogs().stats(p, who);
            }
            case "claim" -> {
                if (!(s instanceof Player p)) return true;
                if (plugin.claims().count(p.getUniqueId()) == 0) {
                    plugin.messages().send(p, "claim-none", plugin.hunts().active());
                    return true;
                }
                int[] r = plugin.claims().claim(p);
                plugin.messages().send(p, r[1] > 0 ? "claim-partial" : "claim-done", plugin.hunts().active(),
                        "given", Integer.toString(r[0]), "left", Integer.toString(r[1]));
            }
            case "events", "calendar" -> {
                if (s instanceof Player p) plugin.dialogs().calendar(p);
                else schedule(s);
            }
            default -> {
                if (!ADMIN_SUBS.contains(sub)) {
                    msg(s, "<gray>/hunt <white>[menu|top|stats|claim|events]");
                    if (s.hasPermission("finderskeepers.admin")) {
                        msg(s, "<gray>Admin: <white>" + String.join(", ", ADMIN_SUBS));
                    }
                    return true;
                }
                if (!admin(s)) return true;
                adminCommand(s, sub, a);
            }
        }
        return true;
    }

    // ======================================================================
    // admin
    // ======================================================================

    private void adminCommand(CommandSender s, String sub, String[] a) {
        switch (sub) {
            case "status" -> status(s);
            case "schedule" -> schedule(s);
            case "reload" -> {
                plugin.reloadAll();
                msg(s, "<green>Reloaded config and themes.");
                for (String p : plugin.themes().problems()) msg(s, "<yellow>" + p);
            }
            case "start" -> {
                if (a.length < 2) { msg(s, "<gray>/hunt start <theme> [duration: 3d, 12h, 30m]"); return; }
                Theme t = theme(s, a[1]);
                if (t == null) return;
                long until = 0;
                if (a.length > 2) {
                    long ms = parseDuration(a[2]);
                    if (ms < 0) { msg(s, "<red>Duration looks like 3d, 12h, 1d12h or 30m."); return; }
                    until = ms == 0 ? 0 : System.currentTimeMillis() + ms;
                }
                plugin.hunts().manualStart(t, until);
                msg(s, "<green>Started " + t.id() + (until > 0 ? " for " + a[2] : " until /hunt stop") + ".");
            }
            case "stop" -> {
                if (plugin.hunts().active() == null) { msg(s, "<gray>No hunt is running."); return; }
                String id = plugin.hunts().active().id();
                plugin.hunts().manualStop();
                msg(s, "<yellow>Stopped " + id + ". If it was scheduled, it stays off until its window ends (/hunt resume "
                        + id + " to undo).");
            }
            case "resume" -> {
                if (a.length < 2) { msg(s, "<gray>/hunt resume <theme>"); return; }
                plugin.hunts().resume(a[1].toLowerCase(Locale.ROOT));
                msg(s, "<green>The calendar can run " + a[1] + " again.");
            }
            case "wand" -> {
                if (!(s instanceof Player p)) return;
                if (a.length < 2) { msg(s, "<gray>/hunt wand <theme> [tier|random]"); return; }
                Theme t = theme(s, a[1]);
                if (t == null) return;
                String tier = null;
                if (a.length > 2 && !a[2].equalsIgnoreCase("random")) {
                    if (t.tier(a[2]) == null) { msg(s, "<red>Tiers: " + String.join(", ", t.tierKeys())); return; }
                    tier = a[2].toLowerCase(Locale.ROOT);
                }
                p.getInventory().addItem(plugin.wand().create(t, tier));
                msg(s, "<green>Wand for " + t.id() + " (" + (tier == null ? "random tier" : tier) + ").");
            }
            case "list" -> list(s, a);
            case "tp" -> {
                if (!(s instanceof Player p) || a.length < 3) { msg(s, "<gray>/hunt tp <theme> <id>"); return; }
                Placement pl = plugin.placements().get(a[1].toLowerCase(Locale.ROOT), a[2]);
                if (pl == null || pl.location() == null) { msg(s, "<red>No such present."); return; }
                p.teleportAsync(pl.center().add(0, 1, 0));
            }
            case "clear" -> {
                if (a.length < 3 || !a[2].equalsIgnoreCase("confirm")) {
                    msg(s, "<gray>/hunt clear <theme> confirm <dark_gray>(removes every hidden present of that theme)");
                    return;
                }
                Theme t = theme(s, a[1]);
                if (t == null) return;
                int n = 0;
                boolean shown = plugin.hunts().isActive(t.id());
                for (Placement p : plugin.placements().forTheme(t.id())) {
                    Location l = p.location();
                    if (shown && l != null && l.isChunkLoaded()) plugin.models().dematerialize(p);
                    else if (shown) plugin.pending().add(p);
                    plugin.placements().remove(p);
                    n++;
                }
                plugin.placements().save(t.id());
                plugin.pending().save();
                msg(s, "<yellow>Removed " + n + " hidden " + t.plural() + ".");
            }
            case "spawn" -> {
                if (!(s instanceof Player p)) return;
                if (plugin.hunts().active() == null) { msg(s, "<red>No hunt is running."); return; }
                var r = plugin.hunts().spawnRandomNear(p, a.length > 1 ? a[1] : null);
                msg(s, r == null ? "<red>No spot found nearby." : "<green>Spawned at " + r.placement().x() + " "
                        + r.placement().y() + " " + r.placement().z() + ".");
            }
            case "rewards" -> rewardsPreview(s, a);
            case "reward" -> reward(s, a);
            case "import" -> importEggHunt(s, a);
            default -> {}
        }
    }

    private void status(CommandSender s) {
        Theme t = plugin.hunts().active();
        if (t == null) {
            msg(s, "<gray>No hunt running. " + plugin.dialogs().nextHunt().map(n -> "Next: <white>" + n).orElse(""));
        } else {
            SeasonStore.Season season = plugin.hunts().season();
            ZonedDateTime end = plugin.hunts().endsAt();
            msg(s, "<green>" + t.id() + " <gray>is running (season <white>" + season.id + "<gray>, "
                    + (plugin.hunts().isManual() ? "manual" : "scheduled")
                    + (end != null ? ", ends " + WHEN.format(end) : ", until /hunt stop") + ")");
            msg(s, "<gray>Hidden: <white>" + plugin.hunts().hiddenTotal() + " <gray>Random out now: <white>"
                    + plugin.hunts().randomCount() + " <gray>Players: <white>" + season.ranked().size()
                    + " <gray>Found this season: <white>" + season.totalFound());
        }
        msg(s, "<gray>Themes: <white>" + String.join(", ", plugin.themes().ids()) + " <gray>Pending cleanups: <white>"
                + plugin.pending().size());
        if (!plugin.themes().problems().isEmpty()) msg(s, "<yellow>" + plugin.themes().problems().size()
                + " theme problem(s); /hunt reload lists them.");
    }

    private void schedule(CommandSender s) {
        ZonedDateTime now = plugin.hunts().now();
        msg(s, "<green>Calendar <gray>(" + now.getZone() + ", scheduler "
                + (plugin.getConfig().getBoolean("scheduler.enabled", true) ? "on" : "<red>off") + "<gray>)");
        for (Theme t : plugin.themes().all()) {
            Schedule sch = t.schedule();
            String line = "<white>" + t.id() + " <gray>";
            if (!sch.enabled()) line += "not scheduled";
            else {
                Optional<Schedule.Window> cur = sch.current(now);
                Optional<Schedule.Window> next = sch.next(now);
                if (cur.isPresent()) line += "<green>now</green> until " + WHEN.format(cur.get().end());
                if (next.isPresent()) line += (cur.isPresent() ? ", " : "") + "next " + WHEN.format(next.get().start());
                if (cur.isEmpty() && next.isEmpty()) line += "no upcoming dates (add windows:)";
            }
            if (plugin.hunts().isActive(t.id())) line += " <green>[running]";
            msg(s, line);
        }
    }

    private void list(CommandSender s, String[] a) {
        if (a.length < 2) {
            for (Theme t : plugin.themes().all()) {
                msg(s, "<white>" + t.id() + " <gray>" + plugin.placements().count(t.id()) + " hidden");
            }
            return;
        }
        Theme t = theme(s, a[1]);
        if (t == null) return;
        Map<String, Integer> perTier = new LinkedHashMap<>();
        for (Placement p : plugin.placements().forTheme(t.id())) perTier.merge(p.tier(), 1, Integer::sum);
        msg(s, "<white>" + t.id() + " <gray>" + plugin.placements().count(t.id()) + " hidden " + perTier);
        if (s instanceof Player p) {
            Location me = p.getLocation();
            List<Placement> near = new ArrayList<>(plugin.placements().forTheme(t.id()));
            near.removeIf(pl -> !pl.world().equals(me.getWorld().getName()));
            near.sort(Comparator.comparingDouble(pl -> pl.center().distanceSquared(me)));
            for (int i = 0; i < Math.min(10, near.size()); i++) {
                Placement pl = near.get(i);
                msg(s, "<gray>#" + pl.id() + " " + pl.tier() + " <white>" + pl.x() + " " + pl.y() + " " + pl.z()
                        + " <dark_gray>(" + (int) pl.center().distance(me) + "m)");
            }
        }
    }

    // ---------------- rewards (admin only; odds are never shown to players) ----------------

    private void rewardsPreview(CommandSender s, String[] a) {
        if (a.length < 2) { msg(s, "<gray>/hunt rewards <theme> [tier]"); return; }
        Theme t = theme(s, a[1]);
        if (t == null) return;
        RewardTable rt = t.rewards();
        List<String> tiers = a.length > 2 ? List.of(a[2].toLowerCase(Locale.ROOT)) : t.tierKeys();
        for (String tier : tiers) {
            Tier tr = t.tier(tier);
            msg(s, "<green>" + (tr != null ? tr.name() : tier) + " <gray>(" + (tr != null ? tr.rolls() : "?") + " reward(s) each)");
            StringBuilder sb = new StringBuilder("<gray>");
            for (Map.Entry<String, Double> e : rt.rarityChances(tier).entrySet()) {
                sb.append(rt.rarity(e.getKey()).name()).append(" <white>").append(pct(e.getValue())).append("<gray>  ");
            }
            msg(s, sb.toString());
            if (a.length > 2) {
                List<RewardEntry> sorted = new ArrayList<>(rt.entries());
                sorted.sort(Comparator.comparingDouble((RewardEntry e) -> rt.entryChance(tier, e)).reversed());
                for (RewardEntry e : sorted) {
                    if (!e.rollable()) continue;
                    boolean ok = plugin.rewards().canBuild(e);
                    msg(s, "<dark_gray> - <white>" + e.id() + " <gray>" + e.rarity() + " " + pct(rt.entryChance(tier, e))
                            + (ok ? "" : " <red>[can't build]"));
                }
            }
        }
        for (RewardEntry e : rt.entries()) if (e.guaranteed()) msg(s, "<gray>Always given: <white>" + e.id());
        msg(s, "<gray>" + rt.entries().size() + " rewards, " + rt.milestones().size() + " milestones. "
                + (a.length > 2 ? "" : "Add a tier to list every reward."));
        for (String p : rt.problems()) msg(s, "<yellow>" + p);
    }

    private void reward(CommandSender s, String[] a) {
        if (a.length < 2) {
            msg(s, "<gray>/hunt reward add <theme> <rarity> [weight] [id] <dark_gray>(adds the item in your hand)");
            msg(s, "<gray>/hunt reward roll <theme> <tier> [presents] <dark_gray>(simulate, gives nothing)");
            msg(s, "<gray>/hunt reward give <player> <theme> <tier> <dark_gray>(give one present's rewards)");
            return;
        }
        switch (a[1].toLowerCase(Locale.ROOT)) {
            case "add" -> {
                if (!(s instanceof Player p) || a.length < 4) { msg(s, "<gray>/hunt reward add <theme> <rarity> [weight] [id]"); return; }
                Theme t = theme(s, a[2]);
                if (t == null) return;
                String rarity = a[3].toLowerCase(Locale.ROOT);
                if (t.rewards().rarity(rarity) == null) {
                    msg(s, "<red>Rarities: " + String.join(", ", t.rewards().rarities().keySet()));
                    return;
                }
                ItemStack hand = p.getInventory().getItemInMainHand();
                if (hand.isEmpty()) { msg(s, "<red>Hold the item to add."); return; }
                double weight = a.length > 4 ? parseDouble(a[4], 10) : 10;
                String id = a.length > 5 ? a[5] : hand.getType().getKey().getKey() + "_" + Long.toString(System.currentTimeMillis() % 100000, 36);
                File f = new File(plugin.themes().folder(t.id()), "rewards.yml");
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                if (y.contains("rewards." + id)) { msg(s, "<red>A reward called " + id + " already exists."); return; }
                y.set("rewards." + id + ".rarity", rarity);
                y.set("rewards." + id + ".weight", weight);
                y.set("rewards." + id + ".stack", hand.serialize());
                try {
                    y.save(f);
                } catch (IOException e) {
                    msg(s, "<red>Could not save: " + e.getMessage());
                    return;
                }
                plugin.reloadAll();
                msg(s, "<green>Added " + id + " (" + rarity + ", weight " + weight + ", " + hand.getAmount() + "x) to "
                        + t.id() + "/rewards.yml.");
            }
            case "roll" -> {
                if (a.length < 4) { msg(s, "<gray>/hunt reward roll <theme> <tier> [presents]"); return; }
                Theme t = theme(s, a[2]);
                if (t == null) return;
                Tier tier = t.tier(a[3]);
                if (tier == null) { msg(s, "<red>Tiers: " + String.join(", ", t.tierKeys())); return; }
                int n = Math.max(1, Math.min(100000, a.length > 4 ? parseInt(a[4], 100) : 100));
                Random rnd = new Random();
                Map<String, Integer> counts = new LinkedHashMap<>();
                Map<String, Integer> byRarity = new LinkedHashMap<>();
                int total = 0;
                for (int i = 0; i < n; i++) {
                    for (RewardTable.Rolled r : t.rewards().roll(tier.key(), tier.rolls().roll(rnd), rnd)) {
                        counts.merge(r.entry().id(), 1, Integer::sum);
                        byRarity.merge(r.rarity().key(), 1, Integer::sum);
                        total++;
                    }
                }
                msg(s, "<green>" + n + " " + tier.key() + " presents gave " + total + " rewards:");
                msg(s, "<gray>" + byRarity);
                counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).limit(15)
                        .forEach(e -> msg(s, "<dark_gray> - <white>" + e.getKey() + " <gray>x" + e.getValue()));
            }
            case "give" -> {
                if (a.length < 5) { msg(s, "<gray>/hunt reward give <player> <theme> <tier>"); return; }
                Player target = Bukkit.getPlayerExact(a[2]);
                if (target == null) { msg(s, "<red>Player not online."); return; }
                Theme t = theme(s, a[3]);
                if (t == null) return;
                Tier tier = t.tier(a[4]);
                if (tier == null) { msg(s, "<red>Tiers: " + String.join(", ", t.tierKeys())); return; }
                List<RewardService.Given> g = plugin.rewards().givePresent(target, t, tier.key(),
                        tier.rolls().roll(new Random()), null, "admin");
                for (RewardService.Given x : g) msg(s, "<gray>Gave <white>" + x.entry().id() + (x.queued() ? " <yellow>(to /hunt claim)" : ""));
            }
            default -> msg(s, "<gray>/hunt reward add|roll|give");
        }
    }

    private void importEggHunt(CommandSender s, String[] a) {
        if (a.length < 2 || !a[1].equalsIgnoreCase("egghunt")) {
            msg(s, "<gray>/hunt import egghunt [season, default easter-" + plugin.hunts().now().getYear() + "]");
            return;
        }
        File f = new File(plugin.getDataFolder().getParentFile(), "EggHunt/leaderboard.yml");
        if (!f.exists()) { msg(s, "<red>Not found: plugins/EggHunt/leaderboard.yml"); return; }
        String season = a.length > 2 ? a[2].toLowerCase(Locale.ROOT) : "easter-" + plugin.hunts().now().getYear();
        Matcher m = Pattern.compile("(.+)-(\\d{4})").matcher(season);
        if (!m.matches()) { msg(s, "<red>Season looks like easter-2026."); return; }
        int n = plugin.seasons().importEggHunt(f, m.group(1), Integer.parseInt(m.group(2)));
        msg(s, "<green>Imported " + n + " players into " + season + ". Running it again replaces the imported counts.");
    }

    // ======================================================================
    // helpers
    // ======================================================================

    static long parseDuration(String raw) {
        String s = raw.toLowerCase(Locale.ROOT).trim();
        if (s.equals("0") || s.equals("forever")) return 0;
        Matcher m = DURATION.matcher(s);
        long ms = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) return -1;
            long n = Long.parseLong(m.group(1));
            ms += switch (m.group(2)) {
                case "d" -> n * 86_400_000L;
                case "h" -> n * 3_600_000L;
                default -> n * 60_000L;
            };
            end = m.end();
        }
        return end == s.length() && ms > 0 ? ms : -1;
    }

    private static String pct(double v) {
        double p = v * 100;
        return p >= 10 ? String.format("%.1f%%", p) : p >= 0.1 ? String.format("%.2f%%", p) : String.format("%.3f%%", p);
    }

    private static int parseInt(String s, int def) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static double parseDouble(String s, double def) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    // ======================================================================
    // tab completion
    // ======================================================================

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        boolean admin = s.hasPermission("finderskeepers.admin");
        if (a.length == 1) {
            List<String> all = new ArrayList<>(PLAYER_SUBS);
            if (admin) all.addAll(ADMIN_SUBS);
            return filter(all, a[0]);
        }
        String sub = a[0].toLowerCase(Locale.ROOT);
        if (sub.equals("top") && a.length == 2) {
            List<String> ids = new ArrayList<>();
            for (SeasonStore.Season season : plugin.seasons().all()) ids.add(season.id);
            return filter(ids, a[1]);
        }
        if (sub.equals("stats") && a.length == 2) return null;
        if (!admin) return List.of();
        List<String> themes = new ArrayList<>(plugin.themes().ids());
        switch (sub) {
            case "start", "resume", "wand", "list", "tp", "clear", "rewards" -> {
                if (a.length == 2) return filter(themes, a[1]);
                Theme t = plugin.themes().get(a[1]);
                if (a.length == 3 && t != null) {
                    if (sub.equals("wand")) { List<String> l = new ArrayList<>(t.tierKeys()); l.add("random"); return filter(l, a[2]); }
                    if (sub.equals("rewards")) return filter(t.tierKeys(), a[2]);
                    if (sub.equals("start")) return filter(List.of("1d", "3d", "7d", "12h", "forever"), a[2]);
                    if (sub.equals("clear")) return filter(List.of("confirm"), a[2]);
                }
            }
            case "spawn" -> {
                Theme t = plugin.hunts().active();
                if (a.length == 2 && t != null) return filter(t.tierKeys(), a[1]);
            }
            case "import" -> {
                if (a.length == 2) return filter(List.of("egghunt"), a[1]);
            }
            case "reward" -> {
                if (a.length == 2) return filter(List.of("add", "roll", "give"), a[1]);
                String op = a[1].toLowerCase(Locale.ROOT);
                if (op.equals("give")) {
                    if (a.length == 3) return null;
                    if (a.length == 4) return filter(themes, a[3]);
                    Theme t = plugin.themes().get(a[3]);
                    if (a.length == 5 && t != null) return filter(t.tierKeys(), a[4]);
                } else {
                    if (a.length == 3) return filter(themes, a[2]);
                    Theme t = plugin.themes().get(a[2]);
                    if (a.length == 4 && t != null) {
                        return filter(op.equals("add") ? new ArrayList<>(t.rewards().rarities().keySet()) : t.tierKeys(), a[3]);
                    }
                }
            }
            default -> {}
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String p = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String o : options) if (o.toLowerCase(Locale.ROOT).startsWith(p)) out.add(o);
        return out;
    }
}
