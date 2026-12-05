package com.m13.finderskeepers.reward;

import com.m13.finderskeepers.util.IntRange;
import org.bukkit.configuration.ConfigurationSection;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One reward from a theme's {@code rewards.yml}, in the same shape TreasureTrails uses: a named
 * entry with a weight and exactly one payload ({@code item}, {@code stack}, {@code craftengine},
 * {@code money}, {@code xp} or {@code command}). Finders Keepers adds {@code rarity}.
 *
 * @param id          the entry's key in rewards.yml
 * @param rarity      reward rarity key (common, uncommon, ...)
 * @param weight      chance inside its rarity, relative to the other entries of that rarity
 * @param guaranteed  given with every present found, on top of the rolled rewards
 * @param amount      stack size, or a range like 2-5 rolled each time
 * @param displayName MiniMessage name shown to the player (optional; items use their own name)
 */
public record RewardEntry(String id,
                          String rarity,
                          double weight,
                          Kind kind,
                          boolean guaranteed,
                          String item,
                          Map<String, Object> stack,
                          String craftEngineId,
                          IntRange amount,
                          double money,
                          int xp,
                          String command,
                          String displayName) {

    public enum Kind { ITEM, STACK, CRAFTENGINE, MONEY, XP, COMMAND }

    public RewardEntry {
        rarity = rarity == null ? "common" : rarity.toLowerCase(Locale.ROOT);
        amount = amount == null ? IntRange.ONE : amount;
        if (stack != null) stack = Collections.unmodifiableMap(new LinkedHashMap<>(stack));
    }

    public boolean rollable() {
        return weight > 0 && !guaranteed;
    }

    public boolean givesItem() {
        return kind == Kind.ITEM || kind == Kind.STACK || kind == Kind.CRAFTENGINE;
    }

    /**
     * Parses one entry. {@code defaultRarity} is used when the entry has no {@code rarity}.
     *
     * @throws IllegalArgumentException with a message fit for the console when the entry is invalid
     */
    public static RewardEntry parse(String id, ConfigurationSection s, String defaultRarity) {
        if (s == null) throw new IllegalArgumentException("is not a section");
        String rarity = s.getString("rarity", defaultRarity);
        double weight = s.getDouble("weight", 1.0);
        boolean guaranteed = s.getBoolean("guaranteed", false);
        IntRange amount = IntRange.parse(s.get("amount"), IntRange.ONE);
        if (amount.min() < 1) throw new IllegalArgumentException("amount must be at least 1");
        String displayName = s.getString("display-name", s.getString("name"));

        String item = trimToNull(s.getString("item"));
        String ce = trimToNull(s.getString("craftengine", s.getString("ce")));
        String command = trimToNull(s.getString("command"));
        Map<String, Object> stack = readMap(s.get("stack"));

        int payloads = (item != null ? 1 : 0) + (ce != null ? 1 : 0) + (command != null ? 1 : 0)
                + (stack != null ? 1 : 0) + (s.contains("money") ? 1 : 0) + (s.contains("xp") ? 1 : 0);
        if (payloads == 0) throw new IllegalArgumentException("has none of item / stack / craftengine / money / xp / command");
        if (payloads > 1) throw new IllegalArgumentException("has more than one of item / stack / craftengine / money / xp / command");

        if (item != null) {
            return new RewardEntry(id, rarity, weight, Kind.ITEM, guaranteed, item, null, null, amount, 0, 0, null, displayName);
        }
        if (ce != null) {
            if (!ce.contains(":")) throw new IllegalArgumentException("craftengine id '" + ce + "' needs a namespace, e.g. nexo:" + ce);
            return new RewardEntry(id, rarity, weight, Kind.CRAFTENGINE, guaranteed, null, null, ce, amount, 0, 0, null, displayName);
        }
        if (stack != null) {
            return new RewardEntry(id, rarity, weight, Kind.STACK, guaranteed, null, stack, null, amount, 0, 0, null, displayName);
        }
        if (s.contains("money")) {
            double money = s.getDouble("money");
            if (money <= 0) throw new IllegalArgumentException("money must be more than 0");
            return new RewardEntry(id, rarity, weight, Kind.MONEY, guaranteed, null, null, null, IntRange.ONE, money, 0, null, displayName);
        }
        if (s.contains("xp")) {
            return new RewardEntry(id, rarity, weight, Kind.XP, guaranteed, null, null, null, IntRange.ONE, 0, s.getInt("xp"), null, displayName);
        }
        return new RewardEntry(id, rarity, weight, Kind.COMMAND, guaranteed, null, null, null, IntRange.ONE, 0, 0, command, displayName);
    }

    private static String trimToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readMap(Object raw) {
        if (raw == null) return null;
        if (raw instanceof ConfigurationSection cs) return toMap(cs);
        if (raw instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), normalize(e.getValue()));
            return out;
        }
        return null;
    }

    static Map<String, Object> toMap(ConfigurationSection cs) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String k : cs.getKeys(false)) out.put(k, normalize(cs.get(k)));
        return out;
    }

    private static Object normalize(Object v) {
        if (v instanceof ConfigurationSection cs) return toMap(cs);
        if (v instanceof Map<?, ?> m) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : m.entrySet()) out.put(String.valueOf(e.getKey()), normalize(e.getValue()));
            return out;
        }
        return v;
    }
}
