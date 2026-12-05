package com.m13.finderskeepers.theme;

import com.m13.finderskeepers.reward.RewardTable;
import com.m13.finderskeepers.util.Text;
import org.bukkit.World;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One holiday hunt loaded from {@code themes/<id>/theme.yml} + {@code rewards.yml}.
 * Immutable; a reload builds new Theme objects.
 */
public final class Theme {

    /** Random-spawn settings. */
    public record RandomSettings(boolean enabled, int intervalSeconds, double chancePerPlayer, int minDistance,
                                 int maxDistance, int despawnSeconds, int maxActive, boolean notifyPlayer,
                                 String particle, int particleTicks, String sound, float soundVolume,
                                 float soundPitch, int soundTicks) {}

    /** Hidden (wand-placed) present settings. */
    public record HiddenSettings(boolean enabled, boolean hintParticles, String hintParticle, String hintColor,
                                 int hintDistance, int hintTicks) {}

    /** Sounds and particles when a present is found. */
    public record Effects(String foundSound, String alreadyFoundSound, String foundParticle, int particleCount) {}

    private final String id;
    private final String displayName;
    private final String singular;
    private final String plural;
    private final int priority;
    private final Set<String> worlds;
    private final Schedule schedule;
    private final Map<String, Tier> tiers;
    private final int totalWeight;
    private final String openedModel;
    private final HiddenSettings hidden;
    private final RandomSettings random;
    private final Effects effects;
    private final boolean actionBarEnabled;
    private final String actionBarFormat;
    private final Map<String, String> messages;
    private final RewardTable rewards;

    public Theme(String id, String displayName, String singular, String plural, int priority, Set<String> worlds,
                 Schedule schedule, Map<String, Tier> tiers, String openedModel, HiddenSettings hidden,
                 RandomSettings random, Effects effects, boolean actionBarEnabled, String actionBarFormat,
                 Map<String, String> messages, RewardTable rewards) {
        this.id = id;
        this.displayName = displayName;
        this.singular = singular;
        this.plural = plural;
        this.priority = priority;
        this.worlds = Set.copyOf(worlds);
        this.schedule = schedule;
        this.tiers = Collections.unmodifiableMap(new LinkedHashMap<>(tiers));
        this.totalWeight = tiers.values().stream().mapToInt(t -> Math.max(0, t.weight())).sum();
        this.openedModel = openedModel;
        this.hidden = hidden;
        this.random = random;
        this.effects = effects;
        this.actionBarEnabled = actionBarEnabled;
        this.actionBarFormat = actionBarFormat;
        this.messages = Map.copyOf(messages);
        this.rewards = rewards;
    }

    public String id() { return id; }
    public String displayName() { return displayName; }
    public String singular() { return singular; }
    public String plural() { return plural; }
    public int priority() { return priority; }
    public Schedule schedule() { return schedule; }
    public Map<String, Tier> tiers() { return tiers; }
    public String openedModel() { return openedModel; }
    public HiddenSettings hidden() { return hidden; }
    public RandomSettings random() { return random; }
    public Effects effects() { return effects; }
    public boolean actionBarEnabled() { return actionBarEnabled; }
    public String actionBarFormat() { return actionBarFormat; }
    public RewardTable rewards() { return rewards; }

    public Tier tier(String key) {
        return key == null ? null : tiers.get(key.toLowerCase(Locale.ROOT));
    }

    public List<String> tierKeys() {
        return List.copyOf(tiers.keySet());
    }

    public Tier randomTier() {
        if (totalWeight <= 0) return tiers.values().iterator().next();
        int roll = ThreadLocalRandom.current().nextInt(totalWeight);
        for (Tier t : tiers.values()) {
            roll -= Math.max(0, t.weight());
            if (roll < 0) return t;
        }
        return tiers.values().iterator().next();
    }

    /** True if random spawns / action bar apply in this world (empty list = every world). */
    public boolean coversWorld(World world) {
        return world != null && (worlds.isEmpty() || worlds.contains(world.getName().toLowerCase(Locale.ROOT)));
    }

    public Set<String> worlds() { return worlds; }

    /** Message override from the theme file, or null to use config.yml's. */
    public String message(String key) {
        return messages.get(key);
    }

    /** {item} {items} {Item} {Items} {theme} tokens for this theme. */
    public Map<String, String> tokens() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("item", singular);
        m.put("items", plural);
        m.put("Item", Text.capitalize(singular));
        m.put("Items", Text.capitalize(plural));
        m.put("theme", displayName);
        return m;
    }
}
