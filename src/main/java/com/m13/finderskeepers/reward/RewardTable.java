package com.m13.finderskeepers.reward;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * A theme's rewards: one shared pool where every reward has a rarity, plus a table saying how
 * likely each rarity is for each present tier. Finding a legendary present doesn't open a
 * different list; it shifts the odds towards the rare end of the same pool.
 *
 * <p>Rolling one reward: pick a rarity using the present tier's odds (rarities with no rewards
 * are skipped and the rest re-weighted), then pick a reward of that rarity by weight.
 * Pure logic, no server needed, so it is unit-tested.
 */
public final class RewardTable {

    public record Rarity(String key, String name, boolean broadcast) {}

    public record Milestone(String id, int every, Set<Integer> at, List<RewardEntry> rewards, String message) {
        public boolean matches(int count) {
            return count > 0 && ((every > 0 && count % every == 0) || at.contains(count));
        }
    }

    public record Rolled(RewardEntry entry, Rarity rarity) {}

    private final Map<String, Rarity> rarities = new LinkedHashMap<>();
    private final Map<String, Map<String, Double>> odds = new LinkedHashMap<>();
    private final List<RewardEntry> entries = new ArrayList<>();
    private final List<Milestone> milestones = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();

    /** Parses a rewards.yml document. Bad entries are skipped and listed in {@link #problems()}. */
    public static RewardTable parse(ConfigurationSection root) {
        RewardTable t = new RewardTable();
        ConfigurationSection rs = root.getConfigurationSection("rarities");
        if (rs != null) {
            for (String k : rs.getKeys(false)) {
                String key = k.toLowerCase(Locale.ROOT);
                ConfigurationSection r = rs.getConfigurationSection(k);
                String name = r != null ? r.getString("name", key) : rs.getString(k, key);
                boolean broadcast = r != null && r.getBoolean("broadcast", false);
                t.rarities.put(key, new Rarity(key, name, broadcast));
            }
        }
        if (t.rarities.isEmpty()) t.rarities.put("common", new Rarity("common", "Common", false));

        ConfigurationSection os = root.getConfigurationSection("odds");
        if (os != null) {
            for (String tier : os.getKeys(false)) {
                ConfigurationSection ts = os.getConfigurationSection(tier);
                if (ts == null) continue;
                Map<String, Double> m = new LinkedHashMap<>();
                for (String r : ts.getKeys(false)) {
                    String rk = r.toLowerCase(Locale.ROOT);
                    if (!t.rarities.containsKey(rk)) {
                        t.problems.add("odds." + tier + "." + r + ": no rarity called '" + r + "' (add it under rarities:)");
                        continue;
                    }
                    double w = ts.getDouble(r);
                    if (w < 0) t.problems.add("odds." + tier + "." + r + " is negative; treated as 0");
                    m.put(rk, Math.max(0, w));
                }
                t.odds.put(tier.toLowerCase(Locale.ROOT), m);
            }
        }

        ConfigurationSection es = root.getConfigurationSection("rewards");
        if (es != null) {
            for (String id : es.getKeys(false)) {
                try {
                    RewardEntry e = RewardEntry.parse(id, es.getConfigurationSection(id), "common");
                    if (!t.rarities.containsKey(e.rarity())) {
                        t.problems.add("rewards." + id + ": rarity '" + e.rarity() + "' isn't listed under rarities: (skipped)");
                        continue;
                    }
                    t.entries.add(e);
                } catch (IllegalArgumentException ex) {
                    t.problems.add("rewards." + id + " " + ex.getMessage() + " (skipped)");
                }
            }
        }

        ConfigurationSection ms = root.getConfigurationSection("milestones");
        if (ms != null) {
            for (String id : ms.getKeys(false)) {
                ConfigurationSection m = ms.getConfigurationSection(id);
                if (m == null) continue;
                int every = m.getInt("every", 0);
                Set<Integer> at = new HashSet<>(m.getIntegerList("at"));
                if (m.isInt("at")) at.add(m.getInt("at"));
                if (every <= 0 && at.isEmpty()) {
                    t.problems.add("milestones." + id + " needs 'every' or 'at' (skipped)");
                    continue;
                }
                List<RewardEntry> rewards = new ArrayList<>();
                int n = 0;
                for (Map<?, ?> raw : m.getMapList("rewards")) {
                    String rid = id + "#" + (++n);
                    try {
                        MemoryConfiguration tmp = new MemoryConfiguration();
                        ConfigurationSection sec = tmp.createSection("r", raw);
                        rewards.add(RewardEntry.parse(rid, sec, "common"));
                    } catch (IllegalArgumentException ex) {
                        t.problems.add("milestones." + id + ".rewards[" + n + "] " + ex.getMessage() + " (skipped)");
                    }
                }
                t.milestones.add(new Milestone(id, every, Collections.unmodifiableSet(at), List.copyOf(rewards), m.getString("message")));
            }
        }
        return t;
    }

