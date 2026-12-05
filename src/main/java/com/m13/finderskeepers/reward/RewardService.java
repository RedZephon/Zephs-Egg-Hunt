package com.m13.finderskeepers.reward;

import com.m13.finderskeepers.FindersKeepers;
import com.m13.finderskeepers.Messages;
import com.m13.finderskeepers.model.CraftEngineHook;
import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Gives rewards, the way TreasureTrails does: items into the inventory, money through Vault
 * (or a console command), XP, or a console command. Items that don't fit go to the claim queue
 * ({@code /hunt claim}) instead of being dropped.
 */
public final class RewardService {

    /** One reward handed out. {@code queued} = the item went to /hunt claim. */
    public record Given(RewardEntry entry, RewardTable.Rarity rarity, String nameMini, boolean queued) {}

    private final FindersKeepers plugin;
    private final ClaimStore claims;
    private final File log;

    public RewardService(FindersKeepers plugin, ClaimStore claims) {
        this.plugin = plugin;
        this.claims = claims;
        this.log = new File(plugin.getDataFolder(), "data/reward-log.csv");
    }

    /** Rolls and gives a present's rewards. */
    public List<Given> givePresent(Player player, Theme theme, String tier, int rolls, String season, String source) {
        List<RewardTable.Rolled> rolled = theme.rewards().roll(tier, rolls, ThreadLocalRandom.current());
        if (rolled.isEmpty()) {
            plugin.getLogger().warning(theme.id() + ": no rewards could be rolled for tier '" + tier
                    + "'. Check themes/" + theme.id() + "/rewards.yml.");
        }
        List<Given> out = new ArrayList<>();
        for (RewardTable.Rolled r : rolled) {
            Given g = giveOne(player, theme, r.entry(), r.rarity());
            if (g == null) continue;
            out.add(g);
            log(player, theme, season, source, g);
            if (g.rarity() != null && g.rarity().broadcast()) {
                plugin.messages().broadcast("reward-broadcast", theme, Messages.vars(
                        "player", player.getName(), "reward", g.nameMini(), "rarity", g.rarity().name(),
                        "tier", tierName(theme, tier)));
            }
        }
        return out;
    }

    /** Gives a milestone's rewards (no rolling). */
    public List<Given> giveAll(Player player, Theme theme, List<RewardEntry> entries, String season, String source) {
        List<Given> out = new ArrayList<>();
        for (RewardEntry e : entries) {
            Given g = giveOne(player, theme, e, theme.rewards().rarity(e.rarity()));
            if (g == null) continue;
            out.add(g);
            log(player, theme, season, source, g);
        }
        return out;
    }

    /** @return null when nothing could be given (logged) */
    public Given giveOne(Player player, Theme theme, RewardEntry e, RewardTable.Rarity rarity) {
        switch (e.kind()) {
            case ITEM, STACK, CRAFTENGINE -> {
                ItemStack item = buildItem(e);
                if (item == null || item.isEmpty()) {
                    plugin.getLogger().warning(theme.id() + " reward '" + e.id() + "' could not be built; skipped.");
                    return null;
                }
                String name = itemName(e, item);
                boolean queued = false;
                Map<Integer, ItemStack> left = player.getInventory().addItem(item);
                for (ItemStack rest : left.values()) {
                    claims.add(player.getUniqueId(), rest);
                    queued = true;
                }
                if (queued) claims.save();
                return new Given(e, rarity, name, queued);
            }
            case MONEY -> {
                boolean ok = Economy.deposit(player, e.money());
                if (!ok) {
                    String cmd = plugin.getConfig().getString("rewards.money-command", "money give {player} {amount}");
                    if (cmd == null || cmd.isBlank()) {
                        plugin.getLogger().warning(theme.id() + " reward '" + e.id() + "': no Vault economy and no rewards.money-command; skipped.");
                        return null;
                    }
                    String amount = e.money() == Math.rint(e.money()) ? Long.toString((long) e.money()) : Double.toString(e.money());
                    ok = dispatch(cmd.replace("{amount}", amount), player, e);
                    if (!ok) return null;
                }
                String name = e.displayName() != null ? e.displayName()
                        : plugin.messages().fill(plugin.messages().raw("reward-money", theme), theme,
                        Messages.vars("amount", Economy.format(e.money())));
                return new Given(e, rarity, name, false);
            }
            case XP -> {
                player.giveExp(Math.max(0, e.xp()), true);
                String name = e.displayName() != null ? e.displayName()
                        : plugin.messages().fill(plugin.messages().raw("reward-xp", theme), theme,
                        Messages.vars("amount", Integer.toString(e.xp())));
                return new Given(e, rarity, name, false);
            }
            case COMMAND -> {
                if (!dispatch(e.command(), player, e)) return null;
                return new Given(e, rarity, e.displayName() != null ? e.displayName() : e.id(), false);
            }
        }
        return null;
    }

