package com.m13.finderskeepers.theme;

import com.m13.finderskeepers.util.IntRange;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A present tier (common, rare, legendary...). The tier decides how the present looks, how often
 * random spawns pick it, and which reward odds row in rewards.yml applies.
 *
 * @param name   MiniMessage display name, e.g. {@code <gold>Golden Present}
 * @param weight how often random spawns (and the wand's "random" setting) pick this tier
 * @param rolls  how many rewards one present of this tier gives
 * @param models model specs ({@code head:<texture>}, {@code hdb:<id>}, {@code craftengine:<ns:id>}); one is picked per present
 */
public record Tier(String key, String name, int weight, IntRange rolls, List<String> models) {

    public String randomModel() {
        return models.get(ThreadLocalRandom.current().nextInt(models.size()));
    }
}
