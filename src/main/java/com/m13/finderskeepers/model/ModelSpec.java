package com.m13.finderskeepers.model;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * What a present looks like, written in theme.yml as one string:
 * <ul>
 *   <li>{@code head:<texture>}: a player-head block. The texture can be the base64 value from a
 *       head site, the skin hash ({@code 12919c67...}), or the full textures.minecraft.net URL.</li>
 *   <li>{@code hdb:<id>}: a HeadDatabase head (needs the HeadDatabase plugin).</li>
 *   <li>{@code craftengine:<namespace:id>}: a CraftEngine furniture model, e.g. {@code craftengine:nexo:orange_easter_egg}.</li>
 *   <li>{@code hide}: (opened-model only) the present disappears for the player who opened it.</li>
 *   <li>{@code none}: (opened-model only) the present keeps its look.</li>
 * </ul>
 */
public sealed interface ModelSpec {

    record Head(String base64, String hdbId) implements ModelSpec {}

    record Furniture(String id) implements ModelSpec {}

    record Hide() implements ModelSpec {}

    record Same() implements ModelSpec {}

    Pattern HASH = Pattern.compile("[0-9a-fA-F]{40,80}");
    String TEXTURE_URL = "http://textures.minecraft.net/texture/";

    static ModelSpec parse(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("empty model");
        String s = raw.trim();
        String lower = s.toLowerCase(Locale.ROOT);
        if (lower.equals("hide")) return new Hide();
        if (lower.equals("none") || lower.equals("same")) return new Same();
        int colon = s.indexOf(':');
        if (colon < 0) throw new IllegalArgumentException("model '" + s + "' needs a type, e.g. head:<texture> or craftengine:nexo:<id>");
        String type = lower.substring(0, colon);
        String value = s.substring(colon + 1).trim();
        if (value.isEmpty()) throw new IllegalArgumentException("model '" + s + "' has nothing after '" + type + ":'");
        return switch (type) {
            case "head" -> new Head(toBase64(value), null);
            case "hdb" -> new Head(null, value);
            case "craftengine", "ce" -> {
                if (!value.contains(":")) throw new IllegalArgumentException("craftengine model '" + value + "' needs a namespace, e.g. nexo:" + value);
                yield new Furniture(value);
            }
            default -> throw new IllegalArgumentException("unknown model type '" + type + "' (use head, hdb or craftengine)");
        };
    }

    /** Accepts base64, a bare skin hash, or a textures.minecraft.net URL; returns base64. */
    static String toBase64(String value) {
        String hash = null;
        if (value.startsWith("http://") || value.startsWith("https://")) {
            hash = value.substring(value.lastIndexOf('/') + 1);
        } else if (HASH.matcher(value).matches()) {
            hash = value;
        }
        if (hash != null) {
            String json = "{\"textures\":{\"SKIN\":{\"url\":\"" + TEXTURE_URL + hash.toLowerCase(Locale.ROOT) + "\"}}}";
            return Base64.getEncoder().encodeToString(json.getBytes(StandardCharsets.UTF_8));
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
            if (!decoded.contains("textures")) throw new IllegalArgumentException("head texture isn't a skin texture");
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("head texture must be base64, a skin hash or a textures.minecraft.net URL");
        }
        return value;
    }
}