    private boolean dispatch(String command, Player player, RewardEntry e) {
        String cmd = command
                .replace("{player}", player.getName()).replace("%player%", player.getName()).replace("<player>", player.getName())
                .replace("{uuid}", player.getUniqueId().toString()).replace("%uuid%", player.getUniqueId().toString());
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        try {
            boolean ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
            if (!ok) plugin.getLogger().warning("Reward '" + e.id() + "' command was not recognised: /" + cmd);
            return ok;
        } catch (RuntimeException ex) {
            plugin.getLogger().warning("Reward '" + e.id() + "' command failed: " + ex);
            return false;
        }
    }

    // ---------------- items ----------------

    /** Builds the reward item with a rolled amount, or null. */
    public ItemStack buildItem(RewardEntry e) {
        ItemStack is = switch (e.kind()) {
            case ITEM -> fromString(e.item());
            case CRAFTENGINE -> CraftEngineHook.available() ? CraftEngineHook.buildItem(e.craftEngineId()) : null;
            case STACK -> fromMap(e.stack());
            default -> null;
        };
        if (is == null) return null;
        int amount = e.amount().roll(ThreadLocalRandom.current());
        if (e.kind() != RewardEntry.Kind.STACK || is.getAmount() == 1) is.setAmount(Math.max(1, amount));
        return is;
    }

    /** {@code diamond}, {@code minecraft:diamond}, {@code minecraft:diamond_sword[enchantments=...]}, or a CraftEngine id. */
    public static ItemStack fromString(String spec) {
        if (spec == null || spec.isBlank()) return null;
        String s = spec.trim();
        boolean namespaced = s.contains(":") && !s.startsWith("minecraft:") && s.indexOf('[') < 0;
        if (namespaced && CraftEngineHook.available() && CraftEngineHook.itemExists(s)) return CraftEngineHook.buildItem(s);
        try {
            String id = s.contains(":") ? s : "minecraft:" + s.toLowerCase(Locale.ROOT);
            return Bukkit.getItemFactory().createItemStack(id);
        } catch (RuntimeException ex) {
            Material m = Material.matchMaterial(s);
            return m != null && m.isItem() ? ItemStack.of(m) : null;
        }
    }

    public static ItemStack fromMap(Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        Map<String, Object> copy = new LinkedHashMap<>(map);
        copy.putIfAbsent("==", "org.bukkit.inventory.ItemStack");
        try {
            return ItemStack.deserialize(copy);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** True if the reward can be built right now (for /hunt rewards checks). */
    public boolean canBuild(RewardEntry e) {
        if (!e.givesItem()) return true;
        ItemStack is = buildItem(e);
        return is != null && !is.isEmpty();
    }

    private static String itemName(RewardEntry e, ItemStack item) {
        if (e.displayName() != null && !e.displayName().isBlank()) {
            return item.getAmount() > 1 ? item.getAmount() + "x " + e.displayName() : e.displayName();
        }
        Component n = item.effectiveName();
        String mini = Text.mini(n);
        return item.getAmount() > 1 ? item.getAmount() + "x " + mini : mini;
    }

    private static String tierName(Theme theme, String tier) {
        var t = theme.tier(tier);
        return t == null ? tier : t.name();
    }

    // ---------------- log ----------------

    private void log(Player player, Theme theme, String season, String source, Given g) {
        if (!plugin.getConfig().getBoolean("rewards.log", true)) return;
        String line = String.join(",",
                LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME),
                player.getName(), player.getUniqueId().toString(), theme.id(), season == null ? "" : season,
                source, g.entry().id(), g.rarity() == null ? "" : g.rarity().key(),
                Text.plain(Text.parse(g.nameMini())).replace(",", " "), g.queued() ? "queued" : "given");
        try {
            boolean header = !log.exists();
            log.getParentFile().mkdirs();
            try (PrintWriter w = new PrintWriter(new FileWriter(log, true))) {
                if (header) w.println("time,player,uuid,theme,season,source,reward,rarity,name,status");
                w.println(line);
            }
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not write reward log: " + ex.getMessage());
        }
    }
}
