package com.m13.finderskeepers.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

import java.util.Locale;
import java.util.Map;

/**
 * Text helpers. Config strings are MiniMessage ({@code <red>}, {@code <b>}), and legacy
 * {@code &a}-style codes still work (they are converted to MiniMessage tags first), so old
 * EggHunt messages can be pasted in unchanged. Unknown tags such as CraftEngine's
 * {@code <image:...>} glyphs are left in the text for CraftEngine to render.
 */
public final class Text {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private Text() {}

    public static Component parse(String raw) {
        if (raw == null || raw.isEmpty()) return Component.empty();
        return MM.deserialize(legacyToMini(raw));
    }

    /** Parse after replacing {@code {key}} tokens. */
    public static Component parse(String raw, Map<String, String> vars) {
        return parse(fill(raw, vars));
    }

    public static String fill(String raw, Map<String, String> vars) {
        if (raw == null) return "";
        String out = raw;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            out = out.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
        }
        return out;
    }

    public static String plain(Component c) {
        return c == null ? "" : PlainTextComponentSerializer.plainText().serialize(c);
    }

    /** MiniMessage source for a component, for embedding a rendered name inside another template. */
    public static String mini(Component c) {
        return c == null ? "" : MM.serialize(c);
    }

    public static String capitalize(String s) {
        if (s == null || s.isEmpty()) return "";
        return s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1);
    }

    /** Converts {@code &a} / {@code §a} codes to MiniMessage tags. */
    public static String legacyToMini(String s) {
        if (s.indexOf('&') < 0 && s.indexOf('§') < 0) return s;
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < s.length()) {
                String tag = tagFor(Character.toLowerCase(s.charAt(i + 1)));
                if (tag != null) {
                    out.append(tag);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static String tagFor(char code) {
        return switch (code) {
            case '0' -> "<black>";
            case '1' -> "<dark_blue>";
            case '2' -> "<dark_green>";
            case '3' -> "<dark_aqua>";
            case '4' -> "<dark_red>";
            case '5' -> "<dark_purple>";
            case '6' -> "<gold>";
            case '7' -> "<gray>";
            case '8' -> "<dark_gray>";
            case '9' -> "<blue>";
            case 'a' -> "<green>";
            case 'b' -> "<aqua>";
            case 'c' -> "<red>";
            case 'd' -> "<light_purple>";
            case 'e' -> "<yellow>";
            case 'f' -> "<white>";
            case 'k' -> "<obf>";
            case 'l' -> "<b>";
            case 'm' -> "<st>";
            case 'n' -> "<u>";
            case 'o' -> "<i>";
            case 'r' -> "<reset>";
            default -> null;
        };
    }
}