    // ---------------- rolling ----------------

    /** Rolls {@code rolls} rewards for a present tier, plus every guaranteed reward. */
    public List<Rolled> roll(String tier, int rolls, Random random) {
        List<Rolled> out = new ArrayList<>();
        for (int i = 0; i < rolls; i++) {
            Rarity rarity = pickRarity(tier, random);
            if (rarity == null) break;
            RewardEntry e = pickEntry(rarity.key(), random);
            if (e != null) out.add(new Rolled(e, rarity));
        }
        for (RewardEntry e : entries) {
            if (e.guaranteed()) out.add(new Rolled(e, rarities.get(e.rarity())));
        }
        return out;
    }

    Rarity pickRarity(String tier, Random random) {
        Map<String, Double> chances = rarityChances(tier);
        if (chances.isEmpty()) return null;
        double r = random.nextDouble();
        String last = null;
        for (Map.Entry<String, Double> e : chances.entrySet()) {
            last = e.getKey();
            r -= e.getValue();
            if (r < 0) return rarities.get(e.getKey());
        }
        return rarities.get(last);
    }

    RewardEntry pickEntry(String rarity, Random random) {
        List<RewardEntry> pool = rollable(rarity);
        double total = 0;
        for (RewardEntry e : pool) total += e.weight();
        if (total <= 0) return null;
        double r = random.nextDouble() * total;
        for (RewardEntry e : pool) {
            r -= e.weight();
            if (r < 0) return e;
        }
        return pool.getLast();
    }

    // ---------------- odds (admin preview) ----------------

    /**
     * Chance (0..1) of each rarity for one roll from a present tier. Rarities with no rollable
     * rewards are dropped and the rest scaled up, matching what {@link #roll} does. A tier with
     * no row in {@code odds:} weighs every rarity that has rewards equally.
     */
    public Map<String, Double> rarityChances(String tier) {
        Map<String, Double> weights = odds.get(tier == null ? "" : tier.toLowerCase(Locale.ROOT));
        Map<String, Double> usable = new LinkedHashMap<>();
        double total = 0;
        for (String r : rarities.keySet()) {
            if (rollable(r).isEmpty()) continue;
            double w = weights == null ? 1.0 : weights.getOrDefault(r, 0.0);
            if (w <= 0) continue;
            usable.put(r, w);
            total += w;
        }
        Map<String, Double> out = new LinkedHashMap<>();
        if (total <= 0) return out;
        for (Map.Entry<String, Double> e : usable.entrySet()) out.put(e.getKey(), e.getValue() / total);
        return out;
    }

    /** Chance (0..1) that a single roll from {@code tier} gives {@code entry}. */
    public double entryChance(String tier, RewardEntry entry) {
        if (!entry.rollable()) return 0;
        double rarityChance = rarityChances(tier).getOrDefault(entry.rarity(), 0.0);
        double total = 0;
        for (RewardEntry e : rollable(entry.rarity())) total += e.weight();
        return total <= 0 ? 0 : rarityChance * entry.weight() / total;
    }

    // ---------------- queries ----------------

    public List<RewardEntry> rollable(String rarity) {
        List<RewardEntry> out = new ArrayList<>();
        for (RewardEntry e : entries) if (e.rollable() && e.rarity().equals(rarity)) out.add(e);
        return out;
    }

    public Map<String, Rarity> rarities() {
        return Collections.unmodifiableMap(rarities);
    }

    public Rarity rarity(String key) {
        return rarities.get(key);
    }

    public List<RewardEntry> entries() {
        return Collections.unmodifiableList(entries);
    }

    public List<Milestone> milestones() {
        return Collections.unmodifiableList(milestones);
    }

    public List<String> problems() {
        return Collections.unmodifiableList(problems);
    }

    public boolean hasOddsFor(String tier) {
        return odds.containsKey(tier.toLowerCase(Locale.ROOT));
    }

    public RewardEntry find(String id) {
        for (RewardEntry e : entries) if (e.id().equalsIgnoreCase(id)) return e;
        return null;
    }
}
