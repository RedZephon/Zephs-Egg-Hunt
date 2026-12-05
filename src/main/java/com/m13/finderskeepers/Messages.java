package com.m13.finderskeepers;

import com.m13.finderskeepers.theme.Theme;
import com.m13.finderskeepers.util.Text;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Player-facing text. Lookup order: the theme's {@code messages:} in theme.yml, then
 * {@code messages:} in config.yml. {@code {prefix}}, the theme tokens ({@code {item}}, {@code {Items}},
 * {@code {theme}}) and any extra {@code {vars}} are filled in. An empty message is not sent.
 */
public final class Messages {

    private final FindersKeepers plugin;
    private final Map<String, String> base = new LinkedHashMap<>();

    public Messages(FindersKeepers plugin) {
        this.plugin = plugin;
    }

    public void load() {
        base.clear();
        var defaults = plugin.getConfig().getDefaults();
        ConfigurationSection d = defaults == null ? null : defaults.getConfigurationSection("messages");
        if (d != null) for (String k : d.getKeys(false)) base.put(k, d.getString(k, ""));
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("messages");
        if (s != null) for (String k : s.getKeys(false)) base.put(k, s.getString(k, ""));
    }

    public String raw(String key, Theme theme) {
        if (theme != null) {
            String o = theme.message(key);
            if (o != null) return o;
        }
        String v = base.get(key);
        return v != null ? v : "<red>[missing message " + key + "]";
    }

    public Component get(String key, Theme theme, Map<String, String> vars) {
        return Text.parse(fill(raw(key, theme), theme, vars));
    }

    public Component get(String key, Theme theme, String... kv) {
        return get(key, theme, vars(kv));
    }

    public String fill(String raw, Theme theme, Map<String, String> vars) {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("prefix", base.getOrDefault("prefix", ""));
        if (theme != null) all.putAll(theme.tokens());
        if (vars != null) all.putAll(vars);
        // prefix first so tokens inside the prefix are filled too
        String s = raw.replace("{prefix}", all.get("prefix"));
        return Text.fill(s, all);
    }

    public void send(CommandSender to, String key, Theme theme, String... kv) {
        send(to, key, theme, vars(kv));
    }

    public void send(CommandSender to, String key, Theme theme, Map<String, String> vars) {
        String raw = raw(key, theme);
        if (raw == null || raw.isEmpty()) return;
        to.sendMessage(Text.parse(fill(raw, theme, vars)));
    }

    public void broadcast(String key, Theme theme, Map<String, String> vars) {
        String raw = raw(key, theme);
        if (raw == null || raw.isEmpty()) return;
        Bukkit.broadcast(Text.parse(fill(raw, theme, vars)));
    }

    public static Map<String, String> vars(String... kv) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }
}
